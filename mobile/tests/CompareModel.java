import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.util.List;
import io.github.wisdomjonothan.yuyan.Decoder;

/** Offline comparison of context features, without any re-training or tuning.
 * Run on one complete input at a time. Cross-check the totals with the
 * per-keystroke TestDecoder replay before interpreting the result. */
public final class CompareModel {
    static ByteBuffer map(String f) throws IOException {
        try(FileChannel c=FileChannel.open(Paths.get(f))){
            return c.map(FileChannel.MapMode.READ_ONLY,0,c.size());
        }
    }
    static int edits(String a,String b){
        int[] d=new int[b.length()+1];
        for(int j=0;j<d.length;j++)d[j]=j;
        for(int i=0;i<a.length();i++){
            int p=d[0];d[0]++;
            for(int j=1;j<d.length;j++){
                int x=d[j];
                d[j]=Math.min(Math.min(d[j-1],x)+1,p+(a.charAt(i)==b.charAt(j-1)?0:1));p=x;
            }
        }
        return d[b.length()];
    }
    public static void main(String[] args)throws Exception{
        String root="out/mobile/";
        List<String> rows=Files.readAllLines(Paths.get(args[0]));
        ByteBuffer words=map(root+"pinyin.yym"),joins=map("out/data/joins.bin");
        System.out.println("mode,layout,tasks,first,five,edits");
        for(String variant:new String[]{"noTables","noQwen","noTriples","noSentence","noAssociation","full"}){
            Decoder d=new Decoder(words,joins,new FileInputStream(root+"syllables.txt"),new FileInputStream(root+"follow.tsv"));
            if(!variant.equals("noQwen"))d.loadContext(new FileInputStream("data/qwen-context.tsv"));
            if(!variant.equals("noTables")){
                d.loadLanguage(map("data/pairs.bin"));
                if(!variant.equals("noTriples"))d.loadTriples(map("data/triples.bin"));
                if(!variant.equals("noSentence")&&Files.exists(Paths.get("data/sentence.bin"))){
                    Decoder.class.getMethod("loadSentence",ByteBuffer.class).invoke(d,map("data/sentence.bin"));
                    if(!variant.equals("noAssociation"))
                        Decoder.class.getMethod("loadAssociations",ByteBuffer.class).invoke(d,map("data/association.bin"));
                    if(!variant.equals("noGap")&&Files.isRegularFile(Paths.get("data/gap.bin")))
                        Decoder.class.getMethod("loadGap",ByteBuffer.class).invoke(d,map("data/gap.bin"));
                    if(!variant.equals("noUsage")&&Files.isRegularFile(Paths.get("data/usage.bin")))
                        Decoder.class.getMethod("loadUsage",ByteBuffer.class).invoke(d,map("data/usage.bin"));
                }
            }
            for(boolean nine:new boolean[]{true,false}){
                int count=0,top=0,five=0,err=0;
                for(String line:rows){
                    if(line.isEmpty()||line.startsWith("#"))continue;
                    String[] cols=line.split("\t");
                    String keys=cols[0].replace("'","");
                    if(nine)keys=Decoder.digits(keys);
                    List<Decoder.Word> items=d.lookup(keys,"","");
                    count++;
                    err+=edits(items.isEmpty()?"":items.get(0).text,cols[1]);
                    for(int j=0;j<Math.min(5,items.size());j++){
                        Decoder.Word w=items.get(j);
                        if(w.text.equals(cols[1])&&w.used==keys.length()){
                            if(j==0)top++;
                            five++;
                            break;
                        }
                    }
                }
                System.out.println(variant+","+(nine?9:26)+","+count+","+top+","+five+","+err);
            }
        }
    }
}
