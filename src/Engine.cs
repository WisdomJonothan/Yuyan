using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Windows.Forms;

namespace Yuyan;

internal readonly struct Result
{
    internal readonly bool Eaten;
    internal readonly string Text;
    internal Result(bool eat, string text = "") { Eaten = eat; Text = text; }
}

internal sealed partial class Engine
{
    private readonly Rime rime;
    private readonly Options settings;
    private readonly Predictor predictor;
    private readonly Dictionary<string, string> memory = new();
    private readonly PersonalWords learned;
    private readonly SentenceRecall recall=new();
    internal int LearnedCount => learned.Count;
    internal bool LearningError => learned.Error;
    internal const int PageSize = 5;
    internal const int MaxCode = 64;
    internal string Raw { get; private set; } = "";
    internal string Preedit { get; private set; } = "";
    internal string Context { get; private set; } = "";
    internal int Cursor { get; private set; }
    internal int Page { get; private set; }
    internal int Highlight { get; private set; }
    internal List<Choice> Choices { get; private set; } = new();
    private string firstHint = "", idiomHint = "";
    internal string Hint
    {
        get => Page==0 && (Cursor==Raw.Length || firstHint!=idiomHint) ? firstHint : "";
        private set => firstHint=value;
    }
    internal string Source { get; private set; } = "";
    internal bool HasMore { get; private set; }
    internal bool Composing => Raw.Length != 0;
    private bool CanPredict => settings.Model && !Private && Context.Length>=2;
    private bool UseIdioms => !Private && settings.Scheme==0 && settings.Completion &&
                              settings.Sentence && Idioms.Shared.Count!=0;
    // The TSF client must send reset notifications even for a short local
    // prefix. Keeping this bit set never authorizes a model request.
    internal bool CanSuggest => CanPredict || (Context.Length>0 && UseIdioms);
    internal bool Private { get; private set; }
    internal bool Partial { get; private set; }
    internal bool Ascii { get; private set; }
    internal event Action Refresh;
    private bool leftQuote = true, leftSingle = true;
    private Prediction prediction;
    private readonly Lexicon lexicon = Lexicon.Instance;
    private bool isTool, special;
    internal bool Calculator => !settings.Double && Raw.StartsWith("v", StringComparison.Ordinal);
    internal string Display(string text) => settings.Traditional ? Lexicon.Traditional(text) : text;
    private int version;
    private int syllables;
    private List<Choice> otherOrder;
    private string otherSource;
    internal bool OriginalOrder { get; private set; }
    internal bool CanSwitchOrder => otherOrder!=null && Page==0 && !Editing && Source!="已改";
    private static readonly Result Taken = new(true);
    private static readonly Result Passed = new(false);

    internal Engine(Rime rime, Options options, Predictor predictor, string personalFile=null)
    {
        this.rime = rime;
        settings = options;
        this.predictor = predictor;
        _=Collocations.Shared;
        _=Terms.Shared;
        _=ChatPhrases.Shared;
        _=Idioms.Shared;
        learned=new PersonalWords(personalFile);
        learned.Enable(settings.Learn);
        rime.Use(settings.Schema);
    }

    internal void Reload()
    {
        ClearMemory();
        learned.Enable(settings.Learn && !Private);
        rime.Use(settings.Schema);
    }

    internal void SetPrivate(bool value)
    {
        ClearVoice();
        if (value)learned.Enable(false);
        Private = value;
        ClearMemory();
        if (!value)learned.Enable(settings.Learn);
    }

    internal void FlushLearned() { if (!Private)learned.Flush(); }
    internal bool ClearLearned()
    {
        if (Private)return false;
        ClearMemory();
        return learned.Clear();
    }

    internal void ClearMemory() { memory.Clear(); selectedWords.Clear(); pendingChoices.Clear(); Reset(); }
    internal void DismissHint() => Hint = "";
    internal void Reset()
    {
        ClearCode();
        ForgetContext();
        leftQuote = leftSingle = true;
    }

