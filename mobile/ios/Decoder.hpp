#pragma once
#include "SentenceModel.hpp"

// YYM3 is shared with Android. The app owns all memory-mapped blocks for
// the lifetime of the decoder. No UIKit, Objective-C runtime or network.
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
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
    mutable bool properName = false, prepared = false;
    mutable double usageBias = 0;
    // Only the model sees names replaced by a pronoun. Text and spelling
    // remain the actual candidate throughout search, editing and selection.
    Text roles = {};
};

class Decoder {
    View data, pairs, language, triples, usageTable;
    SentenceModel sentenceModel;
    static constexpr size_t tableStart=8+65537*4,contextMin=11,longNineMin=24;
    static constexpr double pairScale=.7;
    size_t size, pool;
    std::array<size_t,128> firstKey{},pastKey{};
    std::vector<Text> sounds,soundCodes;
    std::unordered_map<View,View> predictions, follow, symbols;
    std::unordered_map<Text,Text> recent;
    std::unordered_map<Text,std::vector<Candidate>> cache;
    using Column=std::vector<Candidate>;
    std::vector<Column> chart;
    // The packed key is checked on every hit. Hash collisions only trigger
    // another lookup in the mapped dictionary. Each decoder has its own cache.
    template<class Value> struct Scores {
        struct Slot {uint64_t key;Value value;};
        mutable std::vector<Slot> slots;
        template<class F> Value get(uint64_t key,F lookup) const {
            if(slots.empty())slots.resize(8192);
            Slot &s=slots[(key*0x9e3779b97f4a7c15ULL)>>51];
            if(s.key!=key || !key)s={key,lookup()};
            return s.value;
        }
        void clear(){std::fill(slots.begin(),slots.end(),Slot{});slots.clear();}
    };
    Scores<double> pairScores,tripleScores;
    Scores<uint32_t> joinCounts;
    Text pathCode,pathFilter,pathContext;
    static double combine(double a,double b) {
        return std::max(a,b)+std::log1p(std::exp(-std::abs(a-b)));
    }
    static void retain(Column &beam,Candidate path,size_t width) {
        auto found=std::find_if(beam.begin(),beam.end(),[&](const Candidate &w){ return w.text==path.text; });
        if(found!=beam.end()) {
            if(!found->shortCode && !path.shortCode && found->spelling==path.spelling){
                path.score=combine(found->score,path.score);
                if(path.roles.empty())path.roles=std::move(found->roles);
            }else if(found->score>=path.score)return;
            beam.erase(found);
        }
        auto pos=std::upper_bound(beam.begin(),beam.end(),path,better);
        beam.insert(pos,std::move(path));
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
    size_t lower(View key,size_t a,size_t b) const {
        while(a<b) {
            size_t mid=(a+b)/2;
            if (keyAt(offset(mid))<key) a=mid+1; else b=mid;
        }
        return a;
    }
    size_t lower(View key) {
        if(key.empty() || uint8_t(key.front())>=128)return lower(key,0,size);
        auto first=uint8_t(key.front());
        if(!pastKey[first]){
            firstKey[first]=lower(key.substr(0,1),0,size);
            char next=char(first+1);
            pastKey[first]=lower(View(&next,1),firstKey[first],size)+1;
        }
        return lower(key,firstKey[first],pastKey[first]-1);
    }
    unsigned usage(View text) const {
        uint64_t key=0;
        for(size_t i=0;i<text.size();i+=3)key=(key<<16)|hanAt(text,i);
        const size_t count=usageTable.size()/9;
        size_t lo=0,hi=count;
        while(lo<hi){
            size_t mid=(lo+hi)/2;
            uint64_t item=read(usageTable,mid*8,8);
            if(item==key)return uint8_t(usageTable[count*8+mid]);
            if(item<key)lo=mid+1;else hi=mid;
        }
        return 0;
    }
    Candidate unpack(uint32_t ref, size_t used) const {
        size_t at=pool+(ref&0x7fffffff);
        bool initial=ref>>31;
        double score=int16_t(read(data,at,2))/256.0-(initial?6.25:0);
        size_t n=read(data,at+2,1), p=read(data,at+3,1);
        if(!n || n%3 || !p || at+4+n+p>data.size()) throw std::runtime_error("Invalid YYM entry");
        return {Text(data.substr(at+4,n)), Text(data.substr(at+4+n,p)), used, score, initial};
    }
    // Search the usage table once per cached dictionary entry, only
    // when it survives spelling checks and can contribute to a sentence.
    void prepare(const Candidate &w) const {
        if(!w.prepared && !w.shortCode && !usageTable.empty() && w.text.size()<=12){
            w.prepared=true;
            unsigned u=usage(w.text);
            w.properName=u>=160 && w.score>=-7.;
            double delta=(u&127)*.125-w.score-(w.text.size()==3?16:11);
            w.usageBias=.31*std::clamp(delta,-4.,5.);
        }
    }
    // No extension can match once lower_bound has a different prefix.
    // Keep only the first impossible endpoint for each unlocked start.
    std::array<size_t,48> deadEnd{};
    const std::vector<Candidate> &exact(View key,size_t start=48) {
        Text owned(key);
        auto hit=cache.find(owned);
        if(hit!=cache.end())return hit->second;
        auto i=lower(key);
        auto off=i<size?offset(i):0;
        bool match=i<size && keyAt(off)==key;
        // Failed long substrings should not evict the common short inputs.
        static const Column empty;
        if(!match && key.size()>5){
            if(start<deadEnd.size() && (i==size || !prefix(keyAt(off),key)))
                deadEnd[start]=start+key.size();
            return empty;
        }
        auto &list=cache.try_emplace(std::move(owned)).first->second;
        if(!match)return list;
        auto pos=off+1+key.size();
        size_t n=read(data,pos,1);
        list.reserve(n);
        for(size_t k=0;k<n;k++){
            auto w=unpack(uint32_t(read(data,pos+1+4*k,4)),key.size());
            // Multiple lexical sources can repeat an identical entry. The
            // bucket is sorted, so only its highest-weight copy contributes.
            if(std::any_of(list.begin(),list.end(),[&](const Candidate &a){
                return a.shortCode==w.shortCode && a.text==w.text && a.spelling==w.spelling;
            }))continue;
            list.push_back(std::move(w));
        }
        return list;
    }

    // The shared index limits words to BMP Han, encoded in three UTF-8 bytes.
    static View tail(View s,size_t chars) { return s.substr(s.size()-std::min(s.size(),3*chars)); }
    static uint16_t hanAt(View s,size_t i) {
        return uint16_t(((s[i]&15)<<12)|((s[i+1]&63)<<6)|(s[i+2]&63));
    }
    static View table(View bytes,View magic,size_t stride) {
        if(bytes.size()<tableStart || bytes.substr(0,4)!=magic || read(bytes,8,4)!=0 ||
           tableStart+stride*read(bytes,4,4)!=bytes.size())throw std::runtime_error("Invalid context table");
        const size_t count=read(bytes,4,4);
        size_t prev=0;
        for(size_t i=0;i<=65536;++i){
            size_t at=read(bytes,8+4*i,4);
            if(at<prev || at>count)throw std::runtime_error("Invalid context index");
            prev=at;
        }
        if(prev!=count)throw std::runtime_error("Incomplete context table");
        return bytes;
    }
    double pair(uint16_t x,uint16_t y) const {
        if(language.empty())return 0;
        return pairScores.get((uint64_t(x)<<16)|y,[&]{return findPair(x,y);});
    }
    double findPair(uint16_t x,uint16_t y) const {
        size_t lo=read(language,8+4*x,4),hi=read(language,12+4*x,4);
        while(lo<hi){
            size_t mid=(lo+hi)/2,off=tableStart+mid*4;
            auto c=read(language,off,2);
            if(c<y)lo=mid+1;
            else if(c>y)hi=mid;
            else{
                double conditional=-int(uint8_t(language[off+2]))/16.;
                double base=-int(uint8_t(language[off+3]))/16.;
                if(y==2)return std::clamp(conditional-base,-3.,3.)*.7;
                return std::clamp(conditional-.5*base+2.,-2.,4.5);
            }
        }
        return -2.;
    }
    double fluency(View left,View word) const {
        double s=pair(left.empty()?1:hanAt(left,left.size()-3),hanAt(word,0));
        for(size_t i=3;i<word.size();i+=3)s+=pair(hanAt(word,i-3),hanAt(word,i))*.1;
        return s*pairScale;
    }
    double triple(uint16_t x,uint16_t y,uint16_t z) const {
        if(triples.empty())return 0;
        return tripleScores.get((uint64_t(x)<<32)|(uint64_t(y)<<16)|z,[&]{return findTriple(x,y,z);});
    }
    double findTriple(uint16_t x,uint16_t y,uint16_t z) const {
        size_t lo=read(triples,8+4*x,4),hi=read(triples,12+4*x,4);
        uint32_t key=(uint32_t(y)<<16)|z;
        while(lo<hi){
            size_t mid=(lo+hi)/2,off=tableStart+mid*5;
            auto c=read(triples,off,4);
            if(c<key)lo=mid+1;
            else if(c>key)hi=mid;
            else return uint8_t(triples[off+4])/32.;
        }
        return 0;
    }
    double phraseFit(View left,View word) const {
        if(left.empty())return 0;
        uint16_t last=hanAt(left,left.size()-3);
        double s=triple(left.size()>=6?hanAt(left,left.size()-6):1,last,hanAt(word,0));
        if(word.size()>=6)s+=triple(last,hanAt(word,0),hanAt(word,3));
        return s;
    }
    uint32_t frequency(uint64_t packed) const {
        return joinCounts.get(packed,[&]{return findFrequency(packed);});
    }
    uint32_t findFrequency(uint64_t packed) const {
        size_t count=pairs.size()/12,lo=0,hi=count;
        while(lo<hi) {
            size_t mid=(lo+hi)/2;
            uint64_t key=read(pairs,mid*8,8);
            if(key==packed) return uint32_t(read(pairs,8*count+4*mid,4));
            if(key<packed) lo=mid+1; else hi=mid;
        }
        return 0;
    }
    uint32_t frequency(View a,View b) const {
        uint64_t packed=0;
        for(auto s : {a,b}) {
            if(s.size()%3) return 0;
            for(size_t i=0;i<s.size();i+=3) {
                packed=(packed<<16)|hanAt(s,i);
            }
        }
        return frequency(packed);
    }
    double evidence(uint16_t a,uint16_t b,uint16_t c) const {
        auto f=c==2?0:frequency((uint64_t(b)<<16)|c);
        return pair(b,c)+triple(a,b,c)+(f?.8+.4*std::log1p(f/1200.):0.);
    }
    static uint16_t unit(View text,int i) {
        return i<0?uint16_t(i+2):size_t(i)>=text.size()/3?2:hanAt(text,3*i);
    }
    // Compare long digit candidates as whole sentences independently of
    // the word boundaries used during the search.
    void rescore(Candidate &w) const {
        int n=int(w.text.size()/3);
        w.score-=n;
        for(int i=0;i<=n;++i){
            auto a=unit(w.text,i-2),b=unit(w.text,i-1),c=unit(w.text,i);
            w.score+=.2*pair(b,c)+.1*triple(a,b,c);
            if(i==n)break;
            uint64_t last=(uint64_t(b)<<16)|c;
            if(i>=1)w.score+=.06*std::log1p(frequency(last)/1000.);
            if(i>=2)w.score+=.10*std::log1p(frequency((uint64_t(a)<<32)|last)/1000.);
        }
    }
    // Rerank only complete readings, retaining each original dictionary
    // score for manual edits and keeping the former first choice in reach.
    void chooseSentence(Column &out,bool nine){
        if(out.size()<2 || out[0].shortCode || out[0].text.size()<12)return;
        Text original=out[0].text;
        size_t limit=0;
        while(limit<out.size() && !out[limit].shortCode)++limit;
        size_t shortlist=std::min<size_t>(nine?6:4,limit);
        size_t n=sentenceModel.hasGap()?std::min<size_t>(14,limit):shortlist;
        std::array<double,14> scores{};
        auto insert=[&](size_t i,double joint){
            Candidate w=std::move(out[i]);
            size_t j=i;
            while(j && scores[j-1]<joint){
                out[j]=std::move(out[j-1]);scores[j]=scores[j-1];--j;
            }
            out[j]=std::move(w);scores[j]=joint;
        };
        // Examine both neighbours before spending recurrent steps on the
        // shorter list. Use stable ties throughout, stopping at abbreviations.
        for(size_t i=0;i<n;++i){
            const auto &text=out[i].text;
            const auto &roles=out[i].roles.empty()?text:out[i].roles;
            double joint=out[i].score+.58*sentenceModel.association(roles);
            if(sentenceModel.hasGap()){
                int count=int(text.size()/3);
                joint+=.045*sentenceModel.gapScore(roles)-.4*count;
                for(int k=0;k<=count;++k){
                    auto a=unit(text,k-2),b=unit(text,k-1),c=unit(text,k);
                    joint+=.36*triple(a,b,c);
                    if(k>0 && k<count)joint-=.11*std::log1p(frequency((uint64_t(b)<<16)|c)/1000.);
                }
            }
            insert(i,joint);
        }
        for(size_t i=0;i<shortlist;++i){
            const auto &roles=out[i].roles.empty()?out[i].text:out[i].roles;
            insert(i,scores[i]+.27*(sentenceModel.score(roles)+roles.size()/3));
        }
        if(out.front().text!=original){
            auto old=std::find_if(out.begin()+1,out.end(),[&](const auto &w){return w.text==original;});
            if(old!=out.end())std::rotate(out.begin()+1,old,old+1);
        }
    }
    // Revisit one or two syllables of the leading sentence using both
    // neighbours. A replacement changes only its own and the next two
    // transitions. Key offsets exclude apostrophes in the spelling.
    void recover(View code,Column &out,std::unordered_set<Text> &unique) {
        constexpr size_t preserve=7,alternates=18;
        if(out.size()<preserve)return;
        const auto &best=out.front();
        const Text &text=best.text;
        const int n=int(text.size()/3);
        if(best.shortCode || best.used!=code.size() || n<4 || size_t(n)>code.size())return;
        std::array<size_t,49> offsets{};
        View parts=best.spelling;
        for(int i=0;i<n;++i){
            auto syllable=field(parts,'\'');
            if(syllable.empty())return;
            offsets[i+1]=offsets[i]+syllable.size();
        }
        if(!parts.empty() || offsets[n]!=code.size() || best.spelling.size()!=code.size()+n-1)return;
        std::unordered_set<Text> seen;
        for(size_t i=0;i<preserve;++i)seen.insert(out[i].text);
        std::array<double,50> prefix{};
        for(int i=0;i<=n;++i)prefix[i+1]=prefix[i]+evidence(unit(text,i-2),unit(text,i-1),unit(text,i));
        Column extra;
        extra.reserve(alternates+1);
        for(int i=0;i<n;++i){
            auto a=unit(text,i-2),b=unit(text,i-1);
            double oldGap=sentenceModel.gap(a,b,unit(text,i),unit(text,i+1),unit(text,i+2));
            for(int count=1;count<=2 && i+count<=n;++count){
                size_t start=offsets[i],end=offsets[i+count];
                auto c=unit(text,i+count),d=unit(text,i+count+1);
                double base=prefix[std::min(n+1,i+count+2)]-prefix[i];
                int rank=0;
                for(const auto &w:exact(code.substr(start,end-start))){
                    if(w.shortCode || w.text.size()!=3*size_t(count))continue;
                    if(++rank>18)break;
                    auto x=hanAt(w.text,0),y=hanAt(w.text,w.text.size()-3);
                    if(x==unit(text,i) && (count==1 || y==unit(text,i+1)))continue;
                    double score=evidence(a,b,x)+(count==1?evidence(b,x,c):evidence(b,x,y)+evidence(x,y,c))
                                 +(c==2?0:evidence(y,c,d))-base-1.4*std::log(rank)-.4*count;
                    if(rank<=8 && sentenceModel.hasGap())
                        score+=.5*(sentenceModel.gap(a,b,x,count==1?c:y,count==1?d:c)-oldGap);
                    if(extra.size()>=alternates && score<extra.back().score)continue;
                    Text value=text;
                    value.replace(3*i,3*count,w.text);
                    if(!seen.insert(value).second)continue;
                    Text py=best.spelling;
                    py.replace(start+i,end-start+count-1,w.spelling);
                    retain(extra,{std::move(value),std::move(py),code.size(),score,false},alternates);
                }
            }
        }
        // Alternate with the existing list below rank seven. An alternative
        // already higher in the list stays there without taking a slot.
        size_t pos=preserve;
        for(auto &w:extra){
            if(pos>out.size())break;
            auto old=std::find_if(out.begin()+preserve,out.end(),[&](const auto &v){return v.text==w.text;});
            if(old<out.begin()+pos)continue;
            if(old!=out.end())out.erase(old);
            w.score=out[pos-1].score;
            unique.insert(w.text);
            out.insert(out.begin()+pos,std::move(w));
            pos+=2;
        }
        // Pinyin cannot distinguish 他 and 她. Offer the other reading
        // without touching the head, or rewriting mixed pronoun sentences.
        Column variants;
        for(size_t i=0;i<std::min<size_t>(6,out.size());++i){
            const auto &base=out[i];
            if(base.shortCode || base.used!=code.size())continue;
            bool he=base.text.find("他")!=Text::npos,she=base.text.find("她")!=Text::npos;
            if(he==she || base.text.find("其他")!=Text::npos || base.text.find("吉他")!=Text::npos ||
               base.text.find("他乡")!=Text::npos || base.text.find("利他")!=Text::npos)continue;
            Text alt=base.text;
            for(size_t j=0;j<alt.size();j+=3)
                if(alt.compare(j,3,he?"他":"她")==0)alt.replace(j,3,he?"她":"他");
            if(unique.insert(alt).second)variants.push_back({std::move(alt),base.spelling,base.used,base.score,false});
        }
        size_t slot=10;
        for(auto &variant:variants){
            out.insert(out.begin()+std::min(slot,out.size()),std::move(variant));
            slot+=6;
        }
        if(out.size()>48)out.resize(48);
    }
    double join(View previous,View word) const {
        if(previous.empty() || word.size()>6) return 0;
        for(size_t n=std::min(previous.size()/3,4-word.size()/3);n>0;--n) {
            uint32_t f=frequency(tail(previous,n),word);
            if(f) return std::min(6.,std::log1p(f/6000.)+.45*(n-1));
        }
        return 0;
    }
    // Reuse parsed predictions while scoring neighbouring paths. All
    // retained views refer to the shipped table, never to a user's draft.
    struct Prediction { View token;double score; };
    struct PredictionList {
        View context;
        std::vector<Prediction> words;
    };
    mutable std::vector<PredictionList> predictionCache;
    double transition(View previous,View word) const {
        if(previous.empty())return 0;
        if(predictionCache.empty())predictionCache.resize(512);
        for(size_t n=std::min(previous.size()/3,size_t(4));n>0;--n) {
            auto key=tail(previous,n);
            auto &list=predictionCache[std::hash<View>{}(key)%predictionCache.size()];
            if(list.context!=key){
                auto hit=predictions.find(key);
                if(hit==predictions.end())continue;
                list.context=hit->first;
                list.words.clear();
                auto items=hit->second;
                while(!items.empty()) {
                    auto item=field(items);
                    auto token=field(item,'=');
                    list.words.push_back({token,std::log1p(number(item)/12.)*(n==1?.75:1.50)});
                }
            }
            for(const auto &p:list.words){
                if(p.token.empty() || p.token.front()!=word.front())continue;
                size_t len=std::min(word.size(),p.token.size());
                if(len && !std::memcmp(p.token.data(),word.data(),len))
                    return p.score*(p.token.size()==word.size()?1.:.7);
            }
        }
        return 0;
    }
    // The chosen syllables constrain a prefix of the preedit, not the word
    // boundaries. A word can cover several locks, or only part of the prefix.
    struct Locks {
        std::array<View,49> suffix{};
        Text letters;
        explicit Locks(View filter) {
            while(!filter.empty()) {
                auto rest=filter;
                auto syllable=field(filter,'\'');
                if(syllable.empty() || letters.size()+syllable.size()>48) {
                    letters.clear();return;
                }
                suffix[letters.size()]=rest;
                letters+=syllable;
            }
        }
        bool accepts(const Candidate &word,size_t start) const {
            if(start>=letters.size())return true;
            if(word.shortCode || suffix[start].empty())return false;
            View a=suffix[start],b=word.spelling;
            while(!a.empty() && !b.empty()) {
                if(field(a,'\'')!=field(b,'\''))return false;
            }
            return true;
        }
    };
    static bool better(const Candidate &a,const Candidate &b) { return a.score>b.score; }
    static bool endsInParticle(View word) {
        return word.size()>=6 && View("吗吧呢啦呀嘛啊哦呗哇").find(tail(word,1))!=View::npos;
    }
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
            if(!s.empty()){sounds.emplace_back(s);soundCodes.push_back(digits(s));}
        }
        parse(links,follow);parse(scores,predictions);parse(extras,symbols);
    }
    // These read-only views share the lifetime of their mapped assets.
    void loadLanguage(View bytes){language=table(bytes,"YYB1",4);pairScores.clear();clearPath();}
    void loadTriples(View bytes){triples=table(bytes,"YYT1",5);tripleScores.clear();clearPath();}
    void loadSentence(View bytes){sentenceModel.load(bytes);clearPath();}
    void loadAssociation(View bytes){sentenceModel.loadAssociation(bytes);clearPath();}
    void loadGap(View bytes){sentenceModel.loadGap(bytes);clearPath();}
    void loadUsage(View bytes){
        if(bytes.size()<8 || bytes.substr(0,4)!="YYU1" || bytes.size()==8 ||
           8+9*read(bytes,4,4)!=bytes.size())throw std::runtime_error("Invalid word usage table");
        usageTable=bytes.substr(8);
        cache.clear();clearPath();
    }
    static Text digits(View code) {
        Text r;
        for(auto c:code) if(c>='a' && c<='z') r+="22233344455566677778889999"[c-'a'];
        return r;
    }
    static bool han(View text) {
        if(text.empty() || text.size()%3)return false;
        for(size_t i=0;i<text.size();i+=3) {
            unsigned a=uint8_t(text[i]),b=uint8_t(text[i+1]),c=uint8_t(text[i+2]);
            if((a&0xf0)!=0xe0 || (b&0xc0)!=0x80 || (c&0xc0)!=0x80)return false;
            unsigned point=((a&15)<<12)|((b&63)<<6)|(c&63);
            if(point<0x3400 || point>0x9fff)return false;
        }
        return true;
    }
    static Text letters(View spelling) {
        Text code;
        for(char ch:spelling)if(ch!='\'')code+=ch;
        return code;
    }
    // Exact dictionary spans for on-demand editing. No changes to the
    // incremental sentence chart or the ranking of the original input.
    std::vector<Candidate> replacements(View key) {
        std::vector<Candidate> result;
        for(const auto &w:exact(key))if(!w.shortCode)result.push_back(w);
        return result;
    }
    // Do not infer a personal word from a short generated sentence.
    bool lexical(View code,const Candidate &word){
        if(code.size()<2 || code.size()>24 || word.used!=code.size())return false;
        for(const auto &w:exact(code))
            if(w.shortCode==word.shortCode && w.text==word.text && w.spelling==word.spelling)return true;
        return false;
    }
    void remember(View code,View value) {
        if(code.size()<2 || code.size()>24 || value.size()>24) return;
        if(recent.size()>=128)recent.clear();
        recent[Text(code)]=value;
    }
    bool manuallyChosen(View code,View value) const {
        auto p=recent.find(Text(code));
        return p!=recent.end() && value==p->second;
    }
    void forgetChoice(View code){recent.erase(Text(code));}
    void clearPath() {
        sentenceModel.reset();chart.clear();pathCode.clear();pathFilter.clear();pathContext.clear();
        deadEnd.fill(0);
    }
    void forget() { recent.clear();releaseCache(); }
    void releaseCache() {
        cache.clear();predictionCache.clear();pairScores.clear();tripleScores.clear();joinCounts.clear();
        sentenceModel.forget();clearPath();
    }
    // A tap-only completion must not advance or reorder the active chart.
    Text finishChat(View code,View first,const std::unordered_map<Text,Text> &endings) const {
        if(code.size()<7 || pathCode!=code || !pathFilter.empty() ||
           chart.size()!=code.size()+1 || triples.empty())return {};
        double best=4.35;
        View head,last;
        for(size_t rest=1;rest<=4;++rest){
            size_t at=code.size()-rest;
            if(chart[at].empty())continue;
            const auto &left=chart[at].front();
            auto n=left.text.size();
            if(left.shortCode || n<9 || n>39 || !prefix(left.text,first.substr(0,6)))continue;
            auto hit=endings.find(Text(code.substr(at)));
            if(hit==endings.end())continue;
            View tails=hit->second;
            auto a=hanAt(left.text,n-6),b=hanAt(left.text,n-3);
            for(size_t i=0;i<tails.size();i+=3){
                auto c=hanAt(tails,i);
                double fit=evidence(a,b,c);
                if(fit<1.55)continue;
                double score=fit+.7*pair(c,2)+triple(b,c,2)+.35*(rest-1)-.15*std::log1p(i/3);
                if(score>best && (rest>1 || score>5.4)){best=score;head=left.text;last=tails.substr(i,3);}
            }
        }
        if(last.empty())return {};
        Text text=Text(head)+Text(last);
        return text==first ? Text{} : text;
    }

    std::vector<Text> tones(View code) {
        std::vector<std::pair<double,Text>> ranked;
        if(code.empty())return {};
        const bool nine=code.front()>='2' && code.front()<='9';
        for(size_t i=0;i<sounds.size();++i){
            const auto &py=sounds[i];
            if(!prefix(code,nine?soundCodes[i]:py))continue;
            auto &items=exact(py);
            for(const auto &w:items)if(!w.shortCode && w.spelling==py) {
                ranked.emplace_back(w.score+.45*py.size(),py);
                break;
            }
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
        const bool sentence=!language.empty() && len>=contextMin;
        auto keep=personal?recent.find(Text(code)):recent.end();
        const size_t width=sentence?(nine?12:10):(nine?8:6);
        const bool longNine=sentence && nine && len>=longNineMin;
        Locks locks(filter);
        if(!prefix(code,nine?digits(locks.letters):locks.letters) || locks.letters.empty()){
            filter={};locks.letters.clear();
        }
        // A numeric bucket is capped at 64 entries. Once all keys in a span
        // are explicit, use the letter bucket to recover less common readings.
        auto span=[&](size_t start,size_t end)->const Column &{
            View source=end<=locks.letters.size()?View(locks.letters):code;
            return exact(source.substr(start,end-start),filter.empty()?start:deadEnd.size());
        };
        // A single preedit can reuse earlier columns while its exact context
        // and syllable locks stay unchanged. The UI clears this on field exit.
        context=tail(context,4);
        if(context!=pathContext || filter!=pathFilter || !personal ||
           (pathCode.size()<contextMin)!=(len<contextMin) ||
           (nine && (pathCode.size()<longNineMin)!=(len<longNineMin)))clearPath();
        if(chart.empty())chart.emplace_back(1);
        size_t shared=0;
        while(shared+1<len && shared<pathCode.size() && code[shared]==pathCode[shared])++shared;
        while(chart.size()>shared+1)chart.pop_back();
        for(size_t i=0;i<pathCode.size();++i)if(deadEnd[i]>shared)deadEnd[i]=0;
        pathCode=code; pathFilter=filter; pathContext=context;
        std::vector<Candidate> full;
        // Cache entries stay alive until the next lookup. Sort pointers,
        // then copy only partial matches that fit the final candidate list.
        std::vector<const Candidate*> partial;
        for(size_t end=1;end<len;++end) {
            if(deadEnd[0] && end>=deadEnd[0])break;
            size_t count=0;
            for(auto &w:span(0,end))if(!w.shortCode && locks.accepts(w,0)){
                partial.push_back(&w);
                if(++count==16)break;
            }
        }
        for(size_t end=chart.size();end<=len;++end) {
            chart.emplace_back();
            auto &column=chart.back();
            column.reserve(width+1);
            for(size_t start=end>38?end-38:0;start<end;++start) {
                if(chart[start].empty() || (deadEnd[start] && end>=deadEnd[start]))continue;
                const auto &items=span(start,end);
                int seen=0;
                for(const auto &word:items) {
                    if(!locks.accepts(word,start))continue;
                    if(start && word.shortCode)continue;
                    if(start && ++seen>(sentence?12:6))break;
                    if(sentence)prepare(word);
                    int tried=0;
                    for(const auto &left:chart[start]){
                        if(seen>6 && ++tried>2)break;
                        double score=left.score+word.score;
                        // Avoid over-segmenting ambiguous keys into many
                        // short syllables. The word pool contains BMP Han only.
                        if(!word.shortCode)score-=(longNine?1.8:.8)*(word.text.size()/3);
                        if(!word.shortCode && word.text.size()>=9)score+=longNine?2.5:1.9;
                        if(!start)score+=join(context,word.text);
                        score+=transition(start?View(left.text):context,word.text);
                        if(sentence && !word.shortCode){
                            score+=fluency(left.text,word.text)+phraseFit(left.text,word.text);
                            score+=word.usageBias;
                            if(word.properName)score+=start?3.:5.;
                        }
                        if(start && left.shortCode)score-=4;
                        // The last column becomes an interior column on the
                        // next keypress. Keep a wider shortlist for terminal
                        // scores and let an explicit selection survive.
                        bool prune=sentence && column.size()==width && score<column.back().score-2;
                        if(prune && (end<len || (keep==recent.end() && score<column.back().score-10)))continue;
                        Candidate path{left.text+word.text,start?left.spelling+"'"+word.spelling:word.spelling,
                                       end,score,left.shortCode||word.shortCode};
                        if(sentence && !path.shortCode && (word.properName || !left.roles.empty())){
                            path.roles=left.roles.empty()?left.text:left.roles;
                            if(word.properName)path.roles+="他";else path.roles+=word.text;
                        }
                        if(end!=len){retain(column,std::move(path),width);continue;}
                        if(!prune)retain(column,path,width);
                        // These are preferences for the current endpoint
                        // only. They must not leak into a longer preedit.
                        if(!path.shortCode && endsInParticle(path.text))path.score+=2.;
                        if(!start && !word.shortCode && nine)path.score+=clockBonus(word.text,hour);
                        if(sentence && !path.shortCode && path.text.size()>=9){
                            const size_t last=path.text.size()-3;
                            path.score+=pairScale*pair(hanAt(path.text,last),2)
                                       +triple(hanAt(path.text,last-3),hanAt(path.text,last),2);
                        }
                        full.push_back(std::move(path));
                    }
                }
            }
        }
        // Merge terminal segmentations independently from the chart so
        // endpoint-only bonuses do not affect the next keystroke.
        std::unordered_map<Text,const Candidate *> totals;
        totals.reserve(full.size());
        for(auto &w:full)if(!w.shortCode){
            auto entry=totals.emplace(w.text+w.spelling,&w);
            if(!entry.second){
                auto prior=entry.first->second;
                w.score=combine(prior->score,w.score);
                if(w.roles.empty())w.roles=prior->roles;
                entry.first->second=&w;
            }
        }
        if(len<=5 && filter.empty() && (full.empty() || len==1 || (!nine && full.front().shortCode))) {
            for(size_t i=0;i<sounds.size();++i){
                const auto &py=sounds[i];
                if(!prefix(nine?soundCodes[i]:py,code))continue;
                unsigned n=0;
                for(const auto &w:exact(py)) {
                    if(w.shortCode || w.text.size()!=3)continue;
                    full.push_back({w.text,py,len,w.score-2.6,true});
                    if(++n==2)break;
                }
            }
        }
        if(len>=3 && full.size()<6 && len>locks.letters.size()) {
            size_t at=lower(code);
            for(size_t i=at;i<std::min(size,at+48);++i) {
                auto key=keyAt(offset(i));
                if(!prefix(key,code))break;
                if(key.size()==len || key.size()>len+3)continue;
                unsigned n=0;
                for(auto &w:exact(key)) {
                    if(w.shortCode || !locks.accepts(w,0)) continue;
                    full.push_back({w.text,w.spelling,len,w.score-2.9-(key.size()-len)*.5,true});
                    if(++n==2)break;
                }
            }
        }
        if(keep!=recent.end())
            for(auto &w:full)if(w.text==keep->second)w.score+=100;
        std::stable_sort(full.begin(),full.end(),better);
        std::stable_sort(partial.begin(),partial.end(),[](auto a,auto b){
            return a->score+.8*a->used>b->score+.8*b->used;
        });
        std::unordered_set<Text> unique;
        std::vector<Candidate> result;
        for(auto &w:full){
            if(unique.insert(w.text).second)result.push_back(std::move(w));
            if(result.size()==(sentence?42:32))break;
        }
        if(longNine && filter.empty() && (!personal || keep==recent.end())){
            auto end=result.begin();
            while(end!=result.end() && !end->shortCode)rescore(*end++);
            std::stable_sort(result.begin(),end,better);
        }
        if(sentence && filter.empty()){
            if(sentenceModel.loaded() && keep==recent.end())chooseSentence(result,nine);
            recover(code,result,unique);
        }
        auto ext=symbols.find(code);
        if(ext!=symbols.end() && filter.empty()) {
            size_t i=std::min(size_t(2),result.size());
            auto items=ext->second;
            while(!items.empty()){
                auto s=field(items);
                result.insert(result.begin()+i++,Candidate{Text(s),Text(code),len,0,false});
            }
        }
        for(auto w:partial){
            if(result.size()>=64)break;
            if(unique.insert(w->text).second)result.push_back(*w);
        }
        if(!personal){clearPath();sentenceModel.forget();}
        return result;
    }
};

