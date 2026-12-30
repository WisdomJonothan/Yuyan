using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Text;
using System.Web.Script.Serialization;
using System.Windows.Forms;

namespace Yuyan;

// Build this same file against either v0.1.3 or the current src directory.
// Both executables should use the same data/ directory. Synthetic selections
// only. A key, page change, or mouse click counts once. This is not elapsed time.
internal static class Workflow
{
    private const int Miss=100000;
    private static void Set(Options options,string key,bool value) =>
        typeof(Options).GetProperty(key)?.SetValue(options,value);
    private static Engine Open(Rime rime,Options options,string path)
    {
        var ctor=typeof(Engine).GetConstructors(BindingFlags.Instance|BindingFlags.NonPublic).Single();
        return (Engine)ctor.Invoke(new object[]{rime,options,null,path}.Take(ctor.GetParameters().Length).ToArray());
    }
    private static void Type(Engine engine,string code)
    {
        engine.Reset();
        foreach(char ch in code)engine.Handle(ch=='\'' ? Keys.OemQuotes : Keys.A+(ch-'a'));
    }
    private static int Pick(Engine engine,string goal,int maxPages)
    {
        for (int page=0;page<maxPages;page++)
        {
            int start=engine.Page*Engine.PageSize;
            for(int i=0;i<Engine.PageSize && i+start<engine.Choices.Count;i++)
                if(engine.Choices[i+start].Text==goal)
                    return engine.Handle(Keys.D1+i).Text==goal ? page+1 : Miss;
            if (!engine.HasMore || page+1>=maxPages)break;
            engine.Handle(Keys.PageDown);
        }
        return Miss;
    }
    private static int Spell(Engine engine,string[] sounds,string goal)
    {
        int actions=0;
        for (int i=0;i<sounds.Length;i++)
        {
            Type(engine,sounds[i]);
            actions+=sounds[i].Length+Pick(engine,goal[i].ToString(),64);
        }
        return actions;
    }
    private static void TermsRun(Engine engine,Options settings)
    {
        int total=0,first=0,top5=0,fullFirst=0,full5=0,actions=0,completed=0,inside=0;
        foreach(string line in File.ReadLines(Path.Combine("tests","work-terms.tsv")))
        {
            if (line.StartsWith("#") || line.Length==0)continue;
            var row=line.Split('\t');
            Set(settings,"Tech",row[0]=="tech");
            Set(settings,"Office",row[0]=="office");
            Set(settings,"Engineering",row[0]=="engineering");
            string goal=row[2];
            string[] parts=row[1].Split('\'');
            string code=new string(parts.Select(s=>s[0]).ToArray()), full=string.Concat(parts);
            Type(engine,code);
            string head=engine.Choices.FirstOrDefault()?.Text;
            int brief=Pick(engine,goal,5);
            if(brief==1){top5++;if(head==goal)first++;}
            Type(engine,full);
            if(engine.Choices.FirstOrDefault()?.Text==goal) fullFirst++;
            int longPick=Pick(engine,goal,5);
            if(longPick==1)full5++;
            // Predeclared routes. Try initials within five pages, then full
            // spelling within five pages, then individual syllables. Compare
            // completed routes, with perfect advance knowledge of their cost.
            int count=Math.Min(brief+code.Length,longPick+full.Length);
            if(count>=Miss)count=Spell(engine,parts,goal);
            if(count<Miss){actions+=count;completed++;}
            Type(engine,"wojuede"+full+"henzhongyao");
            if(Pick(engine,"我觉得"+goal+"很重要",1)==1)inside++;
            Console.WriteLine($"term\t{row[0]}\t{code}\t{goal}\t{head}\t{brief}\t{longPick}\t{count}");
            total++;
        }
        Console.WriteLine($"Terms n={total} initial_top1={first} initial_top5={top5} full_top1={fullFirst} full_top5={full5} inside_top5={inside} completed={completed} actions={actions}");
    }

