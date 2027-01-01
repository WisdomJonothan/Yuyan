using System;
using System.IO;
using System.Linq;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.Text;
using System.Collections.Generic;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Forms;

namespace Yuyan;

internal static class Checks
{
    private static void Check(bool value, string what)
    {
        if (!value) throw new InvalidOperationException(what);
    }

    private static IEnumerable<string[]> Cases(string name) =>
        File.ReadLines(Path.Combine(name.StartsWith("tatoeba",StringComparison.Ordinal)?"out":"tests", name + ".tsv")).Where(s => !s.StartsWith("#") && s.Length != 0)
            .Select(s => s.Split('\t'));

    private static double Percentile(List<double> times, double fraction) =>
        times.OrderBy(n => n).ElementAt(Math.Max(0, (int)Math.Ceiling(times.Count * fraction) - 1));

    private static Keys Key(char c) => c == '\'' ? Keys.OemQuotes : Keys.A + (c - 'a');

    private static void PalaceChecks(bool required)
    {
        // Only synthetic pictures in a fresh temporary directory. Neither
        // the app's settings nor any personal wallpaper participates.
        bool bundled=PalaceArtwork.Get()!=null;
        if(required)Check(bundled,"missing or unreadable Yuyan.Palace.jpg");
        var lake=PalaceArtwork.Get(true);
        if(required)Check(lake!=null && lake!=PalaceArtwork.Get(),"independent lake artwork");
        string folder=Path.Combine(Path.GetTempPath(),"YuyanSkin-"+Guid.NewGuid().ToString("N"));
        string path=Path.Combine(folder,"palace.jpg");
        Directory.CreateDirectory(folder);
        try
        {
            using(var sample=new Bitmap(80,52))
            {
                using(var g=Graphics.FromImage(sample))g.Clear(Color.FromArgb(30,170,60));
                sample.Save(path,System.Drawing.Imaging.ImageFormat.Jpeg);
            }
            PalaceArtwork.Configure(folder);
            var picture=PalaceArtwork.Get();
            Check(picture?.Width==80,"private image precedence");
            var sampleColor=picture.GetPixel(16,12);
            Check(sampleColor.G>sampleColor.R+35 && sampleColor.G<162,"muted personal background");
            Check(ReferenceEquals(lake,PalaceArtwork.Get(true)),"personal painting does not replace lake");
            File.WriteAllBytes(path,new byte[]{255,216,0,0,0,0});
            Check(ReferenceEquals(picture,PalaceArtwork.Get()),"same theme reuses the unlocked image");
            PalaceArtwork.Reload();
            Check((PalaceArtwork.Get()!=null)==bundled && PalaceArtwork.Get()?.Width!=80,
                "recover from a broken personal image");
        }
        finally
        {
            PalaceArtwork.Configure(null);
            File.Delete(path);
            Directory.Delete(folder);
        }
        Console.WriteLine("Embedded and optional local artwork checks passed.");
    }

    private static void PaintTimings()
    {
        using var popup=new CandidateWindow();
        foreach(string id in new[]{"light","palace","pixel","bamboo","mist"})
        {
            var opts=new Options { CandidateSkin=id,CandidateSize=19 };
            var frame=new Frame(opts,new[]{"你好","拟好","你","呢","尼"});
            var area=new Rectangle(0,0,1600,900);
            popup.Size=popup.LayoutPopup(frame,area,1.5f).Size;
            using var bmp=new Bitmap(popup.Width,popup.Height);
            var values=new List<double>();
            for(int i=0;i<90;i++)
            {
                long start=Stopwatch.GetTimestamp();
                popup.LayoutPopup(frame,area,1.5f);
                popup.DrawToBitmap(bmp,popup.ClientRectangle);
                if(i>=10)values.Add((Stopwatch.GetTimestamp()-start)*1000.0/Stopwatch.Frequency);
            }
            Console.WriteLine($"Popup {id} warm layout+paint ms p50={Percentile(values,.5):F3} p95={Percentile(values,.95):F3}");
        }
    }

    private static void Popup(Engine engine, Options options)
    {
        var json=new JavaScriptSerializer();
        var legacy=json.Deserialize<Options>("{\"Dark\":true,\"Large\":true}");
        Check(legacy.CandidateSkin=="dark" && legacy.CandidateSize==22,"legacy dark and large");
        legacy=json.Deserialize<Options>("{\"Dark\":false,\"Large\":false}");
        Check(legacy.CandidateSkin=="light" && legacy.CandidateSize==16,"legacy light and regular");
        var invalid=new Options { CandidateSkin="unknown",CandidateSize=100 };
        Check(invalid.CandidateSkin=="system" && invalid.CandidateSize==16,"appearance fallback");
        using var popup = new CandidateWindow();
        var work=new Rectangle(0,0,2560,1528);
        var cursor=new Rectangle(80,1383,1,18);
        var opt=new Options{CandidateSkin="palace"};
        string[] words={"你","呢","拟","泥","尼"};
        var before=new Frame(opt,words,cursor);
        var after=new Frame(opt,words,cursor,"你到家了吗");
        var basic=popup.LayoutPopup(before,work,1.5f);
        var suggested=popup.LayoutPopup(after,work,1.5f);
        Check(basic.Bottom==cursor.Top-8 && suggested.Bottom==basic.Bottom &&
              suggested.Height>basic.Height,"expand away from caret without a gap");
        Check(popup.Hit(new Point(18,16))==-1 && popup.Hit(new Point(18,basic.Y-suggested.Y+56))==0 &&
              popup.Hit(new Point(suggested.Width-18,basic.Y-suggested.Y+18))==-3,"click targets above caret");
        var retained=popup.LayoutPopup(before,work,1.5f,basic.Width+120);
        Check(retained.Width==basic.Width+120 && popup.Hit(new Point(retained.Width-18,56))==-99,
              "no stale items in retained space");
        Check(popup.LayoutPopup(before,work,1.5f,basic.Width+350)==basic &&
              popup.LayoutPopup(before,work,1.5f)==basic,"big width change or fresh entry");
        Check(PopupEntrance.Alpha(0)>.7 && PopupEntrance.Alpha(0)<PopupEntrance.Alpha(41) &&
              PopupEntrance.Alpha(41)<1 && PopupEntrance.Alpha(83)==1 && PopupEntrance.Alpha(200)==1,
              "short monotone entrance with no overshoot");
        var desktop=new Rectangle(-1920,-200,1920,1080);
        var edge=new Rectangle(-8,848,1,22);
        int tests=0;
        foreach(float scale in new[]{1f,1.25f,1.5f,2f})
        foreach(var skin in Palette.Skins)
        foreach(int size in new[]{16,19,22})
        foreach(bool vertical in new[]{false,true})
        {
            options.CandidateSkin=skin.Id; options.CandidateSize=size; options.Vertical=vertical;
            var saved=json.Deserialize<Options>(json.Serialize(options));
            Check(saved.CandidateSkin==skin.Id && saved.CandidateSize==size &&
                saved.Vertical==vertical,"appearance save and restore");
            engine.Reset(); engine.SetCode("shurufa");
            var first=new Frame(engine,options,edge);
            var r=popup.LayoutPopup(first,desktop,scale);
            Check(r.Bottom<=edge.Top && desktop.Contains(r),"right/bottom placement");
            int step=(size-16)/3;
            if (!vertical)
                Check(r.Height<=(61+7*step)*scale && r.Width<=(336+37*step)*scale,"popup budget");
            else Check(r.Width<=200*scale && r.Height>=185*scale,"vertical popup");
            int x=(int)(12*scale), y=(int)((38+4*step)*scale);
            Check(popup.Hit(new Point(x,y))==0,"first candidate");
            Check(popup.Hit(new Point(r.Width-x,vertical ? r.Height-x : y))==4,"last candidate");
            Check(popup.Hit(new Point(r.Width-x,x))==-3,"next page");
            Check(popup.Hit(new Point(r.Width-(int)(49*scale),x))==-99,"disabled previous");
            engine.Handle(Keys.PageDown);
            var page=popup.LayoutPopup(new Frame(engine,options,edge),desktop,scale);
            Check(popup.Hit(new Point(page.Width-(int)(49*scale),x))==-2,"previous page");
            var narrow=new Rectangle(-320,0,320,600);
            var top=new Rectangle(-320,4,1,20);
            engine.SetCode("woxiangqubeijing");
            engine.DismissHint();
            var wrapped=popup.LayoutPopup(new Frame(engine,options,top),narrow,scale);
            Check(wrapped.Top>top.Bottom && narrow.Contains(wrapped) &&
                (vertical ? wrapped.Height==r.Height : wrapped.Height>r.Height),"wrap on narrow desktop");
            var toast=popup.LayoutPopup(new Frame(engine,options,top,"中"),narrow,scale);
            Check(toast.Height<r.Height && popup.Hit(new Point(x,x))==-99,"toast is not selectable");
            if(ChatPhrases.Shared.Count>0)
            {
                engine.SetCode("xie");
                var hint=popup.LayoutPopup(new Frame(engine,options,edge),desktop,scale);
                Check(desktop.Contains(hint) && popup.Hit(new Point(x,x))==-1,
                    "offline Tab row is clickable");
            }
            tests++;
        }
        engine.Reset(); options.CandidateSkin="system"; options.CandidateSize=16; options.Vertical=false;
        Console.WriteLine("Candidate layout passed: {0} skin/scale/size/layout combinations",tests);
    }

