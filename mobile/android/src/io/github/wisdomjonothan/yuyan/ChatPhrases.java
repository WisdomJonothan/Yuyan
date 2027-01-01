package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A small read-only index of reviewed phrases. File order is frequency order.
 * Exact initials and first-syllable mixed input have priority over unfinished
 * full spellings. The regular decoder and its first choice are independent. */
final class ChatPhrases {
    private static final int LIMIT=2;
    private static final class Entry {
        final String text,full;
        Entry(String text,String full){this.text=text;this.full=full;}
    }
    private final Map<String,List<Entry>> initials=new HashMap<>(),mixed=new HashMap<>(),prefix=new HashMap<>();
    private final Map<String,String> endings=new HashMap<>();
    // Same-row left/right and same-column up/down only. Never cross the
    // 3/4 or 6/7 row breaks, or use the syllable separator at position 1.
    private static final String[] NEIGHBORS={"","","35","26","57","2468","359","48","579","68"};
    private final Map<String,String> ninePhrases=new HashMap<>();

    ChatPhrases(InputStream input)throws IOException{
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
            String line;
            while((line=reader.readLine())!=null){
                String[] fields=line.split("\t");
                if(fields.length!=3 || fields[0].length()<3 || fields[0].length()>8)continue;
                String[] parts=fields[1].split("'",-1);
                if(parts.length!=fields[0].length())continue;
                StringBuilder shortCode=new StringBuilder();
                for(String part:parts)if(!part.isEmpty())shortCode.append(part.charAt(0));
                if(shortCode.length()!=parts.length)continue;
                // Source characters and readings come from the reviewed table.
                // Only a strict prefix of the final syllable can trigger a hint.
                for(int i=0;i<parts.length;i++){
                    addEnding(parts[i],fields[0].charAt(i));
                    addEnding(Decoder.digits(parts[i]),fields[0].charAt(i));
                }
                String full=fields[1].replace("'",""),abbr=shortCode.toString(),both=parts[0]+abbr.substring(1);
                index(fields[0],full,abbr,both);
                index(fields[0],Decoder.digits(full),Decoder.digits(abbr),Decoder.digits(both));
            }
        }
    }
    private void addEnding(String key,char ch){
        for(int n=1;n<key.length() && n<=4;n++){
            String part=key.substring(0,n);
            String pool=endings.getOrDefault(part,"");
            if(pool.length()<64 && pool.indexOf(ch)<0)endings.put(part,pool+ch);
        }
    }
    private void index(String text,String full,String abbr,String both){
        Entry word=new Entry(text,full);
        if(Character.isDigit(full.charAt(0))){
            exactPhrase(full,text);
            // Short initials and mixed spellings collide too often.
            if(abbr.length()>=6)exactPhrase(abbr,text);
            if(both.length()>=6)exactPhrase(both,text);
        }
        initials.computeIfAbsent(abbr,key->new ArrayList<>()).add(word);
        if(!both.equals(abbr))mixed.computeIfAbsent(both,key->new ArrayList<>()).add(word);
        prefix.computeIfAbsent(full.substring(0,3),key->new ArrayList<>()).add(word);
    }
    private void exactPhrase(String key,String text){
        ninePhrases.merge(key,text,(a,b)->a.equals(b)?a:"");
    }
    static final class Mistap {
        final String text,keys;
        final int index;
        Mistap(String text,String keys,int index){this.text=text;this.keys=keys;this.index=index;}
    }
    Mistap mistap(String code,Decoder decoder){
        if(decoder==null || code.length()<5 || code.length()>24)return null;
        for(int i=0;i<code.length();i++)if(code.charAt(i)<'2'||code.charAt(i)>'9')return null;
        if(ninePhrases.containsKey(code) || initials.containsKey(code) || mixed.containsKey(code)
                || decoder.dictionaryPrefix(code))return null;
        // At most four direct lookups per key. A second plausible answer
        // cancels the hint, even when it comes from a different source.
        Mistap pick=null;
        char[] buffer=code.toCharArray();
        for(int i=0;i<buffer.length;i++){
            String adjacent=NEIGHBORS[code.charAt(i)-'0'];
            for(int j=0;j<adjacent.length();j++){
                buffer[i]=adjacent.charAt(j);
                String keys=new String(buffer);
                String phrase=ninePhrases.get(keys),word=decoder.commonWord(keys);
                if(phrase==null && word.isEmpty())continue;
                if(phrase!=null && (phrase.isEmpty()||!word.isEmpty()&&!phrase.equals(word)))return null;
                if(pick!=null)return null;
                pick=new Mistap(phrase==null?word:phrase,keys,i);
            }
            buffer[i]=code.charAt(i);
        }
        return pick;
    }
    private void append(List<String> result,List<Entry> bucket,String first,String incomplete){
        if(result.size()>=LIMIT || bucket==null)return;
        for(Entry word:bucket){
            if(incomplete!=null && (word.full.length()<=incomplete.length() || !word.full.startsWith(incomplete)))continue;
            if(first.equals(word.text) || result.contains(word.text))continue;
            result.add(word.text);
            if(result.size()==LIMIT)return;
        }
    }
    List<String> suggest(String code,String first){
        if(code.length()<3)return Collections.emptyList();
        List<String> result=new ArrayList<>(LIMIT);
        append(result,initials.get(code),first,null);
        append(result,mixed.get(code),first,null);
        append(result,prefix.get(code.substring(0,3)),first,code);
        return result;
    }
    List<String> suggest(String code,String first,Decoder decoder){
        List<String> fixed=suggest(code,first);
        if(!fixed.isEmpty() || decoder==null)return fixed;
        String tail=decoder.finishChat(code,first,endings);
        return tail.isEmpty()?fixed:Collections.singletonList(tail);
    }
}
