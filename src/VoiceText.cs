using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

namespace Yuyan;

// Edit the visible draft only. Never treat dictation as an instruction to another app.
internal static class VoiceText
{
    private static readonly Lazy<Dictionary<char,List<string>>> Sounds=new(Readings);
    private static Dictionary<char,List<string>> Readings()
    {
        var table=new Dictionary<char,List<string>>();
        using var stream=typeof(VoiceText).Assembly.GetManifestResourceStream("Yuyan.Readings.tsv");
        using var r=new StreamReader(stream,Encoding.UTF8);
        string line;
        while((line=r.ReadLine())!=null)
        {
            string[] row=line.Split('\t');
            if(row.Length!=2)continue;
            foreach(char c in row[1])
            {
                if(!table.TryGetValue(c,out var list))table[c]=list=new();
                list.Add(row[0]);
            }
        }
        return table;
    }

    private static bool Similar(char a,char b)=>a==b||
        Sounds.Value.TryGetValue(a,out var x)&&Sounds.Value.TryGetValue(b,out var y)&&x.Any(y.Contains);

    internal static bool OnlyPunctuation(string text,string candidate)
    {
        int at=0;
        foreach(char c in candidate)
        {
            if(at<text.Length && c==text[at]){at++;continue;}
            if("，。？！、；：\r\n".IndexOf(c)<0)return false;
            if(at>0 && at<text.Length && char.IsLetterOrDigit(text[at-1]) && char.IsLetterOrDigit(text[at]) &&
               !Prediction.Han(text[at-1]) && !Prediction.Han(text[at]))return false;
        }
        return at==text.Length && candidate.Length<=text.Length*2+2;
    }

    internal static string Clean(string text)
    {
        // Keep negations, estimates, quantities, false starts with different wording and quoted content.
        string t=text.Trim();
        t=Regex.Replace(t,@"(^|[，。！？；\r\n])[\t ]*(?>(?:(?:嗯|呃|额嗯)[，、, ]*)+)(?=[\u3400-\u9fffA-Za-z0-9])","$1");
        t=Regex.Replace(t,@"(^|[，。！？；\r\n])(?:就是说|那个|然后呢|怎么说呢|就是那个)[，, ]+(?=\S)","$1");
        t=Regex.Replace(t,@"(我们|我想|就是|然后|这个|那个|所以|因为|我)(?:[，, ]?\1)+(?=[\u3400-\u9fff])","$1");
        t=Regex.Replace(t,@"[，,]\s*(?:呃+|嗯+|就是说|怎么说呢)[，,]\s*","，");
        // Two ordered markers required. Do not split dates or rankings such as 第一天、第二天.
        const string item=@"第[一二三四五六七八九十](?:点|项|件事|步|条|个任务|个问题)(?![零一二三四五六七八九十百\d])";
        if(Regex.IsMatch(t,item.Replace("[一二三四五六七八九十]","一")) &&
           Regex.IsMatch(t,item.Replace("[一二三四五六七八九十]","二")))
            t=Regex.Replace(t,item,m=>"\r\n"+m.Value).Replace("\r\n\r\n","\r\n").Trim();
        if(t.Contains("首先") && t.Contains("其次") && t.IndexOf("首先",StringComparison.Ordinal)<t.IndexOf("其次",StringComparison.Ordinal))
            t=Regex.Replace(t,@"(?<![\r\n])(?:首先|其次|最后(?!一个|一天|一名|一次))",m=>"\r\n"+m.Value).Trim();
        return t;
    }

    private const string Explain=@"(?<old>[\u3400-\u9fff])(?:字)?(?:是|事|用|写作|写成|就是)(?<example>[\u3400-\u9fff]{2,8})的(?<new>[\u3400-\u9fff])";
    private const string Position=@"(?<where>第[一二三四五六七八九两1-9]个|最后一个)?";
    private const string Term=@"(?<old>[^，。！？；\r\n]{1,48}?)";
    private static string Plain(string s)=>s.Trim().TrimEnd('。','，','！','？','.',',').Trim();
    private static string Unquote(string s)=>s.Trim().Trim('「','」','“','”','"','‘','’').Trim();

