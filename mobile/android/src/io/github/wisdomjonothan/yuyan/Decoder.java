package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** No Android dependencies. Offsets point into immutable, memory-mapped assets. */
public final class Decoder {
    public static final String T9 = "22233344455566677778889999";
    private final ByteBuffer data, joins;
    private final int[] firstKey=new int[128],pastKey=new int[128];
    private final int size, pool, pairCount;
    private final Map<String, List<Word>> cache = new LinkedHashMap<String, List<Word>>(128, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<String,List<Word>> eldest) { return size() > 512; }
    };
    // Numeric scores for shipped dictionary entries. Nearby candidates
    // often ask for the same one- and two-character context hundreds of
    // times. A collision merely falls back to the original binary search.
    private static final int SLOTS=8192;
    private final long[] pairKeys=new long[SLOTS],tripleKeys=new long[SLOTS],joinKeys=new long[SLOTS];
    private final double[] pairValues=new double[SLOTS],tripleValues=new double[SLOTS];
    private final int[] joinValues=new int[SLOTS];
    private static int slot(long key){return (int)((key*0x9e3779b97f4a7c15L)>>>51);}
    private final Map<String, List<Word>> initials = new HashMap<>();
    private final Map<String, List<String>> syllables = new HashMap<>();
    private final Map<String, String> recent = new LinkedHashMap<>();
    private final Map<String,String[]> follow = new HashMap<>();
    private final Map<String,Hints> context = new HashMap<>();
    private int hour=-1;
    public void setHour(int localHour) { hour=localHour; }

    public static final class Word {
        public final String text, spelling;
        final double score;
        public final int used;
        final boolean abbreviated;
        // Populated only for paths used in the current chart. These are
        // references to the packaged suggestions, never user-entered strings.
        private Hints[] hints;
        // A separate written-language frequency prior, prepared lazily
        // for dictionary edges that survive the spelling filters.
        private double usageBias;
        private boolean name,prepared;
        private String roles;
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
    // One compact row per context. Keep the first characters contiguous:
    // most lexical edges can skip the whole row without examining a string.
    private static final class Hints {
        final String row;
        final String initials;
        final int[] start,end;
        final double[] scores;
        final boolean[] suggest;
        Hints(String row,int tab) throws IOException {
            this.row=row;
            int count=0;
            for(int i=tab;i<row.length();i++)if(row.charAt(i)=='\t')count++;
            start=new int[count];end=new int[count];
            scores=new double[count];suggest=new boolean[count];
            StringBuilder heads=new StringBuilder(count);
            double factor=tab==1?.75:1.50;
            for(int i=0;i<count;i++){
                int at=tab+1;
                tab=row.indexOf('\t',at);
                if(tab<0)tab=row.length();
                int eq=row.indexOf('=',at);
                if(eq<=at||eq>=tab)continue;
                int weight;
                try{weight=Integer.parseInt(row.substring(eq+1,tab));}
                catch(NumberFormatException e){throw new IOException("Bad context weight",e);}
                int k=heads.length();
                heads.append(row.charAt(at));
                start[k]=at;end[k]=eq;
                scores[k]=Math.log1p(weight/12.0)*factor;
                suggest[k]=weight>=20;
            }
            initials=heads.toString();
        }
    }
    /** Load the optional sparse Qwen scores. Inference needs no network or GPU. */
    public void loadContext(InputStream file) throws IOException {
        clearPath();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(file,StandardCharsets.UTF_8))){
            String row;
            while((row=reader.readLine())!=null){
                int tab=row.indexOf('\t');
                if(tab>0)context.put(row.substring(0,tab),new Hints(row,tab));
            }
        }
    }


    // A fixed-size directory maps the first UTF-16 code unit to a sorted
    // bucket. Only these shipped tables are mapped, never the user's typing.
    private static final int TABLE_START=8+65537*4;
    private static final int CONTEXT_MIN=11, LONG_DIGITS=24;
    private ByteBuffer language, triples;
    private SentenceModel model;
    private ByteBuffer usage;
    private int usageCount;
    public void loadUsage(ByteBuffer bytes) throws IOException {
        ByteBuffer b=bytes.slice().order(ByteOrder.LITTLE_ENDIAN);
        if(b.remaining()<8||b.getInt()!=0x31555959)throw new IOException("Bad word usage header");
        int size=b.getInt();
        if(size<=0||b.remaining()!=size*9L)throw new IOException("Bad word usage count");
        usage=b.slice().asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        usageCount=size;
        cache.clear();initials.clear();clearPath();
    }
    private int usage(String text) {
        if(usage==null||text.length()>4)return 0;
        long key=0;
        for(int i=0;i<text.length();i++)key=(key<<16)|text.charAt(i);
        int lo=0,hi=usageCount-1;
        while(lo<=hi){
            int m=(lo+hi)>>>1;
            int cmp=Long.compareUnsigned(usage.getLong(m*8),key);
            if(cmp==0)return usage.get(usageCount*8+m)&255;
            if(cmp<0)lo=m+1;else hi=m-1;
        }
        return 0;
    }
    public void loadSentence(ByteBuffer bytes) throws IOException {
        model=new SentenceModel(bytes);
        clearPath();
    }
    public void loadAssociations(ByteBuffer bytes) throws IOException {
        if(model==null)throw new IOException("Missing sentence model");
        model.loadAssociations(bytes);
        clearPath();
    }
    public void loadGap(ByteBuffer bytes) throws IOException {
        if(model==null)throw new IOException("Missing sentence model");
        model.loadGap(bytes);
        clearPath();
    }
    private static ByteBuffer table(ByteBuffer bytes,int stride,int magic)throws IOException{
        ByteBuffer b=bytes.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
        int payload=b.limit()-TABLE_START;
        if(payload<0 || payload%stride!=0 || b.getInt(0)!=magic || b.getInt(4)!=payload/stride)
            throw new IOException("Bad context table");
        int prev=0;
        for(int i=0;i<=65536;i++){
            int v=b.getInt(8+4*i);
            if((i==0&&v!=0) || v<prev || v>b.getInt(4))throw new IOException("Bad context offset");
            prev=v;
        }
        if(prev!=b.getInt(4))throw new IOException("Bad context length");
        return b;
    }
    public void loadLanguage(ByteBuffer bytes) throws IOException {
        language=table(bytes,4,0x31425959);Arrays.fill(pairKeys,0);clearPath();
    }
    public void loadTriples(ByteBuffer bytes) throws IOException {
        triples=table(bytes,5,0x31545959);Arrays.fill(tripleKeys,0);clearPath();
    }
    // Conditional and marginal log probabilities in sixteenths of a nat.
    // A word already carries its dictionary frequency. Most of this score
    // belongs to the join (including sentence start), not its internal pairs.
    private double pair(char x,char y){
        long key=((long)x<<16)|y;
        int i=slot(key);
        if(pairKeys[i]==key)return pairValues[i];
        pairKeys[i]=key;
        return pairValues[i]=findPair(x,y);
    }
    private double findPair(char x,char y){
        int a=language.getInt(8+4*x), b=language.getInt(12+4*x)-1;
        while(a<=b){
            int mid=(a+b)>>>1, off=TABLE_START+mid*4;
            char c=language.getChar(off);
            if(c<y)a=mid+1;
            else if(c>y)b=mid-1;
            else {
                double cond=-(language.get(off+2)&255)/16.0, base=-(language.get(off+3)&255)/16.0;
                if(y==2)return Math.max(-3,Math.min(3,cond-base))*.7;
                return Math.max(-2,Math.min(4.5,cond-.5*base+2));
            }
        }
        return -2;
    }
    private double fluency(String left,String word) {
        double s=pair(left.isEmpty()?1:left.charAt(left.length()-1),word.charAt(0));
        for(int j=1;j<word.length();j++)s+=pair(word.charAt(j-1),word.charAt(j))*.1;
        return s*.7;
    }
    private double triple(char x,char y,char z){
        if(triples==null)return 0;
        long key=((long)x<<32)|((long)y<<16)|z;
        int i=slot(key);
        if(tripleKeys[i]==key)return tripleValues[i];
        tripleKeys[i]=key;
        return tripleValues[i]=findTriple(x,y,z);
    }
    private double findTriple(char x,char y,char z){
        int a=triples.getInt(8+4*x), b=triples.getInt(12+4*x)-1;
        long key=((long)y<<16)|z;
        while(a<=b){
            int mid=(a+b)>>>1, off=TABLE_START+mid*5;
            long ck=triples.getInt(off)&0xffffffffL;
            if(ck<key)a=mid+1;
            else if(ck>key)b=mid-1;
            else return (triples.get(off+4)&255)/32.0;
        }
        return 0;
    }
    private double phraseFit(String left,String word){
        int n=left.length();
        if(n==0)return 0;
        double s=triple(n>=2?left.charAt(n-2):1,left.charAt(n-1),word.charAt(0));
        if(word.length()>=2)s+=triple(left.charAt(n-1),word.charAt(0),word.charAt(1));
        return s;
    }
    private double transition(Word left,String previous,String text){
        String prefix=left.text.isEmpty()?previous:left.text;
        if(prefix.isEmpty()||context.isEmpty())return 0;
        // All continuations of a path use the same four suffix lookups.
        if(left.hints==null) {
            left.hints=new Hints[Math.min(prefix.length(),4)];
            for(int n=1;n<=left.hints.length;n++)
                left.hints[n-1]=context.get(prefix.substring(prefix.length()-n));
        }
        for(int n=left.hints.length;n>0;n--){
            Hints items=left.hints[n-1];
            if(items==null)continue;
            char first=text.charAt(0);
            for(int i=items.initials.indexOf(first);i>=0;i=items.initials.indexOf(first,i+1)){
                int length=items.end[i]-items.start[i];
                if(text.regionMatches(0,items.row,items.start[i],Math.min(text.length(),length)))
                    return items.scores[i]*(length==text.length()?1.0:.7);
            }
        }
        return 0;
    }
    public void remember(String code, String value) {
        if(code.length()<2 || code.length()>24 || value.length()>8)return;
        if(recent.size()>=128) recent.clear();
        recent.put(code,value);
    }
    public void forget() {
        recent.clear();clearPath();
        if(model!=null)model.forget();
        Arrays.fill(pairKeys,0);Arrays.fill(tripleKeys,0);Arrays.fill(joinKeys,0);
    }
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
        if(key.isEmpty()||key.charAt(0)>=128)return lower(key,0,size);
        int c=key.charAt(0);
        if(pastKey[c]==0){
            firstKey[c]=lower(Character.toString((char)c),0,size);
            pastKey[c]=lower(Character.toString((char)(c+1)),firstKey[c],size)+1;
        }
        return lower(key,firstKey[c],pastKey[c]-1);
    }
    private int lower(String key,int a,int b) {
        while(a<b) {
            int mid=(a+b)>>>1;
            if(compare(key,offset(mid))<0)a=mid+1;else b=mid;
        }
        return a;
    }
    private String utf(int pos,int n) {
        byte[] bytes=new byte[n];
        data.position(pos);
        data.get(bytes);
        return new String(bytes,StandardCharsets.UTF_8);
    }
    private Word unpack(int ref,int used) {
        int pos=pool+(ref&0x7fffffff);
        double score=data.getShort(pos)/256.0;
        int n=u(pos+2),p=u(pos+3);
        boolean abbr=ref<0;
        Word w=new Word(utf(pos+4,n),utf(pos+4+n,p),score-(abbr?6.25:0),used,abbr);
        return w;
    }
    private void prepare(Word w) {
        if(!w.prepared&&!w.abbreviated&&usage!=null&&w.text.length()<=4){
            w.prepared=true;
            double score=w.score;
            int u=usage(w.text);
            // Require support from BOTH lexicons. A rare name should not
            // displace a common everyday phrase merely because it is tagged.
            w.name=u>=160&&score>=-7.0;
            double delta=(u&127)*.125-score-(w.text.length()==1?16:11);
            w.usageBias=.31*Math.max(-4,Math.min(5,delta));
        }
    }
    private List<Word> read(int off,int limit) {
        int used=u(off); int at=off+1+used;
        int n=Math.min(limit,u(at++));
        ArrayList<Word> values=new ArrayList<>(n);
        entries: for(int i=0;i<n;i++) {
            Word w=unpack(data.getInt(at+i*4),used);
            // Multiple dictionaries can supply the same lexical edge.
            // Entries are sorted by descending score. Count this split once.
            for(int j=0;j<values.size();j++){
                Word prior=values.get(j);
                if(prior.abbreviated==w.abbreviated&&prior.text.charAt(0)==w.text.charAt(0)&&
                        prior.text.equals(w.text)&&prior.spelling.equals(w.spelling))continue entries;
            }
            values.add(w);
        }
        return values;
    }
    private List<Word> exact(String key) {return exact(key,-1);}
    // If even the first dictionary key >= the probe has another prefix,
    // extending this span can never match. Remember the boundary, not the
    // spelling. Only unlocked, uncorrected spans share these bounds.
    private final int[] deadEnd=new int[48];
    private List<Word> exact(String key,int start) {
        List<Word> result=cache.get(key);
        if(result!=null)return result;
        int i=lower(key);
        if(i>=size || compare(key,offset(i))!=0){
            if(start>=0&&key.length()>5&&(i>=size||!hasPrefix(offset(i),key)))
                deadEnd[start]=start+key.length();
            result=Collections.emptyList();
        }
        else result=read(offset(i),64);
        // Do not evict the common short spellings with all the failed
        // substring probes that a long numeric sequence generates.
        if(!result.isEmpty()||key.length()<=5)cache.put(key,result);
        return result;
    }
    private boolean hasPrefix(int pos,String key){
        if(u(pos)<key.length())return false;
        for(int k=0;k<key.length();k++)if(u(pos+1+k)!=key.charAt(k))return false;
        return true;
    }
    // Independent probes for optional nine-key hints. Do not build a new
    // chart, invalidate an unfinished path or evict real inputs from cache.
    boolean dictionaryPrefix(String key){
        int at=lower(key);
        return at<size && hasPrefix(offset(at),key);
    }
    String commonWord(String digits){
        if(digits.length()>16)return "";
        int at=lower(digits);
        if(at>=size || compare(digits,offset(at))!=0)return "";
        List<Word> top=read(offset(at),3);
        if(top.isEmpty())return "";
        Word best=top.get(0);
        int n=best.text.length();
        // Require a more frequent entry for short, collision-prone pairs.
        if(best.abbreviated || n<2 || n>4 || best.score<(n==2?-4.0:-6.75)
                || !digits(best.spelling).equals(digits))return "";
        for(Word other:top)if(!best.text.equals(other.text) && other.score>best.score-1.5)return "";
        return best.text;
    }
    boolean lexical(String code,Word w) {
        if(w==null||w.used!=code.length())return false;
        for(Word item:exact(code))
            if(item.abbreviated==w.abbreviated&&item.text.equals(w.text)&&item.spelling.equals(w.spelling))return true;
        return false;
    }
    private int weight(String s) {
        if(s.length()>4)return 0;
        long v=0;
        for(int i=0;i<s.length();i++)v=(v<<16)|s.charAt(i);
        return weight(v);
    }
    private int weight(long v) {
        int i=slot(v);
        if(joinKeys[i]==v)return joinValues[i];
        joinKeys[i]=v;
        return joinValues[i]=findWeight(v);
    }
    private int findWeight(long v) {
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
            Hints items=context.get(s.substring(s.length()-n));
            if(items==null)continue;
            for(int i=0;i<items.initials.length()&&words.size()<5;i++)
                if(items.suggest[i])words.add(items.row.substring(items.start[i],items.end[i]));
            if(!words.isEmpty())break;
        }
        for(int n=Math.min(2,s.length());n>=1;n--) {
            String[] list=follow.get(s.substring(s.length()-n));
            if(list!=null)Collections.addAll(words,list);
        }
        return new ArrayList<>(words);
    }
    // Use only the active, unfiltered chart. A completion must never mutate
    // its columns or the order used by the space key.
    String finishChat(String code,String first,Map<String,String> endings) {
        if(code.length()<7 || !pathCode.equals(code) || !pathSyllable.isEmpty() ||
                chart.size()!=code.length()+1 || triples==null)return "";
        double best=4.35;
        String head="";
        char last=0;
        for(int rest=1;rest<=4;rest++){
            int at=code.length()-rest;
            List<Word> column=chart.get(at);
            if(column.isEmpty())continue;
            Word left=column.get(0);
            int count=left.text.length();
            if(left.abbreviated || count<3 || count>13 ||
                    !left.text.regionMatches(0,first,0,Math.min(2,first.length())))continue;
            String tails=endings.get(code.substring(at));
            if(tails==null)continue;
            char a=left.text.charAt(count-2),b=left.text.charAt(count-1);
            for(int i=0;i<tails.length();i++){
                char c=tails.charAt(i);
                double fit=evidence(a,b,c);
                if(fit<1.55)continue;
                double score=fit+.7*pair(c,(char)2)+triple(b,c,(char)2)
                        +.35*(rest-1)-.15*Math.log1p(i);
                if(score>best && (rest>1 || score>5.4)){best=score;head=left.text;last=c;}
            }
        }
        if(last==0)return "";
        String text=head+last;
        return first.equals(text)?"":text;
    }

    public List<String> tones(String input) {
        // The keyboard passes the digits remaining after any locked syllables.
        ArrayList<String> result=new ArrayList<>();
        for(int n=Math.min(input.length(),6);n>0;n--) {
            List<String> values=syllables.get(input.substring(0,n));
            if(values!=null)result.addAll(values);
        }
        result.sort((a,b)->Double.compare(priority(b),priority(a)));
        // Prefer a reading that can start an actual phrase. In isolation a
        // single vowel often outranks the intended two- or three-letter sound.
        for(Word w:exact(input)){
            if(w.abbreviated)continue;
            int split=w.spelling.indexOf('\'');
            String first=split<0?w.spelling:w.spelling.substring(0,split);
            if(result.remove(first))result.add(0,first);
            break;
        }
        return result;
    }
    private double priority(String key) {
        List<Word> result=exact(key);
        return result.isEmpty()?-100:result.get(0).score+key.length()*.45;
    }
    /** A different reading for one digit range of the current best sentence.
     * start/end are half-open key offsets, index is the zero-based character
     * position in that original sentence. The preview is never auto-committed. */
    public static final class Correction {
        public final int start,end,index;
        public final String from,to,text;
        private final String code,original;
        private final Word replacement;
        private final double score;
        private Correction(String code,int index,int start,String from,String to,String original,String text,double score) {
            this(code,index,start,from,to,original,text,score,null);
        }
        private Correction(String code,int index,int start,String from,String to,String original,String text,double score,Word replacement) {
            this.code=code;this.index=index;this.start=start;this.end=start+digits(from).length();
            this.from=from;this.to=to;this.original=original;this.text=text;this.score=score;
            this.replacement=replacement;
        }
        // A local edit is a preference for keeping the surrounding text.
        // Still allow a new segmentation or an adjacent homophone to win.
        private double disruption(String candidate) {
            int changes=Math.abs(original.length()-candidate.length());
            for(int i=0;i<Math.min(original.length(),candidate.length());i++)
                if(i!=index && original.charAt(i)!=candidate.charAt(i))changes++;
            return .75*Math.min(changes,3);
        }
    }
    // Locate a whole syllable by key offsets, not by character count.
    // An alternative sentence may segment the preceding digits differently.
    private static boolean at(String spelling,int offset,String reading) {
        int start=0;
        while(offset>0){
            int end=spelling.indexOf('\'',start);
            if(end<0)return false;
            offset-=end-start;
            start=end+1;
        }
        int stop=start+reading.length();
        return offset==0 && spelling.startsWith(reading,start)
                && (stop==spelling.length()||spelling.charAt(stop)=='\'');
    }
    /** On-demand only. Include alternatives still competitive at an earlier
     * column, even if later pruning discarded every sentence containing them. */
    public List<Correction> corrections(String code,String syllable,String previous) {
        if(code.length()<2 || code.length()>48 || !code.matches("[2-9]+"))return Collections.emptyList();
        List<Word> words=lookup(code,syllable,previous);
        if(words.isEmpty())return Collections.emptyList();
        Word best=words.get(0);
        if(best.abbreviated || best.used!=code.length() || !digits(best.spelling).equals(code))
            return Collections.emptyList();
        ArrayList<Correction> pool=new ArrayList<>();
        int locked=digits(syllable).length(),start=0,index=0;
        for(String from:best.spelling.split("'")){
            int end=start+from.length();
            List<String> alternatives=syllables.get(code.substring(start,end));
            if(start>=locked && alternatives!=null)for(String to:alternatives){
                if(to.equals(from))continue;
                // Fall back to the isolated sound when a rare pronunciation
                // is absent even from the prefix beam. Keep these behind ties.
                double score=Math.min(0,priority(to)-priority(from))-3;
                for(Word w:words) {
                    if(w.used==code.length() && !w.abbreviated && at(w.spelling,start,to))
                        score=Math.max(score,w.score-best.score);
                }
                List<Word> prefix=chart.get(end);
                for(Word w:prefix){
                    if(!w.abbreviated && at(w.spelling,start,to))
                        score=Math.max(score,w.score-prefix.get(0).score-1);
                }
                pool.add(new Correction(code,index,start,from,to,best.text,"",score));
            }
            start=end;index++;
        }
        pool.sort((a,b)->Double.compare(b.score,a.score));
        ArrayList<Correction> result=new ArrayList<>();
        Set<String> unique=new HashSet<>();
        unique.add(best.text);
        // Bound the number of searches and avoid showing duplicate previews.
        for(int i=0;i<Math.min(8,pool.size());i++){
            Correction c=pool.get(i);
            List<Word> preview=lookup(code,syllable,previous,c);
            if(preview.isEmpty())continue;
            Word top=preview.get(0);
            if(unique.add(top.text))
                result.add(new Correction(code,c.index,c.start,c.from,c.to,best.text,top.text,top.score));
        }
        result.sort((a,b)->Double.compare(b.score,a.score));
        // Changing word boundaries must not silently change the neighbours.
        // Reserve at most one slot for a split or merge such as xian / xi'an.
        Correction split=boundaryEdit(code,best,locked);
        if(result.size()>6)result.subList(6,result.size()).clear();
        if(split!=null&&unique.add(split.text)){
            if(result.size()==6)result.remove(5);
            result.add(split);
        }
        return result;
    }
    private Correction boundaryEdit(String code,Word base,int locked){
        String[] parts=base.spelling.split("'");
        if(parts.length!=base.text.length())return null;
        Correction pick=null;
        for(int i=0,start=0;i<parts.length;start+=parts[i++].length()){
            if(start<locked)continue;
            for(int count=1;count<=2&&i+count<=parts.length;count++){
                String from=count==1?parts[i]:parts[i]+"'"+parts[i+1];
                String letters=from.replace("'","");
                if(letters.length()<3||letters.length()>6)continue;
                for(Word w:exact(letters)){
                    if(w.abbreviated||w.text.length()!=3-count||!w.spelling.replace("'","").equals(letters))continue;
                    if(pick!=null && pick.score>=w.score)break;
                    String text=base.text.substring(0,i)+w.text+base.text.substring(i+count);
                    int pos=start+i;
                    String py=base.spelling.substring(0,pos)+w.spelling+base.spelling.substring(pos+from.length());
                    Word replacement=new Word(text,py,w.score,code.length(),false);
                    pick=new Correction(code,i,start,from,w.spelling,base.text,text,w.score,replacement);
                    break;
                }
            }
        }
        return pick;
    }
    /** Match explicit readings at any word boundary, including a phrase that
     * straddles the last locked syllable. A locked prefix is queried by letters
     * to recover rarer readings pruned from the 64-entry digit index. */
    private static final class Readings {
        static final Readings NONE=new Readings("",null);
        final String letters;
        final String[] remaining;
        final Correction correction;
        Readings(String locked,Correction edit) {
            correction=edit;
            letters=locked.replace("'","");
            remaining=new String[letters.length()+1];
            int offset=0;
            for(int i=0;i<locked.length();i++) {
                if(i==0||locked.charAt(i-1)=='\'')remaining[offset]=locked.substring(i);
                if(locked.charAt(i)!='\'')offset++;
            }
            remaining[offset]="";
        }
        String key(String code,int start,int end){
            if(correction!=null && start==correction.start && end==correction.end)return correction.to;
            return end<=letters.length()?letters.substring(start,end):code.substring(start,end);
        }
        boolean accepts(int start,Word w) {
            if(correction!=null && start<correction.end && start+w.used>correction.start) {
                if(w.abbreviated || start>correction.start || !at(w.spelling,correction.start-start,correction.to))
                    return false;
            }
            if(start>=letters.length())return true;
            String s=remaining[start];
            return s!=null && !w.abbreviated && (w.spelling.equals(s)
                    || w.spelling.startsWith(s+"'") || s.startsWith(w.spelling+"'"));
        }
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

    private static final int RIGHT_WORDS=6, SENTENCE_WORDS=12;
    // A path can disappear long before the word that would disambiguate
    // it. Reopen each aligned one/two-character span in the winning path
    // once. Replacing it only affects the next two transitions. These
    // alternatives have to consume exactly the original keystrokes.
    private double evidence(char a,char b,char c) {
        int frequency=c==2?0:weight(((long)b<<16)|c);
        double lexical=frequency>0?.8+.40*Math.log1p(frequency/1200.0):0;
        return pair(b,c)+triple(a,b,c)+lexical;
    }
    private static char unit(String value,int i){
        return i<0?(char)(i+2):i>=value.length()?2:value.charAt(i);
    }
    // On a long ambiguous digit sequence, compare the best whole readings
    // independent of how the decoder split them into dictionary entries.
    private Word rescore(Word w){
        if(w.abbreviated)return w;
        String s=w.text;
        double score=w.score-s.length();
        for(int i=0;i<=s.length();i++){
            char a=unit(s,i-2),b=unit(s,i-1),c=unit(s,i);
            score+=.2*pair(b,c)+.1*triple(a,b,c);
            if(i==s.length())break;
            if(i>=1)score+=.06*Math.log1p(weight(((long)b<<16)|c)/1000.0);
            if(i>=2)score+=.10*Math.log1p(weight(((long)a<<32)|((long)b<<16)|c)/1000.0);
        }
        Word result=new Word(s,w.spelling,score,w.used,false);
        result.roles=w.roles;return result;
    }
    private static final int PRESERVE=7, ALTERNATES=18;
    // Compare alternate segmentations independently of the beam. Use a
    // cheap bidirectional pass over all heads, then spend recurrent steps
    // only on the most plausible sentences.
    private void chooseSentence(List<Word> out,boolean nine){
        if(out.size()<2||out.get(0).abbreviated||out.get(0).text.length()<4)return;
        Word original=out.get(0);
        int limit=0;
        while(limit<out.size()&&!out.get(limit).abbreviated)limit++;
        int shortlist=Math.min(nine?6:4,limit);
        int n=model.hasGap()?Math.min(14,limit):shortlist;
        double[] scores=new double[n];
        for(int i=0;i<n;i++){
            Word w=out.get(i);
            String t=w.text;
            String roles=w.roles!=null?w.roles:t;
            double joint=w.score+.58*model.association(roles);
            if(model.hasGap()){
                joint+=.045*model.gapScore(roles)-.4*t.length();
                for(int k=0;k<=t.length();k++){
                    char a=unit(t,k-2),b=unit(t,k-1),c=unit(t,k);
                    joint+=.36*triple(a,b,c);
                    if(k>0&&k<t.length())joint-=.11*Math.log1p(weight(((long)b<<16)|c)/1000.0);
                }
            }
            int j=i;
            while(j>0&&scores[j-1]<joint){
                out.set(j,out.get(j-1));scores[j]=scores[j-1];j--;
            }
            out.set(j,w);scores[j]=joint;
        }
        for(int i=0;i<shortlist;i++){
            Word w=out.get(i);
            String roles=w.roles!=null?w.roles:w.text;
            double joint=scores[i]+.27*(model.score(roles)+roles.length());
            int j=i;
            while(j>0&&scores[j-1]<joint){
                out.set(j,out.get(j-1));scores[j]=scores[j-1];j--;
            }
            out.set(j,w);scores[j]=joint;
        }
        if(out.get(0)!=original){out.remove(original);out.add(1,original);}
    }
    private void recover(String code,List<Word> out,Set<String> distinct) {
        if(out.size()<PRESERVE)return;
        Word best=out.get(0);
        String text=best.text;
        int n=text.length();
        if(best.abbreviated||best.used!=code.length()||n<4)return;
        String[] parts=best.spelling.split("'");
        if(n!=parts.length)return;
        ArrayList<Word> extra=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<PRESERVE;i++)seen.add(out.get(i).text);
        double[] prefix=new double[n+2];
        for(int i=0;i<=n;i++)prefix[i+1]=prefix[i]+evidence(unit(text,i-2),unit(text,i-1),unit(text,i));
        boolean useGap=model!=null&&model.hasGap();
        for(int i=0,start=0;i<n;start+=parts[i++].length()){
            int end=start;
            char a=unit(text,i-2),b=unit(text,i-1);
            double original=useGap?model.gap(a,b,text.charAt(i),unit(text,i+1),unit(text,i+2)):0;
            for(int count=1;count<=2 && i+count<=n;count++){
                end+=parts[i+count-1].length();
                char c=unit(text,i+count),d=unit(text,i+count+1);
                double base=prefix[Math.min(n+1,i+count+2)]-prefix[i];
                int rank=0;
                for(Word w:exact(code.substring(start,end))){
                    String t=w.text;
                    if(w.abbreviated||t.length()!=count)continue;
                    if(++rank>18)break;
                    char x=t.charAt(0),y=t.charAt(count-1);
                    if(x==text.charAt(i)&&(count==1||y==text.charAt(i+1)))continue;
                    double score=evidence(a,b,x)+(count==1?evidence(b,x,c):evidence(b,x,y)+evidence(x,y,c))
                            +(c==2?0:evidence(y,c,d))-base-1.4*Math.log(rank)-.4*count;
                    if(useGap&&rank<=8){
                        score+=.5*(model.gap(a,b,x,count==1?c:y,count==1?d:c)-original);
                    }
                    if(extra.size()>=ALTERNATES&&score<extra.get(ALTERNATES-1).score)continue;
                    String value=text.substring(0,i)+t+text.substring(i+count);
                    if(!seen.add(value))continue;
                    String py=best.spelling.substring(0,start+i)+w.spelling+best.spelling.substring(end+i+count-1);
                    keep(extra,new Word(value,py,score,code.length(),false),ALTERNATES);
                }
            }
        }
        // Alternate with the original candidates below the first seven.
        // Never demote an existing result to insert a duplicate of itself.
        int pos=PRESERVE;
        for(Word w:extra) {
            if(pos>out.size())break;
            int old=PRESERVE;
            while(old<out.size()&&!out.get(old).text.equals(w.text))old++;
            if(old<pos)continue;
            if(old<out.size())out.remove(old);
            double score=out.get(pos-1).score;
            out.add(pos,new Word(w.text,w.spelling,score,w.used,false));
            distinct.add(w.text);
            pos+=2;
        }
        // Text alone often cannot identify who a speaker means. Preserve
        // the opposite personal pronoun across a handful of distinct
        // phrasings, even when it was pruned near the start.
        int heads=Math.min(6,out.size()),slot=10;
        ArrayList<Word> variants=new ArrayList<>();
        for(int i=0;i<heads;i++){
            Word base=out.get(i);
            if(base.abbreviated||base.used!=code.length())continue;
            int he=base.text.indexOf('他'),she=base.text.indexOf('她');
            if((he<0)==(she<0)||base.text.contains("其他")||base.text.contains("吉他")
                    ||base.text.contains("他乡")||base.text.contains("利他"))continue;
            char from=he>=0?'他':'她',to=he>=0?'她':'他';
            String alt=base.text.replace(from,to);
            if(distinct.add(alt))variants.add(new Word(alt,base.spelling,base.score,base.used,false));
        }
        for(Word variant:variants){
            out.add(Math.min(slot,out.size()),variant);
            slot+=6;
        }
        if(out.size()>48)out.subList(48,out.size()).clear();
    }
    private static final String FINAL_PARTICLES="吗吧呢啦呀嘛啊哦呗哇";
    // Only the expanded nine-key list calls this. A final vowel may be a
    // particle of its own. Reuse an actual path one key before the end,
    // preserving all earlier syllables and words of a competitive reading.
    // Do not run another search or write back into the normal beam.
    Word finalVowelSplit(String code,List<Word> ranked){
        int len=code.length();
        if(len<CONTEXT_MIN || triples==null || !Character.isDigit(code.charAt(0)) || !pathCode.equals(code)
                || !pathSyllable.isEmpty() || chart.size()!=len+1)return null;
        List<Word> previous=chart.get(len-1);
        if(previous.isEmpty())return null;
        for(int i=0;i<Math.min(PRESERVE,ranked.size());i++){
            Word whole=ranked.get(i);
            int n=whole.text.length(),end=whole.spelling.length()-1;
            if(whole.abbreviated || whole.used!=len || n<4 || end<2
                    || whole.spelling.charAt(end-1)=='\'' || !digits(whole.spelling).equals(code))continue;
            String vowel=whole.spelling.substring(end);
            if("aoe".indexOf(vowel)<0)continue;
            for(Word tail:exact(vowel)){
                if(tail.abbreviated || !tail.spelling.equals(vowel) || tail.text.length()!=1
                        || FINAL_PARTICLES.indexOf(tail.text.charAt(0))<0)continue;
                for(Word left:previous){
                    if(left.score<previous.get(0).score-4)break;
                    if(left.abbreviated || left.text.length()!=n || left.spelling.length()!=end
                            || !whole.spelling.startsWith(left.spelling)
                            || !left.text.regionMatches(0,whole.text,0,n-1))continue;
                    // The last word must also fit its original sentence.
                    // Pure phonetic splits of a common word are often noise.
                    char a=left.text.charAt(n-3),b=left.text.charAt(n-2),c=left.text.charAt(n-1);
                    if(triple(a,b,c)<=0 || evidence(a,b,c)<1.55 || FINAL_PARTICLES.indexOf(c)>=0)continue;
                    String text=left.text+tail.text;
                    for(Word existing:ranked)if(existing.text.equals(text))return null;
                    return new Word(text,left.spelling+"'"+vowel,whole.score,len,false);
                }
            }
        }
        return null;
    }
    private String pathCode="",pathSyllable="",pathPrevious="";
    private final List<List<Word>> chart=new ArrayList<>();
    public void clearPath(){
        if(model!=null)model.reset();
        Arrays.fill(deadEnd,0);
        chart.clear();pathCode="";pathSyllable="";pathPrevious="";
    }
    /** Different word boundaries can produce the same text and reading.
     * Combine their relative weights in log space before pruning. Keep
     * incompatible readings and abbreviated paths out of the sum. */
    private static Word combine(Word prior,Word value) {
        if(prior==null || prior.abbreviated || value.abbreviated ||
                !prior.spelling.equals(value.spelling))return value;
        double score=Math.max(prior.score,value.score)+Math.log1p(Math.exp(-Math.abs(prior.score-value.score)));
        Word result=new Word(value.text,value.spelling,score,value.used,false);
        result.roles=value.roles!=null?value.roles:prior.roles;
        return result;
    }
    private static void keep(List<Word> beam,Word value,int width){
        for(int i=0;i<beam.size();i++){
            Word prior=beam.get(i);
            if(!prior.text.equals(value.text))continue;
            value=combine(prior,value);
            if(prior.score>=value.score)return;
            beam.remove(i);
            break;
        }
        int i=0;
        while(i<beam.size()&&beam.get(i).score>=value.score)i++;
        if(i>=width)return;
        beam.add(i,value);
        if(beam.size()>width)beam.remove(width);
    }
    /** Bounded paths over literal pinyin or digits. A syllable filter may be
     * a single reading or an apostrophe-separated prefix such as ni'hao.
     * Only reuse a common prefix under identical readings and prior text. */
    public List<Word> lookup(String code,String syllable,String previous) {
        return lookup(code,syllable,previous,null);
    }
    public List<Word> lookup(String code,String syllable,String previous,Correction correction) {
        int len=code.length();
        if(len==0||len>48)return Collections.emptyList();
        boolean nine=Character.isDigit(code.charAt(0));
        if(!syllable.isEmpty()&&!code.startsWith(nine?digits(syllable):syllable.replace("'","")))syllable="";
        if(previous.length()>4)previous=previous.substring(previous.length()-4);
        if(correction!=null&&correction.replacement!=null){
            Word w=correction.replacement;
            if(correction.code.equals(code)&&digits(syllable).length()<=correction.start&&
                    (syllable.isEmpty()||w.spelling.startsWith(syllable+"'")))
                return Collections.singletonList(w);
            correction=null;
        }
        if(correction!=null && correction.code.equals(code) && digits(syllable).length()<=correction.start){
            // The unchanged prefix can be shared. The correction must never
            // leak into the next ordinary lookup or the other previews.
            List<List<Word>> local=new ArrayList<>(len+1);
            if(pathPrevious.equals(previous)&&pathSyllable.equals(syllable)&&pathCode.equals(code))
                local.addAll(chart.subList(0,correction.start+1));
            else local.add(Collections.singletonList(new Word("","",0,0,false)));
            return decode(code,syllable,previous,nine,new Readings(syllable,correction),local);
        }
        Readings readings=syllable.isEmpty()?Readings.NONE:new Readings(syllable,null);
        // All cached columns must have the same scoring rules, including
        // after a backspace returns from long-sentence to short-word mode.
        if(!pathPrevious.equals(previous)||!pathSyllable.equals(syllable)||
                (pathCode.length()<CONTEXT_MIN)!=(len<CONTEXT_MIN)||
                (nine&&(pathCode.length()<LONG_DIGITS)!=(len<LONG_DIGITS)))clearPath();
        if(chart.isEmpty())chart.add(Collections.singletonList(new Word("","",0,0,false)));
        int shared=0;
        while(shared<len-1 && shared<pathCode.length() && pathCode.charAt(shared)==code.charAt(shared))shared++;
        while(chart.size()>shared+1)chart.remove(chart.size()-1);
        for(int i=0;i<pathCode.length();i++)if(deadEnd[i]>shared)deadEnd[i]=0;
        pathCode=code;pathSyllable=syllable;pathPrevious=previous;
        return decode(code,syllable,previous,nine,readings,chart);
    }
    private List<Word> decode(String code,String syllable,String previous,boolean nine,
                              Readings readings,List<List<Word>> chart) {
        int len=code.length();
        boolean correcting=readings.correction!=null;
        boolean plain=readings==Readings.NONE;
        boolean sentence=language!=null && len>=CONTEXT_MIN;
        String personal=recent.get(code);
        boolean longDigits=sentence&&nine&&len>=LONG_DIGITS;
        int width=sentence?(nine?12:10):(nine?8:6);
        Map<String,Word> completed=new HashMap<>();
        ArrayList<Word> full=new ArrayList<>(),partial=new ArrayList<>();
        // Give long prefixes a chance even when the first two digit keys
        // already have more than a hundred possible single characters.
        for(int end=1;!correcting&&end<len;end++){
            if(plain&&deadEnd[0]!=0&&end>=deadEnd[0])break;
            int count=0;
            for(Word word:exact(readings.key(code,0,end),plain?0:-1)){
                if(word.abbreviated||!readings.accepts(0,word))continue;
                partial.add(word);
                if(++count==16)break;
            }
        }
        for(int end=chart.size();end<=len;end++) {
            List<Word> column=new ArrayList<>(width+1);
            chart.add(column);
            for(int start=Math.max(0,end-38);start<end;start++) {
                List<Word> lefts=chart.get(start);
                if(lefts.isEmpty()||(plain&&deadEnd[start]!=0&&end>=deadEnd[start]))continue;
                List<Word> matched=exact(readings.key(code,start,end),plain?start:-1);
                int seen=0;
                for(Word word:matched) {
                    if(!readings.accepts(start,word))continue;
                    if(start!=0 && word.abbreviated)continue;
                    if(start!=0 && ++seen>(sentence?SENTENCE_WORDS:RIGHT_WORDS))break;
                    if(sentence)prepare(word);
                    int tried=0;
                    for(Word left:lefts) {
                        // Explore the lexical tail with just two strong prefixes.
                        if(seen>RIGHT_WORDS&&++tried>2)break;
                        if(correcting && left.abbreviated && end>readings.correction.start)continue;
                        double score=left.score+word.score;
                        // For equal keystrokes, discourage over-segmentation
                        // into extra short syllables. Full spellings only.
                        if(!word.abbreviated)score-=(longDigits?1.8:.8)*word.text.length();
                        // Keep the dictionary phrase bonus when more text is
                        // appended, not just when the phrase is the whole input.
                        if(!word.abbreviated && word.text.length()>=3)score+=longDigits?2.5:1.9;
                        if(start==0)score+=bonus(previous,word.text);
                        score+=transition(left,previous,word.text);
                        if(sentence&&!word.abbreviated){
                            score+=fluency(left.text,word.text)+phraseFit(left.text,word.text);
                            score+=word.usageBias;
                            if(word.name)score+=start==0?5:3;
                        }
                        if(start>0 && left.abbreviated)score-=4;
                        boolean prune=sentence&&column.size()==width&&score<column.get(width-1).score-2;
                        if(prune&&(end<len||(!correcting&&personal==null&&score<column.get(width-1).score-10)))continue;
                        String spelling=start==0?word.spelling:left.spelling+"'"+word.spelling;
                        Word w=new Word(left.text+word.text,spelling,score,end,word.abbreviated||left.abbreviated);
                        // Substitute the grammatical role in the semantic
                        // scorer only. Display, spelling and storage retain
                        // the literal name and its original keystrokes.
                        if(sentence&&!w.abbreviated&&(word.name||left.roles!=null))
                            w.roles=(left.roles==null?left.text:left.roles)+(word.name?"他":word.text);
                        if(!prune)keep(column,w,width);
                        if(end==len){
                            // A sentence-final particle can disambiguate ma/na
                            // or ba/ca. Do not propagate it into future columns.
                            if(!w.abbreviated) {
                                double add=start==0&&nine?greeting(word.text):0;
                                int last=w.text.length()-1;
                                if(last>0 && FINAL_PARTICLES.indexOf(w.text.charAt(last))>=0)add+=2;
                                if(sentence&&last>=2)add+=.7*pair(w.text.charAt(last),(char)2)
                                        +triple(w.text.charAt(last-1),w.text.charAt(last),(char)2);
                                if(correcting)add-=readings.correction.disruption(w.text);
                                if(add!=0){
                                    String roles=w.roles;
                                    w=new Word(w.text,spelling,score+add,end,false);
                                    w.roles=roles;
                                }
                                w=combine(completed.get(w.text),w);
                                completed.put(w.text,w);
                            }
                            full.add(w);
                        }
                    }
                }
            }
        }
        if(!correcting && len<=5 && syllable.isEmpty() && (full.isEmpty() || len==1 || (!nine && full.get(0).abbreviated)))
            full.addAll(initial(code));
        // Predict a phrase on an incomplete final syllable.
        if(!correcting && len>=3 && full.size()<6) {
            int at=lower(code);
            for(int i=at;i<Math.min(at+48,size);i++) {
                int pos=offset(i),n=u(pos);
                if(!hasPrefix(pos,code))break;
                if(n==len || n>len+3)continue;
                for(Word w:read(pos,2)) {
                    if(!w.abbreviated && readings.accepts(0,w))
                        full.add(new Word(w.text,w.spelling,w.score-2.9-(n-len)*.5,len,true));
                }
            }
        }
        if(personal==null)full.sort((a,b)->Double.compare(b.score,a.score));
        else full.sort((a,b)->Double.compare(b.score+(b.text.equals(personal)?100:0),a.score+(a.text.equals(personal)?100:0)));
        partial.sort((a,b)->Double.compare(b.score+.8*b.used,a.score+.8*a.used));
        ArrayList<Word> out=new ArrayList<>();
        Set<String> distinct=new HashSet<>();
        for(Word w:full){
            if(distinct.add(w.text))out.add(w);
            if(out.size()==(sentence?42:32))break;
        }
        if(longDigits&&!correcting&&syllable.isEmpty()&&personal==null&&!out.isEmpty()
                &&!out.get(0).abbreviated){
            // Keep abbreviations in their existing positions. Their scores
            // are not comparable to those of fully spelled sentences.
            int n=0;
            while(n<out.size()&&!out.get(n).abbreviated){
                out.set(n,rescore(out.get(n)));
                n++;
            }
            out.subList(0,n).sort((a,b)->Double.compare(b.score,a.score));
        }
        if(sentence&&!correcting&&syllable.isEmpty()){
            if(model!=null&&personal==null)chooseSentence(out,nine);
            recover(code,out,distinct);
        }
        for(Word w:partial){
            if(out.size()>=64)break;
            if(distinct.add(w.text))out.add(w);
        }
        return out;
    }
}
