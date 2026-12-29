using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Windows.Forms;
namespace Yuyan;
internal static class Preview
{
    private static void Capture(Control control, string name)
    {
        control.PerformLayout();
        using var b=new Bitmap(control.Width,control.Height);
        control.DrawToBitmap(b,new Rectangle(0,0,b.Width,b.Height));
        b.Save(Path.Combine("artifacts",name+".png"),ImageFormat.Png);
    }
    [STAThread]
    public static void Main()
    {
        Directory.CreateDirectory("artifacts");
        Application.EnableVisualStyles(); Application.SetCompatibleTextRenderingDefault(false);
        var opts=new Options();
        using var rime=new Rime(Path.Combine(Path.GetTempPath(),"YuyanScreens"));
        var e=new Engine(rime,opts,null);
        using var predictor=new Predictor();
        using var panel=new Dashboard(opts,e,predictor);
        panel.StartPosition=FormStartPosition.Manual;
        panel.Location=new Point(-15000,-15000);
        panel.ShowInTaskbar=false;
        panel.Show();
        for(int i=0;i<4;i++)
        {
            panel.Go(i);
            if(i==0)panel.Example("医生说我的身体正在逐渐","");
            Application.DoEvents();
            Capture(panel,"screen"+i);
        }
        panel.Hide();
        using var candidate=new CandidateWindow();
        void Popup(string name)
        {
            candidate.Present(new Frame(e,opts,new Rectangle(40,40,1,24)));
            candidate.Location=new Point(-15000,-15000);
            Application.DoEvents();Capture(candidate,name);
        }
        e.Example("医生说我的身体正在逐渐","");
        e.Apply(new Prediction(e.Context,"恢复正常",new(){{"恢复",.85}},1));
        e.SetCode("huifu"); Popup("candidate");
        opts.Dark=true; Popup("candidate-dark"); opts.Dark=false;
        e.SetCode("shurufa"); Popup("normal");
        e.Handle(Keys.Oemplus); Popup("page");
        e.SetCode("woxiangqubeijing"); Popup("long");
        e.SetCode("nihao"); Popup("hello");
        e.SetCode("huifu"); e.Handle(Keys.Left); Popup("cursor");
        opts.Dark=true;
        e.SetCode("xiaolian"); Popup("dark");
        opts.Large=true;
        e.SetCode("v12345.67"); Popup("money");
        e.SetCode("u"); Popup("u");
        e.Example("文件被误删了还能","huifu");
        e.Apply(new Prediction(e.Context,"恢复吗",new(){{"恢复",.84}},1));Popup("late");
        using var model=new ModelWindow();
        Capture(model,"model");
    }
}
