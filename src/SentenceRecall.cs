using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;

namespace Yuyan;

// Search for a different reading of one or two adjacent characters without
// starting another Rime conversion. Inputs and proposed sentences live only
// for this call. The only shared data are the shipped dictionaries.
internal sealed class SentenceRecall
{
    internal static readonly SentenceRecall Shared=new();
    private readonly Dictionary<string,string> readings=new(StringComparer.Ordinal);
    private readonly Lexicon lexicon=Lexicon.Instance;
    private readonly Collocations language=Collocations.Shared;
    private SentenceRecall()
    {
        using var stream=typeof(SentenceRecall).Assembly.GetManifestResourceStream("Yuyan.Readings.tsv");
        using var reader=new StreamReader(stream,Encoding.UTF8);
        string line;
        while((line=reader.ReadLine())!=null)
        {
            var parts=line.Split('\t');
            if(parts.Length==2)readings.Add(parts[0],parts[1]);
        }
    }

    private double Transition(char a,char b,char c)
    {
        int count=lexicon.PairFrequency(b,c);
        return language.Step(a,b,c)+(count>0 ? 1+.3*Math.Log(count/1200.0) : 0);
    }

    private readonly struct Edit
    {
        internal readonly int Start;
        internal readonly char First,Second;
        internal readonly double Score;
        internal Edit(int start,char first,char second,double score)
        { Start=start;First=first;Second=second;Score=score; }
        internal string Apply(string source)
        {
            char[] text=source.ToCharArray();
            text[Start]=First;
            if(Second!=0)text[Start+1]=Second;
            return new string(text);
        }
    }

    private bool Protect(string original,Edit edit)
    {
        int left=edit.Start,right=left+(edit.Second==0 ? 1 : 2);
        // Resist changing pronouns or grammatical particles on corpus
        // frequency alone. Preserve established longer words and names.
        for(int at=left;at<right;at++)
            if("他她它的地得们了着过后".Contains(original[at]))return true;
        for(int n=3;n<=4;n++)
        for(int at=Math.Max(0,left-n+1);at<right && at+n<=original.Length;at++)
            if(lexicon.Known(original.Substring(at,n)))return true;
        return false;
    }