    internal static void Unit(Engine engine, Options options)
    {
        void Type(string raw)
        {
            engine.Reset();
            foreach (char c in raw) Check(engine.Handle(Key(c)).Eaten, "letter");
            Check(engine.Raw == raw, "raw");
        }
        Type("nihao");
        Check(engine.Handle(Keys.Space).Text == "你好", "space");
        Type("n");
        Check(engine.Extend("ihao").Eaten && engine.Handle(Keys.Space).Text=="你好","letter batch");
        Type("nh");
        engine.Handle(Keys.Left);
        engine.Extend("i");
        Check(engine.Raw=="nih" && engine.Cursor==2,"batch insertion");
        engine.Extend(new string('a',100));
        Check(engine.Raw.Length==Engine.MaxCode && engine.Cursor==Engine.MaxCode-1,"batch cap");
        engine.Reset();
        Check(!engine.Extend("cancelled").Eaten,"stale batch");
        Type("shi");
        string pin=engine.Choices[1].Text;
        Check(engine.TogglePin(1) && engine.Choices[0].Text==pin && engine.Source=="置顶","pin");
        engine.SetPrivate(true); Type("shi");
        Check(engine.Source!="置顶" && !engine.TogglePin(0),"private pin");
        engine.SetPrivate(false);Type("shi");
        Check(engine.Choices[0].Text==pin && engine.TogglePin(0) && options.Pins.Count==0,"unpin");
        Type("shurufa");
        Check(engine.Handle(Keys.D2).Text == "" && engine.Partial, "partial");
        int fa = engine.Choices.FindIndex(c => c.Text == "法");
        Check(fa >= 0 && fa < Engine.PageSize && engine.Click(fa).Text == "输入法", "remaining syllable");
        Type("xi'an");
        Check(engine.Handle(Keys.Space).Text == "西安", "delimiter");
        Type("mingtian");
        Check(engine.Handle(Keys.Oemcomma).Text == "明天，", "punctuation");
        Type("github");
        Check(engine.Handle(Keys.Enter).Text == "github", "literal");
        Type("nihxo");
        engine.Handle(Keys.Left); engine.Handle(Keys.Back); engine.Handle(Keys.A);
        Check(engine.Raw == "nihao" && engine.Handle(Keys.Space).Text == "你好", "edit");
        Type("nh");
        engine.Handle(Keys.PageDown);
        Check(engine.Page == 1, "page down");
        engine.Handle(Keys.PageUp);
        Check(engine.Page == 0, "page up");
        Check(engine.Handle(Keys.Escape).Eaten && !engine.Composing, "escape");
        Type("shi");
        engine.Handle(Keys.PageDown); engine.Handle(Keys.PageDown);
        string deep=engine.Choices[2*Engine.PageSize].Text;
        Check(engine.Handle(Keys.Space).Text==deep,"third-page selection");
        Type("shi");
        Check(engine.Source=="常用" && engine.Choices[0].Text==deep,"remember third-page selection");
        for (int i=0;i<3;i++) engine.Handle(Keys.PageDown);
        Check(new Frame(engine,options,Rectangle.Empty).Tag=="","no first-page label on later pages");
        Check(engine.Choices.Count(c=>c.Text==deep)==1,"no repeated third-page selection");
        for (int i=0;i<3;i++) engine.Handle(Keys.PageUp);
        Check(engine.TogglePin(0) && engine.TogglePin(0),"pin and unpin remembered word");
        engine.ClearMemory();
        Check(!engine.Handle(Keys.Tab).Eaten && !engine.Handle(Keys.Space).Eaten, "pass through");
        engine.Handle(Keys.ShiftKey);
        Check(!engine.Handle(Keys.A).Eaten, "English");
        engine.Handle(Keys.ShiftKey);
        Type("huifu");
        engine.Handle(Keys.Down);
        Check(engine.Handle(Keys.Space).Text == "恢复", "choice");
        Type("huifu");
        Check(engine.Choices[0].Text == "恢复" && engine.Source == "常用", "memory");
        engine.ClearMemory();
        Type("huifu"); Check(engine.Choices[0].Text == "回复", "clear");
        options.Phrases["mycode"] = "Hi，我稍后回复。";
        Type("mycode");
        Check(engine.Handle(Keys.Space).Text == "Hi，我稍后回复。", "shortcut");
        options.Phrases.Clear();
        const string sentence="woshifenzhonghoudao";
        options.Sentence=false;
        Type(sentence);
        string baseline=engine.Choices[0].Text;
        options.Sentence=true;
        Type(sentence);
        Check(engine.Source=="整句" && engine.Choices[0].Text=="我十分钟后到" &&
            engine.Choices[1].Text==baseline,"sentence time boundary and retained original");
        Check(engine.Handle(Keys.D2).Text==baseline,"native sentence remains selectable");
        Type(sentence);
        Check(engine.Source=="常用" && engine.Choices[0].Text==baseline,"explicit selection wins");
        engine.ClearMemory();
        Type(sentence);
        Check(engine.TogglePin(0) && engine.Source=="置顶" && engine.TogglePin(0),"pin a local sentence");
        Check(engine.Handle(Keys.Space).Text=="我十分钟后到","commit local sentence");
        engine.SetPrivate(true); Type(sentence);
        Check(engine.Choices[0].Text==baseline && engine.Choices.All(c=>c.Index!=Choice.Sentence),
            "private mode keeps native conversion");
        engine.SetPrivate(false);
        options.Phrases[sentence]="自定义优先";
        Type(sentence);
        Check(engine.Handle(Keys.Space).Text=="自定义优先","phrase before automatic sentence");
        options.Phrases.Clear();
        Type("orq");
        Check(engine.Handle(Keys.Space).Text.Contains("年"), "date");
        Check(Prediction.Append("你", "好，abc123456") == "", "non-Han boundary");
        Check(Prediction.Append("上句", "。新的句子") == "新的句子", "sentence boundary");
        Check(Prediction.Append("", new string('字', 80)).Length == 40, "length");
        Check(Prediction.CleanTail("", "你好<script>") == "你好", "tail");
        Check(Prediction.CleanTail("", "123456") == "", "discard non-Han");
        Check(!Options.ValidCode("xy\n") && !Options.ValidValue("一\r\n二"), "bad phrase");
        var shortcuts=new System.Collections.Generic.Dictionary<string,string>();
        Check(Shortcut.Suggest("路上注意安全！",shortcuts)=="lszyaq" && Shortcut.Digits("lszyaq")=="579927","phrase key");
        Check(Shortcut.Suggest("!?1",shortcuts)=="" && Shortcut.Suggest("VIP",shortcuts)=="xvip","shortcut special");
        shortcuts.Add("kpwxap","别的短语");
        Check(Shortcut.Suggest("路上注意安全呀",shortcuts)=="lszyaqy","nine-key collision");
        engine.SetPrivate(true);
        Type("shenti");
        engine.Handle(Keys.Space);
        Check(engine.Context == "", "private");
        engine.SetPrivate(false);
        Type("shenti");
        engine.Handle(Keys.Space);
        string prefix = engine.Context;
        var p = new Prediction(prefix, "恢复正常", new() { ["恢复"] = .91 }, 1);
        engine.Apply(p);
        Check(engine.Hint == "恢复正常", "prediction");
        engine.SetCode("huifu");
        Check(engine.Choices[0].Text == "恢复" && engine.Source == "语境", "promote");
        Check(engine.Handle(Keys.Space).Text == "恢复", "promote correct Rime id");
        engine.Apply(p);
        Check(engine.Hint.Length == 0, "stale response");
        Type("shenti"); engine.Handle(Keys.Space);
        engine.SetCode("huifu");
        var original=engine.Choices.Take(Engine.PageSize).Select(c=>c.Text).ToArray();
        engine.Apply(p);
        Check(engine.Choices[0].Text == "回复" && engine.Hint == "恢复", "stable order");
        engine.Handle(Keys.PageDown);
        Check(engine.Page==1 && engine.Hint=="","hide first-page hint");
        engine.Handle(Keys.PageUp);
        Check(original.SequenceEqual(engine.Choices.Take(Engine.PageSize).Select(c=>c.Text)) &&
            engine.Hint=="恢复","stable numbering after returning to first page");
        Check(engine.Handle(Keys.Tab).Text == "恢复", "Tab accept");
        engine.Reset();
        engine.Apply(p);
        Check(engine.Hint.Length == 0, "reset");
        engine.ClearMemory();
        Check(Tools.Convert("12+8*3")[0]=="36","arithmetic");
        Check(Tools.Convert("(1.2+2)*3")[0]=="9.6","expression");
        Check(Tools.Convert("1/0").Count==0,"division by zero");
        Check(Tools.Convert("u7389")[0]=="玉" && Tools.Convert("u0001").Count==0,"unicode");
        Check(Tools.Convert("20261228")[0]=="2026年12月28日","date mode");
        Check(Tools.Convert("123.45").Contains("壹佰贰拾叁元肆角伍分"),"financial");
        Check(Tools.Convert("100000001").First()=="一亿零一","zeros");
        Type("v");engine.Handle(Keys.D1);engine.Handle(Keys.D2);engine.Handle(Keys.Oemplus,true);
        engine.Handle(Keys.D8);engine.Handle(Keys.D8,true);engine.Handle(Keys.D3);
        Check(engine.Handle(Keys.Space).Text=="36","typed expression");
        Type("uriyue");Check(engine.Handle(Keys.Space).Text=="明","components");
        Type("ujinjinjin");Check(engine.Handle(Keys.Space).Text=="鑫","components 2");
        Type("uhspn");Check(engine.Choices.Any(c=>c.Text=="木"),"strokes");
        Type("github");Check(engine.Choices.Any(c=>c.Text.Equals("GitHub",StringComparison.OrdinalIgnoreCase)),"English");
        Type("xiaolian");Check(engine.Choices.Any(c=>c.Text=="😊"),"emoji");
        options.Traditional=true;
        Type("shurufa");Check(engine.Handle(Keys.Space).Text=="輸入法","traditional");
        options.Traditional=false;
        for (int i=0;i<Options.Schemes.Length;i++)
        {
            options.Scheme=i;engine.Reload();
            Type(i>=2?"ni":"nihao");
            Check(engine.Choices.Count>0,"schema "+options.Schema);
        }
        options.Scheme=3;engine.Reload();
        Type("nihc"); Check(engine.Handle(Keys.Space).Text=="你好","flypy");
        options.Scheme=0;engine.Reload();
        Console.WriteLine("Engine checks passed.");
    }

