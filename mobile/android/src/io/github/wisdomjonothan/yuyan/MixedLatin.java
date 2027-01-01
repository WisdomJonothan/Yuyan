package io.github.wisdomjonothan.yuyan;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Case-preserving Latin words in a 26-key Chinese composition. */
final class MixedLatin {
    private MixedLatin(){}
    private static final Map<String,String> words=new LinkedHashMap<>();
    static {
        String names="GitHub GitLab Git WiFi Bluetooth USB HDMI VPN GPS NFC CPU GPU SSD RAM SIM "
                +"PDF PPT PPTX DOC DOCX XLS XLSX TXT ZIP CSV JPG JPEG PNG GIF SVG "
                +"Word Excel PowerPoint Office Outlook Teams Zoom Windows Android iOS iPhone iPad MacBook macOS "
                +"Apple Google Chrome Safari Edge Firefox Gmail YouTube WeChat QQ TikTok Weibo "
                +"ChatGPT OpenAI DeepSeek Qwen Gemini Claude AI API HTML CSS Java JavaScript "
                +"Python Linux SQL JSON XML URL HTTP HTTPS VSCode Docker SDK APK App Web OK VIP ID "
                +"NBA KTV BGM PS PC IP IT UI UX";
        for(String name:names.split(" "))words.put(name.toLowerCase(Locale.ROOT),name);
    }
    // Resolve fragments before the ordinary lookup, which must own the final
    // decoder chart. Don't guess with initials or consume a partial spelling.
    private static String han(Decoder model,String spelling){
        if(spelling.isEmpty())return "";
        if(spelling.length()<2)return null;
        for(Decoder.Word w:model.lookup(spelling,"","")){
            if(!w.abbreviated && w.used==spelling.length() && spelling.equals(w.spelling.replace("'","")))
                return w.text;
        }
        return null;
    }
    static String suggest(Decoder model,String code){
        if(code.length()<2 || code.indexOf('\'')>=0)return null;
        String exact=words.get(code);
        if(exact!=null)return exact;
        if(code.length()<5)return null;
        int at=-1,length=0;
        String word=null;
        for(Map.Entry<String,String> entry:words.entrySet()){
            String key=entry.getKey();
            // Short forms like AI are also ordinary syllables in pinyin.
            if(key.length()<=Math.max(length,2))continue;
            int start=code.indexOf(key);
            if(start<0)continue;
            at=start;length=key.length();word=entry.getValue();
        }
        if(word==null)return null;
        String before=han(model,code.substring(0,at));
        if(before==null)return null;
        String after=han(model,code.substring(at+length));
        return after==null?null:before+word+after;
    }
}