    private static string TestPath(Guid id)=>Path.Combine(Path.GetTempPath(),"YuyanWorkflow-"+id.ToString("N"));
    private static void Teach(Rime rime,string path,bool pin)
    {
        var settings=new Options{Model=false};
        Set(settings,"Learn",!pin);
        var first=Open(rime,settings,pin ? null : path+".bin");
        var words=new Dictionary<string,string>();
        int actions=0;
        foreach(var code in "shi zhi yi yu ji wei li xin wu qi zhang shen shang qin zheng".Split(' '))
        {
            Type(first,code);first.Handle(Keys.PageDown);first.Handle(Keys.PageDown);
            string goal=first.Choices[2*Engine.PageSize].Text;
            // Right-clicking to pin returns to page one. Enter the pinned
            // candidate there, just as in the normal Windows popup.
            if(pin && !first.TogglePin(0))throw new InvalidOperationException("Pin "+code);
            string word=first.Handle(Keys.D1).Text;
            if(word.Length==0 || word!=goal)throw new InvalidOperationException(code);
            words[code]=word;
            actions+=code.Length+3+(pin ? 1 : 0);
        }
        typeof(Engine).GetMethod("FlushLearned",BindingFlags.Instance|BindingFlags.NonPublic)?.Invoke(first,null);
        // Serialize only synthetic test data and settings, outside Options.Home.
        var writer=new JavaScriptSerializer();
        string label=pin ? "Pinned" : "Repeat";
        File.WriteAllText(path+"."+label,writer.Serialize(settings));
        File.WriteAllText(path+".goals",writer.Serialize(words));
        Console.WriteLine($"Teach mode={label} n={words.Count} actions={actions}");
    }
    private static void Repeat(Rime rime,string path,bool pin)
    {
        var reader=new JavaScriptSerializer();
        string label=pin ? "Pinned" : "Repeat";
        var settings=reader.Deserialize<Options>(File.ReadAllText(path+"."+label));
        var words=reader.Deserialize<Dictionary<string,string>>(File.ReadAllText(path+".goals"));
        var second=Open(rime,settings,pin ? null : path+".bin");
        int head=0,actions=0;
        foreach(var pair in words)
        {
            Type(second,pair.Key);
            if(second.Choices[0].Text==pair.Value)head++;
            int pick=Pick(second,pair.Value,5);
            if(pick>=Miss)throw new InvalidOperationException(pair.Key);
            actions+=pair.Key.Length+pick;
        }
        Console.WriteLine($"{label} n={words.Count} top1={head} actions={actions}");
    }
    private static void Reload(Guid id)
    {
        using var child=Process.Start(new ProcessStartInfo(Assembly.GetExecutingAssembly().Location,
            "--reload "+id.ToString("N")) { UseShellExecute=false,CreateNoWindow=true,RedirectStandardOutput=true,
            StandardOutputEncoding=Encoding.UTF8 });
        string output=child.StandardOutput.ReadToEnd();
        child.WaitForExit();
        if(child.ExitCode!=0)throw new InvalidOperationException("Reload failed");
        Console.Write(output);
    }

    // The intended sentence is known. Use the same first-page check on both
    // versions. If it misses, try a single replacement in the new UI. The
    // common fallback cancels and retypes the three prescribed chunks.
    private static void Repair(Engine engine)
    {
        int total=0,completed=0,actions=0,corrected=0;
        foreach (var task in new[]{
            ("bangwodai","bei","kafei","帮我带","杯","咖啡"),
            ("wo","yuding","dehuochepiao","我","预订","的火车票"),
            ("womenxuyao","zai","taolunyixia","我们需要","再","讨论一下"),
            ("wo","xiang","womama","我","像","我妈妈"),
            ("wo","mai","liangduohua","我","卖","两朵花"),
            ("wo","jiao","lishi","我","教","历史"),
            ("qing","jiang","woyigegushiba","请","讲","我一个故事吧"),
            ("wo","xin","guoni","我","信","过你"),
            ("wo","jiao","nixuezhongwen","我","教","你学中文"),
            ("wo","xiang","wobaba","我","像","我爸爸")
        })
        {
            var (left,mid,right,a,b,c)=task;
            string raw=left+mid+right,goal=a+b+c;
            total++;
            Type(engine,raw);
            if(Pick(engine,goal,1)==1){completed++;actions+=raw.Length+1;continue;}
            string original=engine.Choices[0].Text;
            int replacement=Miss;
            if(original.Length==goal.Length && engine.Click(200+a.Length).Eaten)
            {
                for (int page=0;page<5;page++)
                {
                    int offset=page*Engine.PageSize;
                    int index=engine.Choices.Skip(offset).Take(Engine.PageSize).ToList().FindIndex(x=>x.Text==b);
                    if(index>=0)
                    {
                        engine.Handle(Keys.D1+index);
                        if(engine.Handle(Keys.Space).Text==goal)replacement=raw.Length+3+page;
                        break;
                    }
                    if(!engine.HasMore)break;
                    engine.Handle(Keys.PageDown);
                }
            }
            Type(engine,raw);
            engine.Handle(Keys.Escape);
            int fallback=raw.Length+1;
            foreach(var (code,text) in new[]{(left,a),(mid,b),(right,c)})
            {
                Type(engine,code);
                fallback+=code.Length+Pick(engine,text,16);
            }
            int best=Math.Min(replacement,fallback);
            if(best<Miss){completed++;actions+=best;if(replacement==best)corrected++;}
            Console.WriteLine($"edit\t{goal}\t{original}\t{replacement}\t{fallback}");
        }
        Console.WriteLine($"Repair n={total} completed={completed} local={corrected} actions={actions}");
    }

