package io.github.wisdomjonothan.yuyan;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

// Only launched by an explicit tap. Permission success must never start recording.
public final class VoiceAccess extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(VoiceInput.granted(this)){finish();return;}
        if(state==null)requestPermissions(new String[]{"android.permission.RECORD_AUDIO"},1);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] result){
        super.onRequestPermissionsResult(code,permissions,result);
        Toast.makeText(this,VoiceInput.granted(this)?"已授权。请回键盘点「语音」开始听写。":
            "未授权，仍可打字。需要时可在系统应用权限中开启麦克风。",Toast.LENGTH_LONG).show();
        finish();
    }
}
