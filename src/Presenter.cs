using System;
using System.Drawing;
using System.Linq;
using System.Threading;
using System.Windows.Forms;

namespace Yuyan;

// A frame contains only display strings. The drawing thread never touches
// the decoder, its mutable candidate list or Ollama.
internal sealed class Frame
{
    internal readonly bool Vertical, Composing, HasMore, MaySuggest;
    internal readonly int FontSize, Highlight, Page;
    internal readonly string Skin, Title, Tag, Hint, Toast;
    internal readonly string[] Items;
    internal readonly string[] Syllables;
    internal readonly string OrderHint="";
    internal readonly string CompareWith;
    internal readonly Rectangle Caret;
    private Frame(Options options)
    {
        Skin=options.CandidateSkin; FontSize=options.CandidateSize; Vertical=options.Vertical;
    }
    internal Frame(Engine engine, Options options, Rectangle caret, string toast = "") : this(options)
    {
        Caret=caret; Toast=toast;
        MaySuggest=!engine.Private && !engine.Editing && engine.Page==0 &&
            ((options.Model && (options.ContextRank || options.Sentence)) || (options.Completion && options.Sentence && options.Scheme==0));
        Composing=engine.Composing; Highlight=engine.Highlight;
        HasMore=engine.HasMore; Page=engine.Page;
        Title=engine.Cursor==engine.Raw.Length ? engine.Preedit : engine.Raw.Insert(engine.Cursor,"│");
        if (engine.Choices.Count==0 && engine.Source=="拆字") Title+="   部件或笔画";
        if (engine.Choices.Count==0 && engine.Source=="换算") Title+="   数字或算式";
        // Labels such as 置顶 or 常用 refer to the first candidate, not
        // whichever item happens to be highlighted on a later page.
        Tag=engine.Private ? "隐私" : Page==0 || engine.Source is "拆字" or "换算" ? engine.Source : "";
        Syllables=engine.Syllables;
        if (engine.Editing)
        {
            Title=engine.EditTitle;
            Tag=engine.Choices.Count==0 ? "无替换" : engine.Private ? "隐私 · 改字" : "← 改字 →";
            if(engine.Choices.Any(c=>c.Index==Choice.CombinedEdit))
                CompareWith=engine.Display(engine.EditingHead);
        }
        else if (engine.EditCount>0 && Page==0 && !engine.Private)Tag=$"已改 {engine.EditCount} 次 · 退格撤回";
        else if (engine.CanCorrect && Tag=="")Tag="↑ 改字";
        if(engine.CanSwitchOrder)
        {
            OrderHint=engine.OriginalOrder ? "− 更多整句" : "− 原顺序";
            Tag=(Tag=="" ? "" : Tag+"    ")+OrderHint;
        }
        if(engine.Composing && !engine.Editing && engine.Choices.Count>0 && !engine.OriginalOrder &&
           engine.Choices.Any(c=>c.Index==Choice.Variant || c.Index==Choice.Preferred))
            CompareWith=engine.Display(engine.Choices[0].Text);
        if (Syllables!=null)Title=string.Join(" ",Syllables);
        Hint=toast=="" ? engine.Display(engine.Hint) : "";
        Items=engine.Choices.Skip(Page*Engine.PageSize).Take(Engine.PageSize)
            .Select(c=>engine.Display(c.Text)).ToArray();
    }

    // Settings preview uses the actual renderer without touching the live engine.
    internal Frame(Options options, string[] sample, Rectangle caret=default, string hint="") : this(options)
    {
        Composing=HasMore=MaySuggest=true;
        Title="ni hao"; Tag=Toast=""; Hint=hint; Caret=caret;
        Items=sample;
    }

    // TSF can report the same caret again after a key. Compare the complete
    // snapshot, since even unchanged text may now point at different actions.
    internal bool SameDisplay(Frame other) =>
        other!=null && Caret==other.Caret && Vertical==other.Vertical && Composing==other.Composing &&
        HasMore==other.HasMore && MaySuggest==other.MaySuggest && FontSize==other.FontSize &&
        Highlight==other.Highlight && Page==other.Page && Skin==other.Skin && Title==other.Title &&
        Tag==other.Tag && Hint==other.Hint && Toast==other.Toast && OrderHint==other.OrderHint &&
        CompareWith==other.CompareWith && Items.SequenceEqual(other.Items) &&
        (Syllables==other.Syllables || (Syllables!=null && other.Syllables!=null &&
            Syllables.SequenceEqual(other.Syllables)));
}

// DWM resize, font fallback, and painting may take a display frame or
// longer. A busy graphics queue must never delay a TSF edit transaction.
internal sealed class Presenter : IDisposable
{
    private readonly Control owner;
    private readonly Thread thread;
    private readonly ManualResetEventSlim ready = new();
    private readonly object gate = new();
    private CandidateWindow window;
    private Frame latest, rendered;
    private bool queued, closed;
    private Exception startup;
    internal event Action<int> Chosen;
    internal bool Visible { get { lock(gate)return latest!=null; } }

    internal Presenter(Control owner,Options settings=null)
    {
        this.owner=owner;
        thread=new Thread(Run) { IsBackground=true, Name="Yuyan candidates" };
        thread.SetApartmentState(ApartmentState.STA);
        thread.Start(); ready.Wait();
        if(startup!=null) throw new InvalidOperationException("无法创建候选窗口", startup);
        if(settings!=null)
        {
            // Snapshot appearance here. Never pass mutable settings to the
            // renderer or make the keyboard thread wait for image decoding.
            var sample=new Frame(settings,new[]{"你好","拟好","你","呢","尼"});
            window.BeginInvoke((Action)(()=>{
                lock(gate) { if(closed || queued || latest!=null)return; }
                window.Warm(sample);
            }));
        }
    }
    private void Run()
    {
        try
        {
            window=new CandidateWindow();
            _=window.Handle;
            window.Chosen+=i=>{
                var frame=rendered;
                try {
                    owner.BeginInvoke((Action)(()=>{
                        lock(gate) { if(closed||frame==null||frame!=latest)return; }
                        Chosen?.Invoke(i);
                    }));
                } catch(InvalidOperationException) { }
            };
        }
        catch(Exception e){startup=e;return;}
        finally { ready.Set(); }
        try { Application.Run(); } finally { window.Dispose(); }
    }
    internal void Present(Frame frame)
    {
        if(frame!=null && !frame.Composing && frame.Hint.Length==0 && frame.Toast.Length==0)frame=null;
        lock(gate) {
            if(closed || (frame==null && latest==null))return;
            latest=frame;
            if(queued)return;
            queued=true;
        }
        window.BeginInvoke((Action)Draw);
    }
    private void Draw()
    {
        lock(gate) {
            if(closed)return;
            rendered=latest;
            queued=false;
        }
        if(rendered==null)window.Hide();
        else window.Present(rendered);
    }
    internal void Hide()=>Present(null);
    public void Dispose()
    {
        lock(gate){closed=true;latest=null;}
        if(thread.IsAlive)window.BeginInvoke((Action)Application.ExitThread);
        thread.Join(1200);
        ready.Dispose();
    }
}
