package io.github.wisdomjonothan.yuyan;

import java.util.*;

/** Explicit short-word choices, stored only if the caller has opted in.
 * No input context, snippets, timing, app names or device identifiers. */
public final class PersonalWords {
    public static final int LIMIT=256;
    private final LinkedHashMap<String,String> latest=new LinkedHashMap<>();
    private static boolean valid(String code,String text) {
        return code.length()>=2 && code.length()<=24 && text.length()>=2 && text.length()<=6
                && code.matches("[a-z]+|[2-9]+") && text.matches("[\\u3400-\\u9fff]+");
    }
    private void add(String code,String text) {
        latest.remove(code);
        latest.put(code,text);
        if(latest.size()>LIMIT)latest.remove(latest.keySet().iterator().next());
    }
    public boolean learn(String code,Decoder.Word choice) {
        if(choice==null || choice.used!=code.length() || !valid(code,choice.text))return false;
        // A shortcut, a guessed completion and a bare pin have no certified
        // full or initial spelling for this sequence of keys.
        String[] parts=choice.spelling.split("'",-1);
        if(parts.length!=choice.text.length())return false;
        StringBuilder key=new StringBuilder();
        for(String part:parts){
            if(!part.matches("[a-z]+"))return false;
            key.append(choice.abbreviated?part.substring(0,1):part);
        }
        if(!code.equals(key.toString())&&!code.equals(Decoder.digits(key.toString())))return false;
        add(code,choice.text);return true;
    }
    /** Reorder real, eligible choices only. Never reinsert a disabled term. */
    public boolean promote(String code,List<Decoder.Word> choices) {
        String saved=latest.get(code);
        if(saved==null)return false;
        for(int i=0;i<choices.size();i++){
            Decoder.Word word=choices.get(i);
            if(word.used==code.length() && word.text.equals(saved)){
                if(i>0)choices.add(0,choices.remove(i));
                return true;
            }
        }
        return false;
    }
    public int size(){return latest.size();}
    public void clear(){latest.clear();}
    public String save() {
        StringBuilder out=new StringBuilder();
        for(Map.Entry<String,String> e:latest.entrySet())out.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        return out.toString();
    }
    public void load(String saved) {
        clear();
        if(saved==null || saved.length()>LIMIT*32)return;
        for(String line:saved.split("\n")){
            int at=line.indexOf('\t');
            if(at<0)continue;
            String key=line.substring(0,at),word=line.substring(at+1);
            if(valid(key,word))add(key,word);
        }
    }
}