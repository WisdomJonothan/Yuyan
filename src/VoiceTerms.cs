using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;

namespace Yuyan;

// Explicit corrections only. Neither the original utterance nor its edit history is stored.
internal sealed class VoiceTerms
{
    internal sealed class Entry
    {
        internal readonly string Heard,Written,Context;
        internal Entry(string heard,string written,string context="")
        { Heard=heard.Trim();Written=written.Trim();Context=context.Trim(); }
        internal bool HasKey(string heard,string context) =>
            Same(Heard,heard) && Same(Context,context);
    }

    internal const int Limit=200;
    private readonly string file;
    private List<Entry> items=new();
    internal IReadOnlyList<Entry> Items=>items;
    internal bool Failed { get; private set; }

    internal VoiceTerms(string path)
    {
        file=path;
        if(path==null || !File.Exists(file))return;
        try
        {
            if(new FileInfo(file).Length>128*1024)throw new InvalidDataException();
            var plain=ProtectedData.Unprotect(File.ReadAllBytes(file),null,DataProtectionScope.CurrentUser);
            foreach(var line in new UTF8Encoding(false,true).GetString(plain).Split('\n'))
            {
                var parts=line.Split('\t');
                if(parts.Length!=3 || items.Count==Limit)throw new InvalidDataException();
                var entry=new Entry(parts[0],parts[1],parts[2]);
                if(!Valid(entry)||items.Any(e=>e.HasKey(entry.Heard,entry.Context)))throw new InvalidDataException();
                items.Add(entry);
            }
        }
        catch(Exception ex) when(StorageError(ex) || ex is InvalidDataException || ex is DecoderFallbackException)
        {items.Clear();Failed=true;}
    }

    private static bool StorageError(Exception e)=>e is IOException || e is UnauthorizedAccessException ||
        e is CryptographicException || e is System.Security.SecurityException || e is EncoderFallbackException;
    private static bool Same(string a,string b)=>string.Equals(a,b,StringComparison.OrdinalIgnoreCase);
    private static bool Token(char c)=>c<128 && (char.IsLetterOrDigit(c)||c=='_');
    private static bool Valid(Entry e)=>e.Heard.Length>=2 && e.Heard.Length<=32 &&
        e.Heard.Count(char.IsLetterOrDigit)>=2 && e.Heard.Any(char.IsLetter) &&
        e.Written.Length>=1 && e.Written.Length<=64 && e.Context.Length<=24 && e.Heard!=e.Written &&
        !Regex.IsMatch(e.Heard+e.Written+e.Context,@"[\p{Cc}\p{Zl}\p{Zp}]") &&
        !SentenceBreak.IsMatch(e.Heard)&&!SentenceBreak.IsMatch(e.Context);

    // Allow internal dots in version numbers, domains and names such as Node.js.
    private static readonly Regex SentenceBreak=new(@"([。！？；!?;\r\n]+|\.(?![a-zA-Z0-9])|(?<![a-zA-Z0-9])\.)");

