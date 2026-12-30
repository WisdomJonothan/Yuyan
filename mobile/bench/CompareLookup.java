import io.github.wisdomjonothan.yuyan.Decoder;
import com.sun.management.ThreadMXBean;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/**
 * Compare two desktop Java builds of the mobile decoder on identical data.
 * Compile the older Decoder and SentenceModel with "package before;" in a
 * separate scratch directory. No production sources or assets are rewritten.
 * After each keystroke check all candidates, not just the winning sentence.
 * Do not print any input, candidate or reference text on a mismatch.
 */
public final class CompareLookup {
    private static final String MOBILE="out/mobile/";
    private static final ThreadMXBean MX=ManagementFactory.getPlatformMXBean(ThreadMXBean.class);

    private static ByteBuffer map(String path) throws IOException {
        try(FileChannel file=FileChannel.open(Paths.get(path))) {
            return file.map(FileChannel.MapMode.READ_ONLY,0,file.size());
        }
    }
    private static FileInputStream open(String file) throws IOException {
        return new FileInputStream(MOBILE+file);
    }

    private final before.Decoder old=new before.Decoder(map(MOBILE+"pinyin.yym"),map("out/data/joins.bin"),
            open("syllables.txt"),open("follow.tsv"));
    private final Decoder current=new Decoder(map(MOBILE+"pinyin.yym"),map("out/data/joins.bin"),
            open("syllables.txt"),open("follow.tsv"));

    private CompareLookup() throws IOException {
        old.loadContext(new FileInputStream("data/qwen-context.tsv"));
        current.loadContext(new FileInputStream("data/qwen-context.tsv"));
        old.loadLanguage(map("data/pairs.bin")); current.loadLanguage(map("data/pairs.bin"));
        old.loadTriples(map("data/triples.bin")); current.loadTriples(map("data/triples.bin"));
        old.loadSentence(map("data/sentence.bin")); current.loadSentence(map("data/sentence.bin"));
        old.loadAssociations(map("data/association.bin")); current.loadAssociations(map("data/association.bin"));
        old.loadGap(map("data/gap.bin")); current.loadGap(map("data/gap.bin"));
        old.loadUsage(map("data/usage.bin")); current.loadUsage(map("data/usage.bin"));
    }

    private static long allocated() {
        return MX!=null && MX.isThreadAllocatedMemorySupported() && MX.isThreadAllocatedMemoryEnabled()
            ? MX.getThreadAllocatedBytes(Thread.currentThread().getId()) : -1;
    }
    private static final class Stats {
        final List<Long> times=new ArrayList<>();
        long total,bytes;
        void add(long elapsed,long startBytes){
            long endBytes=allocated();
            total+=elapsed;
            bytes+=startBytes<0 ? -1 : endBytes-startBytes;
            times.add(elapsed);
        }
        void report(String name){
            Collections.sort(times);
            int n=times.size();
            System.out.printf(Locale.ROOT,"%s keys=%d p50=%.4fms p95=%.4fms total=%.1fms bytes/key=%d%n",
                name,n,times.get(n/2)/1e6,times.get(n*95/100)/1e6,total/1e6,bytes/n);
        }
    }

    private List<before.Decoder.Word> a;
    private List<Decoder.Word> b;
    private void run(String prefix,boolean baseline,Stats stats) {
        long startBytes=allocated(),start=System.nanoTime();
        if(baseline)a=old.lookup(prefix,"","");
        else b=current.lookup(prefix,"","");
        stats.add(System.nanoTime()-start,startBytes);
    }
    private void compare(String file,boolean nine) throws IOException {
        Stats prev=new Stats(),now=new Stats();
        int count=0;
        for(String row:Files.readAllLines(Paths.get(file))){
            if(row.isEmpty()||row.charAt(0)=='#')continue;
            String keys=row.split("\t",2)[0].replace("'","");
            if(nine)keys=Decoder.digits(keys);
            old.clearPath(); current.clearPath();
            // Alternate order by sentence. Only lookup itself is timed.
            boolean first=(count++ & 1)==1;
            for(int i=1;i<=keys.length();i++){
                String prefix=keys.substring(0,i);
                run(prefix,first,first?prev:now);
                run(prefix,!first,first?now:prev);
                if(a.size()!=b.size())throw new AssertionError("candidate count at row "+count+" key "+i);
                for(int j=0;j<a.size();j++){
                    before.Decoder.Word x=a.get(j);
                    Decoder.Word y=b.get(j);
                    if(x.used!=y.used || !x.text.equals(y.text) || !x.spelling.equals(y.spelling))
                        throw new AssertionError("candidate mismatch at row "+count+" key "+i+" rank "+(j+1));
                }
            }
        }
        if(prev.times.isEmpty())throw new AssertionError("Empty sample");
        System.out.println(file+" layout="+(nine?9:26)+" sentences="+count+" all candidates identical");
        prev.report("before");now.report("after");
    }
    public static void main(String[] files) throws IOException {
        if(files.length==0)throw new IllegalArgumentException("Pass at least one sample TSV");
        CompareLookup test=new CompareLookup();
        for(String file:files){
            test.compare(file,true);
            test.compare(file,false);
        }
    }
}
