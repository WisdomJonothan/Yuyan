package io.github.wisdomjonothan.yuyan;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import java.io.*;

public final class HomeActivity extends Activity {
    private static final int INK=0xff162e32, TEAL=0xff006f65, QUIET=0xff586e73, WHITE=Color.WHITE;
    private SharedPreferences prefs;
    private LinearLayout root;
    private TextView status,voiceStatus;
    private final Map<String,Switch> switches=new LinkedHashMap<>();
    private RadioGroup hands,skins;
    private EditText phrases;
    private static final int IMPORT=71, EXPORT=72;
    private void notifyUser(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}

    private void pickFile(int op){
        Intent intent;
        if(op==IMPORT){
            intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*");
        }else{
            if(prefs.getString("phrases","").isEmpty()){notifyUser("请先保存要导出的短语");return;}
            intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/tab-separated-values");
            intent.putExtra(Intent.EXTRA_TITLE,"yuyan-phrases.tsv");
        }
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(intent,op);}
        catch(android.content.ActivityNotFoundException e){notifyUser("设备上没有可用的文件选择器");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null || (request!=IMPORT && request!=EXPORT))return;
        android.net.Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){notifyUser("请选择系统文件管理器中的文档");return;}
        String saved=prefs.getString("phrases","");
        // Some document providers take time to open. Never block the UI or IME
        // on provider I/O, and never retain access after the user-selected file.
        new Thread(()->{
            try{
                if(request==IMPORT){
                    PhraseBook file;
                    try(InputStream in=getContentResolver().openInputStream(uri)){file=PhraseBook.read(in);}
                    runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())mergeDraft(file);});
                }else{
                    PhraseBook book=PhraseBook.parse(saved,' ');
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){book.write(out);}
                    runOnUiThread(()->notifyUser("已导出 "+book.entries.size()+" 条已保存的短语"));
                }
            }catch(IOException|RuntimeException e){
                runOnUiThread(()->notifyUser(request==IMPORT?"导入失败，请检查 UTF-8、制表符和 500 条上限。现有短语已保留。":"导出未完成，请重试"));
            }
        },"Yuyan-phrases").start();
    }
    private void mergeDraft(PhraseBook file){
        try{
            if(file.entries.isEmpty()){notifyUser("文件里没有短语");return;}
            PhraseBook draft=PhraseBook.parse(phrases.getText().toString(),' ');
            PhraseBook keep=draft.merge(file,false),replace=draft.merge(file,true);
            int conflicts=draft.conflicts(file),added=keep.entries.size()-draft.entries.size();
            AlertDialog.Builder confirm=new AlertDialog.Builder(this).setTitle("导入快捷短语")
                .setMessage("新增 "+added+" 条，编码冲突 "+conflicts+" 条。合并到编辑框后，点「保存短语」才会生效。")
                .setNegativeButton("取消",null)
                .setPositiveButton(conflicts>0?"保留本机":"合并",(d,w)->phrases.setText(keep.format(' ')));
            if(conflicts>0)confirm.setNeutralButton("用文件中的短语",(d,w)->phrases.setText(replace.format(' ')));
            confirm.show();
        }catch(IOException e){notifyUser(e.getMessage());}
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable surface(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;
    }
    private <T extends View> T append(LinearLayout box,T item,int h,int margin){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,h<0?h:dp(h));
        lp.topMargin=dp(margin);box.addView(item,lp);return item;
    }
    private TextView text(LinearLayout parent,String value,int size,int color,boolean bold,int margin){
        TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);
        v.setLineSpacing(dp(3),1);
        if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return append(parent,v,-2,margin);
    }
    private LinearLayout card(String label){
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(surface(WHITE,18));l.setPadding(dp(18),dp(17),dp(18),dp(18));
        append(root,l,-2,16);text(l,label,18,INK,true,0);return l;
    }
    private void button(LinearLayout parent,String title,boolean primary,Runnable action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(title);
        b.setTextColor(primary?WHITE:TEAL);b.setTextSize(16);b.setElevation(0);
        b.setStateListAnimator(null);b.setBackground(surface(primary?TEAL:0xffe4f4ef,13));
        b.setOnClickListener(v->action.run());append(parent,b,50,12);
    }
    private void toggle(LinearLayout box,String label,String key,boolean fallback){
        Switch s=new Switch(this);s.setText(label);s.setTextColor(INK);s.setTextSize(15);
        s.setChecked(prefs.getBoolean(key,fallback));
        s.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean(key,on).apply());
        switches.put(key,s);
        append(box,s,50,2);
    }
    private void inputPicker(){
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker();
    }
    private String versionName(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(android.content.pm.PackageManager.NameNotFoundException e){return "";}
    }
    private void manageLearning(){
        if(prefs.getBoolean("private",false)){
            notifyUser("隐私模式下不读取选词记忆");return;
        }
        SharedPreferences store=getSharedPreferences("learned",MODE_PRIVATE);
        PersonalWords words=new PersonalWords();
        words.load(store.getString("words",""),store.getString("readings",""));
        List<String> codes=words.codes();
        if(codes.isEmpty()){notifyUser("还没有记住的词");return;}
        String[] labels=new String[codes.size()];
        for(int i=0;i<codes.size();i++){
            String key=codes.get(i);
            labels[i]=words.value(key)+"   ·   "+key;
        }
        new AlertDialog.Builder(this).setTitle("选择要忘记的词")
            .setItems(labels,(dialog,index)->{
                String key=codes.get(index),value=words.value(key);
                new AlertDialog.Builder(this).setTitle("忘记“"+value+"”？")
                    .setMessage("只删除这个键码下的选词和句中偏好。")
                    .setNegativeButton("取消",null).setPositiveButton("忘记",(d,w)->{
                        if(prefs.getBoolean("private",false))return;
                        words.load(store.getString("words",""),store.getString("readings",""));
                        if(!value.equals(words.value(key)))return;
                        words.remove(key);
                        store.edit().putString("words",words.save()).putString("readings",words.readings()).apply();
                        prefs.edit().putInt("resetVersion",prefs.getInt("resetVersion",0)+1).apply();
                        notifyUser("已忘记");
                    }).show();
            }).setNegativeButton("取消",null).show();
    }

    private void clearLearning(){
        new AlertDialog.Builder(this).setTitle("清除选词记忆？")
            .setMessage("清除本机长期学习和本次运行的选词记忆。置顶词和快捷短语会保留。")
            .setNegativeButton("取消",null).setPositiveButton("清除",(d,w)->{
                getSharedPreferences("learned",MODE_PRIVATE).edit().clear().apply();
                prefs.edit().putInt("resetVersion",prefs.getInt("resetVersion",0)+1).apply();
                notifyUser("已清除选词记忆");
            }).show();
    }
    protected void onCreate(Bundle saved){
        super.onCreate(saved);
        prefs=getSharedPreferences("settings",Context.MODE_PRIVATE);
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(root);setContentView(scroll);
        root.setPadding(dp(20),dp(40),dp(20),dp(40));
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            root.setPadding(dp(20)+insets.getSystemWindowInsetLeft(),dp(22)+insets.getSystemWindowInsetTop(),
                dp(20)+insets.getSystemWindowInsetRight(),dp(28)+insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout brand=new LinearLayout(this);brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon=new ImageView(this);icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        brand.addView(icon,new LinearLayout.LayoutParams(dp(49),dp(49)));
        TextView name=new TextView(this);name.setText("   语燕拼音");name.setTextSize(25);
        name.setTextColor(INK);name.setTypeface(Typeface.DEFAULT,Typeface.BOLD);brand.addView(name);
        append(root,brand,60,0);
        status=text(root,"正在检查输入法状态…",15,TEAL,true,12);
        LinearLayout setup=card("开始使用");
        text(setup,"先在系统中启用语燕，再将它选为当前键盘。可以随时切回原输入法。",14,QUIET,false,7);
        button(setup,"1   打开系统键盘设置",true,()->startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button(setup,"2   选择语燕拼音",false,this::inputPicker);
        LinearLayout test=card("试打一下");
        text(test,"打 nihao 或九键 64426 选「你好」。滑动空格修改拼音。长句里有错字时，点「纠音」或「改字」，点错字，可换同音字、相邻词或调整分词。检查后点「上屏」，也可点「完成」暂存。展开长句后，点最上方的错字直接改首选。还可预览同一处错误在其他位置的替换，点「撤回上步」撤销整次操作。",14,QUIET,false,7);
        EditText field=new EditText(this);field.setHint("在这里试打");field.setTextColor(INK);
        field.setHintTextColor(QUIET);field.setTextSize(18);field.setSaveEnabled(false);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        append(test,field,82,12);
        if(VoiceInput.TYPE!=null){
            LinearLayout speech=card("离线语音草稿");
            voiceStatus=text(speech,"",15,TEAL,true,8);
            text(speech,"九键、26 键都可以在中文键盘点「听写」开始录音，再点「结束听写」。可以接着点「说修改指令」，说「小是黄晓明的晓」。核对后点「上屏」。",14,INK,false,8);
            text(speech,"首次听写需解压约 69 MB。默认录 30 秒，听写时点「连续听写」可延长到 2 分钟。切换输入框会清空草稿，隐私模式和敏感输入框不显示听写。",14,QUIET,false,6);
            button(speech,"个人语音词典",false,()->new VoiceTermsDialog(this,prefs).show());
            button(speech,"麦克风权限",false,()->{
                if(VoiceInput.granted(this))notifyUser("已经允许麦克风，点键盘上的「听写」才会录音");
                else VoiceInput.request(this);
            });
        }
        LinearLayout look=card("键盘皮肤");
        text(look,"在键盘上点「皮肤」也能直接试色。",14,QUIET,false,6);
        skins=append(look,new RadioGroup(this),-2,6);
        for(Skin skin:Skin.values()){
            RadioButton choice=new RadioButton(this);
            Skin.Colors c=skin.colors(getResources().getConfiguration());
            choice.setId(View.generateViewId());choice.setText(skin.label);choice.setTextSize(16);
            choice.setTextColor(c.ink);
            choice.setBackground(skin.illustrated()?new Scenery(skin,true):surface(c.base,12));
            choice.setButtonTintList(android.content.res.ColorStateList.valueOf(c.accent));
            GradientDrawable swatch=surface(c.action,6);
            swatch.setBounds(0,0,dp(36),dp(24));choice.setCompoundDrawables(null,null,swatch,null);
            choice.setPadding(dp(5),0,dp(14),0);
            RadioGroup.LayoutParams lp=new RadioGroup.LayoutParams(-1,dp(48));lp.topMargin=dp(5);
            skins.addView(choice,lp);
        }
        skins.setOnCheckedChangeListener((group,id)->{
            int index=group.indexOfChild(group.findViewById(id));
            if(index>=0)Skin.values()[index].save(prefs);
        });
        LinearLayout settings=card("键盘偏好");
        toggle(settings,"默认使用九宫格","nine",false);
        toggle(settings,"加高按键","large",false);
        toggle(settings,"按键触感","haptic",true);
        toggle(settings,"本次运行记住选词","memory",true);
        toggle(settings,"上屏联想与成语续写","suggest",true);
        toggle(settings,"聊天短句补全","chatHints",true);
        text(settings,"输入 lszyaq 或九键 579927，点「续 路上注意安全」即可上屏。也可试试 woys 或 xiex。空格仍选首项，隐私模式下不提示。",14,INK,false,3);
        toggle(settings,"隐私模式","private",false);
        text(settings,"单手布局",15,INK,true,12);
        hands=append(settings,new RadioGroup(this),50,3);
        hands.setOrientation(RadioGroup.HORIZONTAL);
        String[] positions={"全宽","左手","右手"};
        for(int i=0;i<positions.length;i++){
            RadioButton choice=new RadioButton(this);choice.setText(positions[i]);choice.setTextSize(14);
            choice.setTextColor(INK);choice.setId(View.generateViewId());
            hands.addView(choice,new RadioGroup.LayoutParams(0,-1,1));
        }
        hands.setOnCheckedChangeListener((group,id)->{
            int index=group.indexOfChild(group.findViewById(id));
            if(index>=0)prefs.edit().putInt("hand",index).apply();
        });
        text(settings,"支持常规竖屏手机。侧栏可直接换手或恢复全宽。键盘偏好在下次打开键盘时应用。",14,QUIET,false,6);
        LinearLayout terms=card("专业词库");
        text(terms,"只打开常用领域。两种键盘都能打全拼或每个字的首字母。完整术语可排第一，简拼和句中术语需留意候选栏。",14,QUIET,false,7);
        toggle(terms,"科技  ·  深度学习", "tech",false);
        toggle(terms,"办公  ·  会议纪要", "office",false);
        toggle(terms,"工程  ·  机械设计", "engineering",false);
        text(terms,"试试输入 sdxx 或九键 7399，再点「深度学习」。也可以在整句中打全拼。",14,QUIET,false,8);
        LinearLayout learn=card("个人学习");
        toggle(learn,"在本机长期记住选词","learnWords",false);
        text(learn,"默认关闭。开启后，记住手动点选并上屏的 2–6 字词典短词和对应键码，最多 24 键。改字时可点「记词」，选首尾两字，明确保存姓名等短词。",14,QUIET,false,8);
        toggle(learn,"选两次再记","learnTwice",false);
        text(learn,"仅在开启长期记忆后生效。同一输入框中，同一键码连续点选同一个词两次才保存。中间选其他键码的词不影响计数。「本次运行记住选词」、手动记词和置顶不受影响。",14,QUIET,false,8);
        text(learn,"最多 256 条，明文保存在本机。隐私模式、密码框及要求停用个性化的应用不读写这些记录。关闭开关会暂停使用，已有记录可单独清除。",14,QUIET,false,8);
        text(learn,"同一键盘全拼时也会提供包含短词的句子。拼音完全相同且独立选过两次，或明确记过的词，才会提升整句到首位。点「还原」可暂时收起。",14,QUIET,false,8);
        button(learn,"管理已记住的词",false,this::manageLearning);
        button(learn,"清除选词记忆",false,this::clearLearning);
        LinearLayout custom=card("快捷短语");
        text(custom,"26 键输入 orq、osj、oxq 可选日期、时间、星期。每行用空格隔开缩写和短语。例如保存 wdr 我到了，九键打 937 也可点选。",14,QUIET,false,6);
        phrases=new EditText(this);phrases.setText(prefs.getString("phrases",""));
        phrases.setHint("wdr 我到了");phrases.setTextSize(16);phrases.setGravity(Gravity.TOP);
        phrases.setTextColor(INK);phrases.setHintTextColor(QUIET);
        phrases.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        phrases.setSaveEnabled(false);
        phrases.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        append(custom,phrases,110,10);
        button(custom,"保存短语",false,()->{
            try{
                PhraseBook book=PhraseBook.parse(phrases.getText().toString(),' ');
                prefs.edit().putString("phrases",book.format(' ')).apply();
                notifyUser("已保存 "+book.entries.size()+" 条短语");
            }catch(IOException e){notifyUser(e.getMessage());}
        });
        text(custom,"与电脑交换 TSV 文件。最多 500 条，缩写用 2–24 个小写字母。导出的是已保存的明文短语，请选择可信位置。",14,QUIET,false,12);
        button(custom,"导入电脑短语",false,()->pickFile(IMPORT));
        button(custom,"导出已保存的短语",false,()->pickFile(EXPORT));
        text(custom,"长按完整候选可置顶，再次长按取消。26 键优先显示短语。九键保留原首选，短语排在后面。",14,QUIET,false,12);
        button(custom,"清除所有置顶词",false,()->new android.app.AlertDialog.Builder(this)
            .setTitle("清除置顶词？").setMessage("九键和 26 键的置顶记录都将删除，自定义短语保留。")
            .setNegativeButton("取消",null).setPositiveButton("清除",(d,which)->{
                getSharedPreferences("pins",MODE_PRIVATE).edit().clear().apply();
                Toast.makeText(this,"已清除置顶记录",Toast.LENGTH_SHORT).show();
            }).show());
        LinearLayout about=card("离线与隐私");
        text(about,"本版使用本地词典和联想数据，无联网权限。自定义短语和置顶词仅存储在本机。隐私模式暂停联想、记忆和个人短语，系统标记的密码框自动切换为英文或数字。",14,QUIET,false,8);
        text(about,"长按字母输入数字或符号，空格左右滑动移动光标。键盘顶部可切换九键和 26 键，长按「中/英」切换系统输入法。",14,QUIET,false,10);
        text(about,"语燕 "+versionName()+"   ·   GPL-3.0\n词库由雾凇拼音、万象词频与语燕短语编译。",13,QUIET,false,12);
        button(about,"开源项目与许可",false,()->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/WisdomJonothan/Yuyan")));}
            catch(android.content.ActivityNotFoundException ignored){}
        });
    }
    protected void onResume(){
        super.onResume();
        if(voiceStatus!=null)voiceStatus.setText(VoiceInput.granted(this)?"已授权 · 按需录音":"未授权 · 仍可打字");
        for(Map.Entry<String,Switch> item:switches.entrySet()){
            Switch toggle=item.getValue();
            toggle.setChecked(prefs.getBoolean(item.getKey(),toggle.isChecked()));
        }
        hands.check(hands.getChildAt(Math.min(2,Math.max(0,prefs.getInt("hand",0)))).getId());
        skins.check(skins.getChildAt(Skin.read(prefs).ordinal()).getId());
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        boolean enabled=false,active=false;
        String id=Settings.Secure.getString(getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
        for(InputMethodInfo info:imm.getEnabledInputMethodList())if(getPackageName().equals(info.getPackageName())){
            enabled=true;active=info.getId().equals(id);
        }
        status.setText(active?"正在使用语燕":enabled?"语燕已启用，请选择键盘":"尚未启用语燕键盘");
    }
}
