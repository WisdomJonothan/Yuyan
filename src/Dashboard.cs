using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace Yuyan;

internal sealed class Dashboard : Form
{
    private readonly Options settings;
    private readonly Engine engine;
    private readonly Predictor predictor;
    private readonly List<ActionButton> nav = new();
    private readonly Panel page = new();
    private Label state, guide;
    private TextBox editor;
    private float scale;
    private int selected;
    private bool shiftAlone;
    private string text = "";
    internal bool AllowClose { get; set; }
    internal bool Testing => Visible && selected == 0 && editor != null && editor.Focused;
    internal event Action RefreshPopup, SaveOptions, ExitRequested;
    internal event Action<Keys,bool> KeyStroke;
    internal event Action ResetInput;
    internal event Action ShowSetup;
    internal event Action<bool> Privacy;

    private int D(float n) => (int)Math.Round(n * scale);
    private Rectangle R(int x,int y,int w,int h) => new(D(x),D(y),D(w),D(h));
    private Font F(float px,bool bold=false) => Style.Font(px * scale, bold);

    internal Dashboard(Options o, Engine e, Predictor p)
    {
        engine = e; settings = o; predictor = p;
        Text = "语燕拼音";
        Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        StartPosition = FormStartPosition.CenterScreen;
        AutoScaleMode = AutoScaleMode.None;
        FormBorderStyle = FormBorderStyle.FixedSingle;
        MaximizeBox = false;
        BackColor = Style.Paper;
        DoubleBuffered = true;
        using var g = CreateGraphics();
        scale = Math.Min(g.DpiX / 96f, (Screen.PrimaryScreen.WorkingArea.Height-65) / 576f);
        scale = Math.Max(.8f, Math.Min(scale,(Screen.PrimaryScreen.WorkingArea.Width-40)/864f));
        ClientSize = new Size(D(864), D(576));
        Font = F(14);
        page.Bounds = R(179,0,685,576); page.BackColor = Style.Paper;
        Controls.Add(page);
        for (int i=0;i<4;i++)
        {
            int dest = i;
            var item = new ActionButton(new[]{"输入体验", "输入设置", "快捷短语", "使用帮助"}[i]) {
                Bounds = R(16,108+52*i,146,42), AlignStart = true, Font = F(15),
                BackColor = Color.White, TabIndex = i+1
            };
            item.Click += (_,_) => Go(dest);
            nav.Add(item); Controls.Add(item);
        }
        var exit = new ActionButton("退出语燕") { Bounds=R(18,514,140,36), Font=F(13),BackColor=Color.White };
        exit.Click += (_,_) => ExitRequested?.Invoke();
        Controls.Add(exit);
        Go(0);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.FillRectangle(Brushes.White,R(0,0,179,576));
        using var pen = new Pen(Style.Line);
        g.DrawLine(pen,D(178),0,D(178),D(576));
        Style.Mark(g,R(24,31,42,42));
        using var brand = F(21,true); using var small = F(11,true);
        TextRenderer.DrawText(g,"语燕",brand,R(77,26,88,32),Style.Ink,Style.Format);
        TextRenderer.DrawText(g,"Y U Y A N",small,R(78,56,82,20),Style.Teal,Style.Format);
        using var dot = new SolidBrush(Style.Teal);
        g.FillEllipse(dot,R(28,474,8,8));
        using var caption = F(13);
        TextRenderer.DrawText(g,engine.Private ? "隐私模式" : "本机处理",caption,R(44,465,116,26),Style.Quiet,Style.Format);
    }

