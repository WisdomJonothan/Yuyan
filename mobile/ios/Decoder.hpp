#pragma once

// YYM3 is shared with Android. The app owns all memory-mapped blocks for
// the lifetime of the decoder. No UIKit, Objective-C runtime or network.
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <stdexcept>
#include <string>
#include <string_view>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace yuyan {
using View = std::string_view;
using Text = std::string;
struct Candidate {
    Text text, spelling;
    size_t used = 0;
    double score = 0;
    bool shortCode = false;
};

class Decoder {
    View data, pairs;
    size_t size, pool;
    std::vector<Text> sounds;
    std::unordered_map<View,View> predictions, follow, symbols;
    std::unordered_map<Text,Text> recent;
    std::unordered_map<Text,std::vector<Candidate>> cache;
    static constexpr size_t width=4;
    using Column=std::vector<Candidate>;
    std::vector<Column> chart;
    Text pathCode,pathFilter;
    static void retain(Column &beam,const Candidate &path) {
        auto found=std::find_if(beam.begin(),beam.end(),[&](const Candidate &w){ return w.text==path.text; });
        if(found!=beam.end()) {
            if(found->score>=path.score)return;
            beam.erase(found);
        }
        auto pos=std::upper_bound(beam.begin(),beam.end(),path,better);
        beam.insert(pos,path);
        if(beam.size()>width)beam.pop_back();
    }

    static View field(View &line, char sep = '\t') {
        auto n = line.find(sep);
        auto item = line.substr(0,n);
        line.remove_prefix(n == View::npos ? line.size() : n+1);
        return item;
    }
    static View next(View &rows) {
        auto row = field(rows,'\n');
        if (!row.empty() && row.back()=='\r') row.remove_suffix(1);
        return row;
    }
    static void parse(View input, std::unordered_map<View,View> &values) {
        while(!input.empty()) {
            auto line = next(input);
            auto key = field(line);
            if (!key.empty() && !line.empty() && key.front()!='#') values[key] = line;
        }
    }
    static int number(View s) {
        int n=0;
        for (auto ch : s) {
            if (ch<'0' || ch>'9' || n>255) return 0;
            n=n*10+(ch-'0');
        }
        return n;
    }
    static uint64_t read(View v, size_t pos, size_t n) {
        if (pos>v.size() || n>v.size()-pos) throw std::runtime_error("Truncated YYM record");
        uint64_t r=0;
        for (size_t i=0;i<n;++i) r |= uint64_t(uint8_t(v[pos+i])) << (8*i);
        return r;
    }
    size_t offset(size_t i) const { return read(data,16+4*i,4); }
    View keyAt(size_t off) const { return data.substr(off+1,read(data,off,1)); }
    size_t lower(View key) const {
        size_t a=0,b=size;
        while(a<b) {
            size_t mid=(a+b)/2;
            if (keyAt(offset(mid))<key) a=mid+1; else b=mid;
        }
        return a;
    }
    Candidate unpack(uint32_t ref, size_t used) const {
        size_t at=pool+(ref&0x7fffffff);
        bool initial=ref>>31;
        double score=int16_t(read(data,at,2))/256.0-(initial?6.25:0);
        size_t n=read(data,at+2,1), p=read(data,at+3,1);
        if(!n || n%3 || !p || at+4+n+p>data.size()) throw std::runtime_error("Invalid YYM entry");
        return {Text(data.substr(at+4,n)), Text(data.substr(at+4+n,p)), used, score, initial};
    }
    const std::vector<Candidate> &exact(View key) {
        auto pair=cache.try_emplace(Text(key));
        auto &list=pair.first->second;
        if(!pair.second) return list;
        auto i=lower(key);
        if(i==size) return list;
        auto off=offset(i);
        if(keyAt(off)!=key) return list;
        auto pos=off+1+key.size();
        size_t n=read(data,pos,1);
        list.reserve(n);
        for(size_t k=0;k<n;k++) list.push_back(unpack(uint32_t(read(data,pos+1+4*k,4)),key.size()));
        return list;
    }

