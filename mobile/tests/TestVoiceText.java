package io.github.wisdomjonothan.yuyan;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** java -cp <classes> io.github.wisdomjonothan.yuyan.TestVoiceText out/data/readings.tsv */
public final class TestVoiceText {
    private static int count;
    private static void check(String input,String actual,String expected){
        count++;
        if(expected==null?actual!=null:!expected.equals(actual))
            throw new AssertionError(input+" expected ["+expected+"], got ["+actual+"]");
    }
    private static void edit(String draft,String cmd,String expected){
        check(cmd,VoiceText.edit(draft,cmd),expected);
    }
    private static void say(String raw,String expected){
        check(raw,VoiceText.dictate(raw),expected);
    }
    public static void main(String[] args)throws Exception{
        VoiceText.load(new InputStream(){public int read() throws IOException{throw new IOException();}});
        edit("通知小明","把小改成晓","通知晓明");
        say("通知 小明 小事 黄晓明 的 小","通知小明小事黄晓明的小");
        VoiceText.load(new FileInputStream(args[0]));
        say("通知 小明 小事 黄晓明 的 小","通知晓明");
        say("通知小明，小是黄晓明的晓","通知晓明");
        say("通知 章 老师，章 是 弓长 张。","通知张老师。");
        say("嗯，通知 小王 和 小明，第二个 小 是 黄晓明 的 晓","通知小王和晓明");
        say("明天下午三点，不对，是四点开会","明天下午四点开会");
        say("下午 3 点 不对 是 4 点开会","下午 4 点开会");
        say("他说“明天下午三点，不对，是四点开会”","他说“明天下午三点，不对，是四点开会”");
        say("周三 说错了 应该是 周四 见","周四见");
        say("我们 周三 见，更正一下 把 周三 改成 周四","我们周四见");
        say("通知小王和小明，小事黄晓明的小","通知小王和小明，小事黄晓明的小");
        say("通知小明把小改成晓","通知小明把小改成晓");
        say("三点不对周四开会","三点不对周四开会");
        say("他说这是漂亮的花","他说这是漂亮的花");
        say("嗯，呃，我们我们不取消，明天 3.15 元。","我们不取消，明天 3.15 元。");
        say("那个 项目 不能 延期，预算是 1000 元","那个项目不能延期，预算是 1000 元");
        say("保留 3.15 和 New York 的 空格","保留 3.15 和 New York 的空格");
        say("他说“嗯，呃，不，不去”","他说“嗯，呃，不，不去”");
        say("第一点通知第二点排班","第一点通知\n第二点排班");
        say("首先集合其次出发最后汇报","首先集合\n其次出发\n最后汇报");
        say("第一天和第二天不取消","第一天和第二天不取消");
        say("第一点五和第二点八","第一点五和第二点八");
        say("第二点先说第一点","第二点先说第一点");
        edit("通知小明","小事黄晓明的小","通知晓明");
        edit("周三见","不是周三，是周四","周四见");
        edit("通知小明","把小改成黄晓明的晓","通知晓明");
        edit("通知章先生","章是弓长张","通知张先生");
        edit("请联系张老师","张是立早章","请联系章老师");
        edit("他在路上","把他改成女字旁的她","她在路上");
        edit("小王和小明","把第二个小改成晓","小王和晓明");
        edit("小王和小明","把 第 2 个 小 改成 晓","小王和晓明");
        edit("小王和小明","把最后一个小换成晓","小王和晓明");
        edit("小王和小明","把第3个小改成晓",null);
        edit("小王和小明","小是黄晓明的晓",null);
        edit("小王和小明","把小改成晓",null);
        edit("周三三点开会","把三点改成四点","周三四点开会");
        edit("集合地点","在地点后面加上东门","集合地点东门");
        edit("按时开会","在开会前面加上到场","按时到场开会");
        edit("请收下","开头加上您好","您好请收下");
        edit("通知小明。另发消息。","删除最后一句","通知小明。");
        edit("知道了。周末见。\r\n","去掉末尾句号","知道了。周末见\r\n");
        edit("出了 3.15 版。","结尾改成问号","出了 3.15 版？");
        edit("你到了吗","最后加个问号","你到了吗？");
        edit("买苹果香蕉","在苹果后面加一个顿号","买苹果、香蕉");
        edit("地点东门","在地点后面加冒号","地点：东门");
        edit("上午开会下午出发","在下午前面换行","上午开会\n下午出发");
        edit("今天读三体","给三体加书名号","今天读《三体》");
        edit("今天读三体。","给三体家书名号","今天读《三体》。");
        edit("复核再复核","给第二个复核加引号","复核再“复核”");
        edit("等我五分钟","给五分钟加括号","等我（五分钟）");
        edit("通知小明。另发消息。","整理成列表","1. 通知小明\n2. 另发消息");
        edit("下午四点","把上午改成晚上",null);
        edit("三体和三体","给三体加书名号",null);
        edit("今天读三体。","给三体家一个作者",null);
        edit("下午四点","把下午改成下午",null);
        for(String text:new String[]{"价格 3.15","真的吗？","等等……","等等...","加油！","我说「好。」"})
            edit(text,"去掉末尾句号",null);
        System.out.println("VoiceText checks passed: "+count);
    }
}
