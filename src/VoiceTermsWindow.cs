using System;
using System.Drawing;
using System.Windows.Forms;

namespace Yuyan;

internal sealed class VoiceTermsWindow:Form
{
    private readonly VoiceTerms terms;
    private readonly ListView list;
    private readonly TextBox heard,written,context;
    private readonly Label status;
    internal bool Changed {get; private set;}

    internal VoiceTermsWindow(VoiceTerms terms,VoiceTerms.Entry proposed,float scale)
    {
        this.terms=terms;
        Text="语燕 · 语音词典";BackColor=Style.Paper;StartPosition=FormStartPosition.CenterParent;
        AutoScaleMode=AutoScaleMode.None;FormBorderStyle=FormBorderStyle.FixedDialog;
        MinimizeBox=MaximizeBox=ShowInTaskbar=false;
        int S(int n)=>(int)Math.Round(n*scale);
        ClientSize=new Size(S(590),S(458));
        T Add<T>(T item,int x,int y,int w,int h) where T:Control
        {
            item.Bounds=new Rectangle(S(x),S(y),S(w),S(h));Controls.Add(item);return item;
        }
        Label Caption(string text,int x,int y,int w,int h,int size=14,bool bold=false)=>
            Add(new Label{Text=text,UseMnemonic=false,ForeColor=bold?Style.Ink:Style.Quiet,
                Font=Style.Font(size*scale,bold),TextAlign=ContentAlignment.MiddleLeft},x,y,w,h);
        TextBox Field(string name,int x,int width,int length)
        {
            Caption(name,x,83,width,24);
            return Add(new TextBox{AccessibleName=name,MaxLength=length,Font=Style.Font(16*scale),
                ForeColor=Style.Ink,BorderStyle=BorderStyle.FixedSingle},x,112,width,32);
        }
        ActionButton Button(string name,int x,int y,int w,Action action,bool primary=false)
        {
            var button=Add(new ActionButton(name,primary){Font=Style.Font(14*scale,primary)},x,y,w,36);
            button.Click+=(_,_)=>action();return button;
        }
        Caption("语音词典",24,13,240,35,22,true);
        Caption("只替换新听写的文字。给「小明 → 晓明」加上条件「项目」，日常聊天就能保留小明。",24,48,547,26,13);
        heard=Field("听成",24,147,32);
        written=Field("写作",183,153,64);
        context=Field("同句含有（可选）",348,127,24);
        Button("保存",487,106,79,SaveTerm,true).Enabled=!terms.Failed;
        status=Caption("",24,146,542,47,13);status.ForeColor=Style.Teal;
        list=Add(new ListView{AccessibleName="已保存的语音词条",View=View.Details,FullRowSelect=true,
            MultiSelect=false,HideSelection=false,HeaderStyle=ColumnHeaderStyle.Nonclickable,
            Font=Style.Font(14*scale),ForeColor=Style.Ink,BorderStyle=BorderStyle.FixedSingle},24,199,542,187);
        list.Columns.Add("听成",S(156));list.Columns.Add("写作",S(192));list.Columns.Add("同句含有",S(160));
        list.SelectedIndexChanged+=(_,_)=>{
            if(list.SelectedItems.Count==1)Fill((VoiceTerms.Entry)list.SelectedItems[0].Tag);
        };
        Button("移除选中",24,402,105,Remove);
        Button("新增",140,402,80,ResetFields);
        CancelButton=Button("关闭",472,402,94,Close);
        RefreshList();Fill(proposed);
        status.Text=terms.Failed?"未能读取语音词典。已保留原文件，当前无法保存。":
            proposed!=null?"已从上次改字中提取，请核对后点保存。相同原词和条件会更新原有写法。":
            "点击词条可修改。相同原词和条件会更新原有写法。仅保存在本机。";
    }
    private void Fill(VoiceTerms.Entry entry)
    {
        heard.Text=entry?.Heard??"";written.Text=entry?.Written??"";context.Text=entry?.Context??"";
    }
    private void ResetFields(){list.SelectedItems.Clear();Fill(null);heard.Focus();}
    private void RefreshList()
    {
        list.BeginUpdate();list.Items.Clear();
        foreach(var e in terms.Items)list.Items.Add(new ListViewItem(new[]{e.Heard,e.Written,
            e.Context.Length>0?e.Context:"不限"}){Tag=e});
        list.EndUpdate();
    }
    private void SaveTerm()
    {
        var selected=list.SelectedItems.Count==1?(VoiceTerms.Entry)list.SelectedItems[0].Tag:null;
        if(terms.Save(new VoiceTerms.Entry(heard.Text,written.Text,context.Text),out string message,selected))
        {Changed=true;RefreshList();ResetFields();}
        status.Text=message;
    }
    private void Remove()
    {
        if(list.SelectedItems.Count==0){status.Text="请先选中要移除的词条。";return;}
        if(!terms.Remove((VoiceTerms.Entry)list.SelectedItems[0].Tag)){status.Text="未能移除，原词条保留。";return;}
        Changed=true;RefreshList();ResetFields();status.Text="已移除选中的词条。";
    }
}
