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
        int deleteEvents;
        boolean reject;
        int attempts;
        EditorInfo info=new EditorInfo();
        final InputConnection conn=(InputConnection)Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class[]{InputConnection.class},(proxy,method,args)->{
                if(method.getName().equals("commitText")){
                    attempts++;
                    if(reject)return false;
                    output.append(args[0]);
                }
                if(method.getName().equals("sendKeyEvent") && ((KeyEvent)args[0]).getKeyCode()==KeyEvent.KEYCODE_DEL)
                    deleteEvents++;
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
        press("×","皮肤","暮紫","完成","6  MNO","4  GHI","4  GHI","2  ABC","6  MNO","ni");
        render("violet-nine","你好");
        press("×","26 键","皮肤","青瓷","完成","s","h","u","r","u","f","a");
        render("celadon-letters","输入法");
        press("×","皮肤");render("skin-picker","键盘皮肤");
        press("云岫","完成","s","h","u","r","u","f","a");
        render("peaks-letters","输入法");
        press("×","皮肤","星湾","完成","九键","6  MNO","4  GHI","4  GHI","2  ABC","6  MNO");
        render("orbit-nine","你好");
        press("×");render("orbit-home","编辑");
        digits("4268439426");press("纠音");render("correct-reading","高铁站");
    }
    private void digits(String value){
        String[] groups={"","","ABC","DEF","GHI","JKL","MNO","PQRS","TUV","WXYZ"};
        for(char n:value.toCharArray())press(n+"  "+groups[n-'0']);
    }
    @Test public void repairOneReadingWithoutCommitting(){
        press("九键");digits("4268439426");
        assertNull(find(keyboard,"高铁站"));press("纠音","高铁站");
        assertEquals("",ime.output.toString());assertNotNull(find(keyboard,"高铁站"));
        assertNull(find(keyboard,"高铁线"));press("撤销");assertNotNull(find(keyboard,"高铁线"));
        press("纠音","高铁站","高铁站");assertEquals("高铁站",ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT);
        digits("64426");press("纠音","你敢");
        assertEquals("高铁站",ime.output.toString());assertNotNull(find(keyboard,"撤销"));
        press("⌫","6  MNO");
        assertNull(find(keyboard,"撤销"));assertNotNull(find(keyboard,"你好"));
        press("纠音");input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        assertNull(find(keyboard,"你敢"));assertNull(find(keyboard,"纠音"));
    }
    @Test public void transferWindowsPhrases()throws Exception{
        byte[] tsv="\uFEFFwdr\t我到楼下了\r\nwk\t工作 记录\r\n".getBytes("UTF-8");
        PhraseBook file=PhraseBook.read(new java.io.ByteArrayInputStream(tsv));
        PhraseBook draft=PhraseBook.parse("wdr 老短语\nml 明天聊",' ');
        assertEquals(1,draft.conflicts(file));
        assertEquals("老短语",draft.merge(file,false).entries.get("wdr"));
        assertEquals("我到楼下了",draft.merge(file,true).entries.get("wdr"));
        assertEquals("老短语",draft.entries.get("wdr"));
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        file.write(out);
        assertEquals(file.entries,PhraseBook.read(new java.io.ByteArrayInputStream(out.toByteArray())).entries);
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putString("phrases",file.format(' ')).commit();
        input(InputType.TYPE_CLASS_TEXT);press("w","k","工作 记录");
        input(InputType.TYPE_CLASS_TEXT);press("九键");digits("937");press("我到楼下了");
        assertEquals("工作 记录我到楼下了",ime.output.toString());
        for(String bad:new String[]{"wdr\t重复\nwdr\t重复","ab\t","ab\t多\t列","xx 内容","ab\t\u0001"}){
            assertThrows(java.io.IOException.class,()->PhraseBook.parse(bad,'\t'));
        }
        assertThrows(java.io.IOException.class,()->PhraseBook.read(new java.io.ByteArrayInputStream(new byte[]{(byte)0xfe})));
        assertThrows(java.io.IOException.class,()->PhraseBook.read(new java.io.ByteArrayInputStream(new byte[512*1024+1])));
        StringBuilder full=new StringBuilder();
        for(int i=0;i<500;i++)full.append((char)('a'+i/26)).append((char)('a'+i%26)).append(" 内容\n");
        PhraseBook limit=PhraseBook.parse(full.toString(),' ');
        assertEquals(500,limit.entries.size());
        assertThrows(java.io.IOException.class,()->limit.merge(file,false));
    }
    private void slide(int steps){
        View space=find(keyboard,"语燕  ·  空格");assertNotNull(space);
        float dx=steps*Math.round(14*space.getResources().getDisplayMetrics().density);
        long t=android.os.SystemClock.uptimeMillis();
        for(int a:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(t,t+20,a,80+(a==MotionEvent.ACTION_DOWN?0:dx),12,0);
            assertTrue(space.dispatchTouchEvent(e));e.recycle();
        }
    }
    @Test public void repairTheMiddleWithoutRetyping(){
        press("n","i","x","a","o");slide(-2);
        assertNotNull(find(keyboard,"nix│ao"));
        press("⌫","h","你好");assertEquals("你好",ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT);
        press("九键","6  MNO","4  GHI","3  DEF","2  ABC","6  MNO","ni");
        slide(-2);press("⌫","4  GHI","hao","你好");
        assertEquals("你好你好",ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT);
        press("6  MNO","4  GHI","ni");slide(-2);press("⌫","分词");
        assertNotNull(find(keyboard,"ni ×"));press("2  ABC");
        assertNull(find(keyboard,"ni ×"));assertEquals("你好你好",ime.output.toString());
    }
    @Test public void lockUndoAndContinue(){
        int height=measureHeight();
        press("九键","6  MNO","4  GHI","4  GHI","2  ABC","6  MNO","ni","gan");
        assertNotNull(find(keyboard,"你敢"));assertNull(find(keyboard,"你好"));
        press("ni'gan ×","hao","6  MNO","2  ABC");
        assertEquals(height,measureHeight());assertEquals("",ime.output.toString());
        press("你好吗");assertEquals("你好吗",ime.output.toString());
    }
    @Test public void keepRemainingReadingAfterPrefix(){
        press("九键","6  MNO","4  GHI","4  GHI","2  ABC","6  MNO","ni","hao","⌄","你");
        assertNotNull(find(keyboard,"hao ×"));
        press("好");assertEquals("你好",ime.output.toString());
    }
    @Test public void holdDeleteStopsAtStartOfComposition(){
        press("n","i","h","a","o","你好","s","h","i");
        assertTrue(find(keyboard,"⌫").performLongClick());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(600));
        assertEquals(0,ime.deleteEvents);
        // The number row is restored even when suggestions for 你好 replace
        // the layout toolbar after the draft has been cleared.
        assertNotNull(find(keyboard,"1"));assertNull(find(keyboard,"shi"));
        assertEquals("你好",ime.output.toString());
        press("⌫");assertTrue(ime.deleteEvents>0);
    }
    @Test public void englishLongPressPunctuation(){
        press("中");
        assertTrue(find(keyboard,"z").performLongClick());
        assertTrue(find(keyboard,"x").performLongClick());
        assertEquals("!?",ime.output.toString());
    }
    @Test public void nineKeyShortcutsAndPrivacy(){
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit()
            .putString("phrases","wdr 我到了\nyeq 测试第二条").commit();
        input(InputType.TYPE_CLASS_TEXT);
        press("九键","9  WXYZ","3  DEF","7  PQRS");
        assertNotNull(find(keyboard,"测试第二条"));press("我到了");assertEquals("我到了",ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT);
        press("隐私","9  WXYZ","3  DEF","7  PQRS");assertNull(find(keyboard,"我到了"));
        press("×","隐私中","9  WXYZ","3  DEF","7  PQRS");
        assertNotNull(find(keyboard,"我到了"));press("语燕  ·  空格");
        assertFalse(ime.output.toString().endsWith("我到了我到了"));
    }
    @Test public void skinSelectionSurvivesRestart(){
        SharedPreferences p=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        p.edit().putBoolean("autoTheme",false).putBoolean("dark",true).commit();
        input(InputType.TYPE_CLASS_TEXT);assertEquals(Skin.DARK,Skin.read(p));
        int height=measureHeight();
        for(Skin s:new Skin[]{Skin.VIOLET,Skin.LIGHT,Skin.CELADON,Skin.DARK,Skin.PEAKS,Skin.ORBIT,Skin.SYSTEM}){
            press("皮肤",s.label,"完成");assertEquals(s,Skin.read(p));
            input(InputType.TYPE_CLASS_TEXT);assertEquals(height,measureHeight());
            assertEquals(s.colors(keyboard.getResources().getConfiguration()).ink,find(keyboard,"a").getCurrentTextColor());
        }
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        assertNull(find(keyboard,"皮肤"));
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
    @Test public void rejectedWritesKeepTheSpellingAndStopPunctuation(){
        ime.reject=true;
        press("n","i","h","a","o","，");
        assertEquals(1,ime.attempts);
        assertNotNull(find(keyboard,"你好"));
        press("中","换行");
        assertNotNull(find(keyboard,"你好"));
        assertEquals("",ime.output.toString());
        ime.reject=false;
        press("，");
        assertEquals("你好，",ime.output.toString());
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
