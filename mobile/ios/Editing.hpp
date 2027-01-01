#pragma once
#include "Decoder.hpp"

namespace yuyan {

// A small, optional overlay. Exact terms win, while initials and embedded
// matches need a tap so ordinary sentence input keeps its original top pick.
class Terminology {
    struct Entry {
        unsigned group;
        Text word,spelling,letters,digits,initials,shortDigits;
    };
    std::vector<Entry> entries;
    static Candidate side(Decoder &d,View keys){
        if(keys.empty())return {};
        auto rows=d.lookup(keys,{},{},-1,false);
        for(const auto &w:rows)if(w.used==keys.size() && !w.shortCode && Decoder::han(w.text))return w;
        return {};
    }
public:
    static constexpr unsigned tech=1,office=2,engineering=4;
    size_t size() const {return entries.size();}
    // Only a standalone entry from an enabled group qualifies. A generated
    // sentence containing the term is never itself a dictionary entry.
    bool lexical(View code,const Candidate &word,unsigned groups) const {
        if(!groups || code.size()<2 || code.size()>24 || word.used!=code.size())return false;
        bool nine=code.front()<='9';
        for(const auto &e:entries){
            if(!(e.group&groups) || e.word!=word.text || e.spelling!=word.spelling)continue;
            const Text &key=word.shortCode?(nine?e.shortDigits:e.initials):(nine?e.digits:e.letters);
            if(code==key)return true;
        }
        return false;
    }
    void load(View data){
        entries.clear();
        while(!data.empty()){
            size_t nl=data.find('\n');
            View row=data.substr(0,nl);
            data.remove_prefix(nl==View::npos?data.size():nl+1);
            if(!row.empty() && row.back()=='\r')row.remove_suffix(1);
            auto tab=row.find('\t');
            if(tab==View::npos)continue;
            View category=row.substr(0,tab);
            unsigned group=category=="tech"?tech:category=="office"?office:category=="engineering"?engineering:0;
            if(!group)continue;
            row.remove_prefix(tab+1);tab=row.find('\t');
            if(tab==View::npos || !tab)continue;
            View py=row.substr(0,tab),word=row.substr(tab+1);
            if(!Decoder::han(word) || py.front()=='\'' || py.back()=='\'' ||
               py.find("''")!=View::npos || py.find_first_not_of("abcdefghijklmnopqrstuvwxyz'")!=View::npos)continue;
            Text letters=Decoder::letters(py),initials;
            for(size_t i=0;i<py.size();++i)if(!i || py[i-1]=='\'')initials+=py[i];
            if(letters.size()>48 || initials.size()!=word.size()/3)continue;
            entries.push_back({group,Text(word),Text(py),letters,Decoder::digits(letters),initials,Decoder::digits(initials)});
        }
    }
    void apply(Decoder &d,View code,View lock,unsigned groups,std::vector<Candidate> &rows) const {
        if(!groups || code.size()<2)return;
        bool nine=code.front()<='9';
        std::vector<Candidate> full,shortcuts;
        const Entry *inside=nullptr;
        size_t at=0;
        for(const auto &e:entries){
            if(!(e.group&groups))continue;
            const auto &key=nine?e.digits:e.letters;
            if(code==key){
                if(lock.empty() || e.spelling==lock || (e.spelling.size()>lock.size() &&
                   e.spelling.compare(0,lock.size(),lock)==0 && e.spelling[lock.size()]=='\''))
                    full.push_back({e.word,e.spelling,code.size(),0,false});
            }else if(lock.empty() && code==(nine?e.shortDigits:e.initials)){
                shortcuts.push_back({e.word,e.spelling,code.size(),0,true});
            }else if(lock.empty() && key.size()>=5 && e.word.size()>=9 && code.size()>key.size() &&
                     (!inside || key.size()>inside->letters.size())){
                auto position=code.find(key);
                if(position!=View::npos){inside=&e;at=position;}
            }
        }
        if(inside && full.empty()){
            auto tail=code.substr(at+inside->letters.size());
            auto left=side(d,code.substr(0,at)),right=side(d,tail);
            if(left.used==at && right.used==tail.size()){
                Text spelling=(at?left.spelling+"'":"")+inside->spelling+(tail.empty()?"":"'"+right.spelling);
                shortcuts.push_back({left.text+inside->word+right.text,spelling,code.size(),0,false});
            }
        }
        if(full.empty() && shortcuts.empty())return;
        auto add=[&](const Candidate &w){
            if(full.size()<64 && std::none_of(full.begin(),full.end(),[&](const Candidate &v){return v.text==w.text;}))
                full.push_back(w);
        };
        if(full.empty() && !rows.empty())add(rows.front());
        for(const auto &w:shortcuts)add(w);
        for(const auto &w:rows)add(w);
        rows=std::move(full);
    }
};

// The key stream and sentence context are transient. Only a deliberately
// chosen short word, its typed code and its reading can enter preferences.
class WordMemory {
public:
    struct Entry {
        Text code,word,spelling;
        bool confirmed=false,explicitSave=false;
    };
    struct Suggestion {
        Text text;
        bool first=false;
    };
private:
    static constexpr size_t limit=256,pendingLimit=32;
    std::vector<Entry> words;
    // Session-only picks, one per exact key sequence. Neither rank() nor
    // encode() reads these entries, even when saving another word.
    std::vector<Entry> pending;
    bool twice=false;
    static bool valid(View code,View word){
        if(code.size()<2 || code.size()>24 || word.size()<6 || word.size()>18 || !Decoder::han(word))return false;
        return code.find_first_not_of("abcdefghijklmnopqrstuvwxyz")==View::npos ||
               code.find_first_not_of("23456789")==View::npos;
    }
    static bool aligned(View text,View py){
        return !py.empty() && py.front()!='\'' && py.back()!='\'' &&
               py.find("''")==View::npos && py.find_first_not_of("abcdefghijklmnopqrstuvwxyz'")==View::npos &&
               1+size_t(std::count(py.begin(),py.end(),'\''))==text.size()/3;
    }
    static Text keys(View spelling,bool nine){
        return nine?Decoder::digits(spelling):Decoder::letters(spelling);
    }
    auto find(View code) const {
        return std::find_if(words.begin(),words.end(),[&](const auto &w){return w.code==code;});
    }
public:
    bool learnTwice() const {return twice;}
    void setLearnTwice(bool enabled){twice=enabled;clearPending();}
    void clearPending(){pending.clear();}
    void discardPending(View code){
        auto pos=std::find_if(pending.begin(),pending.end(),[&](const auto &w){return w.code==code;});
        if(pos!=pending.end())pending.erase(pos);
    }
    void clear(){words.clear();clearPending();}
    size_t size() const {return words.size();}
    const Entry &at(size_t i) const {return words.at(i);}
    bool remove(size_t i){
        if(i>=words.size())return false;
        discardPending(words[i].code);
        words.erase(words.begin()+i);
        return true;
    }
    bool record(View code,const Candidate &w,bool permitted,bool explicitSave=false){
        if(!permitted){clearPending();return false;}
        bool pair=false,sameReading=false;
        if(!pending.empty()){
            auto pick=std::find_if(pending.begin(),pending.end(),[&](const auto &e){return e.code==code;});
            if(pick!=pending.end()){
                pair=pick->word==w.text;
                sameReading=pair && pick->spelling==w.spelling;
                pending.erase(pick);
            }
        }
        if(w.used!=code.size() || !valid(code,w.text) || !aligned(w.text,w.spelling))return false;
        bool nine=code.front()<='9',full=!w.shortCode && keys(w.spelling,nine)==code;
        if(!full){
            if(!w.shortCode)return false;
            Text initials;
            for(size_t i=0;i<w.spelling.size();++i)
                if(i==0 || w.spelling[i-1]=='\'')initials+=w.spelling[i];
            if(explicitSave || keys(initials,nine)!=code)return false;
        }
        Text spelling=full?w.spelling:Text{};
        if(twice && !explicitSave && !pair){
            if(pending.size()==pendingLimit)pending.erase(pending.begin());
            pending.push_back({Text(code),w.text,std::move(spelling)});
            return false;
        }
        auto pos=find(code);
        bool repeated=full && pos!=words.end() && pos->word==w.text && pos->spelling==w.spelling;
        bool confirmed=explicitSave || repeated || (full && sameReading);
        explicitSave=explicitSave || (repeated && pos->explicitSave);
        if(pos!=words.end()){
            if(pos==words.begin() && pos->word==w.text && pos->spelling==spelling &&
               pos->confirmed==confirmed && pos->explicitSave==explicitSave)return false;
            words.erase(pos);
        }
        words.insert(words.begin(),Entry{Text(code),w.text,std::move(spelling),confirmed,explicitSave});
        if(words.size()>limit)words.pop_back();
        return true;
    }
    Suggestion rank(View code,std::vector<Candidate> &rows,bool permitted,View lock={}) const {
        if(!permitted || words.empty() || code.empty() || !lock.empty())return {};
        auto hit=find(code);
        if(hit!=words.end()){
            auto pos=std::find_if(rows.begin(),rows.end(),[&](const auto &w){
                return w.used==code.size() && w.text==hit->word;
            });
            if(pos!=rows.end()){
                std::rotate(rows.begin(),pos,pos+1);
                return {};
            }
            // Only the explicit 记词 action can add a standalone name
            // missing from the lexicon. Ordinary taps only reorder matches.
            if(hit->explicitSave){
                rows.erase(std::remove_if(rows.begin(),rows.end(),[&](const auto &w){return w.text==hit->word;}),rows.end());
                rows.insert(rows.begin(),Candidate{hit->word,hit->spelling,code.size()});
                if(rows.size()>64)rows.resize(64);
                return {hit->word,true};
            }
        }
        if(rows.empty())return {};
        const auto &base=rows.front();
        const bool nine=code.front()<='9';
        if(base.shortCode || base.used!=code.size() || base.text.size()<9 || !Decoder::han(base.text) ||
           !aligned(base.text,base.spelling) || keys(base.spelling,nine)!=code)return {};
        // Only matching syllable boundaries can delimit a learned word.
        // A different internal split is shown as an alternative, never used
        // automatically. Apply disjoint spans from right to left so offsets
        // still refer to the original input when a replacement changes length.
        std::vector<size_t> offsets{0};
        for(size_t i=0;i<base.spelling.size();++i)
            if(base.spelling[i]=='\'')offsets.push_back(i+1-offsets.size());
        offsets.push_back(code.size());
        struct Span {size_t first,last; const Entry *entry;};
        std::vector<Span> changes;
        std::vector<bool> used(base.text.size()/3);
        for(size_t length=6;length>=2;--length)for(const auto &entry:words){
            if(entry.word.size()!=length*3 || entry.spelling.empty() || entry.code.size()>=code.size() ||
               (entry.code.front()<='9')!=nine)continue;
            for(auto at=code.find(entry.code);at!=View::npos;at=code.find(entry.code,at+1)){
                auto begin=std::lower_bound(offsets.begin(),offsets.end(),at);
                if(begin==offsets.end() || *begin!=at)continue;
                auto end=std::lower_bound(begin+1,offsets.end(),at+entry.code.size());
                if(end==offsets.end() || *end!=at+entry.code.size())continue;
                size_t a=begin-offsets.begin(),b=end-offsets.begin();
                if(std::find(used.begin()+a,used.begin()+b,true)!=used.begin()+b)continue;
                std::fill(used.begin()+a,used.begin()+b,true);
                if(base.text.compare(3*a,3*(b-a),entry.word)!=0)changes.push_back({a,b,&entry});
            }
        }
        if(changes.empty())return {};
        std::sort(changes.begin(),changes.end(),[](const auto &a,const auto &b){return a.first>b.first;});
        Candidate version=base;
        bool confirmed=true;
        for(const auto &change:changes){
            const Entry &entry=*change.entry;
            size_t first=change.first,last=change.last;
            size_t start=offsets[first]+first,length=offsets[last]+last-1-start;
            if(!entry.confirmed || base.spelling.compare(start,length,entry.spelling)!=0)confirmed=false;
            version.text.replace(3*first,3*(last-first),entry.word);
            version.spelling.replace(start,length,entry.spelling);
        }
        if(version.text==base.text)return {};
        Suggestion suggestion{version.text,confirmed};
        rows.erase(std::remove_if(rows.begin()+1,rows.end(),[&](const auto &w){return w.text==version.text;}),rows.end());
        rows.insert(rows.begin()+(confirmed?0:1),std::move(version));
        if(rows.size()>64)rows.resize(64);
        return suggestion;
    }
    Text encode() const {
        Text records;
        for(const auto &w:words){
            records+=w.code+"\t"+w.word;
            if(!w.spelling.empty())records+="\t"+w.spelling+(w.explicitSave?"\t2":w.confirmed?"\t1":"\t0");
            records+="\n";
        }
        return records;
    }
    void restore(View data){
        clear();
        if(data.size()>limit*76)return;
        while(!data.empty() && words.size()<limit){
            size_t nl=data.find('\n');
            View row=data.substr(0,nl);
            data.remove_prefix(nl==View::npos?data.size():nl+1);
            auto field=[&](){
                size_t tab=row.find('\t');
                View value=row.substr(0,tab);
                row.remove_prefix(tab==View::npos?row.size():tab+1);
                return value;
            };
            auto code=field(),word=field();
            if(!valid(code,word) || find(code)!=words.end())continue;
            // Old two-field records and initials still rank single words.
            // Neither has a verified pronunciation for sentence replacement.
            if(row.empty())words.push_back({Text(code),Text(word),{},false});
            else {
                View py=field();
                if(aligned(word,py) && keys(py,code.front()<='9')==code && (row=="0" || row=="1" || row=="2"))
                    words.push_back({Text(code),Text(word),Text(py),row!="0",row=="2"});
            }
        }
    }
};

// Page numbers refer to the immutable candidate vector. In particular,
// selecting a row on page four must not index into the first five results.
struct SentencePage {
    size_t start,end,total,step;
    SentencePage(size_t count,size_t requested,bool compact) :total(count),step(compact?3:5) {
        start=count?std::min(requested,count-1)/step*step:0;
        end=std::min(start+step,count);
    }
    size_t previous() const {return start>=step?start-step:0;}
    size_t next() const {return end<total?end:start;}
};

// All indices here are BMP Han character offsets, the same units NSString
// uses for this dictionary. Preserve matching tails after a length change.
inline std::vector<size_t> changedCharacters(View base,View candidate) {
    std::vector<size_t> indices;
    if(!Decoder::han(base) || !Decoder::han(candidate))return indices;
    auto n=base.size()/3,m=candidate.size()/3;
    if(n==m){
        for(size_t i=0;i<n;++i)if(base.substr(i*3,3)!=candidate.substr(i*3,3))indices.push_back(i);
        return indices;
    }
    size_t left=0,right=0;
    while(left<std::min(n,m) && base.substr(left*3,3)==candidate.substr(left*3,3))++left;
    while(right+left<std::min(n,m) &&
          base.substr((n-1-right)*3,3)==candidate.substr((m-1-right)*3,3))++right;
    for(size_t i=left;i<m-right;++i)indices.push_back(i);
    if(indices.empty())indices.push_back(std::min(m-1,left));
    return indices;
}

// A local correction never writes into the host. Each change preserves all
// other characters, the input keys, and any explicit syllable boundaries.
class Revision {
    Text code,lock;
    Candidate original,current;
    struct State { Candidate row; size_t focus; uint64_t fixed; };
    std::vector<State> history;
    size_t focus=0;
    // Protect key offsets instead of character positions: 西安 ↔ 先 can
    // shift later characters without moving their original keystrokes.
    uint64_t fixed=0;
    bool nine=false,alternate=false;
    void snapshot(){
        history.push_back({current,focus,fixed});
        if(history.size()>16)history.erase(history.begin());
    }
    static bool fits(View keys,View locked,const Candidate &row){
        if(keys.empty() || keys.size()>48 || row.shortCode || row.used!=keys.size() || !Decoder::han(row.text))return false;
        if(row.spelling.empty() || row.spelling.front()=='\'' || row.spelling.back()=='\'' ||
           row.spelling.find("''")!=Text::npos || row.spelling.find_first_not_of("abcdefghijklmnopqrstuvwxyz'")!=Text::npos)return false;
        if(row.text.size()/3!=1+size_t(std::count(row.spelling.begin(),row.spelling.end(),'\'')))return false;
        if(!locked.empty() && (View(row.spelling).substr(0,locked.size())!=locked ||
           (row.spelling.size()>locked.size() && row.spelling[locked.size()]!='\'')))return false;
        return keys==(keys.front()<='9'?Decoder::digits(row.spelling):Decoder::letters(row.spelling));
    }
    size_t position(size_t i) const {
        if(i>=count())return current.spelling.size();
        size_t pos=0;
        for(;i>0;--i)pos=current.spelling.find('\'',pos)+1;
        return pos;
    }
    uint64_t mask(size_t first,size_t length) const {
        size_t begin=position(first)-first,end=first+length;
        size_t next=end<count()?position(end)-end:code.size();
        return (uint64_t(1)<<next)-(uint64_t(1)<<begin);
    }
    bool editable(size_t i) const {
        return position(i)>=lock.size() && !(fixed&mask(i,1));
    }
    size_t start(bool pair,bool prior=false) const {
        return pair && focus && (prior || focus+1==count())?focus-1:focus;
    }
    Text fragment(bool pair,bool prior=false) const {
        size_t first=start(pair,prior),end=first+(pair?2:1);
        return current.spelling.substr(position(first),position(end)-position(first)-(end<count()?1:0));
    }
    bool allowed(const Candidate &w,bool pair,bool prior) const {
        if(!active() || w.shortCode || (pair && count()<2))return false;
        size_t first=start(pair,prior),length=pair?2:1;
        auto spelling=fragment(pair,prior);
        Text keys=nine?Decoder::digits(spelling):Decoder::letters(spelling);
        if(!fits(keys,{},w) || w.text==current.text.substr(3*first,3*length))return false;
        Candidate candidate=patched(w,pair,prior);
        return fits(code,lock,candidate);
    }
    Candidate patched(const Candidate &w,bool pair,bool prior) const {
        size_t first=start(pair,prior),length=pair?2:1;
        Candidate result=current;
        result.text.replace(first*3,length*3,w.text);
        result.spelling.replace(position(first),fragment(pair,prior).size(),w.spelling);
        return result;
    }
    // Read a proposed replacement by key offsets, not by character index.
    // A good alternative sentence can split the earlier digits differently.
    static Candidate slice(const Candidate &row,size_t from,size_t length){
        size_t offset=0,index=0,first=Text::npos;
        for(size_t i=0;i<row.spelling.size();++i){
            if(row.spelling[i]=='\''){++index;continue;}
            if(offset==from && (i==0 || row.spelling[i-1]=='\''))first=index;
            if(++offset==from+length){
                if(first==Text::npos || (i+1<row.spelling.size() && row.spelling[i+1]!='\''))return {};
                return {row.text.substr(first*3,(index-first+1)*3),
                        row.spelling.substr(from+first,i+1-from-first),length,row.score,false};
            }
        }
        return {};
    }
public:
    bool active() const {return !code.empty();}
    bool matches(View input,View locked) const {return active() && code==input && lock==locked;}
    bool changed() const {return active() && current.text!=original.text;}
    bool pending() const {return active() && (alternate || changed());}
    bool canUndo() const {return !history.empty();}
    const Candidate &preview() const {return current;}
    size_t count() const {return current.text.size()/3;}
    size_t index() const {return focus;}
    Text selected(bool pair=false,bool prior=false) const {
        return active()?current.text.substr(3*start(pair,prior),pair?6:3):Text{};
    }
    Text reading() const {return active()?fragment(false):Text{};}
    void clear(){*this=Revision{};}
    static bool available(View input,View locked,const Candidate &row){return fits(input,locked,row);}
    bool begin(View input,View locked,const Candidate &row,bool fromAlternate=false){
        if(!fits(input,locked,row))return false;
        code=input;lock=locked;original=current=row;history.clear();focus=0;nine=code.front()<='9';
        alternate=fromAlternate;fixed=0;
        return true;
    }
    void select(size_t i){if(i<count())focus=i;}
    Candidate word(size_t other) const {
        size_t first=std::min(focus,other),last=std::max(focus,other);
        if(!active() || last>=count() || first==last || last-first>=6)return {};
        auto from=position(first)-first;
        auto end=last+1==count()?code.size():position(last+1)-(last+1);
        return end-from<=24?slice(current,from,end-from):Candidate{};
    }
    bool canLink() const {return active() && count()>=2 && editable(focus);}
    std::vector<Text> sounds(Decoder &d) const {
        if(!active())return {};
        Text py=reading();
        std::vector<Text> result{py};
        if(!nine || (!lock.empty() && position(focus)<lock.size()))return result;
        for(auto &s:d.tones(Decoder::digits(py)))
            if(s.size()==py.size() && s!=py)result.push_back(s);
        return result;
    }
    std::vector<Candidate> options(Decoder &d,View sound,bool pair,bool prior=false,
                                   const std::vector<Candidate> &sentences={}) const {
        if(!active() || (pair && count()<2))return {};
        const size_t first=start(pair,prior),offset=position(first)-first;
        const auto letters=Decoder::letters(fragment(pair,prior));
        const bool specific=!pair && !sound.empty();
        const Text keys=specific?Text(sound):code.substr(offset,letters.size());
        std::vector<Candidate> rows;
        std::unordered_set<Text> seen;
        auto append=[&](const Candidate &w) {
            if(w.used!=keys.size() || w.shortCode || seen.count(w.text))return;
            if(specific && Decoder::letters(w.spelling)!=sound)return;
            if(allowed(w,pair,prior)){rows.push_back(w);seen.insert(w.text);}
        };
        for(const auto &sentence:sentences)if(fits(code,lock,sentence))
            append(slice(sentence,offset,letters.size()));
        // A fresh local search also recovers two words that were never
        // stored as one dictionary entry. Skip partial and abbreviated hits.
        for(const auto &w:d.lookup(keys,{},{},-1,false))append(w);
        for(const auto &w:d.replacements(keys))append(w);
        if(!specific && nine)for(const auto &w:d.replacements(letters))append(w);
        return rows;
    }
    bool replace(const Candidate &w,bool pair,bool prior=false){
        if(!allowed(w,pair,prior))return false;
        snapshot();
        auto at=start(pair,prior);
        fixed|=mask(at,pair?2:1);
        current=patched(w,pair,prior);
        focus=at;
        return true;
    }
    // The user explicitly requests these previews. Never combine changes
    // outside matching syllable boundaries or across a previous manual edit.
    std::vector<Candidate> linked(Decoder &d,const std::vector<Candidate> &sentences) const {
        std::vector<Candidate> rows;
        if(!canLink())return rows;
        auto singles=options(d,{},false,false,sentences);
        std::vector<size_t> repeats;
        struct Change {size_t index; Candidate replacement;};
        std::vector<Change> other;
        for(size_t i=0;i<count();++i){
            if(i==focus || !editable(i))continue;
            auto py=position(i),end=i+1==count()?current.spelling.size():position(i+1)-1;
            if(current.text.compare(3*i,3,selected())==0 && current.spelling.compare(py,end-py,reading())==0)
                repeats.push_back(i);
        }
        for(size_t k=0;k<std::min(size_t(20),sentences.size()) && other.size()<12;++k){
            const auto &row=sentences[k];
            if(!fits(code,lock,row))continue;
            for(size_t i=0;i<count() && other.size()<12;++i){
                if(i==focus || !editable(i))continue;
                auto py=position(i),end=i+1==count()?current.spelling.size():position(i+1)-1;
                auto w=slice(row,py-i,end-py);
                if(w.text.size()!=3 || current.text.compare(3*i,3,w.text)==0)continue;
                if(std::none_of(other.begin(),other.end(),[&](const auto &v){
                    return i==v.index && w.text==v.replacement.text;
                }))other.push_back({i,std::move(w)});
            }
        }
        auto put=[&](Candidate &v,size_t i,const Candidate &w){
            v.text.replace(3*i,3,w.text);
            v.spelling.replace(position(i),w.spelling.size(),w.spelling);
        };
        std::unordered_set<Text> seen;
        auto add=[&](Candidate v){
            if(rows.size()<20 && seen.insert(v.text).second)rows.push_back(std::move(v));
        };
        size_t tried=0;
        for(const auto &w:singles){
            if(w.text.size()!=3 || w.spelling.size()!=reading().size())continue;
            Candidate base=current;
            put(base,focus,w);
            if(!repeats.empty()){
                Candidate v=base;
                for(auto i:repeats)put(v,i,w);
                add(std::move(v));
            }
            if(tried++<4)for(size_t j=0;j<std::min(size_t(4),other.size());++j){
                Candidate v=base;
                put(v,other[j].index,other[j].replacement);
                add(std::move(v));
            }
            if(rows.size()>=20 || (repeats.empty() && tried>=4))break;
        }
        return rows;
    }
    // After a manual edit, surface an exact repeat before the ordinary
    // character grid. A different sentence may also supply one or two
    // further edits, but never at a location already changed by the user.
    std::vector<Candidate> followUps(const std::vector<Candidate> &sentences) const {
        if(history.empty() || !changed())return {};
        const auto &before=history.back().row;
        if(before.text.size()==current.text.size() && std::equal(before.spelling.begin(),before.spelling.end(),
           current.spelling.begin(),current.spelling.end(),[](char a,char b){return (a=='\'')==(b=='\'');})){
            auto diff=changedCharacters(before.text,current.text);
            if(!diff.empty() && diff.back()-diff.front()+1==diff.size() && diff.size()<=2){
                size_t n=diff.size(),first=diff[0];
                Text old=before.text.substr(3*first,3*n),now=current.text.substr(3*first,3*n);
                auto py=[&](const Candidate &row,size_t i){
                    auto end=i+n<count()?position(i+n)-1:current.spelling.size();
                    return row.spelling.substr(position(i),end-position(i));
                };
                auto oldReading=py(before,first),newReading=py(current,first);
                Candidate copy=current;
                for(size_t i=0;i+n<=count();++i){
                    if(!editable(i) || !editable(i+n-1) || copy.text.compare(3*i,3*n,old)!=0 ||
                       py(current,i)!=oldReading)continue;
                    copy.text.replace(3*i,3*n,now);
                    copy.spelling.replace(position(i),newReading.size(),newReading);
                    i+=n-1;
                }
                if(copy.text!=current.text)return {std::move(copy)};
            }
        }
        std::vector<Candidate> rows;
        for(size_t k=0;k<std::min(size_t(20),sentences.size()) && rows.size()<2;++k){
            const auto &row=sentences[k];
            if(!fits(code,lock,row) || row.text.size()!=current.text.size())continue;
            auto proposal=current;
            size_t edits=0;
            for(size_t i=0;i<count() && edits<=2;++i){
                if(!editable(i) || row.text.compare(3*i,3,current.text,3*i,3)==0)continue;
                auto pos=position(i),end=i+1<count()?position(i+1)-1:current.spelling.size();
                auto piece=slice(row,pos-i,end-pos);
                if(piece.text.size()!=3 || piece.text==current.text.substr(3*i,3))continue;
                proposal.text.replace(3*i,3,piece.text);
                proposal.spelling.replace(pos,end-pos,piece.spelling);
                ++edits;
            }
            if(edits && edits<=2 && (rows.empty() || rows[0].text!=proposal.text))rows.push_back(std::move(proposal));
        }
        return rows;
    }
    bool replaceLinked(const Candidate &row,bool continuation=false){
        if((continuation?!changed():!canLink()) || !fits(code,lock,row) || row.text.size()!=current.text.size() ||
           row.spelling.size()!=current.spelling.size())return false;
        uint64_t changed=0;
        size_t edits=0;
        for(size_t i=0;i<count();++i){
            size_t begin=position(i),end=i+1==count()?current.spelling.size():position(i+1)-1;
            if(i && row.spelling[begin-1]!='\'')return false;
            if(current.text.compare(3*i,3,row.text,3*i,3)==0){
                if(current.spelling.compare(begin,end-begin,row.spelling,begin,end-begin)!=0)return false;
                continue;
            }
            if(!editable(i))return false;
            changed|=mask(i,1);++edits;
        }
        if(!edits || (!continuation && (edits<2 || !(changed&mask(focus,1)))))return false;
        snapshot();current=row;fixed|=changed;
        return true;
    }
    void undo(){
        if(!history.empty()){
            auto &last=history.back();
            current=std::move(last.row);focus=last.focus;fixed=last.fixed;
            history.pop_back();
        }
    }
    void promote(std::vector<Candidate> &rows) const {
        if(!pending())return;
        rows.erase(std::remove_if(rows.begin(),rows.end(),[&](const auto &w){return w.text==current.text;}),rows.end());
        rows.insert(rows.begin(),current);
    }
};
} // namespace yuyan
