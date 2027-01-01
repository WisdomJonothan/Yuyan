using System;
using System.Collections.Generic;
using System.Linq;

namespace Yuyan;

internal sealed partial class Engine
{
    // The presentation thread only receives numbered hits. Decode in the
    // auxiliary Rime session, leaving the live composition and raw keys intact.
    internal const int EditPickBase=200;
    private string[] units=Array.Empty<string>();
    private int editAt;
    private sealed class Snapshot
    {
        internal List<Choice> Choices;
        internal string Hint,Source;
        internal bool HasMore;
        internal int Start;
        internal string Selected;
    }
    private Snapshot edit;
    private readonly List<Snapshot> history=new();
    internal int EditCount=>history.Count;
    internal bool Editing => edit!=null;
    internal string EditingHead=>edit?.Choices[0].Text;
    internal bool CanCorrect => !Editing && Composing && !Partial && !isTool && !settings.Double &&
        Page==0 && Highlight==0 && units.Length>=3 && units.Length<=24 &&
        Choices.Count>0 && Choices[0].Text.Length==units.Length && Choices[0].Text.All(Prediction.Han) &&
        Source!="短语" && Raw.Replace("'","")==string.Concat(units);
    internal string[] Syllables => CanCorrect && Cursor==Raw.Length ? units : null;
    internal string EditTitle
    {
        get
        {
            string sentence=Display(edit.Choices[0].Text);
            int start=Math.Max(0,editAt-4), stop=Math.Min(sentence.Length,editAt+5);
            return (start>0?"…":"")+sentence.Substring(start,editAt-start)+"【"+sentence[editAt]+"】"+
                sentence.Substring(editAt+1,stop-editAt-1)+(stop<sentence.Length?"…":"")+"  "+units[editAt];
        }
    }

    private void ClearCorrection()
    {
        edit=null;
        history.Clear();
        units=Array.Empty<string>();
    }
    private int UnitAtCursor()
    {
        if (Cursor==Raw.Length)return 0;
        int p=Raw.Substring(0,Cursor).Replace("'","").Length;
        for (int i=0;i<units.Length;i++) if ((p-=units[i].Length)<0)return i;
        return units.Length-1;
    }
    private bool StartCorrection(int at)
    {
        if (!CanCorrect || at<0 || at>=units.Length)return false;
        edit=new Snapshot { Choices=Choices, Hint=Hint, Source=Source, HasMore=HasMore };
        EditAt(at);
        return true;
    }
    private void EditAt(int at)
    {
        editAt=at; Page=Highlight=0; Source="改字"; Hint="";
        string text=edit.Choices[0].Text;
        // Prefer single characters if the next two already form a word.
        // Otherwise interleave singles and two-syllable alternatives.
        // Never offer an entry that crosses the right edge or repeats the text.
        string[] Words(int length) => at+length>units.Length ? Array.Empty<string>() :
            rime.Suffix(string.Join("'",units,at,length),24).Select(c=>c.Text)
                .Where(w=>w.Length==length && w.All(Prediction.Han) &&
                    string.CompareOrdinal(text,at,w,0,length)!=0)
                .Distinct().ToArray();
        var single=Words(1); var pair=Words(2);
        Choices=new();
        int first=at+3<=units.Length && lexicon.Known(text.Substring(at+1,2)) ?
            Math.Min(single.Length,PageSize) : 0;
        for(int i=0;i<first;i++)Choices.Add(new Choice(single[i],Choice.Sentence));
        for (int i=0;i<Math.Max(single.Length,pair.Length);i++)
        {
            if (i+first<single.Length)Choices.Add(new Choice(single[i+first],Choice.Sentence));
            if (i<pair.Length)Choices.Add(new Choice(pair[i],Choice.Sentence));
        }
        // The user has explicitly located an error. Score the same choices
        // in that sentence and keep a prior for the original lookup rank.
        Choices=Choices.Select((choice,index)=>new {choice,
            score=Collocations.Shared.Score(text.Remove(at,choice.Text.Length).Insert(at,choice.Text))-.9*index})
            .OrderByDescending(x=>x.score).Select(x=>x.choice).ToList();
        if(!Private && settings.Sentence && settings.Scheme==0 && history.Count==0 && text.Length>=4)
            Combine(text,at);
        HasMore=Choices.Count>PageSize;
    }

