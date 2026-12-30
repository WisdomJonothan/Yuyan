import io.github.wisdomjonothan.yuyan.Decoder;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/** Offline oracle for attributing misses. Inspect the read-only dictionary
 * AFTER the real lookup. This diagnostic must never ship in the keyboard. */
public final class Coverage {
    private static Method exact;
    private static Field abbreviated;

    // Can at least one concatenation in the index spell this exact answer?
    // Track key position and character position independently (xian / xi'an).
    @SuppressWarnings("unchecked")
    static boolean reachable(Decoder d,String keys,String target,int cap) throws Exception {
        boolean[][] ok=new boolean[keys.length()+1][target.length()+1];
        ok[0][0]=true;
        for(int start=0;start<keys.length();start++){
            for(int pos=0;pos<target.length();pos++){
                if(!ok[start][pos])continue;
                for(int stop=start+1;stop<=Math.min(keys.length(),start+38);stop++){
                    String key=keys.substring(start,stop);
                    int seen=0;
                    for(Decoder.Word w:(List<Decoder.Word>)exact.invoke(d,key)){
                        if(abbreviated.getBoolean(w))continue;
                        if(start!=0&&++seen>cap)break;
                        if(target.startsWith(w.text,pos))ok[stop][pos+w.text.length()]=true;
                    }
                }
            }
        }
        return ok[keys.length()][target.length()];
    }
    public static void main(String[] args) throws Exception {
        exact=Decoder.class.getDeclaredMethod("exact",String.class);
        abbreviated=Decoder.Word.class.getDeclaredField("abbreviated");
        exact.setAccessible(true);
        abbreviated.setAccessible(true);
        String root="out/mobile/", tables=System.getProperty("tables","data/")+"/";
        Decoder d=new Decoder(CompareModel.map(root+"pinyin.yym"),CompareModel.map("out/data/joins.bin"),
            new FileInputStream(root+"syllables.txt"),new FileInputStream(root+"follow.tsv"));
        d.loadContext(new FileInputStream("data/qwen-context.tsv"));
        d.loadLanguage(CompareModel.map(tables+"pairs.bin"));
        d.loadTriples(CompareModel.map(tables+"triples.bin"));
        if(Files.isRegularFile(Paths.get(tables+"sentence.bin"))){
            Decoder.class.getMethod("loadSentence",java.nio.ByteBuffer.class).invoke(d,CompareModel.map(tables+"sentence.bin"));
            Decoder.class.getMethod("loadAssociations",java.nio.ByteBuffer.class).invoke(d,CompareModel.map(tables+"association.bin"));
            if(Files.isRegularFile(Paths.get(tables+"gap.bin")))
                Decoder.class.getMethod("loadGap",java.nio.ByteBuffer.class).invoke(d,CompareModel.map(tables+"gap.bin"));
            if(Files.isRegularFile(Paths.get(tables+"usage.bin")))
                Decoder.class.getMethod("loadUsage",java.nio.ByteBuffer.class).invoke(d,CompareModel.map(tables+"usage.bin"));
        }
        int cap=Integer.getInteger("limit",6);
        for(String file:args){
            int hit=0,tail=0,search=0,limited=0,missing=0;
            for(String line:Files.readAllLines(Paths.get(file))){
                if(line.isEmpty()||line.startsWith("#"))continue;
                String[] cols=line.split("\t");
                String keys=Decoder.digits(cols[0]), answer=cols[1];
                int rank=0;
                List<Decoder.Word> result=d.lookup(keys,"","");
                for(int i=0;i<result.size();i++){
                    Decoder.Word w=result.get(i);
                    if(w.used==keys.length()&&w.text.equals(answer)){rank=i+1;break;}
                }
                if(rank>0&&rank<=20)hit++;
                else if(rank>20)tail++;
                else if(reachable(d,keys,answer,cap))search++;
                else if(reachable(d,keys,answer,64))limited++;
                else missing++;
            }
            System.out.printf("%s top20=%d tail=%d search=%d limited=%d index=%d%n",
                file,hit,tail,search,limited,missing);
        }
    }
}