    private T Add<T>(T c,int x,int y,int w,int h,Control owner=null) where T:Control
    {
        c.Bounds=R(x,y,w,h); (owner??page).Controls.Add(c); return c;
    }
    private Label L(string value,int x,int y,int w,int h,float px=14,bool bold=false,Color? color=null,Control parent=null)
    {
        return Add(new Label { Text=value,Font=F(px,bold),TextAlign=ContentAlignment.MiddleLeft,UseMnemonic=false,
            AutoEllipsis=true,BackColor=Color.Transparent,ForeColor=color??Style.Ink },x,y,w,h,parent);
    }
    private ActionButton Btn(string label,int x,int y,int w,int h,Action click,bool primary=false,Control parent=null)
    {
        var b = Add(new ActionButton(label,primary){ Font=F(14,primary),BackColor=primary ? Style.Teal : Color.White },
            x,y,w,h,parent);
        b.Click += (_,_)=>click();
        return b;
    }
    private Panel Box(int x,int y,int w,int h)
    {
        var b = Add(new Panel { BackColor=Color.White },x,y,w,h);
        b.Paint += (_,e) => {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            e.Graphics.Clear(Style.Paper);
            Style.Fill(e.Graphics,new Rectangle(0,0,b.Width-1,b.Height-1),D(14),Color.White,Style.Line);
        };
        return b;
    }
    private void Title(string title,string subtitle)
    {
        L(title,30,23,420,41,24,true);
        L(subtitle,31,66,630,26,14,false,Style.Quiet);
    }

    internal void Go(int dest)
    {
        if (Testing) ResetInput?.Invoke();
        selected=dest;
        page.SuspendLayout();
        if (editor != null) text=editor.Text;
        editor=null; state=null; guide=null;
        while (page.Controls.Count > 0) page.Controls[0].Dispose();
        for(int i=0;i<nav.Count;i++) { nav[i].Selected=(i==dest); nav[i].Invalidate(); }
        switch(dest) {
            case 0: Practice(); break;
            case 1: Preferences(); break;
            case 2: Phrases(); break;
            case 3: HelpPage(); break;
        }
        page.ResumeLayout(true);
        UpdateState();
        if (dest==0 && Visible) editor?.Focus();
    }

    private void Practice()
    {
        Title("试打一下","在下方直接键入拼音。试打内容只在本窗口保留。");
        state=L("",363,28,287,32,13,true,Style.Teal);
        state.TextAlign=ContentAlignment.MiddleRight;
        var box=Box(31,110,622,209);
        L("试打区",18,13,105,26,13,true,Style.Quiet,box);
        guide=L("",138,12,461,28,13,false,Style.Quiet,box);
        guide.TextAlign=ContentAlignment.MiddleRight;
        editor=Add(new TextBox { Multiline=true,BorderStyle=BorderStyle.None,BackColor=Color.White,
            ForeColor=Style.Ink,Font=F(21),ImeMode=ImeMode.Disable,Text=text,AcceptsReturn=true,
            ShortcutsEnabled=true,AccessibleName="拼音试打区",ScrollBars=ScrollBars.Vertical },20,52,586,100,box);
        editor.SelectionStart=editor.TextLength;
        editor.GotFocus+=(_,_)=>UpdateState();
        editor.LostFocus+=(_,_)=>{ shiftAlone=false; ResetInput?.Invoke(); };
        editor.MouseDown+=(_,_)=>ResetInput?.Invoke();
        editor.KeyUp+=(_,a)=>{
            if (a.KeyCode==Keys.ShiftKey && shiftAlone) {
                shiftAlone=false; KeyStroke?.Invoke(Keys.ShiftKey,false); a.Handled=true;
            }
        };
        L("空格  首选      1–5  选词      Tab  采纳建议      回车  原文",18,162,504,32,13,false,Style.Quiet,box);
        Btn("清空",532,162,70,32,()=>Example("",""),false,box);
        L("试试这些",31,340,300,31,17,true);
        Btn("huifu   ·   同音选词",31,382,194,45,()=>Example("医生说我的身体正在逐渐","huifu"));
        Btn("srf   ·   简拼",237,382,190,45,()=>Example("","srf"));
        Btn("orq   ·   今天的日期",440,382,213,45,()=>Example("","orq"));
        var note=Box(31,450,622,98);
        L("在其他应用中使用",18,12,373,30,15,true,Style.Ink,note);
        L("安装后按 Win + 空格切到「语燕拼音」，轻按 Shift 切换中英文。",18,45,459,35,13,false,Style.Quiet,note);
        Btn("查看帮助",491,28,110,40,()=>Go(3),true,note);
    }

