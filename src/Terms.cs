using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;

namespace Yuyan;

internal sealed class Terms
{
    internal static readonly Terms Shared=new();
    private readonly Dictionary<string,List<Entry>> exact=new(StringComparer.Ordinal);
    private readonly Dictionary<string,List<Entry>> initials=new(StringComparer.Ordinal);
    private int longest;

    private sealed class Entry
    {
        internal string Group,Word,Spelling;
        internal bool Enabled(Options options) => Group switch {
            "tech"=>options.Tech, "office"=>options.Office, "engineering"=>options.Engineering, _=>false
        };
        internal string Label=>Group switch { "tech"=>"科技", "office"=>"办公", _=>"工程" };
    }

    private Terms()
    {
        using var stream=typeof(Terms).Assembly.GetManifestResourceStream("Yuyan.Terms.tsv");
        using var reader=new StreamReader(stream,Encoding.UTF8);
        string line;
        while ((line=reader.ReadLine())!=null)
        {
            if (line.Length==0 || line.StartsWith("#")) continue;
            var row=line.Split('\t');
            if (row.Length!=3 || !row[2].All(Prediction.Han))continue;
            var parts=row[1].Split('\'');
            if (parts.Length!=row[2].Length || parts.Length<2 || parts.Any(s=>s.Length==0))continue;
            var e=new Entry { Group=row[0],Spelling=row[1],Word=row[2] };
            void Add(Dictionary<string,List<Entry>> index,string key)
            {
                if (!index.TryGetValue(key,out var list))index[key]=list=new();
                list.Add(e);
            }
            Add(exact,string.Concat(parts));
            Add(initials,new string(parts.Select(p=>p[0]).ToArray()));
            longest=Math.Max(longest,parts.Length);
        }
    }

    internal int Count(string group) => exact.Values.Sum(list=>list.Count(e=>e.Group==group));

    // Respect every explicit separator, including a partially delimited code.
    private static bool Matches(string raw,string spelling)
    {
        int p=0;
        foreach (char c in raw)
        {
            if (c!='\'' && p<spelling.Length && spelling[p]=='\'')p++;
            if (p==spelling.Length || spelling[p++]!=c)return false;
        }
        return p==spelling.Length;
    }

    internal string Apply(Options options,string raw,string[] parts,List<Choice> choices)
    {
        string code=raw.Replace("'","");
        string source="";
        int position=0;
        void Offer(string value,Entry entry,bool promote)
        {
            if (position>=Engine.PageSize)return;
            int found=choices.FindIndex(c=>c.Text==value);
            if (found>=0 && found<position)return;
            if (found>=0)choices.RemoveAt(found);
            if (!promote && position==0 && choices.Count>0)position=1;
            choices.Insert(position++,new Choice(value,Choice.Term));
            if (source=="")source=entry.Label+(position==1 ? "" : " "+position);
        }

        if (exact.TryGetValue(code,out var entries))
            foreach (var e in entries)
                if (e.Enabled(options) && Matches(raw,e.Spelling))Offer(e.Word,e,true);
        if (raw==code && initials.TryGetValue(code,out entries))
            foreach (var e in entries)
                if (e.Enabled(options) && !choices.Take(1).Any(c=>c.Text==e.Word))Offer(e.Word,e,false);
        if (source!="" || parts.Length<3 || parts.Length>24 || choices.Count==0 ||
            code!=string.Concat(parts) || choices[0].Text.Length!=parts.Length ||
            !choices[0].Text.All(Prediction.Han)) return source;

        // Replace whole spans only. Two-character terms and initials can be
        // ambiguous, so these never displace the ordinary first sentence.
        string sentence=choices[0].Text;
        for (int len=Math.Min(longest,parts.Length-1);len>=2;len--)
        for (int start=0;start+len<=parts.Length;start++)
        {
            string segment=string.Join("'",parts,start,len);
            string key=segment.Replace("'","");
            bool shortened=key.Length==len;
            if (!(shortened ? initials : exact).TryGetValue(key,out entries))continue;
            foreach (var e in entries)
            {
                if (!e.Enabled(options) || (!shortened && segment!=e.Spelling))continue;
                string changed=sentence.Remove(start,len).Insert(start,e.Word);
                if (changed==sentence)continue;
                Offer(changed,e,!shortened && len>=3);
                return source;
            }
        }
        return source;
    }
}