    // Require an unambiguous trailing spelling cue or an explicit correction marker.
    internal static bool Split(string spoken,out string body,out string command)
    {
        body=spoken;command="";
        string text=Plain(spoken);
        var m=Regex.Match(text,Explain+@"\z",RegexOptions.RightToLeft);
        if(m.Success && m.Index>0)
        {
            string head=text.Substring(0,m.Index).TrimEnd('，',',',' ');
            char old=m.Groups["old"].Value[0],last=m.Groups["new"].Value[0];
            if(head.Length==0 || !Similar(old,last) || !head.Any(c=>Similar(c,old)) ||
               !m.Groups["example"].Value.Any(c=>Similar(c,last)))return false;
            body=head;command=m.Value;return true;
        }
        m=Regex.Match(text,@"(?<old>[\u3400-\u9fff])(?:是|事|用)(?<shape>弓长|立早|木子|双木|耳东|口天|三横一竖|言午|文刀)(?<last>[\u3400-\u9fff])\z");
        if(m.Success && m.Index>0)
        {
            string head=text.Substring(0,m.Index).TrimEnd('，',',',' ');
            if(head.Contains(m.Groups["old"].Value)&&Similar(m.Groups["old"].Value[0],m.Groups["last"].Value[0]))
            {body=head;command=m.Value;return true;}
        }
        m=Regex.Match(text,@"(?<old>(?:周|星期)[一二三四五六日天]|[零一二三四五六七八九十两\d]{1,3}点半?|今天|明天|后天)[，, ]*(?:说错了|不对)[，, ]*(?:应该是|是)?(?<new>(?:周|星期)[一二三四五六日天]|[零一二三四五六七八九十两\d]{1,3}点半?|今天|明天|后天)(?<tail>[^，。！？\r\n]{0,40})\z");
        if(m.Success)
        {
            string a=m.Groups["old"].Value,b=m.Groups["new"].Value;
            if(a.Contains("点")==b.Contains("点") && !m.Groups["tail"].Value.Contains("不对") &&
                (m.Index==0 || !"一二三四五六七八九十零0123456789".Contains(text[m.Index-1])))
            {
                body=text.Substring(0,m.Index)+a+m.Groups["tail"].Value;
                command="把"+a+"改成"+b;
                return true;
            }
        }
        m=Regex.Match(text,@"(?:说错了|更正一下|改一下|纠正一下|不对)[，, ]*(?<cmd>(?:请)?把.+?(?:改成|换成|改为|替换成).+)\z");
        if(!m.Success||m.Index==0)return false;
        body=text.Substring(0,m.Index).TrimEnd('，',',',' ');command=m.Groups["cmd"].Value;
        return true;
    }

    private static readonly Dictionary<string,string> Shapes=new() {
        ["弓长"]="张",["立早"]="章",["木子"]="李",["双木"]="林",["耳东"]="陈",
        ["口天"]="吴",["三横一竖"]="王",["言午"]="许",["文刀"]="刘",
        ["女字旁的她"]="她",["女字旁的他"]="她",["单人旁的她"]="他",["单人旁的他"]="他",
        ["宝盖头的他"]="它",["宝盖头的她"]="它",["宝盖头的它"]="它"
    };

    private static readonly Dictionary<string,string> Marks=new() {
        ["逗号"]="，",["句号"]="。",["问号"]="？",["感叹号"]="！",["叹号"]="！",
        ["顿号"]="、",["冒号"]="：",["分号"]="；",["省略号"]="……",["换行"]="\r\n"
    };
    private static string Insertion(string raw)
    {
        string name=Regex.Replace(raw.Trim(),@"^(?:一个|个)","");
        return Marks.TryGetValue(name,out var mark)?mark:Unquote(raw);
    }
    internal static bool TrailingPeriod(string text)
    {
        var end=text.TrimEnd();
        return end.Length>1 && "。.".Contains(end[end.Length-1]) &&
            !"。.…！？!?".Contains(end[end.Length-2]);
    }

