using System;
using System.Linq;

namespace Yuyan;

internal sealed partial class Engine
{
    // Only try a swap when an interior syllable is incomplete. Check all
    // possible spellings locally before issuing at most one native lookup.
    // The composition and the user's normal numbered choices stay intact.
    private string RepairSpelling(string[] parts)
    {
        if(Raw.Length<6 || Raw.Length>36 || parts.Length<3 || parts.Length>16 ||
           Raw.IndexOf('\'')>=0 || Raw!=string.Concat(parts))return "";
        int at=0,position=0;
        while(at<parts.Length && SentenceRecall.FullSyllable(parts[at]))
            position+=parts[at++].Length;
        if(at>=parts.Length-1)return "";
        char[] letters=Raw.ToCharArray();
        int[] cost=new int[letters.Length+1];
        int Parse()
        {
            for(int i=1;i<cost.Length;i++)cost[i]=10000;
            for(int i=0;i<letters.Length;i++)
            {
                if(cost[i]>=10000)continue;
                int node=0;
                for(int j=i;j<letters.Length;j++)
                {
                    node=SentenceRecall.Branch(node,letters[j]);
                    if(node==0)break;
                    if(SentenceRecall.Terminal(node))
                        cost[j+1]=Math.Min(cost[j+1],cost[i]+(j==i ? 15 : 10));
                }
            }
            return cost[letters.Length];
        }
        if(Parse()<10000)return "";
        int best=10000,index=-1;
        for(int i=Math.Max(0,position-5);i<=Math.Min(letters.Length-2,position+2);i++)
        {
            if(letters[i]==letters[i+1])continue;
            (letters[i],letters[i+1])=(letters[i+1],letters[i]);
            int score=Parse()+Math.Abs(i-position);
            if(score<best){best=score;index=i;}
            (letters[i],letters[i+1])=(letters[i+1],letters[i]);
        }
        if(index<0)return "";
        (letters[index],letters[index+1])=(letters[index+1],letters[index]);
        string fixedCode=new string(letters);
        string text=rime.Suffix(fixedCode,1).FirstOrDefault()?.Text;
        if(text==null || text.Length<3 || !text.All(Prediction.Han) ||
           Choices.Take(PageSize).Any(c=>c.Text==text))return "";
        // Reject partial native choices, even if their length looks plausible.
        var checkedAt=new bool[fixedCode.Length+1,text.Length];
        bool Aligned(int offset,int c)
        {
            if(c==text.Length)return offset==fixedCode.Length;
            if(checkedAt[offset,c])return false;
            checkedAt[offset,c]=true;
            for(int n=1;n<=6 && offset+n<=fixedCode.Length;n++)
                if(SentenceRecall.Matches(fixedCode.Substring(offset,n),text[c]) &&
                   Aligned(offset+n,c+1))return true;
            return false;
        }
        return Aligned(0,0) ? text : "";
    }
}
