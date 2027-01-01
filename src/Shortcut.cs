using System;
using System.Collections.Generic;
using System.IO;
using System.Text;

namespace Yuyan;

// Used only by the phrase editor. Keep the suggested code editable for polyphones.
internal static class Shortcut
{
    private static readonly Lazy<Dictionary<char,char>> Initials = new(Load);

    private static Dictionary<char,char> Load()
    {
        var letters = new Dictionary<char,char>();
        using var stream=typeof(Shortcut).Assembly.GetManifestResourceStream("Yuyan.Initials.tsv");
        using var reader=new StreamReader(stream, Encoding.UTF8);
        string row;
        while ((row=reader.ReadLine())!=null)
            for (int i=2;i<row.Length;i++) letters[row[i]]=row[0];
        return letters;
    }

    internal static string Digits(string key)
    {
        const string map="22233344455566677778889999";
        var result=new StringBuilder();
        foreach(char c in key) if(c>='a' && c<='z') result.Append(map[c-'a']);
        return result.ToString();
    }

    internal static string Suggest(string text, IDictionary<string,string> phrases)
    {
        var code=new StringBuilder();
        foreach(char c in text)
        {
            if(c>='a' && c<='z') code.Append(c);
            else if(c>='A' && c<='Z') code.Append(char.ToLowerInvariant(c));
            else if(Initials.Value.TryGetValue(c,out var letter)) code.Append(letter);
            if(code.Length>=24) break;
        }
        if(code.Length<2) return "";
        // U and V open the component and conversion tools in Windows full pinyin.
        if(code[0]=='u' || code[0]=='v') code.Insert(0,'x');
        var used=new HashSet<string>();
        foreach(var p in phrases) if(p.Value!=text) used.Add(Digits(p.Key));
        int length=Math.Min(6,code.Length);
        for(int i=length;i<=Math.Min(24,code.Length);i++)
        {
            string key=code.ToString(0,i);
            if(!used.Contains(Digits(key))) return key;
        }
        return code.ToString(0,length);
    }
}
