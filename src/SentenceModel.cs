using System;
using System.IO;

namespace Yuyan;

// Character GRU exported by scripts/sentence.py. All weights are immutable,
// local, and shared. A scorer stores only prefixes of the active composition.
internal sealed class SentenceModel
{
    private const int V=6144,H=64,Gates=3*H;
    private const int Common=2560;
    private const int Start=1,End=2;
    private readonly ushort[] vocabulary=new ushort[65536];
    private readonly float[] bias,weights,recurrent,input,output;
    private readonly byte[] links;
    internal bool HasAssociations=>links!=null;
    internal static readonly SentenceModel Shared=Load();

    private static SentenceModel Load()
    {
        using var stream=typeof(SentenceModel).Assembly.GetManifestResourceStream("Yuyan.Sentence.bin");
        using var associations=typeof(SentenceModel).Assembly.GetManifestResourceStream("Yuyan.Association.bin");
        return stream==null ? null : new SentenceModel(stream,associations);
    }

    internal SentenceModel(Stream stream,Stream associations=null)
    {
        using var reader=new BinaryReader(stream);
        if(reader.ReadUInt32()!=0x314E5959 || reader.ReadUInt32()!=V ||
            reader.ReadUInt32()!=H || reader.ReadUInt32()!=1)
            throw new InvalidDataException("整句评分模型不兼容。");
        for(ushort i=0;i<V;i++)
        {
            ushort code=reader.ReadUInt16();
            if(i<3 ? code!=i : code<3 || vocabulary[code]!=0)
                throw new InvalidDataException("整句评分字表损坏。");
            vocabulary[code]=i;
        }
        float[] Read(int count)
        {
            var row=new float[count];
            for(int i=0;i<count;i++)
            {
                row[i]=reader.ReadSingle();
                if(float.IsNaN(row[i]) || float.IsInfinity(row[i]))
                    throw new InvalidDataException("整句评分参数损坏。");
            }
            return row;
        }
        float[] Rows(int columns)
        {
            var scale=Read(V);
            var data=reader.ReadBytes(V*columns);
            if(data.Length!=V*columns)throw new EndOfStreamException();
            var values=new float[data.Length];
            for(int row=0,pos=0;row<V;row++)
            for(int j=0;j<columns;j++,pos++)
                values[pos]=scale[row]*unchecked((sbyte)data[pos]);
            return values;
        }
        bias=Read(V);
        weights=Read(Gates*H);
        recurrent=Read(Gates);
        input=Rows(Gates);
        output=Rows(H);
        if(stream.ReadByte()!=-1)throw new InvalidDataException("整句评分模型长度错误。");
        if(associations!=null)
        {
            using var table=new BinaryReader(associations);
            if(table.ReadUInt32()!=0x31535959 || table.ReadUInt32()!=Common)
                throw new InvalidDataException("字间关联表不兼容。");
            links=table.ReadBytes(Common*Common/2);
            if(links.Length!=Common*Common/2 || associations.ReadByte()!=-1)
                throw new InvalidDataException("字间关联表长度错误。");
        }
    }

    // Directed, nonadjacent character pairs share the GRU vocabulary.
    // Consecutive characters already have their own score in Collocations.
    internal double Association(string text)
    {
        if(links==null)return 0;
        int total=0;
        for(int i=0;i+2<text.Length;i++)
        {
            int a=vocabulary[text[i]];
            if(a<3 || a>=Common)continue;
            int row=a*Common/2;
            for(int j=i+2;j<text.Length;j++)
            {
                int b=vocabulary[text[j]];
                if(b<3 || b>=Common)continue;
                int pair=links[row+(b>>1)];
                total+=((b&1)==0 ? pair&15 : pair>>4)-7;
            }
        }
        return total*.25;
    }

    private static float Dot(float[] a,int p,float[] b,int q)
    {
        float x=0,y=0,z=0,w=0;
        for(int end=p+H;p<end;p+=4,q+=4)
        {
            x+=a[p]*b[q];y+=a[p+1]*b[q+1];
            z+=a[p+2]*b[q+2];w+=a[p+3]*b[q+3];
        }
        return (x+y)+(z+w);
    }
    private static float Sigmoid(float x)=>(float)(1/(1+Math.Exp(-x)));
    private void Step(float[] states,int parent,int token,int child,float[] gates)
    {
        for(int i=0;i<Gates;i++)gates[i]=Dot(weights,i*H,states,parent)+recurrent[i];
        int offset=token*Gates;
        for(int i=0;i<H;i++)
        {
            float r=Sigmoid(input[offset+i]+gates[i]);
            float z=Sigmoid(input[offset+H+i]+gates[H+i]);
            float n=(float)Math.Tanh(input[offset+2*H+i]+r*gates[2*H+i]);
            states[child+i]=z*states[parent+i]+(1-z)*n;
        }
    }
    private float Next(float[] states,int parent,int token)=>
        Dot(output,token*H,states,parent)+bias[token]-(token==0 ? 5 : 0);

    internal bool Known(char c)=>vocabulary[c]!=0;

    internal sealed class Scorer
    {
        // A contiguous prefix tree keeps the inner loop allocation-free.
        // Even twenty completely different 24-syllable sentences fit.
        private const int Limit=512;
        private readonly SentenceModel model;
        private readonly float[] states=new float[Limit*H],gates=new float[Gates];
        private readonly int[] first=new int[Limit],next=new int[Limit],tokens=new int[Limit];
        private readonly double[] sum=new double[Limit];
        private int count=1;
        internal Scorer(SentenceModel model)
        {
            this.model=model;
            model.Step(states,H,Start,0,gates);
        }
        internal void Clear()
        {
            if(count==1)return;
            Array.Clear(first,0,count);
            Array.Clear(next,0,count);
            Array.Clear(tokens,0,count);
            Array.Clear(sum,0,count);
            Array.Clear(states,H,(count-1)*H);
            Array.Clear(gates,0,gates.Length);
            count=1;
        }
        internal double Score(string text)
        {
            if(text.Length>24)throw new ArgumentOutOfRangeException(nameof(text));
            if(count+text.Length>Limit)Clear();
            int parent=0;
            foreach(char c in text)
            {
                int token=model.vocabulary[c], child=first[parent];
                while(child!=0 && tokens[child]!=token)child=next[child];
                if(child==0)
                {
                    child=count++;
                    next[child]=first[parent];first[parent]=child;
                    tokens[child]=token;
                    sum[child]=sum[parent]+model.Next(states,parent*H,token);
                    model.Step(states,parent*H,token,child*H,gates);
                }
                parent=child;
            }
            return sum[parent]+model.Next(states,parent*H,End);
        }
    }
}