    private static void SemicolonChecks(Rime rime)
    {
        const Keys semi=Keys.OemSemicolon;
        var opts=new Options { Model=false };
        var e=new Engine(rime,opts,null);
        e.SetCode("huifu");
        Check(!opts.SemicolonSecond && e.Handle(semi).Text=="回复；","semicolon default");
        opts.SemicolonSecond=true;
        Check(e.Handle(semi).Text=="；","idle semicolon");
        e.SetCode("huifu");
        Check(e.Handle(semi,true).Text=="回复：","shift colon");
        e.SetCode("huifu");
        Check(e.Handle(semi).Text=="恢复","semicolon selects second");
        e.SetCode("huifu");
        Check(e.Choices[0].Text=="恢复" && e.Source=="常用","semicolon remembers explicit choice");
        e.ClearMemory();
        e.SetCode("shurufa");
        Check(e.Handle(semi).Text=="" && e.Partial,"semicolon partial selection");
        e.Reset();
        e.SetCode("shi");e.Handle(Keys.PageDown);e.Handle(Keys.Down);e.Handle(Keys.Down);
        string second=e.Choices[Engine.PageSize+1].Text;
        Check(e.Page==1 && e.Handle(semi).Text==second,"semicolon on later page ignores highlight");
        e.ClearMemory();
        e.SetCode("shi");e.Handle(Keys.PageDown);
        // Simulate a final page with one candidate, regardless of dictionary version.
        e.Choices.RemoveRange(Engine.PageSize+1,e.Choices.Count-Engine.PageSize-1);
        string last=e.Choices[Engine.PageSize].Text;
        Check(e.Handle(semi).Text==last+"；","no second on current page");
        foreach(string raw in new[]{"v123","uriyue","bangwodaibeikafei"})
        {
            e.SetCode(raw);
            string first=e.Choices[0].Text;
            if(raw=="bangwodaibeikafei")
                Check(e.Click(Engine.EditPickBase+3).Eaten && e.Editing,"open correction");
            Check(e.Handle(semi).Text==first+"；","semicolon punctuation in "+raw);
        }
        e.Handle(Keys.ShiftKey);
        Check(!e.Handle(semi).Eaten,"English semicolon");
        e.Handle(Keys.ShiftKey);
        opts.ChinesePunctuation=false;
        Check(!e.Handle(semi).Eaten,"idle ASCII punctuation");
        opts.Scheme=1;e.Reload();e.SetCode("shi");
        second=e.Choices[1].Text;
        Check(e.Handle(semi).Text==second,"fuzzy semicolon with ASCII punctuation");
        opts.Scheme=6;e.Reload();e.SetCode("n");
        Check(e.Handle(semi).Eaten && e.Raw=="n;","double pinyin keeps semicolon");
        opts.Scheme=0;e.Reload();
    }