    internal void ForgetContext()
    {
        version++;
        Context = "";
        prediction = null;
        Hint = "";
        predictor?.Reset();
    }

    internal void ClearCode()
    {
        otherOrder=null; OriginalOrder=false;
        recall.Clear();
        ClearCorrection();
        Raw = Preedit = Hint = idiomHint = Source = "";
        Choices = new List<Choice>();
        Page = Cursor = Highlight = syllables = 0;
        HasMore = Partial = isTool = special = false;
        rime.Clear();
    }

    private string Shortcut()
    {
        if (!Private && settings.Phrases.TryGetValue(Raw, out var phrase)) return phrase;
        return Raw switch {
            "orq" => DateTime.Now.ToString("yyyy年M月d日", CultureInfo.InvariantCulture),
            "osj" => DateTime.Now.ToString("HH:mm", CultureInfo.InvariantCulture),
            "oxq" => DateTime.Now.ToString("dddd", CultureInfo.GetCultureInfo("zh-CN")),
            _ => ""
        };
    }

    private void Build()
    {
        otherOrder=null; OriginalOrder=false;
        ClearCorrection();
        Hint = idiomHint = Source = "";
        Page = Highlight = 0;
        Preedit = rime.Preedit();
        if (Preedit.Length == 0) Preedit = Raw;
        string[] parts = Preedit.Split(new[] { ' ', '\'' }, StringSplitOptions.RemoveEmptyEntries);
        units=parts;
        syllables = parts.Length;
        // An unfinished consonant cannot yet be used for sentence expansion.
        // Leave later native pages for MovePage to fetch on demand.
        bool complete=syllables>=3 && parts.All(s=>(s.Length>=2 || s is "a" or "e" or "o") &&
            "aeiouvngr".Contains(s[s.Length-1]));
        int limit = CanPredict || settings.Sentence && complete ? 24 : 8;
        bool components = !settings.Double && Raw.StartsWith("u",StringComparison.Ordinal);
        isTool = components || Calculator;
        if (isTool)
        {
            Preedit = Raw;
            Source = components ? "拆字" : "换算";
            var values = components ? lexicon.Components(Raw.Substring(1)) : Tools.Convert(Raw.Substring(1));
            Choices = values.Select(s=>new Choice(s,-1)).ToList();
        }
        else Choices = rime.List(limit);
        if (!Partial && !isTool)
        {
            string quick = Shortcut();
            if (quick.Length != 0)
            {
                Choices.RemoveAll(c => c.Text == quick);
                Choices.Insert(0, new Choice(quick, -1));
                Source = "短语";
            }
            else
            {
                int index = 0;
                if (!Private && settings.Pins.TryGetValue(PinCode,out var pinned))
                {
                    index=Choices.FindIndex(x=>x.Text==pinned);
                    if(index<0){Choices.Insert(0,new Choice(pinned,-1));index=0;}
                    Source="置顶";
                }
                else if (!Private && settings.Remember && memory.TryGetValue(Raw, out var picked))
                {
                    index = Choices.FindIndex(x => x.Text == picked);
                    // A complete selection from a later page may be outside
                    // the initial lookup. Keep the per-keystroke budget fixed.
                    if (index < 0) { Choices.Insert(0,new Choice(picked,-1)); index=0; }
                    Source = "常用";
                }
                else if (!Private && settings.Learn && learned.Find(PinCode) is string personal)
                {
                    index=Choices.FindIndex(x=>x.Text==personal);
                    if (index<0){Choices.Insert(0,new Choice(personal,-1));index=0;}
                    Source="个人";
                }
                if (Source=="" && settings.Domains && !settings.Double)
                    Source=Terms.Shared.Apply(settings,Raw,parts,Choices);
                if (Source == "" && settings.ContextRank && CanPredict)
                {
                    index = prediction?.Winner(Choices, syllables) ?? 0;
                    if (index==0) index = lexicon.Join(Context,Choices,syllables);
                    if (index > 0) Source = "语境";
                }
                if (index > 0)
                {
                    var best = Choices[index];
                    Choices.RemoveAt(index);
                    Choices.Insert(0, best);
                }
                if (Source=="" && settings.Sentence && !Private && settings.Scheme==0 &&
                    Cursor==Raw.Length && Choices.Count>0 && parts.Length>=4 && parts.Length<=24 &&
                    complete && Choices[0].Text.Length==parts.Length && Choices[0].Text.All(Prediction.Han))
                {
                    if(parts.Length<=16)SentenceEnd(parts);
                    var expanded=recall.Expand(parts,Choices,Source=="");
                    if(expanded!=null)
                    {
                        otherOrder=Choices;otherSource=Source;Choices=expanded;
                        if(Choices[0]!=otherOrder[0])Source="整句";
                    }
                    SplitEnding(parts);
                }
                if(!Private && settings.Sentence && settings.Scheme==0 && Cursor==Raw.Length &&
                   Source is "" or "整句" or "语境" && parts.Length>=3 && parts.Length<=24 &&
                   (settings.Pins.Count>0 || selectedWords.Count>0 || learned.Count>0))
                    ApplyPreferredWords(parts);
            }
            var extras = new List<string>();
            if (settings.English && Raw.Length>=2) extras.AddRange(lexicon.English(Raw).Take(2));
            if (settings.Emoji) extras.AddRange(lexicon.Symbols(Raw));
            int insert = Math.Min(Choices.Count, 2);
            foreach (string extra in extras.Distinct())
                if (!Choices.Any(c=>c.Text==extra))
                {
                    var item=new Choice(extra,-1);
                    if(otherOrder!=null)otherOrder.Insert(Math.Min(insert,otherOrder.Count),item);
                    Choices.Insert(Math.Min(insert++,Choices.Count),item);
                }
        }
        if(!Private && !Partial && !isTool && Cursor==Raw.Length && settings.Scheme==0 &&
           settings.Completion && settings.Sentence && Source is "" or "整句" or "语境")
        {
            if(UseIdioms)Hint=idiomHint=Idioms.Shared.Suggest(Context,Raw);
            if(Hint=="")Hint=ChatPhrases.Shared.Suggest(Raw,parts,Choices);
            if(Hint=="" && !complete)Hint=RepairSpelling(parts);
        }
        if(!Partial && Raw=="oyy" && VoiceReady)Hint=VoiceLabel;
        HasMore = Choices.Count > PageSize;
    }

