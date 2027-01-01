using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Reflection;
using System.Threading;
using System.Windows.Forms;
using Timer = System.Windows.Forms.Timer;

[assembly: AssemblyTitle("语燕拼音")]
[assembly: AssemblyProduct("Yuyan")]
[assembly: AssemblyCompany("Yuyan contributors")]
[assembly: AssemblyVersion("0.1.12.0")]
[assembly: AssemblyFileVersion("0.1.12.0")]

namespace Yuyan;

internal static class Program
{
    internal const string Version = "0.1.12";
#if YUYAN_PREVIEW
    internal static readonly bool PracticeOnly = true;
#else
    internal static readonly bool PracticeOnly = false;
#endif
    internal static readonly string AppId = PracticeOnly ? @"Local\Yuyan.Preview.1" : @"Local\Yuyan.1";
    internal static string Title => PracticeOnly ? "语燕试用版" : "语燕拼音";
    [STAThread]
    internal static int Main(string[] args)
    {
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        string mode=args.Length==0 ? "" : args[0];
        using var wake = new EventWaitHandle(false, EventResetMode.AutoReset,AppId+".Open");
        using var quit = new EventWaitHandle(false, EventResetMode.AutoReset,AppId+".Quit");
        using var mutex = new Mutex(true,AppId+".Lock",out bool first);
        if(mode=="--exit") { if(!first)quit.Set();return 0; }
        if(!first) { if(mode!="--tray")wake.Set();return 0; }
        try
        {
            using var app=new Host(mode=="--tray",wake,quit);
            Application.Run(app);
            return 0;
        }
        catch(Exception e)
        {
            if(mode!="--tray") MessageBox.Show("无法启动语燕。\n"+e.Message,"语燕拼音",MessageBoxButtons.OK,MessageBoxIcon.Error);
            return 1;
        }
        finally { mutex.ReleaseMutex(); }
    }
}

// A WinForms Timer creates and destroys a hidden window on Start/Stop.
// Never do that on every IPC transaction. Only the deadline timer is on
// the pool. Decoding, cancellation and the final deadline check stay on
// the owner's STA, including when an older callback is already queued.
internal sealed class InputRefinement : IDisposable
{
    internal const int Delay = 145;
    private readonly System.Threading.Timer timer;
    private readonly Action refine;
    private readonly Stopwatch clock = Stopwatch.StartNew();
    private long due;

    internal InputRefinement(Action<Action> post, Action refine)
    {
        this.refine=refine;
        timer=new System.Threading.Timer(_=>post(Check),null,Timeout.Infinite,Timeout.Infinite);
    }

    internal void Update(bool enabled)
    {
        if(!enabled && due==0)return;
        due=enabled ? clock.ElapsedMilliseconds+Delay : 0;
        timer.Change(enabled ? Delay : Timeout.Infinite,Timeout.Infinite);
    }

    private void Check()
    {
        if(due==0)return;
        long remaining=due-clock.ElapsedMilliseconds;
        if(remaining>0)
        {
            timer.Change((int)remaining,Timeout.Infinite);
            return;
        }
        due=0;
        refine();
    }

    public void Dispose()
    {
        due=0;
        timer.Dispose();
    }
}

internal sealed class Host : ApplicationContext
{
    private readonly Rime rime;
    private readonly Options settings;
    private readonly Predictor predictor;
    private readonly Engine engine;
    private readonly Dashboard panel;
    private readonly Presenter popup;
    private readonly Channel channel;
    private readonly Timer idle = new() { Interval = 220 };
    private readonly InputRefinement refine;
    private readonly Stopwatch elapsed = Stopwatch.StartNew();
    private readonly NotifyIcon tray;
    private readonly RegisteredWaitHandle wakeHandle, quitHandle;
    private Request active;
    private bool preview, closing, paintPending, toast;
    private int? pick;
    private long pickUntil;
    private ToolStripMenuItem privacy;
    private Rectangle lastCaret;

