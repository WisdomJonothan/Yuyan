package io.github.wisdomjonothan.yuyan;

import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

/** Original v0.1.3 / v0.1.4 work terms, learning and surname demonstrations. */
public final class TouchReplay extends ReplayKeyboard {
    private void edit(String label){tap(label,false,false);edits++;}
    private void pick(String target){
        measure();
        boolean expand=find(keyboard,target,false,true,false)==null;
        if(expand){tap("⌄",false,false);open++;}
        tap(target,false,expand);picks++;
    }
    private void record(String name,String target){
        assertEquals(name,target,ime.output.toString());
        System.out.printf(Locale.ROOT,"REPLAY %s %d %s keys=%d expand=%d edit=%d pick=%d taps=%d reveal=%d%n",
                legacy?"old":"new",nine?9:26,name,keys,open,edits,picks,keys+open+edits+picks,reveal);
    }
    private void phrase(String text,String spelling){
        begin();spell(spelling);pick(text);record(text,text);
    }
    @Test public void replay()throws Exception{
        for(boolean layout:new boolean[]{false,true}){
            nine=layout;restart();
            // Use the known shortcut in either build when available. There
            // is no speculative failed initials attempt in the old build.
            phrase("项目管理","xmgl");
            phrase("需求评审",legacy?"xuqiupingshen":"xqps");
            phrase("电气原理图",legacy?"dianqiyuanlitu":"dqylt");
            phrase("我们等会见","womendenghuijian");
            begin();spell("gongshi");pick("共事");record("首次共事","共事");
            restart();
            begin();spell("gongshi");pick("共事");record("重开共事","共事");
            // Fictional name, both builds start from the same complete code.
            // The old build selects the prefix and keeps the unconsumed keys.
            begin();spell("zhengmingjintianqugongsi");
            if(legacy){
                if(nine)edit("zheng");
                pick("郑");pick("明今天去公司");
            }else{
                edit(nine?"纠音":"改字");
                if(nine)edit("证");
                edit("郑");edit("完成");
                assertEquals("",ime.output.toString());pick("郑明今天去公司");
            }
            record("局部改姓","郑明今天去公司");
        }
    }
}