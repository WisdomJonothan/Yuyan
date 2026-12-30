package io.github.wisdomjonothan.yuyan;

import java.util.*;

/** A reversible draft. Only the chosen span may change. Keystrokes survive
 * every preview, including when one syllable splits into two or vice versa. */
final class WordEditor {
    private final String code,filter,original;
    private final boolean nine;
    private String text;
    private String[] sounds;
    int selected=-1;

    static boolean supports(String code,Decoder.Word w) {
        if(code.isEmpty()||w==null||w.abbreviated||w.used!=code.length()||
                (w.text.length()<2&&code.length()<4))return false;
        return exact(code,w);
    }
    private static boolean exact(String code,Decoder.Word word) {
        if(word.abbreviated||word.used!=code.length())return false;
        String letters=word.spelling.replace("'","");
        return (code.equals(letters)||code.equals(Decoder.digits(letters)))
                && word.text.length()==word.spelling.length()-letters.length()+1
                && word.spelling.matches("[a-z]+('[a-z]+)*") && word.text.matches("[\\u3400-\\u9fff]+");
    }
    WordEditor(String code,String filter,Decoder.Word w) {
        this.code=code;this.filter=filter;
        nine=Character.isDigit(code.charAt(0));
        sounds=w.spelling.split("'");
        original=text=w.text;
    }
    String text(){return text;}
    boolean changed(){return !original.equals(text);}
    String sound(){return sounds[selected];}
    Decoder.Word result(){return new Decoder.Word(text,String.join("'",sounds),0,code.length(),false);}

    static final class Option {
        final String before,after,preview,spelling,reading;
        Option(String before,Decoder.Word word,String preview,String spelling){
            this.before=before;after=word.text;reading=word.spelling;
            this.preview=preview;this.spelling=spelling;
        }
        boolean single(){return before.length()==1&&after.length()==1;}
    }
    static final class Options {
        final List<Option> singles=new ArrayList<>(),phrases=new ArrayList<>();
        private final Set<String> seen=new HashSet<>();
        void add(Option o){
            if(seen.add(o.preview))(o.single()?singles:phrases).add(o);
        }
    }
    private String join(int start,int end){
        return String.join("'",Arrays.copyOfRange(sounds,start,end));
    }
    private List<Option> window(Decoder decoder,int start,int end){
        List<Option> out=new ArrayList<>();
        if(start<0||end>sounds.length)return out;
        String before=text.substring(start,end);
        String letters=join(start,end).replace("'","");
        String prefix=start==0?"":join(0,start)+"'";
        String suffix=end==sounds.length?"":"'"+join(end,sounds.length);
        // On nine keys also look up the precise spelling. Frequent words with
        // the same digits can otherwise displace all of its homophones.
        String[] queries=nine?new String[]{Decoder.digits(letters),letters}:new String[]{letters};
        for(String query:queries){
            for(Decoder.Word w:decoder.lookup(query,"",text.substring(0,start))){
                if(w.text.length()>2||before.equals(w.text)||!exact(query,w))continue;
                if(before.length()==2&&w.text.length()==2 &&
                        (before.charAt(0)==w.text.charAt(0)||before.charAt(1)==w.text.charAt(1)))continue;
                String spelling=prefix+w.spelling+suffix;
                if(!filter.isEmpty() && !spelling.equals(filter) && !spelling.startsWith(filter+"'"))continue;
                String preview=text.substring(0,start)+w.text+text.substring(end);
                out.add(new Option(before,w,preview,spelling));
            }
        }
        return out;
    }
    // Executed only on explicit editing. Interleave the two directions so
    // both neighbours and alternative word boundaries appear near the top.
    Options choices(Decoder decoder) {
        Options result=new Options();
        if(selected<0||selected>=sounds.length)return result;
        List<Option> one=window(decoder,selected,selected+1);
        List<Option> right=window(decoder,selected,selected+2);
        List<Option> left=window(decoder,selected-1,selected+1);
        for(Option o:one)if(o.single())result.add(o);
        one.removeIf(Option::single);
        for(int i=0;i<Math.max(one.size(),Math.max(left.size(),right.size()));i++){
            if(i<one.size())result.add(one.get(i));
            if(i<right.size())result.add(right.get(i));
            if(i<left.size())result.add(left.get(i));
        }
        return result;
    }
    void replace(Option choice) {
        text=choice.preview;sounds=choice.spelling.split("'");selected=-1;
    }
}