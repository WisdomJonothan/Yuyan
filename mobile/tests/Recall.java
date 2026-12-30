import io.github.wisdomjonothan.yuyan.Decoder;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Replay identical inputs on either version. Only a selectable, whole
 * sentence is a hit. The decoder never receives the reference text. */
public final class Recall {
    public static void main(String[] files) throws Exception {
        String root="out/mobile/", tables=System.getProperty("tables","data/")+"/";
        Decoder d=new Decoder(CompareModel.map(root+"pinyin.yym"),CompareModel.map("out/data/joins.bin"),
            new FileInputStream(root+"syllables.txt"),new FileInputStream(root+"follow.tsv"));
        d.loadContext(new FileInputStream("data/qwen-context.tsv"));
        d.loadLanguage(CompareModel.map(tables+"pairs.bin"));
        d.loadTriples(CompareModel.map(tables+"triples.bin"));
        // The same test harness can also be compiled against v0.1.5.
        String path=System.getProperty("model",tables+"sentence.bin");
        if(!Boolean.getBoolean("noSentence")&&Files.isRegularFile(Paths.get(path))){
            Decoder.class.getMethod("loadSentence",java.nio.ByteBuffer.class).invoke(d,CompareModel.map(path));
            if(!Boolean.getBoolean("noAssociation"))
                Decoder.class.getMethod("loadAssociations",java.nio.ByteBuffer.class).invoke(d,CompareModel.map(tables+"association.bin"));
            String gap=System.getProperty("gap",tables+"gap.bin");
            if(!Boolean.getBoolean("noGap")&&Files.isRegularFile(Paths.get(gap)))
                Decoder.class.getMethod("loadGap",java.nio.ByteBuffer.class).invoke(d,CompareModel.map(gap));
            if(!Boolean.getBoolean("noUsage")&&Files.isRegularFile(Paths.get(tables+"usage.bin")))
                Decoder.class.getMethod("loadUsage",java.nio.ByteBuffer.class).invoke(d,CompareModel.map(tables+"usage.bin"));
        }
        for(String file:files)for(String layout:System.getProperty("layouts","9,26").split(",")){
            int count=0,one=0,five=0,twenty=0,any=0,edits=0,letters=0,keystrokes=0;
            List<Long> times=new ArrayList<>();
            for(String row:Files.readAllLines(Paths.get(file))){
                if(row.isEmpty()||row.startsWith("#"))continue;
                String[] cols=row.split("\t");
                String code=cols[0].replace("'","");
                if(layout.equals("9"))code=Decoder.digits(code);
                List<Decoder.Word> list=null;
                d.clearPath();
                for(int i=Boolean.getBoolean("keys")?1:code.length();i<=code.length();i++){
                    String prefix=code.substring(0,i);
                    long t=System.nanoTime();
                    list=d.lookup(prefix,"","");
                    times.add(System.nanoTime()-t);
                }
                int rank=0;
                for(int i=0;i<list.size();i++){
                    Decoder.Word w=list.get(i);
                    if(w.used==code.length()&&cols[1].equals(w.text)){rank=i+1;break;}
                }
                String first=list.isEmpty()?"":list.get(0).text;
                int distance=CompareModel.edits(first,cols[1]);
                if(Boolean.getBoolean("rows"))
                    System.out.println("row\t"+file+"\t"+layout+"\t"+count+"\t"+rank+"\t"+distance+"\t"+first);
                count++;
                if(rank==1)one++;
                if(rank>0&&rank<=5)five++;
                if(rank>0&&rank<=20)twenty++;
                if(rank>0)any++;
                edits+=distance;
                letters+=cols[1].length();
                keystrokes+=code.length();
            }
            Collections.sort(times);
            System.out.printf(Locale.ROOT,"%s %s N=%d first=%d top5=%d top20=%d all=%d absent=%d edits=%d/%d keys=%d calls=%d p50/p95=%.2f/%.2fms%n",
                file,layout,count,one,five,twenty,any,count-any,edits,letters,keystrokes,times.size(),
                times.get(times.size()/2)/1e6,times.get(times.size()*95/100)/1e6);
        }
    }
}
