#pragma once
#include "Decoder.hpp"

namespace yuyan {

// Independent, tap-only suggestions. They never enter Decoder::lookup,
// so Space and punctuation still accept the ordinary first candidate.
class Chat {
    struct Entry {
        Text text;
        std::array<Text,3> letters,digits;
    };
    std::vector<Entry> entries;
    std::unordered_map<uint32_t,std::vector<size_t>> starts;
    std::unordered_map<Text,Text> endings;
    void addEnding(View key,View ch){
        for(size_t n=1;n<key.size() && n<=4;++n){
            auto &pool=endings[Text(key.substr(0,n))];
            if(pool.size()<64*3 && pool.find(ch)==Text::npos)pool+=ch;
        }
    }
    static uint32_t prefix(View keys){
        return (uint32_t(uint8_t(keys[0]))<<16)|(uint32_t(uint8_t(keys[1]))<<8)|uint8_t(keys[2]);
    }
public:
    size_t size() const {return entries.size();}
    void load(View data){
        entries.clear();starts.clear();endings.clear();
        while(!data.empty()){
            size_t nl=data.find('\n');
            View line=data.substr(0,nl);
            data.remove_prefix(nl==View::npos?data.size():nl+1);
            if(!line.empty() && line.back()=='\r')line.remove_suffix(1);
            auto a=line.find('\t'),b=line.rfind('\t');
            if(a==b)continue;
            auto text=line.substr(0,a),py=line.substr(a+1,b-a-1),count=line.substr(b+1);
            if(text.size()<9 || text.size()>24 || !Decoder::han(text) ||
               count.empty() || count.find_first_not_of("0123456789")!=View::npos ||
               py.empty() || py.size()>57 || py.front()=='\'' || py.back()=='\'' ||
               py.find("''")!=View::npos || py.find_first_not_of("abcdefghijklmnopqrstuvwxyz'")!=View::npos)continue;
            Text initials;
            for(size_t i=0;i<py.size();++i)if(!i || py[i-1]=='\'')initials+=py[i];
            if(initials.size()!=text.size()/3)continue;
            View remaining=py;
            for(size_t i=0;i<text.size();i+=3){
                auto end=remaining.find('\'');
                auto key=remaining.substr(0,end),ch=text.substr(i,3);
                addEnding(key,ch);
                addEnding(Decoder::digits(key),ch);
                remaining.remove_prefix(end==View::npos?remaining.size():end+1);
            }
            Text mixed=Text(py.substr(0,py.find('\'')))+initials.substr(1);
            Entry row{Text(text),{std::move(initials),std::move(mixed),Decoder::letters(py)},{}};
            for(size_t i=0;i<3;++i){
                row.digits[i]=Decoder::digits(row.letters[i]);
                for(auto &key:{View(row.letters[i]),View(row.digits[i])}){
                    auto &bucket=starts[prefix(key)];
                    if(bucket.empty() || bucket.back()!=entries.size())bucket.push_back(entries.size());
                }
            }
            entries.push_back(std::move(row));
        }
    }
    std::vector<Text> matches(const Composition &draft,bool enabled,View first={},const Decoder *decoder=nullptr) const {
        View input=draft.code;
        if(!enabled || input.size()<3 || draft.cursor!=input.size() || !draft.locked.empty())return {};
        auto hit=starts.find(prefix(input));
        std::vector<Text> result;
        // The file is frequency-ordered. Try initials, first syllable plus
        // initials, then incomplete full spellings, in that order.
        if(hit!=starts.end())for(size_t mode=0;mode<3;++mode)for(size_t i:hit->second){
            const auto &entry=entries[i];
            const auto &key=(input.front()<='9'?entry.digits:entry.letters)[mode];
            if(mode<2?key!=input:key.size()<=input.size() || key.compare(0,input.size(),input)!=0)continue;
            if(entry.text==first || (!result.empty() && result.front()==entry.text))continue;
            result.push_back(entry.text);
            if(result.size()==2)return result;
        }
        if(result.empty() && decoder){
            auto tail=decoder->finishChat(input,first,endings);
            if(!tail.empty())result.push_back(std::move(tail));
        }
        return result;
    }
};

} // namespace yuyan
