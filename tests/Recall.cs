using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Windows.Forms;

namespace Yuyan;

// Build the same file against v0.1.4 and the current engine. Input is one
// plain pinyin<TAB>reference pair per line. A route counts only when the
// engine actually commits the reference, including after a partial choice.
internal static class Recall
{
    private const int Miss=10000;
    private static int Select(Engine engine,int index)
    {
        for(int i=0;i<index/Engine.PageSize;i++)engine.Handle(Keys.PageDown);
        return index/Engine.PageSize+1;
    }
    private static int Direct(Engine engine,string goal,int index)
    {
        if(index<0 || index>=20)return Miss;
        int count=Select(engine,index);
        return engine.Handle(Keys.D1+index%Engine.PageSize).Text==goal ? count : Miss;
    }
    private static int Local(Engine engine,string head,string goal)
    {
        if(head==null || head.Length!=goal.Length || head==goal)return Miss;
        int at=0;
        while(head[at]==goal[at])at++;
        if(!engine.Click(Engine.EditPickBase+at).Eaten)return Miss;
        int rank=engine.Choices.FindIndex(c=>at+c.Text.Length<=goal.Length &&
            head.Remove(at,c.Text.Length).Insert(at,c.Text)==goal);
        if(rank<0 || rank>=25)return Miss;
        int steps=Select(engine,rank)+2;
        engine.Handle(Keys.D1+rank%Engine.PageSize);
        return engine.Handle(Keys.Space).Text==goal ? steps : Miss;
    }
    // The same fallback on both versions: take the longest matching native
    // prefix within four pages. A partial selection must leave the rest
    // composing, and a final selection must commit the full reference.
    private static int Prefix(Engine engine,string goal,bool original=false)
    {
        int steps=original ? 1 : 0;
        if(original)engine.Handle(Keys.PageUp);
        string rest=goal;
        while(rest.Length>0)
        {
            int best=-1,length=0;
            for(int i=0;i<20;i++)
            {
                if(i>=engine.Choices.Count)
                {
                    if(!engine.HasMore)break;
                    engine.Handle(Keys.PageDown);
                    if(i>=engine.Choices.Count)break;
                }
                var c=engine.Choices[i];
                if(c.Index<0 || c.Text.Length<=length || !rest.StartsWith(c.Text,StringComparison.Ordinal))continue;
                best=i;length=c.Text.Length;
            }
            if(best<0 || length==0)return Miss;
            while(engine.Page>0)engine.Handle(Keys.PageUp);
            steps+=Select(engine,best);
            var response=engine.Handle(Keys.D1+best%Engine.PageSize);
            if(response.Text.Length!=0)return response.Text==goal ? steps : Miss;
            if(!engine.Partial)return Miss;
            rest=rest.Substring(length);
        }
        return Miss;
    }
    private static void Run(Engine engine,string path,bool keys,bool routes)
    {
        int n=0,top=0,top5=0,top20=0,completed=0,actions=0,letters=0;
        var timing=new List<double>();
        foreach(string line in File.ReadLines(path))
        {
            if(line.Length==0 || line.StartsWith("#"))continue;
            var row=line.Split('\t');
            string code=row[0],goal=row[1];
            engine.Reset();
            if(keys)
            {
                foreach(char letter in code)
                {
                    long start=Stopwatch.GetTimestamp();
                    engine.Handle(letter=='\'' ? Keys.OemQuotes : Keys.A+(letter-'a'));
                    timing.Add(1000.0*(Stopwatch.GetTimestamp()-start)/Stopwatch.Frequency);
                }
            }
            else
            {
                long start=Stopwatch.GetTimestamp();
                engine.SetCode(code);
                timing.Add(1000.0*(Stopwatch.GetTimestamp()-start)/Stopwatch.Frequency);
            }
            string head=engine.Choices.FirstOrDefault()?.Text;
            int rank=engine.Choices.FindIndex(c=>c.Text==goal);
            int direct=Direct(engine,goal,rank);
            if(direct!=Miss){top20++;if(direct==1){top5++;if(rank==0)top++;}}
            int local=Miss,partial=Miss;
            // Count the minimum *successful* operation count assuming the
            // user knows the right choice and route. No lookup time, scan
            // cost, retried conversions or failed routes are charged.
            if(routes && direct>1)
            {
                engine.Reset();engine.SetCode(code);
                local=Local(engine,head,goal);
                engine.Reset();engine.SetCode(code);
                partial=Prefix(engine,goal);
                if(partial>2 && local>2 && direct>2)
                {
                    engine.Reset();engine.SetCode(code);
                    partial=Math.Min(partial,Prefix(engine,goal,true));
                }
            }
            int best=Math.Min(direct,Math.Min(local,partial));
            if(best<Miss){completed++;letters+=code.Length;actions+=best;}
            n++;
            Console.WriteLine($"row\t{n}\t{code}\t{goal}\t{head}\t{(direct==Miss ? 0 : rank+1)}\t{(best==Miss ? 0 : best)}\t{direct}\t{local}\t{partial}");
        }
        timing.Sort();
        double Percentile(double p)=>timing[(int)Math.Ceiling(timing.Count*p)-1];
        Console.WriteLine($"Recall set={Path.GetFileNameWithoutExtension(path)} n={n} top1={top} top5={top5} top20={top20} completed={completed} letters={letters} picks={actions} unit={(keys?"key":"code")} count={timing.Count} p50={Percentile(.5):F3} p95={Percentile(.95):F3} p99={Percentile(.99):F3} max={timing.Last():F3}");
    }
    [STAThread]
    public static int Main(string[] args)
    {
        Console.OutputEncoding=new UTF8Encoding(false);
        CultureInfo.CurrentCulture=CultureInfo.InvariantCulture;
        var paths=args.Where(x=>!x.StartsWith("--")).ToArray();
        if(paths.Length==0){Console.Error.WriteLine("Recall [--keys] [--routes] FILE.tsv ...");return 1;}
        using var rime=new Rime(Path.Combine(Path.GetTempPath(),"YuyanRecall-"+Process.GetCurrentProcess().Id));
        var engine=new Engine(rime,new Options { Remember=false,Model=false },null);
        foreach(string path in paths)Run(engine,path,args.Contains("--keys"),args.Contains("--routes"));
        return 0;
    }
}