    internal void Example(string prefix,string code)
    {
        if (selected!=0) Go(0);
        editor.Focus();
        if (engine.Ascii) engine.Handle(Keys.ShiftKey);
        editor.Text=prefix; editor.SelectionStart=editor.TextLength;
        engine.Example(prefix,code);
        RefreshPopup?.Invoke();
    }

    internal void UpdateState()
    {
        if (state!=null) state.Text=ModelLabel();
        if (guide!=null)
            guide.Text=engine.Ascii ? "英文  ·  轻按 Shift 切回中文" :
                engine.Private ? "中文  ·  隐私模式" : "中文  ·  " + settings.SchemeName;
        Invalidate();
    }
    private string ModelLabel() => engine.Private ? "隐私模式" : !settings.Model ? "仅拼音" :
        "Qwen3 0.6B  ·  " + predictor.State;

    internal void Commit(string s)
    {
        if (!Testing || string.IsNullOrEmpty(s)) return;
        editor.SelectedText=s;
        editor.ScrollToCaret();
    }
    internal Rectangle Caret()
    {
        var pt=editor.GetPositionFromCharIndex(editor.SelectionStart);
        var point=editor.PointToScreen(pt);
        return new Rectangle(point,new Size(1,editor.Font.Height));
    }

    protected override bool ProcessCmdKey(ref Message msg,Keys keyData)
    {
        if (Testing)
        {
            var key=keyData & Keys.KeyCode;
            if (key==Keys.ShiftKey || key==Keys.LShiftKey || key==Keys.RShiftKey) {
                shiftAlone=(keyData&(Keys.Control | Keys.Alt))==0; return false;
            }
            shiftAlone=false;
            if ((keyData & (Keys.Control | Keys.Alt))==0 && !Control.IsKeyLocked(Keys.CapsLock) &&
                !engine.Ascii && KeyStroke!=null)
            {
                KeyStroke(key,(keyData&Keys.Shift)!=0);
                if (LastEaten) return true;
            }
            else ResetInput?.Invoke();
        }
        return base.ProcessCmdKey(ref msg,keyData);
    }
    internal bool LastEaten { get; set; }

    private CheckBox Toggle(string label,int x,int y,bool start,Action<bool> change,Control parent)
    {
        var b=Add(new CheckBox { Text=label,Checked=start,FlatStyle=FlatStyle.Standard,Font=F(14),
            ForeColor=Style.Ink,AutoSize=false,Cursor=Cursors.Hand,UseVisualStyleBackColor=true },x,y,282,34,parent);
        b.CheckedChanged+=(_,_)=>{ change(b.Checked); SaveOptions?.Invoke(); UpdateState(); };
        return b;
    }

    private void Preferences()
    {
        Title("输入设置","拼音始终在本机运行。模型关闭或不可用时仍可正常选词。");
        var box=Box(31,104,622,155);
        L("本地模型",17,8,130,32,16,true,Style.Ink,box);
        state=L("",183,9,416,30,13,false,Style.Teal,box);
        state.TextAlign=ContentAlignment.MiddleRight;
        Toggle("启用 Qwen3 0.6B",20,46,settings.Model,v=>{settings.Model=v;predictor.Retry();},box);
        Toggle("根据上文选择同音词",328,46,settings.ContextRank,v=>settings.ContextRank=v,box);
        Toggle("显示 Tab 续写建议",20,80,settings.Completion,v=>settings.Completion=v,box);
        Toggle("隐私模式（本次运行）",328,80,engine.Private,v=>Privacy?.Invoke(v),box);
        L("仅用本次输入的短上下文（最多 40 字）与候选。隐私模式暂停模型和记忆。",17,112,594,34,13,false,Style.Quiet,box);
        var cfg=Box(31,272,622,217);
        L("拼音方案",16,13,93,32,15,true,Style.Ink,cfg);
        var choices=Add(new ComboBox {DropDownStyle=ComboBoxStyle.DropDownList,Font=F(14)},112,15,255,32,cfg);
        choices.Items.AddRange(Options.Schemes.Select(s=>(object)s.Name).ToArray());
        choices.SelectedIndex=settings.Scheme;
        choices.SelectedIndexChanged+=(_,_)=>{settings.Scheme=choices.SelectedIndex;SaveOptions?.Invoke();};
        Toggle("中文标点",20,57,settings.ChinesePunctuation,v=>settings.ChinesePunctuation=v,cfg);
        Toggle("繁体输出",328,57,settings.Traditional,v=>settings.Traditional=v,cfg);
        Toggle("记住本次运行中的选词",20,94,settings.Remember,v=>{settings.Remember=v;engine.ClearMemory();},cfg);
        Toggle("表情与符号候选",328,94,settings.Emoji,v=>settings.Emoji=v,cfg);
        Toggle("深色候选窗",20,131,settings.Dark,v=>settings.Dark=v,cfg);
        Toggle("放大候选字",328,131,settings.Large,v=>settings.Large=v,cfg);
        Toggle("中英混输候选",20,168,settings.English,v=>settings.English=v,cfg);
        Toggle("智能整句建议",328,168,settings.Sentence,v=>settings.Sentence=v,cfg);
        Btn("清除选词记忆",31,507,147,40,()=>{engine.ClearMemory();MessageBox.Show(this,"已清除本次选词记忆。","语燕");});
        Btn("模型检测与下载",455,507,198,40,()=>ShowSetup?.Invoke(),true);
    }

