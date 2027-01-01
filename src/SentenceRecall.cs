using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;

namespace Yuyan;

// Search for a different reading of one or two adjacent characters without
// starting another Rime conversion. The only shared data are the shipped
// dictionaries. Cached scores belong to one engine and one composition.
internal sealed class SentenceRecall
{
    private static readonly Dictionary<string,string> readings=new(StringComparer.Ordinal);
    private static readonly Dictionary<string,HashSet<char>> prefixes=new(StringComparer.Ordinal);
    private static readonly List<int[]> spellings=new() {new int[27]};
    private readonly Lexicon lexicon=Lexicon.Instance;
    private readonly Collocations language=Collocations.Shared;
    static SentenceRecall()
    {
        using var stream=typeof(SentenceRecall).Assembly.GetManifestResourceStream("Yuyan.Readings.tsv");
        using var reader=new StreamReader(stream,Encoding.UTF8);
        string line;
        while((line=reader.ReadLine())!=null)
        {
            var parts=line.Split('\t');
            if(parts.Length!=2)continue;
            readings.Add(parts[0],parts[1]);
            int node=0;
            foreach(char c in parts[0])
            {
                if(spellings[node][c-'a']==0)
                {
                    spellings[node][c-'a']=spellings.Count;
                    spellings.Add(new int[27]);
                }
                node=spellings[node][c-'a'];
            }
            spellings[node][26]=1;
            for(int i=1;i<parts[0].Length;i++)
            {
                string partial=parts[0].Substring(0,i);
                if(!prefixes.TryGetValue(partial,out var letters))prefixes.Add(partial,letters=new());
                letters.UnionWith(parts[1]);
            }
        }
    }

    private sealed class Window
    {
        internal ulong Left;
        internal uint Right;
        internal string Current,Next;
        internal Edit[] Changes;
    }
    private readonly Window[] windows=new Window[24];
    private readonly SentenceModel.Scorer scorer=SentenceModel.Shared==null ? null :
        new SentenceModel.Scorer(SentenceModel.Shared);
    internal void Clear()
    {
        Array.Clear(windows,0,windows.Length);
        scorer?.Clear();
        Array.Clear(cacheKey,0,cacheKey.Length);
        Array.Clear(cacheScore,0,cacheScore.Length);
    }

    internal static bool Matches(string[] units,int start,string word)
    {
        if(start<0 || start+word.Length>units.Length)return false;
        for(int i=0;i<word.Length;i++)
            if(!readings.TryGetValue(units[start+i],out string letters) || letters.IndexOf(word[i])<0)
                return false;
        return true;
    }

    internal static bool Matches(string unit,char c)=>
        readings.TryGetValue(unit,out string letters) && letters.IndexOf(c)>=0;
    internal static bool FullSyllable(string unit)=>readings.ContainsKey(unit);
    internal static int Branch(int node,char c)=>c>='a' && c<='z' ? spellings[node][c-'a'] : 0;
    internal static bool Terminal(int node)=>spellings[node][26]!=0;

    internal static bool Begins(string prefix,char c)=>
        prefixes.TryGetValue(prefix,out var letters) && letters.Contains(c);

    internal static char Ending(string unit,char a,char b)=>
        prefixes.TryGetValue(unit,out var letters) ? Collocations.Shared.Ending(a,b,letters.Contains) : '\0';

