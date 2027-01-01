package io.github.wisdomjonothan.yuyan;

import android.content.SharedPreferences;
import java.util.*;
import java.util.regex.*;

/** Only explicitly saved, literal voice substitutions. Never stores drafts or audio. */
final class VoiceLexicon {
    private static final String KEY="speechTerms";
    private static final Pattern END=Pattern.compile("[。？！；;!?\r\n]+|\\.(?![A-Za-z0-9])|(?<![A-Za-z0-9])\\.");
    static final class Rule {
        final String from,to,when;
        Rule(String from,String to,String when){
            this.from=from.trim();this.to=to.trim();this.when=when.trim();
        }
        boolean valid(){
            return from.length()>=2&&from.length()<=24 && from.matches(".*\\p{L}.*")
                && !to.isEmpty()&&to.length()<=40 && when.length()<=24 && !from.equals(to)
                && !END.matcher(from).find()&&!END.matcher(when).find()
                && !Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]").matcher(from+to+when).find();
        }
        String label(){return from+" → "+to+(when.isEmpty()?"":"  ·  "+when);}
        boolean sameKey(Rule other){
            return from.equalsIgnoreCase(other.from)&&when.equalsIgnoreCase(other.when);
        }
    }
    final ArrayList<Rule> entries=new ArrayList<>();
    private final SharedPreferences prefs;
    VoiceLexicon(SharedPreferences prefs){
        this.prefs=prefs;
        for(String line:prefs.getString(KEY,"").split("\n")){
            String[] p=line.split("\t",-1);
            if(p.length==3){
                Rule r=new Rule(p[0],p[1],p[2]);
                if(r.valid())entries.add(r);
            }
        }
    }
    String save(Rule old,Rule next){
        if(!next.valid())return "原词需 2–24 字且含文字，请检查写法和条件";
        if(entries.size()>=100&&old==null)return "词典已满，请先移除一条";
        for(Rule entry:entries)
            if(entry!=old&&entry.sameKey(next))return "相同原词和条件已存在，请在词典中编辑";
        if(old!=null)entries.remove(old);
        entries.add(0,next);persist();return null;
    }
    void remove(Rule entry){if(entries.remove(entry))persist();}
    private void persist(){
        StringBuilder data=new StringBuilder();
        for(Rule e:entries)data.append(e.from).append('\t').append(e.to).append('\t').append(e.when).append('\n');
        prefs.edit().putString(KEY,data.toString()).apply();
    }
    static Rule suggestion(String old,String revised){
        int start=0,a=old.length(),b=revised.length();
        while(start<a&&start<b&&old.charAt(start)==revised.charAt(start))start++;
        while(a>start&&b>start&&old.charAt(a-1)==revised.charAt(b-1)){a--;b--;}
        if(start==a||start==b)return null;
        if(a-start==1&&b-start==1){
            if(a<old.length()&&han(old.charAt(a))){a++;b++;}
            else if(start>0&&han(old.charAt(start-1)))start--;
        }
        if(a-start>8||b-start>8)return null;
        Rule r=new Rule(old.substring(start,a),revised.substring(start,b),"");
        return r.valid()&&r.from.matches("\\p{L}+")&&r.to.matches("\\p{L}+")?r:null;
    }
    private static boolean han(char c){return c>=0x3400&&c<=0x9fff;}
    private static boolean latin(char c){return c<128&&(Character.isLetterOrDigit(c)||c=='_');}
    private static boolean at(String s,int i,String word){
        int end=i+word.length();
        return end<=s.length() && s.regionMatches(true,i,word,0,word.length())
            && !(i>0&&latin(word.charAt(0))&&latin(s.charAt(i-1)))
            && !(end<s.length()&&latin(word.charAt(word.length()-1))&&latin(s.charAt(end)));
    }
    private static boolean has(String s,String scope){
        if(scope.isEmpty())return true;
        for(int i=0;i<=s.length()-scope.length();i++)if(at(s,i,scope))return true;
        return false;
    }
    String apply(String text){
        if(entries.isEmpty())return text;
        Matcher parts=END.matcher(text);
        StringBuilder out=new StringBuilder();
        int start=0;
        while(parts.find()){
            replace(text.substring(start,parts.start()),out);
            out.append(parts.group());start=parts.end();
        }
        replace(text.substring(start),out);return out.toString();
    }
    private void replace(String s,StringBuilder out){
        if(s.isEmpty())return;
        ArrayList<Rule> active=new ArrayList<>();
        for(Rule r:entries)if(has(s,r.when))active.add(r);
        for(int i=0;i<s.length();){
            Rule best=null;boolean conflict=false;
            int score=0;
            for(Rule r:active){
                int rank=r.from.length()*2+(r.when.isEmpty()?0:1);
                if(rank<score||!at(s,i,r.from))continue;
                if(rank==score){if(!r.to.equals(best.to))conflict=true;}
                else{best=r;score=rank;conflict=false;}
            }
            if(best==null){out.append(s.charAt(i++));continue;}
            if(conflict)out.append(s,i,i+best.from.length());
            else out.append(best.to);
            i+=best.from.length();
        }
    }
}