    private void Phrases()
    {
        Title("快捷短语","让缩写直接出现在首选。自定义短语只保存在本机，可导出备份。");
        var box=Box(31,104,622,380);
        L("编码",14,10,112,27,13,true,Style.Quiet,box);
        L("短语内容",155,10,330,27,13,true,Style.Quiet,box);
        var raw=Add(new TextBox {Font=F(16),ImeMode=ImeMode.Disable,MaxLength=24,AccessibleName="编码"},17,43,120,32,box);
        var value=Add(new TextBox { Font=F(16),MaxLength=100,AccessibleName="短语" },158,43,327,32,box);
        var list=Add(new ListView { View=View.Details,FullRowSelect=true,MultiSelect=false,HideSelection=false,
            BorderStyle=BorderStyle.None,Font=F(14),BackColor=Color.White,ForeColor=Style.Ink },17,130,586,230,box);
        list.Columns.Add("编码",D(133)); list.Columns.Add("短语",D(423));
        void Reload()
        {
            list.Items.Clear();
            foreach(var entry in settings.Phrases.OrderBy(e=>e.Key))
                list.Items.Add(new ListViewItem(new[]{entry.Key,entry.Value}));
        }
        Reload();
        list.SelectedIndexChanged+=(_,_)=>{
            if (list.SelectedItems.Count==0) return;
            raw.Text=list.SelectedItems[0].Text; value.Text=list.SelectedItems[0].SubItems[1].Text;
        };
        Btn("保存",500,38,103,36,()=>{
            var k=raw.Text.Trim().ToLowerInvariant();var v=value.Text.Trim();
            if (!Options.ValidCode(k)||!Options.ValidValue(v)||(!settings.Phrases.ContainsKey(k)&&settings.Phrases.Count>=500))
            { MessageBox.Show(this,"编码用 2–24 个英文字母，短语用 1–100 个字符。最多 500 条。","语燕");return; }
            settings.Phrases[k]=v; SaveOptions?.Invoke(); Reload();raw.Clear();value.Clear();
        },true,box);
        L("例如：wdr → 我到楼下了。相同编码会更新原短语。",14,81,580,32,13,false,Style.Quiet,box);
        Btn("删除选中项",31,507,130,40,()=>{
            if(list.SelectedItems.Count==0)return;
            if(MessageBox.Show(this,"删除选中的快捷短语？","语燕",MessageBoxButtons.YesNo)!=DialogResult.Yes)return;
            settings.Phrases.Remove(list.SelectedItems[0].Text);SaveOptions?.Invoke();Reload();raw.Clear();value.Clear();
        });
        Btn("导入 TSV",382,507,126,40,()=>{Import();Reload();});
        Btn("导出 TSV",522,507,131,40,Export);
    }

