package io.github.wisdomjonothan.yuyan;

import android.view.*;
import android.widget.*;
import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

/** Exercises visible UI controls and a simulated editor with a known target.
 * No saved vocabulary, custom phrases or term packs. Stop on an unavailable
 * correction, recording the attempted taps and a failure instead of silently
 * switching to a different spelling or dropping that task. */
public class DailyReplay extends ReplayKeyboard {
    @Override boolean extras(){return false;}
    @Override boolean historicalMemory(){return false;}
    // Every task was frozen before changing the UI, including the surname
    // example from 0.1.4. Last field, if present, is the actual mistyped code.
    private static final String[] TASKS={
        "日常 nihao 你好",
        "日常 wodaole 我到了",
        "日常 womendenghuijian 我们等会见",
        "日常 nichifanlema 你吃饭了吗",
        "日常 jintiantianqizhenhao 今天天气真好",
        "日常 biewangledaiyusan 别忘了带雨伞",
        "日常 mafanbadizhifageiwo 麻烦把地址发给我",
        "日常 wozaiditiekoudengni 我在地铁口等你",
        "日常 mingtianzaoshangjidianjihe 明天早上几点集合",
        "日常 jintianwanshanghuijiachifan 今天晚上回家吃饭",
        "同音 zhengmingjintianqugongsi 郑明今天去公司",
        "同音 zhezhangpiaoshilimingde 这张票是李明的",
        "同音 tazailouxiadengwo 她在楼下等我",
        "同音 shoujifangzaizhuozishang 手机放在桌子上",
        "分词 woxianquxian 我先去西安",
        "分词 qingbafanganfageiwo 请把方案发给我",
        // The frozen task accidentally omitted the second n. Keep the
        // exact input and repair the missing key on both keyboards.
        "误键 xinniankuaile 新年快乐 xiniankuaile",
        "误键 wodaole 我到了 wodaolr",
        "误键 jintianjidian 今天几点 jintianjixian",
        "误键 mingtianjian 明天见 mingtianjiaan",
        "生僻 wojiaozhaoyi 我叫赵燚",
        "生僻 zhehaizijiaoda 这孩子叫龘"
    };
    int changes,erase,slides,scrolls;
    TextView tile(String s){return find(keyboard,s,false,false,false);}
    TextView expanded(String s){return find(keyboard,s,false,false,true);}
    private void swipe(int positions){
        TextView space=tile("语燕  ·  空格");
        int unit=Math.round(14*space.getResources().getDisplayMetrics().density);
        long time=android.os.SystemClock.uptimeMillis();
        int ms=0;
        for(int a:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
            float x=space.getWidth()-10+(a==MotionEvent.ACTION_DOWN?0:unit*positions);
            MotionEvent event=MotionEvent.obtain(time,time+(ms+=20),a,x,20,0);
            assertTrue(space.dispatchTouchEvent(event));event.recycle();
        }
        slides++;
    }
    private void type(String[] task){
        if(task.length==3){spell(task[1]);return;}
        String expected=nine?Decoder.digits(task[1]):task[1];
        String actual=nine?Decoder.digits(task[3]):task[3];
        spell(task[3]);measure();
        int end=0;
        while(end<expected.length() && expected.charAt(expected.length()-1-end)==actual.charAt(actual.length()-1-end))end++;
        // Limit each swipe to five keys so it fits on the space bar.
        for(int rest=end;rest>0;rest-=5)swipe(-Math.min(rest,5));
        if(actual.length()>=expected.length()){tap("⌫",false,false);erase++;}
        if(actual.length()<=expected.length())spell(task[1].substring(expected.length()-end-1,expected.length()-end));
    }
    boolean readable(TextView v){
        if(!visible(v)||v.getLayout()==null)return false;
        for(int line=0;line<v.getLineCount();line++)
            if(v.getLayout().getEllipsisCount(line)>0)return false;
        // An apparently tappable chip may hide its last few characters.
        int x=0,y=0;
        for(View child=v;child!=keyboard;){
            View parent=(View)child.getParent();
            x+=child.getLeft()-parent.getScrollX();y+=child.getTop()-parent.getScrollY();
            if(x<0 || y<0 || x+v.getWidth()>parent.getWidth() || y+v.getHeight()>parent.getHeight())return false;
            child=parent;
        }
        return true;
    }
    private TextView withPrefix(View v,String prefix){
        if(v instanceof TextView && String.valueOf(v.getContentDescription()).startsWith(prefix))return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                TextView t=withPrefix(group.getChildAt(i),prefix);
                if(t!=null)return t;
            }
        }
        return null;
    }
    TextView desc(View v,String name){
        if(v instanceof TextView && name.equals(String.valueOf(v.getContentDescription())))return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup parent=(ViewGroup)v;
            for(int i=0;i<parent.getChildCount();i++){
                TextView child=desc(parent.getChildAt(i),name);
                if(child!=null)return child;
            }
        }
        return null;
    }
    // Scroll in deterministic steps, each covering three quarters of a
    // viewport. These are not measurements of real fling speed or gestures.
    void click(TextView key){
        measure();assertNotNull(key);
        for(ViewParent p=key.getParent();!readable(key)&&p instanceof View;p=p.getParent()){
            if(!(p instanceof ScrollView || p instanceof HorizontalScrollView))continue;
            View v=(View)p;
            for(int n=0;!readable(key)&&n<32;n++){
                int x=v.getScrollX(),y=v.getScrollY();
                if(v instanceof ScrollView)v.scrollBy(0,v.getHeight()*3/4);
                else v.scrollBy(v.getWidth()*3/4,0);
                if(x==v.getScrollX()&&y==v.getScrollY())break;
                scrolls++;
            }
        }
        assertTrue("not fully readable "+key.getText(),readable(key));
        assertTrue(key.performClick());measure();
    }
    static int common(String a,String b){
        int i=0;while(i<Math.min(a.length(),b.length())&&a.charAt(i)==b.charAt(i))i++;
        return i;
    }
    // When a row has its own edit button, compare only the currently
    // visible alternatives. Prefer the fewest substitutions and stay on
    // the first draft when no equal-length alternative is closer.
    private int mistakes(String draft,String goal){
        if(draft.length()!=goal.length())return Integer.MAX_VALUE;
        int count=0;
        for(int i=0;i<goal.length();i++)if(goal.charAt(i)!=draft.charAt(i))count++;
        return count;
    }
    private boolean repair(String first,String goal){
        TextView edit=tile(nine?"纠音":"改字");
        boolean row=false;
        for(int n=1;n<=5;n++){
            TextView item=withPrefix(keyboard,"修改第 "+n+" 条候选 ");
            if(item==null||!readable(item))continue;
            String alternate=item.getContentDescription().toString().substring(("修改第 "+n+" 条候选 ").length());
            if(n==1||mistakes(alternate,goal)<mistakes(first,goal)){
                first=alternate;edit=item;row=true;
            }
        }
        if(edit==null)return false;
        click(edit);edits++;
        TextView suggested=expanded(goal);
        if(suggested!=null){
            click(suggested);edits++;changes++;
            click(tile(goal));picks++;return true;
        }
        String draft=first;
        for(int pass=0;pass<3&&!draft.equals(goal);pass++){
            int i=common(draft,goal);
            if(i>=draft.length()||i>=goal.length())return false;
            String label="第"+(i+1)+"字 "+draft.charAt(i)+"，点按替换";
            TextView letter=desc(keyboard,label);
            if(letter==null)return false;
            if(!(pass==0 && (!nine||row) && i==0)){click(letter);edits++;}
            // Only use a replacement if the resulting draft is the goal.
            // The first version of this UI offered single glyphs alone.
            TextView suggestion=desc(keyboard,"换后 "+goal);
            if(suggestion!=null){
                click(suggestion);edits++;changes++;draft=goal;
            }else{
                if(draft.length()!=goal.length())return false;
                TextView single=expanded(String.valueOf(goal.charAt(i)));
                if(single==null)return false;
                click(single);edits++;changes++;
                draft=draft.substring(0,i)+goal.charAt(i)+draft.substring(i+1);
            }
        }
        if(!goal.equals(draft))return false;
        TextView commit=tile("上屏");
        if(commit==null){
            click(tile("完成"));edits++;commit=tile(goal);
        }
        click(commit);picks++;return true;
    }
    private int rank;
    private String first;
    boolean finish(String goal){
        TextView toggle=desc(keyboard,"展开候选");
        assertNotNull(goal,toggle);
        ViewGroup row=(ViewGroup)toggle.getParent();
        ViewGroup list=(ViewGroup)((HorizontalScrollView)row.getChildAt(0)).getChildAt(0);
        rank=0;
        first=((TextView)list.getChildAt(0)).getText().toString();
        TextView direct=null;
        for(int i=0;i<list.getChildCount();i++){
            TextView option=(TextView)list.getChildAt(i);
            if(goal.equals(option.getText().toString())){rank=i+1;direct=option;break;}
        }
        boolean completed;
        if(direct!=null && readable(direct)){
            click(direct);picks++;completed=true;
        }else{
            click(toggle);open++;
            TextView option=expanded(goal);
            if(option!=null){
                if(!readable(option)&&rank>5){
                    int start=((rank-1)/5)*5+1;
                    TextView page=tile(start+"–"+(start+4));
                    if(page!=null){click(page);open++;}
                }
                click(option);picks++;completed=true;
            }else completed=repair(first,goal);
        }
        return completed;
    }
    private void run(String[] task){
        begin();changes=erase=slides=scrolls=0;
        type(task);measure();
        String goal=task[2];
        boolean completed=finish(goal);
        assertEquals(goal,completed?goal:"",ime.output.toString());
        assertEquals("untracked scroll",0,reveal);
        System.out.printf(Locale.ROOT,
            "DAILY %s %d %s %s first=%s rank=%d done=%d keys=%d erase=%d open=%d edit=%d pick=%d taps=%d changes=%d slides=%d scrolls=%d%n",
            legacy?"old":"new",nine?9:26,task[0],goal,first,rank,completed?1:0,keys,erase,open,edits,picks,
            keys+erase+open+edits+picks,changes,slides,scrolls);
    }
    @Test public void replay()throws Exception{
        for(boolean layout:new boolean[]{false,true}){
            nine=layout;restart();
            for(String task:TASKS)run(task.split(" "));
        }
    }
}