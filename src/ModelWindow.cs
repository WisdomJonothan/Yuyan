using System;
using System.Drawing;
using System.Net.Http;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace Yuyan;

internal sealed class ModelWindow : Form
{
    internal bool Succeeded {get;private set;}
    private readonly Label info;
    private readonly ActionButton action;
    private readonly CancellationTokenSource stop=new();
    private readonly HttpClient client=new(new HttpClientHandler{UseProxy=false,AllowAutoRedirect=false}) {
        BaseAddress=new Uri("http://127.0.0.1:11434/"),Timeout=TimeSpan.FromMinutes(60),
        MaxResponseContentBufferSize=1024*1024
    };
    internal ModelWindow()
    {
        Text="语燕 · 本地模型"; StartPosition=FormStartPosition.CenterParent;
        FormBorderStyle=FormBorderStyle.FixedDialog;MaximizeBox=MinimizeBox=false;
        AutoScaleDimensions=new SizeF(96,96);AutoScaleMode=AutoScaleMode.Dpi;
        ClientSize=new Size(486,272);BackColor=Color.White;
        Controls.Add(new Label{Text="Qwen3 0.6B",Location=new Point(24,18),Size=new Size(435,41),
            Font=Style.Font(22,true),ForeColor=Style.Ink});
        info=new Label{Location=new Point(24,71),Size=new Size(430,115),Font=Style.Font(15),
            ForeColor=Style.Quiet,Text="正在检查本机 Ollama…"};
        Controls.Add(info);
        action=new ActionButton("检测中",true){Bounds=new Rectangle(222,203,236,44),Enabled=false};
        Controls.Add(action);
        var close=new ActionButton("关闭"){Bounds=new Rectangle(24,203,111,44)};
        close.Click+=(_,_)=>Close();Controls.Add(close);
        Shown+=async (_,_)=>await Check();
        FormClosed+=(_,_)=>{stop.Cancel();client.Dispose();};
    }

    private EventHandler previous;
    private void Button(string caption,Action next)
    {
        if(previous!=null)action.Click-=previous;
        previous=(_,_)=>next();
        action.Click+=previous;
        action.Text=caption; action.Enabled=true;action.Invalidate();
    }
    private async Task Check()
    {
        try
        {
            using var response=await client.GetAsync("api/version",stop.Token);
            response.EnsureSuccessStatusCode();
            using var model=new LocalModel();
            try
            {
                await model.Verify(stop.Token);
                info.Text="本机模型已就绪。输入内容只交给此电脑上的 Ollama。\n\n首次加载可能需要几秒钟，期间仍可直接打字。";
                Button("启用本地模型",()=>{Succeeded=true;Close();});
            }
            catch(HttpRequestException)
            {
                info.Text="已连接本机 Ollama，尚未找到 qwen3:0.6b。\n\n下载约 523 MB，使用本机硬件推理，无需 API 密钥。";
                Button("下载模型（约 523 MB）",async ()=>await Download());
            }
        }
        catch(Exception e) when(e is HttpRequestException || e is TaskCanceledException || e is InvalidOperationException)
        {
            if(stop.IsCancellationRequested)return;
            info.Text="未找到可用的本地 Ollama。请安装并启动 Ollama，再重新打开本页检测。仅用拼音无需安装。\n\n本地端口 127.0.0.1:11434";
            Button("打开 Ollama 官网",()=>Dashboard.Open("https://ollama.com/download/windows"));
        }
    }
    private async Task Download()
    {
        action.Enabled=false;
        info.Text="正在通过本机 Ollama 下载模型。请保持网络连接。\n\n可随时关闭此窗口，稍后再试。";
        try
        {
            using var body=new StringContent("{\"model\":\"qwen3:0.6b\",\"stream\":false}",System.Text.Encoding.UTF8,"application/json");
            using var response=await client.PostAsync("api/pull",body,stop.Token);
            response.EnsureSuccessStatusCode();
            await Check();
        }
        catch(Exception e) when(e is HttpRequestException || e is TaskCanceledException)
        {
            if(stop.IsCancellationRequested)return;
            info.Text="下载未完成。请检查网络、磁盘空间和 Ollama，或在终端运行 ollama pull qwen3:0.6b。";
            Button("重新检测",async ()=>await Check());
        }
    }
}