    // A Rime suffix may cover the right number of characters but stop
    // before a vowel. Resolve that boundary after ranking so the new
    // spelling can never change what pressing space would have committed.
    private void SplitEnding(string[] parts)
    {
        int n=parts.Length-1;
        string last=parts[n];
        if(!Raw.EndsWith(last,StringComparison.Ordinal))return;
        for(int i=1;i<last.Length;i++)
        {
            if(!"aeo".Contains(last[i]))continue;
            string left=last.Substring(0,i),right=last.Substring(i);
            if(!SentenceRecall.FullSyllable(left) || !SentenceRecall.FullSyllable(right))continue;
            string pair=rime.Suffix(left+"'"+right,1).FirstOrDefault()?.Text;
            if(pair?.Length!=2 ||
               !SentenceRecall.Matches(left,pair[0]) || !SentenceRecall.Matches(right,pair[1]))continue;
            bool known=lexicon.Known(pair);
            string prefix=known ? Choices.FirstOrDefault(c=>c.Index>=0 && c.Text.Length==n &&
                SentenceRecall.Matches(parts,0,c.Text))?.Text ?? Choices[0].Text.Substring(0,n) : null;
            string whole=known ? prefix+pair : null;
            void Complete(List<Choice> list)
            {
                for(int j=1;j<list.Count;j++)
                {
                    var c=list[j];
                    if(c.Index!=Choice.Sentence || c.Text.Length!=parts.Length ||
                       SentenceRecall.Matches(last,c.Text[n]) ||
                       !SentenceRecall.Matches(left,c.Text[n]))continue;
                    string result=whole ?? (right.Length==1 ? c.Text+pair[1] : null);
                    if(result!=null && !list.Any(x=>x.Text==result))list[j]=new Choice(result,Choice.Sentence);
                    else list.RemoveAt(j--);
                }
            }
            Complete(Choices);
            if(otherOrder!=null)Complete(otherOrder);
            if(whole!=null && !Choices.Any(c=>c.Text==whole))
                Choices.Insert(Math.Min(2*PageSize-1,Choices.Count),new Choice(whole,Choice.Variant));
            if(known || right.Length==1)return;
        }
    }

