using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Pipes;
using System.Text;
using System.Threading;
using System.Windows.Forms;

namespace Yuyan;

// Isolated host for the --local test executable only. No tray, no downloads,
// no inference and no access to real application windows or user settings.
internal static class Transport
{
    [STAThread]
    public static int Main(string[] args)
    {
        using var mutex = new System.Threading.Mutex(true,Program.AppId+".Test.Lock",out bool first);
        if (!first) return 2;
        Application.EnableVisualStyles();
        using var r = new Rime(Path.Combine(Path.GetTempPath(),"YuyanTransport"));
#if YUYAN_QA
        if(args.Length>0 && args[0] is "--latency" or "--legacy-latency")
            return new InputLatency().Run(r,args[0]=="--legacy-latency",args.Length>1 ? int.Parse(args[1]) : 25);
#endif
        var settings=new Options {Model=false,Remember=false};
        var e = new Engine(r,settings,null);
        e.SetCode("nihao");e.Reset();
        using var control=new Control();
        _=control.Handle;
        using var display=args.Length>0 && args[0]=="--preview" ? new Presenter(control) : null;
        using var channel=new Channel(control,req=>{
            if(req.Operation==2)e.Reset();
            var outcome=req.Operation==5?e.Extend(req.Letters):
                req.Operation==1?e.Handle(req.Key,req.Shift):new Result(false);
            display?.Present(new Frame(e,settings,new System.Drawing.Rectangle(20,20,1,20)));
            if (Environment.GetEnvironmentVariable("YUYAN_TRACE")=="1")
                Console.WriteLine("op={0} key={1} composing={2} commit={3}",req.Operation,req.Key,e.Composing,outcome.Text.Length);
            return Channel.Reply(outcome,e);
        });
        var timer=new System.Windows.Forms.Timer {Interval=180000};
        timer.Tick+=(_,_)=>Application.ExitThread();
        timer.Start();
        Application.Run();
        return 0;
    }
}

// Offline timing probe. Start with --latency or --legacy-latency to compare
// the two scheduling paths against identical dictionaries and synthetic input.
// Use only the test pipe. No real focus changes, window presentation or model
// service. Capture the display frame before handing it to the drawing thread.
#if YUYAN_QA
internal sealed class InputLatency
{
    private readonly List<double> keys=new(), initial=new(), commits=new(), frames=new(), scheduling=new();
    private readonly int pid=Process.GetCurrentProcess().Id;
    private readonly string name="Yuyan.Test.1."+Process.GetCurrentProcess().SessionId;
    private readonly long[] sent=new long[4096];
    private NamedPipeClientStream pipe;
    private int serial, window, hits;
    private bool append;
    private static long Now()=>Stopwatch.GetTimestamp();
    private static double Millis(long start)=>(Now()-start)*1000.0/Stopwatch.Frequency;

    private string Key(int key)
    {
        bool letter=key>='A' && key<='Z';
        bool more=append && letter;
        int[] fields={ (int)Request.Magic,pid,window,more?5:1,key,0,20,20,40,++serial };
        byte[] msg=new byte[40];
        Buffer.BlockCopy(fields,0,msg,0,msg.Length);
        long start=sent[serial]=Now();
        if(pipe==null)
        {
            pipe=new NamedPipeClientStream(".",name,PipeDirection.InOut);
            pipe.Connect(3000);
            pipe.ReadMode=PipeTransmissionMode.Message;
        }
        pipe.Write(msg,0,msg.Length);
        string text="";
        if(!more)
        {
            var buf=new byte[524];
            int n=pipe.Read(buf,0,buf.Length);
            if(n<12 || (buf[4]&1)==0)throw new InvalidOperationException($"Unconsumed request {serial}");
            append=(buf[4]&16)!=0;
            text=Encoding.Unicode.GetString(buf,12,n-12);
            if((buf[4]&6)==0){pipe.Dispose();pipe=null;}
        }
        double delay=Millis(start);
        keys.Add(delay);
        if(letter&&!more)initial.Add(delay);
        if(key==32)commits.Add(delay);
        return text;
    }

    private string Type(string code,int delay)
    {
        foreach(char c in code)
        {
            Key(c=='-'?8:c-32);
            Thread.Sleep(delay);
        }
        return Key(32);
    }

