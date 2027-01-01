package io.github.wisdomjonothan.yuyan;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

// The standard APK ships without the implementation, permission and native libraries.
interface VoiceInput {
    interface Listener {
        void started();
        void partial(String words);
        void complete(String words);
        void error(String reason);
    }
    void start(Listener listener);
    void extend();
    void finish();
    void close();

    static Class<? extends VoiceInput> implementation(){
        try{
            return Class.forName(VoiceInput.class.getPackage().getName()+".VoiceCapture",false,
                VoiceInput.class.getClassLoader()).asSubclass(VoiceInput.class);
        }catch(ClassNotFoundException|LinkageError missing){return null;}
    }
    Class<? extends VoiceInput> TYPE=implementation();
    static boolean granted(Context context){
        return context.checkSelfPermission("android.permission.RECORD_AUDIO")==PackageManager.PERMISSION_GRANTED;
    }
    static void request(Context context){
        context.startActivity(new Intent().setClassName(context,VoiceInput.class.getPackage().getName()+".VoiceAccess")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
