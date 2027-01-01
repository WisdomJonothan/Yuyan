using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Windows.Forms;

namespace Yuyan;

// Build the same file against v0.1.5 and the current engine. Input is one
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
    internal static int Local(Engine engine,string head,string goal,bool multi)=>
        Local(engine,head,goal,multi,out _);
    internal static int Local(Engine engine,string head,string goal,bool multi,out int changes)
    {
        changes=0;
        if(head==null || head.Length!=goal.Length || head==goal)return Miss;
        int steps=0;
        for(int round=0;round<(multi ? 2 : 1);round++)
        {
            int at=0;
            while(head[at]==goal[at])at++;
            if(!engine.Click(Engine.EditPickBase+at).Eaten)return Miss;
            int rank=engine.Choices.FindIndex(c=>(multi && c.Text==goal) ||
                (c.Text.Length<=2 && at+c.Text.Length<=goal.Length &&
                 head.Remove(at,c.Text.Length).Insert(at,c.Text)==goal));
            if((rank<0 || rank>=25) && multi && round==0)
            {
                // Prefer two characters when both are wrong. Otherwise
                // choose a first-page singleton before a more distant word.
                int best=Miss;
                for(int i=0;i<Math.Min(25,engine.Choices.Count);i++)
                {
                    string word=engine.Choices[i].Text;
                    if(word.Length>2 || at+word.Length>goal.Length ||
                       string.CompareOrdinal(goal,at,word,0,word.Length)!=0)continue;
                    int cost=i/Engine.PageSize+(word.Length==1 && at+1<goal.Length &&
                        head[at+1]!=goal[at+1] ? 1 : 0);
                    if(cost<best){best=cost;rank=i;}
                }
            }
            if(rank<0 || rank>=25)return Miss;
            steps+=Select(engine,rank)+1;
            if(engine.Handle(Keys.D1+rank%Engine.PageSize).Text!="")return Miss;
            changes++;
            head=engine.Choices[0].Text;
            if(head==goal)return engine.Handle(Keys.Space).Text==goal ? steps+1 : Miss;
        }
        return Miss;
    }
    // The same fallback on both versions: take the longest matching native
    // prefix within four pages. A partial selection must leave the rest
    // composing, and a final selection must commit the full reference.
    internal static int Prefix(Engine engine,string goal,bool original=false)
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
    private static void Run(Engine engine,string path,bool keys,bool routes,bool candidates,bool multi)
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
            if(candidates && head!=null)
                for(int i=0;i<Math.Min(20,engine.Choices.Count);i++)
                {
                    string text=engine.Choices[i].Text;
                    if(text.Length==head.Length && text.All(Prediction.Han))
                        Console.WriteLine($"candidate\t{n+1}\t{code}\t{goal}\t{i+1}\t{text}");
                }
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
                local=Local(engine,head,goal,multi);
                engine.Reset();engine.SetCode(code);
                partial=Prefix(engine,goal);
                if(partial>2 && local>2 && direct>2)
                {
                    engine.Reset();engine.SetCode(code);
                    partial=Math.Min(partial,Prefix(engine,goal,true));
                    if(multi && direct>4 && local>4 && partial>4)
                    {
                        engine.Reset();engine.SetCode(code);engine.Handle(Keys.PageUp);
                        if(engine.Choices.Count>0 && engine.Choices[0].Text!=head)
                            local=Math.Min(local,1+Local(engine,engine.Choices[0].Text,goal,true));
                    }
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

    // A controlled name-reuse task, separate from the ordinary sentence
    // samples. The same teaching, persistent file reload, and segmentation
    // fallback are available to both releases. No application profile is read.
    private static void Preferences(Rime rime)
    {
        var names=new[]{("liming","李明"),("lina","李娜"),("chenxi","陈曦"),("wangwei","王伟"),
            ("liyang","李阳"),("zhangwei","张伟"),("lihua","李华"),("zhangdan","张丹")};
        var frames=new[]{("wozhengzaideng","我正在等","huijia","回家"),("woyue","我约","mingtianjian","明天见"),
            ("qing","请","laikaihui","来开会"),("wogei","我给","dadianhua","打电话")};
        string path=Path.Combine(Path.GetTempPath(),"YuyanNames-"+Guid.NewGuid().ToString("N")+".bin");
        var settings=new Options { Learn=true,Remember=false,Model=false };
        try
        {
            var teaching=new Engine(rime,settings,null,path);
            int setup=0;
            foreach(var (code,name) in names)
            {
                teaching.SetCode(code);
                int rank=teaching.Choices.FindIndex(c=>c.Text==name);
                int steps=Direct(teaching,name,rank);
                if(steps==Miss)throw new InvalidOperationException(name);
                setup+=code.Length+steps;
            }
            teaching.FlushLearned();
            var engine=new Engine(rime,settings,null,path);
            int total=0,first=0,top5=0,completed=0,picks=0,letters=0;
            foreach(var (code,name) in names)
            foreach(var (a,left,b,right) in frames)
            {
                string raw=a+code+b,goal=left+name+right;
                engine.SetCode(raw);
                string head=engine.Choices[0].Text;
                int rank=engine.Choices.FindIndex(c=>c.Text==goal);
                int best=Direct(engine,goal,rank);
                if(best==1){top5++;if(rank==0)first++;}
                if(best>1)
                {
                    engine.SetCode(raw);best=Math.Min(best,Local(engine,head,goal,true));
                    engine.SetCode(raw);best=Math.Min(best,Prefix(engine,goal));
                    engine.SetCode(raw);best=Math.Min(best,Prefix(engine,goal,true));
                    int split=0;
                    foreach(var (part,value) in new[]{(a,left),(code,name),(b,right)})
                    {
                        engine.SetCode(part);
                        split+=Direct(engine,value,engine.Choices.FindIndex(c=>c.Text==value));
                    }
                    best=Math.Min(best,split);
                }
                if(best<Miss){completed++;picks+=best;letters+=raw.Length;}
                total++;
                Console.WriteLine($"personal\t{raw}\t{goal}\t{head}\t{rank+1}\t{best}");
            }
            Console.WriteLine($"Preferences names={names.Length} teaching={setup} n={total} top1={first} top5={top5} completed={completed} letters={letters} picks={picks}");
        }
        finally {File.Delete(path);File.Delete(path+".tmp");}
    }
    [STAThread]
    public static int Main(string[] args)
    {
        Console.OutputEncoding=new UTF8Encoding(false);
        CultureInfo.CurrentCulture=CultureInfo.InvariantCulture;
        var paths=args.Where(x=>!x.StartsWith("--")).ToArray();
        if(paths.Length==0 && !args.Contains("--preferences"))
        {Console.Error.WriteLine("Recall [--keys] [--routes] [--multi] [--candidates] [--preferences] FILE.tsv ...");return 1;}
        using var rime=new Rime(Path.Combine(Path.GetTempPath(),"YuyanRecall-"+Process.GetCurrentProcess().Id));
        var engine=new Engine(rime,new Options { Remember=false,Model=false },null);
        foreach(string path in paths)Run(engine,path,args.Contains("--keys"),args.Contains("--routes") || args.Contains("--multi"),
            args.Contains("--candidates"),args.Contains("--multi"));
        if(args.Contains("--preferences"))Preferences(rime);
        return 0;
    }
}