    private static string Stats(List<double> raw)
    {
        double[] a=raw.ToArray();
        Array.Sort(a);
        return $"n={a.Length} median={a[a.Length/2]:F3} p95={a[(int)(a.Length*.95)]:F3} max={a[a.Length-1]:F3}";
    }

    private static void CheckDeadline()
    {
        var queue=new System.Collections.Concurrent.BlockingCollection<Action>();
        int calls=0;
        Action Next()=>queue.TryTake(out var action,3000) ? action :
            throw new TimeoutException("No refinement callback");
        using var timer=new InputRefinement(queue.Add,()=>calls++);
        timer.Update(true);
        var stale=Next();
        timer.Update(false); // A queued callback must not survive a focus change.
        stale();
        if(calls!=0)throw new InvalidOperationException("Stale refinement");
        timer.Update(true);
        stale=Next();
        timer.Update(true); // A newer key has its own full delay.
        stale();
        if(calls!=0)throw new InvalidOperationException("Early refinement");
        Next()();
        if(calls!=1)throw new InvalidOperationException("Missing refinement");
        stale();
        if(calls!=1)throw new InvalidOperationException("Duplicate refinement");
    }

    private void Replay(int interval)
    {
        if(Type("nihao",35)!="你好")throw new InvalidOperationException("First word");
        Thread.Sleep(100);
        if(Type("shuru-ufa",15)!="输入法")throw new InvalidOperationException("Backspace and correction");
        Console.WriteLine($"cold first={initial[0]:F3} keys {Stats(keys)}");
        keys.Clear();initial.Clear();commits.Clear();
        foreach(string line in File.ReadAllLines("tests/chat-017.tsv"))
        {
            if(line==""||line.StartsWith("#"))continue;
            string[] pair=line.Split('\t');
            var value=Type(pair[0],interval);
            if(value.Length==0)throw new InvalidOperationException("Empty commit");
            if(value==pair[1])hits++;
            Thread.Sleep(35);
        }
    }

    internal int Run(Rime r,bool legacy,int interval)
    {
        if(interval<0 || interval>1000)throw new ArgumentOutOfRangeException(nameof(interval));
        var options=new Options{Model=true};
        var engine=new Engine(r,options,null);
        using var target=new Control();
        window=unchecked((int)target.Handle);
        using var old=new System.Windows.Forms.Timer{ Interval=InputRefinement.Delay };
        old.Tick+=(_,_)=>{old.Stop();engine.Refine();};
        using var timer=new InputRefinement(action=>target.BeginInvoke(action),engine.Refine);
        if(legacy){engine.SetCode("nihao");engine.Reset();}
        else Host.WarmInput(engine,options);

        using var channel=new Channel(target,req=>{
            bool first=req.Operation==1 && req.Key>=Keys.A && req.Key<=Keys.Z;
            var result=req.Operation==5 ? engine.Extend(req.Letters) : engine.Handle(req.Key,req.Shift);
            long start=Now();
            if(legacy){old.Stop();if(engine.Composing)old.Start();}
            else timer.Update(engine.Composing);
            scheduling.Add(Millis(start));
            target.BeginInvoke((Action)(()=>{
                _=new Frame(engine,options,System.Drawing.Rectangle.Empty);
                if(first)frames.Add(Millis(sent[req.Serial]));
            }));
            return Channel.Reply(result,engine);
        });
        Exception failure=null;
        var writer=new Thread(()=>{
            try {Thread.Sleep(500);Replay(interval);}
            catch(Exception ex){failure=ex;}
            finally {pipe?.Dispose();target.BeginInvoke((Action)Application.ExitThread);}
        });
        writer.Start();
        Application.Run();
        writer.Join();
        if(failure!=null)throw failure;
        Console.WriteLine($"legacy={legacy} hits={hits}/{commits.Count} key_interval_ms={interval}");
        Console.WriteLine($"chat keys {Stats(keys)}");
        Console.WriteLine($"chat first {Stats(initial)}");
        Console.WriteLine($"chat commits {Stats(commits)}");
        Console.WriteLine($"first frame ready including cold start {Stats(frames)}");
        Console.WriteLine($"timer including cold start {Stats(scheduling)}");
        if(!legacy)
        {
            CheckDeadline();
            Console.WriteLine("Cancellation, rearm and single delivery passed.");
        }
        return 0;
    }
}
#endif
