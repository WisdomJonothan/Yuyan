using System;
using System.Collections.Generic;
using System.Linq;

namespace Yuyan;

internal sealed partial class Engine
{
    // Only explicitly selected short words can affect a larger phrase.
    // In particular never use the previous sentence or implicit Tab picks.
    private readonly Dictionary<string,string> selectedWords=new(StringComparer.Ordinal);
    private void RememberForSentences(string code,string value)
    {
        if(!settings.Remember)return;
        if(selectedWords.Count>=128)selectedWords.Clear();
        selectedWords[code.Replace("'","")]=value;
    }

    private bool CrossesWord(string original,int at,int count)
    {
        int end=at+count;
        for(int n=3;n<=4;n++)
        for(int i=Math.Max(0,at-n+1);i<end && i+n<=original.Length;i++)
            if((i<at || i+n>end) && lexicon.Known(original.Substring(i,n)))return true;
        // Also avoid splitting a strong adjacent word to make a new one.
        int prior=count==2 ? lexicon.PairFrequency(original[at],original[at+1]) : 0;
        int left=at>0 ? lexicon.PairFrequency(original[at-1],original[at]) : 0;
        int right=end<original.Length ? lexicon.PairFrequency(original[end-1],original[end]) : 0;
        return Math.Max(left,right)>Math.Max(30000,3.0*prior);
    }

    private void ApplyPreferredWords(string[] parts)
    {
        if(Choices.Count==0 || Choices[0].Text.Length!=parts.Length ||
           !Choices[0].Text.All(Prediction.Han) || Raw.Replace("'","")!=string.Concat(parts))return;
        string head=Choices[0].Text,sentence=head;
        int occupied=0;
        double lexicalDifference=0;
        bool protect=false;
        for(int n=Math.Min(4,parts.Length-1);n>=2;n--)
        for(int at=0;at+n<=parts.Length;at++)
        {
            int mask=((1<<n)-1)<<at;
            if((occupied&mask)!=0)continue;
            string code=string.Join("",parts,at,n);
            string key="0/"+code, word=null;
            if(!settings.Pins.TryGetValue(key,out word) &&
               !(settings.Remember && selectedWords.TryGetValue(code,out word)) && settings.Learn)
                word=learned.Find(key) ?? learned.Find("0/"+string.Join("'",parts,at,n));
            if(word==null || word.Length!=n || !word.All(Prediction.Han))continue;
            occupied|=mask;
            if(string.CompareOrdinal(head,at,word,0,n)==0)continue;
            protect|=CrossesWord(head,at,n) || !SentenceRecall.Matches(parts,at,word);
            // The choice itself is known. Compare its fit with the rest of
            // the sentence without penalising a rare name's internal pairs.
            for(int i=1;i<n;i++)
                lexicalDifference+=Collocations.Shared.Step('\0',head[at+i-1],head[at+i])-
                    Collocations.Shared.Step('\0',word[i-1],word[i]);
            sentence=sentence.Remove(at,n).Insert(at,word);
        }
        if(head==sentence)return;
        if(otherOrder==null){otherOrder=Choices;otherSource=Source;Choices=new List<Choice>(Choices);}
        Choices.RemoveAll(c=>c.Text==sentence);
        bool suggest=protect ||
            Collocations.Shared.Score(head)-Collocations.Shared.Score(sentence)-lexicalDifference>1;
        Choices.Insert(suggest ? 1 : 0,new Choice(sentence,Choice.Preferred));
        Source=suggest ? "个人词 2" : "个人词";
    }
}
