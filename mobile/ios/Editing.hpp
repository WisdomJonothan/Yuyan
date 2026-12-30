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
            if(full.size()<48 && std::none_of(full.begin(),full.end(),[&](const Candidate &v){return v.text==w.text;}))
                full.push_back(w);
        };
        if(full.empty() && !rows.empty())add(rows.front());
        for(const auto &w:shortcuts)add(w);
        for(const auto &w:rows)add(w);
        rows=std::move(full);
    }
};

// Only a deliberate, whole-word selection can enter durable storage. In
// particular, a context, the raw document and arbitrary snippets are never
// passed to this class. Stored preferences can reorder, never add, a choice.
class WordMemory {
    static constexpr size_t limit=256;
    std::vector<std::pair<Text,Text>> words;
    static bool valid(View code,View word){
        if(code.size()<2 || code.size()>24 || word.size()<6 || word.size()>18 || !Decoder::han(word))return false;
        return code.find_first_not_of("abcdefghijklmnopqrstuvwxyz")==View::npos ||
               code.find_first_not_of("23456789")==View::npos;
    }
    auto find(View code) const {
        return std::find_if(words.begin(),words.end(),[&](const auto &w){return w.first==code;});
    }
public:
    void clear(){words.clear();}
    size_t size() const {return words.size();}
    bool record(View code,const Candidate &w,bool permitted){
        if(!permitted || w.used!=code.size() || !valid(code,w.text))return false;
        // A completion can consume every key without actually matching the
        // whole spelling. Only remember full pinyin or exact initials.
        Text full=Decoder::letters(w.spelling),initials;
        for(size_t i=0;i<w.spelling.size();++i)
            if(i==0 || w.spelling[i-1]=='\'')initials+=w.spelling[i];
        if(initials.size()!=w.text.size()/3)return false;
        if(code.front()<='9'){full=Decoder::digits(full);initials=Decoder::digits(initials);}
        if(code!=full && code!=initials)return false;
        auto pos=find(code);
        if(pos!=words.end()){
            if(pos==words.begin() && pos->second==w.text)return false;
            words.erase(pos);
        }
        words.emplace(words.begin(),code,w.text);
        if(words.size()>limit)words.pop_back();
        return true;
    }
    void rank(View code,std::vector<Candidate> &rows,bool permitted) const {
        if(!permitted)return;
        auto hit=find(code);
        if(hit==words.end())return;
        auto pos=std::find_if(rows.begin(),rows.end(),[&](const auto &w){
            return w.used==code.size() && w.text==hit->second;
        });
        if(pos!=rows.end())std::rotate(rows.begin(),pos,pos+1);
    }
    Text encode() const {
        Text records;
        for(const auto &w:words)records+=w.first+"\t"+w.second+"\n";
        return records;
    }
    void restore(View data){
        clear();
        if(data.size()>limit*44)return;
        while(!data.empty() && words.size()<limit){
            size_t nl=data.find('\n');
            View row=data.substr(0,nl);
            data.remove_prefix(nl==View::npos?data.size():nl+1);
            size_t tab=row.find('\t');
            if(tab==View::npos)continue;
            View code=row.substr(0,tab),word=row.substr(tab+1);
            if(valid(code,word) && find(code)==words.end())words.emplace_back(code,word);
        }
    }
};

// A local correction never writes into the host. Each change preserves all
// other characters, the input keys, and any explicit syllable boundaries.
class Revision {
    Text code,lock;
    Candidate original,current;
    std::vector<Candidate> history;
    size_t focus=0;
    bool nine=false;
    static bool fits(View keys,View locked,const Candidate &row){
        if(keys.empty() || row.shortCode || row.used!=keys.size() || !Decoder::han(row.text))return false;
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
    size_t start(bool pair) const {return pair && count()>1 && focus+1==count()?focus-1:focus;}
    Text fragment(bool pair) const {
        size_t first=start(pair),end=first+(pair?2:1);
        return current.spelling.substr(position(first),position(end)-position(first)-(end<count()?1:0));
    }
    bool allowed(const Candidate &w,bool pair) const {
        if(!active() || w.shortCode || (pair && count()<2))return false;
        size_t first=start(pair),length=pair?2:1;
        auto spelling=fragment(pair);
        Text keys=nine?Decoder::digits(spelling):Decoder::letters(spelling);
        if(!fits(keys,{},w) || w.text==current.text.substr(3*first,3*length))return false;
        Candidate candidate=patched(w,pair);
        return fits(code,lock,candidate);
    }
    Candidate patched(const Candidate &w,bool pair) const {
        size_t first=start(pair),length=pair?2:1;
        Candidate result=current;
        result.text.replace(first*3,length*3,w.text);
        result.spelling.replace(position(first),fragment(pair).size(),w.spelling);
        return result;
    }
public:
    bool active() const {return !code.empty();}
    bool matches(View input,View locked) const {return active() && code==input && lock==locked;}
    bool changed() const {return active() && current.text!=original.text;}
    bool canUndo() const {return !history.empty();}
    const Candidate &preview() const {return current;}
    size_t count() const {return current.text.size()/3;}
    size_t index() const {return focus;}
    Text selected(bool pair=false) const {
        return active()?current.text.substr(3*start(pair),pair?6:3):Text{};
    }
    Text reading() const {return active()?fragment(false):Text{};}
    void clear(){*this=Revision{};}
    static bool available(View input,View locked,const Candidate &row){return fits(input,locked,row);}
    bool begin(View input,View locked,const Candidate &row){
        if(!fits(input,locked,row))return false;
        code=input;lock=locked;original=current=row;history.clear();focus=0;nine=code.front()<='9';
        return true;
    }
    void select(size_t i){if(i<count())focus=i;}
    std::vector<Text> sounds(Decoder &d) const {
        if(!active())return {};
        Text py=reading();
        std::vector<Text> result{py};
        if(!nine || (!lock.empty() && position(focus)<lock.size()))return result;
        for(auto &s:d.tones(Decoder::digits(py)))
            if(s.size()==py.size() && s!=py)result.push_back(s);
        return result;
    }
    std::vector<Candidate> options(Decoder &d,View sound,bool pair) const {
        if(!active() || (pair && count()<2))return {};
        Text keys=pair?Decoder::letters(fragment(true)):Text(sound);
        std::vector<Candidate> rows;
        std::unordered_set<Text> seen;
        auto append=[&](View key) {
            for(auto &w:d.replacements(key)) {
                // "xian" can be a single character or "xi'an". Keep
                // resegmented words as well as same-syllable homophones.
                if(!pair && w.spelling!=sound && Decoder::letters(w.spelling)!=sound)continue;
                if(allowed(w,pair) && seen.insert(w.text).second)rows.push_back(w);
            }
        };
        append(keys);
        if(pair && nine)append(Decoder::digits(keys));
        return rows;
    }
    bool replace(const Candidate &w,bool pair){
        if(!allowed(w,pair))return false;
        history.push_back(current);
        if(history.size()>16)history.erase(history.begin());
        auto at=start(pair);
        current=patched(w,pair);
        focus=at;
        return true;
    }
    void undo(){
        if(!history.empty()){
            current=std::move(history.back());history.pop_back();
            focus=std::min(focus,count()-1);
        }
    }
    void promote(std::vector<Candidate> &rows) const {
        if(!changed())return;
        rows.erase(std::remove_if(rows.begin(),rows.end(),[&](const auto &w){return w.text==current.text;}),rows.end());
        rows.insert(rows.begin(),current);
    }
};
} // namespace yuyan
