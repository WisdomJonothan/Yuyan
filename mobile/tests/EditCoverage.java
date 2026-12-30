package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Upper bound with a known target and ONE manual replacement. Tests the
 * actual option lists of either 0.1.4 or 0.1.5. No personalisation, typing
 * errors, custom packs, phonetic previews or repeated repairs are simulated.
 * Run in the repo root. Args: out/mobile out/data/joins.bin sample.tsv
 */
public final class EditCoverage {
    private static ByteBuffer map(String file)throws IOException{
        try(FileChannel c=FileChannel.open(Paths.get(file))){
            return c.map(FileChannel.MapMode.READ_ONLY,0,c.size());
        }
    }
    // Only the shape of the editor result changed across the two versions.
    // Keep this adapter in the test so a historical checkout needs no edits.
    private static final class Adapter {
        final boolean old;
        final Field singles,phrases,preview;
        Adapter()throws Exception{
            Class<?> result=WordEditor.class.getDeclaredMethod("choices",Decoder.class).getReturnType();
            old=List.class.isAssignableFrom(result);
            singles=old?null:result.getDeclaredField("singles");
            phrases=old?null:result.getDeclaredField("phrases");
            preview=old?null:Class.forName(WordEditor.class.getName()+"$Option").getDeclaredField("preview");
        }
        boolean available(WordEditor draft,Decoder model,String target)throws Exception{
            Object options=draft.choices(model);
            if(old){
                for(Object item:(List<?>)options){
                    Decoder.Word w=(Decoder.Word)item;
                    int at=draft.selected;
                    String text=draft.text();
                    if(target.equals(text.substring(0,at)+w.text+text.substring(at+1)))return true;
                }
            }else{
                for(Object item:(List<?>)singles.get(options))if(target.equals(preview.get(item)))return true;
                List<?> words=(List<?>)phrases.get(options);
                for(int i=0;i<Math.min(24,words.size());i++)if(target.equals(preview.get(words.get(i))))return true;
            }
            return false;
        }
        // A one- or two-character replacement must leave all other positions
        // unchanged. Skip impossible windows before asking the actual editor.
        boolean fits(String text,int index,String target){
            for(int n=1;n<=(old?1:2);n++){
                int after=target.length()-text.length()+n;
                if(after<1||after>(old?1:2))continue;
                for(int start=Math.max(0,index-n+1);start<=index && start+n<=text.length();start++){
                    if(target.regionMatches(0,text,0,start) &&
                       target.regionMatches(start+after,text,start+n,text.length()-start-n))return true;
                }
            }
            return false;
        }
        int recover(Decoder model,String code,List<Decoder.Word> ranked,String target)throws Exception{
            if(ranked.isEmpty())return 0;
            boolean rows=!old && ranked.size()>=6 && ranked.get(0).text.length()>=5;
            int count=rows?Math.min(20,ranked.size()):1;
            for(int i=0;i<count;i++){
                Decoder.Word w=ranked.get(i);
                if(!WordEditor.supports(code,w))continue;
                WordEditor draft=new WordEditor(code,"",w);
                for(int j=0;j<w.text.length();j++){
                    if(!fits(w.text,j,target))continue;
                    draft.selected=j;
                    if(available(draft,model,target))return i+1;
                }
            }
            return 0;
        }
    }
    private static final class Counter {
        int miss,from1,from5,from20;
        void tally(int draftRank){
            miss++;
            if(draftRank==0)return;
            if(draftRank==1)from1++;
            if(draftRank<=5)from5++;
            from20++;
        }
        public String toString(){
            return "missing="+miss+" from1="+from1+" from5="+from5+" from20="+from20;
        }
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=3)throw new IllegalArgumentException("out/mobile out/data/joins.bin sample.tsv");
        String folder=args[0]+"/";
        Decoder model=new Decoder(map(folder+"pinyin.yym"),map(args[1]),
                new FileInputStream(folder+"syllables.txt"),new FileInputStream(folder+"follow.tsv"));
        model.loadContext(new FileInputStream("data/qwen-context.tsv"));
        model.loadLanguage(map("data/pairs.bin"));model.loadTriples(map("data/triples.bin"));
        if(Files.isRegularFile(Paths.get("data/sentence.bin"))){
            Decoder.class.getMethod("loadSentence",ByteBuffer.class).invoke(model,map("data/sentence.bin"));
            Decoder.class.getMethod("loadAssociations",ByteBuffer.class).invoke(model,map("data/association.bin"));
            if(Files.isRegularFile(Paths.get("data/gap.bin")))
                Decoder.class.getMethod("loadGap",ByteBuffer.class).invoke(model,map("data/gap.bin"));
            if(Files.isRegularFile(Paths.get("data/usage.bin")))
                Decoder.class.getMethod("loadUsage",ByteBuffer.class).invoke(model,map("data/usage.bin"));
        }
        List<String> lines=Files.readAllLines(Paths.get(args[2]),StandardCharsets.UTF_8);
        Adapter adapter=new Adapter();
        for(boolean nine:new boolean[]{false,true}){
            int n=0,top=0,five=0;
            Counter first20=new Counter(),entire=new Counter();
            for(String line:lines){
                if(line.isEmpty()||line.startsWith("#"))continue;
                String[] parts=line.split("\t");
                String letters=parts[0].replace("'","");
                if(parts.length<2||!letters.matches("[a-z]+")||parts[1].isEmpty())
                    throw new IOException("Invalid row "+(n+1));
                String code=nine?Decoder.digits(letters):letters,target=parts[1];
                List<Decoder.Word> words=model.lookup(code,"","");
                int rank=0;n++;
                for(int i=0;i<words.size();i++){
                    Decoder.Word w=words.get(i);
                    if(w.used==code.length()&&w.text.equals(target)){rank=i+1;break;}
                }
                if(rank==1)top++;
                if(rank>0&&rank<=5)five++;
                if(rank>0&&rank<=20)continue;
                int from=adapter.recover(model,code,words,target);
                first20.tally(from);
                if(rank==0)entire.tally(from);
            }
            System.out.printf(Locale.ROOT,"editor=%s layout=%d n=%d top1=%d top5=%d top20=%d all=%d%n",
                    adapter.old?"0.1.4":"current",nine?9:26,n,top,five,n-first20.miss,n-entire.miss);
            System.out.println("outside20 "+first20);
            System.out.println("outsideList "+entire);
        }
    }
}
