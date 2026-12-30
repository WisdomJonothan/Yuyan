package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;

/** Logical Android actions, not touch latency. Uses the same word editor as
 * the keyboard. All targets are supplied by the task, not a user's history. */
public final class UserEffort {
    private static ByteBuffer map(String file)throws IOException {
        try(FileChannel c=FileChannel.open(Paths.get(file))){
            return c.map(FileChannel.MapMode.READ_ONLY,0,c.size());
        }
    }
    private static int rank(List<Decoder.Word> words,String goal,int n) {
        for(int i=0;i<words.size();i++)
            if(words.get(i).used==n && words.get(i).text.equals(goal))return i+1;
        return Integer.MAX_VALUE;
    }
    private static String key(boolean nine,String s){return nine?Decoder.digits(s):s;}
    private static void terms(Decoder d,TermLexicon packs,boolean nine,String file)throws IOException {
        int n=0,first=0,initial=0,full=0,ordinary=0,picked=0,restored=0,withTerms=0,fullTop=0;
        int longKeys=0,shortKeys=0;
        for(String line:Files.readAllLines(Paths.get(file))){
            String[] row=line.split("\t");
            int mask=row[0].equals("tech")?1:row[0].equals("office")?2:4;
            String goal=row[2],letters=key(nine,row[1].replace("'",""));
            StringBuilder initials=new StringBuilder();
            for(String part:row[1].split("'"))initials.append(part.charAt(0));
            String code=key(nine,initials.toString());
            longKeys+=letters.length();shortKeys+=code.length();n++;
            if(rank(d.lookup(letters,"",""),goal,letters.length())<=5)ordinary++;
            if(rank(d.lookup(code,"",""),goal,code.length())<=5)initial++;
            int f=rank(packs.lookup(d,letters,"","",mask),goal,letters.length());
            if(f<=5)full++;
            if(f==1)fullTop++;
            List<Decoder.Word> choices=packs.lookup(d,code,"","",mask);
            int pos=rank(choices,goal,code.length());
            if(pos==1)first++;
            if(pos>5)continue;
            withTerms++;
            // Isolate each trial. Overlapping codes cannot simultaneously
            // have different defaults. The setting is opt-in on the device.
            PersonalWords learned=new PersonalWords();
            if(learned.learn(code,choices.get(pos-1)))picked++;
            PersonalWords next=new PersonalWords();
            next.load(learned.save());
            List<Decoder.Word> reload=packs.lookup(d,code,"","",mask);
            next.promote(code,reload);
            if(rank(reload,goal,code.length())==1)restored++;
            next.clear();
            if(!next.save().isEmpty())throw new AssertionError("clear");
        }
        System.out.printf("%s %d n=%d fullKeys=%d shortKeys=%d full5=%d->%d full1=%d short5=%d->%d short1=%d afterReload=%d stored=%d%n",
                file,nine?9:26,n,longKeys,shortKeys,ordinary,full,fullTop,initial,withTerms,first,restored,picked);
    }
    private static void sentences(Decoder d,boolean nine,String file)throws IOException {
        int n=0,first=0,top5=0,one=0,two=0;
        for(String line:Files.readAllLines(Paths.get(file))){
            if(line.isEmpty()||line.startsWith("#"))continue;
            String[] pair=line.split("\t");
            String code=key(nine,pair[0].replace("'","")),goal=pair[1];
            List<Decoder.Word> choices=d.lookup(code,"","");
            n++;
            int position=rank(choices,goal,code.length());
            if(position==1)first++;
            if(position<=5){top5++;continue;}
            if(choices.isEmpty())continue;
            Decoder.Word head=choices.get(0);
            if(goal.length()!=head.text.length() || !WordEditor.supports(code,head))continue;
            WordEditor editor=new WordEditor(code,"",head);
            int differences=0;
            for(int i=0;i<goal.length();i++){
                if(head.text.charAt(i)==goal.charAt(i))continue;
                if(++differences>2)break;
                editor.selected=i;
                List<Decoder.Word> options=editor.choices(d);
                boolean found=false;
                for(int j=0;j<Math.min(6,options.size());j++)
                    if(options.get(j).text.charAt(0)==goal.charAt(i)){
                        editor.replace(options.get(j));found=true;break;
                    }
                if(!found)break;
            }
            if(editor.result().text.equals(goal)){
                if(differences==1)one++;
                if(differences==2)two++;
            }
        }
        System.out.printf("%s %d n=%d top1=%d top5=%d extraOne=%d extraTwo=%d%n",
                file,nine?9:26,n,first,top5,one,two);
    }
    public static void main(String[] args)throws Exception{
        Decoder d=new Decoder(map("out/mobile/pinyin.yym"),map("out/data/joins.bin"),
                new FileInputStream("out/mobile/syllables.txt"),new FileInputStream("out/mobile/follow.tsv"));
        d.loadContext(new FileInputStream("data/qwen-context.tsv"));
        d.loadLanguage(map("data/pairs.bin"));d.loadTriples(map("data/triples.bin"));
        TermLexicon packs=new TermLexicon(new FileInputStream("data/terms.tsv"));
        for(boolean nine:new boolean[]{true,false}){
            terms(d,packs,nine,"data/terms.tsv");
            terms(d,packs,nine,"tests/work-terms.tsv");
            for(String file:args)sentences(d,nine,file);
        }
    }
}
