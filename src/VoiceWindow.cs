using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace Yuyan;

// A recording has one explicit destination: append to a draft or edit it.
// Nothing goes into the active application until the user asks for it.
internal sealed class VoiceWindow:Form
{
    private readonly Engine engine;
    private readonly TextBox draft,command,heard;
    private readonly Label status;
    private readonly ActionButton dictate,correct,install,dictionary,trimPeriod;
    private readonly VoiceTerms terms;
    private VoiceTerms.Entry proposed;
    private readonly List<string> undo=new();
    private readonly CancellationTokenSource cancel=new();
    private readonly System.Windows.Forms.Timer timer=new(){Interval=250};
    private readonly Stopwatch clock=new();
    private VoiceRecorder mic;
    private VoiceAudio audio;
    private bool editing,busy,closed;
    private readonly float scale;
    private Rectangle R(int x,int y,int w,int h)=>new((int)(x*scale),(int)(y*scale),(int)(w*scale),(int)(h*scale));
    private T Add<T>(T control,int x,int y,int w,int h) where T:Control
    {
        control.Bounds=R(x,y,w,h);Controls.Add(control);return control;
    }
    private Label Label(string name,int x,int y,int w,int h,int size=14,bool bold=false)=>
        Add(new Label{Text=name,UseMnemonic=false,AutoEllipsis=true,ForeColor=bold?Style.Ink:Style.Quiet,
            TextAlign=ContentAlignment.MiddleLeft,Font=Style.Font(size*scale,bold)},x,y,w,h);
    private ActionButton Button(string name,int x,int y,int width,Action action,bool primary=false)
    {
        var b=Add(new ActionButton(name,primary){Font=Style.Font(14*scale,primary)},x,y,width,38);
        b.Click+=(_,_)=>action();return b;
    }
    private TextBox Field(string name,int x,int y,int w,int h,int max)=>Add(new TextBox{
        AccessibleName=name,Multiline=true,MaxLength=max,AcceptsReturn=h>45,BorderStyle=BorderStyle.FixedSingle,
        Font=Style.Font(16*scale),ForeColor=Style.Ink,BackColor=Color.White,HideSelection=false,
        ScrollBars=h>45?ScrollBars.Vertical:ScrollBars.None},x,y,w,h);

