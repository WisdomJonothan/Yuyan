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
        MockVoice speech;
        @Override boolean voiceSupported(){return speech!=null;}
        @Override boolean voiceAllowed(){return speech!=null;}
        @Override VoiceInput createVoice(){return speech;}
        final StringBuilder output=new StringBuilder();
        int deleteEvents;
        int textReads;
        boolean reject;
        int attempts;
        EditorInfo info=new EditorInfo();
        final InputConnection conn=(InputConnection)Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class[]{InputConnection.class},(proxy,method,args)->{
                if(method.getName().matches("get(TextBeforeCursor|TextAfterCursor|SelectedText|ExtractedText|SurroundingText)"))
                    textReads++;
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
    private static final class MockVoice implements VoiceInput {
        Listener callback;
        boolean closed,stopped,extended;
        public void extend(){extended=true;}
        int starts;
        public void start(Listener listener){starts++;callback=listener;listener.started();}
        public void finish(){stopped=true;}
        public void close(){closed=true;}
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
    private MockVoice enableVoice(){
        VoiceText.load(new java.io.ByteArrayInputStream("xiao\t小晓肖\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        ime.speech=new MockVoice();input(InputType.TYPE_CLASS_TEXT);
        return ime.speech;
    }
    @Test public void speechPersonalTerms(){
        SharedPreferences prefs=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        MockVoice mic=enableVoice();
        press("听写");mic.callback.complete("通知小明");
        press("说修改指令");mic.callback.complete("小是黄晓明的晓");
        press("记住改法");assertNotNull(find(keyboard,"小明 → 晓明"));
        assertTrue(new VoiceLexicon(prefs).entries.isEmpty());
        press("返回草稿");assertNotNull(find(keyboard,"通知晓明"));
        press("记住改法","确认保存");
        VoiceLexicon dict=new VoiceLexicon(prefs);
        assertEquals(1,dict.entries.size());
        assertFalse(prefs.getString("speechTerms","").contains("通知"));
        assertNull(dict.save(dict.entries.get(0),new VoiceLexicon.Rule("小明","晓明","项目")));
        press("继续听写");mic.callback.complete("项目通知小明\n周末约小明");
        assertNotNull(find(keyboard,"通知晓明\n项目通知晓明\n周末约小明"));
        press("撤销");assertNotNull(find(keyboard,"通知晓明\n项目通知小明\n周末约小明"));
        dict.remove(dict.entries.get(0));
        assertTrue(new VoiceLexicon(prefs).entries.isEmpty());
    }
    @Test public void speechConflictAndNoCascade(){
        VoiceLexicon dict=new VoiceLexicon(ime.getSharedPreferences("settings",Context.MODE_PRIVATE));
        assertNotNull(dict.save(null,new VoiceLexicon.Rule("一","壹","")));
        assertNotNull(dict.save(null,new VoiceLexicon.Rule("123","321","")));
        assertNull(dict.save(null,new VoiceLexicon.Rule("小明","晓明","项目")));
        assertNull(dict.save(null,new VoiceLexicon.Rule("小明","肖明","家庭")));
        assertNull(dict.save(null,new VoiceLexicon.Rule("小明老师","林老师","")));
        assertNull(dict.save(null,new VoiceLexicon.Rule("林老师","王老师","")));
        assertNull(dict.save(null,new VoiceLexicon.Rule("att","AT&T","")));
        assertEquals("家庭项目小明。项目找晓明。小明。林老师，attic AT&T",
            dict.apply("家庭项目小明。项目找小明。小明。小明老师，attic ATT"));
        assertNull(VoiceLexicon.suggestion("今天读三体","今天读《三体》"));
        assertNull(VoiceLexicon.suggestion("明天下午","明天"));
    }
    @Test public void speechExtendedOnlyForCurrentDictation(){
        MockVoice mic=enableVoice();press("听写","连续听写");
        assertTrue(mic.extended);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(31));
        assertFalse(mic.stopped);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(89));
        assertTrue(mic.stopped);
        mic.callback.complete("第一段\n嗯 第二段");
        assertNotNull(find(keyboard,"第一段\n第二段"));
        mic.stopped=false;
        press("说修改指令");assertNull(find(keyboard,"连续听写"));
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(31));
        assertTrue(mic.stopped);
        mic.callback.complete("把第二段改成明天");
        assertNotNull(find(keyboard,"第一段\n明天"));
        press("继续听写");assertNotNull(find(keyboard,"连续听写"));
        press("取消本段");assertEquals(0,ime.attempts);
    }
    @Test public void speechBothLayoutsAndUndo(){
        assertNull(find(keyboard,"听写"));
        MockVoice mic=enableVoice();
        for(int i=0;i<2;i++){
            if(i==1){mic=enableVoice();press("九键");}
            press("听写");
            mic.callback.partial("通知 小明");
            assertNotNull(find(keyboard,"通知小明"));
            assertEquals(i,ime.attempts); // one confirmed commit per completed layout
            press("结束听写");assertTrue(mic.stopped);
            mic.callback.complete("通知 小明");
            press("说修改指令","结束指令");
            mic.callback.complete("小是黄晓明的晓");
            assertNotNull(find(keyboard,"通知晓明"));
            press("撤销");assertNotNull(find(keyboard,"通知小明"));
            press("继续听写");mic.callback.complete("明天 开会");
            assertNotNull(find(keyboard,"通知小明\n明天开会"));
            press("上屏");assertTrue(mic.closed);
        }
        assertEquals("通知小明\n明天开会通知小明\n明天开会",ime.output.toString());
        assertEquals(0,ime.textReads);
    }
    @Test public void speechNoStaleActions(){
        MockVoice mic=enableVoice();
        press("听写");mic.callback.complete("今 天 读 三 体");
        TextView send=find(keyboard,"上屏");
        press("说修改指令");
        VoiceInput.Listener first=mic.callback;
        press("取消本段","说修改指令");
        first.complete("结尾加问号");
        mic.callback.complete("给三体加书名号");
        assertNotNull(find(keyboard,"今天读《三体》"));
        send.performClick();assertEquals(0,ime.attempts);
        ime.reject=true;press("上屏");assertNotNull(find(keyboard,"今天读《三体》"));
        ime.reject=false;
        TextView retained=find(keyboard,"上屏");
        input(InputType.TYPE_CLASS_TEXT);
        retained.performClick();assertTrue(mic.closed);
        assertEquals(1,ime.attempts);assertEquals("",ime.output.toString());
    }
    @Test public void speechPrivacyAndDelayedResult(){
        MockVoice mic=enableVoice();press("听写");
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        assertTrue(mic.closed);mic.callback.complete("不应出现");
        assertNull(find(keyboard,"听写"));assertNull(find(keyboard,"不应出现"));
        for(int type:new int[]{InputType.TYPE_CLASS_NUMBER,InputType.TYPE_CLASS_PHONE,
            InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS}){
            input(type);assertNull(find(keyboard,"听写"));
        }
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        input(InputType.TYPE_CLASS_TEXT);assertNull(find(keyboard,"听写"));
        ime.info.imeOptions=0;mic=enableVoice();press("听写");
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("private",true).commit();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(mic.closed);mic.callback.complete("不应出现");
        assertNull(find(keyboard,"听写"));assertEquals(0,ime.attempts);
    }
    @Test public void speechFailureRetryAndHide(){
        MockVoice mic=enableVoice();press("听写");mic.callback.error("设备忙");
        assertNotNull(find(keyboard,"设备忙"));press("开始听写");mic.callback.complete("嗯 你好");
        assertNotNull(find(keyboard,"你好"));press("撤销");assertNotNull(find(keyboard,"嗯你好"));
        press("清空","撤销","继续听写");
        ime.onWindowHidden();assertTrue(mic.closed);
        mic.callback.complete("迟到的消息");
        assertNull(find(keyboard,"上屏"));assertEquals(0,ime.attempts);
    }
    private void render(String name,String first)throws Exception{render(name,first,786,1688);}
    private void render(String name,String first,int width,int height)throws Exception{
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                         View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.AT_MOST));
        keyboard.layout(0,0,width,keyboard.getMeasuredHeight());
        android.graphics.Bitmap b=android.graphics.Bitmap.createBitmap(width,keyboard.getMeasuredHeight(),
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
        MockVoice mic=enableVoice();
        render("voice-entry","听写");
        press("听写");mic.callback.complete("通知小明，明天下午三点开会");
        press("说修改指令");mic.callback.complete("小是黄晓明的晓");
        render("voice-android","通知晓明，明天下午三点开会");
        press("放弃草稿");ime.speech=null;input(InputType.TYPE_CLASS_TEXT);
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
        press("返回","×","26 键");
        spell("tahenhao");press("改字");render("edit-character","她");
        press("返回","×");spell("jintianwanshanghuijiachifan");press("⌄");
        render("compare-sentences","1–5");
        press("⌃","×");spell("zhengming");press("改字");
        render("change-word","证明 → 正名");
        press("返回","×");spell("tashita");press("改字","她");render("linked-edit","同改 1 处");
        press("放弃修改","×");
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("learnWords",true).commit();
        input(InputType.TYPE_CLASS_TEXT);spell("zhengmingjintianqugongsi");press("改字","郑","记词","郑","明");
        render("remember-range","记住这个词");
        input(InputType.TYPE_CLASS_TEXT);spell("woye");render("chat-hints","续 我也是");
        press("×","九键");digits("579927");render("chat-nine","续 路上注意安全");
    }
    private void palette(Skin skin)throws Exception{
        press("皮肤",skin.label,"完成");
        if(skin.photo==null)return;
        java.util.Map<?,?> paintings=(java.util.Map<?,?>)field("paintings").get(ime);
        for(int i=0;i<160&&paintings.get(skin)==null;i++){
            Thread.sleep(25);Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertNotNull(skin.photo,paintings.get(skin));
        assertSame(paintings.get(skin),fieldInBackdrop(keyboard.getBackground()));
    }
    private Object fieldInBackdrop(Object backdrop)throws Exception{
        Field image=Scenery.class.getDeclaredField("painting");
        image.setAccessible(true);
        return image.get(backdrop);
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk={35},qualifiers="zh-rCN-w393dp-h844dp-port-xhdpi")
    public void illustratedThemes()throws Exception{
        java.util.Map<?,?> paintings=(java.util.Map<?,?>)field("paintings").get(ime);
        assertTrue(paintings.isEmpty());
        for(Skin skin:new Skin[]{Skin.PALACE,Skin.MIST,Skin.PIXEL,Skin.BAMBOO}){
            palette(skin);
            String name=skin.name().toLowerCase(java.util.Locale.ROOT);
            render(name+"-letters","编辑");
            Object backdrop=keyboard.getBackground();
            press("九键");digits("64426");
            render(name+"-nine","你好");
            assertSame("reuse artwork",backdrop,keyboard.getBackground());
            press("×","26 键");
        }
        assertNotSame(paintings.get(Skin.PALACE),paintings.get(Skin.MIST));
        Object mist=paintings.get(Skin.MIST);
        palette(Skin.MIST);
        assertSame(mist,paintings.get(Skin.MIST));
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putInt("hand",2).commit();
        input(InputType.TYPE_CLASS_TEXT);press("皮肤");
        render("skin-picker-compact","键盘皮肤");
        press("星轨","完成","九键");digits("64426");render("pixel-hand","你好");
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk={35},qualifiers="zh-rCN-w844dp-h393dp-land-xhdpi")
    public void illustratedLandscape()throws Exception{
        for(Skin skin:new Skin[]{Skin.MIST,Skin.PALACE,Skin.PIXEL,Skin.BAMBOO}){
            palette(skin);spell("nihao");
            render(skin.name().toLowerCase(java.util.Locale.ROOT)+"-landscape","你好",1688,786);
            press("×","九键");digits("64426");press("你好");
            assertEquals("你好",ime.output.toString());ime.output.setLength(0);
            input(InputType.TYPE_CLASS_TEXT);press("26 键");
        }
    }
    @Test public void mistapOnlyAcceptsOneAdjacentUnambiguousKey()throws Exception{
        Decoder model=(Decoder)field("model").get(ime);
        ChatPhrases hints=(ChatPhrases)field("chat").get(ime);
        String[][] examples={{"64425","nihao","你好"},{"7587832","shurufa","输入法"},
            {"94397364","xiexieni","谢谢你"},{"579928","lszyaq","路上注意安全"},
            {"7436474582452","shengrikuaile","生日快乐"}};
        for(String[] item:examples){
            ChatPhrases.Mistap fix=hints.mistap(item[0],model);
            assertNotNull(item[0],fix);
            assertEquals(item[2],fix.text);assertEquals(Decoder.digits(item[1]),fix.keys);
            assertNull(hints.mistap(fix.keys,model));
        }
        for(String skip:new String[]{"579926", // 6 and 7 straddle the row break
                "579925","579988", // diagonal or multiple changes
                "92674264425", // 早上好 and 晚上好 share a code
                "7487833", // a dictionary entry even if the nearby alternative is more frequent
                "64429", // a valid dictionary prefix
                "5799","5799'28","5799270","shurufa","2222222222222222222222222"})
            assertNull(skip,hints.mistap(skip,model));
    }
    @Test public void mistapOnlyCommitsExplicitlyAndLeavesSpaceAlone()throws Exception{
        press("九键");digits("579928");
        TextView suggestion=find(keyboard,"纠 路上注意安全");assertNotNull(suggestion);
        assertTrue(suggestion.getContentDescription().toString().contains("第6键 8 改为 7"));
        Decoder.Word first=(Decoder.Word)((java.util.List<?>)field("choices").get(ime)).get(0);
        assertNotEquals("路上注意安全",first.text);
        press("语燕  ·  空格");assertEquals(first.text,ime.output.toString());
        suggestion.performClick();assertEquals(1,ime.attempts);
        input(InputType.TYPE_CLASS_TEXT);digits("64425");
        ime.reject=true;press("纠 你好");assertEquals("64425",field("code").get(ime));
        ime.reject=false;press("纠 你好");assertEquals("",field("code").get(ime));
        assertEquals(first.text+"你好",ime.output.toString());
        assertFalse(ime.getSharedPreferences("learned",Context.MODE_PRIVATE).contains("words"));
        digits("7487835");press("纠 输入法");assertTrue(ime.output.toString().endsWith("你好输入法"));
    }
    @Test public void mistapDoesNotDisplaceExactLockedOrPrivateInput()throws Exception{
        press("九键");digits("579927");assertNotNull(find(keyboard,"续 路上注意安全"));
        assertNull(described(keyboard,"九键纠错"));
        press("×");digits("64426");assertNotNull(find(keyboard,"你好"));
        assertNull(described(keyboard,"九键纠错"));
        press("⌫","5  JKL");TextView stale=find(keyboard,"纠 你好");assertNotNull(stale);
        press("ni");assertNull(find(keyboard,"纠 你好"));stale.performClick();
        assertEquals(0,ime.attempts);
        SharedPreferences settings=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        for(String key:new String[]{"private","chatHints"}){
            settings.edit().putBoolean(key,key.equals("private")).commit();
            input(InputType.TYPE_CLASS_TEXT);digits("64425");assertNull(find(keyboard,"纠 你好"));
            settings.edit().putBoolean(key,!key.equals("private")).commit();
        }
        for(int type:new int[]{InputType.TYPE_CLASS_NUMBER,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS}){
            input(InputType.TYPE_CLASS_TEXT);digits("64425");stale=find(keyboard,"纠 你好");assertNotNull(stale);
            input(type);stale.performClick();assertNull(find(keyboard,"纠 你好"));
        }
        assertEquals(0,ime.attempts);
    }
    @Test public void chatInitialsMixedAndPrefix()throws Exception{
        ChatPhrases chat=(ChatPhrases)field("chat").get(ime);
        assertNotNull("chat.tsv",chat);
        for(String code:new String[]{"wys","woys","woye"}){
            assertEquals("我也是",chat.suggest(code,"").get(0));
            assertTrue(chat.suggest(Decoder.digits(code),"").size()<=2);
            assertFalse(chat.suggest(code,"我也是").contains("我也是"));
            assertTrue(chat.suggest(code,"").size()<=2);
        }
        assertEquals("路上注意安全",chat.suggest("579927","").get(0));
        assertEquals("谢谢你",chat.suggest("9439","").get(0));
        assertTrue(chat.suggest("wo","").isEmpty());
        assertFalse(chat.suggest("woyeshi","").contains("我也是"));
        for(boolean nine:new boolean[]{false,true}){
            input(InputType.TYPE_CLASS_TEXT);
            if(nine){press("九键");digits(Decoder.digits("lszyaq"));}
            else spell("lszyaq");
            ime.reject=true;press("续 路上注意安全");
            assertEquals("",ime.output.toString());
            assertEquals(nine?Decoder.digits("lszyaq"):"lszyaq",field("code").get(ime));
            ime.reject=false;press("续 路上注意安全");
            assertEquals("路上注意安全",ime.output.toString());
            assertEquals("",field("code").get(ime));
            ime.output.setLength(0);
        }
    }
    @Test public void unfinishedFinalSyllableIsTapOnly()throws Exception{
        String keys="wanshangyiqichif",text="晚上一起吃饭",label="续 "+text;
        for(boolean nine:new boolean[]{false,true}){
            input(InputType.TYPE_CLASS_TEXT);
            if(nine){press("九键");digits(Decoder.digits(keys));}
            else spell(keys);
            TextView offer=find(keyboard,label);assertNotNull(offer);
            assertEquals("补全为 "+text,offer.getContentDescription());
            keyboard.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),
                             View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.AT_MOST));
            keyboard.layout(0,0,1080,keyboard.getMeasuredHeight());
            assertEquals(0,offer.getLayout().getEllipsisCount(0));
            assertTrue(offer.getWidth()>=offer.getPaint().measureText(label));
            assertEquals("",ime.output.toString());
            press(label);assertEquals(text,ime.output.toString());
            assertEquals("",field("code").get(ime));
            offer.performClick();assertEquals(text,ime.output.toString());
            ime.output.setLength(0);
        }
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("private",true).commit();
        input(InputType.TYPE_CLASS_TEXT);digits(Decoder.digits(keys));
        assertNull(find(keyboard,label));
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("private",false).commit();
    }
    @Test public void chatKeepsSpaceAndRespectsPrivacy()throws Exception{
        String label="续 路上注意安全";
        spell("lszyaq");
        TextView stale=find(keyboard,label);assertNotNull(stale);
        press("语燕  ·  空格");
        assertNotEquals("路上注意安全",ime.output.toString());
        String normal=ime.output.toString();
        stale.performClick();assertEquals(normal,ime.output.toString());
        android.content.SharedPreferences prefs=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        prefs.edit().putBoolean("chatHints",false).commit();
        input(InputType.TYPE_CLASS_TEXT);spell("lszyaq");assertNull(find(keyboard,label));
        prefs.edit().putBoolean("chatHints",true).putBoolean("private",true).commit();
        input(InputType.TYPE_CLASS_TEXT);spell("lszyaq");assertNull(find(keyboard,label));
        prefs.edit().putBoolean("private",false).commit();
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        input(InputType.TYPE_CLASS_TEXT);spell("lszyaq");assertNull(find(keyboard,label));
    }
    private void idiomPrefix(boolean nine){
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit()
            .putBoolean("nine",nine).putString("phrases","hl 画龙").commit();
        input(InputType.TYPE_CLASS_TEXT);
        if(nine)digits(Decoder.digits("hl"));else spell("hl");
        press("画龙");
    }
    @Test public void idiomTailAcceptsOnlyOneExplicitTap()throws Exception{
        for(boolean nine:new boolean[]{false,true}){
            idiomPrefix(nine);
            TextView idle=find(keyboard,"续 点睛");assertNotNull(idle);
            assertEquals("画龙",ime.output.toString());
            if(nine)digits(Decoder.digits("di"));else spell("di");
            idle.performClick();assertEquals("画龙",ime.output.toString());
            TextView typed=find(keyboard,"续 点睛");assertNotNull(typed);
            assertEquals("续写 点睛",typed.getContentDescription());
            ime.reject=true;typed.performClick();
            assertEquals("画龙",ime.output.toString());
            assertEquals(nine?Decoder.digits("di"):"di",field("code").get(ime));
            ime.reject=false;typed.performClick();typed.performClick();
            assertEquals("画龙点睛",ime.output.toString());
            assertEquals("",field("code").get(ime));
            ime.output.setLength(0);
        }
    }
    @Test public void idiomSpaceAndSentenceBoundaries()throws Exception{
        idiomPrefix(false);press("续 点睛");
        assertEquals("画龙点睛",ime.output.toString());
        ime.output.setLength(0);idiomPrefix(false);
        press("语燕  ·  空格");assertEquals("画龙 ",ime.output.toString());
        assertNull(find(keyboard,"续 点睛"));
        ime.output.setLength(0);idiomPrefix(false);spell("di");
        String first=((Decoder.Word)((java.util.List<?>)field("choices").get(ime)).get(0)).text;
        press("语燕  ·  空格");assertEquals("画龙"+first,ime.output.toString());
        idiomPrefix(false);press("，");spell("di");assertNull(find(keyboard,"续 点睛"));
        idiomPrefix(false);spell("xu");assertNull(find(keyboard,"续 点睛"));
        idiomPrefix(false);press("中");assertNull(find(keyboard,"续 点睛"));
    }
    @Test public void idiomRejectsStaleContextAndPrivateFields()throws Exception{
        String label="续 点睛";
        idiomPrefix(false);
        TextView stale=find(keyboard,label);assertNotNull(stale);
        ime.onUpdateSelection(2,2,0,0,-1,-1);
        stale.performClick();assertEquals("画龙",ime.output.toString());
        assertNull(find(keyboard,label));
        SharedPreferences settings=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        for(int type:new int[]{InputType.TYPE_CLASS_TEXT,InputType.TYPE_CLASS_PHONE,
                InputType.TYPE_CLASS_NUMBER,InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS}){
            idiomPrefix(false);stale=find(keyboard,label);assertNotNull(stale);
            int writes=ime.attempts;
            input(type);stale.performClick();
            assertEquals(writes,ime.attempts);assertNull(find(keyboard,label));
        }
        idiomPrefix(false);stale=find(keyboard,label);
        settings.edit().putBoolean("private",true).commit();
        int writes=ime.attempts;stale.performClick();assertEquals(writes,ime.attempts);
        settings.edit().putBoolean("private",false).putBoolean("suggest",false).commit();
        idiomPrefix(false);assertNull(find(keyboard,label));
        settings.edit().putBoolean("suggest",true).commit();
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        input(InputType.TYPE_CLASS_TEXT);spell("hl");assertNull(find(keyboard,"画龙"));
        assertNull(find(keyboard,label));
    }
    @Test public void changeWordBoundaryAndKeepOtherWords()throws Exception{
        Decoder model=(Decoder)field("model").get(ime);
        for(boolean nine:new boolean[]{false,true}){
            String code=nine?Decoder.digits("woxianqu"):"woxianqu";
            Decoder.Word start=new Decoder.Word("我先去","wo'xian'qu",0,code.length(),false);
            WordEditor draft=new WordEditor(code,"wo",start);
            draft.selected=1;
            WordEditor.Option split=null;
            for(WordEditor.Option item:draft.choices(model).phrases)
                if(item.preview.equals("我西安去"))split=item;
            assertNotNull(split);draft.replace(split);
            assertEquals("wo'xi'an'qu",draft.result().spelling);
            assertEquals(code.length(),draft.result().used);
            draft.selected=2;
            WordEditor.Option merged=null;
            for(WordEditor.Option item:draft.choices(model).phrases)
                if(item.preview.equals(start.text))merged=item;
            assertNotNull(merged);draft.replace(merged);
            assertFalse(draft.changed());assertEquals(start.spelling,draft.result().spelling);
            WordEditor locked=new WordEditor(code,"wo'xian",start);
            locked.selected=1;
            for(WordEditor.Option item:locked.choices(model).phrases){
                assertNotEquals("我西安去",item.preview);
                assertTrue(item.spelling.startsWith("wo'xian"));
            }
        }
    }
    @Test public void quickSubmitWaitsForEditorAndCanRetry(){
        spell("zhengming");press("改字","证明 → 正名");
        assertEquals("",ime.output.toString());
        ime.reject=true;press("上屏");
        assertEquals("",ime.output.toString());assertNotNull(find(keyboard,"上屏"));
        ime.reject=false;press("上屏");assertEquals("正名",ime.output.toString());
        assertNull(find(keyboard,"上屏"));
    }
    @Test public void revisedDraftCannotLeakIntoASecureEditor(){
        spell("tahenhao");press("改字","她");
        View stale=find(keyboard,"上屏");assertNotNull(stale);
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        assertTrue(stale.performClick());assertEquals("",ime.output.toString());
        assertNull(find(keyboard,"上屏"));
    }
    private TextView described(View v,String prefix){
        if(v instanceof TextView && String.valueOf(v.getContentDescription()).startsWith(prefix))return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup root=(ViewGroup)v;
            for(int i=0;i<root.getChildCount();i++){
                TextView key=described(root.getChildAt(i),prefix);
                if(key!=null)return key;
            }
        }
        return null;
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk={35},qualifiers="zh-rCN-w393dp-h844dp-port-xhdpi")
    public void allTwentySentencesCanBeReadAndChosen()throws Exception{
        press("九键");digits(Decoder.digits("jintianwanshanghuijiachifan"));press("⌄");
        keyboard.measure(View.MeasureSpec.makeMeasureSpec(786,View.MeasureSpec.EXACTLY),
                         View.MeasureSpec.makeMeasureSpec(1688,View.MeasureSpec.AT_MOST));
        keyboard.layout(0,0,786,keyboard.getMeasuredHeight());
        for(int i=1;i<=20;i++){
            if(i%5==1)press(i+"–"+(i+4));
            TextView item=described(keyboard,"第 "+i+" 条候选 ");
            assertNotNull("candidate "+i,item);
            assertTrue(item.isClickable());
            assertNotNull(item.getLayout());
            for(int line=0;line<item.getLineCount();line++)
                assertEquals(0,item.getLayout().getEllipsisCount(line));
            View row=(View)item.getParent(),list=(View)row.getParent(),viewport=(View)list.getParent();
            assertTrue("start "+i,row.getTop()>=viewport.getScrollY());
            assertTrue("end "+i,row.getBottom()<=viewport.getScrollY()+viewport.getHeight());
        }
        TextView last=described(keyboard,"第 20 条候选 ");
        String expected=last.getText().toString();
        assertTrue(last.performClick());assertEquals(expected,ime.output.toString());
    }
    @Test public void editTheSelectedRowRatherThanTheFirst()throws Exception{
        spell("jintianwanshanghuijiachifan");press("⌄");
        java.util.List<?> words=(java.util.List<?>)field("choices").get(ime);
        Decoder.Word first=(Decoder.Word)words.get(0);
        press(first.spelling.replace('\'',' '));
        assertNotNull(find(keyboard,"1–5"));
        TextView second=described(keyboard,"第 2 条候选 ");
        String expected=second.getText().toString();
        assertTrue(described(keyboard,"修改第 2 条候选 ").performClick());
        for(int i=0;i<expected.length();i++)
            assertNotNull(described(keyboard,"第"+(i+1)+"字 "+expected.charAt(i)+"，点按替换"));
        press("返回");assertEquals("",ime.output.toString());
    }

    private Decoder.Word synthetic(String text,String py,boolean nine){
        String letters=py.replace("'","");
        return new Decoder.Word(text,py,0,letters.length(),false);
    }
    @Test public void confirmedPhrasesEmbedWithoutOverwritingAnUncertainFirst(){
        for(boolean nine:new boolean[]{false,true}){
            String code=nine?Decoder.digits("zhengming"):"zhengming";
            String sentence=nine?Decoder.digits("zhengminghezhengming"):"zhengminghezhengming";
            Decoder.Word name=synthetic("郑明","zheng'ming",nine);
            Decoder.Word plain=synthetic("证明和证明","zheng'ming'he'zheng'ming",nine);
            PersonalWords terms=new PersonalWords();
            java.util.ArrayList<Decoder.Word> choices=new java.util.ArrayList<>();
            choices.add(plain);
            assertTrue(terms.learn(code,name));
            assertEquals("郑明和郑明",terms.embed(sentence,choices).text);
            assertSame(plain,choices.get(0));
            assertTrue(terms.learn(code,name));
            PersonalWords loaded=new PersonalWords();loaded.load(terms.save(),terms.readings());
            assertSame(loaded.embed(sentence,choices),choices.get(0));
            assertSame(plain,choices.get(1));assertEquals(2,choices.size());
            loaded.remove(code);assertEquals(0,loaded.size());assertEquals("",loaded.readings());
            PersonalWords old=new PersonalWords();old.load(terms.save());
            assertNull(old.embed(sentence,choices));
        }
        PersonalWords terms=new PersonalWords();
        String code=Decoder.digits("liming");
        assertTrue(terms.learn(code,synthetic("李明","li'ming",true),true));
        java.util.ArrayList<Decoder.Word> choices=new java.util.ArrayList<>();
        choices.add(synthetic("我理秘密","wo'li'mi'mi",true));
        assertEquals("我李明",terms.embed(Decoder.digits("woliming"),choices).text);
        assertEquals("我理秘密",choices.get(0).text);
    }
    @Test public void rememberOnlyTheSelectedRangeAndRestoreOriginal()throws Exception{
        SharedPreferences prefs=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        prefs.edit().putBoolean("memory",false).putBoolean("learnWords",true).commit();
        input(InputType.TYPE_CLASS_TEXT);
        spell("zhengmingjintianqugongsi");
        press("改字","郑","记词","郑","明","记住这个词");
        SharedPreferences store=ime.getSharedPreferences("learned",Context.MODE_PRIVATE);
        String before=store.getString("words","");
        assertEquals("zhengming\t郑明\n",before);
        assertEquals("",ime.output.toString());
        press("上屏");assertEquals("郑明今天去公司",ime.output.toString());
        assertEquals(before,store.getString("words",""));
        input(InputType.TYPE_CLASS_TEXT);spell("zhengmingjintianqugongsi");
        assertNotNull(find(keyboard,"已学 · 还原"));
        press("已学 · 还原","语燕  ·  空格");
        assertEquals("郑明今天去公司证明今天去公司",ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT);spell("zhengmingjintianqugongsi");press("改字","记词");
        View stale=described(keyboard,"选词第1字 ");assertNotNull(stale);
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        input(InputType.TYPE_CLASS_TEXT);assertTrue(stale.performClick());
        assertNull(field("learned").get(ime));
        spell("zhengmingjintianqugongsi");press("改字");assertNull(find(keyboard,"记词"));
        assertEquals(before,store.getString("words",""));
    }
    @Test public void linkedChangesPreviewAndUndoAsOneStep(){
        spell("tashita");press("改字","她","同改 1 处");
        assertEquals("",ime.output.toString());assertNotNull(find(keyboard,"她是她"));
        press("撤回上步");assertNotNull(find(keyboard,"她是他"));
        press("同改 1 处","完成","撤销");assertNotNull(find(keyboard,"他是他"));
        press("改字","她","同改 1 处","上屏");assertEquals("她是她",ime.output.toString());
        assertEquals(1,ime.attempts);
    }
    @Test public void manualEditsNeverOverwrittenByACombinedPreview()throws Exception{
        Decoder model=(Decoder)field("model").get(ime);
        String text="他和他和他",py="ta'he'ta'he'ta",code=py.replace("'","");
        Decoder.Word w=synthetic(text,py,false);
        WordEditor draft=new WordEditor(code,"",w);
        draft.selected=0;
        for(WordEditor.Option item:draft.choices(model).singles)if(item.after.equals("它")){draft.replace(item);break;}
        assertEquals("它和他和他",draft.text());
        draft.selected=2;
        for(WordEditor.Option item:draft.choices(model).singles)if(item.after.equals("她")){draft.replace(item);break;}
        assertEquals("它和她和他",draft.text());
        java.util.List<WordEditor.Link> links=draft.links(java.util.Collections.singletonList(w));
        assertFalse(links.isEmpty());
        for(WordEditor.Link link:links)assertTrue(link.text.startsWith("它和她"));
        draft.apply(links.get(0));assertEquals("它和她和她",draft.text());
        draft.undo();assertEquals("它和她和他",draft.text());
        draft.undo();assertEquals("它和他和他",draft.text());
    }
    @Test public void tapAnExpandedFirstCharacterDirectly()throws Exception{
        spell("zhengmingjintianqugongsi");press("⌄");
        TextView first=described(keyboard,"改首选第1字 ");assertNotNull(first);
        assertTrue(first.performClick());press("郑","上屏");
        assertEquals("郑明今天去公司",ime.output.toString());
    }

    @Test public void forgetExactlyOneWordInSettings(){
        SharedPreferences store=ime.getSharedPreferences("learned",Context.MODE_PRIVATE);
        store.edit().putString("words","liming\t李明\nzhengming\t郑明\n")
                .putString("readings","liming\tli'ming\t2\nzhengming\tzheng'ming\t3\n").commit();
        org.robolectric.android.controller.ActivityController<HomeActivity> home=
                Robolectric.buildActivity(HomeActivity.class).setup();
        try{
            TextView button=find(home.get().getWindow().getDecorView(),"管理已记住的词");
            assertTrue(button.performClick());
            android.app.AlertDialog picker=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            android.widget.ListView list=picker.getListView();
            assertEquals(2,list.getCount());
            assertTrue(list.getItemAtPosition(0).toString().contains("郑明"));
            assertTrue(list.performItemClick(null,0,0));
            android.app.AlertDialog confirm=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(confirm.getButton(DialogInterface.BUTTON_POSITIVE).performClick());
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("liming\t李明\n",store.getString("words",""));
            assertEquals("liming\tli'ming\t2\n",store.getString("readings",""));
        }finally{home.pause().stop().destroy();}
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
    private void spell(String letters){
        // A preedit chip may have the same label as a repeated initial.
        for(char ch:letters.toCharArray()){
            java.util.ArrayList<View> views=new java.util.ArrayList<>();
            keyboard.findViewsWithText(views,ch+"，长按",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertFalse("letter "+ch,views.isEmpty());
            assertTrue(views.get(0).performClick());
        }
    }
    @Test public void mixLatinWordsAndFullPinyin()throws Exception{
        for(String[] example:new String[][]{
                {"github","GitHub"},{"wifi","WiFi"},{"pdf","PDF"},{"chatgpt","ChatGPT"},
                {"wifimima","WiFi密码"},{"dakaigithub","打开GitHub"},{"fasongpdfwenjian","发送PDF文件"}}){
            input(InputType.TYPE_CLASS_TEXT);
            spell(example[0]);
            assertEquals("",ime.output.toString());
            TextView offer=find(keyboard,example[1]);
            assertNotNull(example[0],offer);
            assertEquals("中英混输 "+example[1],offer.getContentDescription());
            assertFalse(offer.isLongClickable());
            assertTrue(offer.performClick());
            assertEquals(example[1],ime.output.toString());
            assertEquals("",field("code").get(ime));
            ime.output.setLength(0);
        }
        assertEquals(0,ime.textReads);
    }
    @Test public void mixLatinKeepsSpaceAndEnter()throws Exception{
        Decoder model=(Decoder)field("model").get(ime);
        String first=model.lookup("ai","","").get(0).text;
        spell("ai");assertNotNull(find(keyboard,"AI"));
        press("语燕  ·  空格");assertEquals(first,ime.output.toString());
        spell("github");press("换行");assertEquals(first+"github",ime.output.toString());
        spell("woaini");assertNull(find(keyboard,"我AI你"));press("我爱你");
        assertEquals(first+"github我爱你",ime.output.toString());
    }
    @Test public void mixLatinRejectsStaleAndPrivateEdits(){
        spell("github");TextView old=find(keyboard,"GitHub");assertNotNull(old);
        ime.reject=true;press("GitHub");assertEquals(1,ime.attempts);
        ime.reject=false;press("GitHub");assertEquals("GitHub",ime.output.toString());
        old.performClick();assertEquals(2,ime.attempts);
        spell("wifi");TextView previous=find(keyboard,"WiFi");assertNotNull(previous);
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        previous.performClick();assertEquals(2,ime.attempts);
        assertNull(find(keyboard,"WiFi"));
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        spell("github");assertNull(find(keyboard,"GitHub"));
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        input(InputType.TYPE_CLASS_TEXT);spell("pdf");assertNull(find(keyboard,"PDF"));
        ime.info.imeOptions=0;input(InputType.TYPE_CLASS_TEXT);
        press("隐私");spell("wifi");assertNull(find(keyboard,"WiFi"));
        assertEquals(0,ime.textReads);
    }
    @Test public void optionalTermsSupportBothKeyboardsAndInitials(){
        SharedPreferences settings=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        assertFalse(settings.getBoolean("tech",false));
        settings.edit().putBoolean("tech",true).putBoolean("office",true)
                .putBoolean("engineering",true).commit();
        input(InputType.TYPE_CLASS_TEXT);
        spell("zzyljz");press("自注意力机制");
        input(InputType.TYPE_CLASS_TEXT);
        spell("xiangmujindu");press("项目进度");
        input(InputType.TYPE_CLASS_TEXT);
        press("九键");digits(Decoder.digits("dianqiyuanlitu"));press("电气原理图");
        input(InputType.TYPE_CLASS_TEXT);
        digits(Decoder.digits("sdxx"));press("深度学习");
        assertEquals("自注意力机制项目进度电气原理图深度学习",ime.output.toString());
    }
    @Test public void enabledTermsCanAppearInsideSentences()throws Exception{
        Decoder d=(Decoder)field("model").get(ime);
        TermLexicon lex=new TermLexicon(ime.getAssets().open("terms.tsv"));
        for(String keys:new String[]{"shenduxuexi","sdxx",Decoder.digits("shenduxuexi"),Decoder.digits("sdxx")}){
            Decoder.Word term=lex.lookup(d,keys,"","",TermLexicon.TECH).stream()
                    .filter(w->w.text.equals("深度学习")).findFirst().get();
            assertTrue(lex.lexical(keys,term,TermLexicon.TECH));
            assertFalse(lex.lexical(keys,term,TermLexicon.OFFICE));
            assertFalse(lex.lexical(keys+"a",term,TermLexicon.TECH));
        }
        String code="woxueshenduxuexile";
        for(String keys:new String[]{code,Decoder.digits(code)}){
            java.util.List<Decoder.Word> choices=lex.lookup(d,keys,"","",TermLexicon.TECH);
            assertFalse(lex.lexical(keys,choices.stream().filter(w->w.text.equals("我学深度学习了")).findFirst().get(),TermLexicon.TECH));
            assertTrue(choices.stream().limit(3).anyMatch(w->w.text.equals("我学深度学习了")&&w.used==keys.length()));
        }
        // The same key sequence is independent of the on/off state of another group.
        assertEquals(d.lookup("zzyljz","","").toString(),
                lex.lookup(d,"zzyljz","","",TermLexicon.OFFICE).toString());
        assertEquals(d.lookup("7399","","").get(0).text,lex.lookup(d,"7399","","",7).get(0).text);
    }
    private Field field(String name)throws Exception{
        Field f=YuyanIME.class.getDeclaredField(name);f.setAccessible(true);return f;
    }
    @Test public void editCharactersKeepsTheRestAndWaitsForConfirmation(){
        spell("tahenhao");press("改字","他","她","完成");
        assertNotNull(find(keyboard,"她很好"));assertEquals("",ime.output.toString());
        press("撤销");assertNotNull(find(keyboard,"他很好"));
        press("改字","他","她","完成","她很好");
        assertEquals("她很好",ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT);press("九键");digits(Decoder.digits("tahenhao"));
        press("纠音","他","她","完成");
        assertEquals("她很好",ime.output.toString());
        press("她很好");assertEquals("她很好她很好",ime.output.toString());
    }
    @Test public void explicitShortWordsPersistOnlyWithPermission()throws Exception{
        SharedPreferences settings=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        SharedPreferences store=ime.getSharedPreferences("learned",Context.MODE_PRIVATE);
        assertFalse(settings.getBoolean("learnWords",false));
        settings.edit().putBoolean("memory",false).commit();
        input(InputType.TYPE_CLASS_TEXT);spell("huifu");press("恢复");assertFalse(store.contains("words"));
        settings.edit().putBoolean("learnWords",true).commit();
        input(InputType.TYPE_CLASS_TEXT);spell("huifu");press("语燕  ·  空格");assertFalse(store.contains("words"));
        input(InputType.TYPE_CLASS_TEXT);spell("huifu");ime.reject=true;
        press("恢复");assertFalse(store.contains("words"));ime.reject=false;
        press("恢复");String saved=store.getString("words","");
        assertEquals("huifu\t恢复\n",saved);
        input(InputType.TYPE_CLASS_TEXT);spell("huifu");press("语燕  ·  空格");
        assertTrue(ime.output.toString().endsWith("恢复恢复"));
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        input(InputType.TYPE_CLASS_TEXT);assertNull(field("learned").get(ime));
        spell("huifu");press("回复");assertEquals(saved,store.getString("words",""));
        ime.info.imeOptions=0;
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        assertNull(field("learned").get(ime));assertEquals(saved,store.getString("words",""));
        input(InputType.TYPE_CLASS_TEXT);press("隐私");assertNull(field("learned").get(ime));
        spell("huifu");press("回复");assertEquals(saved,store.getString("words",""));
        settings.edit().putBoolean("private",false).putBoolean("learnWords",false).commit();
        input(InputType.TYPE_CLASS_TEXT);assertNull(field("learned").get(ime));
        assertEquals(saved,store.getString("words",""));
    }
    private SharedPreferences startTwoPicks(boolean nine){
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("memory",false)
            .putBoolean("suggest",false).putBoolean("nine",nine)
            .putBoolean("learnWords",true).putBoolean("learnTwice",true).commit();
        input(InputType.TYPE_CLASS_TEXT);
        return ime.getSharedPreferences("learned",Context.MODE_PRIVATE);
    }
    @Test public void learnTwiceRequiresTwoManualChoicesOnBothLayouts(){
        for(boolean nine:new boolean[]{false,true}){
            SharedPreferences store=startTwoPicks(nine);
            String keys=nine?"64426":"nihao";
            if(nine)digits(keys);else spell(keys);
            press("语燕  ·  空格");
            if(nine)digits(keys);else spell(keys);
            ime.reject=true;press("你好");ime.reject=false;press("你好");
            assertTrue(store.getAll().isEmpty());
            if(nine)digits("744");else spell("huifu");
            press(nine?"是":"恢复");
            assertTrue(store.getAll().isEmpty());
            if(nine)digits(keys);else spell(keys);
            press("你好");
            assertEquals(keys+"\t你好\n",store.getString("words",""));
            assertEquals(keys+"\tni'hao\t2\n",store.getString("readings",""));
            store.edit().clear().commit();
        }
    }
    @Test public void learnTwiceRestartsOnDifferentWordAndProtectsSavedPreference(){
        SharedPreferences store=startTwoPicks(false);
        for(String word:new String[]{"恢复","回复","恢复"}){
            spell("huifu");press(word);assertTrue(store.getAll().isEmpty());
        }
        spell("huifu");press("恢复");
        assertEquals("huifu\t恢复\n",store.getString("words",""));
        spell("huifu");press("回复");
        assertEquals("huifu\t恢复\n",store.getString("words",""));
        spell("huifu");press("回复");
        assertEquals("huifu\t回复\n",store.getString("words",""));
    }
    @Test public void learnTwiceDropsPendingOnSessionPrivacySettingsAndReset(){
        SharedPreferences store=startTwoPicks(false);
        SharedPreferences settings=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        spell("huifu");press("恢复");
        input(InputType.TYPE_CLASS_TEXT);spell("huifu");press("恢复");
        assertTrue(store.getAll().isEmpty());
        press("隐私","隐私中");spell("huifu");press("恢复");
        assertTrue(store.getAll().isEmpty());
        settings.edit().putBoolean("learnTwice",false).commit();
        settings.edit().putBoolean("learnTwice",true).commit();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        spell("huifu");press("恢复");assertTrue(store.getAll().isEmpty());
        settings.edit().putInt("resetVersion",1).commit();
        spell("huifu");press("恢复");assertTrue(store.getAll().isEmpty());
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        input(InputType.TYPE_CLASS_TEXT);
        for(int i=0;i<2;i++){spell("huifu");press("恢复");}
        assertTrue(store.getAll().isEmpty());
    }
    @Test public void learnTwiceKeepsExplicitNamesAndPinsImmediate(){
        SharedPreferences store=startTwoPicks(false);
        spell("huifu");assertTrue(find(keyboard,"恢复").performLongClick());
        assertEquals("恢复",ime.getSharedPreferences("pins",Context.MODE_PRIVATE).getString("26/huifu",""));
        press("恢复");assertTrue(store.getAll().isEmpty());
        spell("zhengmingjintianqugongsi");
        press("改字","郑","记词","郑","明","记住这个词");
        assertEquals("zhengming\t郑明\n",store.getString("words",""));
        assertEquals("zhengming\tzheng'ming\t3\n",store.getString("readings",""));
    }
    @Test public void learnTwiceBoundedAndNeverSerializesPending(){
        PersonalWords words=new PersonalWords();
        for(int i=0;i<33;i++){
            String a=""+(char)('a'+i/26),b=""+(char)('a'+i%26);
            assertFalse(words.learnChoice(a+b,new Decoder.Word("语燕",a+"'"+b,0,2,false),true));
        }
        assertEquals("",words.save());assertEquals("",words.readings());
        Decoder.Word first=new Decoder.Word("语燕","a'a",0,2,false);
        assertFalse(words.learnChoice("aa",first,true));
        words.clear();assertFalse(words.learnChoice("aa",first,true));
        assertTrue(words.learnChoice("aa",first,true));
        assertEquals("aa\t语燕\n",words.save());
    }
    @Test public void learnTwiceSwitchDefaultsOff(){
        org.robolectric.android.controller.ActivityController<HomeActivity> home=
                Robolectric.buildActivity(HomeActivity.class).setup();
        try{
            android.widget.Switch toggle=(android.widget.Switch)find(home.get().getWindow().getDecorView(),"选两次再记");
            assertNotNull(toggle);assertFalse(toggle.isChecked());toggle.performClick();assertTrue(toggle.isChecked());
            SharedPreferences settings=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
            assertTrue(settings.getBoolean("learnTwice",false));assertFalse(settings.getBoolean("learnWords",false));
        }finally{home.pause().stop().destroy();}
    }
    @Test public void boundedLearningCannotInjectUnavailableWords(){
        PersonalWords words=new PersonalWords();
        for(int i=0;i<270;i++){
            String a="a"+(char)('a'+i/26),b="b"+(char)('a'+i%26);
            assertTrue(words.learn(a+b,new Decoder.Word("语燕",a+"'"+b,0,4,false)));
        }
        assertEquals(256,words.size());
        PersonalWords loaded=new PersonalWords();loaded.load(words.save());
        assertEquals(256,loaded.size());
        assertFalse(loaded.learn("abcd",new Decoder.Word("正文","ab'cd",0,2,false)));
        assertFalse(loaded.learn("abcd",new Decoder.Word("原文","abcd",0,4,false)));
        assertFalse(loaded.learn("1234",new Decoder.Word("1234","12'34",0,4,false)));
        assertFalse(loaded.promote("aaaa",new java.util.ArrayList<>()));
        loaded.clear();assertEquals("",loaded.save());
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
    private void atCursor(){
        ime.info.initialSelStart=ime.info.initialSelEnd=7;
        input(InputType.TYPE_CLASS_TEXT);
    }
    private void cursor(int from,int to){ime.onUpdateSelection(from,from,to,to,-1,-1);}
    private void eraseHello(){
        spell("nihao");press("你好");cursor(7,9);
        press("⌫","⌫");cursor(9,7);
    }
    @Test public void reselectAfterConfirmedDeletesOnly()throws Exception{
        atCursor();spell("nihao");press("语燕  ·  空格");cursor(7,9);
        press("⌫");cursor(9,8);assertNull(find(keyboard,"恢复拼音"));
        press("⌫");assertNull(find(keyboard,"恢复拼音"));
        cursor(8,7);
        TextView restore=find(keyboard,"恢复拼音");assertNotNull(restore);
        restore.performClick();restore.performClick();
        assertEquals("nihao",field("code").get(ime));
        assertEquals(5,field("caret").get(ime));
        assertTrue(field("expanded").getBoolean(ime));
        assertEquals(1,ime.attempts);assertEquals(4,ime.deleteEvents);assertEquals(0,ime.textReads);
        press("你");assertEquals("hao",field("code").get(ime));
    }
    @Test public void reselectLockedNineKeysAndLongSpelling()throws Exception{
        atCursor();press("九键");digits("64426");press("ni","hao","你好");cursor(7,9);
        press("⌫","⌫");cursor(9,7);press("恢复按键");
        assertEquals("64426",field("code").get(ime));
        assertEquals("ni'hao",field("filter").get(ime));
        press("×","26 键");
        ime.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putBoolean("tech",true).commit();
        atCursor();spell("zzyljz");press("自注意力机制");cursor(7,13);
        for(int i=0;i<6;i++)press("⌫");
        cursor(13,7);press("恢复拼音");
        assertEquals("zzyljz",field("code").get(ime));
        assertEquals(2,ime.attempts);assertEquals(16,ime.deleteEvents);
        atCursor();press("n","i","分词","h","a","o","你好");cursor(7,9);
        press("⌫","⌫");cursor(9,7);press("恢复拼音");
        assertEquals("ni'hao",field("code").get(ime));
    }
    @Test public void reselectRejectsMovesSelectionsAndUnconfirmedCommits()throws Exception{
        atCursor();spell("nihao");press("你好","⌫","⌫");cursor(7,9);cursor(9,7);
        assertNull(find(keyboard,"恢复拼音"));
        atCursor();spell("nihao");press("你好");cursor(7,9);
        press("⌫");cursor(9,7);press("⌫");assertNull(find(keyboard,"恢复拼音"));
        atCursor();eraseHello();TextView stale=find(keyboard,"恢复拼音");assertNotNull(stale);
        cursor(7,8);cursor(8,7);stale.performClick();assertEquals("",field("code").get(ime));
        atCursor();eraseHello();ime.onUpdateSelection(7,7,7,8,-1,-1);
        assertNull(find(keyboard,"恢复拼音"));
        atCursor();eraseHello();slide(-1);assertNull(find(keyboard,"恢复拼音"));
        atCursor();spell("nihao");press("你好");cursor(7,9);
        cursor(9,7);assertNull(field("reselect").get(ime)); // editor undo without keyboard deletes
        atCursor();eraseHello();ime.onKeyDown(KeyEvent.KEYCODE_Z,new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_Z));
        assertNull(find(keyboard,"恢复拼音"));
    }
    @Test public void reselectRejectsPrivateAndStaleButtons()throws Exception{
        atCursor();eraseHello();TextView stale=find(keyboard,"恢复拼音");assertNotNull(stale);
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        stale.performClick();assertEquals("",field("code").get(ime));assertNull(find(keyboard,"恢复拼音"));
        atCursor();eraseHello();stale=find(keyboard,"恢复拼音");
        SharedPreferences settings=ime.getSharedPreferences("settings",Context.MODE_PRIVATE);
        settings.edit().putBoolean("private",true).commit();
        stale.performClick();assertEquals("",field("code").get(ime));
        atCursor();eraseHello();assertNull(find(keyboard,"恢复拼音"));
        settings.edit().putBoolean("private",false).commit();
        ime.info.imeOptions=EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        atCursor();eraseHello();assertNull(find(keyboard,"恢复拼音"));
        ime.info.imeOptions=0;atCursor();eraseHello();stale=find(keyboard,"恢复拼音");
        atCursor();eraseHello();stale.performClick();assertEquals("",field("code").get(ime));
        assertNotNull(find(keyboard,"恢复拼音"));
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        eraseHello();assertNull(find(keyboard,"恢复拼音"));
        atCursor();idiomPrefix(false);assertNull(field("reselect").get(ime)); // custom phrase
    }
    @Test public void reselectExpiresAndNeverInterceptsNewInput()throws Exception{
        atCursor();eraseHello();TextView stale=find(keyboard,"恢复拼音");assertNotNull(stale);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6));
        stale.performClick();assertEquals("",field("code").get(ime));assertNull(find(keyboard,"恢复拼音"));
        atCursor();spell("nihao");press("你好");cursor(7,9);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(16));
        press("⌫","⌫");cursor(9,7);assertNull(find(keyboard,"恢复拼音"));
        atCursor();eraseHello();press("×");assertNull(find(keyboard,"恢复拼音"));
        atCursor();eraseHello();stale=find(keyboard,"恢复拼音");
        spell("shi");stale.performClick();assertEquals("shi",field("code").get(ime));
        atCursor();eraseHello();press("语燕  ·  空格");
        assertTrue(ime.output.toString().endsWith(" "));assertNull(find(keyboard,"恢复拼音"));
    }
    @Test public void reselectExcludesHoldExtraDeleteAndFailedCommit()throws Exception{
        atCursor();ime.reject=true;spell("nihao");press("你好");assertNull(field("reselect").get(ime));
        ime.reject=false;press("你好");cursor(7,9);
        assertTrue(find(keyboard,"⌫").performLongClick());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(70));
        cursor(9,7);assertNull(find(keyboard,"恢复拼音"));
        atCursor();eraseHello();press("⌫");assertNull(find(keyboard,"恢复拼音"));
        atCursor();spell("nihao");press("你好");cursor(7,9);spell("s");press("⌫","⌫","⌫");
        cursor(9,7);assertNull(find(keyboard,"恢复拼音"));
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
    @Test public void punctuationShortAndLongPressBothLayouts(){
        for(boolean nine:new boolean[]{false,true}){
            if(nine)press("九键");
            // The nine-key side rail has a second short-only comma.
            TextView comma=described(keyboard,"逗号，"),period=find(keyboard,"。");
            assertNotNull(comma);
            assertEquals("逗号，长按输入顿号",comma.getContentDescription());
            assertEquals("句号，长按输入半角点",period.getContentDescription());
            assertTrue(comma.performClick());press("。","1");
            assertTrue(period.performLongClick());press("2");
            assertTrue(comma.performLongClick());
            if(nine)digits("64426");else spell("nihao");
            assertTrue(period.performLongClick());
            assertEquals("，。1.2、你好.",ime.output.toString());
            ime.output.setLength(0);
        }
    }
    @Test public void punctuationDoesNotChangeEnglishNumericOrPasswords(){
        TextView comma=find(keyboard,"，"),period=find(keyboard,"。");
        press("中");
        assertFalse(find(keyboard,",").isLongClickable());
        assertFalse(find(keyboard,".").isLongClickable());
        press(",",".");comma.performLongClick();
        input(InputType.TYPE_CLASS_NUMBER);
        assertFalse(find(keyboard,".").isLongClickable());press(".");
        input(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        assertFalse(find(keyboard,",").isLongClickable());
        assertFalse(find(keyboard,".").isLongClickable());
        period.performLongClick();press(",",".");
        assertEquals(",..,.",ime.output.toString());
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
        for(Skin s:new Skin[]{Skin.VIOLET,Skin.LIGHT,Skin.CELADON,Skin.DARK,Skin.PEAKS,Skin.ORBIT,Skin.PALACE,Skin.MIST,Skin.PIXEL,Skin.BAMBOO,Skin.SYSTEM}){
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
    @Test public void nineKeyVowelSplitOnlyOnExpansion()throws Exception{
        press("九键");
        String reading="huijiageitadao",split="回家给他打哦";
        digits(Decoder.digits(reading));
        java.util.List<?> ordinary=(java.util.List<?>)field("choices").get(ime);
        String first=((Decoder.Word)ordinary.get(0)).text;
        String page=ordinary.subList(0,5).toString();
        assertNull(find(keyboard,split));
        press("⌄");
        assertEquals(page,((java.util.List<?>)field("choices").get(ime)).subList(0,5).toString());
        assertNotNull(find(keyboard,split));assertEquals("",ime.output.toString());
        press("⌃");assertNull(find(keyboard,split));
        press("语燕  ·  空格");assertEquals(first,ime.output.toString());
        input(InputType.TYPE_CLASS_TEXT);digits(Decoder.digits(reading));press("⌄",split);
        assertEquals(first+split,ime.output.toString());assertEquals("",field("code").get(ime));
    }
    @Test public void nineKeyVowelSplitHonoursLocksAndBoundaries()throws Exception{
        Decoder decoder=(Decoder)field("model").get(ime);
        for(String raw:new String[]{"nihao","nihaoa","xiexienio","wanshangdianhua","womenyihuiquxian"}){
            String code=Decoder.digits(raw);
            assertNull(raw,decoder.finalVowelSplit(code,decoder.lookup(code,"","")));
        }
        String code=Decoder.digits("huijiageitadao");
        java.util.List<Decoder.Word> words=decoder.lookup(code,"","");
        Decoder.Word split=decoder.finalVowelSplit(code,words);
        assertNotNull(split);assertEquals("hui'jia'gei'ta'da'o",split.spelling);
        assertEquals(code,Decoder.digits(split.spelling));assertEquals(code.length(),split.used);
        assertEquals(words.toString(),decoder.lookup(code,"","").toString());
        assertNull(decoder.finalVowelSplit(code,decoder.lookup(code,"hui","")));
        decoder.clearPath();assertNull(decoder.finalVowelSplit(code,words));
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
