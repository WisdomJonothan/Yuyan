package io.github.wisdomjonothan.yuyan;

import android.content.Context;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

/** Both builds start with opt-in learning and empty storage. Includes the
 * cost of teaching the two names. The old UI has no explicit range picker.
 * Taps use the same visibility checks and scroll step as DailyReplay. */
public final class PersonalReplay extends DailyReplay {
    private int teaching,linked;
    private final String[] tests={
        "teach zhengming 郑明",
        "once zhengmingjintianqugongsi 郑明今天去公司",
        "again zhengming 郑明",
        "restart zhengmingmingtianqugongsi 郑明明天去公司",
        "teach liming 李明",
        "again liming 李明",
        "both zhengmingheliming 郑明和李明",
        "repeat zhengminghezhengming 郑明和郑明",
        "single zhezhangpiaoshilimingde 这张票是李明的",
        "control jintianwanshanghuijiachifan 今天晚上回家吃饭",
        "private zhengmingjintianqugongsi 郑明今天去公司",
        "duplicate tashita 她是她",
        "duplicate tasongta 她送她",
        "multiple zhengmingheliming 郑明和李明",
        // Separate forced-edit drills, never mixed into the workflow total.
        "linked tashita 她是她",
        "linked zhengminghezhengming 郑明和郑明",
        "quick zhezhangpiaoshilimingde 这张票是李明的"
    };
    private boolean correct(String before,String goal,boolean teach,boolean quick){
        int wrong=common(before,goal);
        TextView shortcut=quick && wrong<before.length()?desc(keyboard,"改首选第"+(wrong+1)+"字 "+before.charAt(wrong)):null;
        TextView button=shortcut!=null?shortcut:tile(nine?"纠音":"改字");
        if(button==null)return false;
        click(button);edits++;
        String draft=before;
        for(int pass=0;!draft.equals(goal)&&pass<6;pass++){
            int i=common(draft,goal);
            if(i>=draft.length()||i>=goal.length())return false;
            TextView letter=desc(keyboard,"第"+(i+1)+"字 "+draft.charAt(i)+"，点按替换");
            if(letter==null)return false;
            if(pass>0 || (shortcut==null && (nine || i!=0))){click(letter);edits++;}
            TextView exact=desc(keyboard,"换后 "+goal);
            if(exact!=null){
                click(exact);edits++;changes++;draft=goal;
            }else{
                if(draft.length()!=goal.length())return false;
                TextView replacement=expanded(String.valueOf(goal.charAt(i)));
                if(replacement==null)return false;
                click(replacement);edits++;changes++;
                draft=draft.substring(0,i)+goal.charAt(i)+draft.substring(i+1);
            }
            if(!draft.equals(goal)){
                TextView link=expanded(goal);
                if(link!=null && String.valueOf(link.getContentDescription()).endsWith("预览 "+goal)){
                    click(link);edits++;changes++;linked++;draft=goal;
                }
            }
        }
        if(!draft.equals(goal))return false;
        if(teach && tile("记词")!=null){
            click(tile("记词"));teaching++;
            for(int i:new int[]{0,goal.length()-1}){
                click(desc(keyboard,"选词第"+(i+1)+"字 "+goal.charAt(i)));teaching++;
            }
            click(tile("记住这个词"));teaching++;
        }
        TextView send=tile("上屏");
        if(send==null)return false;
        click(send);picks++;
        return true;
    }
    private void attempt(String[] task)throws Exception{
        String scenario=task[0],goal=task[2];
        if(scenario.equals("restart"))restart();
        boolean drill=scenario.equals("linked")||scenario.equals("quick");
        boolean blocked=drill||scenario.equals("private")||scenario.equals("duplicate")||scenario.equals("multiple");
        ime.info.imeOptions=blocked?EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING:0;
        begin();teaching=linked=changes=erase=slides=scrolls=0;
        spell(task[1]);measure();
        TextView toggle=desc(keyboard,"展开候选");
        ViewGroup row=(ViewGroup)toggle.getParent();
        ViewGroup list=(ViewGroup)((HorizontalScrollView)row.getChildAt(0)).getChildAt(0);
        String first=((TextView)list.getChildAt(0)).getText().toString();
        TextView direct=tile(goal);
        boolean ok;
        if(direct!=null && (!drill||first.equals(goal))){
            if(!readable(direct)){click(toggle);open++;direct=expanded(goal);}
            click(direct);picks++;ok=true;
        }else{
            if(scenario.equals("quick")){click(toggle);open++;}
            ok=correct(first,goal,scenario.equals("teach"),scenario.equals("quick"));
        }
        assertEquals(ok?goal:"",ime.output.toString());
        assertEquals(0,reveal);
        System.out.printf(Locale.ROOT,
                (drill?"DRILL":"PERSONAL")+" %s %d %s %s first=%s done=%d keys=%d open=%d edit=%d pick=%d teach=%d taps=%d changes=%d linked=%d scrolls=%d%n",
                legacy?"old":"new",nine?9:26,scenario,goal,first,ok?1:0,keys,open,edits,picks,
                teaching,keys+open+edits+picks+teaching,changes,linked,scrolls);
    }
    @Override @Test public void replay()throws Exception{
        for(boolean layout:new boolean[]{false,true}){
            nine=layout;restart();
            ime.getSharedPreferences("learned",Context.MODE_PRIVATE).edit().clear().commit();
            for(String line:tests)attempt(line.split(" "));
        }
    }
    @Override void restart()throws Exception{
        super.restart();
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("learnWords",true).commit();
    }
}