    internal Host(bool background, WaitHandle wake, WaitHandle quit)
    {
        settings=Options.Load();
        rime=new Rime(Path.Combine(Options.Home,"rime"));
        predictor=new Predictor();
        engine=new Engine(rime,settings,predictor,Path.Combine(Options.Home,"words.bin"));
        refine=new InputRefinement(Dispatch,engine.Refine);
        panel=new Dashboard(settings,engine,predictor);
        _=panel.Handle;
        popup=new Presenter(panel,settings);
        WarmInput(engine,settings);
        tray=MakeTray();
        panel.ExitRequested+=ConfirmExit;
        panel.RefreshPopup+=()=>{ preview=true; AfterInput(false); };
        panel.ResetInput+=()=>{ if(preview) Reset(); };
        panel.KeyStroke+=(k,shift)=>{
            if(!preview) { Reset(); preview=true; }
            Result result=engine.Handle(k,shift);
            panel.LastEaten=result.Eaten;
            panel.Commit(result.Text);
            AfterInput(k==Keys.ShiftKey);
        };
        panel.SaveOptions+=Save;
        panel.SaveAppearance+=Persist;
        panel.Privacy+=ChangePrivacy;
        panel.ShowSetup+=()=>{
            using var form=new ModelWindow();
            form.ShowDialog(panel);
            if (form.Succeeded) { settings.Model=true; Save(); }
            predictor.Retry();
            panel.UpdateState();
        };
        predictor.Changed+=panel.UpdateState;
        engine.Refresh+=QueuePaint;
        popup.Chosen+=OnChoice;
        idle.Tick+=(_,_)=>{
            engine.ExpireVoice();
            if (elapsed.ElapsedMilliseconds>450)engine.FlushLearned();
            if (toast && elapsed.ElapsedMilliseconds>870) { toast=false; popup.Hide(); }
            if (!preview && active.Pid!=0 && (!active.IsFront || !active.ValidWindow())) { Reset(); return; }
            if (elapsed.ElapsedMilliseconds>4500 && !engine.Composing && popup.Visible)
            {
                engine.DismissHint();
                popup.Hide();
            }
            if (elapsed.ElapsedMilliseconds>30000 && (engine.Context.Length!=0 || engine.Composing)) Reset();
        };
        idle.Start();
        if (!Program.PracticeOnly) channel=new Channel(panel, Receive);
        wakeHandle=ThreadPool.RegisterWaitForSingleObject(wake,(_,_)=>Dispatch(panel.Reveal),null,-1,false);
        quitHandle=ThreadPool.RegisterWaitForSingleObject(quit,(_,_)=>Dispatch(ExitThread),null,-1,false);
        if(!background) panel.Reveal();
    }

    internal static void WarmInput(Engine e, Options options)
    {
        // Exercise the real first key, appended letters, reply serialization
        // and frame projection before opening the pipe. Never select a word,
        // train, send a model request or show the synthetic frame.
        e.Handle(Keys.N);
        var result=e.Extend("ihao");
        _=Channel.Reply(result,e);
        _=new Frame(e,options,Rectangle.Empty);
        e.Reset();
    }

    private void Dispatch(Action fn)
    {
        if (closing) return;
        try { panel.BeginInvoke(fn); } catch(InvalidOperationException) { }
    }

    private NotifyIcon MakeTray()
    {
        var menu=new ContextMenuStrip{ShowImageMargin=false,Font=new Font("Microsoft YaHei UI",10)};
        menu.Items.Add(Program.Title+" · 试打",null,(_,_)=>{panel.Go(0);panel.Reveal();});
        menu.Items.Add("语音草稿",null,(_,_)=>panel.OpenVoice());
        menu.Items.Add("输入设置",null,(_,_)=>{panel.Go(1);panel.Reveal();});
        menu.Items.Add("词库与学习",null,(_,_)=>{panel.Go(5);panel.Reveal();});
        menu.Items.Add("候选窗外观",null,(_,_)=>{panel.Go(4);panel.Reveal();});
        menu.Items.Add("快捷短语",null,(_,_)=>{panel.Go(2);panel.Reveal();});
        menu.Items.Add(new ToolStripSeparator());
        privacy=new ToolStripMenuItem("隐私模式");
        privacy.Click+=(_,_)=>{ChangePrivacy(!engine.Private);if(panel.Visible)panel.Go(1);};
        menu.Items.Add(privacy);
        menu.Items.Add("清除本次选词记忆",null,(_,_)=>{Reset();engine.ClearMemory();});
        menu.Items.Add("清空置顶词",null,(_,_)=>{
            if(settings.Pins.Count>0 && MessageBox.Show("清空全部手动置顶词？快捷短语会保留。","语燕",
                MessageBoxButtons.OKCancel,MessageBoxIcon.Question)==DialogResult.OK)
            {settings.Pins.Clear();Save();}
        });
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("退出语燕",null,(_,_)=>ConfirmExit());
        var icon=new NotifyIcon {
            Icon=Icon.ExtractAssociatedIcon(Application.ExecutablePath),
            Text=Program.Title+" · 双击打开", ContextMenuStrip=menu,Visible=true
        };
        icon.DoubleClick+=(_,_)=>panel.Reveal();
        return icon;
    }