    internal VoiceWindow(Engine engine,VoiceTerms terms=null)
    {
        this.engine=engine;
        this.terms=terms??new VoiceTerms(System.IO.Path.Combine(Options.Home,"voice-terms.bin"));
        Text="语燕 · 语音草稿";BackColor=Style.Paper;StartPosition=FormStartPosition.CenterScreen;
        AutoScaleMode=AutoScaleMode.None;FormBorderStyle=FormBorderStyle.FixedSingle;MaximizeBox=false;
        using var g=CreateGraphics();
        var area=Screen.PrimaryScreen.WorkingArea;
        scale=Math.Max(.75f,Math.Min(g.DpiX/96,Math.Min((area.Height-60)/542f,(area.Width-28)/630f)));
        ClientSize=R(0,0,630,542).Size;
        Label("语音草稿",24,14,200,38,23,true);
        dictionary=Button("语音词典",326,16,128,OpenTerms);
        install=Button("下载语音包",465,16,140,()=>_=Install());
        Label("本机识别 · 每段最多 60 秒 · 确认后再使用",25,55,580,27,13);
        dictate=Button("开始听写",25,90,130,()=>_=Record(false),true);
        correct=Button("说修改指令",166,90,135,()=>_=Record(true));
        Button("整理口语",312,90,99,Polish);
        Button("Qwen 断句",422,90,106,()=>_=Punctuate());
        Button("撤销",539,90,66,Undo);
        Label("草稿",25,137,70,27,14,true);
        Label("也可直接粘贴或手动修改",111,137,340,27,13);
        trimPeriod=Button("去掉末尾句号",466,133,139,()=>Apply("去掉末尾句号"));
        trimPeriod.Height=R(0,0,139,30).Height;
        trimPeriod.Visible=false;
        draft=Field("草稿",25,168,580,116,5000);
        draft.TextChanged+=(_,_)=>{
            engine.ClearVoice();Suggest(null);trimPeriod.Visible=VoiceText.TrailingPeriod(draft.Text);
        };
        Label("修改指令",25,294,93,26,14,true);
        Label("例如「小是黄晓明的晓」「给三体加书名号」「结尾改成问号」",123,294,483,26,13);
        command=Field("修改指令",25,324,475,36,160);
        command.KeyDown+=(_,e)=>{if(e.KeyCode==Keys.Enter){e.SuppressKeyPress=true;Apply();}};
        Button("应用",511,323,94,Apply);
        Label("上次识别",25,373,91,30,13);
        heard=Field("上次识别原文",115,373,490,31,5000);
        heard.ReadOnly=true;heard.BackColor=Style.Paper;heard.Multiline=false;
        status=Label("",25,409,580,57,14);
        status.ForeColor=Style.Teal;
        Button("清空",25,477,84,Clear);
        Button("试一个例子",119,477,120,Example);
        Button("复制草稿",316,477,108,Copy);
        Button("暂存至 oyy + Tab",435,477,170,Stage,true);
        timer.Tick+=(_,_)=>{
            if(mic==null||busy)return;
            int t=(int)clock.Elapsed.TotalSeconds;
            status.Text=(editing?"正在听修改指令":"正在听写")+"    "+t+" / 60 秒    ·    再点一次结束";
            if(t>=60)_=Record(editing);
        };
        RefreshButtons();
        status.Text=VoiceAssets.Ready?"说完后可继续听写，或单独说一句修改指令。":
            "离线普通话包约 60 MB，安装后约 123 MB。无需下载也能先试文字整理和修改。";
        if(this.terms.Failed)status.Text="无法读取语音词典。已保留原文件，本次听写不会替换。";
    }
    private void Suggest(VoiceTerms.Entry entry)
    {
        proposed=entry;
        dictionary.AccessibleName=dictionary.Text=entry==null?"语音词典":"记住改法";
    }
    private void OpenTerms()
    {
        if(closed||engine.Private||busy||mic!=null)return;
        using var editor=new VoiceTermsWindow(terms,proposed,scale);
        editor.ShowDialog(this);
        if(!closed && editor.Changed)
        {
            Suggest(null);
            status.Text="语音词典已更新，下次听写生效。当前草稿保持原样。";
        }
    }
    private void Correct(string before,string after,string note,string prefix="")
    {
        Change(prefix+after,note+"  可撤销。");
        if(draft.Text==prefix+after)Suggest(VoiceTerms.Difference(before,after));
    }
    private void RefreshButtons()
    {
        bool recording=mic!=null;
        foreach(Control c in Controls)if(c is ActionButton)c.Enabled=!busy&&!recording;
        dictate.Enabled=!busy&&(!recording||!editing);correct.Enabled=!busy&&(!recording||editing);
        draft.ReadOnly=command.ReadOnly=busy||recording;
        dictate.Text=recording&&!editing?"停止听写":"开始听写";
        correct.Text=recording&&editing?"结束指令":"说修改指令";
        install.Text=VoiceAssets.Ready?"校验语音包":"下载语音包";
        foreach(Control c in Controls)if(c is ActionButton)c.AccessibleName=c.Text;
    }
    private void SetBusy(bool value){busy=value;if(!closed)RefreshButtons();}
    private async Task Install()
    {
        if(busy||mic!=null)return;
        if(!VoiceAssets.Ready && MessageBox.Show(this,"从 Vosk、GitHub 和 NuGet 下载约 60 MB 离线组件？安装需约 130 MB 空间。不会录音。",
            "下载语音包",MessageBoxButtons.OKCancel)!=DialogResult.OK)return;
        SetBusy(true);
        try
        {
            status.Text="正在校验语音包…";
            var progress=new Progress<string>(s=>{if(!closed&&busy)status.Text=s;});
            await VoiceAssets.InstallAsync(progress,cancel.Token);
            if(!closed)status.Text="语音包已就绪，点击「开始听写」才会打开麦克风。";
        }
        catch(Exception e){if(!closed)status.Text=e.Message;}
        finally{SetBusy(false);}
    }
    private async Task Record(bool edit)
    {
        if(busy||closed||engine.Private)return;
        if(!VoiceAssets.Ready&&mic==null){status.Text="请先点右上角「下载语音包」。";return;}
        if(edit&&draft.TextLength==0){status.Text="先输入或听写要修改的文字。";return;}
        SetBusy(true);
        try
        {
            if(mic==null)
            {
                if(audio==null)
                {
                    status.Text="正在校验并加载本机识别模型…";
                    var loaded=await Task.Run(()=>{VoiceAssets.Verify();return new VoiceAudio(VoiceAssets.Folder);});
                    if(closed||engine.Private){loaded.Dispose();return;}
                    audio=loaded;
                }
                if(!Visible || Form.ActiveForm!=this){status.Text="窗口已切换，请重新点按录音。";return;}
                mic=new VoiceRecorder(VoiceAssets.Folder);
                editing=edit;mic.Start();clock.Restart();timer.Start();
                status.Text="正在录音，点停止结束。";
            }
            else
            {
                timer.Stop();
                using var capture=mic;mic=null;
                status.Text="正在本机识别…";
                var pcm=await capture.StopAsync();
                string words;
                try
                {
                    if(closed||engine.Private)return;
                    var decoder=audio;
                    words=await Task.Run(()=>decoder.Transcribe(pcm));
                }
                finally{Array.Clear(pcm,0,pcm.Length);}
                if(closed||engine.Private)return;
                Receive(words,editing);
            }
        }
        catch(Exception e)
        {
            timer.Stop();mic?.Dispose();mic=null;
            if(!closed)status.Text="未完成录音或识别，请检查麦克风和语音包。"+e.GetBaseException().Message;
        }
        finally{SetBusy(false);}
    }

