package io.github.wisdomjonothan.yuyan;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

/** Same two-column UTF-8 format and size limits as the Windows phrase editor. */
final class PhraseBook {
    static final int MAX_COUNT=500, MAX_BYTES=512*1024;
    private static final Pattern CODE=Pattern.compile("[a-z]{2,24}");
    private static final Pattern INVALID=Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]");
    final LinkedHashMap<String,String> entries=new LinkedHashMap<>();

    static PhraseBook parse(String source,char delimiter) throws IOException {
        PhraseBook book=new PhraseBook();
        int line=0;
        if(source.length()>MAX_BYTES)throw new IOException("文件太大，最多 512 KB");
        if(source.startsWith("\uFEFF"))source=source.substring(1);
        for(String row:source.split("\\r?\\n")){
            line++;
            if(row.isEmpty() || (delimiter=='\t' && row.startsWith("#")))continue;
            int split=row.indexOf(delimiter);
            if(split<0 || !CODE.matcher(row.substring(0,split)).matches())
                throw new IOException("第 "+line+" 行需要 2–24 个小写字母和分隔符");
            String code=row.substring(0,split), value=row.substring(split+1);
            if(value.length()>100 || value.trim().isEmpty() || INVALID.matcher(value).find())
                throw new IOException("第 "+line+" 行的短语须为 1–100 个字符，不能含控制符");
            if(book.entries.put(code,value)!=null)throw new IOException("第 "+line+" 行编码重复，请保留一条");
            if(book.entries.size()>MAX_COUNT)throw new IOException("最多保存 500 条");
        }
        return book;
    }
    static PhraseBook read(InputStream in)throws IOException {
        if(in==null)throw new IOException("无法打开所选文件");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] buf=new byte[4096];int size;
        while((size=in.read(buf))!=-1){
            if(size+bytes.size()>MAX_BYTES)throw new IOException("文件太大，最多 512 KB");
            bytes.write(buf,0,size);
        }
        try{
            return parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString(),'\t');
        }catch(java.nio.charset.CharacterCodingException e){throw new IOException("请先将文件转换为 UTF-8");}
    }
    String format(char delimiter){
        StringBuilder s=new StringBuilder();
        for(Map.Entry<String,String> row:entries.entrySet()){
            if(s.length()>0)s.append('\n');
            s.append(row.getKey()).append(delimiter).append(row.getValue());
        }
        return s.toString();
    }
    void write(OutputStream out)throws IOException{
        if(out==null)throw new IOException("无法创建文件");
        out.write(("\uFEFF"+format('\t')+"\r\n").getBytes(StandardCharsets.UTF_8));
    }
    int conflicts(PhraseBook other){
        int count=0;
        for(String key:other.entries.keySet())
            if(entries.containsKey(key) && !entries.get(key).equals(other.entries.get(key)))count++;
        return count;
    }
    PhraseBook merge(PhraseBook other,boolean overwrite)throws IOException{
        PhraseBook result=new PhraseBook();
        result.entries.putAll(entries);
        for(Map.Entry<String,String> e:other.entries.entrySet())
            if(overwrite || !entries.containsKey(e.getKey()))result.entries.put(e.getKey(),e.getValue());
        if(result.entries.size()>MAX_COUNT)throw new IOException("合并超过 500 条，请先精简短语");
        return result;
    }
}
