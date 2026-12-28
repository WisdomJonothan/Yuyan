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
    private static final int TYPE=0, NUM=1, MARK=2, EMOJI=3, EDIT=4;
    private static final int TEAL=0xff04776d;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService loader=Executors.newSingleThreadExecutor();
    private final Map<String,String> phrases=new HashMap<>();
    private final Map<String,String[]> symbols=new HashMap<>();
    private final List<Decoder.Word> choices=new ArrayList<>();
    private Decoder model;
    private SharedPreferences prefs,pins;
    private LinearLayout shell,board,body,strip;
    private String code="", filter="", previous="";
    private int page=TYPE, bg,normal,aux,ink,quiet,mint,accent,keyHeight;
    private boolean nine,chinese=true,upper,caps,secret,incognito,haptic,remember,suggest,dead,failed,expanded;
    private boolean numeric,landscape,forcedPrivate,asciiMarks;
    private int hand;
    private long lastShift, lastCommit;
    private int expectedSelection=-1;

    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private ByteBuffer map(String name)throws IOException{
        try(AssetFileDescriptor f=getAssets().openFd(name);
            FileInputStream stream=new FileInputStream(f.getFileDescriptor())){
            return stream.getChannel().map(FileChannel.MapMode.READ_ONLY,f.getStartOffset(),f.getLength());
        }
    }
    public void onCreate(){
        super.onCreate();
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        pins=getSharedPreferences("pins",MODE_PRIVATE);
        loader.execute(()->{
            try{
                Decoder loaded=new Decoder(map("pinyin.yym"),map("joins.bin"),getAssets().open("syllables.txt"),getAssets().open("follow.tsv"));
                loaded.loadContext(getAssets().open("qwen-context.tsv"));
                for(char digit='2';digit<='9';digit++)loaded.lookup(String.valueOf(digit),"","");
                Map<String,String[]> extra=new HashMap<>();
                try(BufferedReader reader=new BufferedReader(new InputStreamReader(getAssets().open("symbols.tsv"),StandardCharsets.UTF_8))){
                    String s;
                    while((s=reader.readLine())!=null){
                        String[] a=s.split("\t");
                        if(!s.startsWith("#")&&a.length>1)extra.put(a[0],Arrays.copyOfRange(a,1,a.length));
                    }
                }
                handler.post(()->{if(!dead){model=loaded;symbols.putAll(extra);refresh();}});
            }catch(IOException|RuntimeException e){
                android.util.Log.w("Yuyan","Packaged lexicon unavailable",e);
                handler.post(()->{failed=true;if(!dead)refresh();});
            }
        });
    }
    public void onDestroy(){dead=true;stopDelete();loader.shutdownNow();handler.removeCallbacksAndMessages(null);super.onDestroy();}
    public boolean onEvaluateFullscreenMode(){return false;}
    private void readSettings(){
        nine=prefs.getBoolean("nine",false);
        remember=prefs.getBoolean("memory",true);
        suggest=prefs.getBoolean("suggest",true);
        haptic=prefs.getBoolean("haptic",true);
        boolean dark=prefs.getBoolean("autoTheme",true)
            ? (getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
            : prefs.getBoolean("dark",false);
        bg=dark?0xff191f23:0xffe1e9e9;
        normal=dark?0xff353e44:0xffffffff;
        aux=dark?0xff293238:0xffcbd8d8;
        ink=dark?0xffecf5f4:0xff152a2e;
        quiet=dark?0xffadc1bf:0xff476362;
        mint=dark?0xff194944:0xffd1f3e7;
        accent=dark?0xff9aead4:0xff00665b;
        Configuration config=getResources().getConfiguration();
        landscape=config.orientation==Configuration.ORIENTATION_LANDSCAPE;
        keyHeight=landscape?40:prefs.getBoolean("large",false)?65:56;
        hand=landscape || config.screenWidthDp<352 || config.screenWidthDp>600?0:prefs.getInt("hand",0);
        incognito=forcedPrivate||prefs.getBoolean("private",false);
        phrases.clear();
        for(String row:prefs.getString("phrases","").split("\\r?\\n")){
            int i=row.indexOf(' ');
            if(i>0)phrases.put(row.substring(0,i),row.substring(i+1));
        }
        if(!remember || incognito)if(model!=null)model.forget();
    }
    public View onCreateInputView(){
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
    private void positionBoard(){
        shell.setBackgroundColor(bg);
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
        stopDelete();reset();expectedSelection=info.initialSelStart;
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
        super.onStartInputView(info,restarting);readSettings();refresh();
    }
    public void onFinishInputView(boolean finishing){stopDelete();reset();super.onFinishInputView(finishing);}
    public void onFinishInput(){stopDelete();reset();super.onFinishInput();}
    public void onUpdateSelection(int oldStart,int oldEnd,int start,int end,int cs,int ce){
        super.onUpdateSelection(oldStart,oldEnd,start,end,cs,ce);
        if(start!=expectedSelection && start!=oldStart && SystemClock.uptimeMillis()-lastCommit>150 &&
            (!previous.isEmpty()||!code.isEmpty())){
            boolean was=expanded;reset();if(isInputViewShown()){drawStrip();if(was)drawKeys();}
        }
        expectedSelection=start;
    }
    public boolean onKeyDown(int key,KeyEvent event){
        if(key==KeyEvent.KEYCODE_BACK && isInputViewShown() && (expanded||!code.isEmpty()||page!=TYPE&&!numeric)){
            reset();page=numeric?NUM:TYPE;refresh();return true;
        }
        return super.onKeyDown(key,event);
    }

    private void reset(){code="";filter="";previous="";choices.clear();expanded=false;if(model!=null)model.clearPath();}
    private void refresh(){
        if(board==null)return;
        positionBoard();
        board.setBackgroundColor(bg);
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
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x44009685),fill(surface,8),null));
        v.setContentDescription(label);
        v.setOnClickListener(x->{tick(x);action.run();});return v;
    }
    private void tick(View v){if(haptic)v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);}
    private TextView key(LinearLayout l,String title,float weight,float size,int color,Runnable action){
        TextView v=button(title,size,color==TEAL?Color.WHITE:ink,color,action);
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
        TextView v=button(label,size,primary?accent:ink,primary?mint:bg,action);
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
    // A separator constrains the spelling without committing an ambiguous
    // prefix. If the dictionary lacks a phrase, the user can still select
    // a prefix and continue with the codes after that separator.
    private void lookup(){
        String prior=incognito?"":previous;
        if(code.indexOf('\'')<0){
            choices.addAll(model.lookup(code,filter,prior));return;
        }
        String flat=code.replace("'","");
        List<Integer> boundaries=new ArrayList<>();
        for(int i=0;i<code.length();i++)if(code.charAt(i)=='\'')boundaries.add(i-boundaries.size());
        List<Decoder.Word> prefix=model.lookup(firstPart(),filter,prior);
        Set<String> seen=new HashSet<>();
        for(Decoder.Word word:model.lookup(flat,filter,prior)){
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
        if(incognito || secret || word.used!=code.length() || word.text.length()>40 ||
            (!nine && word.text.equals(shortcut())))return;
        v.setOnLongClickListener(x->{
            if(incognito || secret || !choices.contains(word))return true;
            String k=pinKey();
            boolean pinned=word.text.equals(pins.getString(k,""));
            if(pinned)pins.edit().remove(k).apply();
            else if(pins.contains(k)||pins.getAll().size()<500)pins.edit().putString(k,word.text).apply();
            else {Toast.makeText(this,"已置顶 500 条，请先取消部分置顶",Toast.LENGTH_SHORT).show();return true;}
            tick(x);
            Toast.makeText(this,pinned?"已取消置顶":"已在本机置顶",Toast.LENGTH_SHORT).show();
            drawStrip();if(expanded)drawKeys();return true;
        });
    }
    private void drawStrip(){
        if(strip==null)return;
        strip.removeAllViews();choices.clear();
        // Keep the key rows in one place as composition starts and ends.
        int header=landscape?28:36, height=landscape?40:48;
        if(code.isEmpty()){
            LinearLayout shortcuts=row(strip,header);
            String[] items=page==TYPE?new String[]{"1","2","3","4","5","6","7","8","9","0"}:
                new String[]{"@","#","%","&","*","(",")","_","-",":"};
            for(String item:items)key(shortcuts,item,1,16,bg,()->literal(item));
        }
        if(!code.isEmpty()){
            if(model!=null){
                if(code.length()==1)model.setHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
                lookup();
            }
            String pinned=incognito||secret?"":pins.getString(pinKey(),"");
            if(!pinned.isEmpty()){
                Decoder.Word chosen=null;
                for(Decoder.Word w:choices)if(w.used==code.length()&&w.text.equals(pinned)) {chosen=w;break;}
                if(chosen!=null)choices.remove(chosen);
                else if(filter.isEmpty())chosen=new Decoder.Word(pinned,code,0,code.length(),false);
                if(chosen!=null)choices.add(0,chosen);
            }
            if(!nine&&!secret){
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
            String py=choices.isEmpty()?code:choices.get(0).spelling.replace('\'',' ');
            chip(group,nine?code+"   "+py:code,true,14,()->{filter="";drawStrip();if(expanded)drawKeys();});
            if(!choices.isEmpty() && choices.get(0).text.equals(pinned))
                chip(group,"已置顶",false,13,()->Toast.makeText(this,"长按候选取消置顶",Toast.LENGTH_SHORT).show());
            if(nine && model!=null){
                for(String syl:model.tones(firstPart()))chip(group,syl,filter.equals(syl),15,()->{
                    filter=filter.equals(syl)?"":syl;drawStrip();if(expanded)drawKeys();
                });
            }else if(!py.equals(code))chip(group,py,false,14,()->{});
            TextView cancel=button("×",22,quiet,bg,()->{reset();refresh();});
            cancel.setContentDescription("取消拼音");pre.addView(cancel,new LinearLayout.LayoutParams(dp(44),-1));
            LinearLayout line=row(strip,height);
            LinearLayout candidates=scrolling(line);
            if(choices.isEmpty())chip(candidates,failed?"词库不可用":model==null?"载入中…":"原文 "+code,false,16,()->commitLiteral());
            for(int i=0;i<Math.min(choices.size(),20);i++){
                Decoder.Word w=choices.get(i);enablePin(chip(candidates,w.text,i==0,20,()->choose(w)),w);
            }
            if(!nine)chip(candidates,code,false,16,this::commitLiteral);
            TextView more=button(expanded?"⌃":"⌄",23,accent,bg,()->{expanded=!expanded;refresh();});
            more.setContentDescription(expanded?"收起候选":"展开候选");line.addView(more,new LinearLayout.LayoutParams(dp(43),-1));
        }else if(!incognito && suggest && model!=null && !previous.isEmpty() && page==TYPE && chinese && !model.after(previous).isEmpty()){
            LinearLayout line=row(strip,height);
            LinearLayout group=scrolling(line);
            for(String item:model.after(previous))chip(group,item,false,18,()->{commit(item);drawStrip();});
            TextView end=button("×",20,quiet,bg,()->{previous="";drawStrip();});
            end.setContentDescription("结束联想");line.addView(end,new LinearLayout.LayoutParams(dp(42),-1));
        }else{
            LinearLayout line=row(strip,height);
            if(!secret){
                plain(line,nine?"26 键":"九键",this::flipLayout);
                plain(line,"表情",()->openPage(EMOJI));plain(line,"编辑",()->openPage(EDIT));
                plain(line,incognito?"隐私中":"隐私",()->{
                    if(!forcedPrivate){
                        incognito=!incognito; prefs.edit().putBoolean("private",incognito).apply();
                    }
                    if(model!=null)model.forget();previous="";drawStrip();
                });
                plain(line,"设置",()->{
                    requestHideSelf(0);
                    startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                });
            }else plain(line,"切换输入法",this::switchKeyboard);
            key(line,"⌄",.7f,20,bg,()->requestHideSelf(0)).setContentDescription("收起键盘");
        }
    }
    private void choose(Decoder.Word w){
        if(secret || !choices.contains(w))return;
        if(model!=null&&remember&&!incognito&&w.used==code.length()&&code.indexOf('\'')<0)model.remember(code,w.text);
        code=code.substring(Math.min(code.length(),w.used));filter="";
        commit(w.text);boolean was=expanded;expanded=false;drawStrip();if(was)drawKeys();
    }
    private void commit(String value){
        InputConnection c=getCurrentInputConnection();
        if(c==null || value.isEmpty())return;
        lastCommit=SystemClock.uptimeMillis();
        if(expectedSelection>=0)expectedSelection+=value.length();
        if(!c.commitText(value,1))return;
        if(incognito || !chinese || !suggest)previous="";
        else{
            String s=previous+value;
            int i=s.length();
            while(i>0 && s.length()-i<14 && s.charAt(i-1)>=0x3400 && s.charAt(i-1)<=0x9fff)i--;
            previous=s.substring(i);
        }
    }
    private void commitLiteral(){String s=code;reset();commit(s);refresh();}
    private void accept(){
        if(code.isEmpty())return;
        if(choices.isEmpty()){commitLiteral();return;}
        int loops=0;
        while(!choices.isEmpty()&&!code.isEmpty()&&loops++<12)choose(choices.get(0));
        if(!code.isEmpty())commitLiteral();
    }
    private void append(String value){
        if(code.length()>=48)return;
        if(secret||!chinese||page!=TYPE){commit(value);return;}
        code+=value;drawStrip();
    }
    private void literal(String s){
        boolean refresh=!code.isEmpty()||!previous.isEmpty();accept();commit(s);
        if(refresh||!previous.isEmpty())drawStrip();
    }
    private void flipLayout(){
        if(secret)return;
        accept();nine=!nine;prefs.edit().putBoolean("nine",nine).apply();chinese=true;page=TYPE;previous="";refresh();
    }
    private void openPage(int target){
        if(secret&&(target==EDIT||target==EMOJI))return;
        accept();page=page==target?TYPE:target;previous="";asciiMarks=!chinese;refresh();
    }
    private void language(){
        if(secret){page=TYPE;chinese=false;}
        else {accept();chinese=!chinese;page=TYPE;}
        upper=caps=false;previous="";refresh();
    }
    private void switchKeyboard(){
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        imm.showInputMethodPicker();
    }
    private void deleteOne(){
        if(!code.isEmpty()){
            code=code.substring(0,code.length()-1);filter="";boolean was=expanded;expanded=false;drawStrip();if(was)drawKeys();return;
        }
        boolean needs=!previous.isEmpty();previous="";
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        if(needs)drawStrip();
    }
    private boolean repeating;
    private final Runnable deleteLoop=new Runnable(){public void run(){if(repeating){deleteOne();handler.postDelayed(this,65);}}};
    private void stopDelete(){repeating=false;handler.removeCallbacks(deleteLoop);}
    private void back(LinearLayout row,float weight){
        TextView key=key(row,"⌫",weight,22,aux,this::deleteOne);key.setContentDescription("删除");
        key.setOnLongClickListener(v->{repeating=true;handler.post(deleteLoop);return true;});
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
        previous="";if(!sendDefaultEditorAction(true))sendKeyChar('\n');drawStrip();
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
                if(action==MotionEvent.ACTION_MOVE&&code.isEmpty()){
                    float delta=e.getX()-x;
                    if(Math.abs(delta)>dp(14)){
                        previous="";sendDownUpKeyEvents(delta<0?KeyEvent.KEYCODE_DPAD_LEFT:KeyEvent.KEYCODE_DPAD_RIGHT);
                        x=e.getX();moved=true;
                    }
                }
                if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                    v.setPressed(false);if(action==MotionEvent.ACTION_UP&&!moved)v.performClick();
                }
                return true;
            }
        });
    }
    private void bottom(){
        LinearLayout row=row(body,keyHeight);
        key(row,"123",1.45f,16,aux,()->openPage(NUM));
        key(row,"符",1.15f,16,aux,()->openPage(MARK));
        key(row,chinese?"，":",",.9f,19,normal,()->literal(chinese?"，":","));
        space(row,3.45f);
        key(row,chinese?"。":".",.9f,18,normal,()->literal(chinese?"。":"."));
        TextView lang=key(row,secret?"切换":chinese?"中":"英",1.18f,17,aux,secret?this::switchKeyboard:this::language);
        lang.setOnLongClickListener(v->{switchKeyboard();return true;});
        key(row,enterLabel(),1.8f,15,TEAL,this::enter);
    }
    private void drawKeys(){
        if(body==null)return;
        stopDelete();body.removeAllViews();
        if(expanded){expandedKeys();return;}
        if(page==TYPE){if(nine&&chinese&&!secret)pad();else letters();bottom();return;}
        if(page==NUM){numbers();return;}
        if(page==EDIT){edit();return;}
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
    private void letters(){
        String[] rows={"qwertyuiop","asdfghjkl","zxcvbnm"};
        String[] hold={"1234567890","@#¥%&-+()","！？”：；、/"};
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
                v.setOnLongClickListener(x->{literal(alt);return true;});
            }
            if(i==2)back(row,1.48f);
        }
    }
    private void split(){
        if(code.isEmpty()){literal("'");return;}
        if(!code.endsWith("'"))append("'");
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
            if(i==3)key(row,enterLabel(),1,15,TEAL,this::enter);
        }
    }
    private void symbolRows(String[][] rows){
        for(String[] group:rows){
            LinearLayout row=row(body,keyHeight);
            for(String s:group)key(row,s,1,page==EMOJI?23:20,normal,()->literal(s));
        }
        LinearLayout last=row(body,keyHeight);
        key(last,"返回",1.4f,16,TEAL,()->openPage(page));
        if(page==MARK)key(last,asciiMarks?"中文":"英文",1.2f,15,aux,()->{asciiMarks=!asciiMarks;drawKeys();});
        key(last,"123",1.2f,16,aux,()->openPage(NUM));
        space(last,3);back(last,1.2f);key(last,enterLabel(),1.3f,15,TEAL,this::enter);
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
        key(last,"返回",1.1f,16,TEAL,()->openPage(EDIT));space(last,2);back(last,1);
    }
    private void expandedKeys(){
        ScrollView sv=new ScrollView(this);
        LinearLayout lines=column();sv.addView(lines);body.addView(sv,new LinearLayout.LayoutParams(-1,dp(keyHeight*4)));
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
                enablePin(key(row,w.text,Math.max(2,w.text.length()+1),19,normal,()->choose(w)),w);
            }
            first+=count;
        }
    }
}
