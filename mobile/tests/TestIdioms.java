package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Offline checks for matching policy, independent of dictionary frequency. */
public final class TestIdioms {
    private static int checks;
    private static void check(String actual,String expected){
        checks++;
        if(!actual.equals(expected))throw new AssertionError("Expected "+expected+", got "+actual);
    }
    public static void main(String[] args)throws Exception{
        String rows="画龙点睛\thua'long'dian'jing\n"
                +"画龙点睛\thua'long'dian'jing\n"
                +"点睛之笔\tdian'jing'zhi'bi\n"
                +"龙点头\tlong'dian'tou\n"
                +"一石二鸟\tyi'shi'er'niao\n"
                +"一石二用\tyi'shi'er'yong\n"
                +"一心一意\tyi'xin'yi'yi\n"
                +"一心一德\tyi'xin'yi'de\n"
                +"一步登天\tyi'bu'deng'tian\n"
                +"一步到位\tyi'bu'dao'wei\n"
                +"知己知彼百战不殆\tzhi'ji'zhi'bi'bai'zhan'bu'dai\n"
                +"无效数据\twu'xiao\n"
                +"无效！\twu'xiao'ya\n"
                +"无效词\twu'xiao'1\n";
        IdiomHints hints=new IdiomHints(new ByteArrayInputStream(rows.getBytes(StandardCharsets.UTF_8)));
        check(hints.suffix("画",""),"");
        check(hints.suffix("画龙",""),"点睛");
        check(hints.suffix("这个例子画龙点",""),"睛");
        check(hints.suffix("画龙点","t"),"");
        check(hints.suffix("画龙点睛",""),"");
        check(hints.suffix("画龙","dianji"),"点睛");
        check(hints.suffix("画龙","dianjinga"),"");
        check(hints.suffix("画龙","dj"),"");
        check(hints.suffix("画龙","di'an"),"");
        check(hints.suffix("画，龙",""),"");
        check(hints.suffix("一石",""),"");
        check(hints.suffix("一石二","n"),"鸟");
        check(hints.suffix("一心","yi"),"");
        check(hints.suffix("一心","yiy"),"一意");
        check(hints.suffix("一步","d"),"");
        check(hints.suffix("一步","3"),"");
        check(hints.suffix("一步","33"),"登天");
        check(hints.suffix("一步","32"),"到位");
        check(hints.suffix("一步","35"),"");
        check(hints.suffix("知己",""),"");
        check(hints.suffix("知己","z"),"");
        check(hints.suffix("知己","zh"),"知彼百战不殆");
        check(hints.suffix("知己知彼",""),"百战不殆");
        check(hints.suffix("知己知彼",Decoder.digits("baizhan")),"百战不殆");
        check(hints.suffix("无效",""),"");
        if(args.length>0){
            IdiomHints shipped=new IdiomHints(new FileInputStream(args[0]));
            check(shipped.suffix("画龙","dianj"),"点睛");
            check(shipped.suffix("画龙",Decoder.digits("dianj")),"点睛");
            try(BufferedReader r=new BufferedReader(new InputStreamReader(new FileInputStream(args[0]),StandardCharsets.UTF_8))){
                String line;
                while((line=r.readLine())!=null){
                    String[] row=line.split("\t",-1);
                    if(row.length!=2)throw new AssertionError("Bad idiom row");
                    String text=row[0],prefix=text.substring(0,text.length()-1);
                    String last=row[1].substring(row[1].lastIndexOf('\'')+1);
                    for(String code:new String[]{"",last,Decoder.digits(last)}){
                        String result=shipped.suffix(prefix,code);
                        if(!result.isEmpty())check(prefix+result,text);
                    }
                }
            }
        }
        System.out.println(checks+" idiom checks passed");
    }
}