    // Reuse exactly matched triples during this composition only.
    // A collision just replaces one entry. All keys use a nonzero c.
    private readonly ulong[] cacheKey=new ulong[4096];
    private readonly double[] cacheScore=new double[4096];
    private double Transition(char a,char b,char c)
    {
        ulong key=((ulong)a<<32)|((ulong)b<<16)|c;
        int pos=(a*101+b*31+c)&4095;
        if(cacheKey[pos]==key)return cacheScore[pos];
        cacheKey[pos]=key;
        int count=lexicon.PairFrequency(b,c);
        return cacheScore[pos]=language.Step(a,b,c)+(count>0 ? 1+.3*Math.Log(count/1200.0) : 0);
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

    // Recheck only promising local changes on page one. Both the cheap
    // neighbouring-character score and the whole-sentence model must
    // agree. No word added by a pin, explicit choice or prior promotion
    // can be displaced here. Neither hidden state nor text leaves the app.
    private void Recheck(List<Choice> result,string[] parts)
    {
        string head=result[0].Text;
        if(scorer==null || head.Length<4)return;
        int best=0,alternate=0,consensus=0;
        double required=4.5;
        double improvement=3,reserve=2.25,baseline=double.NaN,related=double.NaN;
        for(int i=1;i<Math.Min(Engine.PageSize,result.Count);i++)
        {
            var item=result[i];
            if(item.Index<0 && item.Index!=Choice.Variant && item.Index!=Choice.Sentence)continue;
            string text=item.Text;
            if(text.Length!=head.Length || !text.All(Prediction.Han))continue;
            int first=0,last=head.Length-1;
            while(first<head.Length && head[first]==text[first])first++;
            if(first==head.Length)continue;
            while(head[last]==text[last])last--;
            if(last-first>1)continue;
            var change=new Edit(first,text[first],last==first ? '\0' : text[last],0);
            if(Protect(head,change) || !Matches(parts,first,text.Substring(first,last-first+1)) ||
                !SentenceModel.Shared.Known(head[first]) || !SentenceModel.Shared.Known(head[last]) ||
                !SentenceModel.Shared.Known(text[first]) || !SentenceModel.Shared.Known(text[last]))continue;
            int before=0,after=0;
            for(int j=Math.Max(0,first-1);j<=last && j+1<head.Length;j++)
            {
                before=Math.Max(before,lexicon.PairFrequency(head[j],head[j+1]));
                after=Math.Max(after,lexicon.PairFrequency(text[j],text[j+1]));
            }
            // Avoid destroying an established word. A one-character
            // change can also turn a name into a more frequent homophone.
            bool weaker=before>10000 && after*4.0<before;
            bool keepPair=weaker && (first!=last || after*16.0<=before) ||
                first==last && (before>0 && after==0 || before>50000 && after>2.0*before);
            double gain=language.Score(text,first,last+2)-language.Score(head,first,last+2);
            if(double.IsNaN(related))related=SentenceModel.Shared.Association(head);
            double context=SentenceModel.Shared.Association(text)-related;
            double support=gain+.6*context;
            bool strong=!weaker && support>=2.5;
            // An extra chance for a spelling supported by both models.
            // Changing two characters or breaking a frequent pair needs
            // positive local evidence even when the sentence score is high.
            bool eligible=!keepPair && (strong || support>=1 && gain>=0 && (first==last && !weaker || gain>=1.5))
                && !(before>10000 && after>5.0*before && gain<3);
            // A frequent pair can straddle two words, e.g. 信贷 in
            // 把信带过来. Reconsider it only with independent evidence
            // from the surrounding words, local transitions and the GRU.
            bool agreement=gain>=.25 && context>0 && support>=2 && (!weaker || context>=2);
            if(!eligible && !agreement)continue;
            if(double.IsNaN(baseline))baseline=scorer.Score(head);
            double delta=scorer.Score(text)-baseline;
            if(agreement && delta>=.5)
            {
                double combined=support+.7*delta-.2*(i-1);
                if(combined>required){required=combined;consensus=i;}
            }
            if(!eligible || delta<.75)continue;
            double score=.35*(delta+gain)+.6*context-.1*Math.Max(0,i-1);
            if(strong && delta>=1 && score>improvement){ improvement=score;best=i; }
            if(score>reserve && gain>=0 && (first==last || gain>=1.5 && (before==0 || after>0)))
            {reserve=score;alternate=i;}
        }
        if(best==0)best=alternate!=0 ? alternate : consensus;
        if(best==0)return;
        var promoted=result[best];
        result.RemoveAt(best);
        result.Insert(0,promoted);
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
            string current=alphabet[i],next=i+1<length ? alphabet[i+1] : "";
            // The pair/triple scores for either edit only depend on this
            // six-character window and the two current readings. Rime can
            // re-segment earlier text, so verify all of it on every hit.
            ulong leftKey=((ulong)a<<48)|((ulong)b<<32)|((ulong)c<<16)|d;
            uint rightKey=((uint)e<<16)|f;
            var saved=windows[i];
            if(saved!=null && saved.Left==leftKey && saved.Right==rightKey &&
               saved.Current==current && saved.Next==next)
            {
                proposed.AddRange(saved.Changes);
                continue;
            }
            int from=proposed.Count;
            double baseline=prefix[Math.Min(length+1,i+3)]-prefix[i];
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
            var changes=new Edit[proposed.Count-from];
            proposed.CopyTo(from,changes,0,changes.Length);
            windows[i]=new Window{ Left=leftKey,Right=rightKey,Current=current,Next=next,Changes=changes };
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
        if(allowPromotion && result[0]==choices[0])Recheck(result,parts);
        return result;
    }
}
