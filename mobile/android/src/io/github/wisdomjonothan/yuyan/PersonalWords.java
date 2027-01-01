package io.github.wisdomjonothan.yuyan;

import java.util.*;

/** Only explicitly chosen short words. No text from the surrounding editor,
 * timing, app names or device identifiers. Old two-column entries still work. */
public final class PersonalWords {
    public static final int LIMIT=256;
    // One unconfirmed pick per spelling, only for this editor session.
    // No pending entries participate in ranking or serialization.
    private static final int PENDING_LIMIT=32;
    private final LinkedHashMap<String,Decoder.Word> pending=new LinkedHashMap<>();
    private final LinkedHashMap<String,String> latest=new LinkedHashMap<>();
    private final Map<String,String> sounds=new HashMap<>();
    private final Set<String> confirmed=new HashSet<>(),named=new HashSet<>();
    private static boolean valid(String code,String text) {
        return code.length()>=2 && code.length()<=24 && text.length()>=2 && text.length()<=6
                && code.matches("[a-z]+|[2-9]+") && text.matches("[\\u3400-\\u9fff]+");
    }
    private void add(String code,String text) {
        remove(code);latest.put(code,text);
        if(latest.size()>LIMIT)remove(latest.keySet().iterator().next());
    }
    public void remove(String code) {
        discardPending(code);
        latest.remove(code);sounds.remove(code);confirmed.remove(code);named.remove(code);
    }
    void discardPending(String code){pending.remove(code);}
    void clearPending(){pending.clear();}
    List<String> codes(){
        List<String> keys=new ArrayList<>(latest.keySet());Collections.reverse(keys);return keys;
    }
    String value(String code){return latest.get(code);}
    private static boolean matches(String code,String text,String py,boolean initials){
        if(!valid(code,text)||!py.matches("[a-z]+('[a-z]+)+"))return false;
        String[] parts=py.split("'");
        if(parts.length!=text.length())return false;
        StringBuilder key=new StringBuilder();
        for(String part:parts)key.append(initials?part.substring(0,1):part);
        return code.equals(key.toString())||code.equals(Decoder.digits(key.toString()));
    }
    public boolean learn(String code,Decoder.Word choice){return learn(code,choice,false);}
    public boolean learn(String code,Decoder.Word choice,boolean explicit) {
        return record(code,choice,explicit,false);
    }
    boolean learnChoice(String code,Decoder.Word choice,boolean twice){
        return record(code,choice,false,twice);
    }
    private boolean record(String code,Decoder.Word choice,boolean explicit,boolean twice){
        Decoder.Word prior=pending.remove(code);
        if(choice==null || choice.used!=code.length() || (explicit&&choice.abbreviated)
                || !matches(code,choice.text,choice.spelling,choice.abbreviated))return false;
        if(twice && (prior==null || !choice.text.equals(prior.text))){
            pending.put(code,choice);
            if(pending.size()>PENDING_LIMIT)pending.remove(pending.keySet().iterator().next());
            return false;
        }
        boolean repeated=choice.text.equals(latest.get(code))&&choice.spelling.equals(sounds.get(code));
        boolean keepName=repeated&&named.contains(code);
        add(code,choice.text);
        if(!choice.abbreviated){
            sounds.put(code,choice.spelling);
            if(explicit||repeated||(twice&&!prior.abbreviated&&choice.spelling.equals(prior.spelling)))confirmed.add(code);
            if(explicit||keepName)named.add(code);
        }
        return true;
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
    /** At most one additional sentence. Align each splice with existing
     * syllable boundaries, prefer longer words, and never change the words in between.
     * A single uncertain match keeps the whole suggestion behind the original. */
    public Decoder.Word embed(String code,List<Decoder.Word> choices) {
        if(sounds.isEmpty())return null;
        if(named.contains(code)){
            Decoder.Word saved=new Decoder.Word(latest.get(code),sounds.get(code),0,code.length(),false);
            choices.add(0,saved);
            return saved;
        }
        if(choices.isEmpty())return null;
        Decoder.Word first=choices.get(0);
        if(first.abbreviated||first.used!=code.length()||first.text.length()<3)return null;
        String raw=first.spelling.replace("'","");
        if(!code.equals(raw)&&!code.equals(Decoder.digits(raw)))return null;
        String[] parts=first.spelling.split("'");
        if(parts.length!=first.text.length())return null;
        int[] offsets=new int[parts.length+1];
        for(int i=0;i<parts.length;i++)offsets[i+1]=offsets[i]+parts[i].length();
        // Nine keys can split the same sounds into a different number of
        // characters. Match only complete syllable spans, and treat any such
        // resegmentation as opt-in even when this word has been confirmed.
        boolean[] used=new boolean[parts.length];
        int[] end=new int[parts.length];
        String[] keys=new String[parts.length];
        boolean strong=true,changed=false;
        for(int n=Math.min(24,parts.length-1);n>=1;n--){
            for(int i=0;i+n<=parts.length;i++){
                if(offsets[i+n]-offsets[i]>24)continue;
                boolean free=true;
                for(int j=i;j<i+n;j++)if(used[j]){free=false;break;}
                if(!free)continue;
                String key=code.substring(offsets[i],offsets[i+n]),py=sounds.get(key);
                if(py==null)continue;
                Arrays.fill(used,i,i+n,true);
                String value=latest.get(key);
                if(value.length()==n && first.text.regionMatches(i,value,0,n))continue;
                String[] newParts=py.split("'");
                if(n!=newParts.length)strong=false;
                else for(int j=0;j<n;j++)if(!parts[i+j].equals(newParts[j]))strong=false;
                strong&=confirmed.contains(key);
                keys[i]=key;end[i]=i+n;changed=true;
            }
        }
        if(!changed)return null;
        StringBuilder draft=new StringBuilder(),reading=new StringBuilder();
        for(int i=0;i<parts.length;){
            if(i!=0)reading.append("'");
            String key=keys[i];
            if(key==null){draft.append(first.text.charAt(i));reading.append(parts[i++]);}
            else{draft.append(latest.get(key));reading.append(sounds.get(key));i=end[i];}
        }
        Decoder.Word result=new Decoder.Word(draft.toString(),reading.toString(),0,code.length(),false);
        choices.removeIf(w->w.text.equals(result.text));
        choices.add(strong?0:1,result);
        return result;
    }
    public int size(){return latest.size();}
    public void clear(){clearPending();latest.clear();sounds.clear();confirmed.clear();named.clear();}
    public String save() {
        StringBuilder out=new StringBuilder();
        for(Map.Entry<String,String> e:latest.entrySet())out.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        return out.toString();
    }
    public String readings(){
        StringBuilder out=new StringBuilder();
        for(String key:latest.keySet())if(sounds.containsKey(key))
            out.append(key).append('\t').append(sounds.get(key)).append('\t').append(named.contains(key)?3:confirmed.contains(key)?2:1).append('\n');
        return out.toString();
    }
    public void load(String saved){load(saved,"");}
    public void load(String saved,String readings) {
        clear();
        if(saved==null || saved.length()>LIMIT*32)return;
        for(String line:saved.split("\n")){
            int at=line.indexOf('\t');
            if(at<0)continue;
            String key=line.substring(0,at),word=line.substring(at+1);
            if(valid(key,word))add(key,word);
        }
        if(readings==null || readings.length()>LIMIT*64)return;
        for(String line:readings.split("\n")){
            String[] a=line.split("\t");
            if(a.length!=3||!latest.containsKey(a[0])||!matches(a[0],latest.get(a[0]),a[1],false))continue;
            sounds.put(a[0],a[1]);
            if(a[2].equals("2")||a[2].equals("3"))confirmed.add(a[0]);
            if(a[2].equals("3"))named.add(a[0]);
        }
    }
}