    private static void WordChecks(Rime rime)
    {
        var opts=new Options { Remember=false,Model=false };
        Check(!opts.Domains && !opts.Learn,"optional dictionaries off by default");
        var engine=new Engine(rime,opts,null);
        engine.SetCode("zzyljz");
        Check(!engine.Choices.Any(x=>x.Index==Choice.Term),"no domain without consent");
        string plain=engine.Choices[0].Text;
        opts.Tech=true; engine.SetCode("zzyljz");
        Check(engine.Choices[0].Text==plain && engine.Choices.Take(5).Any(c=>c.Text=="自注意力机制"),
            "domain initials retain first");
        Check(engine.Handle(Keys.D2).Text=="自注意力机制","select abbreviation directly");
        engine.SetCode("zi'zhu'yi'li'ji'zhi");
        Check(engine.Handle(Keys.Space).Text=="自注意力机制","exact domain term");
        opts.Tech=false; opts.Office=true;
        engine.SetCode("qingfayixiahuiyilianjie");
        Check(engine.Handle(Keys.Space).Text=="请发一下会议链接","term inside sentence");
        opts.Engineering=true;
        engine.SetCode("jipaishuigongcheng");
        Check(engine.Handle(Keys.Space).Text=="给排水工程","engineering group");
        opts.Phrases["jipaishuigongcheng"]="测试短语";
        engine.SetCode("jipaishuigongcheng");
        Check(engine.Handle(Keys.Space).Text=="测试短语","shortcut before domain");
        opts.Office=opts.Engineering=false;
        engine.SetCode("tashiyishengma");
        Check(engine.Choices[0].Text=="他是医生吗" && engine.Choices.Any(c=>c.Text=="他是一声妈"),
            "recover question ending and keep original");
        engine.SetPrivate(true);
        engine.SetCode("tashiyishengma");
        Check(engine.Source!="整句","private mode bypasses sentence promotion");
        engine.SetPrivate(false);

        const string raw="bangwodaibeikafei";
        engine.SetCode(raw);
        string start=engine.Choices[0].Text;
        using var popup=new CandidateWindow();
        var frame=new Frame(engine,opts,Rectangle.Empty);
        var rect=popup.LayoutPopup(frame,new Rectangle(0,0,1200,800),1);
        int at=Engine.EditPickBase+3;
        Check(Enumerable.Range(0,rect.Width).Any(x=>popup.Hit(new Point(x,10))==at),"syllable hit");
        Check(Enumerable.Range(0,rect.Width).Any(x=>popup.Hit(new Point(x,10))==-2),"original list hit");
        const string fixedText="帮我带杯咖啡";
        int variant=engine.Choices.FindIndex(c=>c.Index==Choice.Variant && c.Text==fixedText);
        Check(variant>=0 && variant<5 && frame.CompareWith==start,"automatic whole-sentence option");
        var expanded=engine.Choices.ToArray();
        engine.Handle(Keys.PageDown);engine.Handle(Keys.PageUp);
        Check(expanded.SequenceEqual(engine.Choices) && !engine.OriginalOrder,"stable order after paging");
        engine.Handle(Keys.OemMinus);
        Check(engine.OriginalOrder && engine.Choices.All(c=>c.Index!=Choice.Variant) &&
            engine.Choices.All(expanded.Contains) && engine.Choices[0].Text=="帮我带被咖啡","keep every original candidate");
        start=engine.Choices[0].Text;
        engine.Handle(Keys.PageUp);
        Check(!engine.OriginalOrder && expanded.SequenceEqual(engine.Choices),"restore expanded list");
        Check(engine.Handle(Keys.D1+variant).Text==fixedText,"one-key whole-sentence selection");
        opts.Sentence=false;engine.SetCode(raw);
        Check(!engine.CanSwitchOrder && engine.Choices.All(c=>c.Index!=Choice.Variant),"automatic suggestions off");
        opts.Sentence=true;engine.SetPrivate(true);engine.SetCode(raw);
        Check(!engine.CanSwitchOrder && engine.Choices.All(c=>c.Index!=Choice.Variant),"private original candidates");
        engine.SetPrivate(false);engine.SetCode(raw);
        if(engine.Choices[0].Text==fixedText)engine.Handle(Keys.OemMinus);
        Check(engine.Click(at).Eaten && engine.Editing && engine.EditTitle.Contains("【被】"),"edit middle");
        engine.Handle(Keys.Left); Check(engine.EditTitle.Contains("【带】"),"move a syllable");
        engine.Handle(Keys.Escape);
        Check(!engine.Editing && engine.Choices[0].Text==start && engine.Raw==raw,"cancel edit");
        engine.Handle(Keys.Up);
        for(int i=0;i<3;i++)engine.Handle(Keys.Right);
        Check(engine.Editing && !engine.TogglePin(0),"no pin in edit");
        int cup=engine.Choices.FindIndex(c=>c.Text=="杯");
        Check(cup>=0 && cup<5,"edit first page");
        Check(engine.Handle(Keys.D1+cup).Text=="" && engine.Choices[0].Text=="帮我带杯咖啡" &&
            engine.Raw==raw && engine.Choices.All(c=>c.Index!=Choice.Variant),"replace one syllable without commit");
        engine.Handle(Keys.Back);
        Check(engine.Choices[0].Text==start && engine.Raw==raw,"undo correction");
        engine.Click(at);
        engine.Click(cup);
        Check(engine.Handle(Keys.Space).Text=="帮我带杯咖啡","confirm correction");
        engine.SetCode("woyudingdehuochepiao");
        if(engine.Choices[0].Text=="我预订的火车票")engine.Handle(Keys.OemMinus);
        engine.Click(Engine.EditPickBase+1);
        int term=engine.Choices.FindIndex(c=>c.Text=="预订");
        Check(term>=0,"edit two syllables");
        for (int i=0;i<term/Engine.PageSize;i++)engine.Handle(Keys.PageDown);
        engine.Click(term%Engine.PageSize);
        Check(engine.Handle(Keys.Space).Text=="我预订的火车票","two-syllable edit");
        engine.SetCode(raw); engine.Handle(Keys.Up);engine.Reset();
        Check(!engine.Editing && !engine.Click(at).Eaten && !engine.Composing,"focus change");
        engine.SetCode("wobuyunxuyourenzaikeshangshuijue");
        Check(engine.Choices[0].Text=="我不允许有人在课上睡觉" && engine.Choices[0].Index==Choice.Variant &&
            engine.Choices[1].Text=="我不允许有人在课上水蕨","strong local replacement retains original at #2");
        string previous=engine.Choices[1].Text;
        engine.Handle(Keys.OemMinus);
        Check(engine.Choices[0].Text==previous,"restore previous head");
        engine.Handle(Keys.OemMinus);
        Check(engine.Handle(Keys.D2).Text==previous,"previous head remains selectable");

        string path=Path.Combine(Path.GetTempPath(),"YuyanPrefs-"+Guid.NewGuid().ToString("N")+".bin");
        try
        {
            Engine New() => new Engine(rime,opts,null,path);
            engine=New();
            engine.SetCode("huifu");engine.Handle(Keys.D2);engine.FlushLearned();
            Check(!File.Exists(path),"no learning by default");
            opts.Learn=true;
            engine=New();
            engine.SetCode("huifu");engine.Handle(Keys.Space);
            engine.SetCode(raw);engine.Handle(Keys.D1);
            engine.FlushLearned();
            Check(!File.Exists(path),"no passive learning");
            engine.SetCode("huifu");
            Check(engine.Handle(Keys.D2).Text=="恢复","explicit selection");
            engine.FlushLearned();
            var saved=File.ReadAllBytes(path);
            Check(engine.LearnedCount==1 && !Encoding.UTF8.GetString(saved).Contains("huifu"),"protected file");
            engine=New(); engine.SetCode("huifu");
            Check(engine.Choices[0].Text=="恢复" && engine.Source=="个人","restore after restart");
            engine.SetPrivate(true);engine.SetCode("huifu");
            Check(engine.Choices[0].Text=="回复" && !engine.ClearLearned(),"no private lookup or write");
            engine.SetCode("shi");engine.Handle(Keys.D3);engine.FlushLearned();
            Check(File.ReadAllBytes(path).SequenceEqual(saved),"no private learning");
            engine.SetPrivate(false);engine.SetCode("huifu");
            Check(engine.Choices[0].Text=="恢复","restore after private");
            opts.Learn=false; engine.Reload();engine.SetCode("huifu");
            Check(engine.Choices[0].Text=="回复" && engine.ClearLearned() && !File.Exists(path),"clear when off");
            File.WriteAllBytes(path,new byte[]{1,2,3,4});
            opts.Learn=true;
            engine=New(); engine.SetCode("huifu"); engine.Handle(Keys.D2); engine.FlushLearned();
            Check(engine.LearningError && File.ReadAllBytes(path).Length==4,"keep unreadable file");
            Check(engine.ClearLearned() && !engine.LearningError,"clear recovers damaged store");
            var store=new PersonalWords(null);
            store.Enable(true);
            store.Remember("0/words","不能存长句");
            Check(store.Count==0,"reject long entries");
            for(int i=0;i<300;i++)store.Remember("0/a"+(char)('a'+i/26)+(char)('a'+i%26),"字");
            Check(store.Count==256 && store.Find("0/aaa")==null,"bounded oldest eviction");
        }
        finally {File.Delete(path); File.Delete(path+".tmp");}
        Console.WriteLine("Term, local correction and personal word checks passed.");
    }

    private static void PreferenceChecks(Rime rime)
    {
        string file=Path.Combine(Path.GetTempPath(),"YuyanPreference-"+Guid.NewGuid().ToString("N")+".bin");
        try
        {
            var opts=new Options {Remember=true,Learn=true,Model=false};
            var engine=new Engine(rime,opts,null,file);
            opts.Phrases["demo"]="短语";
            opts.Pins["0/ceshi"]="测试";
            Check(!engine.Preferences().Any(),"shortcuts and pins are not learned rows");
            engine.SetCode("liming");
            Check(engine.Handle(Keys.D2).Text=="李明","choose a name for preference removal");
            var row=engine.Preferences().Single();
            Check(row.Key=="0/liming" && row.Word=="李明" && row.Source=="本次、句中、长期",
                "merge only the same code and word");
            Check(!engine.ForgetPreference(row.Key,"黎明") && !engine.ForgetPreference("2/liming",row.Word) &&
                !engine.ForgetPreference("0/li'ming",row.Word),"ignore stale words and unrelated codes");
            engine.FlushLearned();
            engine.SetCode("shipin");
            Check(engine.Handle(Keys.D2).Text=="食品","another pending preference");
            using(File.Open(file,FileMode.Open,FileAccess.Read,FileShare.None))
                Check(!engine.ForgetPreference(row.Key,row.Word) && engine.Preferences().Contains(row),
                    "failed save preserves session and long-term rows");
            Check(engine.ForgetPreference(row.Key,row.Word) && !engine.ForgetPreference(row.Key,row.Word),
                "retry and remove exactly once");
            Check(engine.Preferences().Single().Word=="食品" && opts.Pins.Count==1 && opts.Phrases.Count==1,
                "preserve unrelated words and settings");
            var disk=new PersonalWords(file);
            disk.Enable(true);
            Check(disk.Count==1 && disk.Find("0/shipin")=="食品","forget commits all pending changes immediately");
            engine.SetPrivate(true);
            Check(!engine.Preferences().Any() && !engine.ForgetPreference("0/shipin","食品"),"private preferences blocked");
            engine.SetPrivate(false);
            Check(engine.Preferences().Single().Source=="长期","leave private mode with storage intact");
            opts.Learn=false;engine.Reload();
            Check(!engine.Preferences().Any() && !engine.ForgetPreference("0/shipin","食品"),"disabled storage hidden");
            engine.SetCode("xi'an");
            string chosen=engine.Handle(Keys.D2).Text;
            Check(engine.Preferences().Any(p=>p.Key=="0/xian" && p.Word==chosen && p.Source=="句中") &&
                engine.ForgetPreference("0/xi'an",chosen) && !engine.Preferences().Any(),
                "forget a delimited spelling and its normalized sentence alias");
            opts.Learn=true;engine.Reload();
            Check(engine.ForgetPreference("0/shipin","食品") && !File.Exists(file),"forget the last saved word");
        }
        finally {File.Delete(file);File.Delete(file+".tmp");}
        Console.WriteLine("Selective preference removal and encrypted save checks passed.");
    }