    private void Export()
    {
        using var dialog=new SaveFileDialog {FileName="yuyan-phrases.tsv",Filter="TSV 文件|*.tsv"};
        if(dialog.ShowDialog(this)!=DialogResult.OK)return;
        try { File.WriteAllLines(dialog.FileName,settings.Phrases.Select(x=>x.Key+"\t"+x.Value),new UTF8Encoding(true)); }
        catch(Exception e) when(e is IOException || e is UnauthorizedAccessException) {MessageBox.Show(this,"文件写入失败。");}
    }
    private void Import()
    {
        using var dialog=new OpenFileDialog {Filter="TSV 文件|*.tsv;*.txt"};
        if(dialog.ShowDialog(this)!=DialogResult.OK)return;
        try
        {
            var data=new Dictionary<string,string>(settings.Phrases);
            if(new FileInfo(dialog.FileName).Length>512*1024)throw new InvalidDataException();
            int n=0;
            foreach(var line in File.ReadLines(dialog.FileName))
            {
                if(line.Length==0||line.StartsWith("#"))continue;
                var row=line.Split('\t');
                if(row.Length!=2 || !Options.ValidCode(row[0]) || !Options.ValidValue(row[1]))throw new InvalidDataException();
                data[row[0]]=row[1]; n++;
            }
            if(data.Count>500)throw new InvalidDataException();
            if(MessageBox.Show(this,$"合并 {n} 条短语？相同编码会被覆盖。","语燕",MessageBoxButtons.YesNo)==DialogResult.Yes)
            {settings.Phrases=data;SaveOptions?.Invoke();}
        }
        catch(Exception e) when(e is IOException || e is InvalidDataException || e is UnauthorizedAccessException)
        { MessageBox.Show(this,"导入失败。请使用 UTF-8，每行按编码、制表符和短语排列，总计不超过 500 条。"); }
    }

    private void HelpPage()
    {
        Title("使用帮助","语燕拼音  ·  Windows x64  ·  GPL-3.0");
        var box=Box(31,107,622,339);
        string[][] rows={
            new[]{"切换输入法","Win + 空格选择语燕。轻按 Shift 切换中英文。"},
            new[]{"选词与编辑","空格或 1–5 选词，右击置顶。← → 改拼音，- = 翻页。"},
            new[]{"原文与取消","回车上屏原文。Esc 取消。用单引号分音，如 xi'an。"},
            new[]{"模型建议","Tab 仅在有建议时采纳。隐私模式暂停模型和记忆。"},
            new[]{"常用工具","orq 日期，osj 时间，oxq 星期。v12+8*3 计算。"},
            new[]{"拆字与符号","全拼下用 uriyue 打出「明」，用 xiaolian 找表情。"},
            new[]{"系统工具","Win + H 语音，Win + V 剪贴板，Win + 句号打开表情。"},
            new[]{"安装与卸载","运行安装程序启用系统输入。在 Windows 已安装的应用中卸载。"}
        };
        for(int i=0;i<rows.Length;i++){
            L(rows[i][0],15,10+i*40,120,36,14,true,Style.Teal,box);
            L(rows[i][1],137,10+i*40,469,36,13,false,Style.Ink,box);
        }
        Btn("GitHub 项目",31,466,148,40,()=>Open("https://github.com/WisdomJonothan/Yuyan"));
        Btn("反馈问题",193,466,133,40,()=>Open("https://github.com/WisdomJonothan/Yuyan/issues"));
        Btn("模型检测与下载",455,466,198,40,()=>ShowSetup?.Invoke(),true);
        L("关闭窗口后仍在托盘运行。可从托盘菜单退出。",31,520,622,32,13,false,Style.Quiet);
    }

    internal static void Open(string url)
    {
        try { Process.Start(new ProcessStartInfo(url){UseShellExecute=true}); }
        catch(Win32Exception) {MessageBox.Show(url,"请用浏览器打开");}
    }

    internal void Reveal()
    {
        if (!Visible) Show();
        if(WindowState==FormWindowState.Minimized)WindowState=FormWindowState.Normal;
        Activate(); BringToFront();
        if(selected==0)editor?.Focus();
    }
    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        if(!AllowClose && e.CloseReason==CloseReason.UserClosing)
        { e.Cancel=true; ResetInput?.Invoke(); Hide(); }
        base.OnFormClosing(e);
    }
}
