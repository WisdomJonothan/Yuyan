using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Windows.Forms;

namespace Yuyan;

// Build with tests/Recall.cs against either version. Inputs contain plain
// pinyin<TAB>reference. The reference is used to simulate recognition of
// the intended text, never to supply keystrokes to the engine.
internal static class Chat
{
    private const int Miss=10000;
    private static Keys Letter(char c)=>c=='\'' ? Keys.OemQuotes : Keys.A+c-'a';

    // Resolve a reference spelling only for the separate initials exercise.
    // No dictionaries, phrases or profile data from the new version are used.
    private static string Initials(string code,string goal)
    {
        string[] parts=new string[goal.Length];
        var seen=new HashSet<int>();
        bool Match(int p,int at)
        {
            if(at==goal.Length)return p==code.Length;
            if(!seen.Add(p*100+at))return false;
            for(int n=1;n<=6 && p+n<=code.Length;n++)
            {
                parts[at]=code.Substring(p,n);
                if(SentenceRecall.Matches(parts,at,goal[at].ToString()) && Match(p+n,at+1))return true;
            }
            return false;
        }
        return Match(0,0) ? string.Concat(parts.Select(s=>s[0])) : "";
    }

    private static string Accept(Engine e,string goal)
    {
        int index=e.Choices.FindIndex(c=>c.Text==goal);
        if(index>=0 && index<Engine.PageSize)
        {
            if(e.Handle(Keys.D1+index).Text!=goal)throw new Exception("Uncommitted candidate "+goal);
            return (index+1).ToString();
        }
        if(e.Hint!=goal)return "";
        if(e.Handle(Keys.Tab).Text!=goal)throw new Exception("Uncommitted Tab "+goal);
        return "Tab";
    }

    // Once the spelling is complete, compare the same successful routes
    // as Recall --multi, including edit, prefix and return to original order.
    private static (int Cost,int Changes) Fallback(Engine e,string code,string goal)
    {
        string head=e.Choices.FirstOrDefault()?.Text;
        int rank=e.Choices.FindIndex(c=>c.Text==goal);
        int best=Miss,changes=0;
        // Count replacements only on the selected successful route. With
        // equal action counts, prefer a route that needs fewer replacements.
        void Consider(int cost,int replacements=0)
        {
            if(cost<best || (cost==best && replacements<changes))
            {
                best=cost;changes=replacements;
            }
        }
        if(rank>=0 && rank<20)
        {
            for(int i=0;i<rank/Engine.PageSize;i++)e.Handle(Keys.PageDown);
            if(e.Handle(Keys.D1+rank%Engine.PageSize).Text==goal)best=rank/Engine.PageSize+1;
        }
        e.Reset();e.SetCode(code);
        Consider(Recall.Local(e,head,goal,true,out int edits),edits);
        e.Reset();e.SetCode(code);
        Consider(Recall.Prefix(e,goal));
        if(best>2)
        {
            e.Reset();e.SetCode(code);
            Consider(Recall.Prefix(e,goal,true));
            e.Reset();e.SetCode(code);e.Handle(Keys.PageUp);
            if(best>4 && e.Choices.Count>0 && e.Choices[0].Text!=head)
                Consider(1+Recall.Local(e,e.Choices[0].Text,goal,true,out edits),edits);
        }
        return (best,changes);
    }

