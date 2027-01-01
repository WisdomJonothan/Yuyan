using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Linq;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;

namespace Yuyan;
internal static class Motion
{
    // CandidateWindow draws directly in OnPaint without raising Control.Paint.
    private sealed class PaintCount : NativeWindow, IDisposable
    {
        internal int Count;
        internal PaintCount(CandidateWindow popup)=>AssignHandle(popup.Handle);
        protected override void WndProc(ref Message msg){
            if(msg.Msg==15)Count++;
            base.WndProc(ref msg);
        }
        public void Dispose()=>ReleaseHandle();
    }
    [DllImport("user32.dll",CharSet=CharSet.Unicode,SetLastError=true)] static extern IntPtr CreateDesktop(string name,IntPtr device,IntPtr mode,int flags,int access,IntPtr security);
    [DllImport("user32.dll",SetLastError=true)] static extern bool SetThreadDesktop(IntPtr d);
    [DllImport("user32.dll")] static extern bool CloseDesktop(IntPtr d);
    static readonly List<string> rows=new();
    public static int Main(string[] args)
    {
        // Only this new thread joins the private non-input desktop. Never switch desktops.
        IntPtr d=CreateDesktop("YuyanPopup"+Guid.NewGuid().ToString("N"),IntPtr.Zero,IntPtr.Zero,0,0x0002|0x0001|0x0040|0x0080,IntPtr.Zero);
        if(d==IntPtr.Zero){Console.WriteLine("desktop error "+Marshal.GetLastWin32Error());return 3;}
        Exception fail=null;
        var t=new Thread(()=>{
            try{
                if(!SetThreadDesktop(d))throw new System.ComponentModel.Win32Exception(Marshal.GetLastWin32Error());
                Run(args);
            }catch(Exception ex){fail=ex;}
        });
        t.SetApartmentState(ApartmentState.MTA);t.Start();t.Join();CloseDesktop(d);
        if(fail!=null){Console.WriteLine(fail);return 1;}
        foreach(string line in rows)Console.WriteLine(line);
        return 0;
    }
    // Use the same fixture unchanged against 0.1.8 and newer versions.
    static void Set(Frame f,string name,object value)=>typeof(Frame).GetField(name,BindingFlags.NonPublic|BindingFlags.Instance).SetValue(f,value);
    static string Stats(List<double> data)
    {
        data.Sort();
        return $"{data[(data.Count-1)/2]:F2}/{data[(int)Math.Ceiling(data.Count*.95)-1]:F2}/{data.Last():F2}";
    }
    static long Now()=>Stopwatch.GetTimestamp();
    static double Ms(long ticks)=>(Now()-ticks)*1000d/Stopwatch.Frequency;
    static void Run(string[] args)
    {
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        string skin=args.Length>0 ? args[0] : "palace";
        var o=new Options{ CandidateSkin=skin };
        using var w=new CandidateWindow();
        _=w.Handle;
        var area=Screen.PrimaryScreen.WorkingArea;
        bool edge=args.Length>1 && args[1]=="edge";
        var a=new Frame(o,new[]{"你","呢","拟","泥","尼"});
        var b=new Frame(o,new[]{"你到家了吗","你到家了","你到家","你到","你"});
        var c=new Frame(o,new[]{"你","呢","拟","泥","尼"});
        var d=new Frame(o,new[]{"她","他","它","塔","踏"});
        var duplicate=new Frame(o,new[]{"你","呢","拟","泥","尼"});
        Set(c,"Hint","你到家了吗");
        foreach(var f in new[]{a,b,c,d,duplicate})
            Set(f,"Caret",new Rectangle(area.Left+80,edge?area.Bottom-145:area.Top+130,1,18));
        rows.Add($"skin={skin} edge={edge} work={area} dpi={w.DeviceDpi} (median/p95/max in ms)");
        using var counter=new PaintCount(w);
        // Use "palace edge warm" to time the first key after launch has
        // settled. The optional prepaint must never display a sample window.
        var warm=typeof(CandidateWindow).GetMethod("Warm",BindingFlags.NonPublic|BindingFlags.Instance);
        bool warmed=args.Contains("warm") && warm!=null;
        if(warmed)
        {
            long start=Now();
            warm.Invoke(w,new object[]{new Frame(o,new[]{"你好","拟好","你","呢","尼"})});
            if(w.Visible)throw new Exception("prepaint displayed a window");
            rows.Add($"prepaint={Ms(start):F2}");
        }
        var total=Now();
        w.Present(a);
        long show=Now();
        w.Update();Application.DoEvents();
        rows.Add($"{(warmed?"ready":"cold")} call={(show-total)*1000.0/Stopwatch.Frequency:F2} total={Ms(total):F2} area={w.Bounds} visible={w.Visible}");
        if(!w.Visible)throw new Exception("not visible");
        // Measure where the first clickable candidate actually is, since
        // extending the top of the window does not imply moving its text.
        int FirstY()
        {
            for(int y=0;y<w.Height;y++)
                if(w.Hit(new Point(20,y))==0)return w.Top+y;
            throw new InvalidOperationException("Missing first candidate");
        }
        void Phase(string name,Frame first, Frame second,bool hide,int n)
        {
            List<double> calls=new(), delivery=new(), hides=new();
            int resized=0,changed=0,moved=0,travel=0,dy=0;
            void OnSize(object sender,EventArgs e)=>resized++;
            w.SizeChanged+=OnSize;
            Rectangle prev=w.Bounds;
            string pair="";
            int p0=counter.Count;
            int priorY=FirstY(),targetMoves=0,targetTravel=0;
            for(int i=0;i<n;i++){
                if(hide){
                    long t=Now();w.Hide();
                    if(w.Visible)throw new Exception("hide delayed");
                    Application.DoEvents();hides.Add(Ms(t));
                }
                long start=Now();
                w.Present(i%2==0?first:second);calls.Add(Ms(start));
                w.Update();Application.DoEvents();delivery.Add(Ms(start));
                if(!w.Visible)throw new Exception("show delayed");
                var r=w.Bounds;
                int target=FirstY();
                if(target!=priorY)targetMoves++;
                targetTravel+=Math.Abs(target-priorY);
                priorY=target;
                if(i<2)pair+=$" {r.X},{r.Y}:{r.Width}x{r.Height}";
                if(r.Size!=prev.Size)changed++;
                if(r.Location!=prev.Location)moved++;
                travel+=Math.Abs(r.Width-prev.Width)+Math.Abs(r.Height-prev.Height);dy+=Math.Abs(r.Top-prev.Top);
                prev=r;
                Thread.Sleep(8);
            }
            w.SizeChanged-=OnSize;
            if(name=="words" && counter.Count-p0<n)throw new Exception("changed text not repainted");
            if(warmed && name=="same" && counter.Count-p0>=n)
                throw new Exception("identical frames repainted on every notification");
            if(warmed && edge && name=="hint" && targetMoves!=0)
                throw new Exception("hint moved the first click target");
            rows.Add($"{name} n={n} call={Stats(calls)} update={Stats(delivery)} resize={resized} changes={changed} moved={moved} sizeTravel={travel} yTravel={dy} targetMoves={targetMoves} targetTravel={targetTravel} paints={counter.Count-p0}"+(hide?" hide="+Stats(hides):"")+pair);
        }
        Phase("same",a,duplicate,false,20);
        Phase("words",d,a,false,20);
        Phase("width",b,a,false,40);
        w.Hide();
        w.Present(a);w.Update();Application.DoEvents();
        Phase("hint",c,a,false,40);
        Phase("hide",a,a,true,20);
        w.Hide();
    }
}