    // The native decoder often returns one complete sentence followed by
    // partial selections. Re-decode only the last two syllables in a separate
    // session. No lookups accumulate across words, edits or private sessions.
    private void SentenceEnd(string[] parts)
    {
        int n=parts.Length;
        string original=Choices[0].Text;
        if ((Choices.Count>1 && Choices[1].Text.Length==n) ||
            lexicon.Known(original.Substring(n-4)) || lexicon.Known(original.Substring(n-3))) return;
        var endings=rime.Suffix(parts[n-2]+"'"+parts[n-1],8);
        string better=lexicon.PreferEnding(original,parts,endings);
        int added=0;
        void Offer(string word,bool promote)
        {
            if (word.Length!=n || !word.All(Prediction.Han))return;
            int existing=Choices.FindIndex(c=>c.Text==word);
            if (existing==0 || (existing>0 && !promote))return;
            if (existing>0) Choices.RemoveAt(existing);
            Choices.Insert(promote ? 0 : Math.Min(3+added,Choices.Count),new Choice(word,Choice.Sentence));
            if(promote)Source="整句";
            added++;
        }
        if (better.Length!=0) Offer(better,true);
        // A trailing question or suggestion can consume the last character
        // of a perfectly good word. Only re-decode that word, preserving
        // every earlier character and leaving the native choice available.
        if (better.Length==0 && original[n-2]!=original[n-1] &&
            (parts[n-1]=="ma" && "码马妈嘛骂".Contains(original[n-1]) ||
             parts[n-1]=="ba" && original[n-1]=='把'))
        {
            string word=rime.Suffix(parts[n-3]+"'"+parts[n-2],1).FirstOrDefault()?.Text;
            if (word?.Length==2 && lexicon.Known(word))
            {
                string candidate=original.Substring(0,n-3)+word+(parts[n-1]=="ma" ? "吗" : "吧");
                double gain=Collocations.Shared.Score(candidate)-Collocations.Shared.Score(original);
                if (gain>0)Offer(candidate,gain>=1.5 || word==original.Substring(n-3,2));
            }
        }
        // Keep the top partial selections reachable; fill at most two slots.
        if ("的了吧吗呢啦呀啊着过".Contains(original[n-1]) ||
            Choices.Take(PageSize).Count(c=>c.Text.Length==n)>=3)return;
        foreach (var c in endings)
        {
            if (added>=2)break;
            if (c.Text.Length==2 && lexicon.Known(c.Text))
                Offer(original.Substring(0,n-2)+c.Text,false);
        }
    }

    // Paging must not rerank a previously displayed candidate. A prediction
    // arriving after the last key can only appear as a first-page Tab hint.
    private void MovePage(int page)
    {
        if (!isTool && !Editing && page>Page && Choices.Count <= (page+1)*PageSize)
        {
            var seen = new HashSet<int>(Choices.Select(c=>c.Index));
            var local = new HashSet<string>(Choices.Where(c=>c.Index<0).Select(c=>c.Text));
            foreach (var c in rime.List((page+2)*PageSize+1))
                if (!seen.Contains(c.Index) && !local.Contains(c.Text)) Choices.Add(c);
        }
        Page = page;
        Highlight = 0;
        HasMore = Choices.Count > (Page + 1) * PageSize;
    }

