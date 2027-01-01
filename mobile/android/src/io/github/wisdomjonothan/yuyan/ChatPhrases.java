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
        initials.computeIfAbsent(abbr,key->new ArrayList<>()).add(word);
        if(!both.equals(abbr))mixed.computeIfAbsent(both,key->new ArrayList<>()).add(word);
        prefix.computeIfAbsent(full.substring(0,3),key->new ArrayList<>()).add(word);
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
