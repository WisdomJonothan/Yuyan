package io.github.wisdomjonothan.yuyan;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure text operations on the visible voice draft. No editor or device access. */
final class VoiceText {
    private VoiceText() {}
    private static final String HAN="[\u3400-\u9fff]";
    private static volatile String[] sounds;

    // Each syllable shares a string. Polyphonic characters retain all their readings.
    static void load(InputStream readings){
        if(readings==null)return;
        String[] next=new String[0xa000-0x3400];
        try(BufferedReader r=new BufferedReader(new InputStreamReader(readings,StandardCharsets.UTF_8))){
            String line;
            while((line=r.readLine())!=null){
                int tab=line.indexOf('\t');
                if(tab<=0 || tab==line.length()-1)continue;
                String chars=line.substring(tab+1);
                for(int i=0;i<chars.length();i++){
                    int k=chars.charAt(i)-0x3400;
                    if(k>=0 && k<next.length)next[k]=next[k]==null?chars:next[k]+chars;
                }
            }
        }catch(IOException ignored){return;}
        sounds=next;
    }
    private static boolean similar(char a,char b){
        String[] table=sounds;
        int k=a-0x3400;
        return a==b || table!=null && k>=0 && k<table.length && table[k]!=null && table[k].indexOf(b)>=0;
    }

    static String compact(String raw){
        // Discard Vosk's Chinese token separators, not spaces within numbers or Latin phrases.
        return raw==null?"":raw.trim().replaceAll("("+HAN+")[ \\t　]+(?="+HAN+")","$1");
    }
    private static String plain(String text){
        return text.replaceFirst("[。，！？,.!?\\s]+\\z","");
    }
    private static String unquote(String text){
        return text.trim().replaceFirst("^[「“\"‘]","").replaceFirst("[」”\"’]\\z","").trim();
    }
    private static final String ITEM="(?:点|项|件事|步|条|个任务|个问题)(?![零一二三四五六七八九十百\\d])";
    private static final Pattern NUMBERED=Pattern.compile("第([一二三四五六七八九十])"+ITEM);
    private static final Pattern QUOTE=Pattern.compile("“[^”]*”|「[^」]*」|‘[^’]*’|\"[^\"]*\"");

    static String clean(String raw){
        String text=compact(raw);
        Matcher q=QUOTE.matcher(text);
        if(!q.find())return tidy(text);
        StringBuilder result=new StringBuilder();
        int start=0;
        do{
            result.append(tidy(text.substring(start,q.start()))).append(q.group());
            start=q.end();
        }while(q.find());
        return result.append(tidy(text.substring(start))).toString();
    }
    private static String tidy(String t){
        t=t.replaceAll("(^|[，。！？；\\r\\n]) *(?>(?:(?:嗯|呃|额嗯)[，、, ]*)+)(?=[\\u3400-\\u9fffA-Za-z0-9])","$1")
           .replaceAll("(^|[，。！？；\\r\\n])(?:就是说|那个|然后呢|怎么说呢|就是那个)[，, ]+(?=\\S)","$1")
           .replaceAll("(我们|我想|就是|然后|这个|那个|所以|因为|我)(?:[，, ]?\\1)+(?="+HAN+")","$1")
           .replaceAll("[，,] *(?:呃+|嗯+|就是说|怎么说呢)[，,] *","，");
        Matcher items=NUMBERED.matcher(t);
        boolean first=false;
        while(items.find()){
            if(items.group(1).equals("一"))first=true;
            if(first && items.group(1).equals("二")){
                t=t.replaceAll("(?<![\\r\\n])第[一二三四五六七八九十]"+ITEM,"\n$0").replaceFirst("^\n","");
                break;
            }
        }
        int at=t.indexOf("首先");
        if(at>=0 && t.indexOf("其次",at+2)>at)
            t=t.replaceAll("(?<![\\r\\n])(?:首先|其次|最后(?!一个|一天|一名|一次))","\n$0").replaceFirst("^\n","");
        return t;
    }