    internal void SetCode(string value)
    {
        Raw = value;
        Cursor = value.Length;
        Rebuild();
    }

    private void Rebuild()
    {
        Partial = false;
        special = !settings.Double && (Raw.StartsWith("u",StringComparison.Ordinal) || Calculator);
        if (special) rime.Clear(); else rime.Set(Raw);
        if (!Composing) ClearCode(); else Build();
    }

    // Results arriving in the middle of a page may offer Tab, never reorder a
    // number the user is about to press.
    internal void Apply(Prediction p)
    {
        if (!CanPredict || p.Prefix != Context) return;
        prediction = p;
        if (!Composing && settings.Completion && p.Tail.Length > 0 && p.Score(p.Tail) >= .12 &&
            p.Milliseconds < 3500) Hint = p.Tail;
        else if (Composing && settings.ContextRank && !Partial && Source.Length == 0 && firstHint=="")
        {
            int index = p.Winner(Choices, syllables);
            if (index > 0) Hint = Choices[index].Text;
        }
        Refresh?.Invoke();
    }

    // Triggered by an idle timer, never from the keystroke transaction.
    // A second session looks up the last syllables without disturbing a
    // partial selection on the user's main Rime session.
    internal void Refine()
    {
        if (predictor==null || !settings.Model || Private || !Composing || Partial || isTool || Editing ||
            Page!=0 || Highlight!=0 || Cursor!=Raw.Length || Choices.Count==0 || Hint!="" ||
            Source!="" && Source!="整句" && Source!="语境" || Choices[0].Text.Length!=syllables) return;
        string baseline=Choices[0].Text, code=Raw;
        if (!baseline.All(Prediction.Han)) return;
        int epoch=version;
        string prefix=Context, head="";
        var options=Choices;
        int length=syllables;
        bool HasOptions() => options.Count(c=>c.Index>=0 && c.Text.Length==length && c.Text.All(Prediction.Han))>=2;
        if (!(settings.ContextRank && CanPredict && HasOptions()))
        {
            if (!settings.Sentence || syllables<3) return;
            var parts=Preedit.Split(new[] {' ', '\''},StringSplitOptions.RemoveEmptyEntries);
            // Keep the original syllable boundaries. The model may choose a
            // homophone, but cannot add, remove or change a syllable.
            for(length=Math.Min(2,syllables-2);length>0;length--)
            {
                head=baseline.Substring(0,baseline.Length-length);
                prefix=Prediction.Append(Context,head);
                string suffix=string.Join("'",parts.Skip(parts.Length-length));
                options=rime.Suffix(suffix,24).Where(c=>c.Text.Length==length).ToList();
                int current=options.FindIndex(c=>c.Text==baseline.Substring(head.Length));
                if (current<0 || !HasOptions()) continue;
                var keep=options[current]; options.RemoveAt(current); options.Insert(0,keep);
                break;
            }
            if (length<=0 || prefix.Length<2) return;
        }
        var words=options.Where(c=>c.Index>=0 && c.Text.Length==length && c.Text.All(Prediction.Han))
            .Select(c=>c.Text).Take(18).ToArray();
        if(words.Length<2)return;
        predictor.Request(prefix,1,p=>{
            if(epoch!=version || code!=Raw || !Composing || Partial || Editing || Page!=0 || Highlight!=0 ||
                Choices.Count==0 || Choices[0].Text!=baseline || Private)return;
            int index=p.Winner(options,length);
            if(index>0 && p.Score(options[index].Text)>=.035)
            {
                string alternative=head+options[index].Text;
                if(alternative!=baseline && alternative.Length==baseline.Length) Hint=alternative;
                Refresh?.Invoke();
            }
        },words);
    }

    private Result Finish(string value)
    {
        ClearCode();
        string prior = Context;
        ForgetContext();
        if (settings.Model && !Private && (settings.ContextRank || settings.Completion))
        {
            Context = Prediction.Append(prior, value);
            if (CanPredict)
            {
                int epoch = version;
                predictor?.Request(Context, 60, p => { if (epoch == version) Apply(p); });
            }
        }
        else if(UseIdioms)Context=Idioms.Shared.Retain(prior,value);
        return new Result(true, Display(value));
    }

