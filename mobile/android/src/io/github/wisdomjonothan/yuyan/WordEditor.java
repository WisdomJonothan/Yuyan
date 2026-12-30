package io.github.wisdomjonothan.yuyan;

import java.util.*;

/** A reversible draft. Replacement never changes the keys or commits a prefix. */
final class WordEditor {
    private final String code;
    private final String[] sounds;
    private final boolean nine;
    private final int locked;
    private final StringBuilder text;
    private final String original;
    int selected=-1;

    static boolean supports(String code,Decoder.Word w) {
        if(code.isEmpty()||w==null||w.abbreviated||w.used!=code.length()||w.text.length()<2)return false;
        String letters=w.spelling.replace("'","");
        return (code.equals(letters)||code.equals(Decoder.digits(letters)))
                && w.text.length()==w.spelling.length()-letters.length()+1
                && w.spelling.matches("[a-z]+('[a-z]+)+") && w.text.matches("[\\u3400-\\u9fff]+");
    }
    WordEditor(String code,String filter,Decoder.Word w) {
        this.code=code;
        nine=Character.isDigit(code.charAt(0));
        locked=filter.isEmpty()?0:filter.split("'").length;
        sounds=w.spelling.split("'");
        original=w.text;
        text=new StringBuilder(original);
    }
    String text(){return text.toString();}
    boolean changed(){return !original.contentEquals(text);}
    String sound(){return sounds[selected];}
    List<Decoder.Word> choices(Decoder decoder) {
        String py=sound();
        String key=nine?Decoder.digits(py):py;
        List<Decoder.Word> choices=new ArrayList<>();
        for(Decoder.Word w:decoder.lookup(key,nine&&selected<locked?py:"","")){
            if(w.used==key.length()&&!w.abbreviated&&w.text.length()==1 && w.spelling.indexOf('\'')<0)
                choices.add(w);
        }
        return choices;
    }
    void replace(Decoder.Word w) {
        if(selected<0||w.text.length()!=1||w.abbreviated)return;
        if(!w.spelling.equals(sound())&&(!nine||selected<locked||
                !Decoder.digits(w.spelling).equals(Decoder.digits(sound()))))return;
        text.setCharAt(selected,w.text.charAt(0));
        sounds[selected]=w.spelling;
        selected=-1;
    }
    Decoder.Word result(){return new Decoder.Word(text(),String.join("'",sounds),0,code.length(),false);}
}