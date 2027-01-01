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
    internal event Action RefreshPopup, SaveOptions, SaveAppearance, ExitRequested;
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
        Text = Program.Title;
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
        var sections = new[]{ "输入体验", "输入设置", "快捷短语", "使用帮助", "候选窗外观", "词库与学习" };
        for (int i=0;i<sections.Length;i++)
        {
            int dest = i;
            int row = i switch { 5 => 2, 4 => 3, >=2 => i+2, _ => i };
            var item = new ActionButton(sections[i]) {
                Bounds = R(16,108+52*row,146,42), AlignStart = true, Font = F(15),
                BackColor = Color.White, TabIndex = row+1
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
        if(dest==6 && engine.Private)dest=5;
        if (Testing) ResetInput?.Invoke();
        selected=dest;
        page.SuspendLayout();
        if (editor != null) text=editor.Text;
        editor=null; state=null; guide=null;
        while (page.Controls.Count > 0) page.Controls[0].Dispose();
        for(int i=0;i<nav.Count;i++) { nav[i].Selected=(i==(dest==6?5:dest)); nav[i].Invalidate(); }
        switch(dest) {
            case 0: Practice(); break;
            case 1: Preferences(); break;
            case 2: Phrases(); break;
            case 3: HelpPage(); break;
            case 4: AppearancePage(); break;
            case 5: Vocabulary(); break;
            case 6: MemoryPage(); break;
        }
        page.ResumeLayout(true);
        UpdateState();
        if (dest==0 && Visible) editor?.Focus();
    }

    private void Practice()
    {
        Title("试打一下","打长句时，点拼音或按 ↑ 改字，← → 换位置，数字选字后按空格上屏。");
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
        Btn("语音草稿",517,333,136,36,OpenVoice,true);
        Btn("huifu   ·   同音选词",31,382,194,45,()=>Example("医生说我的身体正在逐渐","huifu"));
        Btn("srf   ·   简拼",237,382,190,45,()=>Example("","srf"));
        Btn("orq   ·   今天的日期",440,382,213,45,()=>Example("","orq"));
        var note=Box(31,450,622,98);
        if(Program.PracticeOnly){
            L("试用版仅在此窗口输入",18,12,373,30,15,true,Style.Ink,note);
            L("设置单独保存。试试不同的皮肤、字号和竖排候选。",18,45,459,35,13,false,Style.Quiet,note);
            Btn("调整外观",491,28,110,40,()=>Go(4),true,note);
        }else{
            L("在其他应用中使用",18,12,373,30,15,true,Style.Ink,note);
            L("安装后按 Win + 空格切到「语燕拼音」，轻按 Shift 切换中英文。",18,45,459,35,13,false,Style.Quiet,note);
            Btn("查看帮助",491,28,110,40,()=>Go(3),true,note);
        }
    }

    private VoiceWindow voice;
    internal void OpenVoice()
    {
        if(engine.Private){MessageBox.Show(this,"隐私模式已停用语音草稿。","语燕");return;}
        if(voice==null || voice.IsDisposed) voice=new VoiceWindow(engine);
        voice.Show();voice.WindowState=FormWindowState.Normal;voice.Activate();
    }

    internal void CloseVoice(){voice?.Close();voice=null;}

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
        Toggle("Tab 短句补全、纠错与续写",20,80,settings.Completion,v=>settings.Completion=v,box);
        Toggle("隐私模式（本次运行）",328,80,engine.Private,v=>Privacy?.Invoke(v),box);
        L("全拼可离线补全和纠错，无需开启 Qwen。隐私模式暂停模型、补全和记忆。",17,112,594,34,13,false,Style.Quiet,box);
        var cfg=Box(31,272,622,217);
        L("拼音方案",16,13,93,32,15,true,Style.Ink,cfg);
        var choices=Add(new ComboBox {DropDownStyle=ComboBoxStyle.DropDownList,Font=F(14)},112,15,255,32,cfg);
        choices.Items.AddRange(Options.Schemes.Select(s=>(object)s.Name).ToArray());
        choices.SelectedIndex=settings.Scheme;
        Toggle("中文标点",20,57,settings.ChinesePunctuation,v=>settings.ChinesePunctuation=v,cfg);
        Toggle("繁体输出",328,57,settings.Traditional,v=>settings.Traditional=v,cfg);
        Toggle("记住本次运行中的选词",20,94,settings.Remember,v=>{settings.Remember=v;engine.ClearMemory();},cfg);
        Toggle("表情与符号候选",328,94,settings.Emoji,v=>settings.Emoji=v,cfg);
        Toggle("中英混输候选",20,131,settings.English,v=>settings.English=v,cfg);
        Toggle("智能整句建议",328,131,settings.Sentence,v=>settings.Sentence=v,cfg);
        Btn("候选窗外观",18,170,131,34,()=>Go(4),false,cfg);
        L("皮肤、字号和排列",163,170,151,34,13,false,Style.Quiet,cfg);
        var second=Toggle("分号选第二项（全拼、模糊音）",328,170,settings.SemicolonSecond,v=>settings.SemicolonSecond=v,cfg);
        second.Enabled=!settings.Double;
        choices.SelectedIndexChanged+=(_,_)=>{
            settings.Scheme=choices.SelectedIndex;
            second.Enabled=!settings.Double;
            SaveOptions?.Invoke();
        };
        Btn("清除本次选词记忆",31,507,159,40,()=>{engine.ClearMemory();MessageBox.Show(this,"已清除本次选词记忆。","语燕");});
        Btn("词库与学习",204,507,140,40,()=>Go(5));
        Btn("模型检测与下载",455,507,198,40,()=>ShowSetup?.Invoke(),true);
    }

    private void Vocabulary()
    {
        Title("词库与学习","选用常写的专业词。全拼优先显示匹配词，简拼保留原首选。");
        var terms=Box(31,104,622,191);
        L("专业词库",18,11,200,32,16,true,Style.Ink,terms);
        L("全拼和模糊音方案可用",381,12,220,30,13,false,Style.Quiet,terms)
            .TextAlign=ContentAlignment.MiddleRight;
        void Domain(int y,string group,string name,string examples,bool current,Action<bool> apply)
        {
            var toggle=Toggle(name+"   ·   "+Terms.Shared.Count(group)+" 词",20,y,current,apply,terms);
            toggle.Width=D(165);
            L(examples,193,y,405,34,14,false,Style.Quiet,terms);
        }
        Domain(48,"tech","科技","深度学习  ·  数据清洗  ·  容器编排",settings.Tech,v=>settings.Tech=v);
        Domain(93,"office","办公","项目管理  ·  采购申请  ·  会议地点",settings.Office,v=>settings.Office=v);
        Domain(138,"engineering","工程","钢结构  ·  施工进度  ·  质量检验",settings.Engineering,v=>settings.Engineering=v);
        var local=Box(31,310,622,185);
        L("个人用词",18,10,178,32,16,true,Style.Ink,local);
        var status=L("",271,11,330,30,13,false,Style.Teal,local);
        status.TextAlign=ContentAlignment.MiddleRight;
        void RefreshCount()
        {
            status.Text=engine.Private ? "隐私模式已暂停学习" :
                engine.LearningError ? "无法读写本机词表，请检查磁盘或清除词表" :
                settings.Learn ? $"已记住 {engine.LearnedCount} / {PersonalWords.Limit} 条" : "未开启";
        }
        var learn=Toggle("跨次启动记住选词",20,47,settings.Learn,v=>settings.Learn=v,local);
        learn.Enabled=!engine.Private;
        learn.CheckedChanged+=(_,_)=>RefreshCount();
        var manage=Btn("查看选词记忆",296,46,146,36,()=>Go(6),false,local);
        manage.Enabled=!engine.Private;
        var clear=Btn("清空个人词表",455,46,147,36,()=>{
            if (MessageBox.Show(this,"删除本机记住的选词并清除本次记忆？快捷短语和置顶词会保留。",
                "语燕",MessageBoxButtons.YesNo,MessageBoxIcon.Question)!=DialogResult.Yes)return;
            if (!engine.ClearLearned())MessageBox.Show(this,"未能删除本机词表，请检查文件权限。","语燕");
            RefreshCount();
        },false,local);
        clear.Enabled=!engine.Private;
        var twice=Toggle("选两次再记",20,88,settings.RepeatChoice,v=>settings.RepeatChoice=v,local);
        twice.Width=D(151);twice.Enabled=!engine.Private;
        L("本次运行同码同词手动改选两次，才影响推荐。",180,90,418,30,13,false,Style.Quiet,local);
        L("长期只记 1–4 字词。关闭后暂停使用，已记内容保留。隐私模式暂停记忆。",
            18,130,588,30,13,false,Style.Quiet,local);
        RefreshCount();
        L("可连续改几处，退格逐次撤回，按空格确认。",31,509,407,37,13,false,Style.Quiet);
        Btn("试打长句",505,508,148,40,()=>Example("","bangwodaibeikafei"),true);
    }

    private void MemoryPage()
    {
        Title("选词记忆","查看自己改选过的词。忘掉偏好后，普通词库、手动置顶和快捷短语仍然保留。");
        var box=Box(31,104,622,383);
        L("搜索",16,14,54,32,14,true,Style.Quiet,box);
        var query=Add(new TextBox {Font=F(16),MaxLength=32,AccessibleName="搜索词或拼音"},73,17,292,32,box);
        var count=L("",377,14,225,32,13,false,Style.Teal,box);
        count.TextAlign=ContentAlignment.MiddleRight;
        var list=Add(new ListView {View=View.Details,FullRowSelect=true,MultiSelect=false,HideSelection=false,
            BorderStyle=BorderStyle.None,Font=F(14),BackColor=Color.White,ForeColor=Style.Ink,
            AccessibleName="选词偏好，选中可单独忘掉"},17,68,586,230,box);
        list.Columns.Add("词",D(125));list.Columns.Add("编码",D(175));
        list.Columns.Add("拼音方案",D(122));list.Columns.Add("来源",D(139));
        var note=L("",16,308,588,59,13,false,Style.Quiet,box);
        void Reload()
        {
            list.BeginUpdate();list.Items.Clear();
            string q=query.Text.Trim();
            foreach(var item in engine.Preferences())
            {
                string code=item.Key.Substring(2);
                if(q.Length>0 && !item.Word.Contains(q) && code.IndexOf(q,StringComparison.OrdinalIgnoreCase)<0)continue;
                string scheme=Options.Schemes[item.Key[0]-'0'].Name;
                list.Items.Add(new ListViewItem(new[]{item.Word,code,scheme,item.Source}){Tag=item.Key});
            }
            list.EndUpdate();
            count.Text="找到 "+list.Items.Count+" 条";
            note.Text=engine.LearningError?"本机长期词表读写失败，请检查权限和磁盘空间。":
                "「本次」影响单独选词，「句中」用于长句，「长期」可跨次启动。"+
                (settings.Learn?"":"\n长期记忆已关闭，保留的长期词条暂不显示。");
            if(list.Items.Count==0 && !engine.LearningError)note.Text=q.Length>0?"没有匹配的词或拼音。":
                "暂无生效的记忆。请先在候选里手动改选一个短词。\n关闭长期记忆时，保留的长期词条暂不显示。";
        }
        query.TextChanged+=(_,_)=>Reload();
        Btn("返回词库",31,507,125,40,()=>Go(5));
        Btn("刷新",170,507,98,40,Reload);
        Btn("只忘这一项",503,507,150,40,()=>{
            if(engine.Private){Go(5);return;}
            if(list.SelectedItems.Count==0){note.Text="请先在上面的列表里选一个词。";return;}
            var row=list.SelectedItems[0];
            string key=(string)row.Tag,word=row.Text;
            if(MessageBox.Show(this,$"忘掉「{row.SubItems[2].Text} · {key.Substring(2)}」对应的「{word}」？\n只移除该行列出的偏好，不删除普通词库里的词。",
                "语燕",MessageBoxButtons.YesNo,MessageBoxIcon.Question,MessageBoxDefaultButton.Button2)!=DialogResult.Yes)return;
            if(engine.Private||list.IsDisposed)return;
            bool ok=engine.ForgetPreference(key,word);
            Reload();
            note.Text=ok?"已忘掉这项选词偏好。其他拼音和用词不受影响。":"记录已变化或无法写入本机词表，请刷新后重试。";
        },true);
        Reload();
    }

    private void AppearancePage()
    {
        Title("候选窗外观","选择皮肤、字号和排列方式。改动会自动保存，下次打字时生效。");
        var samples=Box(31,98,622,144);
        var preview=Box(31,254,390,296);
        L("效果预览",17,6,165,30,16,true,Style.Ink,preview);
        var caption=L("",177,6,196,30,14,false,Style.Teal,preview);
        caption.TextAlign=ContentAlignment.MiddleRight;
        var image=Add(new PictureBox { BackColor=Style.Paper,SizeMode=PictureBoxSizeMode.CenterImage,
            AccessibleName="候选窗示例，拼音 ni hao" },15,40,360,244,preview);
        image.Disposed+=(_,_)=>image.Image?.Dispose();

        var controls=Box(436,254,217,296);
        L("候选字号",16,11,174,30,16,true,Style.Ink,controls);
        var swatches=new List<RadioButton>();
        var sizes=new List<ActionButton>();
        var layouts=new List<ActionButton>();
        void SelectButton(List<ActionButton> group,int active)
        {
            for (int i=0;i<group.Count;i++)
            {
                group[i].Selected=i==active;
                group[i].AccessibleDescription=i==active ? "已选择" : "";
                group[i].Invalidate();
            }
        }
        void RefreshExample(bool save=true)
        {
            SelectButton(sizes,(settings.CandidateSize-16)/3);
            SelectButton(layouts,settings.Vertical ? 1 : 0);
            var palette=Palette.Resolve(settings.CandidateSkin);
            caption.Text=Palette.Skins.First(s=>s.Id==settings.CandidateSkin).Label+"  ·  "+
                (settings.Vertical?"竖排":"横排");
            using var popup=new CandidateWindow { BackColor=palette.Surface };
            var frame=new Frame(settings,new[]{ "你好", "拟好", "你", "呢", "尼" });
            var area=Rectangle.Inflate(image.ClientRectangle,-D(5),-D(2));
            popup.Size=popup.LayoutPopup(frame,area,scale).Size;
            using var candidate=new Bitmap(popup.Width,popup.Height);
            popup.DrawToBitmap(candidate,popup.ClientRectangle);
            var rendered=new Bitmap(image.Width,image.Height);
            using (var g=Graphics.FromImage(rendered))
            {
                g.SmoothingMode=SmoothingMode.AntiAlias;
                g.Clear(Color.White);
                using var clipping=Style.Round(image.ClientRectangle,D(10));
                g.SetClip(clipping);
                g.Clear(Style.Paper);
                int left=(image.Width-popup.Width)/2, top=(image.Height-popup.Height)/2;
                if (palette.Illustrated)
                {
                    bool painting=palette.Painting && PalaceArtwork.Get(palette.Lakeside)!=null;
                    int height=settings.Vertical || painting ?
                        image.Height : Math.Min(image.Height,D(158));
                    g.Clear(palette.Sky);
                    Scenery.Draw(g,new Rectangle(0,image.Height-height,image.Width,height),palette,true);
                    if (settings.Vertical) left=D(16);
                    else if (!painting) top=Math.Min(top,D(24));
                }
                var rect=new Rectangle(left,top,popup.Width,popup.Height);
                for (int i=8;i>0;i-=2)
                {
                    var shadow=Rectangle.Inflate(rect,D(i),D(i));
                    shadow.Offset(0,D(3));
                    Style.Fill(g,shadow,D(9+i),Color.FromArgb(6,17,31,48));
                }
                using var mask=Style.Round(rect,D(9));
                g.SetClip(mask,CombineMode.Intersect);
                g.DrawImageUnscaled(candidate,left,top);
            }
            var previous=image.Image;
            image.Image=rendered;
            previous?.Dispose();
            if (save) SaveAppearance?.Invoke();
        }
        for (int i=0;i<Palette.Skins.Length;i++)
        {
            var skin=Palette.Skins[i];
            bool classic=i<5;
            int width=classic ? 114 : 94;
            int x=13+(classic ? 120*i : 100*(i-5));
            int height=classic ? 42 : 80;
            var b=Add(new RadioButton { Appearance=Appearance.Button, AccessibleName=skin.Label,
                Checked=skin.Id==settings.CandidateSkin, Cursor=Cursors.Hand, FlatStyle=FlatStyle.Flat,
                Font=F(14) },x,classic?8:56,width,height,samples);
            b.FlatAppearance.BorderSize=0;
            b.Paint+=(_,e)=>{
                var g=e.Graphics;
                g.Clear(Color.White);
                g.SmoothingMode=SmoothingMode.AntiAlias;
                var p=Palette.Resolve(skin.Id);
                Style.Fill(g,R(1,1,width-3,height-3),D(9),b.Checked?Style.Mint:Color.White,b.Checked?Style.Teal:Style.Line);
                var art=classic ? R(6,6,30,30) : R(6,6,width-12,43);
                var center=Style.Format|TextFormatFlags.HorizontalCenter;
                if (p.Illustrated)
                {
                    var state=g.Save();
                    using var clip=Style.Round(art,D(6));
                    g.SetClip(clip);
                    Scenery.Draw(g,art,p,true);
                    g.Restore(state);
                }
                else
                {
                    Style.Fill(g,art,D(6),p.Surface,p.Edge);
                    var key=Rectangle.Inflate(art,-D(3),-D(3));
                    Style.Fill(g,key,D(4),p.Selection);
                    TextRenderer.DrawText(g,"语",b.Font,key,p.SelectedInk,center);
                }
                var label=classic ? R(39,7,69,28) : R(4,49,width-8,28);
                TextRenderer.DrawText(g,skin.Label,b.Font,label,b.Checked?Style.Teal:Style.Ink,center);
                if (b.Focused) ControlPaint.DrawFocusRectangle(g,label);
            };
            b.CheckedChanged+=(_,_)=>{
                if (!b.Checked || settings.CandidateSkin==skin.Id) return;
                settings.CandidateSkin=skin.Id;
                if(skin.Id=="palace")PalaceArtwork.Reload();
                RefreshExample();
            };
            swatches.Add(b);
        }
        for (int i=0;i<3;i++)
        {
            int size=16+3*i;
            sizes.Add(Btn(new[]{"标准","中号","大号"}[i],15+64*i,46,58,38,
                ()=>{settings.CandidateSize=size;RefreshExample();},false,controls));
        }
        L("排列方式",16,94,174,30,16,true,Style.Ink,controls);
        for (int i=0;i<2;i++)
        {
            bool vertical=i==1;
            layouts.Add(Btn(vertical?"竖排":"横排",15+96*i,130,90,38,
                ()=>{settings.Vertical=vertical;RefreshExample();},false,controls));
        }
        L("↑ ↓ 选词，空格确认",16,180,190,26,13,false,Style.Quiet,controls);
        L("用 - 和 = 翻页",16,206,190,26,13,false,Style.Quiet,controls);
        Btn("恢复默认外观",15,244,186,38,()=>{
            settings.CandidateSize=16;settings.Vertical=false;
            settings.CandidateSkin="system";swatches[0].Checked=true;
            RefreshExample();
        },false,controls);
        RefreshExample(false);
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
        var hint=L("",14,81,474,34,13,false,Style.Quiet,box);
        string suggestion="";
        var apply=Btn("用简拼",500,81,103,34,()=>{
            raw.Text=suggestion;
            raw.Focus();raw.SelectAll();
        },false,box);
        void Guide()
        {
            var phrase=value.Text.Trim();
            suggestion=Shortcut.Suggest(phrase,settings.Phrases);
            apply.Visible=suggestion.Length!=0;
            var k=raw.Text.Trim().ToLowerInvariant();
            if(k.Length==0) k=suggestion;
            if(!Options.ValidCode(k))
            {
                hint.Text=phrase.Length==0?"先填短语，自动推荐简拼。也可自定 2–24 个英文字母。":"请用 2–24 个英文字母填写编码。";
                return;
            }
            var digits=Shortcut.Digits(k);
            string other=settings.Phrases.Keys.FirstOrDefault(x=>x!=k && Shortcut.Digits(x)==digits);
            string status=k[0]=='u'||k[0]=='v'?"全拼下被工具占用":
                settings.Phrases.TryGetValue(k,out var prior) && prior!=phrase?"同码已存在，保存前会确认":
                other!=null?"九键同码 "+other:"";
            hint.Text=(status!=""?status+"    ·    ":"")+(suggestion!=""?"建议 "+suggestion+"    ·    ":"")+"九键 "+digits;
        }
        raw.TextChanged+=(_,_)=>Guide();
        value.TextChanged+=(_,_)=>Guide();
        void Reload()
        {
            list.Items.Clear();
            foreach(var entry in settings.Phrases.OrderBy(e=>e.Key))
                list.Items.Add(new ListViewItem(new[]{entry.Key,entry.Value}));
            Guide();
        }
        Reload();
        list.SelectedIndexChanged+=(_,_)=>{
            if (list.SelectedItems.Count==0) return;
            raw.Text=list.SelectedItems[0].Text; value.Text=list.SelectedItems[0].SubItems[1].Text;
        };
        Btn("保存",500,38,103,36,()=>{
            var k=raw.Text.Trim().ToLowerInvariant();var v=value.Text.Trim();
            if(k.Length==0) k=suggestion;
            if (!Options.ValidCode(k)||!Options.ValidValue(v)||(!settings.Phrases.ContainsKey(k)&&settings.Phrases.Count>=500))
            { MessageBox.Show(this,"编码用 2–24 个英文字母，短语用 1–100 个字符。最多 500 条。","语燕");return; }
            if(settings.Phrases.TryGetValue(k,out var prior)&&prior!=v &&
                MessageBox.Show(this,$"编码 {k} 已有短语「{prior}」。\n要替换为「{v}」吗？","语燕",
                    MessageBoxButtons.YesNo,MessageBoxIcon.Question,MessageBoxDefaultButton.Button2)!=DialogResult.Yes)return;
            settings.Phrases[k]=v; SaveOptions?.Invoke(); Reload();raw.Clear();value.Clear();
        },true,box);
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
            new[]{"整句候选","下划线标出改动。首页按减号可切换回原顺序。"},
            new[]{"整句改字","点拼音或按 ↑，可连续改字。退格逐次撤回，空格确认。"},
            new[]{"原文与取消","回车上屏原文。Esc 取消。用单引号分音，如 xi'an。"},
            new[]{"短句补全","试打 xie，按 Tab 采纳「谢谢你」。输入时也可提示拼错的相邻字母。"},
            new[]{"常用工具","orq 日期，osj 时间，oxq 星期。v12+8*3 计算。"},
            new[]{"拆字与符号","全拼下用 uriyue 打出「明」，用 xiaolian 找表情。"},
            new[]{"系统工具","Win + H 语音，Win + V 剪贴板，Win + 句号打开表情。"},
            new[]{"安装与卸载","运行安装程序启用系统输入。在 Windows 已安装的应用中卸载。"}
        };
        if(Program.PracticeOnly){
            rows[0]=new[]{"试用范围","仅在「输入体验」试打。轻按 Shift 切换中英文。"};
            rows[9]=new[]{"单独保存","试用版设置保存在 %LOCALAPPDATA%\\YuyanPreview。"};
        }
        for(int i=0;i<rows.Length;i++){
            L(rows[i][0],15,9+i*32,120,32,14,true,Style.Teal,box);
            L(rows[i][1],137,9+i*32,469,32,13,false,Style.Ink,box);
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
        { e.Cancel=true; ResetInput?.Invoke(); Hide(); if(selected==6)Go(5); }
        base.OnFormClosing(e);
    }
}