// ASCII preedit only. Neither a cursor move nor a syllable choice writes to
// the host. Editing a suffix keeps all complete syllables to its left.
struct Composition {
    Text code,locked;
    size_t cursor=0;
    size_t pinned() const {
        return locked.size()-std::count(locked.begin(),locked.end(),'\'');
    }
    View remaining() const { return View(code).substr(pinned()); }
    void clear() { code.clear();locked.clear();cursor=0; }
    void undo() {
        auto pos=locked.rfind('\'');
        if(pos==Text::npos)locked.clear();else locked.resize(pos);
    }
    bool pin(View syllable) {
        if(syllable.empty() || syllable.find_first_not_of("abcdefghijklmnopqrstuvwxyz")!=View::npos)return false;
        auto rest=remaining();
        if(rest.empty())return false;
        Text keys=rest.front()<='9'?Decoder::digits(syllable):Text(syllable);
        if(rest.substr(0,keys.size())!=keys)return false;
        if(!locked.empty())locked+='\'';
        locked+=syllable;
        return true;
    }
    void move(int delta) { cursor=size_t(std::clamp(int(cursor)+delta,0,int(code.size()))); }
    bool insert(char key) {
        if(code.size()>=48 || !((key>='a' && key<='z') || (key>='2' && key<='9')))return false;
        if(!code.empty() && (code.front()<='9')!=(key<='9'))return false;
        while(pinned()>cursor)undo();
        code.insert(cursor,1,key);++cursor;
        return true;
    }
    void erase() {
        if(!cursor)return;
        --cursor;code.erase(cursor,1);
        while(pinned()>cursor)undo();
    }
    void consume(size_t n) {
        code.erase(0,n);
        cursor=cursor>n?cursor-n:0;
        while(n && !locked.empty()) {
            auto cut=locked.find('\'');
            if(cut==Text::npos || cut>n){locked.clear();break;}
            n-=cut;locked.erase(0,cut+1);
        }
    }
};
} // namespace yuyan
