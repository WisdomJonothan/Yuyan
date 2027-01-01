using System.Collections.Generic;
using System.Linq;

namespace Yuyan;

internal sealed partial class Engine
{
    internal IEnumerable<(string Key,string Word,string Source)> Preferences()
    {
        var rows=new Dictionary<(string Key,string Word),string>();
        void Add(string key,string word,string source)
        {
            var id=(key,word);
            rows[id]=rows.TryGetValue(id,out var previous) ? previous+"、"+source : source;
        }
        if(!Private)
        {
            foreach(var p in memory)Add(settings.Scheme+"/"+p.Key,p.Value,"本次");
            foreach(var p in selectedWords)Add("0/"+p.Key,p.Value,"句中");
            if(settings.Learn)
                foreach(var p in learned.Entries())Add(p.Key,p.Word,"长期");
        }
        return rows.Select(p=>(p.Key.Key,p.Key.Word,p.Value)).ToArray();
    }

    internal bool ForgetPreference(string key,string word)
    {
        if(Private || key==null || key.Length<3 || key[1]!='/' || string.IsNullOrEmpty(word))return false;
        string raw=key.Substring(2);
        bool session=key[0]=='0'+settings.Scheme && memory.TryGetValue(raw,out var current) && current==word;
        bool stored=settings.Learn && learned.Find(key)==word;
        string normalized=raw.Replace("'","");
        bool sentence=key[0]=='0' && selectedWords.TryGetValue(normalized,out var selected) && selected==word;
        // Only an exact, still-visible row may also clear its sentence alias.
        if(!session && !stored && !(sentence && normalized==raw))return false;
        if(stored && !learned.Forget(key,word))return false;
        if(session)memory.Remove(raw);
        if(sentence)selectedWords.Remove(normalized);
        if(pendingChoices.TryGetValue(key,out var pending) && pending==word)pendingChoices.Remove(key);
        return true;
    }
}