    private void Change(string text,string note)
    {
        if(text.Length>draft.MaxLength){status.Text="超出 5000 字，已保留原稿。";return;}
        if(text!=draft.Text)
        {
            if(undo.Count==20)undo.RemoveAt(0);
            undo.Add(draft.Text);draft.Text=text;
            draft.SelectionStart=draft.TextLength;draft.ScrollToCaret();
        }
        status.Text=note;
    }
    internal void Receive(string words,bool edit)
    {
        if(closed||engine.Private)return;
        if(string.IsNullOrWhiteSpace(words)){status.Text="没听清，请再说一次。";return;}
        Suggest(null);
        heard.Text=words;
        if(edit){command.Text=words;Apply();return;}
        bool split=VoiceText.Split(words,out string body,out string cmd);
        string cleaned=VoiceText.Clean(body);
        string prefix=draft.Text+(draft.TextLength>0?"\r\n":"");
        string combined=prefix+cleaned;
        if(combined.Length>draft.MaxLength){status.Text="超出 5000 字，已保留原稿。";return;}
        if(split)
        {
            command.Text=cmd;
            if(VoiceText.Edit(cleaned,cmd,0,0,out var changed,out var message))
            {
                Change(combined,"已保留纠正前的草稿。");
                Correct(cleaned,changed,message,prefix);
            }
            else Change(combined,message);
        }
        else
        {
            var converted=terms.Apply(cleaned,out int count);
            Change(combined,"已整理口语，请核对姓名、时间和数字。");
            if(count>0)Change(prefix+converted,"语音词典替换了 "+count+" 处。点「撤销」可还原本段。");
        }
    }
    private void Apply()=>Apply(command.Text);
    private void Apply(string instruction)
    {
        if(closed||engine.Private)return;
        if(instruction.Trim() is "撤销" or "撤回" or "撤销上一步"){Undo();return;}
        if(instruction.Trim() is "去掉口癖" or "整理口语"){Polish();return;}
        if(VoiceText.Edit(draft.Text,instruction,draft.SelectionStart,draft.SelectionLength,out var result,out var message))
            Correct(draft.Text,result,message);
        else status.Text=message;
    }
    private void Polish()
    {
        var original=draft.Text;
        if(VoiceText.Split(original,out var body,out var cmd))
        {
            command.Text=cmd;
            if(VoiceText.Edit(body,cmd,0,0,out var result,out var note))Correct(body,VoiceText.Clean(result),note);
            else status.Text=note;
        }
        else Change(VoiceText.Clean(original),"已检查口癖和重复起头，请核对原意。");
    }
    private async Task Punctuate()
    {
        if(busy||closed||engine.Private)return;
        SetBusy(true);status.Text="由本机 Qwen 添加标点…";
        try
        {
            using var model=new LocalModel();
            var result=await model.Punctuate(draft.Text,cancel.Token);
            if(!closed&&!engine.Private)Change(result,"已核对字词未变，请检查断句。");
        }
        catch(Exception e){if(!closed)status.Text=e is InvalidOperationException || e is ArgumentException?
            e.Message:"请先启动本机 Ollama 并安装 qwen3:0.6b。原稿未修改。";}
        finally{SetBusy(false);}
    }
    private void Undo()
    {
        if(undo.Count==0){status.Text="没有可撤销的操作。";return;}
        int i=undo.Count-1;draft.Text=undo[i];undo.RemoveAt(i);status.Text="已撤销上一步。";
    }
    private void Clear()
    {
        draft.Clear();heard.Clear();command.Clear();draft.ClearUndo();command.ClearUndo();heard.ClearUndo();
        undo.Clear();engine.ClearVoice();status.Text="已清空草稿及待上屏文字。";
    }
    private void Example()
    {
        if(draft.TextLength!=0){status.Text="请先清空或复制现有草稿，示例不会覆盖它。";return;}
        draft.Text="通知小明，明天下午三点开会。";command.Text="小是黄晓明的晓";
        status.Text="点「应用」查看改字，接着试试「把三点改成四点」。";
    }
    private void Copy()
    {
        if(draft.TextLength==0||engine.Private)return;
        try{Clipboard.SetText(draft.Text);status.Text="已复制到系统剪贴板。";}
        catch(System.Runtime.InteropServices.ExternalException){status.Text="剪贴板忙，请稍后重试。";}
    }
    private void Stage()
    {
        if(!engine.StageVoice(draft.Text)){status.Text="仅支持 1–256 字，长稿请用「复制草稿」。";return;}
        status.Text=Program.PracticeOnly?"两分钟内在语燕试打区输入 oyy，再按 Tab。":
            "两分钟内切到目标输入框，用语燕输入 oyy，再按 Tab 送入一次。";
    }
    protected override void OnFormClosed(FormClosedEventArgs e)
    {
        closed=true;cancel.Cancel();timer.Stop();timer.Dispose();mic?.Dispose();mic=null;
        if(audio!=null){var instance=audio;audio=null;_=Task.Run(instance.Dispose);}
        undo.Clear();cancel.Dispose();
        base.OnFormClosed(e);
    }
}
