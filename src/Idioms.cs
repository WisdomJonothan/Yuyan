using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;

namespace Yuyan;

// Offline completions only. A committed prefix never becomes a ranking
// signal. The result contains just the uncommitted suffix of the phrase.
internal sealed class Idioms
{
    private const int MaxLength=16;
    internal static readonly Idioms Shared=Load();
    private readonly HashSet<char> starts=new();
    private readonly Dictionary<int,List<Entry>> groups=new();
    internal int Count { get; private set; }

    private static Idioms Load()
    {
        using var stream=typeof(Idioms).Assembly.GetManifestResourceStream("Yuyan.Idioms.tsv");
        using var reader=stream==null ? null : new StreamReader(stream,Encoding.UTF8);
        return new Idioms(reader);
    }

    private sealed class Entry
    {
        internal string Text,Spelling,Initials;

        internal bool Matches(int used,string code)
        {
            // One keystroke is sufficient only for the final character of
            // a phrase whose first three or more characters were committed.
            if(code.Length==1 && Text.Length!=used+1)return false;
            int at=0;
            for(int i=0;i<used;i++)at=Spelling.IndexOf('\'',at)+1;
            bool full=true;
            int initial=used;
            foreach(char c in code)
            {
                if(full)
                {
                    // An explicit apostrophe must be on a syllable boundary.
                    if(c!='\'' && at<Spelling.Length && Spelling[at]=='\'')at++;
                    full=at<Spelling.Length && Spelling[at++]==c;
                }
                if(c!='\'' && initial>=0)
                    initial=initial<Initials.Length && Initials[initial]==c ? initial+1 : -1;
                if(!full && initial<0)return false;
            }
            return full || initial>=0;
        }
    }
    private static int Key(string s,int i)=>(s[i]<<16)|s[i+1];

    internal Idioms(TextReader reader)
    {
        if(reader==null)return;
        string line;
        while((line=reader.ReadLine())!=null)
        {
            string[] row=line.Split('\t');
            if(row.Length!=2 || row[0].Length<4 || row[0].Length>MaxLength || !row[0].All(Prediction.Han))continue;
            string[] parts=row[1].Split('\'');
            if(parts.Length!=row[0].Length || parts.Any(s=>s.Length<1 || s.Length>6 || s.Any(c=>c<'a' || c>'z')))continue;
            starts.Add(row[0][0]);
            int key=Key(row[0],0);
            if(!groups.TryGetValue(key,out var group))groups.Add(key,group=new());
            group.Add(new Entry { Text=row[0], Spelling=row[1], Initials=new string(parts.Select(s=>s[0]).ToArray()) });
            Count++;
        }
    }

    private static bool Begins(Entry phrase,string context,int n)=>
        phrase.Text.Length>n && string.CompareOrdinal(phrase.Text,0,context,context.Length-n,n)==0;

    // With Qwen disabled, retain only a known prefix, never the document or
    // a buffer of arbitrary commits. One Han character can start a prefix,
    // but no suggestion is possible until at least two have been committed.
    internal string Retain(string prior,string commit)
    {
        if(Count==0 || commit.Length==0 || !Prediction.Han(commit[commit.Length-1]))return "";
        string text=prior+commit;
        for(int n=Math.Min(MaxLength-1,text.Length);n>=2;n--)
        {
            if(!groups.TryGetValue(Key(text,text.Length-n),out var group))continue;
            foreach(var item in group)
                if(Begins(item,text,n))return text.Substring(text.Length-n);
        }
        char last=text[text.Length-1];
        return starts.Contains(last) ? last.ToString() : "";
    }

    internal string Suggest(string context,string code)
    {
        if(context.Length<2 || code.Length==0 || code[0]=='\'' || code[code.Length-1]=='\'' ||
           code.Contains("''"))return "";
        // Compare literal suffixes. A punctuation mark, even a Chinese
        // comma preserved in Qwen's context, cannot join two fragments.
        for(int n=Math.Min(MaxLength-1,context.Length);n>=2;n--)
        {
            if(!groups.TryGetValue(Key(context,context.Length-n),out var group))continue;
            string match=null;
            foreach(var item in group)
            {
                if(!Begins(item,context,n) || !item.Matches(n,code))continue;
                if(match!=null && item.Text!=match)return "";
                match=item.Text;
            }
            if(match!=null)return match.Substring(n);
        }
        return "";
    }
}