    private static void Run(Engine e,string path,bool initials,bool typos)
    {
        int n=0,success=0,early=0,tabs=0,shortcuts=0,attempts=0,total=0,letters=0,ordinary=0;
        int corrected=0,swapped=0,replacements=0;
        var times=new List<double>();
        foreach(var line in File.ReadLines(path))
        {
            if(line.Length==0 || line.StartsWith("#"))continue;
            var row=line.Split('\t');
            string code=row[0],goal=row[1];
            if(code.Length>Engine.MaxCode || code.Any(c=>c!='\'' && (c<'a'||c>'z')))
                throw new InvalidDataException("Expected lower-case pinyin, got "+code);
            e.Reset();
            int cost=0,typed=0,changes=0;
            string route="";
            void Press(char c)
            {
                long start=Stopwatch.GetTimestamp();
                e.Handle(Letter(c));
                times.Add((Stopwatch.GetTimestamp()-start)*1000.0/Stopwatch.Frequency);
                cost++;typed++;
            }
            if(typos)
            {
                // Always swap the distinct letters nearest the middle,
                // even when native conversion would already tolerate it.
                int at=-1;
                for(int i=0;i+1<code.Length;i++)
                    if(code[i]!=code[i+1] && code[i]!='\'' && code[i+1]!='\'' &&
                       (at<0 || Math.Abs(i*2+2-code.Length)<Math.Abs(at*2+2-code.Length)))at=i;
                if(at<0)continue;
                var chars=code.ToCharArray();
                (chars[at],chars[at+1])=(chars[at+1],chars[at]);
                foreach(char c in chars)Press(c);
                swapped++;
                route=Accept(e,goal);
                if(route!="")
                {
                    corrected++;cost++;
                    if(route=="Tab")tabs++;
                }
                else
                {
                    // Repair the two letters with actual cursor and delete
                    // events, then return to the end if necessary.
                    int tail=code.Length-at-2;
                    for(int i=0;i<tail;i++)e.Handle(Keys.Left);
                    e.Handle(Keys.Back);e.Handle(Keys.Back);
                    Press(code[at]);Press(code[at+1]);
                    cost+=tail+2;
                    if(tail>0){e.Handle(Keys.End);cost++;}
                    if(e.Raw!=code)throw new Exception("Manual repair failed "+code);
                }
            }
            if(!typos && initials && goal.Length>=3)
            {
                string abbr=Initials(code,goal);
                if(abbr.Length>0 && abbr.Length<code.Length)
                {
                    attempts++;
                    foreach(char c in abbr)Press(c);
                    route=Accept(e,goal);
                    cost++;
                    if(route=="")e.Handle(Keys.Escape);
                    else {shortcuts++;route="abbr-"+route;}
                }
            }
            if(route=="")
            {
                for(int i=typos ? code.Length-1 : 0;i<code.Length;i++)
                {
                    if(!typos)Press(code[i]);
                    route=Accept(e,goal);
                    if(route=="")continue;
                    if(i+1<code.Length)early++;
                    if(route=="Tab")tabs++;
                    cost++;
                    break;
                }
                if(route=="")
                {
                    var extra=Fallback(e,code,goal);
                    if(extra.Cost<Miss){cost+=extra.Cost;changes=extra.Changes;route="fallback";}
                    else cost=0;
                }
            }
            if(cost>0){success++;letters+=typed;total+=cost;ordinary+=code.Length;}
            n++;
            replacements+=changes;
            Console.WriteLine($"chat\t{n}\t{code}\t{goal}\t{cost}\t{typed}\t{route}\t{changes}");
        }
        times.Sort();
        double Percentile(double p)=>times[(int)Math.Ceiling(times.Count*p)-1];
        Console.WriteLine($"Chat set={Path.GetFileNameWithoutExtension(path)} n={n} ok={success} early={early} tab={tabs} initials={shortcuts}/{attempts} corrected={corrected}/{swapped} fullLetters={ordinary} typed={letters} actions={total} changes={replacements} p50={Percentile(.5):F3} p95={Percentile(.95):F3}");
    }

    [STAThread]
    public static int Main(string[] args)
    {
        Console.OutputEncoding=new UTF8Encoding(false);
        CultureInfo.CurrentCulture=CultureInfo.InvariantCulture;
        using var rime=new Rime(Path.Combine(Path.GetTempPath(),"YuyanChat-"+Process.GetCurrentProcess().Id));
        var engine=new Engine(rime,new Options {Remember=false,Model=false},null);
        foreach(string path in args.Where(s=>!s.StartsWith("--")))
            Run(engine,path,args.Contains("--initials"),args.Contains("--typos"));
        return 0;
    }
}
