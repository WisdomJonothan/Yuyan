package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Read-only continuations. Never add words to the ordinary decoding chart. */
final class IdiomHints {
    static final int CONTEXT_LIMIT=16;
    private static final Pattern TEXT=Pattern.compile("[\\u3400-\\u9fff]{3,"+CONTEXT_LIMIT+"}");
    private static final Pattern READINGS=Pattern.compile("[a-z]{1,6}('[a-z]{1,6}){2,15}");
    private final Map<String,List<Entry>> starts=new HashMap<>();

    private static final class Entry {
        final String text,reading;
        Entry(String text,String reading){this.text=text;this.reading=reading;}
        boolean matches(int consumed,String code){
            int i=0;
            while(consumed-->0)i=reading.indexOf('\'',i)+1;
            int key=0;
            boolean nine=Character.isDigit(code.charAt(0));
            while(i<reading.length() && key<code.length()){
                char ch=reading.charAt(i++);
                if(ch=='\'')continue;
                if((nine?Decoder.T9.charAt(ch-'a'):ch)!=code.charAt(key++))return false;
            }
            return key==code.length();
        }
    }
    IdiomHints(InputStream input)throws IOException{
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(input,StandardCharsets.UTF_8))){
            String line;
            while((line=reader.readLine())!=null){
                int tab=line.indexOf('\t');
                if(tab<3||tab>CONTEXT_LIMIT)continue;
                String text=line.substring(0,tab),sounds=line.substring(tab+1);
                if(!TEXT.matcher(text).matches()||!READINGS.matcher(sounds).matches())continue;
                int count=1;
                for(int i=0;i<sounds.length();i++)if(sounds.charAt(i)=='\'')count++;
                if(count!=text.length())continue;
                starts.computeIfAbsent(text.substring(0,2),k->new ArrayList<>()).add(new Entry(text,sounds));
            }
        }
    }

    // Prefer the longest literal suffix. Never fall back to an unrelated
    // shorter match on a conflicting spelling, ambiguity or a completed idiom.
    String suffix(String previous,String code){
        int n=previous.length();
        for(int i=Math.max(0,n-CONTEXT_LIMIT);i<=n-2;i++){
            List<Entry> bucket=starts.get(previous.substring(i,i+2));
            if(bucket==null)continue;
            boolean found=false,complete=false;
            String unique=null;
            int consumed=n-i;
            for(Entry e:bucket){
                if(!e.text.regionMatches(0,previous,i,consumed))continue;
                found=true;
                if(consumed==e.text.length()){complete=true;continue;}
                if(!code.isEmpty()&&!e.matches(consumed,code))continue;
                if(unique!=null && !unique.equals(e.text))return "";
                unique=e.text;
            }
            if(!found)continue;
            if(unique==null)return "";
            // Two common characters alone are weak evidence for long sayings.
            if(complete && code.isEmpty())return "";
            if(consumed*2<unique.length() && code.length()<2)return "";
            return unique.substring(consumed);
        }
        return "";
    }
}
