using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;

namespace Yuyan;

internal sealed class Lexicon
{
    internal static readonly Lexicon Instance = new();
    private static string FileName(string name) => Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "data", name);
    private readonly ulong[] pairs;
    private readonly int[] frequency;
    private readonly int[] pairStart=new int[65537];
    private readonly Dictionary<string, string[]> english = new(StringComparer.Ordinal);
    private readonly Lazy<string[]> components = new(() => File.ReadAllLines(FileName("components.tsv")));
    private readonly Dictionary<string,string[]> symbols = new();
    internal Lexicon()
    {
        var bytes=File.ReadAllBytes(FileName("joins.bin"));
        int count=bytes.Length/12;
        pairs=new ulong[count];frequency=new int[count];
        Buffer.BlockCopy(bytes,0,pairs,0,count*8);
        Buffer.BlockCopy(bytes,count*8,frequency,0,count*4);
        int p=0;
        for(int i=0;i<pairStart.Length;i++)
        {
            while(p<pairs.Length && (pairs[p]>>16)<(uint)i)p++;
            pairStart[i]=p;
        }
        foreach (var line in File.ReadLines(FileName("english.tsv")))
        {
            var cols=line.Split('\t');
            if (cols.Length>1) english[cols[0]]=cols.Skip(1).ToArray();
        }
        foreach (var line in File.ReadLines(FileName("symbols.tsv")))
        {
            var cols=line.Split('\t');
            if (cols.Length>1 && !line.StartsWith("#")) symbols[cols[0]]=cols.Skip(1).ToArray();
        }
    }

    internal IEnumerable<string> English(string key) => english.TryGetValue(key,out var list) ? list : Array.Empty<string>();
    internal IEnumerable<string> Symbols(string key) => symbols.TryGetValue(key,out var list) ? list : Array.Empty<string>();
    internal IEnumerable<string> Components(string key)
    {
        if (key.Length==0) return Array.Empty<string>();
        string[] lines=components.Value;
        int position=Array.BinarySearch(lines,key+"\t",StringComparer.Ordinal);
        if (position<0)position=~position;
        if(position<lines.Length && lines[position].StartsWith(key+"\t",StringComparison.Ordinal))
            return lines[position].Split('\t').Skip(1);
        return Array.Empty<string>();
    }

    private int Count(string value)
    {
        ulong packed=0;
        foreach (char c in value) packed=(packed<<16) | c;
        int index=Array.BinarySearch(pairs,packed);
        return index<0 ? 0 : frequency[index];
    }

    internal bool Known(string value) => Count(value)>0;

    internal int PairFrequency(char left,char right)
    {
        // Bigram lookups are frequent during sentence generation. Restrict
        // the binary search to this first character's contiguous range.
        int lo=pairStart[left],hi=pairStart[left+1]-1;
        while(lo<=hi)
        {
            int index=(lo+hi)>>1;
            char ch=(char)pairs[index];
            if(ch==right)return frequency[index];
            if(ch<right)lo=index+1;else hi=index-1;
        }
        return 0;
    }

    private static readonly string[] Durations={"秒钟","分钟","小时","星期","个月","季度","世纪"};
    private static readonly string[] Later={"以后","稍后","回头","明天","后天","下次","一会","待会","过会","改天"};

    // Conservative local boundary changes. Preserve longer dictionary
    // entries and always retain the complete native sentence as a fallback.
    internal string PreferEnding(string original,string[] parts,List<Choice> local)
    {
        int n=original.Length;
        string pair=original.Substring(n-2),head=original.Substring(0,n-2);
        int previous=Count(pair);
        // A free sentence-final particle is a separate syllable. Do not
        // split classifier phrases, reduplications or bound lexical endings.
        if (parts[n-1]=="ba" && pair[1]=='把' && (previous==0 || "去来你我他她".Contains(pair[0])))
            return original.Substring(0,n-1)+"吧";
        if (parts[n-1]=="ma" && pair[1]=='妈' && "他她你我".Contains(pair[0]))
            return original.Substring(0,n-1)+"吗";
        if (local.Count==0)return "";
        // A duration followed by a time marker or a deferred action.
        if (parts[n-2]=="hou" && pair[0]!='后' && Durations.Any(d=>head.EndsWith(d,StringComparison.Ordinal)))
        {
            var after=local.FirstOrDefault(c=>c.Text.Length==2 && c.Text[0]=='后' && Known(c.Text));
            if (after!=null)return head+after.Text;
        }
        var top=local[0].Text;
        if (parts[n-2]=="zai" && pair[0]=='在' && top.Length==2 && top[0]=='再' && top[1]==pair[1] &&
            Later.Any(d=>head.EndsWith(d,StringComparison.Ordinal)))return head+top;
        if (top.Length==2 && top!=pair && top[0]==pair[0] && previous==0 && Count(top)>=30000 &&
            !"的了吧吗呢啦呀啊着过地得上下来去里外中前后我你他她它们".Contains(pair[1]))
            return head+top;
        return "";
    }

    internal int Join(string prefix,IReadOnlyList<Choice> choices,int syllables)
    {
        if(prefix.Length<2 || syllables<1 || syllables>2 || choices.Count<2 ||
            choices[0].Text.Length!=syllables || choices[0].Index<0) return 0;
        for(int n=Math.Min(prefix.Length,4-syllables);n>0;n--)
        {
            string start=prefix.Substring(prefix.Length-n);
            int pick=0;
            double original=Count(start+choices[0].Text);
            double threshold=Math.Max(original*5, n==1 && syllables==1 ? 80000 : 9000);
            for(int i=1;i<choices.Count && i<24;i++)
            {
                var c=choices[i];
                if(c.Index<0||c.Text.Length!=syllables)continue;
                double score=Count(start+c.Text)/(1+i*.06);
                if(score>threshold){ threshold=score; pick=i; }
            }
            if(pick>0 || original>10000) return pick;
        }
        return 0;
    }

    [DllImport("kernel32.dll",CharSet=CharSet.Unicode)]
    private static extern int LCMapStringEx(string locale,uint flags,string src,int length,StringBuilder dest,
        int size,IntPtr version,IntPtr reserved,IntPtr sort);
    internal static string Traditional(string src)
    {
        if (string.IsNullOrEmpty(src)) return src;
        var buf=new StringBuilder(src.Length*2+2);
        int n=LCMapStringEx("zh-CN",0x04000000,src,src.Length,buf,buf.Capacity,IntPtr.Zero,IntPtr.Zero,IntPtr.Zero);
        return n>0 ? buf.ToString() : src;
    }
}