    private static void MultiChecks(Rime rime)
    {
        const string code="tabatademimigaosulewo", target="她把她的秘密告诉了我";
        var opts=new Options { Remember=false,Model=false };
        var engine=new Engine(rime,opts,null);
        void Replace(int at,string word)
        {
            Check(engine.Click(Engine.EditPickBase+at).Eaten && engine.Editing,"click correctable syllable");
            int rank=engine.Choices.FindIndex(x=>x.Text==word);
            Check(rank>=0,"find replacement "+word);
            for(int i=0;i<rank/Engine.PageSize;i++)engine.Handle(Keys.PageDown);
            Check(engine.Click(rank%Engine.PageSize).Text=="" && !engine.Editing,"replace without commit");
        }
        engine.SetCode(code);
        string before=engine.Choices[0].Text;
        Replace(0,"她");string one=engine.Choices[0].Text;
        Replace(2,"她");
        Check(engine.EditCount==2 && engine.Choices[0].Text==target,"two disjoint corrections");
        engine.Handle(Keys.Back);
        Check(engine.EditCount==1 && engine.Choices[0].Text==one,"undo only second");
        engine.Handle(Keys.Back);
        Check(engine.EditCount==0 && engine.Choices[0].Text==before && engine.Raw==code,"undo first");
        Replace(0,target);
        Check(engine.EditCount==1 && engine.Choices[0].Text==target,"one combined preview");
        engine.Handle(Keys.Back);
        Check(engine.Choices[0].Text==before,"combined undo");
        Replace(0,target);
        Check(engine.Handle(Keys.Space).Text==target && engine.EditCount==0,"combined commit");
        engine.SetPrivate(true);engine.SetCode(code);engine.Handle(Keys.Up);
        Check(!engine.Choices.Any(c=>c.Index==Choice.CombinedEdit),"private has no combined guesses");
        engine.SetPrivate(false);

        const string raw="wozhengzaidengliminghuijia",name="我正在等李明回家";
        opts.Remember=true;
        engine.SetCode("liming");
        Check(engine.Handle(Keys.D2).Text=="李明","explicit name choice");
        engine.SetCode(raw);
        Check(engine.Choices[0].Text==name && engine.Source=="个人词","remember inside a different sentence");
        engine.Handle(Keys.OemMinus);
        Check(engine.OriginalOrder && engine.Choices[0].Text!=name,"decline in-sentence preference");
        engine.Handle(Keys.OemMinus);
        Check(engine.Handle(Keys.Space).Text==name,"accept in-sentence preference");
        opts.Phrases[raw]="快捷优先";engine.SetCode(raw);
        Check(engine.Handle(Keys.Space).Text=="快捷优先","shortcut overrides preferred span");
        opts.Phrases.Clear();
        engine.SetPrivate(true);engine.SetCode(raw);
        Check(engine.Choices.All(c=>c.Index!=Choice.Preferred),"private does not reuse name");
        engine.SetPrivate(false);
        engine.SetCode("shipin");Check(engine.Handle(Keys.D2).Text=="食品","homophone choice");
        engine.SetCode("wozaikanshipin");
        Check(engine.Choices[0].Text=="我在看视频","protect a strong context");
        engine.ClearMemory();
        opts.Remember=false;opts.Learn=true;
        engine=new Engine(rime,opts,null);
        engine.SetCode("woyudingdehuochepiao");
        if(engine.Choices[0].Text=="我预订的火车票")engine.Handle(Keys.OemMinus);
        Replace(1,"预订");
        Check(engine.LearnedCount==0,"replacement pending confirmation");
        engine.Handle(Keys.Back);engine.Handle(Keys.Space);
        Check(engine.LearnedCount==0,"no learning from undo");
        engine.SetCode("woyudingdehuochepiao");
        if(engine.Choices[0].Text=="我预订的火车票")engine.Handle(Keys.OemMinus);
        Replace(1,"预订");engine.Handle(Keys.Space);
        Check(engine.LearnedCount==1,"learn only the confirmed short replacement");
        engine.SetCode(code);Replace(0,target);engine.Handle(Keys.Space);
        Check(engine.LearnedCount==1 && engine.ClearLearned(),"no learning entire correction");
        Console.WriteLine("Multiple corrections, undo and in-sentence preferences passed.");
    }

    private static void VoiceTermChecks()
    {
        var pairs=new VoiceTerms(null);
        var suggestion=VoiceTerms.Difference("通知小明，下午开会","通知晓明，下午开会");
        Check(suggestion?.Heard=="小明"&&suggestion.Written=="晓明"&&pairs.Items.Count==0,"review before saving");
        Check(!pairs.Save(new("小","晓"),out _)&&!pairs.Save(new("123","321"),out _)&&
            !pairs.Save(new("小明","小明"),out _)&&!pairs.Save(new("小明","晓明","甲\t乙"),out _),"invalid terms");
        void Rule(string from,string to,string context="")=>Check(pairs.Save(new(from,to,context),out _),"save term");
        Rule("小明","晓明","项目");
        Check(pairs.Apply("项目. 小明",out _)=="项目. 小明","ASCII sentence boundary");
        Check(pairs.Apply("项目通知小明。周末约小明！小明\n项目",out int n)=="项目通知晓明。周末约小明！小明\n项目"&&n==1,"sentence scope");
        Rule("小明","肖明");Rule("小明","孝明","家庭");
        Check(pairs.Apply("小明进项目。家庭项目小明；小明",out n)=="晓明进项目。家庭项目小明；肖明"&&n==2,"priority and conflicting context");
        Rule("小明老师","林老师");Rule("林老师","王老师");
        Check(pairs.Apply("项目找小明老师",out n)=="项目找林老师"&&n==1,"longest and no cascades");
        Rule("inbox","inBox Notes");Rule("att","AT&T");
        Check(pairs.Apply("用INBOX查att和attic my_att",out n)=="用inBox Notes查AT&T和attic my_att"&&n==2,"whole tokens and symbols");
        Rule("qwen","Qwen");
        Check(pairs.Apply("Qwen qwen",out n)=="Qwen Qwen"&&n==1,"casing");
        var dir=Path.Combine(Path.GetTempPath(),"yy-terms-"+Guid.NewGuid().ToString("N"));
        string path=Path.Combine(dir,"voice-terms.bin");
        try
        {
            var file=new VoiceTerms(path);
            Check(file.Save(suggestion,out _)&&!Encoding.UTF8.GetString(File.ReadAllBytes(path)).Contains("晓明"),"protected voice terms");
            file=new VoiceTerms(path);
            Check(file.Items.Count==1&&file.Save(new("小明","晓明","工作"),out _,file.Items[0]),"edit scope");
            file=new VoiceTerms(path);
            Check(file.Apply("工作找小明。找小明",out n)=="工作找晓明。找小明"&&n==1,"save scoped instead of global");
            Check(file.Remove(file.Items[0])&&!File.Exists(path),"remove final voice term");
            File.WriteAllText(path,"corrupt");file=new VoiceTerms(path);
            Check(file.Failed&&!file.Save(suggestion,out _)&&File.ReadAllText(path)=="corrupt","preserve unreadable dictionary");
        }
        finally{File.Delete(path);File.Delete(path+".tmp");if(Directory.Exists(dir))Directory.Delete(dir);}
    }

