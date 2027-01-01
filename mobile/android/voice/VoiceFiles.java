package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.*;
import java.util.Locale;

// Vosk opens regular files. Materialize only the signed APK's own model assets.
final class VoiceFiles {
    interface Source {InputStream open(String name)throws IOException;}
    static File prepare(File root,Source source)throws IOException{
        File folder=new File(root,"speech-cn-0.22");
        try(BufferedReader list=new BufferedReader(new InputStreamReader(source.open("speech.lst"),"UTF-8"))){
            String row;
            int count=0;
            while((row=list.readLine())!=null){
                if(!row.matches("[0-9a-f]{64} [a-zA-Z0-9_./-]+")||row.contains("..")||row.charAt(65)=='/')
                    throw new IOException("Invalid asset manifest");
                String name=row.substring(65),digest=row.substring(0,64);
                File file=new File(folder,name);
                if(!file.isFile()||!hash(file).equals(digest)){
                    File parent=file.getParentFile();
                    if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("No storage");
                    File temp=new File(parent,file.getName()+".tmp");
                    try(InputStream in=source.open("speech/"+name)){
                        Files.copy(in,temp.toPath(),StandardCopyOption.REPLACE_EXISTING);
                        if(!hash(temp).equals(digest))throw new IOException("Model verification failed");
                        Files.move(temp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING);
                    }finally{temp.delete();}
                }
                count++;
            }
            if(count!=14)throw new IOException("Incomplete model");
        }
        return folder;
    }
    private static String hash(File file)throws IOException{
        MessageDigest md;
        try{md=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
        try(InputStream in=new FileInputStream(file)){
            byte[] data=new byte[65536];
            for(int n;(n=in.read(data))!=-1;)md.update(data,0,n);
        }
        StringBuilder out=new StringBuilder();
        for(byte b:md.digest())out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
}