    // This is a recoverability measure, not automatic accuracy. The reference
    // provides the location of the first wrong character. One click there,
    // one local selection, then Space must reproduce the whole reference.
    private static void SampleRepair(Engine engine,string set)
    {
        int n=0,top=0,offered=0,local5=0,local25=0;
        foreach(string line in File.ReadLines(Path.Combine("out",set+".tsv")))
        {
            if(line.Length==0 || line.StartsWith("#"))continue;
            var row=line.Split('\t');
            string goal=row[1];
            engine.Reset();
            engine.SetCode(row[0]);
            n++;
            var original=engine.Choices.FirstOrDefault()?.Text;
            if(original==goal)top++;
            if(Pick(engine,goal,1)==1){offered++;continue;}
            if(original==null || original.Length!=goal.Length || original==goal)continue;
            int at=0;
            while(original[at]==goal[at])at++;
            if(!engine.Click(200+at).Eaten)continue;
            for(int page=0;page<5;page++)
            {
                int i=engine.Choices.Skip(page*Engine.PageSize).Take(Engine.PageSize).ToList().FindIndex(c=>
                    at+c.Text.Length<=goal.Length && original.Remove(at,c.Text.Length).Insert(at,c.Text)==goal);
                if(i>=0)
                {
                    engine.Handle(Keys.D1+i);
                    if(engine.Handle(Keys.Space).Text==goal){local25++;if(page==0)local5++;}
                    break;
                }
                if(!engine.HasMore)break;
                engine.Handle(Keys.PageDown);
            }
        }
        Console.WriteLine($"SampleRepair set={set} n={n} top1={top} first_page={offered} extra_local5={local5} extra_local25={local25}");
    }
    [STAThread]
    public static void Main(string[] args)
    {
        Console.OutputEncoding=new UTF8Encoding(false);
        if(args.Length==2 && args[0]=="--reload")
        {
            using var child=new Rime(Path.Combine(Path.GetTempPath(),"YuyanWorkflowReplay"));
            string test=TestPath(Guid.ParseExact(args[1],"N"));
            Repeat(child,test,false);
            Repeat(child,test,true);
            return;
        }
        var id=Guid.NewGuid();
        string path=TestPath(id);
        try
        {
            using var rime=new Rime(Path.Combine(Path.GetTempPath(),"YuyanWorkflowRime"));
            var settings=new Options{Remember=false,Model=false};
            TermsRun(Open(rime,settings,null),settings);
            var edits=Open(rime,new Options{Remember=false,Model=false},null);
            Repair(edits);
            if(args.Contains("--sample-repair"))
                foreach(var name in new[]{"tatoeba","tatoeba-extra","tatoeba-release"})SampleRepair(edits,name);
            Teach(rime,path,false);
            Teach(rime,path,true);
            Reload(id);
        }
        finally
        {
            foreach(var suffix in new[]{".bin",".bin.tmp",".Repeat",".Pinned",".goals"})File.Delete(path+suffix);
        }
    }
}