    private static void VoiceChecks(Rime rime)
    {
        VoiceTermChecks();
        foreach(var text in new[]{"通知小明，小是黄晓明的晓","通知小明小事黄晓明的小"})
        {
            Check(VoiceText.Split(text,out var body,out var command)&&body=="通知小明" &&
                VoiceText.Edit(body,command,0,0,out var result,out _)&&result=="通知晓明","spoken homophone correction");
        }
        Check(VoiceText.Split("明天下午三点，不对，是四点开会",out var original,out var correction) &&
            VoiceText.Edit(original,correction,0,0,out var corrected,out _) && corrected=="明天下午四点开会","clock self correction");
        Check(VoiceText.Split("通知章老师，章是弓长张",out var name,out var shape) &&
            VoiceText.Edit(name,shape,0,0,out var surname,out _) && surname=="通知张老师","surname spelling");
        foreach(var item in new[]{
            ("通知小明","小事黄晓明的小","通知晓明"),
            ("周三见","不是周三，是周四","周四见"),
            ("通知小明","把小改成黄晓明的晓","通知晓明"),
            ("通知小明","把小改成晓","通知晓明"),
            ("通知章先生","章是弓长张","通知张先生"),
            ("请联系张老师","张是立早章","请联系章老师"),
            ("他在路上","把他改成女字旁的她","她在路上"),
            ("小王和小明","把第二个小改成晓","小王和晓明"),
            ("小王和小明","把最后一个小换成晓","小王和晓明"),
            ("周三三点开会","把三点改成四点","周三四点开会"),
            ("集合地点","在地点后面加上东门","集合地点东门"),
            ("按时开会","在开会前面加上到场","按时到场开会"),
            ("请收下","开头加上您好","您好请收下"),
            ("通知小明。另发消息。","删除最后一句","通知小明。"),
            ("知道了。周末见。\r\n","去掉末尾句号","知道了。周末见\r\n"),
            ("出了 3.15 版。","结尾改成问号","出了 3.15 版？"),
            ("你到了吗","最后加个问号","你到了吗？"),
            ("买苹果香蕉","在苹果后面加一个顿号","买苹果、香蕉"),
            ("地点东门","在地点后面加冒号","地点：东门"),
            ("上午开会下午出发","在下午前面换行","上午开会\r\n下午出发"),
            ("今天读三体","给三体加书名号","今天读《三体》"),
            ("今天读三体。","给三体家书名号","今天读《三体》。"),
            ("复核再复核","给第二个复核加引号","复核再“复核”"),
            ("等我五分钟","给五分钟加括号","等我（五分钟）"),
            ("通知小明。另发消息。","整理成列表","1. 通知小明\r\n2. 另发消息")})
            Check(VoiceText.Edit(item.Item1,item.Item2,0,0,out string result,out _) && result==item.Item3,"edit "+item.Item2+" -> "+result);
        Check(!VoiceText.Edit("小王和小明","小是黄晓明的晓",0,0,out var unchanged,out _) && unchanged=="小王和小明","ambiguous untouched");
        foreach(var untouched in new[]{"价格 3.15","真的吗？","等等……","等等...","加油！","我说「好。」"})
            Check(!VoiceText.Edit(untouched,"去掉末尾句号",0,0,out var kept,out _)&&kept==untouched,"preserve "+untouched);
        Check(!VoiceText.Edit("三体和三体","给三体加书名号",0,0,out _,out _) &&
            VoiceTerms.Difference("读三体","读《三体》")==null,"unambiguous formatting");
        Check(!VoiceText.Edit("今天读三体。","给三体家一个作者",0,0,out _,out _),"bound phonetic command alias");
        Check(VoiceText.Edit("小王和小明","小是黄晓明的晓",3,1,out var selected,out _) && selected=="小王和晓明","selected correction");
        Check(!VoiceText.Edit("下午四点","把上午改成晚上",0,0,out _,out _),"missing untouched");
        Check(!VoiceText.Split("他说这是漂亮的花",out _,out _),"no instruction");
        Check(VoiceText.Clean("嗯，呃，我们我们不取消，明天 3.15 元。")=="我们不取消，明天 3.15 元。","filler and stutter");
        Check(VoiceText.Clean("第一点通知第二点排班")=="第一点通知\r\n第二点排班","numbered draft");
        Check(VoiceText.Clean("那个项目不能延期，预算是 1000 元")=="那个项目不能延期，预算是 1000 元","no overclean");
        Check(VoiceText.OnlyPunctuation("小明不要去","小明，不要去。") && !VoiceText.OnlyPunctuation("小明不要去","小明要去。") &&
            !VoiceText.OnlyPunctuation("价格1200元","价格12，00元"),"model punctuation guard");
        var e=new Engine(rime,new Options{Model=false},null);
        Check(!e.StageVoice(new string('字',257)) && e.StageVoice("通知晓明"),"draft limit");
        e.SetCode("oyy");
        Check(e.Hint=="送入语音草稿" && e.Handle(Keys.Tab).Text=="通知晓明" && e.Context=="","manual draft commit");
        e.SetCode("oyy");Check(e.Hint!="送入语音草稿","one-use draft");
        e.StageVoice("通知晓明");e.SetPrivate(true);Check(!e.StageVoice("私密"),"private guard");
        e.SetPrivate(false);e.SetCode("oyy");Check(e.Hint!="送入语音草稿","private transition");
        Console.WriteLine("Voice cleanup, editing, punctuation and one-use draft checks passed.");
    }

    private static void RepeatChecks(Rime rime)
    {
        var opts=new Options{Model=false,Learn=true,RepeatChoice=true,ContextRank=false};
        var e=new Engine(rime,opts,null);
        void Choose()
        {
            e.SetCode("huifu");
            Check(e.Choices[0].Text=="回复" && e.Handle(Keys.D2).Text=="恢复","explicit second choice");
        }
        Choose();
        Check(!e.Preferences().Any() && e.LearnedCount==0,"first selection stays pending");
        e.ClearMemory();Choose();
        Check(!e.Preferences().Any(),"clear pending");
        e.SetPrivate(true);Choose();e.SetPrivate(false);Choose();
        Check(!e.Preferences().Any(),"private choice cannot complete a pair");
        Choose();
        Check(e.Preferences().Single().Word=="恢复" && e.LearnedCount==1,"repeat confirms");
        e.SetCode("huifu");Check(e.Handle(Keys.Space).Text=="恢复","use confirmed word");
        Check(e.ForgetPreference("0/huifu","恢复") && !e.Preferences().Any(),"forget confirmed word");
        Choose();Check(!e.Preferences().Any(),"new confirmation after forgetting");
        Console.WriteLine("Repeat choice and private boundaries passed.");
    }

    private static void VowelBoundaries(Rime rime)
    {
        var opts=new Options {Remember=false,Model=false};
        var e=new Engine(rime,opts,null);
        foreach(var (raw,head,goal) in new[]{
            ("xialeditiejiugeinidao","下了地铁就给你到","下了地铁就给你打哦"),
            ("woxiangquxian","我想曲线","我想去西安"),
            ("woxiangmaipiao","我想买票","我想买皮袄"),
            ("woxiangkanqie","我想看且","我想看企鹅"),
            ("womenquhuan","我们去换","我们去湖岸")})
        {
            e.Reset();
            foreach(char c in raw)Check(e.Handle(Key(c)).Text=="","no premature vowel commit");
            Check(e.Choices[0].Text==head && e.Raw==raw,"retain single syllable "+raw);
            int rank=e.Choices.FindIndex(c=>c.Text==goal);
            Check(rank>0 && rank<2*Engine.PageSize,"split vowel candidate "+raw);
            if(raw.EndsWith("dao",StringComparison.Ordinal))
                Check(rank<Engine.PageSize && !e.Choices.Any(c=>c.Text==goal.Substring(0,goal.Length-1)),
                    "do not drop final vowel");
            if(rank>=Engine.PageSize)e.Handle(Keys.PageDown);
            Check(e.Handle(Keys.D1+rank%Engine.PageSize).Text==goal && !e.Composing,"commit split "+raw);
            e.SetCode(raw);
            Check(e.Handle(Keys.Space).Text==head,"space keeps default "+raw);
        }
        e.SetCode("woxiangquxi'an");
        Check(e.Handle(Keys.Space).Text=="我想去西安","honor explicit vowel boundary");
        Console.WriteLine("Vowel boundary alternatives and original space selection passed.");
    }

