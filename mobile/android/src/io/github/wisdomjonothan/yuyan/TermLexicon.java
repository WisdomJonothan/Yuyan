package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Optional public term packs. No Android dependencies or user storage.
 * One record may appear under pinyin, initials and both digit mappings. */
public final class TermLexicon {
    public static final int TECH=1, OFFICE=2, ENGINEERING=4, ALL=7;
    private static final class Entry {
        final String text,spelling,key;
        final int group;
        Entry(int group,String spelling,String text,String key) {
            this.group=group;this.spelling=spelling;this.text=text;this.key=key;
        }
        Decoder.Word word(boolean shortCode) {
            return new Decoder.Word(text,spelling,0,key.length(),shortCode);
        }
    }
    private final Map<String,List<Entry>> full=new HashMap<>(),shortcuts=new HashMap<>(),heads=new HashMap<>();
    private static void add(Map<String,List<Entry>> map,String key,Entry term) {
        map.computeIfAbsent(key,k->new ArrayList<>()).add(term);
    }
    public TermLexicon(InputStream input)throws IOException {
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
            for(String row;(row=reader.readLine())!=null;){
                if(row.isEmpty()||row.startsWith("#"))continue;
                String[] fields=row.split("\t",-1);
                if(fields.length!=3)throw new IOException("Invalid term row");
                int group="tech".equals(fields[0])?TECH:"office".equals(fields[0])?OFFICE:
                        "engineering".equals(fields[0])?ENGINEERING:0;
                String spelling=fields[1],text=fields[2];
                String letters=spelling.replace("'","");
                if(group==0 || letters.length()>48 || !spelling.matches("[a-z]+('[a-z]+)+")
                        || !text.matches("[\\u3400-\\u9fff]+"))throw new IOException("Invalid term");
                StringBuilder initials=new StringBuilder();
                for(String syllable:spelling.split("'"))initials.append(syllable.charAt(0));
                if(initials.length()!=text.length())throw new IOException("Term length mismatch");
                for(String key:new String[]{letters,Decoder.digits(letters)}){
                    Entry e=new Entry(group,spelling,text,key);
                    add(full,key,e);
                    // Three or more characters keep accidental in-sentence
                    // matches rare. Never expand initials inside other words.
                    if(text.length()>=3 && key.length()>=5)add(heads,key.substring(0,4),e);
                }
                for(String key:new String[]{initials.toString(),Decoder.digits(initials.toString())})
                    add(shortcuts,key,new Entry(group,spelling,text,key));
            }
        }
    }
    // An explicitly selected standalone pack entry can be remembered,
    // including its initials. Never classify a composed sentence as a term.
    boolean lexical(String code,Decoder.Word word,int mask) {
        if(word==null||mask==0||word.used!=code.length())return false;
        List<Entry> entries=(word.abbreviated?shortcuts:full).get(code);
        if(entries!=null)for(Entry term:entries)
            if((term.group&mask)!=0&&term.text.equals(word.text)&&term.spelling.equals(word.spelling))return true;
        return false;
    }
    private static Decoder.Word fragment(Decoder decoder,String code,String previous) {
        if(code.isEmpty())return new Decoder.Word("","",0,0,false);
        for(Decoder.Word w:decoder.lookup(code,"",previous))
            if(!w.abbreviated && w.used==code.length())return w;
        return null;
    }
    private Decoder.Word compose(Decoder decoder,String code,String previous,int mask) {
        Entry longest=null;
        int at=-1;
        for(int i=0;i+5<=code.length();i++){
            List<Entry> group=heads.get(code.substring(i,i+4));
            if(group==null)continue;
            for(Entry e:group) {
                if((e.group&mask)==0 || !code.startsWith(e.key,i) || e.key.length()==code.length())continue;
                if(longest==null || e.key.length()>longest.key.length()){longest=e;at=i;}
            }
        }
        if(longest==null)return null;
        Decoder.Word left=fragment(decoder,code.substring(0,at),previous);
        if(left==null)return null;
        Decoder.Word right=fragment(decoder,code.substring(at+longest.key.length()),left.text+longest.text);
        if(right==null)return null;
        String py=(left.used>0?left.spelling+"'":"")+longest.spelling+(right.used>0?"'"+right.spelling:"");
        return new Decoder.Word(left.text+longest.text+right.text,py,0,code.length(),false);
    }
    private static boolean accepts(String spelling,String filter) {
        return filter.isEmpty()||spelling.equals(filter)||spelling.startsWith(filter+"'");
    }
    public List<Decoder.Word> lookup(Decoder decoder,String code,String filter,String previous,int mask) {
        if((mask&ALL)==0 || code.length()<2 || code.length()>48)return decoder.lookup(code,filter,previous);
        Map<String,Decoder.Word> terms=new LinkedHashMap<>();
        for(Entry e:full.getOrDefault(code,Collections.emptyList()))
            if((mask&e.group)!=0 && accepts(e.spelling,filter))terms.putIfAbsent(e.text,e.word(false));
        // Resolve neighbouring words before the ordinary query so its chart
        // remains available to the next keystroke and the correction picker.
        Decoder.Word sentence=terms.isEmpty() && filter.isEmpty() && code.length()>=6
                ?compose(decoder,code,previous,mask):null;
        List<Decoder.Word> ordinary=decoder.lookup(code,filter,previous);
        if(terms.isEmpty() && sentence==null && !shortcuts.containsKey(code))return ordinary;
        // Do not silently replace the space-bar choice with a short code
        // or a speculative mixed sentence. Full, explicitly enabled terms win.
        if(terms.isEmpty() && !ordinary.isEmpty())terms.put(ordinary.get(0).text,ordinary.get(0));
        if(sentence!=null)terms.putIfAbsent(sentence.text,sentence);
        if(filter.isEmpty())for(Entry e:shortcuts.getOrDefault(code,Collections.emptyList()))
            if((mask&e.group)!=0)terms.putIfAbsent(e.text,e.word(true));
        for(Decoder.Word w:ordinary)terms.putIfAbsent(w.text,w);
        return new ArrayList<>(terms.values());
    }
}