    // After the user points to one error, compose a small number of
    // whole-sentence choices with a second, disjoint correction. They
    // are previews and need the same explicit confirmation as other edits.
    private void Combine(string head,int at)
    {
        var seen=new HashSet<string>(edit.Choices.Select(c=>c.Text));
        var pairs=new List<(string Text,double Score)>();
        for(int j=1;j<Math.Min(20,edit.Choices.Count);j++)
        {
            var donor=edit.Choices[j];
            if(donor.Index!=Choice.Variant && donor.Index!=Choice.Preferred)continue;
            string text=donor.Text;
            if(text.Length!=head.Length || text[at]!=head[at])continue;
            int first=0,last=text.Length-1;
            while(first<text.Length && head[first]==text[first])first++;
            if(first==text.Length)continue;
            while(head[last]==text[last])last--;
            if(last-first>1 || first<=at && last>=at)continue;
            for(int i=0;i<Math.Min(5,Choices.Count);i++)
            {
                string change=Choices[i].Text;
                if(first>=at && first<at+change.Length || !SentenceRecall.Matches(units,at,change))continue;
                string result=text.Remove(at,change.Length).Insert(at,change);
                if(!seen.Add(result))continue;
                double score=Collocations.Shared.Score(result)-.9*i-.2*j;
                pairs.Add((result,score));
            }
        }
        int slot=PageSize-1;
        foreach(var pair in pairs.OrderByDescending(x=>x.Score).Take(3))
        {
            Choices.Insert(Math.Min(slot,Choices.Count),new Choice(pair.Text,Choice.CombinedEdit));
            slot+=PageSize;
        }
    }
    private void Restore(Snapshot snapshot)
    {
        Choices=snapshot.Choices; Source=snapshot.Source; Hint=snapshot.Hint;
        HasMore=snapshot.HasMore; Page=Highlight=0;
        edit=null;
    }
    private void CancelCorrection()=>Restore(edit);
    private void ReplaceAt(Choice item)
    {
        string word=item.Text;
        bool combined=item.Index==Choice.CombinedEdit;
        string sentence=combined ? word : edit.Choices[0].Text.Remove(editAt,word.Length).Insert(editAt,word);
        edit.Start=editAt;
        // Never infer a personal word from an automatic full sentence.
        if(!combined && word.Length==2)edit.Selected=word;
        if(history.Count==24)history.RemoveAt(0);
        history.Add(edit);
        CancelCorrection();
        Choices=Choices.Where(c=>c.Text!=sentence && c.Index!=Choice.Variant && c.Index!=Choice.Preferred).ToList();
        Choices.Insert(0,new Choice(sentence,Choice.Sentence));
        Source="已改"; Hint=""; HasMore=Choices.Count>PageSize;
    }
    private bool UndoCorrection()
    {
        if (history.Count==0)return false;
        int last=history.Count-1;
        Restore(history[last]);history.RemoveAt(last);
        return true;
    }

    private void ConfirmCorrections(string final)
    {
        var seen=settings.RepeatChoice ? new HashSet<string>() : null;
        foreach(var step in history)
        {
            if(step.Selected==null || string.CompareOrdinal(final,step.Start,step.Selected,0,2)!=0 ||
                !SentenceRecall.Matches(units,step.Start,step.Selected))continue;
            string code=string.Join("",units,step.Start,2);
            if(seen!=null && (!seen.Add(code) || !AcceptPreference(code,step.Selected)))continue;
            RememberForSentences(code,step.Selected);
            if(settings.Learn)learned.Remember("0/"+code,step.Selected);
        }
    }
}