    private bool Commit(List<Entry> next)
    {
        if(Failed || next.Count>Limit)return false;
        if(file!=null)
        {
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(file));
                if(next.Count==0)
                {
                    File.Delete(file+".tmp");
                    File.Delete(file);
                }
                else
                {
                    var rows=next.Select(e=>e.Heard+"\t"+e.Written+"\t"+e.Context);
                    var bytes=new UTF8Encoding(false,true).GetBytes(string.Join("\n",rows));
                    File.WriteAllBytes(file+".tmp",ProtectedData.Protect(bytes,null,DataProtectionScope.CurrentUser));
                    if(File.Exists(file))File.Replace(file+".tmp",file,null);
                    else File.Move(file+".tmp",file);
                }
            }
            catch(Exception ex) when(StorageError(ex)){return false;}
        }
        items=next;
        return true;
    }

    internal bool Save(Entry entry,out string message,Entry selected=null)
    {
        if(!Valid(entry))
        {
            message="原词需含文字、至少两个字母或汉字，可带数字。两种写法需不同，条件和原词不能跨句。";
            return false;
        }
        if(selected!=null && items.Any(e=>e!=selected && e.HasKey(entry.Heard,entry.Context)))
        {message="已有相同的原词和条件，请选中对应词条再修改。";return false;}
        var next=items.Where(e=>e!=selected&&!e.HasKey(entry.Heard,entry.Context)).ToList();
        if(next.Count>=Limit){message="最多保存 200 条，请先移除不用的词。";return false;}
        next.Insert(0,entry);
        bool ok=Commit(next);
        message=ok?"已保存。下次听写生效，可随时移除。":"未能写入语音词典，原词条保留。";
        return ok;
    }

    internal bool Remove(Entry entry)=>items.Contains(entry) && Commit(items.Where(t=>t!=entry).ToList());

    // Latin terms match whole tokens, including in mixed Chinese/English dictation.
    private static bool Match(string text,int i,string term)=>i+term.Length<=text.Length &&
        string.Compare(text,i,term,0,term.Length,StringComparison.OrdinalIgnoreCase)==0 &&
        !(i>0 && Token(term[0]) && Token(text[i-1])) &&
        !(i+term.Length<text.Length && Token(term[term.Length-1]) && Token(text[i+term.Length]));

    private static bool InSentence(string sentence,string term)
    {
        for(int i=0;i<=sentence.Length-term.Length;i++)if(Match(sentence,i,term))return true;
        return false;
    }

    internal string Apply(string input,out int changes)
    {
        changes=0;
        if(items.Count==0 || input.Length==0)return input;
        var output=new StringBuilder();
        foreach(var sentence in SentenceBreak.Split(input))
        {
            if(sentence.Length==0)continue;
            var rules=items.Where(e=>e.Context.Length==0 || InSentence(sentence,e.Context))
                .OrderByDescending(e=>e.Heard.Length).ThenByDescending(e=>e.Context.Length>0).ToList();
            for(int i=0;i<sentence.Length;)
            {
                Entry best=null;
                bool conflict=false;
                foreach(var e in rules)
                {
                    if(best!=null && (best.Heard.Length!=e.Heard.Length ||
                        (best.Context.Length>0 && e.Context.Length==0)))break;
                    if(!Match(sentence,i,e.Heard))continue;
                    if(best!=null && best.Written!=e.Written){conflict=true;break;}
                    best=e;
                }
                if(best==null){output.Append(sentence[i++]);continue;}
                if(conflict || best.Heard.Length==best.Written.Length &&
                   string.CompareOrdinal(sentence,i,best.Written,0,best.Written.Length)==0)
                    output.Append(sentence,i,best.Heard.Length);
                else {output.Append(best.Written);changes++;}
                i+=best.Heard.Length;
            }
        }
        return output.ToString();
    }

    // Pre-fill a small changed span for review. Never save without a click.
    internal static Entry Difference(string before,string after)
    {
        int start=0,a=before.Length,b=after.Length;
        while(start<a && start<b && before[start]==after[start])start++;
        while(a>start && b>start && before[a-1]==after[b-1]){a--;b--;}
        if(a==start || b==start)return null;
        if(Token(before[start]))
        {
            while(start>0 && Token(before[start-1]))start--;
            while(a<before.Length && Token(before[a])){a++;b++;}
        }
        if(a-start==1 && Prediction.Han(before[start]))
        {
            if(a<before.Length && Prediction.Han(before[a])){a++;b++;}
            else if(start>0 && Prediction.Han(before[start-1]))start--;
        }
        if(a-start>16 || b-start>24)return null;
        if(after.Substring(start,b-start).Contains(before.Substring(start,a-start)))return null;
        var result=new Entry(before.Substring(start,a-start),after.Substring(start,b-start));
        return Valid(result)?result:null;
    }
}