    // The shared index limits words to BMP Han, encoded in three UTF-8 bytes.
    static View tail(View s,size_t chars) { return s.substr(s.size()-std::min(s.size(),3*chars)); }
    uint32_t frequency(View a,View b) const {
        uint64_t packed=0;
        for(auto s : {a,b}) {
            if(s.size()%3) return 0;
            for(size_t i=0;i<s.size();i+=3) {
                uint16_t han=((s[i]&15)<<12)|((s[i+1]&63)<<6)|(s[i+2]&63);
                packed=(packed<<16)|han;
            }
        }
        size_t count=pairs.size()/12,lo=0,hi=count;
        while(lo<hi) {
            size_t mid=(lo+hi)/2;
            uint64_t key=read(pairs,mid*8,8);
            if(key==packed) return uint32_t(read(pairs,8*count+4*mid,4));
            if(key<packed) lo=mid+1; else hi=mid;
        }
        return 0;
    }
    double join(View previous,View word) const {
        if(previous.empty() || word.size()>6) return 0;
        for(size_t n=std::min(previous.size()/3,4-word.size()/3);n>0;--n) {
            uint32_t f=frequency(tail(previous,n),word);
            if(f) return std::min(6.,std::log1p(f/6000.)+.45*(n-1));
        }
        return 0;
    }
    double transition(View previous,View word) const {
        for(size_t n=std::min(previous.size()/3,size_t(4));n>0;--n) {
            auto hit=predictions.find(tail(previous,n));
            if(hit==predictions.end()) continue;
            auto items=hit->second;
            while(!items.empty()) {
                auto item=field(items);
                auto token=field(item,'=');
                size_t len=std::min(word.size(),token.size());
                if(len && word.substr(0,len)==token.substr(0,len)) {
                    return std::log1p(number(item)/12.)*(n==1?.26:1.03)*(token.size()==word.size()?1.:.7);
                }
            }
        }
        return 0;
    }
    static bool accepts(const Candidate &w,View filter) {
        return filter.empty() || fieldOf(w.spelling)==filter;
    }
    static View fieldOf(View s) { return field(s,'\''); }
    static bool better(const Candidate &a,const Candidate &b) { return a.score>b.score; }
    static double clockBonus(View word,int hour) {
        if(hour<0) return 0;
        if(word=="晚安" || word=="晚上好") return (hour>=18 || hour<4)?4:0;
        if(word=="早安" || word=="早上好") return (hour>=4 && hour<11)?4:0;
        return 0;
    }
    static bool prefix(View a,View b) { return a.size()>=b.size() && a.substr(0,b.size())==b; }
public:
    Decoder(View words,View joins,View syllables,View links,View scores,View extras)
        :data(words),pairs(joins),size(read(data,4,4)),pool(read(data,8,4)) {
        if(data.substr(0,4)!="YYM3" || !size || pool<16+4*size || pool>=data.size() || pairs.size()%12)
            throw std::runtime_error("Invalid mobile dictionary");
        while(!syllables.empty()) {
            auto s=next(syllables);
            if(!s.empty()) sounds.emplace_back(s);
        }
        parse(links,follow);parse(scores,predictions);parse(extras,symbols);
    }
    static Text digits(View code) {
        Text r;
        for(auto c:code) if(c>='a' && c<='z') r+="22233344455566677778889999"[c-'a'];
        return r;
    }
    void remember(View code,View value) {
        if(code.size()<2 || code.size()>24 || value.size()>24) return;
        if(recent.size()>=128)recent.clear();
        recent[Text(code)]=value;
    }
    void clearPath() { chart.clear(); pathCode.clear(); pathFilter.clear(); }
    void forget() { recent.clear();clearPath(); }
    void releaseCache() { cache.clear();clearPath(); }
    std::vector<Text> tones(View code) {
        std::vector<std::pair<double,Text>> ranked;
        for(auto &py:sounds) {
            if(!prefix(code,digits(py)))continue;
            auto &items=exact(py);
            if(!items.empty()) ranked.emplace_back(items[0].score+.45*py.size(),py);
        }
        std::sort(ranked.rbegin(),ranked.rend());
        std::vector<Text> result;
        for(auto &s:ranked)result.push_back(s.second);
        return result;
    }
    std::vector<Text> after(View context) const {
        std::vector<Text> out;
        auto add=[&](View s) {
            if(!s.empty() && std::find(out.begin(),out.end(),s)==out.end())out.emplace_back(s);
        };
        for(size_t n=std::min(context.size()/3,size_t(4));n>0 && out.empty();--n) {
            auto p=predictions.find(tail(context,n)); if(p==predictions.end())continue;
            auto items=p->second;
            while(!items.empty() && out.size()<5) {
                auto entry=field(items);
                auto s=field(entry,'=');
                if(number(entry)>=20)add(s);
            }
        }
        for(size_t n=std::min(context.size()/3,size_t(2));n>0;--n){
            auto p=follow.find(tail(context,n));if(p==follow.end())continue;
            auto items=p->second;
            while(!items.empty() && out.size()<14)add(field(items));
        }
        return out;
    }