    private void ConfirmExit()
    {
        if(Program.PracticeOnly){ExitThread();return;}
        if(MessageBox.Show("退出后语燕将暂停输入。可从开始菜单重新打开。确认退出？","语燕",
            MessageBoxButtons.YesNo,MessageBoxIcon.Question)==DialogResult.Yes) ExitThread();
    }

    private void Save()
    {
        Reset();
        engine.Reload();
        Persist();
    }
    private void Persist()
    {
        try { settings.Save(); }
        catch(Exception e) when(e is IOException || e is UnauthorizedAccessException)
        { MessageBox.Show(panel,"本次设置已生效，但保存失败。请检查本地磁盘空间和权限。","语燕"); }
    }
    private void ChangePrivacy(bool value)
    {
        if(value)panel.CloseVoice();
        Reset();engine.SetPrivate(value);privacy.Checked=value;
        tray.Text=Program.Title+(value ? " · 隐私模式" : " · 双击打开");
        panel.UpdateState();
    }
    private void Reset()
    {
        refine.Update(false);
        preview=false; pick=null; toast=false; active=default;
        engine.Reset();
        popup.Hide();
    }
    private Result Pick(int index) => index switch {
        -2 => engine.Handle(Keys.PageUp),
        -3 => engine.Handle(Keys.PageDown),
        _ => engine.Click(index)
    };
    private void OnChoice(int index)
    {
        if(index>=100 && index<Engine.EditPickBase)
        {
            if((preview&&panel.Testing || active.IsFront && active.ValidWindow()) && engine.TogglePin(index-100))
            { Persist();QueuePaint(); }
            return;
        }
        if(preview && panel.Testing)
        {
            var result=Pick(index);
            panel.Commit(result.Text);
            AfterInput(false);
        }
        else if (active.IsFront && active.ValidWindow())
        {
            pick=index;pickUntil=elapsed.ElapsedMilliseconds+500;
            active.NotifyPick();
        }
        else Reset();
    }

    private byte[] Receive(Request req)
    {
        byte[] Pass() => Channel.Reply(new Result(false),engine);
        if(closing) return Pass();
        if(req.Operation==2)
        {
            if (active.Same(req)) Reset();
            return Pass();
        }
        if (!req.IsFront) { if(active.Same(req))Reset(); return Pass(); }
        if (!active.Same(req))
        {
            if (req.Operation!=1) return Pass();
            Reset();
        }
        if(req.Operation==3 && (!pick.HasValue || elapsed.ElapsedMilliseconds>pickUntil))return Pass();
        if(req.Operation==5 && (!engine.Composing || engine.Partial || engine.Ascii))return Pass();
        active=req;
        if (Math.Abs((long)req.X)<100000 && Math.Abs((long)req.Top)<100000 &&
            Math.Abs((long)req.Bottom - req.Top)<10000)
            lastCaret=new Rectangle(req.X,req.Top,1,Math.Max(1,req.Bottom-req.Top));
        if(req.Operation==4) { QueuePaint(); return Pass(); }
        Result result = req.Operation==3 ? Pick(pick.Value) :
            req.Operation==5 ? engine.Extend(req.Letters) : engine.Handle(req.Key,req.Shift);
        pick=null;
        AfterInput(req.Key==Keys.ShiftKey);
        return Channel.Reply(result,engine);
    }

    private void AfterInput(bool shift)
    {
        elapsed.Restart();toast=shift;
        refine.Update(engine.Composing && settings.Model && !engine.Private);
        if(panel.Visible)panel.UpdateState();
        QueuePaint();
    }

    private void QueuePaint()
    {
        if(paintPending || closing)return;
        paintPending=true;
        Dispatch(()=>{
            paintPending=false;
            if (closing)return;
            if (preview && panel.Testing) lastCaret=panel.Caret();
            else if (!active.IsFront) {popup.Hide();return;}
            popup.Present(new Frame(engine,settings,lastCaret,toast ? (engine.Ascii ? "英" : "中") : ""));
        });
    }

    protected override void Dispose(bool disposing)
    {
        if(disposing && !closing)
        {
            closing=true;
            engine.FlushLearned();
            wakeHandle.Unregister(null);quitHandle.Unregister(null);
            idle.Stop();refine.Update(false);
            channel?.Dispose();
            tray.Visible=false;
            tray.ContextMenuStrip.Dispose();tray.Icon.Dispose();tray.Dispose();
            popup.Dispose();
            panel.CloseVoice();panel.AllowClose=true;panel.Dispose();
            idle.Dispose();refine.Dispose();
            predictor.Dispose();rime.Dispose();
        }
        base.Dispose(disposing);
    }
}
