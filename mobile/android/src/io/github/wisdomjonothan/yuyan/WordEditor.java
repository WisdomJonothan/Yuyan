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
        final int start;
        final String before,after,preview,spelling,reading,oldSound;
        Option(int start,String oldSound,String before,Decoder.Word word,String preview,String spelling){
            this.start=start;this.oldSound=oldSound;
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
                out.add(new Option(start,join(start,end),before,w,preview,spelling));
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
    private BitSet touched=new BitSet();
    private final Deque<Snapshot> undo=new ArrayDeque<>();
    private Option last;
    int anchor=-1,limit=-1;
    boolean naming;
    private static final class Snapshot {
        final String text;
        final String[] sounds;
        final BitSet touched;
        final Option last;
        Snapshot(WordEditor draft) {
            text=draft.text;sounds=draft.sounds;touched=draft.touched;last=draft.last;
        }
    }
    private void save(){
        if(undo.size()==48)undo.removeLast();
        undo.push(new Snapshot(this));selected=-1;stopNaming();
    }
    void undo(){
        if(undo.isEmpty())return;
        Snapshot old=undo.pop();
        text=old.text;sounds=old.sounds;touched=old.touched;last=old.last;
        selected=-1;stopNaming();
    }
    String original(){return original;}
    void stopNaming(){naming=false;anchor=limit=-1;}
    void startNaming(){naming=true;anchor=limit=-1;selected=-1;}
    void mark(int index){
        if(anchor<0||limit>=0){anchor=index;limit=-1;return;}
        if(index==anchor || Math.abs(index-anchor)>=6){anchor=index;return;}
        limit=Math.max(anchor,index);anchor=Math.min(anchor,index);
    }
    Decoder.Word word(){
        if(!naming||anchor<0||limit<=anchor)return null;
        String py=join(anchor,limit+1);
        return new Decoder.Word(text.substring(anchor,limit+1),py,0,py.replace("'","").length(),false);
    }
    static final class Link {
        final String text;
        final String[] sounds;
        final BitSet touched;
        final int count;
        final boolean repeat;
        Link(String value,String[] py,BitSet positions,int changes,boolean repeated){
            text=value;sounds=py;touched=positions;count=changes;repeat=repeated;
        }
    }
    private boolean allowed(String[] value){
        if(filter.isEmpty())return true;
        String reading=String.join("'",value);
        return filter.equals(reading)||reading.startsWith(filter+"'");
    }
    /** Combine edits only when every boundary is known. Subsequent automatic
     * suggestions cannot overwrite a character the user already touched. */
    List<Link> links(List<Decoder.Word> ranked){
        List<Link> proposals=new ArrayList<>();
        if(!changed())return proposals;
        if(last!=null && last.before.length()==last.after.length()){
            StringBuilder value=new StringBuilder(text);
            String[] py=sounds.clone(),next=last.reading.split("'");
            BitSet edits=(BitSet)touched.clone();
            int n=last.before.length(),count=0;
            for(int i=0;i+n<=sounds.length;i++){
                int mark=edits.nextSetBit(i);
                if(mark>=0 && mark<i+n)continue;
                if(!text.startsWith(last.before,i)||!join(i,i+n).equals(last.oldSound))continue;
                value.replace(i,i+n,last.after);
                System.arraycopy(next,0,py,i,n);edits.set(i,i+n);count++;
            }
            if(count>0 && allowed(py))proposals.add(new Link(value.toString(),py,edits,count,true));
        }
        Set<String> seen=new HashSet<>();
        if(!proposals.isEmpty())return proposals;
        for(int i=0;i<Math.min(20,ranked.size())&&proposals.size()<2;i++){
            Decoder.Word w=ranked.get(i);
            if(w.text.length()!=text.length()||!supports(code,w))continue;
            String[] parts=w.spelling.split("'");
            BitSet edits=(BitSet)touched.clone();
            StringBuilder value=new StringBuilder(text);
            String[] py=sounds.clone();int count=0;
            boolean aligned=true;
            for(int j=0;j<parts.length;j++){
                if(!parts[j].equals(sounds[j]) && (!nine || !Decoder.digits(parts[j]).equals(Decoder.digits(sounds[j])))){
                    aligned=false;break;
                }
                if(!edits.get(j)&&value.charAt(j)!=w.text.charAt(j)){
                    edits.set(j);value.setCharAt(j,w.text.charAt(j));py[j]=parts[j];count++;
                }
            }
            if(aligned && count>0 && count<=2 && allowed(py) && seen.add(value.toString()))
                proposals.add(new Link(value.toString(),py,edits,count,false));
        }
        return proposals;
    }
    void apply(Link link){
        save();text=link.text;sounds=link.sounds;touched=link.touched;last=null;
    }
    void replace(Option choice) {
        save();
        int start=choice.start,before=choice.before.length(),after=choice.after.length();
        BitSet marks=touched.get(0,start);
        marks.set(start,start+after);
        for(int j=touched.nextSetBit(start+before);j>=0;j=touched.nextSetBit(j+1))
            marks.set(j+after-before);
        touched=marks;last=choice;text=choice.preview;sounds=choice.spelling.split("'");
    }
}