    internal void Example(string prefix, string code)
    {
        Reset();
        if (prefix.Length > 0) Finish(prefix);
        SetCode(code);
    }

    private Result Choose(int position, string punctuation = "",bool deliberate=false)
    {
        int i = Page * PageSize + position;
        if (i < 0 || i >= Choices.Count) return Taken;
        var item = Choices[i];
        if (Editing) { ReplaceAt(item); return Taken; }
        string value = item.Index < 0 ? item.Text : rime.Select(item.Index);
        if (value.Length == 0)
        {
            Partial = true;
            Build();
            if (punctuation.Length == 0) return Taken;
            // When punctuation follows a selected word, also convert the rest.
            if (Choices.Count > 0) value = rime.Select(Choices[0].Index);
            if (value.Length == 0) return Taken;
        }
        bool accept=!settings.RepeatChoice || (!Private && deliberate && !Partial && i>0 && item.Index!=-1 &&
            AcceptPreference(Raw,value));
        if (accept && !Private && settings.Learn && deliberate && !Partial && i>0 && item.Index!=-1 &&
            value.Length==syllables && value.Length<=4)learned.Remember(PinCode,value);
        if (!Private && deliberate && !Partial && settings.Scheme==0)
        {
            if(accept && i>0 && item.Index!=-1 && value.Length==syllables && value.Length>=2 &&
               value.Length<=4 && value.All(Prediction.Han))
                RememberForSentences(Raw,value);
            if(i==0 && Source=="已改")ConfirmCorrections(value);
        }
        if (accept && !Private && settings.Remember && !Partial && item.Index!=-1 &&
            i > 0 && Raw.Length >= 2 && Raw.Length <= 24 && value.Length <= 8)
        {
            if (memory.Count >= 128) memory.Clear();
            memory[Raw] = value;
        }
        return Finish(value + punctuation);
    }

    private string PinCode=>settings.Scheme+"/"+Raw;
    internal bool TogglePin(int position)
    {
        int i=Page*PageSize+position;
        if(Private || Partial || Editing || isTool || !Composing || Raw.Length>24 || Shortcut().Length!=0 ||
            position<0 || position>=PageSize || i>=Choices.Count)return false;
        var c=Choices[i];
        if(settings.Pins.TryGetValue(PinCode,out var prior) && c.Text==prior)
            settings.Pins.Remove(PinCode);
        else
        {
            if((c.Index==-1 && !(i==0 && Source is "常用" or "个人")) || c.Text.Length!=syllables || !c.Text.All(Prediction.Han) ||
                (prior==null && settings.Pins.Count>=500))return false;
            settings.Pins[PinCode]=c.Text;
        }
        memory.Remove(Raw);
        pendingChoices.Remove(PinCode);
        Build();
        return true;
    }
    internal Result Click(int position) => position == -1 ? Tab() :
        position>=EditPickBase ? (StartCorrection(position-EditPickBase) ? Taken : Passed) :
        (position >= 0 && position < PageSize ? Choose(position,deliberate:true) : Passed);

    private const string VoiceLabel="送入语音草稿";
    private string voiceDraft="";
    private long voiceUntil;
    private bool VoiceReady=>!Private && voiceDraft.Length>0 && System.Diagnostics.Stopwatch.GetTimestamp()<voiceUntil;
    internal bool StageVoice(string text)
    {
        if(Private||string.IsNullOrWhiteSpace(text)||text.Length>256||text.IndexOf('\0')>=0)return false;
        voiceDraft=text;
        voiceUntil=System.Diagnostics.Stopwatch.GetTimestamp()+System.Diagnostics.Stopwatch.Frequency*120;
        return true;
    }
    internal void ClearVoice(){voiceDraft="";voiceUntil=0;}
    internal void ExpireVoice()
    {
        if(voiceDraft.Length==0||VoiceReady)return;
        ClearVoice();
        if(Raw=="oyy" && firstHint==VoiceLabel){DismissHint();Refresh?.Invoke();}
    }