    private static void ChatChecks(Rime rime)
    {
        var opts=new Options { Remember=false,Model=false };
        var engine=new Engine(rime,opts,null);
        engine.SetCode("xie");
        var numbered=engine.Choices.Select(c=>c.Text).ToArray();
        Check(engine.Hint=="谢谢你" && engine.Handle(Keys.Space).Text==numbered[0],
            "offline hint does not take space");
        engine.SetCode("xie");
        Check(engine.Handle(Keys.Tab).Text=="谢谢你" && !engine.Composing,"accept an early prefix");
        engine.SetCode("mtj");
        Check(engine.Hint=="明天见" && engine.Click(-1).Text=="明天见","click initials hint");
        engine.SetCode("xiexinei");
        Check(engine.Hint=="谢谢你" && engine.Raw=="xiexinei","swap at a syllable boundary");
        engine.Handle(Keys.Escape);
        Check(engine.Hint=="" && !engine.Composing,"cancel spelling hint");
        engine.SetCode("womasahngdao");
        Check(engine.Hint=="我马上到" && engine.Handle(Keys.Tab).Text=="我马上到",
            "repair adjacent letters outside chat list");
        engine.SetCode("xie");
        engine.Handle(Keys.PageDown);
        Check(engine.Hint=="","no hint on next page");
        engine.Handle(Keys.PageUp);
        Check(engine.Hint=="谢谢你","return to hint");
        engine.Handle(Keys.Z);
        Check(engine.Raw=="xiez" && engine.Hint!="谢谢你","continue typing normally");
        opts.Completion=false;engine.SetCode("xie");
        Check(engine.Hint=="" && numbered.SequenceEqual(engine.Choices.Select(c=>c.Text)),
            "turn hints off without changing any numbers");
        opts.Completion=true;
        opts.Phrases["xie"]="快捷优先";engine.SetCode("xie");
        Check(engine.Hint=="" && engine.Handle(Keys.Space).Text=="快捷优先","shortcut over hint");
        opts.Phrases.Clear();
        engine.SetPrivate(true);
        foreach(string raw in new[]{"xie","mtj","xiexinei","womasahngdao"})
        {
            engine.SetCode(raw);
            Check(engine.Hint=="","private without completion or repair");
        }
        engine.SetPrivate(false);
        opts.Scheme=3;engine.Reload();engine.SetCode("xie");
        Check(engine.Hint=="","no full-spelling hints in double pinyin");
        opts.Scheme=0;engine.Reload();
        Console.WriteLine($"Offline chat, initials and spelling repair passed ({ChatPhrases.Shared.Count} spellings).");
    }

    private static void IdiomChecks(Rime rime)
    {
        var sample=new Idioms(new StringReader(
            "画龙点睛\thua'long'dian'jing\n一心一意\tyi'xin'yi'yi\n一心一德\tyi'xin'yi'de\n"+
            "冰冻三尺非一日之寒\tbing'dong'san'chi'fei'yi'ri'zhi'han\n一日之计在于晨\tyi'ri'zhi'ji'zai'yu'chen\n"+
            "坏数据呀\thuai'shu\n乱码?字\tluan'ma'a'zi\n"));
        Check(sample.Count==5,"ignore malformed idiom rows");
        Check(sample.Suggest("一心","yi")=="" && sample.Suggest("一心","yd")=="一德",
            "only an unambiguous continuation is allowed");
        Check(sample.Suggest("古人说冰冻三尺非一日","zhi")=="之寒","longest matching context first");
        Check(sample.Suggest("冰冻三尺非一日","zhiji")=="之计在于晨","shorter context with matching spelling");
        Check(sample.Retain("画","龙")=="画龙" && sample.Retain("画龙","，")=="" &&
            sample.Retain("画龙","第七号")=="","offline retention limited to a known prefix");
        foreach(string raw in new[]{"d","dx","di'anj","dian''j","'dj","dianjingx"})
            Check(sample.Suggest("画龙",raw)=="","reject incompatible spelling "+raw);
        if(Idioms.Shared.Count==0)return;
        var opts=new Options { Model=false,Remember=false };
        var e=new Engine(rime,opts,null);
        e.SetCode("dj");
        var numbered=e.Choices.Select(c=>c.Text).ToArray();
        string ordinary=e.Handle(Keys.Space).Text;
        e.Example("这句话可以画龙","dj");
        Check(e.CanSuggest && e.Context=="画龙" && e.Hint=="点睛" &&
            numbered.SequenceEqual(e.Choices.Select(c=>c.Text)),"local hint preserves numbering");
        Check(e.Handle(Keys.Space).Text==ordinary,"idioms never replace space");
        e.Reset();
        opts.Phrases["hh"]="画"; opts.Phrases["ll"]="龙";
        foreach(string key in new[]{"hh","ll"})
        {
            e.SetCode(key);
            Check(e.Handle(Keys.Space).Text==opts.Phrases[key] && e.CanSuggest,"retain split commits for TSF reset");
        }
        opts.Phrases.Clear();
        e.Handle(Keys.D);e.Extend("j");
        Check(e.Hint=="点睛" && e.Handle(Keys.Tab).Text=="点睛","rapid letters after two commits");
        foreach(string raw in new[]{"dj","d'j","di","dian'j","dianjing"})
        {
            e.Example("画龙",raw);
            Check(e.Hint=="点睛" && e.Handle(Keys.Tab).Text=="点睛" && !e.Composing,"suffix only "+raw);
        }
        e.Example("画龙点","j");
        Check(e.Click(-1).Text=="睛","one final character after a long prefix");
        e.Example("画龙","dj");e.Handle(Keys.Left);
        Check(e.Hint=="","no offer in middle");
        e.Handle(Keys.End);e.Handle(Keys.PageDown);
        Check(e.Page==1 && e.Hint=="","page boundary");
        e.Handle(Keys.PageUp);Check(e.Hint=="点睛","restore unchanged offer");
        e.Reset();e.SetCode("dj");Check(e.Hint!="点睛","focus reset drops context");
        opts.Phrases["dj"]="快捷优先";e.Example("画龙","dj");
        Check(e.Hint=="" && e.Handle(Keys.Space).Text=="快捷优先","respect user shortcut");
        opts.Phrases.Clear();
        e.SetPrivate(true);e.Example("画龙","dj");
        Check(!e.CanSuggest && e.Context=="" && e.Hint=="","private idiom boundary");
        e.SetPrivate(false);
        opts.Completion=false;e.Example("画龙","dj");
        Check(e.Context=="" && e.Hint=="","no local retention with completion off");
        opts.Completion=true;opts.Scheme=3;e.Reload();e.Example("画龙","dj");
        Check(e.Hint=="" && e.Context=="","do not interpret double pinyin as initials");
        opts.Scheme=0;opts.Model=true;e.Reload();
        foreach(string boundary in new[]{"画龙，","画、龙","画。龙","画龙！","画龙 "})
        {
            e.Example(boundary,"dj");
            Check(e.Hint!="点睛","punctuation boundary");
        }
        e.Example("画龙","dj");
        e.Apply(new Prediction(e.Context,"点击",new(){{"点击",.99}},1));
        Check(e.Hint=="点睛","late model result leaves idiom offer alone");
        Console.WriteLine($"Offline idiom checks passed ({Idioms.Shared.Count} expressions).");
    }

    private static void Fuzz(Engine engine)
    {
        var rnd = new Random(123);
        Keys[] special = { Keys.Left, Keys.Right, Keys.Back, Keys.Delete, Keys.D1, Keys.D5, Keys.PageDown,
            Keys.PageUp, Keys.Up, Keys.Down, Keys.OemQuotes, Keys.Space, Keys.Tab, Keys.Home, Keys.End,
            Keys.Enter, Keys.Escape, Keys.Oemcomma, Keys.ShiftKey };
        for (int i = 0; i < 5000; i++)
        {
            var key = rnd.Next(3) == 0 ? special[rnd.Next(special.Length)] : Keys.A + rnd.Next(26);
            if (engine.Ascii) engine.Handle(Keys.ShiftKey);
            var result = engine.Handle(key);
            Check(engine.Cursor >= 0 && engine.Cursor <= engine.Raw.Length, "cursor bounds");
            Check(result.Text.Length <= 256, "size");
            Check(engine.Highlight >= 0 && engine.Highlight < Engine.PageSize, "highlight bounds");
            Check(engine.Choices.Count == 0 || engine.Page * Engine.PageSize < engine.Choices.Count, "page");
        }
        engine.Reset();
        Console.WriteLine("5,000 deterministic key events passed.");
    }

