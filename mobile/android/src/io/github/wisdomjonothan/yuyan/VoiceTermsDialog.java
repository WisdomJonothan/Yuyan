package io.github.wisdomjonothan.yuyan;

import android.app.*;
import android.content.*;
import android.text.*;
import android.widget.*;

final class VoiceTermsDialog {
    private final Activity activity;
    private final SharedPreferences settings;
    VoiceTermsDialog(Activity activity,SharedPreferences settings){
        this.activity=activity;this.settings=settings;
    }
    private boolean locked(){
        if(!settings.getBoolean("private",false))return false;
        Toast.makeText(activity,"隐私模式下不打开语音词典",Toast.LENGTH_SHORT).show();
        return true;
    }
    void show(){
        if(locked())return;
        VoiceLexicon terms=new VoiceLexicon(settings);
        String[] rows=new String[terms.entries.size()];
        for(int i=0;i<rows.length;i++)rows[i]=terms.entries.get(i).label();
        AlertDialog.Builder dialog=new AlertDialog.Builder(activity).setTitle("个人语音词典")
            .setPositiveButton("新增",(d,w)->edit(terms,null)).setNegativeButton("关闭",null);
        if(rows.length==0)dialog.setMessage("例如听成「小明」，写作「晓明」。填入同句条件「项目」，只在提到项目时替换。");
        else dialog.setItems(rows,(d,i)->edit(terms,terms.entries.get(i)));
        dialog.show();
    }
    private EditText field(LinearLayout box,String hint,int max,String value){
        EditText input=new EditText(activity);
        input.setHint(hint);input.setContentDescription(hint);
        input.setSingleLine(true);input.setSaveEnabled(false);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        input.setText(value);box.addView(input);return input;
    }
    private void edit(VoiceLexicon terms,VoiceLexicon.Rule entry){
        if(locked())return;
        int pad=(int)(22*activity.getResources().getDisplayMetrics().density);
        LinearLayout box=new LinearLayout(activity);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad,pad/2,pad,0);
        EditText from=field(box,"听成（至少两个字）",24,entry==null?"":entry.from);
        EditText to=field(box,"写作",40,entry==null?"":entry.to);
        EditText when=field(box,"同句含有（可选）",24,entry==null?"":entry.when);
        TextView tip=new TextView(activity);
        tip.setText("仅在新听写中替换。留空条件会在所有句子里生效。词条只保存在本机。");
        box.addView(tip);
        ScrollView scroll=new ScrollView(activity);scroll.addView(box);
        AlertDialog.Builder build=new AlertDialog.Builder(activity)
            .setTitle(entry==null?"新增语音词条":"编辑语音词条")
            .setView(scroll).setPositiveButton("保存",null).setNegativeButton("返回",(d,w)->show());
        if(entry!=null)build.setNeutralButton("移除",(d,w)->{if(!locked()){terms.remove(entry);show();}});
        AlertDialog dialog=build.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(locked()){dialog.dismiss();return;}
            String message=terms.save(entry,new VoiceLexicon.Rule(from.getText().toString(),to.getText().toString(),when.getText().toString()));
            if(message!=null){tip.setText(message);return;}
            dialog.dismiss();show();
        });
    }
}