    private Result Tab()
    {
        if(Raw=="oyy" && Hint==VoiceLabel)
        {
            string value=VoiceReady?voiceDraft:"";
            ClearVoice();Reset();
            return new Result(true,value);
        }
        if (Hint.Length == 0) { Reset(); return Passed; }
        if (Hint==idiomHint)return Finish(Hint);
        if (Composing)
        {
            int idx = Choices.FindIndex(c => c.Text == Hint);
            if (idx >= 0) return Choose(idx - Page * PageSize);
        }
        return Finish(Hint);
    }

    private string Punctuation(Keys key, bool shift)
    {
        if (!settings.ChinesePunctuation) return "";
        switch (key)
        {
            case Keys.Oemcomma: return shift ? "《" : "，";
            case Keys.OemPeriod: return shift ? "》" : "。";
            case Keys.OemQuestion: return shift ? "？" : "、";
            case Keys.OemSemicolon: return shift ? "：" : "；";
            case Keys.OemOpenBrackets: return shift ? "「" : "【";
            case Keys.OemCloseBrackets: return shift ? "」" : "】";
            case Keys.OemQuotes:
                if (shift) { leftQuote = !leftQuote; return leftQuote ? "”" : "“"; }
                leftSingle = !leftSingle; return leftSingle ? "’" : "‘";
            case Keys.D1 when shift: return "！";
            case Keys.D9 when shift: return "（";
            case Keys.D0 when shift: return "）";
            case Keys.D6 when shift: return "……";
            case Keys.OemMinus when shift: return "——";
            default: return "";
        }
    }

    // TSF has already accepted each plain letter within this composition.
    // Skip transient intermediate conversions if several arrived together.
    internal Result Extend(string letters)
    {
        if(!Composing || Partial || Ascii || string.IsNullOrEmpty(letters))return Passed;
        int count=Math.Min(MaxCode-Raw.Length,letters.Length);
        if(count==0)return Taken;
        Raw=Raw.Insert(Cursor,letters.Substring(0,count));
        Cursor+=count;
        Rebuild();
        return Taken;
    }

