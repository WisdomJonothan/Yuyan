using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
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
        var opts=new Options{ CandidateSkin="light" };
        using var rime=new Rime(Path.Combine(Path.GetTempPath(),"YuyanScreens"));
        var e=new Engine(rime,opts,null);
        using var predictor=new Predictor();
        using var panel=new Dashboard(opts,e,predictor);
        panel.StartPosition=FormStartPosition.Manual;
        panel.Location=new Point(-15000,-15000);
        panel.ShowInTaskbar=false;
        panel.Show();
        for(int i=0;i<5;i++)
        {
            panel.Go(i);
            if(i==0)panel.Example("医生说我的身体正在逐渐","");
            Application.DoEvents();
            Capture(panel,"screen"+i);
        }
        var widgets=panel.Controls.OfType<Panel>().Single().Controls.OfType<Panel>()
            .SelectMany(p=>p.Controls.Cast<Control>()).ToArray();
        void Press(string label) => widgets.OfType<ActionButton>().Single(b=>b.Text==label).PerformClick();
        int saves=0;
        panel.SaveAppearance+=()=>saves++;
        widgets.OfType<RadioButton>().Single(b=>b.AccessibleName=="暮紫").Checked=true;
        Press("大号"); Press("竖排");
        if (opts.CandidateSkin!="violet" || opts.CandidateSize!=22 || !opts.Vertical || saves!=3)
            throw new InvalidOperationException("Appearance controls");
        Application.DoEvents();
        Capture(panel,"screen4-violet");
        Press("恢复默认外观");
        if (opts.CandidateSkin!="system" || opts.CandidateSize!=16 || opts.Vertical || saves!=4)
            throw new InvalidOperationException("Appearance reset");
        foreach (string label in new[] { "云岫", "星湾", "丹阙", "星轨", "竹笺", "烟汀" })
        {
            widgets.OfType<RadioButton>().Single(b=>b.AccessibleName==label).Checked=true;
            Application.DoEvents();
            Capture(panel,"screen4-"+opts.CandidateSkin);
            Press("竖排");
            Application.DoEvents();
            Capture(panel,"screen4-"+opts.CandidateSkin+"-vertical");
            Press("横排");
        }
        opts.CandidateSkin="light";
        panel.Go(5);
        foreach(var box in panel.Controls.OfType<Panel>().Single().Controls.OfType<Panel>()
                .SelectMany(p=>p.Controls.OfType<CheckBox>()))
            if (box.Text.StartsWith("科技") || box.Text.StartsWith("工程"))box.Checked=true;
        if(!opts.Tech || !opts.Engineering || opts.Office || opts.Learn)throw new Exception("domain toggles");
        Application.DoEvents();
        Capture(panel,"screen5");
        panel.Go(2);
        var phrase=panel.Controls.OfType<Panel>().Single().Controls.OfType<Panel>()
            .SelectMany(p=>p.Controls.OfType<TextBox>()).Single(b=>b.AccessibleName=="短语");
        phrase.Text="路上注意安全！";
        Application.DoEvents();
        Capture(panel,"shortcuts");
        opts.Learn=true;e.Reload();
        foreach(var code in new[]{"huifu","liming","yiyi"}){e.SetCode(code);e.Handle(Keys.D2);}
        panel.Go(6);
        Application.DoEvents();
        var pane=panel.Controls.OfType<Panel>().Single().Controls.OfType<Panel>().Single();
        var table=pane.Controls.OfType<ListView>().Single();
        var search=pane.Controls.OfType<TextBox>().Single();
        if(table.Items.Count<2)throw new Exception("preference list");
        Capture(panel,"word-memory");
        search.Text="huifu";
        if(table.Items.Count!=1 || table.Items[0].Text!="恢复")throw new Exception("search personal word");
        e.SetPrivate(true);panel.Go(6);
        if(!table.IsDisposed)throw new Exception("private preference view");
        e.SetPrivate(false);opts.Learn=false;e.Reload();
        panel.Hide();
        var terms=new VoiceTerms(null);
        using(var voice=new VoiceWindow(e,terms))
        {
            voice.StartPosition=FormStartPosition.Manual;
            voice.Location=new Point(-15000,-15000);
            voice.ShowInTaskbar=false;voice.Show();
            voice.Receive("通知小明，明天下午三点开会。",false);
            voice.Receive("小事黄晓明的小",true);
            Application.DoEvents();
            var draft=voice.Controls.OfType<TextBox>().Single(b=>b.AccessibleName=="草稿");
            if(draft.Text!="通知晓明，明天下午三点开会。")throw new Exception("voice edit preview");
            if(terms.Items.Count!=0||!voice.Controls.OfType<ActionButton>().Any(b=>b.Text=="记住改法"))throw new Exception("explicit confirmation");
            Capture(voice,"voice-draft");
            voice.Controls.OfType<ActionButton>().Single(b=>b.Text=="撤销").PerformClick();
            if(draft.Text!="通知小明，明天下午三点开会。")throw new Exception("voice undo");
            voice.Controls.OfType<ActionButton>().Single(b=>b.Text=="去掉末尾句号").PerformClick();
            if(draft.Text!="通知小明，明天下午三点开会")throw new Exception("trim final punctuation only");
            voice.Receive("撤销",true);
            terms.Save(new("语嫣拼音","语燕拼音"),out _);
            terms.Save(new("小明","晓明","项目"),out _);
            using(var editor=new VoiceTermsWindow(terms,new("林工","凌工","评审"),voice.ClientSize.Width/630f))
            {
                editor.StartPosition=FormStartPosition.Manual;editor.Location=voice.Location;
                editor.Show();Application.DoEvents();Capture(editor,"voice-terms");
                editor.Controls.OfType<ActionButton>().Single(b=>b.Text=="保存").PerformClick();
                if(!editor.Changed||terms.Items.Count!=3)throw new Exception("dictionary editor");
                editor.Close();
            }
            voice.Receive("项目通知小明",false);
            if(draft.Text!="通知小明，明天下午三点开会。\r\n项目通知晓明")throw new Exception("new dictation only");
            voice.Receive("撤销",true);
            if(!draft.Text.EndsWith("项目通知小明",StringComparison.Ordinal))throw new Exception("undo replacement leaves dictation");
            voice.Close();
        }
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
        opts.CandidateSkin="dark"; Popup("candidate-dark");
        opts.CandidateSkin="celadon"; Popup("candidate-celadon");
        foreach (string skin in new[]{ "peaks", "orbit", "palace", "pixel", "bamboo", "mist" })
        {
            opts.CandidateSkin=skin;
            Popup("candidate-"+skin);
            opts.Vertical=true; Popup("candidate-"+skin+"-vertical");
            opts.Vertical=false;
        }
        opts.CandidateSkin="violet"; opts.CandidateSize=19; opts.Vertical=true; Popup("candidate-violet");
        opts.CandidateSkin="light"; opts.CandidateSize=16; opts.Vertical=false;
        e.SetCode("shurufa"); Popup("normal");
        e.Handle(Keys.Oemplus); Popup("page");
        e.SetCode("woxiangqubeijing"); Popup("long");
        e.SetCode("zzyljz");Popup("domain");
        e.SetCode("bangwodaibeikafei"); Popup("sentence");
        e.Handle(Keys.OemMinus); Popup("sentence-original");
        e.Handle(Keys.OemMinus);
        if(e.Choices[0].Text=="帮我带杯咖啡")e.Handle(Keys.OemMinus);
        e.Click(Engine.EditPickBase+3); Popup("edit");
        int cup=e.Choices.FindIndex(c=>c.Text=="杯");
        if(cup<0)throw new Exception("replacement");
        for(int i=0;i<cup/Engine.PageSize;i++)e.Handle(Keys.PageDown);
        e.Click(cup%Engine.PageSize); Popup("corrected");
        opts.CandidateSkin="orbit";
        e.SetCode("womenxuyaozaitaolunyixia"); Popup("variants");
        opts.CandidateSkin="light";
        e.SetCode("xie");Popup("chat");
        e.SetCode("womasahngdao");Popup("typo");
        e.SetCode("mtj");Popup("initials");
        e.SetCode("tabatademimigaosulewo");e.Click(Engine.EditPickBase); Popup("multiple");
        e.Reset();e.SetCode("liming");e.Handle(Keys.D2);
        e.SetCode("wozhengzaidengliminghuijia"); Popup("preferred");
        e.ClearMemory();
        e.SetCode("nihao"); Popup("hello");
        e.SetCode("huifu"); e.Handle(Keys.Left); Popup("cursor");
        opts.CandidateSkin="dark";
        e.SetCode("xiaolian"); Popup("dark");
        opts.CandidateSize=22;
        e.SetCode("v12345.67"); Popup("money");
        e.SetCode("u"); Popup("u");
        e.Example("文件被误删了还能","huifu");
        e.Apply(new Prediction(e.Context,"恢复吗",new(){{"恢复",.84}},1));Popup("late");
        using var model=new ModelWindow();
        Capture(model,"model");
    }
}
