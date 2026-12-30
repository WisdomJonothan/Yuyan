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

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ServiceController;
import static org.junit.Assert.*;

/**
 * UI operations on a blank simulated editor, with no physical keyboard or
 * installed IME access. Compile separately with the source for each APK.
 * Enable -Dlegacy=true for the old version. These are fixed demonstrations, not blind
 * accuracy tests, timing measurements or guarantees of minimal key counts.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk={35},manifest=Config.NONE,qualifiers="zh-rCN-w393dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public abstract class ReplayKeyboard {
    final boolean legacy=Boolean.getBoolean("legacy");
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
    ServiceController<Editor> service;
    Editor ime;
    View keyboard;
    boolean nine;
    int keys,open,edits,picks,reveal;
    static final String[] GROUPS={"","","ABC","DEF","GHI","JKL","MNO","PQRS","TUV","WXYZ"};

    @Before public void attach()throws Exception{
        AssetManager assets=RuntimeEnvironment.getApplication().getAssets();
        String apk=new File(System.getProperty("apk")).getAbsolutePath();
        assertTrue((int)AssetManager.class.getMethod("addAssetPath",String.class).invoke(assets,apk)>0);
    }
    void restart()throws Exception{
        close();
        service=Robolectric.buildService(Editor.class);
        ime=service.create().get();
        ime.info.inputType=InputType.TYPE_CLASS_TEXT;
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("nine",nine)
           .putBoolean("memory",historicalMemory()).putBoolean("learnWords",extras()).putBoolean("office",extras()).putBoolean("engineering",extras()).commit();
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
    void begin(){
        ime.output.setLength(0);
        ime.onStartInput(ime.info,false);ime.onStartInputView(ime.info,false);
        keys=open=edits=picks=reveal=0;
    }
    void measure(){
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(786,View.MeasureSpec.EXACTLY),
                         View.MeasureSpec.makeMeasureSpec(1688,View.MeasureSpec.AT_MOST));
        keyboard.layout(0,0,786,keyboard.getMeasuredHeight());
    }
    // A rendered tile can exist beyond the viewport. Require its centre to
    // be in bounds in every ancestor, including the scrolling candidate row.
    boolean visible(View v){
        int x=v.getWidth()/2,y=v.getHeight()/2;
        while(true){
            if(v.getVisibility()!=View.VISIBLE||x<0||y<0||x>=v.getWidth()||y>=v.getHeight())return false;
            if(v==keyboard)return true;
            if(!(v.getParent() instanceof View))return false;
            View parent=(View)v.getParent();
            x+=v.getLeft()-parent.getScrollX();y+=v.getTop()-parent.getScrollY();v=parent;
        }
    }
    TextView find(View v,String label,boolean letter,boolean onScreen,boolean expanded){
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
    void tap(String label,boolean letter,boolean expanded){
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
    void spell(String letters){
        String input=nine?Decoder.digits(letters):letters;
        for(char ch:input.toCharArray()){
            tap(nine?ch+"  "+GROUPS[ch-'0']:String.valueOf(ch),!nine,false);keys++;
        }
    }
    boolean extras(){return !legacy;}
    boolean historicalMemory(){return true;}
}
