package io.github.wisdomjonothan.yuyan;

import android.widget.TextView;
import java.nio.file.*;
import java.util.List;
import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

/** Fixed everyday tasks, the same unabridged keystream on both versions.
 * Stop only when a fully readable, immediately tappable target appears.
 * Otherwise use exactly the DailyReplay path, including failures. */
public class ChatReplay extends DailyReplay {
    private void chat(String[] task){
        begin();changes=erase=slides=scrolls=0;
        String full=task[0],goal=task[1];
        String route="full";
        boolean done=false;
        for(int i=0;i<full.length();i++){
            spell(full.substring(i,i+1));measure();
            if(i+1==full.length())break;
            TextView direct=tile(goal),hint=desc(keyboard,"补全为 "+goal);
            if(direct!=null && readable(direct)){
                click(direct);route="early";
            }else if(hint!=null && readable(hint)){
                click(hint);route="hint";
            }else continue;
            picks++;done=true;break;
        }
        if(!done){
            try {done=finish(goal);}
            catch(AssertionError failure){
                // Long items can remain clipped after all scroll gestures.
                // Count this as an attempted, unfinished task, never a tap.
                if(!String.valueOf(failure.getMessage()).startsWith("not fully readable "))throw failure;
                route="clipped";
            }
        }
        assertEquals(goal,done?goal:"",ime.output.toString());
        if(done)assertNull("residual composition "+goal,desc(keyboard,"展开候选"));
        assertEquals("untracked scroll",0,reveal);
        System.out.printf(Locale.ROOT,
            "CHAT %s %d %s route=%s done=%d keys=%d open=%d edit=%d pick=%d taps=%d changes=%d scrolls=%d%n",
            legacy?"old":"new",nine?9:26,goal,route,done?1:0,keys,open,edits,picks,
            keys+open+edits+picks,changes,scrolls);
    }
    @Override @Test public void replay()throws Exception{
        String file=System.getenv("YUYAN_CHAT_TASKS");
        List<String> tasks=Files.readAllLines(Paths.get(file==null?"tests/chat-017.tsv":file));
        if(file==null)assertEquals(36,tasks.size());
        else assertFalse("empty test file",tasks.isEmpty());
        for(boolean layout:new boolean[]{false,true}){
            nine=layout;restart();
            for(String task:tasks){
                String[] fields=task.split("\t");
                assertEquals(2,fields.length);
                assertTrue(fields[0].matches("[a-z]{1,48}"));
                chat(fields);
            }
        }
    }
}
