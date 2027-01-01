#pragma once
#include "Decoder.hpp"

namespace yuyan {

// Keep idioms outside the decoding chart. Their pinyin is only a filter on
// the missing part of a literal prefix already typed with this keyboard.
class Idioms {
    struct Entry {
        Text text,letters,digits;
        std::array<uint8_t,16> offset{};
    };
    std::unordered_map<Text,std::vector<Entry>> starts;
public:
    static constexpr size_t maxBytes=16*3;
    void load(View data){
        starts.clear();
        while(!data.empty()){
            size_t nl=data.find('\n');
            View line=data.substr(0,nl);
            data.remove_prefix(nl==View::npos?data.size():nl+1);
            if(!line.empty() && line.back()=='\r')line.remove_suffix(1);
            auto tab=line.find('\t');
            if(tab<9 || tab>maxBytes || !Decoder::han(line.substr(0,tab)))continue;
            View py=line.substr(tab+1);
            if(py.empty() || py.size()>16*7-1)continue;
            Entry item;
            size_t count=0;
            while(!py.empty() && count<tab/3){
                auto cut=py.find('\'');
                auto sound=py.substr(0,cut);
                if(sound.empty() || sound.size()>6 || cut==py.size()-1 ||
                   sound.find_first_not_of("abcdefghijklmnopqrstuvwxyz")!=View::npos)break;
                item.offset[count++]=uint8_t(item.letters.size());
                item.letters+=sound;
                py.remove_prefix(cut==View::npos?py.size():cut+1);
            }
            if(!py.empty() || count!=tab/3)continue;
            item.text=line.substr(0,tab);
            item.digits=Decoder::digits(item.letters);
            starts[Text(line.substr(0,6))].push_back(std::move(item));
        }
    }

    Text suffix(View recent,View code) const {
        if(recent.size()>maxBytes)recent.remove_prefix(recent.size()-maxBytes);
        if(!Decoder::han(recent))return {};
        for(;recent.size()>=6;recent.remove_prefix(3)){
            auto hit=starts.find(Text(recent.substr(0,6)));
            if(hit==starts.end())continue;
            bool found=false,complete=false;
            View match;
            for(const auto &entry:hit->second){
                if(View(entry.text).substr(0,recent.size())!=recent)continue;
                found=true;
                if(entry.text.size()==recent.size()){complete=true;continue;}
                if(!code.empty()){
                    View key=code.front()<='9'?entry.digits:entry.letters;
                    if(key.substr(entry.offset[recent.size()/3],code.size())!=code)continue;
                }
                if(!match.empty() && match!=entry.text)return {};
                match=entry.text;
            }
            // Never fall back to an unrelated shorter prefix after a conflict.
            if(!found)continue;
            if(match.empty() || (complete && code.empty()))return {};
            if(recent.size()*2<match.size() && code.size()<2)return {};
            return Text(match.substr(recent.size()));
        }
        return {};
    }
};

// Only our own consecutive Han commits are kept. The ordinary decoder still
// receives at most four characters, even for a sixteen-character saying.
class RecentInput {
    Text recent,keys;
    size_t left=0;
    double last=0;
public:
    static constexpr double lifetime=30;
    void cancelUndo(){keys.clear();left=0;}
    void clear(){recent.clear();cancelUndo();}
    bool empty() const {return recent.empty() && !left && keys.empty();}
    void expire(double now){
        if(now<last || now-last>=lifetime)clear();
    }
    View previous() const {
        return View(recent).substr(recent.size()>12?recent.size()-12:0);
    }
    void append(View value,double now){
        expire(now);
        cancelUndo();
        if(!Decoder::han(value)){clear();return;}
        recent+=value;
        if(recent.size()>Idioms::maxBytes)recent.erase(0,recent.size()-Idioms::maxBytes);
        last=now;
    }
    Text offer(const Idioms &table,const Composition &draft,bool enabled) const {
        if(!enabled || draft.cursor!=draft.code.size() || !draft.locked.empty())return {};
        return table.suffix(recent,draft.code);
    }

    // The proxy cannot confirm a deletion. Count explicit user backspaces
    // only to bound auto-repeat and offer the original keys, never to issue
    // extra deletes or to reconstruct document contents.
    void trackTail(size_t count,View code){
        if(!count || count*3>recent.size())return;
        left=count;keys=code;
    }
    bool backspace(){
        recent.clear();
        if(!left){cancelUndo();return false;}
        return --left==0;
    }
    bool canRestore() const {return !left && !keys.empty();}
    bool restore(Composition &draft){
        if(!draft.code.empty() || !canRestore())return false;
        draft={keys,{},keys.size()};
        clear();
        return true;
    }
};

} // namespace yuyan
