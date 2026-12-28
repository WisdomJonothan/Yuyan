using System;
using System.IO;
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
        var timer=new Timer {Interval=180000};
        timer.Tick+=(_,_)=>Application.ExitThread();
        timer.Start();
        Application.Run();
        return 0;
    }
}