    private static final String POS="(第 *[一二三四五六七八九两1-9] *个|最后一个)?";
    private static final String TERM="([^，。！？；\\r\\n]{1,48}?)";
    private static final String CHANGE="(?:改成|改为|换成|替换成|替换为)";
    private static final String SPELL="("+HAN+")(?:字)?(?:是|事|用|写作|写成|就是)("+HAN+"{2,8})的("+HAN+")";
    private static final String SHAPE="("+HAN+")(?:字)?(?:是|事|用|改成|换成|写作)(弓长|立早|木子|双木|耳东|口天|三横一竖|言午|文刀)("+HAN+"?)";
    private static final String TIME="(?:周|星期)[一二三四五六日天]|[零一二三四五六七八九十两\\d]{1,3} *点半?|今天|明天|后天";
    private static final Pattern CLOCK=Pattern.compile("(?<![零一二三四五六七八九十两\\d])("+TIME+")[，, ]*(?:说错了|不对)[，, ]*(?:(?:应该是|是) *)?("+TIME+")([^，。！？\\r\\n]{0,40})\\z");
    private static final Pattern CORRECTION=Pattern.compile("(?:说错了|更正一下|改一下|纠正一下|不对)[，, ]*((?:请)?把.+?"+CHANGE+".+)\\z");
    private static final Pattern SPELLING=Pattern.compile("(?:把)?"+POS+SPELL+"\\z");
    private static final Pattern SURNAME=Pattern.compile("(?:把)?"+POS+SHAPE+"\\z");
    private static boolean quoted(String text,int at){
        Matcher q=QUOTE.matcher(text);
        while(q.find())if(q.start()<at && at<q.end())return true;
        return false;
    }

    // Dictation is not command mode. Only a trailing spelling cue or a spoken
    // self-correction can remove part of the utterance, and only on success.
    static String dictate(String raw){
        String original=clean(raw), t=plain(original);
        if(t.isEmpty() || t.length()>5000)return original;
        String suffix=original.substring(t.length());
        Matcher m=SPELLING.matcher(t);
        if(!m.find()){m=SURNAME.matcher(t);if(!m.find())m=null;}
        if(m!=null && m.start()>0){
            String body=t.substring(0,m.start()).replaceFirst("[，, ]+\\z","");
            String result=edit(body,m.group());
            return result==null?original:result+suffix;
        }
        m=CLOCK.matcher(t);
        if(m.find() && !quoted(t,m.start()) && m.group(1).contains("点")==m.group(2).contains("点") &&
                !m.group(3).contains("不对") && !m.group(3).contains("说错了"))
            return t.substring(0,m.start())+m.group(2)+m.group(3)+suffix;
        m=CORRECTION.matcher(t);
        if(m.find() && m.start()>0 && !quoted(t,m.start())){
            String body=t.substring(0,m.start()).replaceFirst("[，, ]+\\z","");
            String result=edit(body,m.group(1));
            if(result!=null)return result+suffix;
        }
        return original;
    }

