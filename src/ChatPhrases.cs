using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;

namespace Yuyan;

// Only shipped, public phrases are indexed. A match can offer a Tab hint
// but can never change what space, punctuation or a number will commit.
internal sealed class ChatPhrases
{
    internal static readonly ChatPhrases Shared=new();
    private sealed class Phrase
    {
        internal string Text,Code;
        internal int Count;
    }
    private readonly Dictionary<string,List<Phrase>> prefixes=new(StringComparer.Ordinal);
    private readonly Dictionary<string,Phrase> exact=new(StringComparer.Ordinal);
    private readonly Dictionary<string,Phrase> initials=new(StringComparer.Ordinal);
    private readonly Dictionary<string,Phrase> swapped=new(StringComparer.Ordinal);
    internal int Count=>exact.Count;

    private ChatPhrases()
    {
        using var stream=typeof(ChatPhrases).Assembly.GetManifestResourceStream("Yuyan.Chat.tsv");
        if(stream==null)return;
        using var reader=new StreamReader(stream,Encoding.UTF8);
        string line;
        while((line=reader.ReadLine())!=null)
        {
            var row=line.Split('\t');
            if(row.Length!=3 || row[0].Length<3 || row[0].Length>10 ||
               !row[0].All(Prediction.Han) || !int.TryParse(row[2],out int count) || count<=0)continue;
            var parts=row[1].Split('\'');
            if(parts.Length!=row[0].Length || parts.Any(s=>s.Length==0 || s.Any(c=>c<'a'||c>'z')))continue;
            var item=new Phrase { Text=row[0],Code=string.Concat(parts),Count=count };
            string key=item.Code.Substring(0,3);
            if(!prefixes.TryGetValue(key,out var list))prefixes.Add(key,list=new());
            list.Add(item);
            void Keep(Dictionary<string,Phrase> index,string code)
            {
                if(!index.TryGetValue(code,out var previous) || count>previous.Count)index[code]=item;
            }
            string shortCode=string.Concat(parts.Select(s=>s[0]));
            Keep(initials,shortCode);
            Keep(initials,parts[0]+shortCode.Substring(1));
            Keep(exact,item.Code);
            // Index the shipped phrases once. Avoid trying and allocating
            // every swap on the critical path of every ordinary keystroke.
            char[] letters=item.Code.ToCharArray();
            for(int i=1;i<letters.Length;i++)
            {
                if(letters[i]==letters[i-1])continue;
                (letters[i-1],letters[i])=(letters[i],letters[i-1]);
                Keep(swapped,new string(letters));
                (letters[i-1],letters[i])=(letters[i],letters[i-1]);
            }
        }
        foreach(var list in prefixes.Values)list.Sort((a,b)=>b.Count.CompareTo(a.Count));
    }

    private string Match(string code,bool allowInitials)
    {
        if(code.Length<3)return "";
        if(allowInitials && initials.TryGetValue(code,out var shortForm))return shortForm.Text;
        if(prefixes.TryGetValue(code.Substring(0,3),out var rows))
            foreach(var item in rows)
                if(item.Code.StartsWith(code,StringComparison.Ordinal))return item.Text;
        return "";
    }

    internal string Suggest(string code,string[] parts,List<Choice> choices)
    {
        if(code.Length<3 || code.IndexOf('\'')>=0 || choices.Count==0)return "";
        bool Visible(string text)
        {
            for(int i=0;i<Math.Min(Engine.PageSize,choices.Count);i++)
                if(choices[i].Text==text)return true;
            return false;
        }
        string value=Match(code,true);
        string head=choices[0].Text;
        bool aligned=parts.Length==head.Length && SentenceRecall.Matches(parts,0,head);
        if(value.Length>0)
        {
            if(Visible(value))return "";
            if(!aligned || parts.Length<=2 || value.Length<=head.Length || value.StartsWith(head,StringComparison.Ordinal))
                return value;
        }
        // A single adjacent transposition must match a complete spelling.
        // Do not infer corrections to a deliberate separator or abbreviation.
        if(code.Length>=6 && value=="" && swapped.TryGetValue(code,out var fixedOrder) &&
           !Visible(fixedOrder.Text))return fixedOrder.Text;
        if(parts.Length<3 || parts.Length>16 || head.Length!=parts.Length ||
           !head.All(Prediction.Han) || code!=string.Concat(parts))return "";
        // A longer utterance may end in a common short phrase. Only append
        // to a fully spelled, aligned prefix, never to a guessed initial.
        int offset=0;
        for(int at=1;at<parts.Length-1;at++)
        {
            if(!SentenceRecall.Matches(parts[at-1],head[at-1]))return "";
            offset+=parts[at-1].Length;
            if(code.Length-offset<5)break;
            value=Match(code.Substring(offset),false);
            if(value.Length<=parts.Length-at)continue;
            string result=head.Substring(0,at)+value;
            if(aligned && !result.StartsWith(head,StringComparison.Ordinal))continue;
            if(!Visible(result))return result;
        }
        int n=head.Length;
        if(!SentenceRecall.Matches(parts,0,head.Substring(0,n-1)))return "";
        bool complete=SentenceRecall.Matches(parts[n-1],head[n-1]);
        if(complete)
        {
            if(n<=4 && Lexicon.Instance.Known(head))return "";
        }
        else
        {
            char last=SentenceRecall.Ending(parts[n-1],head[n-3],head[n-2]);
            if(last!=0)
            {
                string tail=head.Substring(0,n-1)+last;
                if(!Visible(tail))return tail;
            }
            // Rime may already have the right word from its initial.
            // Continue it early only if every typed syllable still agrees,
            // including the unfinished last one. Tab remains optional.
            if(!SentenceRecall.Begins(parts[n-1],head[n-1]))return "";
        }
        char next=Collocations.Shared.Ending(head[n-2],head[n-1],early:!complete);
        if(next==0 || next==head[n-1])return "";
        string extended=head+next;
        return Visible(extended) ? "" : extended;
    }
}
