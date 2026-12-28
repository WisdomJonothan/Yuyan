package io.github.wisdomjonothan.yuyan;

import android.content.*;
import android.content.res.AssetManager;
import android.os.Looper;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ServiceController;
import java.io.File;
import java.lang.reflect.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,35},manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public final class KeyboardUiTest {
    public static class TestIME extends YuyanIME {
        final StringBuilder output=new StringBuilder();
        EditorInfo info=new EditorInfo();
        final InputConnection conn=(InputConnection)Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class[]{InputConnection.class},(proxy,method,args)->{
                if(method.getName().equals("commitText"))output.append(args[0]);
                if(method.getReturnType()==boolean.class)return true;
                if(method.getReturnType()==int.class)return 0;
                return null;
            });
        @Override public InputConnection getCurrentInputConnection(){return conn;}
        @Override public EditorInfo getCurrentInputEditorInfo(){return info;}
    }
    private ServiceController<TestIME> lifecycle;
    private TestIME ime;
    private View keyboard;
    @Before public void start()throws Exception{
        String apk=new File(System.getProperty("apk")).getAbsolutePath();
        AssetManager assets=RuntimeEnvironment.getApplication().getAssets();
        Method add=AssetManager.class.getMethod("addAssetPath",String.class);
        assertTrue((int)add.invoke(assets,apk)>0);
        lifecycle=Robolectric.buildService(TestIME.class);
        ime=lifecycle.create().get();
        input(InputType.TYPE_CLASS_TEXT);
        keyboard=ime.onCreateInputView();
        Field model=YuyanIME.class.getDeclaredField("model");model.setAccessible(true);
        for(int i=0;i<160&&model.get(ime)==null;i++){
            Thread.sleep(25);Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        if(model.get(ime)==null){
            for(org.robolectric.shadows.ShadowLog.LogItem item:org.robolectric.shadows.ShadowLog.getLogsForTag("Yuyan"))
                if(item.throwable!=null)throw new AssertionError(item.throwable);
        }
        assertNotNull("APK asset loading",model.get(ime));
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),
                         View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.AT_MOST));
        keyboard.layout(0,0,1080,keyboard.getMeasuredHeight());
        assertTrue(keyboard.getMeasuredHeight()>100);
    }
    private void input(int type){
        ime.info.inputType=type;
        ime.onStartInput(ime.info,false);
        ime.onStartInputView(ime.info,false);
    }
    @After public void finish(){if(lifecycle!=null)lifecycle.destroy();}
    private TextView find(View v,String text){
        if(v instanceof TextView && ((TextView)v).getText().toString().equals(text))return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){TextView child=find(group.getChildAt(i),text);if(child!=null)return child;}
        }
        return null;
    }
    private void press(String... labels){
        for(String s:labels){TextView key=find(keyboard,s);assertNotNull("Missing key "+s,key);assertTrue(key.performClick());}
    }
    private void render(String name,String first)throws Exception{
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(786,View.MeasureSpec.EXACTLY),
                         View.MeasureSpec.makeMeasureSpec(1688,View.MeasureSpec.AT_MOST));
        keyboard.layout(0,0,786,keyboard.getMeasuredHeight());
        android.graphics.Bitmap b=android.graphics.Bitmap.createBitmap(786,keyboard.getMeasuredHeight(),
            android.graphics.Bitmap.Config.ARGB_8888);
        keyboard.draw(new android.graphics.Canvas(b));
        TextView v=find(keyboard,first);assertNotNull(v);
        android.graphics.Rect r=new android.graphics.Rect();
        v.getDrawingRect(r);((ViewGroup)keyboard).offsetDescendantRectToMyCoords(v,r);
        int ink=0;
        for(int y=r.top;y<r.bottom;y++)for(int x=r.left;x<r.right;x++)
            if(b.getPixel(x,y)==v.getCurrentTextColor())ink++;
        assertTrue("first candidate visible on initial draw",ink>20);
        try(java.io.FileOutputStream out=new java.io.FileOutputStream("artifacts/"+name+".png")){
            b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        }
        b.recycle();
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk={35},qualifiers="zh-rCN-w393dp-h844dp-port-xhdpi")
    public void initialPaint()throws Exception{
        press("s","h","u","r","u","f","a");render("shurufa","输入法");
        press("×","九键","6  MNO","4  GHI","4  GHI","2  ABC","6  MNO");render("digits","你好");
    }
    @Test public void qwertyAndNineKey(){
        press("n","i","h","a","o","你好");
        assertEquals("你好",ime.output.toString());
        if(find(keyboard,"×")!=null)press("×");
        press("九键","6  MNO","4  GHI","4  GHI","2  ABC","6  MNO","ni","你好");
        assertEquals("你好你好",ime.output.toString());
    }
    @Test public void rawBackspaceAndSwitch(){
        press("g","i","t","x","⌫","换行","中","a","b","c");
        assertEquals("gitabc",ime.output.toString());
    }
    @Test public void protectedFieldDisablesPinyin(){
        press("n","i");
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        press("n","i","h","a","o");
        assertEquals("nihao",ime.output.toString());assertNull(find(keyboard,"你好"));
        assertNull(find(keyboard,"编辑"));
        input(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        press("2","4","5");assertEquals("nihao245",ime.output.toString());
    }
    @Test public void punctuationAndEmoji(){
        press("n","i","h","a","o","，","表情","😀");
        assertEquals("你好，😀",ime.output.toString());
    }
    @Test public void candidateExpansion(){
        press("s","h","i","⌄","是");assertEquals("是",ime.output.toString());
    }
    @Test public void submitDoesNotSendPendingPinyin(){
        ime.info.imeOptions=EditorInfo.IME_ACTION_SEND;
        input(InputType.TYPE_CLASS_TEXT);
        press("d","e","m","o","发送");
        assertEquals("demo",ime.output.toString());
        press("123","6","7","8");assertEquals("demo678",ime.output.toString());
    }
    @Test public void phraseAndPrivateSessions(){
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString("phrases","wdr 我到了").commit();
        input(InputType.TYPE_CLASS_TEXT);
        press("w","d","r","我到了");assertEquals("我到了",ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
        assertNull(find(keyboard,"编辑"));assertNull(find(keyboard,"我到了"));
        press("w","d","r");assertEquals("我到了wdr",ime.output.toString());
    }
    private int measureHeight(){
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),
                         View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.AT_MOST));
        keyboard.layout(0,0,1080,keyboard.getMeasuredHeight());
        return keyboard.getMeasuredHeight();
    }
    @Test public void stableHeightAndExplicitSyllables(){
        int height=measureHeight();
        press("x","i","分词");
        assertEquals("",ime.output.toString());assertEquals(height,measureHeight());
        press("a","n","西安");
        assertEquals("西安",ime.output.toString());assertEquals(height,measureHeight());
        input(InputType.TYPE_CLASS_TEXT);
        press("九键","6  MNO","4  GHI","分词","4  GHI","2  ABC","6  MNO","你好");
        assertEquals("西安你好",ime.output.toString());assertEquals(height,measureHeight());
    }
    @Test public void pinAndUnpin(){
        press("s","h","i");
        TextView candidate=find(keyboard,"是");assertNotNull(candidate);assertTrue(candidate.performLongClick());
        assertNotNull(find(keyboard,"已置顶"));
        input(InputType.TYPE_CLASS_TEXT);
        press("隐私","s","h","i");
        assertNull(find(keyboard,"已置顶"));assertFalse(find(keyboard,"是").performLongClick());
        press("×","隐私中","s","h","i");
        assertNotNull(find(keyboard,"已置顶"));assertTrue(find(keyboard,"是").performLongClick());
        assertNull(find(keyboard,"已置顶"));
    }
    @Test public void dateShortcutAndAscii(){
        String expected=new java.text.SimpleDateFormat("yyyy年M月d日",java.util.Locale.SIMPLIFIED_CHINESE).format(new java.util.Date());
        press("o","r","q",expected);
        assertEquals(expected,ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        press("符","{","|","}","\\","返回","0");
        assertEquals(expected+"{|}\\0",ime.output.toString());
    }
    @Test public void editorPrivateFlagCannotBeOverridden(){
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString("phrases","wdr 我到了").commit();
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        input(InputType.TYPE_CLASS_TEXT);
        press("隐私中","w","d","r");
        assertNull(find(keyboard,"我到了"));
        press("×","n","i","h","a","o","你好");
        assertNotNull(find(keyboard,"隐私中"));
        assertEquals("你好",ime.output.toString());
    }
    @Test @Config(qualifiers="w390dp-h844dp-port")
    public void oneHandMode(){
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putInt("hand",1).commit();
        input(InputType.TYPE_CLASS_TEXT);
        press("→","←","全宽");assertNull(find(keyboard,"全宽"));
        assertEquals(0,ime.getSharedPreferences("settings",Context.MODE_PRIVATE).getInt("hand",-1));
    }
}