    internal List<Choice> Expand(string[] parts,List<Choice> choices,bool allowPromotion)
    {
        string original=choices[0].Text;
        int length=original.Length;
        // Native engines occasionally offer many complete homophones.
        // Do not push any of those out of the first four pages.
        for(int i=Engine.PageSize;i<Math.Min(20,choices.Count);i++)
            if(choices[i].Text.Length==length)return null;
        var alphabet=new string[length];
        for(int i=0;i<length;i++)
            if(!readings.TryGetValue(parts[i],out alphabet[i]))return null;
        if(length==4 && lexicon.Known(original))return null;
        char Get(int k)=>k<0 ? (char)(k+2) : k>=length ? (char)2 : original[k];
        // An edit affects only transitions into the changed span and up to
        // two positions after it. Reuse the original scores across proposals.
        var prefix=new double[length+2];
        for(int i=0;i<=length;i++)
            prefix[i+1]=prefix[i]+Transition(Get(i-2),Get(i-1),Get(i));
        var proposed=new List<Edit>(length*14);
        for(int i=0;i<length;i++)
        {
            char a=Get(i-2), b=Get(i-1), c=Get(i), d=Get(i+1), e=Get(i+2), f=Get(i+3);
            double baseline=prefix[Math.Min(length+1,i+3)]-prefix[i];
            string current=alphabet[i],next=i+1<length ? alphabet[i+1] : "";
            for(int j=0;j<Math.Min(current.Length,14);j++)
            {
                char x=current[j];
                if(x==c)continue;
                double left=Transition(a,b,x);
                double score=left+Transition(b,x,d)+(d==2 ? 0 : Transition(x,d,e))-baseline;
                proposed.Add(new Edit(i,x,'\0',score-.45*j));
                // Also try two common syllables across a word boundary,
                // but require supporting context when the pair isn't a word.
                for(int k=0;k<Math.Min(next.Length,14);k++)
                {
                    char y=next[k];
                    if(y==d)continue;
                    bool phrase=lexicon.PairFrequency(x,y)>0;
                    if(!phrase && (j>=3 || k>=3))continue;
                    double pair=left+Transition(b,x,y)+Transition(x,y,e)+(e==2 ? 0 : Transition(y,e,f));
                    pair-=prefix[Math.Min(length+1,i+4)]-prefix[i];
                    if(!phrase && pair<1)continue;
                    proposed.Add(new Edit(i,x,y,pair-.15*(j+k)-.6));
                }
            }
        }
        proposed.Sort((a,b)=>b.Score.CompareTo(a.Score));
        if(proposed.Count==0 || proposed[0].Score < -6)return null;
        var result=new List<Choice>(choices);
        var used=new bool[Math.Min(24,proposed.Count)];
        // Reserve #1 and #2. Every complete sentence on the original
        // first page must remain on it, even if a stronger variant arrives.
        int insertion=Math.Min(2,result.Count);
        for(int k=insertion;k<Engine.PageSize && k<result.Count;k++)
        {
            if(result[k].Text.Length!=length)continue;
            var existing=result[k];
            result.RemoveAt(k);result.Insert(insertion++,existing);
        }
        int occupied=0;
        var joint=new List<string>();
        // Independent edits at least three positions apart have disjoint
        // transition windows. Reserve at most two later slots for them.
        for(int i=0;i<Math.Min(4,used.Length) && joint.Count<2;i++)
        for(int j=i+1;j<Math.Min(6,used.Length) && joint.Count<2;j++)
        {
            var a=proposed[i];var b=proposed[j];
            if(b.Score < -3.5 || a.Score+b.Score < -5)break;
            if(a.Start+(a.Second==0 ? 3 : 4)>b.Start && b.Start+(b.Second==0 ? 3 : 4)>a.Start)continue;
            string joined=b.Apply(a.Apply(original));
            if(!choices.Any(c=>c.Text==joined))joint.Add(joined);
        }
        for(int page=0;page<4;page++)
        {
            if(page>0) insertion=Math.Min(result.Count,page*Engine.PageSize+2);
            int before=insertion;
            int slots=(page==0 ? Engine.PageSize-insertion : 3);
            if(page>=2 && joint.Count>page-2)
            {
                result.Insert(insertion++,new Choice(joint[page-2],Choice.Variant));
                slots--;
            }
            for(int index=0;index<used.Length && slots>0;index++)
            {
                if(used[index])continue;
                var edit=proposed[index];
                if(edit.Score < (page==0 ? Math.Max(-3,proposed[0].Score-5) : -8))break;
                int mask=(edit.Second==0 ? 1 : 3)<<edit.Start;
                if(page==0 && (occupied&mask)!=0 && edit.Score<0)continue;
                used[index]=true;
                string candidate=edit.Apply(original);
                if(result.Any(c=>c.Text==candidate))continue;
                result.Insert(insertion++,new Choice(candidate,Choice.Variant));
                occupied|=mask;
                slots--;
            }
            if(page==0 && before>2 && insertion>before)
            {
                var first=result.GetRange(before,insertion-before);
                result.RemoveRange(before,insertion-before);
                result.InsertRange(2,first);
            }
        }
        if(result.Count==choices.Count)return null;
        // A large gain and a clear lead over the next independent reading
        // are both required. The displaced head stays immediately at #2.
        if(allowPromotion && proposed.Count>1 && proposed[0].Score>=8 &&
            proposed[0].Score-proposed[1].Score>=4 && !Protect(original,proposed[0]))
        {
            string change=proposed[0].Apply(original);
            int rank=result.FindIndex(c=>c.Text==change && c.Index==Choice.Variant);
            if(rank>0 && rank<Engine.PageSize)
            {
                var best=result[rank];
                result.RemoveAt(rank);
                result.Insert(0,best);
            }
        }
        return result;
    }
}
