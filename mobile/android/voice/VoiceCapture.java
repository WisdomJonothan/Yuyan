package io.github.wisdomjonothan.yuyan;

import android.content.Context;
import android.media.*;
import android.os.*;
import java.io.*;
import java.util.Arrays;
import java.util.concurrent.*;
import org.json.*;
import org.vosk.*;

// The worker serializes model installation, inference and native resource release.
// UI callbacks are checked again by the originating input session before display.
public final class VoiceCapture implements VoiceInput {
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor();
    private static final int RATE=16000;
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile boolean closed,stopping,extended;
    private volatile int generation;
    private AudioRecord mic;
    private Model model;

    public VoiceCapture(Context context){app=context.getApplicationContext();}
    public void start(Listener listener){
        int token=++generation;
        stopping=false;extended=false;
        WORKER.execute(()->{
            String failure="无法加载离线模型，请检查剩余空间或重新安装语音版";
            try{
                if(closed||generation!=token)return;
                if(model==null){
                    File folder=VoiceFiles.prepare(app.getNoBackupFilesDir(),name->app.getAssets().open(name));
                    if(closed)return;
                    VoiceText.load(app.getAssets().open("readings.tsv"));
                    LibVosk.vosk_set_log_level(-1);
                    model=new Model(folder.getAbsolutePath());
                }
                if(closed||stopping||generation!=token)return;
                try(Recognizer recognizer=new Recognizer(model,RATE)){
                    failure="无法录音，请检查麦克风权限及占用情况";
                    String text=record(recognizer,listener,token);
                    if(!closed)main.post(()->listener.complete(text));
                }
            }catch(IOException|JSONException|RuntimeException|LinkageError e){
                String reason=failure;
                if(!closed)main.post(()->listener.error(reason));
            }
        });
    }
    private String record(Recognizer recognizer,Listener listener,int token)throws IOException,JSONException{
        final int mono=AudioFormat.CHANNEL_IN_MONO,pcm=AudioFormat.ENCODING_PCM_16BIT;
        int size=AudioRecord.getMinBufferSize(RATE,mono,pcm);
        if(size<0||!VoiceInput.granted(app))throw new IOException("Audio unavailable");
        StringBuilder words=new StringBuilder();
        short[] samples=new short[1600];
        AudioRecord input=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,RATE,mono,pcm,Math.max(size,32000));
        try{
            synchronized(this){
                if(closed||stopping||generation!=token)return "";
                if(input.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("Microphone unavailable");
                mic=input;input.startRecording();
                if(input.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IOException("Recording unavailable");
            }
            main.post(listener::started);
            long start=SystemClock.elapsedRealtime(),last=start;
            int total=0;
            while(!closed&&!stopping&&generation==token&&SystemClock.elapsedRealtime()-start<limit()*1000L && total<RATE*limit()){
                int n=input.read(samples,0,samples.length,AudioRecord.READ_BLOCKING);
                if(n<=0){if(stopping||closed)break;throw new IOException("Audio read");}
                if(closed)break;
                total+=n;
                boolean finalPart=recognizer.acceptWaveForm(samples,n);
                Arrays.fill(samples,(short)0);
                if(finalPart)append(words,field(recognizer.getResult(),"text"));
                long now=SystemClock.elapsedRealtime();
                if(finalPart||now-last>=250){
                    String preview=finalPart?words.toString():
                        append(new StringBuilder(words),field(recognizer.getPartialResult(),"partial")).toString();
                    main.post(()->listener.partial(preview));last=now;
                }
            }
        }finally{
            Arrays.fill(samples,(short)0);
            synchronized(this){stopMic();input.release();}
        }
        return closed?"":append(words,field(recognizer.getFinalResult(),"text")).toString().trim();
    }
    private StringBuilder append(StringBuilder buffer,String text){
        if(text.trim().isEmpty())return buffer;
        if(extended&&buffer.length()>0)buffer.append('\n');
        return buffer.append(text.trim());
    }
    private int limit(){return extended?120:30;}
    public void extend(){extended=true;}
    private static String field(String json,String key)throws JSONException{
        return new JSONObject(json).optString(key,"");
    }
    private synchronized void stopMic(){
        if(mic!=null){
            try{mic.stop();}catch(IllegalStateException ignored){}
            mic=null;
        }
    }
    public void finish(){stopping=true;stopMic();}
    public void close(){
        closed=true;finish();
        WORKER.execute(()->{if(model!=null){model.close();model=null;}});
    }
}
