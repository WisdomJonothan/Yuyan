using System;
using System.IO;

namespace Yuyan;

// The tables use exactly the mobile little-endian YYB1 / YYT1 format.
// The caller supplies the sentence being converted, never editor contents.
internal sealed class Collocations
{
    internal static readonly Collocations Shared=new();
    private const int Start=8+4*65537;
    private readonly byte[] pairs=Table("Yuyan.Pairs.bin",4,0x31425959);
    private readonly byte[] triples=Table("Yuyan.Triples.bin",5,0x31545959);

    private static byte[] Table(string name,int stride,int magic)
    {
        using var data=typeof(Collocations).Assembly.GetManifestResourceStream(name);
        using var reader=new BinaryReader(data);
        var bytes=reader.ReadBytes(checked((int)data.Length));
        if (bytes.Length<Start || BitConverter.ToInt32(bytes,0)!=magic ||
            bytes.Length-Start!=(long)stride*BitConverter.ToInt32(bytes,4))
            throw new InvalidDataException("语燕搭配词表格式错误。");
        return bytes;
    }

    private static int Locate(byte[] data,int stride,char row,uint key)
    {
        int lo=BitConverter.ToInt32(data,8+4*row), hi=BitConverter.ToInt32(data,12+4*row)-1;
        while(lo<=hi)
        {
            int middle=(lo+hi)/2,pos=Start+stride*middle;
            uint current=stride==4 ? BitConverter.ToUInt16(data,pos) : BitConverter.ToUInt32(data,pos);
            if (current==key)return pos;
            if (current<key)lo=middle+1;
            else hi=middle-1;
        }
        return -1;
    }

    internal double Step(char a,char b,char c)
    {
        int p=Locate(pairs,4,b,c);
        double score=p<0 ? -2 : c==2 ? Math.Max(-3,Math.Min(3,(pairs[p+3]-pairs[p+2])/16.0))
            : Math.Max(-2,Math.Min(4.5,(.5*pairs[p+3]-pairs[p+2])/16+2));
        if (a!=0)
        {
            int q=Locate(triples,5,a,((uint)b<<16)|c);
            if (q>=0)score+=triples[q+4]/32.0;
        }
        return score;
    }

    internal double Score(string text)
    {
        double score=0;
        char a='\0', b=(char)1;
        for(int i=0;i<=text.Length;i++)
        {
            char c=i==text.Length ? (char)2 : text[i];
            score+=Step(a,b,c);
            a=b;b=c;
        }
        return score;
    }

    // Search the existing sorted table for the most likely next character
    // after a pair. Estimate P(c|ab) from P(c|b) and the stored triple lift.
    // End-of-utterance evidence favours complete responses over fragments.
    internal char Ending(char a,char b,Func<char,bool> allowed=null)
    {
        uint prefix=(uint)b<<16;
        int lo=BitConverter.ToInt32(triples,8+4*a), stop=BitConverter.ToInt32(triples,12+4*a);
        int hi=stop;
        while(lo<hi)
        {
            int mid=(lo+hi)>>1;
            if(BitConverter.ToUInt32(triples,Start+5*mid)<prefix)lo=mid+1;
            else hi=mid;
        }
        int best=allowed==null ? -108 : -196;
        char result='\0';
        for(int i=lo;i<Math.Min(stop,lo+256);i++)
        {
            int pos=Start+5*i;
            uint code=BitConverter.ToUInt32(triples,pos);
            if(code>>16!=b)break;
            char c=(char)code;
            if(!Prediction.Han(c) || allowed!=null && !allowed(c))continue;
            int index=Locate(pairs,4,b,c);
            if(index<0)continue;
            int probability=triples[pos+4]-2*pairs[index+2];
            if(probability<best)continue;
            int end=Locate(pairs,4,c,2);
            if(end<0)continue;
            int bonus=Locate(triples,5,b,((uint)c<<16)|2);
            int ending=(bonus>=0 ? triples[bonus+4]/2 : 0)-pairs[end+2];
            if(allowed==null && ending < -32)continue;
            int score=probability+ending;
            if(score>best){best=score;result=c;}
        }
        return result;
    }
}
