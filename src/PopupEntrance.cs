using System;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace Yuyan;

// Keep all window changes on the presentation thread. No input, layout or
// selection ever waits for the animation, including during fast re-entry.
internal sealed class PopupEntrance : IDisposable
{
    [DllImport("user32.dll", EntryPoint="SystemParametersInfoW")]
    private static extern bool Query(uint action, uint param, out int enabled, uint flags);
    private const uint ClientAreaAnimation=0x1042;
    private readonly Form owner;
    private readonly Timer timer=new() { Interval=15 };
    private readonly Stopwatch since=new();
    private bool animate;
    internal const int Duration=83;

    internal PopupEntrance(Form owner)
    {
        this.owner=owner;
        timer.Tick+=Advance;
    }

    internal static double Alpha(double ms)
    {
        double left=1-Math.Min(1,Math.Max(0,ms/Duration));
        return 1-.24*left*left*left;
    }

    internal void Prepare()
    {
        animate=(!since.IsRunning || since.ElapsedMilliseconds>=160) &&
            !SystemInformation.HighContrast && !SystemInformation.TerminalServerSession &&
            Query(ClientAreaAnimation,0,out int enabled,0) && enabled!=0;
        if(animate)owner.Opacity=Alpha(0);
        else if(owner.Opacity<1)owner.Opacity=1;
    }

    internal void Start()
    {
        if(!animate || !owner.Visible)return;
        since.Restart();
        timer.Start();
    }

    private void Advance(object sender,EventArgs e)
    {
        double alpha=Alpha(since.Elapsed.TotalMilliseconds);
        if(alpha>=1)timer.Stop();
        owner.Opacity=alpha;
    }

    internal void Cancel()
    {
        timer.Stop();
        since.Restart();
    }

    public void Dispose()=>timer.Dispose();
}
