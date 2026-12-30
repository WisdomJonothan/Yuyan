package io.github.wisdomjonothan.yuyan;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Read-only quantized GRU. One instance per decoder. Only visited prefixes
 * have recurrent states, up to a fixed limit. Never log or persist them. */
final class SentenceModel {
    private static final int V=6144,H=64,G=3*H,MAX=384;
    private static final int LENGTH=16+2*V+4*(V+G*H+G+2*V)+V*(G+H);
    private final char[] ids=new char[65536];
    private final float[] matrix=new float[H*G],bias=new float[G],prior=new float[V];
    private final float[] xScale=new float[V],oScale=new float[V];
    private final byte[] input=new byte[V*G],output=new byte[V*H];
    private final float[] gates=new float[G],states=new float[H*MAX];
    private final int[] child=new int[MAX],sibling=new int[MAX],symbol=new int[MAX];
    private final double[] totals=new double[MAX];
    private int used;
    private static final int COMMON=2560;
    private ByteBuffer associations;

    SentenceModel(ByteBuffer bytes) throws IOException {
        ByteBuffer b=bytes.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        if(b.remaining()!=LENGTH||b.getInt()!=0x314e5959||b.getInt()!=V||b.getInt()!=H||b.getInt()!=1)
            throw new IOException("Bad sentence model header");
        for(int i=0;i<V;i++){
            char c=b.getChar();
            if(i<3?c!=i:c<0x3400||ids[c]!=0)throw new IOException("Invalid alphabet");
            ids[c]=(char)i;
        }
        read(b,prior,false);
        // Store transposed weights for one contiguous vector addition per
        // input dimension. No general tensor runtime on the keyboard.
        for(int i=0;i<G;i++)for(int j=0;j<H;j++)matrix[j*G+i]=number(b);
        read(b,bias,false);
        read(b,xScale,true);b.get(input);
        read(b,oScale,true);b.get(output);
        step(0,1,0);
        reset();
    }

    private static float number(ByteBuffer b) throws IOException {
        float x=b.getFloat();
        if(!Float.isFinite(x)||Math.abs(x)>1024)throw new IOException("Invalid model weight");
        return x;
    }
    void loadAssociations(ByteBuffer bytes) throws IOException {
        ByteBuffer b=bytes.slice().order(ByteOrder.LITTLE_ENDIAN);
        if(b.remaining()!=8+COMMON*COMMON/2||b.getInt()!=0x31535959||b.getInt()!=COMMON)
            throw new IOException("Bad association table");
        associations=b.slice().asReadOnlyBuffer();
    }
    // Evidence between separated characters, including the end of a
    // sentence and its beginning. The ordered pair table has no user text.
    double association(String text){
        if(associations==null)return 0;
        int score=0;
        for(int i=0;i+2<text.length();i++){
            int a=ids[text.charAt(i)];
            if(a<3||a>=COMMON)continue;
            for(int j=i+2;j<text.length();j++){
                int b=ids[text.charAt(j)];
                if(b<3||b>=COMMON)continue;
                int pos=a*COMMON+b;
                score+=((associations.get(pos>>>1)>>>((pos&1)*4))&15)-7;
            }
        }
        return score*.25;
    }
    private static void read(ByteBuffer b,float[] data,boolean positive) throws IOException {
        for(int i=0;i<data.length;i++){
            data[i]=number(b);
            if(positive&&data[i]<=0)throw new IOException("Invalid scale");
        }
    }
    void reset(){
        // Node zero is the constant state after BOS.
        used=1;child[0]=0;
    }
    void forget(){
        java.util.Arrays.fill(symbol,0);
        java.util.Arrays.fill(states,H,states.length,0);
        java.util.Arrays.fill(totals,0);
        java.util.Arrays.fill(gates,0);
        reset();
    }
    private void step(int parent,int token,int dest){
        System.arraycopy(bias,0,gates,0,G);
        for(int j=0;j<H;j++){
            float value=states[parent*H+j];
            int base=j*G;
            for(int i=0;i<G;i++)gates[i]+=value*matrix[base+i];
        }
        float scale=xScale[token];
        int base=token*G;
        for(int j=0;j<H;j++){
            double r=1/(1+Math.exp(-gates[j]-scale*input[base+j]));
            double z=1/(1+Math.exp(-gates[H+j]-scale*input[base+H+j]));
            double n=2/(1+Math.exp(-2*(r*gates[2*H+j]+scale*input[base+2*H+j])))-1;
            states[dest*H+j]=(float)(n+z*(states[parent*H+j]-n));
        }
    }
    private double predict(int node,int token){
        float v=0;
        for(int i=0;i<H;i++)v+=states[node*H+i]*output[token*H+i];
        return v*oScale[token]+prior[token]-(token==0?5:0);
    }
    double score(String text){
        if(text.length()>48)throw new IllegalArgumentException("Sentence too long");
        if(used+text.length()>=MAX)reset();
        int node=0;
        for(int i=0;i<text.length();i++){
            int token=ids[text.charAt(i)],next=child[node];
            while(next!=0&&symbol[next]!=token)next=sibling[next];
            if(next==0){
                next=used++;
                totals[next]=totals[node]+predict(node,token);
                symbol[next]=token;child[next]=0;
                sibling[next]=child[node];child[node]=next;
                step(node,token,next);
            }
            node=next;
        }
        return totals[node]+predict(node,2);
    }
}