    std::vector<Candidate> lookup(View code,View filter={},View context={},int hour=-1,bool personal=true) {
        const size_t len=code.size();
        if(!len || len>48) return {};
        if(cache.size()>512)cache.clear();
        const bool nine=code.front()>='2' && code.front()<='9';
        if(!prefix(code,nine?digits(filter):Text(filter)))filter={};
        // Retain several segmentations. Appending a key only fills the new
        // column. Never reuse a history-conditioned chart in another field.
        if(!context.empty() || !prefix(code,pathCode) || filter!=pathFilter || !personal)clearPath();
        if(chart.empty())chart.emplace_back(1);
        while(chart.size()>len)chart.pop_back();
        pathCode=code; pathFilter=filter;
        std::vector<Candidate> full,partial;
        for(size_t end=1;end<len && partial.size()<120;++end)
            for(auto &w:exact(code.substr(0,end)))if(!w.shortCode && accepts(w,filter))partial.push_back(w);
        for(size_t end=chart.size();end<=len;++end) {
            chart.emplace_back();
            auto &column=chart.back();
            column.reserve(width+1);
            for(size_t start=end>38?end-38:0;start<end;++start) {
                if(chart[start].empty())continue;
                const auto &items=exact(code.substr(start,end-start));
                int seen=0;
                for(const auto &word:items) {
                    if(!start && !accepts(word,filter))continue;
                    if(start && word.shortCode)continue;
                    if(start && ++seen>5)break;
                    for(const auto &left:chart[start]){
                        double score=left.score+word.score;
                        if(!start)score+=join(context,word.text)+transition(context,word.text);
                        else score+=transition(left.text,word.text)-(left.shortCode?4:0);
                        bool improve=column.size()<width || score>column.back().score;
                        if(end!=len && !improve)continue;
                        Candidate path{left.text+word.text,start?left.spelling+"'"+word.spelling:word.spelling,
                                       end,score,left.shortCode||word.shortCode};
                        if(improve)retain(column,path);
                        if(end==len){
                            if(!start && !word.shortCode){
                                if(word.text.size()>=9)path.score+=1.9;
                                if(nine)path.score+=clockBonus(word.text,hour);
                            }
                            full.push_back(std::move(path));
                        }
                    }
                }
            }
        }
        if(!context.empty() || !personal)clearPath();
        if(len<=5 && filter.empty() && (full.empty() || len==1 || (!nine && full.front().shortCode))) {
            for(auto &py:sounds) {
                if(!prefix(nine?digits(py):py,code))continue;
                unsigned n=0;
                for(const auto &w:exact(py)) {
                    if(w.shortCode || w.text.size()!=3)continue;
                    full.push_back({w.text,py,len,w.score-2.6,true});
                    if(++n==2)break;
                }
            }
        }
        if(len>=3 && full.size()<6) {
            size_t at=lower(code);
            for(size_t i=at;i<std::min(size,at+48);++i) {
                auto key=keyAt(offset(i));
                if(!prefix(key,code))break;
                if(key.size()==len || key.size()>len+3)continue;
                unsigned n=0;
                for(auto &w:exact(key)) {
                    if(w.shortCode || !accepts(w,filter)) continue;
                    full.push_back({w.text,w.spelling,len,w.score-2.9-(key.size()-len)*.5,true});
                    if(++n==2)break;
                }
            }
        }
        auto keep=recent.find(Text(code));
        if(personal && keep!=recent.end())
            for(auto &w:full)if(w.text==keep->second)w.score+=100;
        std::stable_sort(full.begin(),full.end(),better);
        std::stable_sort(partial.begin(),partial.end(),[](auto &a,auto &b){
            return a.score+.8*a.used>b.score+.8*b.used;
        });
        std::unordered_set<Text> unique;
        std::vector<Candidate> result;
        for(auto &w:full)if(result.size()<32 && unique.insert(w.text).second)result.push_back(w);
        auto ext=symbols.find(code);
        if(ext!=symbols.end()) {
            size_t i=std::min(size_t(2),result.size());
            auto items=ext->second;
            while(!items.empty()){
                auto s=field(items);
                result.insert(result.begin()+i++,Candidate{Text(s),Text(code),len,0,false});
            }
        }
        for(auto &w:partial)if(result.size()<48 && unique.insert(w.text).second)result.push_back(w);
        return result;
    }
};
} // namespace yuyan
