package io.github.wisdomjonothan.yuyan;

import android.app.Activity;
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

public final class HomeActivity extends Activity {
    private static final int INK=0xff162e32, TEAL=0xff006f65, QUIET=0xff586e73, WHITE=Color.WHITE;
    private SharedPreferences prefs;
    private LinearLayout root;
    private TextView status;
    private final Map<String,Switch> switches=new LinkedHashMap<>();
    private RadioGroup hands;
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
        text(test,"九键输入 64426 或在 26 键输入 nihao，点选「你好」。",14,QUIET,false,7);
        EditText field=new EditText(this);field.setHint("在这里试打");field.setTextColor(INK);
        field.setHintTextColor(QUIET);field.setTextSize(18);field.setSaveEnabled(false);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        append(test,field,82,12);
        LinearLayout settings=card("键盘偏好");
        toggle(settings,"默认使用九宫格","nine",false);
        toggle(settings,"跟随系统深色模式","autoTheme",true);
        toggle(settings,"固定深色（关闭跟随后生效）","dark",false);
        toggle(settings,"加高按键","large",false);
        toggle(settings,"按键触感","haptic",true);
        toggle(settings,"本次运行记住选词","memory",true);
        toggle(settings,"上屏后联想","suggest",true);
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
        LinearLayout custom=card("快捷短语");
        text(custom,"26 键输入 orq、osj、oxq 可选日期、时间、星期。自定义短语每行一条，用空格隔开缩写和短语。",14,QUIET,false,6);
        EditText phrases=new EditText(this);phrases.setText(prefs.getString("phrases",""));
        phrases.setHint("wdr 我到了");phrases.setTextSize(16);phrases.setGravity(Gravity.TOP);
        phrases.setTextColor(INK);phrases.setHintTextColor(QUIET);
        phrases.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        phrases.setSaveEnabled(false);
        phrases.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        append(custom,phrases,110,10);
        button(custom,"保存短语",false,()->{
            String source=phrases.getText().toString().trim();
            String[] lines=source.split("\\r?\\n");
            boolean valid=lines.length<=200;
            for(String line:lines)if(!line.isEmpty()&&!line.matches("[a-z]{2,18} [^\\p{Cc}]{1,80}"))valid=false;
            if(valid)prefs.edit().putString("phrases",source).apply();
            Toast.makeText(this,valid?"已保存":"最多 200 条，每条用 2–18 个小写字母、空格和 1–80 字。",Toast.LENGTH_LONG).show();
        });
        text(custom,"长按完整候选可置顶，再次长按取消。自定义短语优先于置顶词。",14,QUIET,false,12);
        button(custom,"清除所有置顶词",false,()->new android.app.AlertDialog.Builder(this)
            .setTitle("清除置顶词？").setMessage("九键和 26 键的置顶记录都将删除，自定义短语保留。")
            .setNegativeButton("取消",null).setPositiveButton("清除",(d,which)->{
                getSharedPreferences("pins",MODE_PRIVATE).edit().clear().apply();
                Toast.makeText(this,"已清除置顶记录",Toast.LENGTH_SHORT).show();
            }).show());
        LinearLayout about=card("离线与隐私");
        text(about,"本版使用本地词典和联想数据，无联网权限。自定义短语和置顶词仅存储在本机。隐私模式暂停联想、记忆和个人短语，系统标记的密码框自动切换为英文或数字。",14,QUIET,false,8);
        text(about,"长按字母输入数字或符号，空格左右滑动移动光标。键盘顶部可切换九键和 26 键，长按「中/英」切换系统输入法。",14,QUIET,false,10);
        text(about,"语燕 0.1.0   ·   GPL-3.0\n词库由雾凇拼音、万象词频与语燕短语编译。",13,QUIET,false,12);
        button(about,"开源项目与许可",false,()->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/WisdomJonothan/Yuyan")));}
            catch(android.content.ActivityNotFoundException ignored){}
        });
    }
    protected void onResume(){
        super.onResume();
        for(Map.Entry<String,Switch> item:switches.entrySet()){
            Switch toggle=item.getValue();
            toggle.setChecked(prefs.getBoolean(item.getKey(),toggle.isChecked()));
        }
        hands.check(hands.getChildAt(Math.min(2,Math.max(0,prefs.getInt("hand",0)))).getId());
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        boolean enabled=false,active=false;
        String id=Settings.Secure.getString(getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
        for(InputMethodInfo info:imm.getEnabledInputMethodList())if(getPackageName().equals(info.getPackageName())){
            enabled=true;active=info.getId().equals(id);
        }
        status.setText(active?"正在使用语燕":enabled?"语燕已启用，请选择键盘":"尚未启用语燕键盘");
    }
}
