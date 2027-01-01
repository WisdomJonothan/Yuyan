package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.file.*;
import java.util.zip.*;

// Verify the first launch and recovery logic against the actual signed APK.
// No microphone, Android runtime or network required.
public final class TestVoicePack {
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("voice-test-");
        try(ZipFile apk=new ZipFile(args[0])){
            VoiceFiles.Source assets=name->{
                ZipEntry e=apk.getEntry("assets/"+name);
                if(e==null)throw new FileNotFoundException(name);
                return apk.getInputStream(e);
            };
            VoiceText.load(assets.open("readings.tsv"));
            String[] cases={"通知 小明 小事 黄晓明 的 小","把三点改成四点","给三体家书名号","去掉末尾句号","结尾改成问号"};
            if(args.length>1)cases=Files.readAllLines(Paths.get(args[1])).toArray(new String[0]);
            check("通知晓明",VoiceText.dictate(cases[0]));
            check("四点开会",VoiceText.edit("三点开会",cases[1]));
            check("今天读《三体》。",VoiceText.edit("今天读三体。",cases[2]));
            check("今天读三体",VoiceText.edit("今天读三体。",cases[3]));
            check("今天读三体？",VoiceText.edit("今天读三体。",cases[4]));
            File model=VoiceFiles.prepare(root.toFile(),assets);
            Path corrupt=model.toPath().resolve("conf/model.conf");
            Files.write(corrupt,new byte[]{1});
            VoiceFiles.prepare(root.toFile(),assets);
            VoiceFiles.prepare(root.toFile(),name->{
                if(!name.equals("speech.lst"))throw new AssertionError("Unnecessary copy "+name);
                return assets.open(name);
            });
            System.out.println("Verified model assets, repair, reuse, readings and speech edits");
        }finally{
            Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
                @Override public FileVisitResult visitFile(Path p,java.nio.file.attribute.BasicFileAttributes a)throws IOException{
                    Files.delete(p);return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path p,IOException e)throws IOException{
                    Files.delete(p);return FileVisitResult.CONTINUE;
                }
            });
        }
    }
    private static void check(String expected,String real){
        if(!expected.equals(real))throw new AssertionError(expected+" != "+real);
    }
}