    internal Result Handle(Keys key, bool shift = false)
    {
        if (key == Keys.ShiftKey)
        {
            string text = Raw;
            Reset();
            Ascii = !Ascii;
            return new Result(true, text);
        }
        if (Ascii) return Passed;
        if (Editing)
        {
            if (key==Keys.Space && Choices.Count==0)return Taken;
            if (key is Keys.Back or Keys.Escape or Keys.Tab) { CancelCorrection(); return Taken; }
            if (key is Keys.Left or Keys.Right or Keys.Home or Keys.End)
            {
                int at=key switch {Keys.Home=>0, Keys.End=>units.Length-1,
                    Keys.Left=>editAt-1, _=>editAt+1};
                EditAt(Math.Max(0,Math.Min(at,units.Length-1)));
                return Taken;
            }
        }
        if (key == Keys.Tab && !shift) return Tab();
        if (key == Keys.Escape)
        {
            bool consumed = Composing || Hint.Length > 0;
            Reset();
            return new Result(consumed);
        }
        if (Calculator)
        {
            char ch=key switch {
                Keys.Oemplus => '+', Keys.Add => '+', Keys.OemMinus or Keys.Subtract => '-',
                Keys.OemPeriod or Keys.Decimal => '.', Keys.OemQuestion or Keys.Divide => '/',
                Keys.Multiply => '*', Keys.D8 when shift => '*', Keys.D9 when shift => '(',
                Keys.D0 when shift => ')', Keys.D5 when shift => '%',
                >= Keys.D0 and <= Keys.D9 => (char)('0'+key-Keys.D0),
                >= Keys.NumPad0 and <= Keys.NumPad9 => (char)('0'+key-Keys.NumPad0),
                _ => '\0'
            };
            if (ch!='\0')
            {
                if (Raw.Length<MaxCode) { Raw = Raw.Insert(Cursor++,ch.ToString()); Rebuild(); }
                return Taken;
            }
        }
        if (!shift && ((key >= Keys.A && key <= Keys.Z) || (key == Keys.OemQuotes && Composing)
            || (key==Keys.OemSemicolon && Composing && settings.Double)))
        {
            if (Raw.Length >= MaxCode) return Taken;
            char ch = key == Keys.OemQuotes ? '\'' : key==Keys.OemSemicolon ? ';' : (char)('a' + (int)key - (int)Keys.A);
            if (ch == '\'' && (Cursor <= 0 || Raw[Cursor - 1] == '\'')) return Taken;
            Raw = Raw.Insert(Cursor++, ch.ToString());
            if (Partial && Cursor == Raw.Length && rime.Key(ch))
            {
                string commit = rime.TakeCommit();
                if (commit.Length > 0) return Finish(commit);
                Build();
            }
            else Rebuild();
            return Taken;
        }
        if (Composing && !shift)
        {
            int current = Page * PageSize + Highlight;
            if (key==Keys.OemSemicolon && settings.SemicolonSecond && !settings.Double &&
                !isTool && !Editing && EditCount==0 && Choices.Count>Page*PageSize+1)
                key=Keys.D2;
            if (key >= Keys.D1 && key <= Keys.D5) return Choose((int)key - (int)Keys.D1,deliberate:true);
            if (key >= Keys.NumPad1 && key <= Keys.NumPad5) return Choose((int)key - (int)Keys.NumPad1,deliberate:true);
            switch (key)
            {
                case Keys.Space: return Choices.Count == 0 ? Finish(Raw) : Choose(Highlight,deliberate:true);
                case Keys.Return: return Finish(Raw);
                case Keys.Back:
                    if (UndoCorrection()) return Taken;
                    if (Partial) { Rebuild(); return Taken; }
                    if (Cursor > 0) { Raw = Raw.Remove(--Cursor, 1); Rebuild(); }
                    return Taken;
                case Keys.Delete:
                    if (Cursor < Raw.Length) { Raw = Raw.Remove(Cursor, 1); Rebuild(); }
                    return Taken;
                case Keys.Left: Cursor = Math.Max(0, Cursor - 1); return Taken;
                case Keys.Right: Cursor = Math.Min(Raw.Length, Cursor + 1); return Taken;
                case Keys.Home: Cursor = 0; return Taken;
                case Keys.End: Cursor = Raw.Length; return Taken;
                case Keys.PageDown: case Keys.Oemplus:
                    if (HasMore) MovePage(Page + 1);
                    return Taken;
                case Keys.PageUp: case Keys.OemMinus:
                    if (Page > 0) MovePage(Page - 1);
                    else if (CanSwitchOrder)
                    {
                        (Choices,otherOrder)=(otherOrder,Choices);
                        (Source,otherSource)=(otherSource,Source);
                        OriginalOrder=!OriginalOrder;
                        Hint="";
                        Highlight=0;
                        HasMore=Choices.Count>PageSize;
                    }
                    return Taken;
                case Keys.Up:
                    if (Highlight > 0) Highlight--;
                    else if (Page > 0) { MovePage(Page - 1); Highlight = PageSize - 1; }
                    else if (CanCorrect) StartCorrection(UnitAtCursor());
                    return Taken;
                case Keys.Down:
                    if (Highlight == PageSize - 1 && HasMore) MovePage(Page + 1);
                    else if (current + 1 < Choices.Count) Highlight++;
                    return Taken;
            }
        }
        string punct = Punctuation(key, shift);
        if (punct.Length > 0)
        {
            if (Editing) CancelCorrection();
            if (Composing && Choices.Count > 0) return Choose(Highlight, punct);
            return Finish(Raw + punct);
        }
        Reset();
        return Passed;
    }
}