    internal static bool Edit(string text,string instruction,int start,int length,out string result,out string message)
    {
        result=text;message="未找到明确的改法。试试「把三点改成四点」。";
        string cmd=Plain(instruction);
        if(cmd.Length==0||cmd.Length>160||text.Length>5000)return false;
        cmd=Regex.Replace(cmd,@"^(?:请帮我|帮我|请)","");
        if(Regex.IsMatch(cmd,@"^(?:(?:删掉|删除|去掉)(?:末尾|最后|结尾|句尾|最后一个)(?:的)?句号|(?:末尾|最后|结尾|句尾)(?:不要|去掉|删掉)句号)\z"))
        {
            if(!TrailingPeriod(text)){message="草稿末尾没有单个句号，已保留原文。";return false;}
            result=text.Remove(text.TrimEnd().Length-1,1);
            message="已去掉末尾句号。";return true;
        }
        var ending=Regex.Match(cmd,@"^(?:把)?(?:末尾|最后|结尾|句尾)(?:的?句号)?(?:改为|改成|换成|加上|加|补上)(?:一个|个)?(?<mark>问号|感叹号|叹号|句号|省略号)\z");
        if(ending.Success)
        {
            int at=text.TrimEnd().Length;
            if(at==0)return false;
            string mark=Marks[ending.Groups["mark"].Value];
            int width="。！？!?".Contains(text[at-1])||TrailingPeriod(text)?1:0;
            if(Regex.IsMatch(text.TrimEnd(),@"(?:[。！？!?.]{2,}|…+)\z"))
            {message="结尾已有连续标点，请手动确认。";return false;}
            result=text.Remove(at-width,width).Insert(at-width,mark);
            message="已调整末尾标点。";return true;
        }
        cmd=Regex.Replace(cmd,@"^不是([^，,。！？\r\n]{1,24}?)[，, ]*(?:而是|是)(.+)\z","把$1改成$2");
        bool selection=start>=0 && length>0 && start<=text.Length-length;
        string selected=selection?text.Substring(start,length):"";
        string old="",replacement="",where="";
        bool sound=false,after=false,before=false,allowEmpty=false;
        var m=Regex.Match(cmd,@"^(?:把)?"+Position+Explain+@"\z");
        if(m.Success)
        {
            old=m.Groups["old"].Value;where=m.Groups["where"].Value;
            string example=m.Groups["example"].Value;
            char last=m.Groups["new"].Value[0];
            // The recognizer may output the same spelling twice. Use the example word as evidence.
            var same=example.Where(c=>Similar(c,last)).Distinct().ToArray();
            if(example.Contains(last))replacement=last.ToString();
            else if(same.Length==1)replacement=same[0].ToString();
            else {message="例词里没找到唯一对应的字，请直接指定要换成的字。";return false;}
            sound=true;
        }
        else if((m=Regex.Match(cmd,@"^(?:把)?"+Position+@"(?<old>[\u3400-\u9fff])(?:字)?(?:是|事|用|改成|换成|写作)(?<shape>弓长|立早|木子|双木|耳东|口天|三横一竖|言午|文刀)(?<last>[\u3400-\u9fff]?)\z")).Success)
        {
            old=m.Groups["old"].Value;where=m.Groups["where"].Value;
            replacement=Shapes[m.Groups["shape"].Value];
            string end=m.Groups["last"].Value;
            if((end.Length>0 && !Similar(end[0],replacement[0])) || !Similar(old[0],replacement[0]))return false;
            sound=true;
        }
        else if((m=Regex.Match(cmd,@"^(?:把)?"+Position+Term+@"(?:改成|改为|换成|替换成|替换为)(?<new>.+)\z")).Success)
        {
            old=Unquote(m.Groups["old"].Value);where=m.Groups["where"].Value;
            replacement=Unquote(m.Groups["new"].Value);
            if(old.Length==1 && replacement.Length>=4 && replacement[replacement.Length-2]=='的')
            {
                string detail=old+"是"+replacement;
                if(Regex.IsMatch(detail,@"^"+Explain+@"\z") && !Shapes.ContainsKey(replacement))
                    return Edit(text,where+detail,start,length,out result,out message);
            }
            if(Shapes.TryGetValue(replacement,out var chosen))replacement=chosen;
            if(old=="选中部分"||old=="选中的字"||old=="这里"){if(!selection)return false;old=selected;}
        }
        // Vosk can transcribe 加 as 家. Restrict that reading to a named
        // pair of marks in an explicit command with an exact draft target.
        else if((m=Regex.Match(cmd,@"^(?:给|把)"+Position+Term+@"(?:加上|加|家)(?<pair>双引号|引号|书名号|括号)\z")).Success)
        {
            old=Unquote(m.Groups["old"].Value);where=m.Groups["where"].Value;
            if(old=="选中部分"||old=="选中的字"){if(!selection)return false;old=selected;}
            string pair=m.Groups["pair"].Value switch {"括号"=>"（）","书名号"=>"《》",_=>"“”"};
            replacement=pair[0]+old+pair[1];
        }
        else if((m=Regex.Match(cmd,@"^在"+Position+Term+@"(?<dir>前|后)(?:面|边)?(?:(?:加上|加|插入|补上)(?<new>.+)|(?<new>换行))\z")).Success)
        {
            old=Unquote(m.Groups["old"].Value);where=m.Groups["where"].Value;
            before=m.Groups["dir"].Value=="前";after=!before;replacement=Insertion(m.Groups["new"].Value);
        }
        else if((m=Regex.Match(cmd,@"^(?<dir>开头|结尾|最后|句首|句尾)(?:加上|补上|加)(?<new>.+)\z")).Success)
        {
            bool first=m.Groups["dir"].Value=="开头"||m.Groups["dir"].Value=="句首";
            string extra=Insertion(m.Groups["new"].Value);
            if(extra.Length==0)return false;
            result=first?extra+text:text+extra;message="已添加，请核对。";return true;
        }
        else if((m=Regex.Match(cmd,@"^(?:删除|删掉|去掉)"+Position+Term+@"\z")).Success)
        {
            old=Unquote(m.Groups["old"].Value);where=m.Groups["where"].Value;
            if(old=="上一句"||old=="最后一句")
            {
                var last=Regex.Match(text,@"[^。！？\r\n]+[。！？]*\s*\z");
                if(!last.Success)return false;
                old=last.Value;where="最后一个";
            }
            allowEmpty=true;
        }
        else if(selection && (cmd.StartsWith("改成")||cmd.StartsWith("换成")))
        {old=selected;replacement=Unquote(cmd.Substring(2));}
        else if(cmd=="整理成列表"||cmd=="分条列出")
        {
            var parts=Regex.Split(text,@"[。；！？\r\n]+").Select(x=>x.Trim()).Where(x=>x.Length>0).ToArray();
            if(parts.Length<2){message="请先用句号或分号分开不同事项。";return false;}
            result=string.Join("\r\n",parts.Select((part,i)=>(i+1)+". "+part));
            message="已按句分条，请核对。";return true;
        }
        else return false;
        if(old.Length==0||(!allowEmpty && replacement.Length==0))return false;
        var hits=new List<int>();
        for(int at=0;(at=text.IndexOf(old,at,StringComparison.Ordinal))>=0;at+=old.Length)hits.Add(at);
        if(hits.Count==0 && sound)
            for(int i=0;i<text.Length;i++)if(Similar(text[i],old[0]))hits.Add(i);
        if(hits.Count==0){message="草稿中没找到「"+old+"」，已保留原文。";return false;}
        int n=-1;
        if(where=="最后一个")n=hits.Count-1;
        else if(where.Length>0)
        {
            char c=where[1];
            n=c=='两'?1:char.IsDigit(c)?c-'1':"一二三四五六七八九".IndexOf(c);
        }
        else if(hits.Count==1)n=0;
        else if(selection)n=hits.FindIndex(i=>i==start&&length==old.Length);
        if(n<0||n>=hits.Count){message="有 "+hits.Count+" 处可修改。请选中目标或说「把第二个…改成…」。";return false;}
        int index=hits[n];
        if(before||after){index+=after?old.Length:0;old="";}
        else old=text.Substring(index,old.Length);
        if(old==replacement){message="目标和原文相同，请核对识别文字或手动改字。";return false;}
        result=text.Remove(index,old.Length).Insert(index,replacement);
        message=allowEmpty?"已删去「"+old+"」。":before||after?"已在指定位置插入。":"「"+old+"」 → 「"+replacement+"」";
        return true;
    }
}
