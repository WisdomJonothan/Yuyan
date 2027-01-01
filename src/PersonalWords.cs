using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text;

namespace Yuyan;

// Only a short, explicitly selected conversion and its scheme/code survive.
// The host supplies a path; tests can use an isolated directory or no file.
internal sealed class PersonalWords
{
    internal const int Limit=256;
    private readonly string file;
    private readonly List<(string Key,string Word)> words=new();
    private readonly Dictionary<string,string> index=new(StringComparer.Ordinal);
    private bool dirty,enabled;
    internal bool Error { get; private set; }
    internal int Count => words.Count;

    internal PersonalWords(string file) => this.file=file;

    private static bool Valid(string key,string word) =>
        key.Length>=4 && key.Length<=26 && key[0]>='0' && key[0]<='8' && key[1]=='/' &&
        key.Skip(2).All(c=>c>='a' && c<='z' || c=='\'' || c==';') &&
        word.Length>=1 && word.Length<=4 && word.All(Prediction.Han);

    internal string Find(string key)=>enabled && index.TryGetValue(key,out var word) ? word : null;
    internal IEnumerable<(string Key,string Word)> Entries() =>
        enabled ? words.ToArray() : Array.Empty<(string,string)>();

    internal void Remember(string key,string word)
    {
        if (!enabled || Error || !Valid(key,word) || Find(key)==word)return;
        words.RemoveAll(w=>w.Key==key);
        if (words.Count>=Limit) { index.Remove(words[0].Key);words.RemoveAt(0); }
        words.Add((key,word));
        index[key]=word;
        dirty=true;
    }

    private bool Try(Action action)
    {
        try { action(); Error=false; return true; }
        catch (Exception e) when (e is IOException || e is UnauthorizedAccessException ||
            e is CryptographicException || e is System.Security.SecurityException ||
            e is InvalidDataException)
        { Error=true; return false; }
    }

    internal void Enable(bool value)
    {
        if (enabled==value)return;
        if (!value) Flush();
        words.Clear();
        index.Clear();
        dirty=false;
        enabled=value;
        if (!enabled || file==null)return;
        Try(()=>{
            if (!File.Exists(file))return;
            if (new FileInfo(file).Length>65536) throw new InvalidDataException();
            var bytes=ProtectedData.Unprotect(File.ReadAllBytes(file),null,DataProtectionScope.CurrentUser);
            foreach (var line in Encoding.UTF8.GetString(bytes).Split('\n'))
            {
                var parts=line.Split('\t');
                if (parts.Length==2 && Valid(parts[0],parts[1]) && !index.ContainsKey(parts[0]))
                {
                    words.Add((parts[0],parts[1]));
                    index.Add(parts[0],parts[1]);
                }
                if (words.Count>=Limit)break;
            }
        });
    }

    // Called at idle or shutdown, never while accepting a TSF keystroke.
    internal void Flush()
    {
        if (!dirty || !enabled || file==null)return;
        dirty=false;
        Save(words);
    }

    private bool Save(IEnumerable<(string Key,string Word)> entries) =>
        file==null || Try(()=>{
            Directory.CreateDirectory(Path.GetDirectoryName(file));
            string content=string.Join("\n",entries.Select(p=>p.Key+"\t"+p.Word));
            var bytes=ProtectedData.Protect(Encoding.UTF8.GetBytes(content),null,DataProtectionScope.CurrentUser);
            File.WriteAllBytes(file+".tmp",bytes);
            if (File.Exists(file))File.Replace(file+".tmp",file,null);
            else File.Move(file+".tmp",file);
        });

    // Commit before discarding any in-memory entry. A locked file can
    // then be retried without losing the word or any pending additions.
    internal bool Forget(string key,string word)
    {
        if (!enabled || key==null || word==null || Find(key)!=word)return false;
        if (!(words.Count==1 ? DeleteFiles() : Save(words.Where(p=>p.Key!=key))))return false;
        words.RemoveAll(p=>p.Key==key);
        index.Remove(key);
        dirty=false;
        return true;
    }

    private bool DeleteFiles() =>
        file==null || Try(()=>{
            if (File.Exists(file+".tmp"))File.Delete(file+".tmp");
            if (File.Exists(file))File.Delete(file);
        });

    internal bool Clear()
    {
        if(!DeleteFiles())return false;
        dirty=false;
        words.Clear();
        index.Clear();
        return true;
    }
}
