package io.github.wisdomjonothan.yuyan;

import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.inputmethodservice.InputMethodService;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public class YuyanIME extends InputMethodService {
    private static final int TYPE=0, NUM=1, MARK=2, EMOJI=3, EDIT=4, SKINS=5;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService loader=Executors.newSingleThreadExecutor();
    private final Map<String,String> phrases=new LinkedHashMap<>();
    private final Map<String,List<String>> digitPhrases=new HashMap<>();
    private final Map<String,String[]> symbols=new HashMap<>();
    private final List<Decoder.Word> choices=new ArrayList<>();
    private List<Decoder.Correction> repairs;
    private Decoder.Correction correction;
    private Decoder model;
    private TermLexicon terms;
    private ChatPhrases chat;
    private IdiomHints idioms;
    private int stripVersion;
    private PersonalWords learned;
    private VoiceDraft voice;
    private final SharedPreferences.OnSharedPreferenceChangeListener learningChanges=(settings,key)->{
        if(learned!=null)learned.clearPending();
        if(voice!=null && settings.getBoolean("private",false)){
            discardVoice();readSettings();refresh();
        }
    };
    private Decoder.Word personal;
    private boolean suppressPersonal;
    private WordEditor editing;
    private Decoder.Word revised;
    private boolean active;
    private int termMask,resetVersion;
    private SharedPreferences prefs,pins;
    private LinearLayout shell,board,body,strip,jumps;
    private String code="", filter="", previous="";
    private Skin skin,paintedSkin;
    // A null entry is an in-flight or failed request. Only the UI thread
    // touches the map, including when a decoded painting is delivered.
    private final EnumMap<Skin,Bitmap> paintings=new EnumMap<>(Skin.class);
    private int page=TYPE, bg,normal,aux,ink,quiet,mint,accent,actionKey,actionInk,keyHeight,caret;
    private boolean nine,chinese=true,upper,caps,secret,incognito,haptic,remember,suggest,dead,failed,expanded;
    private boolean numeric,landscape,forcedPrivate,asciiMarks;
    private int hand;
    private long lastShift, lastCommit;
    private int expectedSelection=-1;
    private int confirmedCursor=-1;
    private Reselect reselect;
    private final Runnable expireReselect=this::dismissReselect;

    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private ByteBuffer map(String name)throws IOException{
        try(AssetFileDescriptor f=getAssets().openFd(name);
            FileInputStream stream=new FileInputStream(f.getFileDescriptor())){
            return stream.getChannel().map(FileChannel.MapMode.READ_ONLY,f.getStartOffset(),f.getLength());
        }
    }
    private ChatPhrases loadChat(){
        try{return new ChatPhrases(getAssets().open("chat.tsv"));}
        catch(IOException e){
            android.util.Log.w("Yuyan","Optional chat phrases unavailable",e);return null;
        }
    }
    private IdiomHints loadIdioms(){
        try{return new IdiomHints(getAssets().open("idioms.tsv"));}
        catch(IOException e){
            android.util.Log.w("Yuyan","Optional idiom table unavailable",e);return null;
        }
    }
    private TermLexicon loadTerms() {
        try{return new TermLexicon(getAssets().open("terms.tsv"));}
        catch(IOException e){
            android.util.Log.w("Yuyan","Optional term pack unavailable",e);return null;
        }
    }
    public void onCreate(){
        super.onCreate();
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(learningChanges);
        pins=getSharedPreferences("pins",MODE_PRIVATE);
        loader.execute(()->{
            try{
                Decoder loaded=new Decoder(map("pinyin.yym"),map("joins.bin"),getAssets().open("syllables.txt"),getAssets().open("follow.tsv"));
                loaded.loadContext(getAssets().open("qwen-context.tsv"));
                try{loaded.loadLanguage(map("pairs.bin"));}
                catch(IOException e){android.util.Log.w("Yuyan","Optional language table unavailable",e);}
                try{loaded.loadTriples(map("triples.bin"));}
                catch(IOException e){android.util.Log.w("Yuyan","Optional phrase table unavailable",e);}
                try{
                    loaded.loadSentence(map("sentence.bin"));
                    loaded.loadAssociations(map("association.bin"));
                    loaded.loadGap(map("gap.bin"));
                    loaded.loadUsage(map("usage.bin"));
                }
                catch(IOException e){android.util.Log.w("Yuyan","Optional sentence model unavailable",e);}
                TermLexicon packs=loadTerms();
                ChatPhrases hints=loadChat();
                IdiomHints sayings=loadIdioms();
                for(char digit='2';digit<='9';digit++)loaded.lookup(String.valueOf(digit),"","");
                Map<String,String[]> extra=new HashMap<>();
                try(BufferedReader reader=new BufferedReader(new InputStreamReader(getAssets().open("symbols.tsv"),StandardCharsets.UTF_8))){
                    String s;
                    while((s=reader.readLine())!=null){
                        String[] a=s.split("\t");
                        if(!s.startsWith("#")&&a.length>1)extra.put(a[0],Arrays.copyOfRange(a,1,a.length));
                    }
                }
                handler.post(()->{if(!dead){model=loaded;terms=packs;chat=hints;idioms=sayings;symbols.putAll(extra);refresh();}});
            }catch(IOException|RuntimeException e){
                android.util.Log.w("Yuyan","Packaged lexicon unavailable",e);
                handler.post(()->{failed=true;if(!dead)refresh();});
            }
        });
    }
    public void onDestroy(){
        discardVoice();
        prefs.unregisterOnSharedPreferenceChangeListener(learningChanges);learned=null;
        dead=true;stopDelete();clearReselect();loader.shutdownNow();handler.removeCallbacksAndMessages(null);super.onDestroy();
    }
    public boolean onEvaluateFullscreenMode(){return false;}
    private void loadLearning() {
        learned=null;
        // Reads and writes use a separate store. Avoid opening it entirely for
        // a private editor, including a password or no-learning field.
        if(!active || incognito || secret || !prefs.getBoolean("learnWords",false))return;
        learned=new PersonalWords();
        SharedPreferences store=getSharedPreferences("learned",MODE_PRIVATE);
        learned.load(store.getString("words",""),store.getString("readings",""));
    }
    private boolean learningActive(){
        if(!active||incognito||secret||learned==null||!prefs.getBoolean("learnWords",false)||
                prefs.getBoolean("private",false))return false;
        int version=prefs.getInt("resetVersion",0);
        if(version!=resetVersion){
            resetVersion=version;loadLearning();if(model!=null)model.forget();
        }
        return learned!=null;
    }
    private void saveWords(){
        getSharedPreferences("learned",MODE_PRIVATE).edit()
                .putString("words",learned.save()).putString("readings",learned.readings()).apply();
    }
    private void rememberWord(WordEditor draft){
        if(editing!=draft||!learningActive())return;
        Decoder.Word selection=draft.word();
        if(selection==null)return;
        String letters=selection.spelling.replace("'","");
        String key=nine?Decoder.digits(letters):letters;
        if(!learned.learn(key,selection,true)){
            Toast.makeText(this,"请选择 2–6 个字，最长 24 键",Toast.LENGTH_SHORT).show();return;
        }
        saveWords();draft.stopNaming();
        Toast.makeText(this,"已记住选中的词，可在设置中单独删除",Toast.LENGTH_SHORT).show();
        refresh();
    }
    private void naming(LinearLayout lines,WordEditor draft){
        Decoder.Word word=draft.word();
        TextView hint=key(row(lines,keyHeight),word==null?
                (draft.anchor<0?"点上面的第一个字，再点末字":"再点另一端，选择 2–6 个字"):
                word.text+"   "+word.spelling.replace('\'',' '),1,17,bg,()->{});
        hint.setClickable(false);
        LinearLayout actions=row(lines,keyHeight);
        key(actions,"取消选词",1,16,aux,()->{
            if(draft==editing){draft.stopNaming();refresh();}
        });
        if(word!=null)key(actions,"记住这个词",1,16,actionKey,()->rememberWord(draft));
        TextView note=key(row(lines,keyHeight),"只保存选中部分及其拼音，限本机此键盘",1,14,bg,()->{});
        note.setClickable(false);
    }
    private void quickLetters(LinearLayout group,Decoder.Word word){
        for(int i=0;i<word.text.length();i++){
            int index=i;
            String letter=word.text.substring(i,i+1);
            TextView v=button(letter,17,ink,mint,()->editCandidate(word,index));
            v.setContentDescription("改首选第"+(index+1)+"字 "+letter);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(34),-1);
            lp.setMargins(0,dp(1),dp(2),dp(1));group.addView(v,lp);
        }
    }
    private void review(LinearLayout lines,WordEditor draft){
        LinearLayout confirm=row(lines,keyHeight);
        TextView preview=key(confirm,draft.text(),4,18,normal,()->{});
        preview.setMaxLines(2);preview.setClickable(false);
        highlight(preview,draft.original(),draft.text());
        key(confirm,"上屏",1,16,actionKey,()->commitDraft(draft));
        int count=0;
        for(WordEditor.Link link:draft.links(choices)){
            count++;
            LinearLayout offer=row(lines,keyHeight);
            Runnable combine=()->{
                if(draft!=editing||secret)return;
                draft.apply(link);drawStrip();drawKeys();
            };
            String tag=link.repeat?"同改 "+link.count+" 处":"再改 "+link.count+" 处";
            key(offer,tag,1,14,mint,combine);
            TextView suggestion=key(offer,link.text,3,17,normal,combine);
            suggestion.setMaxLines(2);highlight(suggestion,draft.text(),link.text);
            suggestion.setContentDescription(tag+"，预览 "+link.text);
        }
        if(count==0)key(row(lines,keyHeight),"点上方的字可以继续改",1,15,bg,()->{}).setClickable(false);
        LinearLayout actions=row(lines,keyHeight);
        key(actions,"撤回上步",1,15,aux,()->{
            if(draft==editing){draft.undo();drawStrip();drawKeys();}
        });
        key(actions,"放弃修改",1,15,aux,()->{
            if(draft==editing){clearRepairs();expanded=false;refresh();}
        });
    }

    private void readSettings(){
        nine=prefs.getBoolean("nine",false);
        remember=prefs.getBoolean("memory",true);
        suggest=prefs.getBoolean("suggest",true);
        haptic=prefs.getBoolean("haptic",true);
        skin=Skin.read(prefs);
        Configuration config=getResources().getConfiguration();
        Skin.Colors colors=skin.colors(config);
        bg=colors.base;normal=colors.key;aux=colors.tool;ink=colors.ink;quiet=colors.muted;
        mint=colors.selected;accent=colors.accent;actionKey=colors.action;actionInk=colors.onAction;
        landscape=config.orientation==Configuration.ORIENTATION_LANDSCAPE;
        keyHeight=landscape?40:prefs.getBoolean("large",false)?65:56;
        hand=landscape || config.screenWidthDp<352 || config.screenWidthDp>600?0:prefs.getInt("hand",0);
        incognito=forcedPrivate||prefs.getBoolean("private",false);
        termMask=(prefs.getBoolean("tech",false)?TermLexicon.TECH:0)
                |(prefs.getBoolean("office",false)?TermLexicon.OFFICE:0)
                |(prefs.getBoolean("engineering",false)?TermLexicon.ENGINEERING:0);
        int reset=prefs.getInt("resetVersion",0);
        if(reset!=resetVersion && model!=null)model.forget();
        resetVersion=reset;
        loadLearning();
        phrases.clear();digitPhrases.clear();
        if(!incognito)for(String row:prefs.getString("phrases","").split("\\r?\\n")){
            int i=row.indexOf(' ');
            if(i>0)phrases.put(row.substring(0,i),row.substring(i+1));
        }
        for(Map.Entry<String,String> entry:phrases.entrySet())
            digitPhrases.computeIfAbsent(Decoder.digits(entry.getKey()),k->new ArrayList<>()).add(entry.getValue());
        if(!remember || incognito)if(model!=null)model.forget();
    }
    public View onCreateInputView(){
        discardVoice();
        readSettings();
        shell=new LinearLayout(this);shell.setOrientation(LinearLayout.HORIZONTAL);
        shell.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        shell.setPadding(dp(3),0,dp(3),dp(4));
        shell.setOnApplyWindowInsetsListener((v,i)->{
            int bottom=0,left=0,right=0;
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets edges=i.getInsets(WindowInsets.Type.navigationBars()|WindowInsets.Type.displayCutout());
                bottom=edges.bottom;left=edges.left;right=edges.right;
            }
            v.setPadding(dp(3)+left,0,dp(3)+right,dp(4)+bottom);
            return i;
        });
        board=column();strip=column();body=column();
        board.addView(strip,new LinearLayout.LayoutParams(-1,-2));
        board.addView(body,new LinearLayout.LayoutParams(-1,-2));
        refresh();
        return shell;
    }
    private void hand(int value){
        hand=value;prefs.edit().putInt("hand",value).apply();refresh();
    }
    private void loadPainting(Skin requested){
        if(requested.photo==null || paintings.containsKey(requested) || dead)return;
        paintings.put(requested,null);
        loader.execute(()->{
            try(InputStream stream=getAssets().open(requested.photo)){
                Bitmap photo=BitmapFactory.decodeStream(stream);
                if(photo==null)return;
                handler.post(()->{
                    if(dead)return;
                    paintings.put(requested,photo);
                    if(skin==requested && shell!=null)shell.setBackground(new Scenery(skin,false,photo));
                });
            }catch(IOException e){
                android.util.Log.w("Yuyan","Using the drawn background for "+requested,e);
            }
        });
    }
    private void positionBoard(){
        if(skin.illustrated()){
            loadPainting(skin);
            if(paintedSkin!=skin || !(shell.getBackground() instanceof Scenery))
                shell.setBackground(new Scenery(skin,false,paintings.get(skin)));
        }else shell.setBackgroundColor(bg);
        paintedSkin=skin;
        shell.removeAllViews();
        shell.addView(board,new LinearLayout.LayoutParams(0,-2,1));
        if(hand==0)return;
        LinearLayout rail=column();
        rail.setGravity(Gravity.CENTER);
        TextView swap=button(hand==1?"→":"←",23,accent,mint,()->hand(hand==1?2:1));
        swap.setContentDescription(hand==1?"切换到右手":"切换到左手");
        rail.addView(swap,new LinearLayout.LayoutParams(dp(42),dp(56)));
        TextView reset=button("全宽",14,quiet,bg,()->hand(0));
        rail.addView(reset,new LinearLayout.LayoutParams(dp(42),dp(56)));
        int screen=getResources().getConfiguration().screenWidthDp;
        int width=Math.min(screen-304,Math.max(46,screen-348));
        shell.addView(rail,hand==1?1:0,new LinearLayout.LayoutParams(dp(width),-1));
    }
    public void onStartInput(EditorInfo info,boolean restarting){
        super.onStartInput(info,restarting);
        active=true;stopDelete();reset();expectedSelection=info.initialSelStart;
        confirmedCursor=info.initialSelStart==info.initialSelEnd?info.initialSelStart:-1;
        int kind=info.inputType&InputType.TYPE_MASK_CLASS;
        int variation=info.inputType&InputType.TYPE_MASK_VARIATION;
        secret=(kind==InputType.TYPE_CLASS_TEXT && (variation==InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation==InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || variation==InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (kind==InputType.TYPE_CLASS_NUMBER && variation==InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        forcedPrivate=secret || (info.imeOptions&EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)!=0;
        readSettings();
        numeric=kind==InputType.TYPE_CLASS_NUMBER || kind==InputType.TYPE_CLASS_PHONE || kind==InputType.TYPE_CLASS_DATETIME;
        boolean latin=kind==InputType.TYPE_CLASS_TEXT && (variation==InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation==InputType.TYPE_TEXT_VARIATION_URI || variation==InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS);
        chinese=!secret&&!numeric&&!latin;
        page=numeric?NUM:TYPE;upper=caps=false;asciiMarks=!chinese;
        // A restarted editor may reuse the same input view, including
        // its old candidate strip, until onStartInputView is delivered.
        if(strip!=null)strip.removeAllViews();
    }
    public void onStartInputView(EditorInfo info,boolean restarting){
        discardVoice();
        super.onStartInputView(info,restarting);active=true;clearReselect();readSettings();refresh();
    }
    public void onFinishInputView(boolean finishing){active=false;learned=null;stopDelete();reset();super.onFinishInputView(finishing);}
    public void onFinishInput(){active=false;learned=null;stopDelete();reset();super.onFinishInput();}
    public void onUpdateSelection(int oldStart,int oldEnd,int start,int end,int cs,int ce){
        super.onUpdateSelection(oldStart,oldEnd,start,end,cs,ce);
        int before=confirmedCursor;
        confirmedCursor=start==end && cs<0 && ce<0?start:-1;
        if(reselect!=null){
            if(!validReselect() || oldStart!=before || oldEnd!=before ||
                    !reselect.update(before,confirmedCursor))dismissReselect();
            else if(reselect.finished && start!=before){
                scheduleReselectExpiry(5000);
                drawStrip();
            }
        }
        // A cursor move invalidates recalled text even during the short
        // grace period for an editor's own selection notifications.
        if(!previous.isEmpty() && (start!=oldStart || end!=oldEnd) &&
                (start!=expectedSelection || start!=end)){
            previous="";drawStrip();
        }
        if(start!=expectedSelection && start!=oldStart && SystemClock.uptimeMillis()-lastCommit>150 &&
            (!previous.isEmpty()||!code.isEmpty())){
            boolean was=expanded;reset();if(isInputViewShown()){drawStrip();if(was)drawKeys();}
        }
        expectedSelection=start;
    }
    public boolean onKeyDown(int key,KeyEvent event){
        if(voice!=null && key==KeyEvent.KEYCODE_BACK){discardVoice();refresh();return true;}
        dismissReselect();
        if(key==KeyEvent.KEYCODE_BACK && isInputViewShown() && (expanded||!code.isEmpty()||page!=TYPE&&!numeric)){
            if(expanded){expanded=false;repairs=null;editing=null;refresh();return true;}
            reset();page=numeric?NUM:TYPE;refresh();return true;
        }
        return super.onKeyDown(key,event);
    }

    private void reset(){
        discardVoice();
        clearReselect();
        stripVersion++;
        code="";caret=0;filter="";previous="";choices.clear();expanded=false;
        clearRepairs();if(model!=null)model.clearPath();
    }
    private void refresh(){
        if(board==null)return;
        positionBoard();
        board.setBackgroundColor(skin.illustrated()?Color.TRANSPARENT:bg);
        Window w=getWindow().getWindow();
        if(w!=null){
            w.setNavigationBarColor(bg);
            View decor=w.getDecorView();int flags=decor.getSystemUiVisibility();
            if(Color.red(bg)>128)flags|=View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;else flags&=~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility(flags);
        }
        drawStrip();drawKeys();
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(LinearLayout parent,int height){
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER);
        parent.addView(l,new LinearLayout.LayoutParams(-1,dp(height)));return l;
    }
    private GradientDrawable fill(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    private TextView button(String label,float size,int fg,int surface,Runnable action){
        TextView v=new TextView(this);
        v.setGravity(Gravity.CENTER);v.setText(label);v.setTextSize(size);v.setTextColor(fg);
        v.setMaxLines(1);v.setEllipsize(TextUtils.TruncateAt.END);v.setIncludeFontPadding(false);
        int ripple=0x39000000|((surface==actionKey?actionInk:accent)&0xffffff);
        Drawable tile=fill(surface,8);
        if(skin.illustrated()){
            boolean night=skin==Skin.ORBIT;
            if(surface==bg)tile=fill(Color.TRANSPARENT,8);
            else{
                int edge=night?0x3da7bdff:0x80fff8d9;
                int top=night?0xd2404267:0xf4fffef8;
                int base=night?0xba24294a:0xd6fff9e9;
                if(surface==actionKey){
                    top=night?0xffe4d8ff:0xff2e7566;base=night?0xffaba9f7:0xff114c49;
                    edge=night?0xffe4dafe:0xff33786a;
                }else if(surface==aux){
                    top=night?0xee24284f:0xe9dae9d9;base=night?0xe01f213f:0xddafcec6;
                }else if(surface!=normal){top=base=surface;}
                if(skin==Skin.PALACE){
                    edge=0x49d6b894;
                    if(surface==actionKey){top=0xffe4ccad;base=0xffd7ba99;edge=0x80e5cdb0;}
                    else if(surface==normal){top=0xb7794540;base=0xc95d3938;}
                    else if(surface==aux){top=0xcf583736;base=0xdc422e2e;}
                }else if(skin==Skin.MIST){
                    edge=0x39ded8c9;
                    if(surface==actionKey){top=0xffdfceb4;base=0xffd3be9d;edge=0x80e8dcc9;}
                    else if(surface==normal){top=0xb5434544;base=0xc5363838;}
                    else if(surface==aux){top=0xd9313436;base=0xe527292b;}
                }else if(skin==Skin.PIXEL){
                    edge=0xc47c85f7;
                    if(surface==actionKey){top=0xff95fff0;base=0xff44d8ec;edge=0xffbdfff3;}
                    else if(surface==normal){top=0xe2483b90;base=0xd5202057;}
                    else if(surface==aux){top=0xee242657;base=0xec111431;edge=0xb74cc8e9;}
                }else if(skin==Skin.BAMBOO){
                    edge=0x90738c67;
                    if(surface==actionKey){top=0xff36745c;base=0xff154732;edge=0xff28533f;}
                    else if(surface==normal){top=0xeafffef3;base=0xcdfdf5da;}
                    else if(surface==aux){top=0xe7e3ead6;base=0xe2c0d2ae;}
                }
                GradientDrawable cap=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,base});
                cap.setCornerRadius(dp(skin==Skin.PIXEL?2:skin.photo!=null?6:9));
                cap.setStroke(Math.max(1,dp(skin==Skin.PIXEL?1:.6f)),edge);
                tile=cap;
            }
        }
        if(surface==bg && (skin.photo!=null || skin==Skin.PIXEL))
            v.setShadowLayer(dp(1),0,dp(.5f),skin==Skin.PIXEL?0xff0b0d2e:0xff181a1b);
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(ripple),tile,
            skin.illustrated() && surface==bg?fill(Color.WHITE,8):null));
        v.setContentDescription(label);
        v.setOnClickListener(x->{tick(x);action.run();});return v;
    }
    private void tick(View v){if(haptic)v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);}
    private TextView key(LinearLayout l,String title,float weight,float size,int color,Runnable action){
        TextView v=button(title,size,color==actionKey?actionInk:ink,color,action);
        if(skin==Skin.PIXEL && color==normal)v.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        if(title.length()>1)v.setAutoSizeTextTypeUniformWithConfiguration(11,(int)size,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        // Visual gaps belong to the button itself so touches between
        // neighbouring keycaps still resolve to one of the keys.
        v.setBackground(new InsetDrawable(v.getBackground(),dp(2),dp(3),dp(2),dp(3)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-1,weight);
        l.addView(v,lp);
        return v;
    }
    private void plain(LinearLayout l,String title,Runnable action){key(l,title,1,15,bg,action);}
    private TextView chip(LinearLayout row,String label,boolean primary,float size,Runnable action){
        boolean highlight=skin.illustrated() && primary && size>=18;
        TextView v=button(label,size,highlight?actionInk:primary?accent:ink,highlight?actionKey:primary?mint:bg,action);
        if(highlight)v.setTypeface(Typeface.DEFAULT_BOLD);
        // The parent scrolls the whole strip. Enabling a second, horizontal
        // text scroller here can leave centered labels offscreen on first draw.
        v.setPadding(dp(12),0,dp(12),0);v.setMinWidth(dp(45));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-1);
        lp.setMargins(dp(1),dp(3),dp(1),dp(3));row.addView(v,lp);return v;
    }
    private LinearLayout scrolling(LinearLayout l){
        HorizontalScrollView bar=new HorizontalScrollView(this);bar.setHorizontalScrollBarEnabled(false);
        bar.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout group=new LinearLayout(this);group.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(group,new HorizontalScrollView.LayoutParams(-2,-1));
        l.addView(bar,new LinearLayout.LayoutParams(0,-1,1));return group;
    }
    private String shortcut(){
        if(!incognito && phrases.containsKey(code))return phrases.get(code);
        String pattern;
        switch(code){
            case "orq": pattern="yyyy年M月d日";break;
            case "osj": pattern="HH:mm";break;
            case "oxq": pattern="EEEE";break;
            default:return null;
        }
        return new java.text.SimpleDateFormat(pattern,Locale.SIMPLIFIED_CHINESE).format(new Date());
    }
    private String firstPart(){
        int pos=code.indexOf('\'');
        return pos<0?code:code.substring(0,pos);
    }
    private void popFilter(){
        filter=filter.substring(0,Math.max(0,filter.lastIndexOf('\'')));
    }
    private void consumePrefix(int count){
        int used=Math.min(code.length(),count);
        code=code.substring(used);
        caret=code.length();
        while(used>0 && !filter.isEmpty()){
            int boundary=filter.indexOf('\'');
            if(boundary<0 || boundary>used){filter="";break;}
            used-=boundary;filter=filter.substring(boundary+1);
        }
    }
    private void clearRepairs(){
        correction=null;repairs=null;editing=null;revised=null;personal=null;suppressPersonal=false;
    }
    private void updateFilter(String value){
        correction=null;editing=null;revised=null;
        if(repairs!=null){expanded=false;repairs=null;drawKeys();}
        filter=value;drawStrip();if(expanded)drawKeys();
    }
    // Keep the correction point visible, even with 48 keys on a small screen.
    private String markedCode(){
        int span=nine?12:18;
        int start=Math.max(0,Math.min(code.length()-span,caret-span/2));
        int end=Math.min(code.length(),start+span);
        return (start>0?"…":"")+code.substring(start,caret)+(caret<code.length()?"│":"")
            +code.substring(caret,end)+(end<code.length()?"…":"");
    }
    private void spellings(LinearLayout group){
        int locked=Decoder.digits(filter).length();
        String rest=firstPart().substring(locked);
        if(!filter.isEmpty()){
            String caption=filter.length()>12?"…"+filter.substring(filter.length()-11):filter;
            TextView undo=chip(group,caption+" ×",true,14,()->{popFilter();updateFilter(filter);});
            undo.setContentDescription("已选 "+filter+"，撤销最后一个音节");
        }
        if(model!=null)for(String syl:model.tones(rest))
            chip(group,syl,false,15,()->updateFilter(filter.isEmpty()?syl:filter+"'"+syl));
    }
    private void addDigitPhrases(){
        List<String> items=digitPhrases.get(code);
        if(incognito||!filter.isEmpty()||items==null)return;
        if(choices.isEmpty())choices.add(new Decoder.Word(code,code,0,code.length(),false));
        // Different abbreviations can share the same digits. Keep space bound
        // to the regular first choice and require a tap for a personal phrase.
        int at=1;
        Set<String> seen=new HashSet<>();
        for(Decoder.Word w:choices)seen.add(w.text);
        for(String item:items)if(seen.add(item))
            choices.add(at++,new Decoder.Word(item,code,0,code.length(),false));
    }
    // A separator constrains the spelling without committing an ambiguous
    // prefix. If the dictionary lacks a phrase, the user can still select
    // a prefix and continue with the codes after that separator.
    private List<Decoder.Word> ordinary(String keys,String prior) {
        if(terms!=null && termMask!=0)return terms.lookup(model,keys,filter,prior,termMask);
        return model.lookup(keys,filter,prior);
    }
    private void lookup(){
        String prior=incognito?"":previous;
        if(code.indexOf('\'')<0){
            if(correction!=null)choices.addAll(model.lookup(code,filter,prior,correction));
            else if(revised!=null)choices.add(revised);
            else{
                choices.addAll(ordinary(code,prior));
                if(nine && expanded && repairs==null && filter.isEmpty() && caret==code.length()){
                    Decoder.Word split=model.finalVowelSplit(code,choices);
                    if(split!=null)choices.add(Math.min(7,choices.size()),split);
                }
                if(!suppressPersonal && filter.isEmpty() && learningActive()
                        && !pins.contains(pinKey()) && (nine?!digitPhrases.containsKey(code):shortcut()==null)){
                    if(!learned.promote(code,choices))personal=learned.embed(code,choices);
                }
            }
            return;
        }
        String flat=code.replace("'","");
        List<Integer> boundaries=new ArrayList<>();
        for(int i=0;i<code.length();i++)if(code.charAt(i)=='\'')boundaries.add(i-boundaries.size());
        List<Decoder.Word> prefix=ordinary(firstPart(),prior);
        Set<String> seen=new HashSet<>();
        for(Decoder.Word word:ordinary(flat,prior)){
            if(word.used!=flat.length() || word.abbreviated)continue;
            int letters=0,matched=0;
            for(String part:word.spelling.split("'")){
                letters+=part.length();
                if(matched<boundaries.size() && letters==boundaries.get(matched))matched++;
            }
            if(matched==boundaries.size() && seen.add(word.text))
                choices.add(new Decoder.Word(word.text,word.spelling,0,code.length(),false));
        }
        int first=firstPart().length();
        for(Decoder.Word word:prefix)if(word.used==first && seen.add(word.text))
            choices.add(new Decoder.Word(word.text,word.spelling,0,first+1,word.abbreviated));
    }
    private String pinKey(){return (nine?"9/":"26/")+code;}
    private void enablePin(TextView v,Decoder.Word word){
        if(incognito || secret || word.used!=code.length() || word.text.length()>40 || word.text.equals(code) ||
            (!nine && word.text.equals(shortcut())) ||
            (nine && digitPhrases.getOrDefault(code,Collections.emptyList()).contains(word.text)))return;
        v.setOnLongClickListener(x->{
            if(incognito || secret || !choices.contains(word))return true;
            String k=pinKey();
            boolean pinned=word.text.equals(pins.getString(k,""));
            if(learned!=null)learned.discardPending(code);
            if(pinned)pins.edit().remove(k).apply();
            else if(pins.contains(k)||pins.getAll().size()<500)pins.edit().putString(k,word.text).apply();
            else {Toast.makeText(this,"已置顶 500 条，请先取消部分置顶",Toast.LENGTH_SHORT).show();return true;}
            tick(x);
            Toast.makeText(this,pinned?"已取消置顶":"已在本机置顶",Toast.LENGTH_SHORT).show();
            drawStrip();if(expanded)drawKeys();return true;
        });
    }
    // The only input to a continuation is the Han suffix committed by this
    // keyboard in the current field. No surrounding document text is read.

    boolean voiceSupported(){return VoiceInput.TYPE!=null;}
    boolean voiceAllowed(){return VoiceInput.granted(this);}
    VoiceInput createVoice()throws ReflectiveOperationException{
        return VoiceInput.TYPE.getConstructor(Context.class).newInstance(this);
    }
    private void openVoice(){
        if(voice!=null||!ordinaryText()||!code.isEmpty()||getCurrentInputConnection()==null)return;
        if(!voiceAllowed()){
            try{VoiceInput.request(this);}
            catch(ActivityNotFoundException e){Toast.makeText(this,"请在语燕应用中授权麦克风",Toast.LENGTH_SHORT).show();}
            return;
        }
        try{
            reset();
            voice=new VoiceDraft(createVoice());
            voice.listen(false);
        }catch(ReflectiveOperationException|LinkageError e){
            discardVoice();refresh();
            Toast.makeText(this,"语音组件未能加载，请检查安装包",Toast.LENGTH_SHORT).show();
        }
    }
    private void discardVoice(){
        if(voice==null)return;
        VoiceDraft old=voice;voice=null;
        old.close();
        if(strip!=null)strip.removeAllViews();
        if(body!=null)body.removeAllViews();
    }
    @Override public void onWindowHidden(){
        discardVoice();
        super.onWindowHidden();
    }
    private final class VoiceDraft {
        final EditorInfo editor=getCurrentInputEditorInfo();
        final VoiceInput input;
        final ArrayDeque<String> history=new ArrayDeque<>();
        final Runnable tick=this::advance;
        String draft="",hint="",partial="";
        TextView display,note;
        long started;
        boolean listening,editingVoice,finishing,extended,confirmRule;
        VoiceLexicon.Rule suggestion;
        int generation;
        VoiceDraft(VoiceInput input){this.input=input;}
        boolean current(){
            if(voice!=this)return false;
            if(ordinaryText()&&editor==getCurrentInputEditorInfo()&&getCurrentInputConnection()!=null)return true;
            discardVoice();refresh();return false;
        }
        void close(){
            generation++;
            handler.removeCallbacks(tick);
            history.clear();draft=partial=hint="";suggestion=null;
            if(display!=null)display.setText("");
            if(note!=null)note.setText("");
            input.close();
        }
        void advance(){
            if(!current()||!listening||finishing)return;
            long elapsed=(SystemClock.elapsedRealtime()-started)/1000;
            int limit=extended?120:30;
            if(elapsed>=limit){stop();return;}
            hint=(editingVoice?"请说修改指令":extended?"连续听写中":"正在听写")+"   "+elapsed+" / "+limit+" 秒";
            if(note!=null)note.setText(hint);
            handler.postDelayed(tick,500);
        }
        void listen(boolean edit){
            if(!current()||listening||!voiceAllowed()||edit&&draft.isEmpty())return;
            int id=++generation;
            editingVoice=edit;listening=true;finishing=false;started=0;extended=false;
            suggestion=null;confirmRule=false;
            hint="正在准备本机模型…";partial="";
            refresh();
            input.start(new VoiceInput.Listener(){
                boolean live(){return generation==id && listening && current();}
                public void started(){
                    if(!live()||finishing)return;
                    started=SystemClock.elapsedRealtime();advance();refresh();
                }
                public void partial(String s){
                    if(!live()||finishing)return;
                    partial=VoiceText.compact(s);showDraft();
                }
                public void complete(String s){if(live())receive(s,null);}
                public void error(String reason){if(live())receive("",reason);}
            });
        }
        void stop(){
            if(!current()||!listening||finishing||started==0)return;
            handler.removeCallbacks(tick);finishing=true;
            hint="正在整理…";input.finish();refresh();
        }
        void change(String text){
            if(text.equals(draft))return;
            if(history.size()==12)history.removeFirst();
            history.addLast(draft);draft=text;
        }
        void receive(String s,String error){
            handler.removeCallbacks(tick);
            listening=false;partial="";
            String heard=VoiceText.compact(s);
            if(error!=null)hint=error;
            else if(heard.isEmpty())hint="没听清，请重试";
            else if(editingVoice){
                String result=VoiceText.edit(draft,heard);
                if(result==null)hint="未改动 · 听到「"+heard+"」";
                else if(result.length()>2000)hint="草稿已满，保留原文";
                else if(result.isEmpty())hint="未清空整段，请手动清空";
                else{
                    suggestion=VoiceLexicon.suggestion(draft,result);
                    change(result);hint="已按指令修改，可撤销";
                }
            }else{
                String prefix=draft.isEmpty()?"":draft+"\n";
                StringBuilder segments=new StringBuilder();
                VoiceLexicon terms=new VoiceLexicon(prefs);
                boolean replaced=false;
                for(String line:heard.split("\n")){
                    String text=VoiceText.dictate(line);
                    if(!terms.entries.isEmpty()&&text.equals(VoiceText.clean(line))){
                        String corrected=terms.apply(text);
                        if(!text.equals(corrected))replaced=true;
                        text=corrected;
                    }
                    if(!text.isEmpty()){
                        if(segments.length()>0)segments.append('\n');
                        segments.append(text);
                    }
                }
                String cleaned=segments.toString();
                if(prefix.length()+Math.max(heard.length(),cleaned.length())>2000)hint="草稿最多 2000 字，请先上屏";
                else{
                    change(prefix+heard);
                    if(!cleaned.isEmpty())change(prefix+cleaned);
                    hint=replaced?"已按语音词典替换，撤销可看原话":
                        cleaned.equals(heard)?"请核对姓名、时间和数字":"已整理，撤销可看原话";
                }
            }
            refresh();
        }
        void submit(){
            if(!current()||listening||draft.isEmpty())return;
            // Deliberately bypass the personalization, context and clipboard paths.
            InputConnection c=getCurrentInputConnection();
            if(c==null||!c.commitText(draft,1)){hint="上屏失败，草稿已保留";refresh();return;}
            discardVoice();refresh();
        }
        void command(LinearLayout bar,String label,int color,Runnable action){
            int version=stripVersion;
            key(bar,label,1,16,color,()->{
                if(version==stripVersion && current())action.run();
            });
        }
        void header(int h,int rowHeight){
            LinearLayout title=row(strip,h);
            TextView name=button("离线语音",15,accent,bg,()->{});name.setClickable(false);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            title.addView(name,new LinearLayout.LayoutParams(0,-1,suggestion==null?2:1));
            if(suggestion!=null)command(title,confirmRule?"取消保存":"记住改法",mint,()->{
                confirmRule=!confirmRule;refresh();
            });
            command(title,draft.isEmpty()?"返回键盘":"放弃草稿",bg,()->{discardVoice();refresh();});
            note=button(confirmRule?"仅保存下方改法，所有新听写生效":hint,15,ink,mint,()->{});note.setClickable(false);
            note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            strip.addView(note,new LinearLayout.LayoutParams(-1,dp(rowHeight)));
        }
        void showDraft(){
            if(display==null)return;
            String text=draft;
            if(!partial.isEmpty())text+=(text.isEmpty()?"":"\n")+(editingVoice?"指令 · ":"")+partial;
            display.setText(confirmRule?suggestion.label():text);
            display.setHint("试试说「通知小明，小是黄晓明的晓」");
            if(listening)display.post(()->{
                if(voice==this && display.getLayout()!=null)
                    display.scrollTo(0,Math.max(0,display.getLayout().getHeight()-display.getHeight()+display.getPaddingTop()+display.getPaddingBottom()));
            });
        }
        void panel(){
            display=new TextView(YuyanIME.this);
            display.setTextColor(ink);display.setHintTextColor(quiet);display.setTextSize(landscape?16:19);
            display.setPadding(dp(14),dp(9),dp(14),dp(9));display.setLineSpacing(dp(3),1);
            display.setBackground(fill(normal,12));display.setVerticalScrollBarEnabled(true);
            display.setMovementMethod(android.text.method.ScrollingMovementMethod.getInstance());
            display.setSaveEnabled(false);
            body.addView(display,new LinearLayout.LayoutParams(-1,dp(keyHeight*2)));
            showDraft();
            LinearLayout tools=row(body,keyHeight),actions=row(body,keyHeight);
            if(confirmRule){
                TextView tip=key(tools,"可在语燕应用的个人语音词典添加同句条件",1,14,bg,()->{});
                tip.setClickable(false);
                command(actions,"返回草稿",aux,()->{confirmRule=false;refresh();});
                command(actions,"确认保存",actionKey,()->{
                    String message=new VoiceLexicon(prefs).save(null,suggestion);
                    hint=message==null?"已保存在本机，下次听写生效":message;
                    confirmRule=false;suggestion=null;refresh();
                });
                return;
            }
            if(listening){
                if(!editingVoice&&!extended&&started!=0&&!finishing){
                    TextView tip=key(tools,"长段口述 · 最长 2 分钟",2,14,bg,()->{});tip.setClickable(false);
                    command(tools,"连续听写",mint,()->{
                        extended=true;input.extend();handler.removeCallbacks(tick);advance();refresh();
                    });
                }else{
                    String help=editingVoice?"例如「把三点改成四点」":extended?"按停顿分段 · 结束后可修改":"全程在本机识别 · 核对后再上屏";
                    TextView prompt=key(tools,help,1,14,bg,()->{});prompt.setClickable(false);
                }
                command(actions,"取消本段",aux,this::cancel);
                if(started!=0&&!finishing){
                    command(actions,editingVoice?"结束指令":"结束听写",actionKey,this::stop);
                }
                return;
            }
            if(!history.isEmpty())command(tools,"撤销",aux,()->{
                suggestion=null;draft=history.removeLast();hint="已撤销";refresh();
            });
            if(!draft.isEmpty()){
                command(tools,"说修改指令",mint,()->listen(true));
                command(tools,"清空",aux,()->{suggestion=null;change("");hint="已清空，可撤销";refresh();});
            }
            command(actions,draft.isEmpty()?"开始听写":"继续听写",draft.isEmpty()?actionKey:normal,()->listen(false));
            if(!draft.isEmpty())command(actions,"上屏",actionKey,this::submit);
        }
        void cancel(){
            if(!listening)return;
            generation++;listening=false;partial="";
            handler.removeCallbacks(tick);
            input.finish();hint="已取消本段";refresh();
        }
    }
    private boolean ordinaryText(){
        if(dead || !active || !chinese || page!=TYPE || incognito || secret || numeric ||
                prefs.getBoolean("private",false))return false;
        EditorInfo info=getCurrentInputEditorInfo();
        if(info==null || (info.inputType&InputType.TYPE_MASK_CLASS)!=InputType.TYPE_CLASS_TEXT ||
                (info.imeOptions&EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)!=0 ||
                (info.inputType&InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)!=0)return false;
        switch(info.inputType&InputType.TYPE_MASK_VARIATION){
            case InputType.TYPE_TEXT_VARIATION_NORMAL:
            case InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE:
            case InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE:
            case InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT:return true;
            default:return false;
        }
    }
    // Only our own keystrokes survive until re-selection. A collapsed cursor
    // must confirm both the commit and the matching number of single deletes.
    // Editors may coalesce notifications for several rapid backspaces.
    private static final class Reselect {
        final String keys,locked;
        final boolean nine;
        final int start;
        final EditorInfo editor;
        int target;
        boolean committed,finished;
        long expires;
        Reselect(String keys,String locked,boolean nine,int start,int count,EditorInfo editor){
            this.keys=keys;this.locked=locked;this.nine=nine;this.start=start;
            this.target=start+count;this.editor=editor;
        }
        boolean update(int before,int after){
            if(before==after)return true;
            if(!committed){
                committed=before==start && after==target;
                return committed;
            }
            if(after>before || after<target)return false;
            finished=after==start;
            return true;
        }
        boolean delete(){
            if(!committed || target<=start)return false;
            target--;return true;
        }
    }
    private static boolean plainHan(String text){
        for(int i=0;i<text.length();i++)if(text.charAt(i)<0x3400||text.charAt(i)>0x9fff)return false;
        return !text.isEmpty();
    }
    private boolean validReselect(){
        return reselect!=null && reselect.editor==getCurrentInputEditorInfo() && nine==reselect.nine &&
                code.isEmpty() && SystemClock.elapsedRealtime()<reselect.expires && ordinaryText();
    }
    private void scheduleReselectExpiry(long millis){
        handler.removeCallbacks(expireReselect);
        reselect.expires=SystemClock.elapsedRealtime()+millis;
        handler.postDelayed(expireReselect,millis);
    }
    private void clearReselect(){
        if(reselect!=null){reselect=null;handler.removeCallbacks(expireReselect);}
    }
    private void dismissReselect(){
        boolean visible=reselect!=null&&reselect.finished;
        clearReselect();
        if(visible)drawStrip();
    }
    private boolean reselectRow(int height){
        if(reselect==null || !reselect.finished)return false;
        if(!validReselect()){clearReselect();return false;}
        int version=stripVersion;
        LinearLayout line=row(strip,height);
        TextView restore=button(nine?"恢复按键":"恢复拼音",17,ink,mint,()->{
            if(version!=stripVersion)return;
            if(!validReselect() || !reselect.finished || confirmedCursor!=reselect.start){
                dismissReselect();return;
            }
            code=reselect.keys;filter=reselect.locked;caret=code.length();
            clearReselect();clearRepairs();previous="";
            // Show alternatives without accepting the previous first choice.
            suppressPersonal=true;expanded=true;refresh();
        });
        restore.setContentDescription(nine?"恢复九键按键，重新选词":"恢复拼音，重新选词");
        line.addView(restore,new LinearLayout.LayoutParams(0,-1,1));
        TextView close=button("×",22,quiet,bg,()->{if(version==stripVersion)dismissReselect();});
        close.setContentDescription("放弃重选");line.addView(close,new LinearLayout.LayoutParams(dp(44),-1));
        return true;
    }
    private boolean canContinue(){
        return !previous.isEmpty() && suggest && prefs.getBoolean("suggest",true)
                && SystemClock.uptimeMillis()-lastCommit<=30000 && ordinaryText();
    }
    private boolean associations(int height){
        if(!canContinue())return false;
        String tail=idioms==null?"":idioms.suffix(previous,"");
        List<String> regular=model==null?Collections.emptyList():model.after(previous);
        if(tail.isEmpty()&&regular.isEmpty())return false;
        int version=stripVersion;
        LinearLayout line=row(strip,height);
        LinearLayout group=scrolling(line);
        if(!tail.isEmpty()){
            TextView hint=chip(group,"续 "+tail,true,18,()->{
                if(version==stripVersion&&canContinue()&&commit(tail))drawStrip();
            });
            hint.setContentDescription("续写 "+tail);
        }
        for(String item:regular)if(!item.equals(tail))
            chip(group,item,false,18,()->{
                if(version==stripVersion&&canContinue()&&commit(item))drawStrip();
            });
        TextView end=button("×",20,quiet,bg,()->{previous="";drawStrip();});
        end.setContentDescription("结束联想");line.addView(end,new LinearLayout.LayoutParams(dp(42),-1));
        return true;
    }
    // Chat completions have their own buttons. They do not displace ordinary
    // candidates, bind to space, pin a phrase or teach a partial spelling.
    private void chatButtons(LinearLayout pre){
        if(!ordinaryText() || expanded || code.isEmpty() || caret!=code.length()
                || repairs!=null || revised!=null || correction!=null || personal!=null || !filter.isEmpty()
                || code.indexOf('\'')>=0
                || (nine?digitPhrases.containsKey(code):shortcut()!=null))return;
        String tail=idioms!=null&&canContinue()?idioms.suffix(previous,code):"";
        boolean continuation=!tail.isEmpty();
        if(!continuation && (chat==null || code.length()<3 || !prefs.getBoolean("chatHints",true)))return;
        String first=choices.isEmpty()?"":choices.get(0).text;
        int width=getResources().getConfiguration().screenWidthDp;
        if(hand!=0)width=Math.min(width-46,348);
        // Reserve space for the raw spelling, correction and cancel buttons.
        int available=dp(width-99-Math.max(80,Math.min(155,28+code.length()*9)));
        int version=stripVersion;
        List<String> offers=continuation?Collections.singletonList(tail):chat.suggest(code,first,model);
        ChatPhrases.Mistap fix=nine && offers.isEmpty()?chat.mistap(code,model):null;
        if(fix!=null){
            for(Decoder.Word w:choices)if(w.text.equals(fix.text) ||
                    terms!=null && termMask!=0 && terms.lexical(code,w,termMask))return;
            offers=Collections.singletonList(fix.text);
        }
        // The raw spelling remains scrollable. Give a long completion enough
        // space to be checked without hiding correction or cancel.
        if((continuation||code.length()>=10) && offers.size()==1)available=dp(width-99-80);
        if(strip.getWidth()>0)available=Math.min(available,strip.getWidth()-dp(99+80));
        for(String phrase:offers){
            TextView hint=button((fix==null?"续 ":"纠 ")+phrase,14,ink,mint,()->{
                if(version!=stripVersion || !ordinaryText() || code.isEmpty()
                        || (continuation?!canContinue():!prefs.getBoolean("chatHints",true))
                        || !commit(phrase))return;
                clearRepairs();consumePrefix(code.length());drawStrip();
            });
            int space=(int)Math.ceil(hint.getPaint().measureText(hint.getText().toString()))+dp(16);
            if(space>available && offers.size()==1 && phrase.length()>7){
                hint.setTextSize(12);
                space=(int)Math.ceil(hint.getPaint().measureText(hint.getText().toString()))+dp(16);
            }
            if(space>available)break;
            available-=space;
            if(fix!=null)hint.setContentDescription("九键纠错，第"+(fix.index+1)+"键 "+
                    code.charAt(fix.index)+" 改为 "+fix.keys.charAt(fix.index)+"，点按输入 "+phrase);
            else hint.setContentDescription((continuation?"续写 ":"补全为 ")+phrase);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(space-dp(4),-1);
            lp.setMargins(dp(4),dp(2),0,dp(2));pre.addView(hint,lp);
        }
    }
    // Keep these offers outside choices so neither space, punctuation, pinning
    // nor automatic learning can ever select the Latin spelling.
    private void mixedChip(LinearLayout candidates,String offer){
        if(offer==null)return;
        for(Decoder.Word word:choices)if(word.text.equals(offer))return;
        int version=stripVersion;
        TextView view=chip(candidates,offer,false,18,()->{
            if(version!=stripVersion || nine || !ordinaryText() || !commit(offer))return;
            clearRepairs();consumePrefix(code.length());drawStrip();
        });
        view.setContentDescription("中英混输 "+offer);
    }
    private void drawStrip(){
        if(strip==null)return;
        stripVersion++;
        strip.removeAllViews();choices.clear();jumps=null;personal=null;
        // Keep the key rows in one place as composition starts and ends.
        int header=landscape?28:36, height=landscape?40:48;
        if(voice!=null){voice.header(header,height);return;}
        if(page==SKINS){
            LinearLayout title=row(strip,header);
            TextView name=button("键盘皮肤",16,ink,bg,()->{});
            name.setClickable(false);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            title.addView(name,new LinearLayout.LayoutParams(0,-1,1));
            LinearLayout sample=row(strip,height);
            for(String label:new String[]{"你好","世界","语燕"})
                chip(sample,label,label.equals("你好"),20,()->{}).setClickable(false);
            sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            return;
        }
        if(code.isEmpty()){
            LinearLayout shortcuts=row(strip,header);
            String[] items=page==TYPE?new String[]{"1","2","3","4","5","6","7","8","9","0"}:
                new String[]{"@","#","%","&","*","(",")","_","-",":"};
            for(String item:items)key(shortcuts,item,1,16,bg,()->literal(item));
        }
        if(!code.isEmpty()){
            String mixed=null;
            if(model!=null){
                if(code.length()==1)model.setHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
                if(!nine && !expanded && caret==code.length() && repairs==null && revised==null &&
                        correction==null && filter.isEmpty() && ordinaryText())
                    mixed=MixedLatin.suggest(model,code);
                lookup();
            }
            String pinned=incognito||secret||correction!=null||revised!=null?"":pins.getString(pinKey(),"");
            if(!pinned.isEmpty()){
                Decoder.Word chosen=null;
                for(Decoder.Word w:choices)if(w.used==code.length()&&w.text.equals(pinned)) {chosen=w;break;}
                if(chosen!=null)choices.remove(chosen);
                else if(filter.isEmpty())chosen=new Decoder.Word(pinned,code,0,code.length(),false);
                if(chosen!=null)choices.add(0,chosen);
            }
            if(nine&&!secret && model!=null && correction==null && revised==null)addDigitPhrases();
            if(!nine&&!secret&&revised==null){
                String custom=shortcut();
                if(custom!=null){
                    choices.removeIf(w->w.text.equals(custom));
                    choices.add(0,new Decoder.Word(custom,code,0,code.length(),false));
                }
                String[] extras=symbols.get(code);
                if(extras!=null){
                    int i=Math.min(2,choices.size());
                    for(String x:extras)if(!x.equals(pinned))choices.add(i++,new Decoder.Word(x,code,0,code.length(),false));
                }
            }
            LinearLayout pre=row(strip,header);
            LinearLayout group=scrolling(pre);
            if(expanded&&repairs==null&&correction==null&&revised==null&&pinned.isEmpty()&&
                    !choices.isEmpty() && choices.get(0).text.length()>=5 && WordEditor.supports(code,choices.get(0)))
                quickLetters(group,choices.get(0));
            String py=choices.isEmpty()?code:choices.get(0).spelling.replace('\'',' ');
            String preview=editing!=null && editing.naming?"选词记忆":editing!=null && editing.selected>=0?
                    "第 "+(editing.selected+1)+" 字  "+editing.sound():markedCode();
            if(repairs==null && nine && filter.isEmpty() && !py.equals(code) && code.length()<=8)preview+="   "+py;
            TextView raw=chip(group,preview,true,14,()->{caret=code.length();updateFilter("");});
            raw.setContentDescription(code+"，点按移到末尾并取消音节限定");
            if(repairs!=null){raw.setClickable(false);raw.setContentDescription(preview);}
            if(!choices.isEmpty() && choices.get(0).text.equals(pinned))
                chip(group,"已置顶",false,13,()->Toast.makeText(this,"长按候选取消置顶",Toast.LENGTH_SHORT).show());
            if(repairs!=null){
                String help=editing==null?"选一处读音":editing.naming?"点词语的首尾两字":editing.selected>=0?"选字或词":editing.changed()?"可继续改字":"点字替换";
                TextView title=chip(group,help,false,14,()->{});
                title.setClickable(false);
            }else if(revised!=null){
                chip(group,"已改字",true,14,()->updateFilter(filter));
            }else if(correction!=null){
                chip(group,correction.to+" ×",true,14,()->updateFilter(filter));
            }else if(nine)spellings(group);
            else if(!py.equals(code))chip(group,py,false,14,()->{
                caret=code.length();drawStrip();if(expanded)drawKeys();
            });
            if(editing!=null && !editing.naming && editing.text().length()>=2 && learningActive()){
                WordEditor draft=editing;
                TextView learn=button("记词",14,ink,mint,()->{
                    if(editing!=draft||!learningActive())return;
                    draft.startNaming();
                    refresh();
                });
                learn.setContentDescription("在句中选择要记住的短词");
                pre.addView(learn,new LinearLayout.LayoutParams(dp(48),-1));
            }else if(personal!=null && repairs==null){
                TextView restore=button(choices.get(0)==personal?"已学 · 还原":"已学 · 收起",13,ink,mint,()->{
                    suppressPersonal=true;refresh();
                });
                restore.setContentDescription("本次不应用已记住的词");
                pre.addView(restore,new LinearLayout.LayoutParams(dp(84),-1));
            }
            if(pinned.isEmpty())chatButtons(pre);
            boolean canEdit=!choices.isEmpty() && (WordEditor.supports(code,choices.get(0))
                    || (nine && code.length()>=4 && !choices.get(0).abbreviated && choices.get(0).used==code.length()));
            if(!secret && model!=null && (editing==null || !editing.naming) && code.indexOf('\'')<0 &&
                    (repairs!=null || correction!=null || revised!=null || (pinned.isEmpty() && canEdit))){
                boolean done=editing!=null && editing.changed();
                boolean undo=revised!=null || correction!=null;
                String label=undo?"撤销":done?"完成":repairs!=null?"返回":nine?"纠音":"改字";
                TextView fix=button(label,14,actionInk,actionKey,this::repair);
                fix.setContentDescription(undo?"撤销修改":done?"保留修改，等待选词上屏":repairs!=null?"返回键盘":"选择需要修改的字或音节");
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(49),-1);
                lp.setMargins(dp(2),dp(3),0,dp(3));pre.addView(fix,lp);
            }
            TextView cancel=button("×",22,quiet,bg,()->{reset();refresh();});
            cancel.setContentDescription("取消拼音");pre.addView(cancel,new LinearLayout.LayoutParams(dp(44),-1));
            LinearLayout line=row(strip,height);
            if(expanded && repairs==null && choices.size()>=6 && choices.get(0).text.length()>=5){
                jumps=new LinearLayout(this);
                line.addView(jumps,new LinearLayout.LayoutParams(0,-1,1));
                TextView less=button("⌃",23,accent,bg,()->{expanded=false;refresh();});
                less.setContentDescription("收起候选");line.addView(less,new LinearLayout.LayoutParams(dp(43),-1));
                return;
            }
            LinearLayout candidates=scrolling(line);
            if(repairs!=null){
                // While comparing pronunciations, tapping any preview must
                // leave the editor untouched, even for an existing candidate.
                if(editing!=null)editLetters(candidates);
                else chip(candidates,"原句  "+choices.get(0).text,true,17,()->{}).setClickable(false);
                return;
            }
            if(choices.isEmpty())chip(candidates,failed?"词库不可用":model==null?"载入中…":"原文 "+code,false,16,()->commitLiteral());
            if(choices.isEmpty())mixedChip(candidates,mixed);
            for(int i=0;i<Math.min(choices.size(),20);i++){
                Decoder.Word w=choices.get(i);enablePin(chip(candidates,w.text,i==0,20,()->choose(w,true)),w);
                if(i==0)mixedChip(candidates,mixed);
            }
            if(!nine)chip(candidates,code,false,16,this::commitLiteral);
            TextView more=button(expanded?"⌃":"⌄",23,accent,bg,()->{if(!choices.isEmpty()){repairs=null;expanded=!expanded;refresh();}});
            more.setContentDescription(expanded?"收起候选":"展开候选");line.addView(more,new LinearLayout.LayoutParams(dp(43),-1));
        }else if(!reselectRow(height)&&!associations(height)){
            LinearLayout line=row(strip,height);
            if(!secret){
                plain(line,nine?"26 键":"九键",this::flipLayout);
                if(voiceSupported()&&ordinaryText()){
                    int version=stripVersion;
                    key(line,"听写",1,15,mint,()->{if(version==stripVersion)openVoice();})
                        .setContentDescription("听写，点按开始本机录音");
                }
                plain(line,"表情",()->openPage(EMOJI));plain(line,"编辑",()->openPage(EDIT));
                plain(line,"皮肤",()->openPage(SKINS));
                plain(line,incognito?"隐私中":"隐私",()->{
                    if(!forcedPrivate){
                        incognito=!incognito; prefs.edit().putBoolean("private",incognito).apply();
                    }
                    clearReselect();if(model!=null)model.forget();previous="";readSettings();drawStrip();
                });
                plain(line,"设置",()->{
                    requestHideSelf(0);
                    startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                });
            }else plain(line,"切换输入法",this::switchKeyboard);
            key(line,"⌄",.7f,20,bg,()->requestHideSelf(0)).setContentDescription("收起键盘");
        }
    }
    private boolean choose(Decoder.Word w){return choose(w,false);}
    private boolean choose(Decoder.Word w,boolean manual){
        // The editor can reject a commit during reconnection. Do not consume
        // the spelling or learn a choice until the write has succeeded.
        if(secret || !choices.contains(w))return false;
        int start=confirmedCursor==expectedSelection?confirmedCursor:-1;
        if(!commit(w.text))return false;
        boolean custom=nine?digitPhrases.getOrDefault(code,Collections.emptyList()).contains(w.text):w.text.equals(shortcut());
        if(!custom && start>=0 && w.used==code.length() && ordinaryText() && plainHan(w.text)){
            reselect=new Reselect(code,filter,nine,start,w.text.length(),getCurrentInputEditorInfo());
            scheduleReselectExpiry(15000);
        }
        // Both memory modes require a deliberate dictionary selection.
        // Unknown names can only be added with the explicit range picker.
        boolean eligible=manual && active && !incognito && !custom && w!=personal && model!=null &&
                w.text.length()<=6 && code.indexOf('\'')<0 && !w.text.equals(pins.getString(pinKey(),"")) &&
                (model.lexical(code,w)||(terms!=null&&terms.lexical(code,w,termMask)));
        if(eligible && remember)model.remember(code,w.text);
        if(eligible && w.text.length()>=2 && learningActive()){
            boolean twice=prefs.getBoolean("learnTwice",false);
            if(twice&&!ordinaryText())learned.clearPending();
            else if(learned.learnChoice(code,w,twice))saveWords();
        }else if(manual && learned!=null)learned.discardPending(code);
        clearRepairs();consumePrefix(w.used);
        boolean was=expanded;expanded=false;drawStrip();if(was)drawKeys();
        return true;
    }
    private boolean commit(String value){
        clearReselect();
        InputConnection c=getCurrentInputConnection();
        if(c==null || value.isEmpty() || !c.commitText(value,1))return false;
        long now=SystemClock.uptimeMillis();
        if(now-lastCommit>30000)previous="";
        lastCommit=now;
        if(expectedSelection>=0)expectedSelection+=value.length();
        if(!suggest || !prefs.getBoolean("suggest",true) || !ordinaryText())previous="";
        else{
            String s=previous+value;
            int i=s.length();
            while(i>0 && s.length()-i<IdiomHints.CONTEXT_LIMIT && s.charAt(i-1)>=0x3400 && s.charAt(i-1)<=0x9fff)i--;
            previous=s.substring(i);
        }
        return true;
    }
    private boolean commitLiteral(){
        if(!commit(code))return false;
        reset();refresh();return true;
    }
    private boolean accept(){
        if(code.isEmpty())return true;
        if(choices.isEmpty())return commitLiteral();
        int loops=0;
        while(!choices.isEmpty()&&!code.isEmpty()&&loops++<12)
            if(!choose(choices.get(0)))return false;
        return code.isEmpty()||commitLiteral();
    }
    private void append(String value){
        if(code.length()>=48)return;
        if(secret||!chinese||page!=TYPE){commit(value);return;}
        replaceCode(caret,caret,value);
    }
    private void replaceCode(int from,int to,String value){
        clearReselect();
        clearRepairs();
        // An edit before a locked syllable invalidates that syllable and the
        // ones to its right. Preserve the prefix even if only the tail changes.
        while(!filter.isEmpty() && Decoder.digits(filter).length()>from)popFilter();
        code=code.substring(0,from)+value+code.substring(to);
        caret=from+value.length();
        if(code.startsWith("'"))code=code.substring(1);
        if(caret>0 && caret<code.length() && code.charAt(caret-1)=='\'' && code.charAt(caret)=='\'')
            code=code.substring(0,caret)+code.substring(caret+1);
        boolean was=expanded;expanded=false;drawStrip();if(was)drawKeys();
    }
    private void literal(String s){
        boolean refresh=!code.isEmpty()||!previous.isEmpty()||reselect!=null;
        if(!accept())return;
        commit(s);
        if(refresh||!previous.isEmpty())drawStrip();
    }
    private void flipLayout(){
        if(secret||!accept())return;
        clearReselect();
        nine=!nine;prefs.edit().putBoolean("nine",nine).apply();chinese=true;page=TYPE;previous="";refresh();
    }
    private void openPage(int target){
        if(secret&&(target==EDIT||target==EMOJI||target==SKINS))return;
        if(!accept())return;
        clearReselect();
        page=page==target?TYPE:target;previous="";asciiMarks=!chinese;refresh();
    }
    private void language(){
        if(secret){page=TYPE;chinese=false;}
        else {if(!accept())return;chinese=!chinese;page=TYPE;}
        clearReselect();
        upper=caps=false;previous="";refresh();
    }
    private void switchKeyboard(){
        dismissReselect();
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        imm.showInputMethodPicker();
    }
    private void deleteOne(){
        if(!code.isEmpty()){
            if(caret>0)replaceCode(caret-1,caret,"");
            return;
        }
        boolean needs=!previous.isEmpty();previous="";
        if(reselect!=null && (repeating || !validReselect() || !reselect.delete()))dismissReselect();
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        if(needs)drawStrip();
    }
    private boolean repeating;
    private boolean deletingDraft;
    private final Runnable deleteLoop=new Runnable(){public void run(){
        if(!repeating)return;
        if(deletingDraft && caret==0){stopDelete();return;}
        deleteOne();
        if(repeating)handler.postDelayed(this,65);
    }};
    private void stopDelete(){repeating=false;handler.removeCallbacks(deleteLoop);}
    private void back(LinearLayout row,float weight){
        TextView key=key(row,"⌫",weight,22,aux,this::deleteOne);key.setContentDescription("删除");
        key.setOnLongClickListener(v->{dismissReselect();deletingDraft=!code.isEmpty();repeating=true;handler.post(deleteLoop);return true;});
        key.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL)stopDelete();return false;});
    }
    private String enterLabel(){
        EditorInfo info=getCurrentInputEditorInfo();
        if(info==null || (info.imeOptions&EditorInfo.IME_FLAG_NO_ENTER_ACTION)!=0)return "换行";
        switch(info.imeOptions&EditorInfo.IME_MASK_ACTION){
            case EditorInfo.IME_ACTION_GO:return "前往";
            case EditorInfo.IME_ACTION_SEARCH:return "搜索";
            case EditorInfo.IME_ACTION_SEND:return "发送";
            case EditorInfo.IME_ACTION_NEXT:return "下一个";
            case EditorInfo.IME_ACTION_DONE:return "完成";
            default:return "换行";
        }
    }
    private void enter(){
        if(!code.isEmpty()){if(nine)accept();else commitLiteral();return;}
        clearReselect();previous="";if(!sendDefaultEditorAction(true))sendKeyChar('\n');drawStrip();
    }
    private void space(LinearLayout row,float weight){
        TextView v=key(row,chinese?"语燕  ·  空格":"Space",weight,15,normal,()->{
            if(!code.isEmpty()&&!choices.isEmpty())choose(choices.get(0));
            else if(!code.isEmpty())commitLiteral();else literal(" ");
        });
        v.setOnTouchListener(new View.OnTouchListener(){
            float x;boolean moved;
            public boolean onTouch(View v,MotionEvent e){
                int action=e.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN){x=e.getX();moved=false;v.setPressed(true);return true;}
                if(action==MotionEvent.ACTION_MOVE){
                    float delta=e.getX()-x;
                    int step=Math.max(1,dp(14));
                    int count=(int)(delta/step);
                    if(count!=0){
                        x+=count*step;moved=true;
                        if(!code.isEmpty()){
                            caret=Math.max(0,Math.min(code.length(),caret+count));drawStrip();
                        }else{
                            boolean clear=!previous.isEmpty()||reselect!=null;clearReselect();previous="";
                            for(int i=0;i<Math.min(8,Math.abs(count));i++)
                                sendDownUpKeyEvents(count<0?KeyEvent.KEYCODE_DPAD_LEFT:KeyEvent.KEYCODE_DPAD_RIGHT);
                            if(clear)drawStrip();
                        }
                    }
                }
                if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                    v.setPressed(false);if(action==MotionEvent.ACTION_UP&&!moved)v.performClick();
                }
                return true;
            }
        });
    }
    private void punctuation(LinearLayout row,String full,String half,float size,String alternate,String description){
        TextView key=key(row,chinese?full:half,.9f,size,normal,()->literal(chinese?full:half));
        if(!chinese || numeric || secret)return;
        if(!landscape && getResources().getConfiguration().fontScale<=1.2f)
            key.setForeground(new CornerHint(alternate));
        key.setContentDescription(description);
        key.setOnLongClickListener(v->{
            if(active && !dead && chinese && !secret && !numeric && page==TYPE && row.getParent()==body)
                literal(alternate);
            return true;
        });
    }
    private void bottom(){
        LinearLayout row=row(body,keyHeight);
        key(row,"123",1.45f,16,aux,()->openPage(NUM));
        key(row,"符",1.15f,16,aux,()->openPage(MARK));
        punctuation(row,"，",",",19,"、","逗号，长按输入顿号");
        space(row,3.45f);
        punctuation(row,"。",".",18,".","句号，长按输入半角点");
        TextView lang=key(row,secret?"切换":chinese?"中":"英",1.18f,17,aux,secret?this::switchKeyboard:this::language);
        lang.setOnLongClickListener(v->{switchKeyboard();return true;});
        key(row,enterLabel(),1.8f,15,actionKey,this::enter);
    }
    private void drawKeys(){
        if(body==null)return;
        stopDelete();body.removeAllViews();
        if(voice!=null){voice.panel();return;}
        if(expanded){expandedKeys();return;}
        if(page==TYPE){if(nine&&chinese&&!secret)pad();else letters();bottom();return;}
        if(page==NUM){numbers();return;}
        if(page==EDIT){edit();return;}
        if(page==SKINS){skins();return;}
        if(page==EMOJI){symbolRows(new String[][]{
            {"😀","😄","😂","🤣","😊","🥰","😍","😘"},
            {"😅","😭","😢","😎","🤔","🙃","😴","🤗"},
            {"👍","👏","💪","👌","🙏","🌹","❤️","🎉"}
        });}else if(asciiMarks)symbolRows(new String[][]{
            {"!","\"","#","$","%","&","'","(",")","*","+"},
            {",","-",".","/",":",";","<","=",">","?","@"},
            {"[","\\","]","^","_","~","{","|","}","\u0060"}
        });else symbolRows(new String[][]{
            {"，","。","？","！","、","：","；","…","—","·"},
            {"“","”","‘","’","（","）","《","》","【","】"},
            {"@","#","$","%","&","*","/","\\","_","~"}
        });
    }
    private void skins(){
        LinearLayout line=null;
        // Preserve four rows even with a compact or one-handed keyboard.
        Skin[] options={Skin.MIST,Skin.PALACE,Skin.PIXEL,Skin.BAMBOO,Skin.PEAKS,Skin.ORBIT,Skin.CELADON,
                Skin.VIOLET,Skin.LIGHT,Skin.DARK,Skin.SYSTEM};
        for(int i=0;i<options.length;i++){
            Skin option=options[i];
            if(i%3==0)line=row(body,keyHeight);
            Skin.Colors c=option.colors(getResources().getConfiguration());
            TextView swatch=key(line,option.label,1,16,c.key,()->{
                option.save(prefs);readSettings();refresh();
            });
            swatch.setTextColor(c.ink);
            swatch.setSelected(option==skin);
            swatch.setContentDescription(option.label+(option==skin?"，已选择":""));
            GradientDrawable tile=fill(c.key,10);
            if(option==skin){
                tile.setStroke(dp(2),c.action);
                swatch.setText("✓ "+option.label);
                swatch.setTypeface(Typeface.DEFAULT_BOLD);
            }
            if(option.illustrated()){
                GradientDrawable mask=fill(Color.TRANSPARENT,10);
                if(option==skin)mask.setStroke(dp(2),c.action);
                LayerDrawable view=new LayerDrawable(new Drawable[]{new Scenery(option,true),mask});
                swatch.setBackground(view);
                swatch.setOutlineProvider(new ViewOutlineProvider(){
                    @Override public void getOutline(View v,Outline outline){
                        outline.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(10));
                    }
                });
                swatch.setClipToOutline(true);
                swatch.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                swatch.setPadding(dp(9),0,0,0);
                LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)swatch.getLayoutParams();
                lp.setMargins(dp(4),dp(3),dp(4),dp(3));
            }else{
                GradientDrawable circle=fill(c.action,12);
                circle.setBounds(0,0,dp(10),dp(10));
                swatch.setCompoundDrawablePadding(dp(4));
                swatch.setCompoundDrawables(circle,null,null,null);
                swatch.setBackground(new InsetDrawable(tile,dp(4),dp(3),dp(4),dp(3)));
                swatch.setPadding(dp(9),0,dp(8),0);
            }
        }
        key(line,"完成",1,16,actionKey,()->openPage(SKINS));
    }
    // Hint at the long-press action without splitting the hit target. Skip
    // these labels in landscape and for very large system text.
    private final class CornerHint extends Drawable{
        final String label;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        CornerHint(String label){
            this.label=label;
            paint.setColor(quiet);paint.setTextSize(dp(10));paint.setTextAlign(Paint.Align.RIGHT);
        }
        @Override public void draw(Canvas canvas){
            Rect r=getBounds();
            if(r.width()>=dp(28))canvas.drawText(label,r.right-dp(6),r.top+dp(14),paint);
        }
        @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
        @Override public void setColorFilter(ColorFilter value){paint.setColorFilter(value);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    private void letters(){
        String[] rows={"qwertyuiop","asdfghjkl","zxcvbnm"};
        String[] hold={"1234567890","@#¥%&-+()",chinese?"！？”：；、/":"!?\";:~/"};
        for(int i=0;i<rows.length;i++){
            LinearLayout row=row(body,keyHeight);
            if(i==1)row.setPadding(dp(16),0,dp(16),0);
            if(i==2){
                if(chinese)key(row,"分词",1.48f,14,aux,this::split);
                else key(row,caps?" ⇪ ":upper?"⬆":"⇧",1.48f,21,upper?mint:aux,()->{
                    long now=SystemClock.uptimeMillis();caps=upper&&now-lastShift<380;upper=caps||!upper;lastShift=now;drawKeys();
                });
            }
            for(int j=0;j<rows[i].length();j++){
                String s=rows[i].substring(j,j+1);
                String ch=!chinese&&upper?s.toUpperCase(Locale.ROOT):s;
                String alt=hold[i].substring(j,j+1);
                TextView v=key(row,ch,1,21,normal,()->{
                    append(ch);if(!chinese&&upper&&!caps){upper=false;drawKeys();}
                });
                if(!landscape && getResources().getConfiguration().fontScale<=1.2f){
                    v.setForeground(new CornerHint(alt));
                    v.setPadding(0,dp(6),0,0);
                }
                v.setContentDescription(ch+"，长按 "+alt);
                v.setOnLongClickListener(x->{literal(alt);return true;});
            }
            if(i==2)back(row,1.48f);
        }
    }
    private void split(){
        if(code.isEmpty()){literal("'");return;}
        if(caret>0 && code.charAt(caret-1)!='\'' && (caret==code.length()||code.charAt(caret)!='\''))append("'");
    }
    private void pad(){
        String[] groups={"分词","ABC","DEF","GHI","JKL","MNO","PQRS","TUV","WXYZ"};
        for(int i=0;i<3;i++){
            LinearLayout row=row(body,keyHeight);
            String a=new String[]{"，","？","！"}[i];
            key(row,a,.6f,20,aux,()->literal(a));
            for(int j=0;j<3;j++){
                int n=i*3+j;
                String digit=Integer.toString(n+1);
                TextView v=key(row,n==0?groups[n]:digit+"  "+groups[n],1,n==0?16:17,normal,()->{
                    if(n==0)split();else append(digit);
                });
                if(n>0){
                    SpannableString label=new SpannableString(v.getText());
                    label.setSpan(new android.text.style.ForegroundColorSpan(quiet),0,1,0);
                    label.setSpan(new android.text.style.RelativeSizeSpan(.8f),0,1,0);
                    label.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),3,label.length(),0);
                    v.setText(label);
                }
                v.setOnLongClickListener(x->{literal(digit);return true;});
            }
            if(i==0)back(row,.68f);
            else if(i==1)key(row,"清空",.68f,14,aux,()->{reset();refresh();});
            else key(row,"确认",.68f,14,mint,this::accept);
        }
    }
    private void numbers(){
        String[][] rows={{"1","2","3","+"},{"4","5","6","-"},{"7","8","9","/"},{"*","0",".","="}};
        for(int i=0;i<4;i++){
            LinearLayout row=row(body,keyHeight);
            for(String s:rows[i])key(row,s,1,21,normal,()->literal(s));
            if(i==0)back(row,1);
            if(i==1)key(row,"符号",1,15,aux,()->openPage(MARK));
            if(i==2)key(row,"ABC",1,15,aux,()->openPage(NUM));
            if(i==3)key(row,enterLabel(),1,15,actionKey,this::enter);
        }
    }
    private void symbolRows(String[][] rows){
        for(String[] group:rows){
            LinearLayout row=row(body,keyHeight);
            for(String s:group)key(row,s,1,page==EMOJI?23:20,normal,()->literal(s));
        }
        LinearLayout last=row(body,keyHeight);
        key(last,"返回",1.4f,16,actionKey,()->openPage(page));
        if(page==MARK)key(last,asciiMarks?"中文":"英文",1.2f,15,aux,()->{asciiMarks=!asciiMarks;drawKeys();});
        key(last,"123",1.2f,16,aux,()->openPage(NUM));
        space(last,3);back(last,1.2f);key(last,enterLabel(),1.3f,15,actionKey,this::enter);
    }
    private void context(int id){
        InputConnection c=getCurrentInputConnection();if(c!=null&&!secret)c.performContextMenuAction(id);
    }
    private void edit(){
        LinearLayout first=row(body,keyHeight);
        key(first,"全选",1,16,normal,()->context(android.R.id.selectAll));
        key(first,"剪切",1,16,normal,()->context(android.R.id.cut));
        key(first,"复制",1,16,normal,()->context(android.R.id.copy));
        key(first,"粘贴",1,16,normal,()->context(android.R.id.paste));
        LinearLayout second=row(body,keyHeight);
        key(second,"行首",1,16,aux,()->sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_HOME));
        key(second,"↑",1,22,normal,()->sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP));
        key(second,"行尾",1,16,aux,()->sendDownUpKeyEvents(KeyEvent.KEYCODE_MOVE_END));
        LinearLayout third=row(body,keyHeight);
        key(third,"←",1,22,normal,()->sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT));
        key(third,"↓",1,22,normal,()->sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN));
        key(third,"→",1,22,normal,()->sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT));
        LinearLayout last=row(body,keyHeight);
        key(last,"返回",1.1f,16,actionKey,()->openPage(EDIT));space(last,2);back(last,1);
    }
    // Search only on demand. A preview changes one reading, then decodes the
    // entire sequence again. Keep the original keystrokes until explicit commit.
    private void repair(){
        if(correction!=null||revised!=null){clearRepairs();expanded=false;refresh();return;}
        if(repairs!=null){
            if(editing!=null && editing.changed())revised=editing.result();
            repairs=null;editing=null;expanded=false;refresh();return;
        }
        if(model==null || choices.isEmpty() || secret)return;
        Decoder.Word top=choices.get(0);
        editing=WordEditor.supports(code,top)?new WordEditor(code,filter,top):null;
        repairs=Collections.emptyList();
        if(nine){
            String prior=incognito?"":previous;
            List<Decoder.Word> ordinary=model.lookup(code,filter,prior);
            // A term pack or a learned preference may have changed the
            // displayed sentence. Only suggest edits for that same original.
            if(!ordinary.isEmpty() && ordinary.get(0).text.equals(top.text))
                repairs=model.corrections(code,filter,prior);
        }
        if(editing==null && repairs.isEmpty()){
            repairs=null;
            Toast.makeText(this,"没有其他读音，滑动空格可修改数字",Toast.LENGTH_SHORT).show();
            return;
        }
        if(!nine && editing!=null)editing.selected=0;
        expanded=true;refresh();
    }
    private void editLetters(LinearLayout letters){
        WordEditor draft=editing;
        String text=draft.text();
        TextView selected=null;
        for(int i=0;i<text.length();i++){
            int index=i;
            String c=text.substring(i,i+1);
            boolean marked=draft.naming && draft.anchor>=0 && i>=draft.anchor && i<=Math.max(draft.anchor,draft.limit);
            TextView tile=chip(letters,c,marked||i==draft.selected,21,()->{
                if(editing!=draft)return;
                if(draft.naming)draft.mark(index);else draft.selected=index;
                drawStrip();drawKeys();
            });
            tile.setContentDescription("第"+(i+1)+"字 "+c+"，点按替换");
            if(draft.naming)tile.setContentDescription("选词第"+(i+1)+"字 "+c);
            if(i==draft.selected||marked)selected=tile;
        }
        if(selected!=null){
            TextView target=selected;
            letters.post(()->target.requestRectangleOnScreen(new Rect(0,0,target.getWidth(),target.getHeight()),true));
        }
    }
    // A deliberate request to edit a non-leading candidate should keep
    // that entire sentence, not quietly switch back to the decoder's first.
    private void editCandidate(Decoder.Word word,int index){
        if(model==null || secret || !choices.contains(word) || !WordEditor.supports(code,word))return;
        editing=new WordEditor(code,filter,word);
        editing.selected=index;repairs=Collections.emptyList();
        expanded=true;refresh();
    }
    private void commitDraft(WordEditor draft){
        if(draft!=editing || !draft.changed() || !active || secret)return;
        Decoder.Word selected=draft.result();
        choices.add(0,selected);
        if(!choose(selected,true))choices.remove(selected);
    }
    private void alternatives(LinearLayout lines,WordEditor draft,List<WordEditor.Option> options,
                              int from,int to,int columns){
        int index=draft.selected;
        for(int start=from;start<to;start+=columns){
            LinearLayout line=row(lines,keyHeight);
            int stop=Math.min(start+columns,to);
            for(int i=start;i<stop;i++){
                WordEditor.Option option=options.get(i);
                String label=option.single()?option.after:option.before+" → "+option.after;
                TextView key=key(line,label,1,option.single()?20:16,option.single()?normal:mint,()->{
                    if(editing!=draft || index!=draft.selected || secret)return;
                    draft.replace(option);drawStrip();drawKeys();
                });
                key.setContentDescription("换后 "+option.preview);
                key.setTooltipText("读音 "+option.reading.replace('\'',' '));
            }
            for(int i=stop-start;i<columns;i++)
                line.addView(new Space(this),new LinearLayout.LayoutParams(0,-1,1));
        }
    }
    private void replacements(LinearLayout lines){
        WordEditor draft=editing;
        WordEditor.Options options=draft.choices(model);
        List<WordEditor.Option> singles=options.singles,phrases=options.phrases;
        if(singles.isEmpty() && phrases.isEmpty()){
            TextView tip=key(row(lines,keyHeight),"暂无同码候选，试试相邻的字",1,15,bg,()->{});
            tip.setClickable(false);return;
        }
        // Start with familiar single characters. Keep both sides of a
        // collocation in sight, with more options in the same scroll view.
        int first=Math.min(singles.size(),12),second=Math.min(phrases.size(),6);
        alternatives(lines,draft,singles,0,first,6);
        alternatives(lines,draft,phrases,0,second,3);
        alternatives(lines,draft,singles,first,singles.size(),6);
        alternatives(lines,draft,phrases,second,Math.min(phrases.size(),24),3);
    }
    private void highlight(TextView view,String before,String after) {
        if(before.equals(after))return;
        SpannableString label=new SpannableString(after);
        int left=0,last=after.length();
        if(before.length()!=last){
            while(left<Math.min(last,before.length())&&before.charAt(left)==after.charAt(left))left++;
            while(last>left && last+before.length()-after.length()>left &&
                    before.charAt(last+before.length()-after.length()-1)==after.charAt(last-1))last--;
        }
        for(int i=left;i<last;i++){
            if(before.length()==after.length() && before.charAt(i)==after.charAt(i))continue;
            label.setSpan(new android.text.style.ForegroundColorSpan(accent),i,i+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            label.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),i,i+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        view.setText(label);
    }
    private void selectPage(LinearLayout bar,int first) {
        for(int i=0;i<bar.getChildCount();i++){
            TextView page=(TextView)bar.getChildAt(i);
            boolean active=first/5==i;
            page.setSelected(active);
            page.setTextColor(active?actionInk:ink);
            page.setTypeface(active?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        }
    }
    private void sentences(ScrollView sv,LinearLayout lines){
        final LinearLayout bar=jumps;
        String first=choices.get(0).text;
        int height=keyHeight*4/5;
        for(int i=0;i<choices.size();i++){
            Decoder.Word w=choices.get(i);
            // Allow wrapping at narrow widths and larger system font scales.
            int rows=Math.max(1,(w.text.length()+19)/20);
            LinearLayout line=row(lines,height*rows);
            if(i%5==0 && i<20){
                int start=i+1;
                TextView page=key(bar,start+"–"+Math.min(start+4,choices.size()),1,14,mint,()->{
                    sv.scrollTo(0,line.getTop());selectPage(bar,start-1);
                });
                StateListDrawable selector=new StateListDrawable();
                selector.addState(new int[]{android.R.attr.state_selected},
                        new InsetDrawable(fill(actionKey,8),dp(2),dp(3),dp(2),dp(3)));
                selector.addState(new int[]{},page.getBackground());page.setBackground(selector);
                page.setContentDescription("跳到第 "+start+" 条候选");
            }
            TextView choice=key(line,w.text,6,18,normal,()->choose(w,true));
            choice.setMaxLines(rows*2);
            choice.setContentDescription("第 "+(i+1)+" 条候选 "+w.text);
            if(i<20 && w.text.length()>=4 && w.used==code.length())highlight(choice,first,w.text);
            enablePin(choice,w);
            if(!secret && (incognito || !w.text.equals(pins.getString(pinKey(),""))) &&
                    WordEditor.supports(code,w) && correction==null && code.indexOf('\'')<0){
                TextView edit=key(line,"改",1,15,mint,()->editCandidate(w,0));
                edit.setContentDescription("修改第 "+(i+1)+" 条候选 "+w.text);
            }
        }
        selectPage(bar,0);
        sv.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            int firstVisible=0;
            while(firstVisible<lines.getChildCount() && lines.getChildAt(firstVisible).getBottom()<=y)
                firstVisible++;
            selectPage(bar,firstVisible);
        });
    }

    private void expandedKeys(){
        boolean manual=repairs!=null&&editing!=null;

        ScrollView sv=new ScrollView(this);
        LinearLayout lines=column();sv.addView(lines);
        body.addView(sv,new LinearLayout.LayoutParams(-1,dp(keyHeight*4)));
        if(repairs!=null){
            sv.setVerticalScrollBarEnabled(true);
            if(manual && editing.naming){naming(lines,editing);return;}
            if(manual && editing.selected>=0){replacements(lines);return;}
            if(manual && editing.changed()){review(lines,editing);return;}
            if(manual && repairs.isEmpty()){
                key(row(lines,keyHeight),"点上面的字，换成其他候选",1,15,bg,()->{}).setClickable(false);
                return;
            }
            for(Decoder.Correction item:repairs){
                LinearLayout l=row(lines,keyHeight);
                Runnable select=()->{
                    if(repairs==null || !repairs.contains(item))return;
                    correction=item;repairs=null;editing=null;expanded=false;refresh();
                };
                String range="第"+(item.index+1)+"字  "+item.from+" → "+item.to;
                key(l,range,1,15,mint,select);
                TextView sentence=key(l,item.text,1.25f,18,normal,select);
                sentence.setContentDescription("预览"+item.text+"，选择后仍需确认上屏");
            }
            return;
        }
        if(jumps!=null){jumps.removeAllViews();sentences(sv,lines);return;}
        int n=choices.size();
        for(int first=0;first<n;){
            int count=0,units=0;
            while(first+count<n && count<6) {
                int length=Math.max(2,choices.get(first+count).text.length()+1);
                if(count>0 && units+length>14)break;
                count++;units+=length;
            }
            LinearLayout row=row(lines,keyHeight);
            for(int i=0;i<count;i++){
                Decoder.Word w=choices.get(first+i);
                enablePin(key(row,w.text,Math.max(2,w.text.length()+1),19,normal,()->choose(w,true)),w);
            }
            first+=count;
        }
    }
}
