package io.github.wisdomjonothan.yuyan;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Looper;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.File;
import java.lang.reflect.*;
import java.util.Locale;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ServiceController;
import static org.junit.Assert.*;

/**
 * UI operations on a blank simulated editor, with no physical keyboard or
 * installed IME access. Compile separately with the source for each APK.
 * Enable -Dlegacy=true for v0.1.3. These are fixed demonstrations, not blind
 * accuracy tests, timing measurements or guarantees of minimal key counts.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk={35},manifest=Config.NONE,qualifiers="zh-rCN-w393dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class TouchReplay {
    private final boolean legacy=Boolean.getBoolean("legacy");
    public static class Editor extends YuyanIME {
        final StringBuilder output=new StringBuilder();
        final EditorInfo info=new EditorInfo();
        final InputConnection connection=(InputConnection)Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class[]{InputConnection.class},(proxy,method,args)->{
                if(method.getName().equals("commitText"))output.append(args[0]);
                if(method.getReturnType()==boolean.class)return true;
                if(method.getReturnType()==int.class)return 0;
                return null;
            });
        @Override public InputConnection getCurrentInputConnection(){return connection;}
        @Override public EditorInfo getCurrentInputEditorInfo(){return info;}
    }
    private ServiceController<Editor> service;
    private Editor ime;
    private View keyboard;
    private boolean nine;
    private int keys,open,edits,picks,reveal;
    private static final String[] GROUPS={"","","ABC","DEF","GHI","JKL","MNO","PQRS","TUV","WXYZ"};

    @Before public void attach()throws Exception{
        AssetManager assets=RuntimeEnvironment.getApplication().getAssets();
        String apk=new File(System.getProperty("apk")).getAbsolutePath();
        assertTrue((int)AssetManager.class.getMethod("addAssetPath",String.class).invoke(assets,apk)>0);
    }
    private void restart()throws Exception{
        close();
        service=Robolectric.buildService(Editor.class);
        ime=service.create().get();
        ime.info.inputType=InputType.TYPE_CLASS_TEXT;
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("nine",nine)
           .putBoolean("learnWords",!legacy).putBoolean("office",!legacy).putBoolean("engineering",!legacy).commit();
        ime.onStartInput(ime.info,false);
        keyboard=ime.onCreateInputView();
        ime.onStartInputView(ime.info,false);
        Field field=YuyanIME.class.getDeclaredField("model");field.setAccessible(true);
        for(int i=0;i<400&&field.get(ime)==null;i++){
            Thread.sleep(25);Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertNotNull("decoder",field.get(ime));
    }
    @After public void close(){
        if(service!=null)service.destroy();
        service=null;
    }
    private void begin(){
        ime.output.setLength(0);
        ime.onStartInput(ime.info,false);ime.onStartInputView(ime.info,false);
        keys=open=edits=picks=reveal=0;
    }
    private void measure(){
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(786,View.MeasureSpec.EXACTLY),
                         View.MeasureSpec.makeMeasureSpec(1688,View.MeasureSpec.AT_MOST));
        keyboard.layout(0,0,786,keyboard.getMeasuredHeight());
    }
    // A rendered tile can exist beyond the viewport. Require its centre to
    // be in bounds in every ancestor, including the scrolling candidate row.
    private boolean visible(View v){
        int x=v.getWidth()/2,y=v.getHeight()/2;
        while(true){
            if(v.getVisibility()!=View.VISIBLE||x<0||y<0||x>=v.getWidth()||y>=v.getHeight())return false;
            if(v==keyboard)return true;
            if(!(v.getParent() instanceof View))return false;
            View parent=(View)v.getParent();
            x+=v.getLeft()-parent.getScrollX();y+=v.getTop()-parent.getScrollY();v=parent;
        }
    }
    private TextView find(View v,String label,boolean letter,boolean onScreen,boolean expanded){
        if(v instanceof TextView && ((TextView)v).getText().toString().equals(label)
                && (!letter||String.valueOf(v.getContentDescription()).startsWith(label+"，长按"))
                && (!onScreen||visible(v)) && v.isClickable()) {
            if(!expanded)return (TextView)v;
            for(ViewParent p=v.getParent();p!=null;p=p.getParent())if(p instanceof ScrollView)return (TextView)v;
        }
        if(v instanceof ViewGroup){
            ViewGroup parent=(ViewGroup)v;
            for(int i=0;i<parent.getChildCount();i++){
                TextView t=find(parent.getChildAt(i),label,letter,onScreen,expanded);if(t!=null)return t;
            }
        }
        return null;
    }
    private void tap(String label,boolean letter,boolean expanded){
        measure();
        TextView k=find(keyboard,label,letter,true,expanded);
        if(k==null){
            k=find(keyboard,label,letter,false,expanded);
            assertNotNull("missing "+label,k);
            // One direct reveal per offscreen target. Report separately; this
            // models neither a number of human swipes nor search latency.
            k.requestRectangleOnScreen(new android.graphics.Rect(0,0,k.getWidth(),k.getHeight()),true);
            reveal++;measure();
        }
        assertTrue("not visible "+label,visible(k));assertTrue("click "+label,k.performClick());
    }
    private void spell(String letters){
        String input=nine?Decoder.digits(letters):letters;
        for(char ch:input.toCharArray()){
            tap(nine?ch+"  "+GROUPS[ch-'0']:String.valueOf(ch),!nine,false);keys++;
        }
    }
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