    private static String shape(String word){
        switch(word){
            case "弓长":return "张"; case "立早":return "章"; case "木子":return "李";
            case "双木":return "林"; case "耳东":return "陈"; case "口天":return "吴";
            case "三横一竖":return "王"; case "言午":return "许"; case "文刀":return "刘";
            case "女字旁的她":case "女字旁的他":return "她";
            case "单人旁的她":case "单人旁的他":return "他";
            case "宝盖头的他":case "宝盖头的她":case "宝盖头的它":return "它";
            default:return null;
        }
    }
    private static String insertion(String raw){
        switch(raw.trim().replaceFirst("^(?:一个|个)","")){
            case "逗号":return "，"; case "句号":return "。"; case "问号":return "？";
            case "感叹号":case "叹号":return "！"; case "顿号":return "、"; case "冒号":return "：";
            case "分号":return "；"; case "省略号":return "……"; case "换行":return "\n";
            default:return unquote(raw);
        }
    }
    private static String spelled(String example,char last){
        if(example.indexOf(last)>=0)return String.valueOf(last);
        char found=0;
        for(int i=0;i<example.length();i++){
            char ch=example.charAt(i);
            if(!similar(ch,last))continue;
            if(found!=0 && found!=ch)return null;
            found=ch;
        }
        return found==0?null:String.valueOf(found);
    }
    private static int locate(String draft,String old,String position,boolean sound){
        if(position!=null)position=position.replace(" ","");
        int n=position==null || position.equals("最后一个")?0:
                "一二三四五六七八九".indexOf(position.charAt(1))+1;
        if(position!=null && position.startsWith("第") && n==0)
            n=position.charAt(1)=='两'?2:position.charAt(1)-'0';
        boolean matchSound=sound && draft.indexOf(old)<0;
        int found=-1,count=0;
        for(int i=0;i<=draft.length()-old.length();i++){
            if(matchSound?!similar(draft.charAt(i),old.charAt(0)):!draft.startsWith(old,i))continue;
            if(++count==n)return i;
            if(count>1 && position==null)return -1;
            found=i;
            i+=old.length()-1;
        }
        return n==0?found:-1;
    }
    private static Matcher match(String regex,String text){
        return Pattern.compile(regex).matcher(text);
    }
    private static final String END="(?:末尾|最后|结尾|句尾)";
    private static final String DELETE="(?:删除|删掉|去掉)";
    static String edit(String draft,String command){
        if(draft==null || draft.isEmpty() || draft.length()>5000 || command==null || command.length()>320)return null;
        String cmd=plain(compact(command)).replaceFirst("^(?:请帮我|帮我|请)","");
        if(cmd.isEmpty() || cmd.length()>160)return null;
        String end=draft.replaceFirst("\\s+\\z","");
        int len=end.length();
        if(len==0)return null;
        char last=end.charAt(len-1);
        boolean repeated=len>1 && "。！？!?.…".indexOf(last)>=0 && "。！？!?.…".indexOf(end.charAt(len-2))>=0;
        if(cmd.matches(DELETE+"(?:"+END+"|最后一个)的?句号|"+END+"(?:不要|去掉|删掉)句号")){
            if(len<2 || repeated || last!='。' && last!='.')return null;
            return draft.substring(0,len-1)+draft.substring(len);
        }
        Matcher m=match("(?:把)?"+END+"(?:的?句号)?(?:改为|改成|换成|加上|加|补上)(?:一个|个)?(问号|感叹号|叹号|句号|省略号)",cmd);
        if(m.matches()){
            if(repeated || last=='…')return null;
            String result=draft.substring(0,len-("。！？!?.".indexOf(last)>=0?1:0))+insertion(m.group(1))+draft.substring(len);
            return result.equals(draft)?null:result;
        }
        if(cmd.equals("整理成列表") || cmd.equals("分条列出")){
            StringBuilder b=new StringBuilder();
            int count=0;
            for(String piece:draft.split("[。；！？\\r\\n]+")){
                if(piece.trim().isEmpty())continue;
                if(count>0)b.append('\n');
                b.append(++count).append(". ").append(piece.trim());
            }
            return count>=2?b.toString():null;
        }
        m=match("(开头|结尾|最后|句首|句尾)(?:加上|补上|加)(.+)",cmd);
        if(m.matches()){
            String add=insertion(m.group(2));
            if(add.isEmpty())return null;
            return m.group(1).matches("开头|句首")?add+draft:draft+add;
        }
        cmd=cmd.replaceFirst("^不是([^，,。！？\\r\\n]{1,24}?)[，, ]*(?:而是|是)(.+)\\z","把$1改成$2");
        String where,old,replacement;
        boolean sound=false,delete=false;
        if((m=SPELLING.matcher(cmd)).matches()){
            where=m.group(1);old=m.group(2);
            char cue=m.group(4).charAt(0);
            if(!similar(old.charAt(0),cue))return null;
            replacement=spelled(m.group(3),cue);
            sound=true;
        }else if((m=SURNAME.matcher(cmd)).matches()){
            where=m.group(1);old=m.group(2);replacement=shape(m.group(3));
            if(!similar(old.charAt(0),replacement.charAt(0)) ||
                    !m.group(4).isEmpty() && !similar(m.group(4).charAt(0),replacement.charAt(0)))return null;
            sound=true;
        }else if((m=match("(?:把)?"+POS+TERM+CHANGE+"(.+)",cmd)).matches()){
            where=m.group(1);old=unquote(m.group(2));replacement=unquote(m.group(3));
            String chosen=shape(replacement);
            if(chosen!=null)replacement=chosen;
            else if(old.length()==1 && replacement.matches(HAN+"{2,8}的"+HAN))
                replacement=spelled(replacement.substring(0,replacement.length()-2),replacement.charAt(replacement.length()-1));
        }else if((m=match("(?:给|把)"+POS+TERM+"(?:加上|加|家)(双引号|引号|书名号|括号)",cmd)).matches()){
            where=m.group(1);old=unquote(m.group(2));
            String pair=m.group(3).equals("括号")?"（）":m.group(3).equals("书名号")?"《》":"“”";
            replacement=pair.charAt(0)+old+pair.charAt(1);
        }else if((m=match("在"+POS+TERM+"(前|后)(?:面|边)?(?:(?:加上|加|插入|补上)(.+)|(换行))",cmd)).matches()){
            where=m.group(1);old=unquote(m.group(2));
            String add=insertion(m.group(4)==null?m.group(5):m.group(4));
            replacement=m.group(3).equals("前")?add+old:old+add;
        }else if((m=match(DELETE+POS+TERM,cmd)).matches()){
            where=m.group(1);old=unquote(m.group(2));replacement="";delete=true;
            if(old.equals("上一句") || old.equals("最后一句")){
                Matcher sentence=match("[^。！？\\r\\n]+[。！？]*\\s*\\z",draft);
                return sentence.find()?draft.substring(0,sentence.start()):null;
            }
        }else return null;
        if(old.isEmpty() || replacement==null || !delete && replacement.isEmpty())return null;
        int at=locate(draft,old,where,sound);
        if(at<0)return null;
        String result=draft.substring(0,at)+replacement+draft.substring(at+old.length());
        return result.equals(draft)?null:result;
    }
}
