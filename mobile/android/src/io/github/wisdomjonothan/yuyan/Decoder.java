package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** No Android dependencies. Offsets point into immutable, memory-mapped assets. */
public final class Decoder {
    public static final String T9 = "22233344455566677778889999";
    private final ByteBuffer data, joins;
    private final int size, pool, pairCount;
    private final Map<String, List<Word>> cache = new LinkedHashMap<String, List<Word>>(128, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String,List<Word>> eldest) { return size() > 384; }
    };
    private final Map<String, List<Word>> initials = new HashMap<>();
    private final Map<String, List<String>> syllables = new HashMap<>();
    private final Map<String, String> recent = new LinkedHashMap<>();
    private final Map<String,String[]> follow = new HashMap<>();
    private final Map<String,String[]> context = new HashMap<>();
    private int hour=-1;
    public void setHour(int localHour) { hour=localHour; }

    public static final class Word {
        public final String text, spelling;
        final double score;
        public final int used;
        final boolean abbreviated;
        Word(String s,String p,double w,int n,boolean a) {
            text=s; spelling=p; score=w; used=n; abbreviated=a;
        }
        public String toString() { return text; }
    }

    public Decoder(ByteBuffer words, ByteBuffer pairs, InputStream sounds, InputStream associations) throws IOException {
        data=words.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        joins=pairs.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        pairCount=joins.limit()/12;
        if (data.limit()<16 || data.getInt(0)!=0x334D5959) throw new IOException("Missing YYM3 header");
        size=data.getInt(4);pool=data.getInt(8);
        if(size<1 || pool<16+4L*size || pool>=data.limit()) throw new IOException("Bad lexicon");
        try (BufferedReader r=new BufferedReader(new InputStreamReader(sounds,StandardCharsets.UTF_8))) {
            String s;
            while ((s=r.readLine())!=null) {
                if(s.isEmpty())continue;
                String digits=digits(s);
                syllables.computeIfAbsent(digits,k->new ArrayList<>()).add(s);
            }
        }
        if(associations!=null)try(BufferedReader r=new BufferedReader(new InputStreamReader(associations,StandardCharsets.UTF_8))) {
            String s;
            while ((s=r.readLine())!=null) {
                String[] a=s.split("\t");
                if(a.length>1) follow.put(a[0],Arrays.copyOfRange(a,1,a.length));
            }
        }
    }
    public static String digits(String code) {
        StringBuilder d=new StringBuilder();
        for(int i=0;i<code.length();i++) {
            char ch=code.charAt(i);
            if(ch>='a'&&ch<='z')d.append(T9.charAt(ch-'a'));
        }
        return d.toString();
    }
    /** Load the optional sparse Qwen scores. Inference needs no network or GPU. */
    public void loadContext(InputStream file) throws IOException {
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(file,StandardCharsets.UTF_8))){
            String row;
            while((row=reader.readLine())!=null){
                String[] a=row.split("\t");
                if(a.length>1)context.put(a[0],Arrays.copyOfRange(a,1,a.length));
            }
        }
    }
    private double transition(String previous,String text){
        if(previous.isEmpty()||context.isEmpty())return 0;
        for(int n=Math.min(previous.length(),4);n>0;n--){
            String[] items=context.get(previous.substring(previous.length()-n));
            if(items==null)continue;
            for(String item:items){
                int end=item.indexOf('=');
                if(end<=0 || text.charAt(0)!=item.charAt(0))continue;
                if(text.regionMatches(0,item,0,Math.min(text.length(),end))){
                    int weight=Integer.parseInt(item.substring(end+1));
                    double confidence=Math.log1p(weight/12.0);
                    return confidence * (n==1?.26:1.03) * (end==text.length()?1.0:.7);
                }
            }
            if(n==1)break;
        }
        return 0;
    }
    public void remember(String code, String value) {
        if(code.length()<2 || code.length()>24 || value.length()>8)return;
        if(recent.size()>=128) recent.clear();
        recent.put(code,value);
    }
    public void forget() {recent.clear();clearPath();}
    private int offset(int index) {return data.getInt(16+index*4);}
    private int u(int pos) {return data.get(pos)&255;}
    private int compare(String key,int off) {
        int n=u(off++);
        for(int i=0;i<n&&i<key.length();i++) {
            int d=u(off+i)-key.charAt(i);
            if(d!=0)return d;
        }
        return n-key.length();
    }
    private int lower(String key) {
        int a=0,b=size;
        while(a<b) {
            int mid=(a+b)>>>1;
            if(compare(key,offset(mid))<0)a=mid+1;else b=mid;
        }
        return a;
    }
    private String utf(int pos,int n) {
        byte[] bytes=new byte[n];
        for(int i=0;i<n;i++)bytes[i]=data.get(pos+i);
        return new String(bytes,StandardCharsets.UTF_8);
    }
    private Word unpack(int ref,int used) {
        int pos=pool+(ref&0x7fffffff);
        double score=data.getShort(pos)/256.0;
        int n=u(pos+2),p=u(pos+3);
        boolean abbr=ref<0;
        return new Word(utf(pos+4,n),utf(pos+4+n,p),score-(abbr?6.25:0),used,abbr);
    }
    private List<Word> read(int off,int limit) {
        int used=u(off); int at=off+1+used;
        int n=Math.min(limit,u(at++));
        ArrayList<Word> values=new ArrayList<>(n);
        for(int i=0;i<n;i++)values.add(unpack(data.getInt(at+i*4),used));
        return values;
    }
    private List<Word> exact(String key) {
        List<Word> result=cache.get(key);
        if(result!=null)return result;
        int i=lower(key);
        if(i>=size || compare(key,offset(i))!=0)result=Collections.emptyList();
        else result=read(offset(i),64);
        cache.put(key,result);return result;
    }
    private int weight(String s) {
        if(s.length()>4)return 0;
        long v=0;
        for(int i=0;i<s.length();i++)v=(v<<16)|s.charAt(i);
        int lo=0,hi=pairCount-1;
        while(lo<=hi) {
            int mid=(lo+hi)>>>1;
            int cmp=Long.compareUnsigned(joins.getLong(mid*8),v);
            if(cmp==0)return joins.getInt(pairCount*8+4*mid);
            if(cmp<0)lo=mid+1;else hi=mid-1;
        }
        return 0;
    }
    private double bonus(String prev,String word) {
        if(prev.isEmpty() || word.length()>2)return 0;
        for(int i=Math.min(4-word.length(),prev.length());i>0;i--) {
            int w=weight(prev.substring(prev.length()-i)+word);
            if(w>0)return Math.min(6.0,Math.log1p(w/6000.0)+.45*(i-1));
        }
        return 0;
    }
    public List<String> after(String s) {
        LinkedHashSet<String> words=new LinkedHashSet<>();
        for(int n=Math.min(4,s.length());n>=1;n--) {
            String[] items=context.get(s.substring(s.length()-n));
            if(items==null)continue;
            for(String item:items) {
                int end=item.indexOf('=');
                if(words.size()>=5)break;
                if(end>0 && Integer.parseInt(item.substring(end+1))>=20)words.add(item.substring(0,end));
            }
            if(!words.isEmpty())break;
        }
        for(int n=Math.min(2,s.length());n>=1;n--) {
            String[] list=follow.get(s.substring(s.length()-n));
            if(list!=null)Collections.addAll(words,list);
        }
        return new ArrayList<>(words);
    }
    public List<String> tones(String input) {
        // Show all valid leading syllables; picking one constrains only that
        // syllable. The rest of the digits can still form a multi-word phrase.
        ArrayList<String> result=new ArrayList<>();
        for(int n=Math.min(input.length(),6);n>0;n--) {
            List<String> values=syllables.get(input.substring(0,n));
            if(values!=null)result.addAll(values);
        }
        result.sort((a,b)->Double.compare(priority(b),priority(a)));
        return result;
    }
    private double priority(String key) {
        List<Word> result=exact(key);
        return result.isEmpty()?-100:result.get(0).score+key.length()*.45;
    }
    private static boolean accepts(Word w,String syl) {
        return syl.isEmpty()||w.spelling.equals(syl)||w.spelling.startsWith(syl+"'");
    }
    private double greeting(String word){
        if(hour<0)return 0;
        if(word.equals("晚安")||word.equals("晚上好"))return (hour>=18||hour<4)?4:0;
        if(word.equals("早安")||word.equals("早上好"))return (hour>=4&&hour<11)?4:0;
        return 0;
    }
    private List<Word> initial(String key) {
        List<Word> known=initials.get(key);
        if(known!=null)return known;
        ArrayList<Word> hints=new ArrayList<>();
        boolean nine=Character.isDigit(key.charAt(0));
        for(Map.Entry<String,List<String>> e:syllables.entrySet()) {
            if(nine&&!e.getKey().startsWith(key))continue;
            for(String py:e.getValue()) {
                if(!nine&&!py.startsWith(key))continue;
                int n=0;
                for(Word w:exact(py)) {
                    if(w.text.length()!=1 || w.abbreviated)continue;
                    hints.add(new Word(w.text,py,w.score-2.6,key.length(),true));
                    if(++n>=2)break;
                }
            }
        }
        hints.sort((a,b)->Double.compare(b.score,a.score));
        if(hints.size()>12)hints.subList(12,hints.size()).clear();
        initials.put(key,hints);return hints;
    }

    private static final int WIDTH=4;
    private String pathCode="",pathSyllable="";
    private final List<List<Word>> chart=new ArrayList<>();
    public void clearPath(){
        chart.clear();pathCode="";pathSyllable="";
    }
    private static void keep(List<Word> beam,Word value){
        int i=0;
        while(i<beam.size()&&beam.get(i).score>=value.score){
            if(beam.get(i).text.equals(value.text))return;
            i++;
        }
        if(i>=WIDTH)return;
        for(int j=i;j<beam.size();j++){
            if(beam.get(j).text.equals(value.text)){beam.remove(j);break;}
        }
        beam.add(i,value);
        if(beam.size()>WIDTH)beam.remove(WIDTH);
    }
    /** Bounded paths over literal pinyin or digits. Only the final column
     * changes on append. Context-bearing requests never reuse a chart. */
    public List<Word> lookup(String code,String syllable,String previous) {
        int len=code.length();
        if(len==0||len>48)return Collections.emptyList();
        boolean nine=Character.isDigit(code.charAt(0));
        if(!syllable.isEmpty()&&!code.startsWith(nine?digits(syllable):syllable))syllable="";
        if(!previous.isEmpty()||!code.startsWith(pathCode)||!pathSyllable.equals(syllable))clearPath();
        if(chart.isEmpty())chart.add(Collections.singletonList(new Word("","",0,0,false)));
        while(chart.size()>len)chart.remove(chart.size()-1);
        pathCode=code;pathSyllable=syllable;
        ArrayList<Word> full=new ArrayList<>(),partial=new ArrayList<>();
        for(int end=1;end<len&&partial.size()<120;end++)
            for(Word word:exact(code.substring(0,end)))
                if(!word.abbreviated&&accepts(word,syllable))partial.add(word);
        for(int end=chart.size();end<=len;end++) {
            List<Word> column=new ArrayList<>(WIDTH+1);
            chart.add(column);
            for(int start=Math.max(0,end-38);start<end;start++) {
                List<Word> lefts=chart.get(start);
                if(lefts.isEmpty())continue;
                List<Word> matched=exact(code.substring(start,end));
                int seen=0;
                for(Word word:matched) {
                    if(start==0 && !accepts(word,syllable))continue;
                    if(start!=0 && word.abbreviated)continue;
                    if(start!=0 && ++seen>5)break;
                    for(Word left:lefts) {
                        double score=left.score+word.score;
                        if(start==0)score+=bonus(previous,word.text)+transition(previous,word.text);
                        else score+=transition(left.text,word.text);
                        if(start>0 && left.abbreviated)score-=4;
                        boolean good=column.size()<WIDTH || score>column.get(WIDTH-1).score;
                        if(end!=len && !good)continue;
                        String spelling=start==0?word.spelling:left.spelling+"'"+word.spelling;
                        Word w=new Word(left.text+word.text,spelling,score,end,word.abbreviated||left.abbreviated);
                        if(good)keep(column,w);
                        if(end==len){
                            if(start==0 && !word.abbreviated) {
                                double add=(word.text.length()>=3?1.9:0)+(nine?greeting(word.text):0);
                                if(add!=0)w=new Word(w.text,spelling,score+add,end,false);
                            }
                            full.add(w);
                        }
                    }
                }
            }
        }
        if(!previous.isEmpty())clearPath();
        if(len<=5 && syllable.isEmpty() && (full.isEmpty() || len==1 || (!nine && full.get(0).abbreviated)))
            full.addAll(initial(code));
        // Predict a phrase on an incomplete final syllable.
        if(len>=3 && full.size()<6) {
            int at=lower(code);
            for(int i=at;i<Math.min(at+48,size);i++) {
                int pos=offset(i),n=u(pos);
                if(n<len || !utf(pos+1,len).equals(code))break;
                if(n==len || n>len+3)continue;
                for(Word w:read(pos,2)) {
                    if(!w.abbreviated && accepts(w,syllable))
                        full.add(new Word(w.text,w.spelling,w.score-2.9-(n-len)*.5,len,true));
                }
            }
        }
        String personal=recent.get(code);
        full.sort((a,b)->Double.compare(b.score+(b.text.equals(personal)?100:0),a.score+(a.text.equals(personal)?100:0)));
        partial.sort((a,b)->Double.compare(b.score+.8*b.used,a.score+.8*a.used));
        ArrayList<Word> out=new ArrayList<>();
        Set<String> distinct=new HashSet<>();
        for(Word w:full)if(distinct.add(w.text) && out.size()<32)out.add(w);
        for(Word w:partial)if(distinct.add(w.text) && out.size()<48)out.add(w);
        return out;
    }
}