    private static void Basic(Engine engine,string set)
    {
        int n = 0, hit = 0, hit5 = 0;
        var times = new List<double>();
        foreach (var row in Cases(set))
        {
            engine.Reset();
            foreach (char c in row[0])
            {
                long start = Stopwatch.GetTimestamp();
                engine.Handle(Key(c));
                times.Add((Stopwatch.GetTimestamp() - start) * 1000.0 / Stopwatch.Frequency);
            }
            n++;
            bool best = engine.Choices.FirstOrDefault()?.Text == row[1];
            if (best) hit++;
            else Console.WriteLine($"miss {row[0]} -> {engine.Choices.FirstOrDefault()?.Text} (expected {row[1]})");
            if (engine.Choices.Take(5).Any(c => c.Text == row[1])) hit5++;
        }
        Console.WriteLine($"Typing {set}: top1={hit}/{n} top5={hit5}/{n} keys={times.Count} engine_ms p50={Percentile(times,.5):F3} p95={Percentile(times,.95):F3} max={times.Max():F3}");
    }

    private static void ModelBench(Engine engine,string set)
    {
        using var model = new LocalModel();
        var times = new List<double>();
        var second = new List<double>();
        int quick=0,corrected=0,broken=0;
        int n = 0, hit = 0, rank = 0, improved = 0, regressed = 0, coverage = 0;
        var warm = model.Predict("今天天气", CancellationToken.None).GetAwaiter().GetResult();
        Console.WriteLine($"Warm-up {warm.Milliseconds} ms; {warm.Probabilities.Count} alternatives");
        Console.WriteLine("context\tpinyin\ttarget\tbaseline\tquick\tchoice\tms\trefine_ms");
        foreach (var row in Cases(set))
        {
            engine.Example("",row[1]);
            string baseline = engine.Choices[0].Text;
            var p = model.Predict(row[0], CancellationToken.None).GetAwaiter().GetResult();
            engine.Example(row[0],""); engine.Apply(p);engine.SetCode(row[1]);
            var a = engine.Choices;
            int length=engine.Preedit.Split(new[]{' ', '\''}, StringSplitOptions.RemoveEmptyEntries).Length;
            var words=a.Where(c=>c.Index>=0 && c.Text.Length==length && c.Text.All(Prediction.Han)).Select(c=>c.Text).Take(18).ToArray();
            int best=0;
            long refine=0;
            if (words.Length>=2)
            {
                var q = model.Predict(row[0],CancellationToken.None,words).GetAwaiter().GetResult();
                best=q.Winner(a,length);
                if (best>0 && q.Score(a[best].Text)<.035)best=0;
                refine=q.Milliseconds;second.Add(refine);
            }
            times.Add(p.Milliseconds);
            n++;
            if (baseline == row[2]) hit++;
            if (a[0].Text == row[2]) quick++;
            if (baseline != row[2] && a[0].Text == row[2]) corrected++;
            if (baseline == row[2] && a[0].Text != row[2]) broken++;
            if (a[best].Text == row[2]) rank++;
            if (baseline != row[2] && a[best].Text == row[2]) improved++;
            if (baseline == row[2] && a[best].Text != row[2]) regressed++;
            if (a.Any(c => c.Text == row[2])) coverage++;
            Console.WriteLine($"{row[0]}\t{row[1]}\t{row[2]}\t{baseline}\t{a[0].Text}\t{a[best].Text}\t{p.Milliseconds}\t{refine}");
        }
        Console.WriteLine($"Context {set}: rime={hit}/{n} quick={quick} (+{corrected} -{broken}) withTab={rank}/{n} fixes={improved} regressions={regressed} coverage={coverage} warm_ms p50={Percentile(times,.5)} p95={Percentile(times,.95)} refine_ms p50={Percentile(second,.5)} p95={Percentile(second,.95)}");
    }

    // Replay the actual asynchronous predictor. No waiting for a model on
    // space. A separate snapshot measures what a brief pause would offer.
    private static void Replay(Rime rime,Options options,int period)
    {
        using var control=new Control();
        _=control.Handle;
        using var predictor=new Predictor();
        var engine=new Engine(rime,options,predictor);
        void Pump(int ms) {
            var clock=Stopwatch.StartNew();
            do {
                Application.DoEvents();
                if(ms-clock.ElapsedMilliseconds>2)Thread.Sleep(1);
            } while(clock.ElapsedMilliseconds<ms);
        }
        engine.Example("今天天气","");
        for(int i=0;i<120&&predictor.State=="待命";i++)Pump(100);
        if(!predictor.State.StartsWith("就绪"))throw new Exception("Model unavailable");
        int n=0,hits=0,offered=0,arrival=0,bySpace=0;
        bool ready=false;
        predictor.Changed+=()=>{if(predictor.State.StartsWith("就绪"))ready=true;};
        foreach(var row in Cases("homophones").Concat(Cases("context-extra"))){
            engine.Example(row[0],""); ready=false;
            foreach(char c in row[1]){
                Pump(period);engine.Handle(Key(c));
            }
            if(ready)arrival++;
            if(engine.Choices[0].Text==row[2])hits++;
            Pump(period);
            if(ready)bySpace++;
            Pump(145-period);
            engine.Refine();
            Pump(205);
            string pick=engine.Hint.Length>0?engine.Hint:engine.Choices[0].Text;
            if(pick==row[2])offered++;
            n++;
        }
        engine.Reset();
        Console.WriteLine($"Replay interval_ms={period} n={n} returned_at_last_key={arrival} by_space={bySpace} top1={hits} withTab_after_350ms={offered}");
    }

    [STAThread]
    private static int Main(string[] args)
    {
        try
        {
            Console.OutputEncoding = new UTF8Encoding(false);
            CultureInfo.CurrentCulture = CultureInfo.InvariantCulture;
            if(args.Contains("--require-model"))
                Check(SentenceModel.Shared!=null && SentenceModel.Shared.HasAssociations,
                    "missing embedded data/sentence.bin or data/association.bin");
            if(args.Contains("--require-chat"))
                Check(ChatPhrases.Shared.Count>0,"missing embedded data/chat.tsv");
            if(args.Contains("--require-idioms"))
                Check(Idioms.Shared.Count>0,"missing embedded data/idioms.tsv");
            if(SentenceModel.Shared!=null)
            {
                var scorer=new SentenceModel.Scorer(SentenceModel.Shared);
                const string sample="明天早上我们一起出发";
                double score=scorer.Score(sample);
                Check(!double.IsInfinity(score) && !double.IsNaN(score),"finite sentence score");
                for(int i=0;i<120;i++)scorer.Score("明天早上我们一起"+i);
                scorer.Clear();
                Check(scorer.Score(sample)==score,"sentence score survives a cache reset");
                var assoc=SentenceModel.Shared.Association(sample);
                Check(SentenceModel.Shared.Association("明天")==0,"ignore adjacent pairs");
                Console.WriteLine($"Embedded sentence model passed. Reference score={score:F6} association={assoc:F2}");
            }
            var options = new Options();
            using var rime = new Rime(Path.Combine(Path.GetTempPath(), "YuyanChecks"));
            var engine = new Engine(rime, options, null);
            PalaceChecks(args.Contains("--require-palace"));
            Popup(engine, options);
            if(args.Contains("--paint"))PaintTimings();
            Unit(engine, options);
            SemicolonChecks(rime);
            WordChecks(rime);
            PreferenceChecks(rime);
            RepeatChecks(rime);
            VoiceChecks(rime);
            MultiChecks(rime);
            VowelBoundaries(rime);
            if(ChatPhrases.Shared.Count>0)ChatChecks(rime);
            IdiomChecks(rime);
            options.Remember = false;
            Basic(engine,"typing");Basic(engine,"holdout");
            if(args.Contains("--external"))Basic(engine,"tatoeba");
            if(args.Contains("--extra"))Basic(engine,"tatoeba-extra");
            if(args.Contains("--release-sample"))Basic(engine,"tatoeba-release");
            if(args.Contains("--validation"))Basic(engine,"tatoeba-014");
            if(args.Contains("--long"))Basic(engine,"tatoeba-long");
            if(args.Contains("--long-check"))Basic(engine,"tatoeba-long-check");
            if (args.Contains("--fuzz")) Fuzz(engine);
            if (args.Contains("--model")) {ModelBench(engine,"homophones");ModelBench(engine,"context-extra");}
            if (args.Contains("--replay")) Replay(rime,options,60);
            return 0;
        }
        catch (Exception e) { Console.Error.WriteLine(e); return 1; }
    }
}
