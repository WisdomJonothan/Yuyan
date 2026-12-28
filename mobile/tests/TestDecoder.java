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
    public static void main(String[] args)throws Exception{
        String folder=args[0]+"/";
        Decoder d=new Decoder(map(folder+"pinyin.yym"),map(args[1]),
            new FileInputStream(folder+"syllables.txt"),new FileInputStream(folder+"follow.tsv"));
        String file=args.length>=3?args[2]:"tests/typing.tsv";
        if(!Boolean.getBoolean("baseline"))d.loadContext(new FileInputStream("data/qwen-context.tsv"));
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
        System.out.println("Keyboard decoder checks passed.");
    }
}
