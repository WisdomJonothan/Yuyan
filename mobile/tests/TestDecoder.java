import io.github.wisdomjonothan.yuyan.Decoder;
import java.io.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;

public class TestDecoder {
    static ByteBuffer map(String path) throws IOException {
        try(FileChannel f=FileChannel.open(Paths.get(path))) {
            return f.map(FileChannel.MapMode.READ_ONLY,0,f.size());
        }
    }
    static void ensure(boolean v, String message) { if (!v)throw new AssertionError(message); }
    static String signature(List<Decoder.Word> words) {
        StringBuilder out=new StringBuilder();
        for(Decoder.Word w:words)out.append(w.text).append('/').append(w.spelling).append('/').append(w.used).append(' ');
        return out.toString();
    }
    // A tiny YYM3 lexicon makes the ranking contract independent of the
    // shipped dictionaries. 妈+妈 and 妈妈 are two distinct segmentations,
    // each scoring 0 before length costs. 马马 scores .5, duplicated in two
    // sources. Only summing distinct splits puts log(2) ahead of .5.
    static int lexicalEntry(ByteBuffer pool,String text,String spelling,int weight) {
        int ref=pool.position();
        byte[] han=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] py=spelling.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        pool.putShort((short)weight).put((byte)han.length).put((byte)py.length).put(han).put(py);
        return ref;
    }
    static void checkSegmentation(String key)throws IOException {
        ByteBuffer pool=ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        int single=lexicalEntry(pool,"妈","ma",0);
        int pair=lexicalEntry(pool,"妈妈","ma'ma",0);
        int higher=lexicalEntry(pool,"马马","ma'ma",128);
        int copy=lexicalEntry(pool,"马马","ma'ma",128);
        ByteBuffer data=ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        data.putInt(0x334D5959).putInt(2).putInt(0).putInt(4);
        data.position(24);
        data.putInt(16,data.position());
        data.put((byte)2).put(key.getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                .put((byte)1).putInt(single);
        data.putInt(20,data.position());
        data.put((byte)4).put((key+key).getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                .put((byte)3).putInt(higher).putInt(copy).putInt(pair);
        data.putInt(8,data.position());
        pool.flip();
        data.put(pool).flip();
        Decoder d=new Decoder(data,ByteBuffer.allocate(0),new ByteArrayInputStream(new byte[0]),null);
        ensure(d.lookup(key+key,"","").get(0).text.equals("妈妈"),"combine distinct splits only");
        ensure(d.lookup(key+key+key,"","").get(0).text.equals("妈妈妈"),"retain split evidence on append");
    }
    static void checkLocks(Decoder d) {
        ensure(d.tones("64426").get(0).equals("ni"),"whole phrase guides the syllable strip");
        ensure(d.tones("426").containsAll(Arrays.asList("hao","gan")),"next readings");
        d.remember("64426","你好");
        ensure(d.lookup("64426","ni'gan","").get(0).text.equals("你敢"),"explicit reading beats memory");
        ensure(d.lookup("64426","ni'hao","").get(0).text.equals("你好"),"change second reading");
        ensure(d.lookup("6442662","ni'hao","").get(0).text.equals("你好吗"),"continue after two readings");
        ensure(d.lookup("woaini","wo'ai","").get(0).text.equals("我爱你"),"letter prefix");
        d.forget();
        String locked="gao'tie'zhan", digits=Decoder.digits(locked);
        List<Decoder.Word> words=d.lookup(digits,locked,"");
        ensure(words.get(0).text.equals("高铁站"),"locked syllables across word boundaries");
        for(Decoder.Word w:words) {
            ensure(w.used==Decoder.digits(w.spelling).length(),"a locked reading consumes its own digits");
            ensure(w.spelling.equals(locked)||locked.startsWith(w.spelling+"'"),"no conflicting partial reading");
        }
        ensure(d.lookup(digits+"62",locked,"").get(0).spelling.startsWith(locked+"'"),"unlocked suffix");
    }
    static void checkEdits(Decoder d) {
        // Compare every candidate, including spelling and consumed length, with
        // a fresh decode after append, erase, middle edits and a context switch.
        for(String[] edit:new String[][]{
            {"6442662","ni'hao","我想","644266","ni'hao","我想"},
            {"644266","ni'hao","我想","6442662","ni'hao","我想"},
            {"644266","ni'hao","我想","6442662","ni'gan","我想"},
            {"nihaoma","","今天","nihaozaijian","","今天"},
            // A failed long prefix must not suppress a valid phrase
            // after a middle edit, a backspace or a reading lock.
            {"zhonggzzzzzzzz","","","zhongguoren","",""},
            {"zhongguorenzzz","","","zhongguoren","",""},
            {"94664499999999","","","94664486736","",""},
            {"94664499999999","","","94664486736","zhong'guo",""},
            {"xiawuliangdian","","我们","xiawuliangdian","","你"},
            {"huif","","身体正在逐渐","huifu","",""},
            {"64426","ni'gan","","64426","",""}
        }) {
            d.lookup(edit[0],edit[1],edit[2]);
            String incremental=signature(d.lookup(edit[3],edit[4],edit[5]));
            d.clearPath();
            ensure(signature(d.lookup(edit[3],edit[4],edit[5])).equals(incremental),"edit "+Arrays.toString(edit));
        }
        d.forget();
    }
    static int rank(List<Decoder.Word> words,String target,int length) {
        for(int i=0;i<words.size();i++){
            Decoder.Word w=words.get(i);
            if(w.used==length&&w.text.equals(target))return i+1;
        }
        return Integer.MAX_VALUE;
    }
    static void checkSentencePaths(Decoder d){
        for(String py:new String[]{"mingtianwomengongsiweishenmekaihui",
                "womenmingtianzaigongsimenkoujian","nizhidaowoxiangshuoshenmema"}){
            for(String code:new String[]{py,Decoder.digits(py)}){
                d.clearPath();
                List<Decoder.Word> items=null;
                for(int i=1;i<=code.length();i++)items=d.lookup(code.substring(0,i),"","");
                String expected=signature(items);
                d.clearPath();
                ensure(expected.equals(signature(d.lookup(code,"",""))),"full/incremental sentence "+code);
                Set<String> seen=new HashSet<>();
                for(Decoder.Word word:items){
                    ensure(seen.add(word.text),"duplicate recovery "+word.text);
                    String letters=word.spelling.replace("'","");
                    if(word.used==code.length()&&word.spelling.split("'").length==word.text.length()
                            &&letters.length()>=code.length()){
                        ensure((code.equals(py)?letters:Decoder.digits(letters)).equals(code),"unaligned recovery "+word.text);
                    }
                }
                String locked=py.startsWith("ming")?"ming":py.startsWith("wo")?"wo":"ni";
                for(Decoder.Word word:d.lookup(code,locked,""))
                    ensure(word.spelling.startsWith(locked+"'")||word.spelling.equals(locked),"respect locked syllable");
                ensure(expected.equals(signature(d.lookup(code,"",""))),"unlock sentence");
            }
        }
    }
    static void checkCorrections(Decoder d) {
        d.forget();
        String code=Decoder.digits("zhongwuchishenme");
        String original=signature(d.lookup(code,"",""));
        List<Decoder.Correction> edits=d.corrections(code,"","");
        ensure(!edits.isEmpty()&&edits.size()<=6,"local choices");
        boolean found=d.lookup(code,"","").get(0).text.equals("中午吃什么");
        Set<String> previews=new HashSet<>();
        for(Decoder.Correction c:edits) {
            ensure(!c.from.equals(c.to) && Decoder.digits(c.to).equals(code.substring(c.start,c.end)),
                    "identical key range");
            ensure(previews.add(c.text),"duplicate preview");
            List<Decoder.Word> results=d.lookup(code,"","",c);
            ensure(results.get(0).text.equals(c.text),"preview matches selected candidate");
            if(c.index==1 && c.to.equals("wu") && c.text.equals("中午吃什么"))found=true;
            for(Decoder.Word w:results){
                int offset=0;
                boolean aligned=false;
                String[] parts=w.spelling.split("'");
                for(int j=0;j<parts.length;j++){
                    if(offset==c.start&&(parts[j].equals(c.to)||
                        (j+1<parts.length&&(parts[j]+"'"+parts[j+1]).equals(c.to))))aligned=true;
                    offset+=parts[j].length();
                }
                ensure(aligned&&w.used==code.length()&&Decoder.digits(w.spelling).equals(code),
                        "exact local sound without completion or abbreviation");
            }
        }
        ensure(found,"mid-sentence reading");
        String split=Decoder.digits("xianzai");
        boolean boundary=false;
        for(Decoder.Correction c:d.corrections(split,"","")){
            if(!c.to.equals("xi'an"))continue;
            Decoder.Word w=d.lookup(split,"","",c).get(0);
            boundary=w.spelling.equals("xi'an'zai")&&w.text.equals("西安在")&&w.used==split.length();
        }
        ensure(boundary,"split one reading without changing the following character");
        ensure(signature(d.lookup(code,"","")).equals(original),"cancel restores ordinary candidates");
        ensure(signature(d.lookup("64426","","",edits.get(0))).equals(signature(d.lookup("64426","",""))),
                "stale correction ignored");
        ensure(d.corrections("nihao","","").isEmpty()&&d.corrections("64'426","","").isEmpty(),
                "only unseparated digit input");
        for(Decoder.Correction c:d.corrections("64426","ni","")){
            ensure(c.start>=2,"prefix lock protected");
            for(Decoder.Word w:d.lookup("64426","ni","",c))
                ensure(w.spelling.startsWith("ni'"),"explicit prefix retained");
        }
    }
    // Optional diagnostic for sample.py TSV files. -DlockReadings=.../8105.dict.yaml
    // supplies the same unambiguous pronunciations used by the sample builder.
    // An oracle knows the intended sounds and stops at the best result among
    // zero, one and two leading locks. This is not ordinary typing accuracy.
    static void lockReport(Decoder d,String file,String dictionary)throws IOException {
        Map<Character,String> sounds=new HashMap<>();
        for(String row:Files.readAllLines(Paths.get(dictionary))){
            String[] fields=row.split("\t");
            if(fields.length<3 || fields[0].length()!=1 || !fields[1].matches("[a-z]+")
                    || !fields[2].matches("[0-9]+") || Long.parseLong(fields[2])==0)continue;
            sounds.merge(fields[0].charAt(0),fields[1],(a,b)->a.equals(b)?a:"");
        }
        int[] first=new int[3],five=new int[3];
        int localFirst=0,localFive=0,absent=0,recovered=0,combined=0;
        int total=0;
        d.forget();
        for(String row:Files.readAllLines(Paths.get(file))){
            if(row.isEmpty()||row.startsWith("#"))continue;
            String[] pair=row.split("\t");
            String target=pair[1],letters=pair[0].replace("'",""),digits=Decoder.digits(letters);
            StringBuilder raw=new StringBuilder();
            Map<Integer,String> expected=new HashMap<>();
            for(int i=0;i<target.length();i++){
                String py=sounds.get(target.charAt(i));
                ensure(py!=null&&!py.isEmpty(),"ambiguous reading in sample");
                expected.put(raw.length(),py);
                raw.append(py);
            }
            ensure(target.length()>=2&&raw.toString().equals(letters),"sample/dictionary mismatch");
            total++;
            String lock="";
            int best=Integer.MAX_VALUE;
            int local=Integer.MAX_VALUE;
            for(int taps=0;taps<=2;taps++){
                if(taps>0){
                    String next=sounds.get(target.charAt(taps-1));
                    String rest=digits.substring(Decoder.digits(lock).length());
                    ensure(d.tones(rest).contains(next),"missing reading on keyboard");
                    lock+=(taps==1?"":"'")+next;
                }
                List<Decoder.Word> words=d.lookup(digits,lock,"");
                best=Math.min(best,rank(words,target,digits.length()));
                if(taps==0) {
                    // Separate oracle: either do nothing or choose one shown
                    // correction whose digit range AND reading match the target.
                    local=best;
                    if(best==Integer.MAX_VALUE)absent++;
                    if(best!=1)for(Decoder.Correction c:d.corrections(digits,"","")){
                        String at=expected.get(c.start);
                        if(at==null||!(c.to.equals(at)||c.to.equals(at+"'"+expected.get(c.start+at.length()))))continue;
                        local=Math.min(local,rank(d.lookup(digits,"","",c),target,digits.length()));
                    }
                    if(local==1)localFirst++;
                    if(local<=5)localFive++;
                    if(best==Integer.MAX_VALUE&&local<=5)recovered++;
                }
                if(best==1)first[taps]++;
                if(best<=5)five[taps]++;
            }
            if(Math.min(best,local)<=5)combined++;
        }
        for(int taps=0;taps<=2;taps++)
            System.out.printf(Locale.ROOT,"T9 oracle locks<=%d top1=%d/%d top5=%d/%d%n",
                taps,first[taps],total,five[taps],total);
        System.out.printf(Locale.ROOT,"T9 oracle local<=1 top1=%d/%d top5=%d/%d absent-to-top5=%d/%d either-top5=%d/%d%n",
                localFirst,total,localFive,total,recovered,absent,combined,total);
    }
    public static void main(String[] args)throws Exception{
        String folder=args[0]+"/";
        Decoder d=new Decoder(map(folder+"pinyin.yym"),map(args[1]),
            new FileInputStream(folder+"syllables.txt"),new FileInputStream(folder+"follow.tsv"));
        String file=args.length>=3?args[2]:"tests/typing.tsv";
        if(!Boolean.getBoolean("baseline"))d.loadContext(new FileInputStream("data/qwen-context.tsv"));
        if(!Boolean.getBoolean("baseline")&&!Boolean.getBoolean("noLanguage")){
            d.loadLanguage(map("data/pairs.bin"));
            d.loadTriples(map("data/triples.bin"));
            d.loadSentence(map("data/sentence.bin"));
            d.loadAssociations(map("data/association.bin"));
            d.loadGap(map("data/gap.bin"));
            d.loadUsage(map("data/usage.bin"));
            try{
                d.loadUsage(ByteBuffer.allocate(12));
                throw new AssertionError("Short usage table accepted");
            }catch(java.io.IOException expected){}
            try{
                d.loadGap(ByteBuffer.allocate(32));
                throw new AssertionError("Short gap model accepted");
            }catch(java.io.IOException expected){}
            try{
                d.loadAssociations(ByteBuffer.allocate(12));
                throw new AssertionError("truncated associations accepted");
            }catch(IOException expected){ /* existing weights remain usable */ }
            try{
                d.loadSentence(ByteBuffer.allocate(16));
                throw new AssertionError("truncated sentence model accepted");
            }catch(IOException expected){ /* the existing model must remain usable */ }
            ByteBuffer corrupt=ByteBuffer.allocate(1708816).order(ByteOrder.LITTLE_ENDIAN);
            corrupt.putInt(0x314e5959).putInt(6144).putInt(64).putInt(1).rewind();
            try{
                d.loadSentence(corrupt);
                throw new AssertionError("corrupt alphabet accepted");
            }catch(IOException expected){ /* malformed packaged asset */ }
        }
        for(int mode=0;mode<2;mode++){
            int n=0,p1=0,p5=0;
            List<Double> timings=new ArrayList<>();
            for(String line:Files.readAllLines(Paths.get(file))){
                if(line.isEmpty()||line.startsWith("#"))continue;
                String[] pair=line.split("\t");String raw=pair[0].replace("'","");
                if(mode==1)raw=Decoder.digits(raw);
                n++;
                List<Decoder.Word> choices=null;
                for(int i=1;i<=raw.length();i++){
                    long start=System.nanoTime();
                    choices=d.lookup(raw.substring(0,i),"","");
                    timings.add((System.nanoTime()-start)/1000000.0);
                }
                boolean ok=false;
                for(int i=0;i<Math.min(choices.size(),5);i++){
                    if(choices.get(i).text.equals(pair[1]) && choices.get(i).used==raw.length()){
                        ok=true;p5++;if(i==0)p1++;break;
                    }
                }
                if(!ok || !choices.get(0).text.equals(pair[1]))
                    System.out.println(raw+"\t"+pair[1]+"\t"+choices.subList(0,Math.min(4,choices.size())));
            }
            Collections.sort(timings);
            System.out.printf(Locale.ROOT,"layout=%d top1=%d/%d top5=%d/%d events=%d p50=%.3f p95=%.3f ms%n",
                mode==0?26:9,p1,n,p5,n,timings.size(),timings.get(timings.size()/2),timings.get(timings.size()*95/100));
            if(file.endsWith("typing.tsv"))ensure(p5>=n*.75,"typing coverage");
        }
        ensure(d.lookup("64426","","").get(0).text.equals("你好"),"T9");
        ensure(d.tones("64426").contains("ni"),"syllable");
        d.setHour(8);ensure(d.lookup("92626","","").get(0).text.equals("早安"),"morning T9");
        d.setHour(21);ensure(d.lookup("92626","","").get(0).text.equals("晚安"),"evening T9");
        d.setHour(-1);
        ensure(d.lookup("64426","ni","").get(0).text.equals("你好"),"filtered T9");
        checkSegmentation("ma");
        checkSegmentation("62");
        checkLocks(d);
        checkEdits(d);
        checkSentencePaths(d);
        checkCorrections(d);
        String crossing=Decoder.digits("womenmingtianzaigongsimenkoujian");
        for(int length:new int[]{10,11,23,24,25,24,23,11,10}){
            String keys=crossing.substring(0,length);
            String reused=signature(d.lookup(keys,"",""));
            d.clearPath();
            ensure(reused.equals(signature(d.lookup(keys,"",""))),"threshold invalidation "+length);
        }
        d.remember("huifu","恢复");
        ensure(d.lookup("huifu","","").get(0).text.equals("恢复"),"personal");
        d.forget();
        for(String sample:new String[]{"64426","xiawuliangdian","74643294942484945426543","woaini","nihaoma"}){
            d.clearPath();
            for(int i=1;i<sample.length();i++)d.lookup(sample.substring(0,i),"","");
            String incremental=d.lookup(sample,"","").toString();
            d.clearPath();
            ensure(d.lookup(sample,"","").toString().equals(incremental),"incremental chart");
        }
        ensure(!d.after("电").isEmpty(),"word association");
        Random rand=new Random(42);
        for(int i=0;i<500;i++){
            String code=Integer.toString(rand.nextInt(1000000)).replace('1','3').replace('0','4');
            for(Decoder.Word w:d.lookup(code,"",""))ensure(w.used>0&&w.used<=code.length(),"length");
        }
        String dictionary=System.getProperty("lockReadings");
        if(dictionary!=null)lockReport(d,file,dictionary);
        System.out.println("Keyboard decoder checks passed.");
    }
}
