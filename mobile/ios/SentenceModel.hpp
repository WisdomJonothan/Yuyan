#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <stdexcept>
#include <string_view>
#include <vector>

namespace yuyan {

// YYN1, YYS1 and YYG1 are read directly from the keyboard's mapped resources.
// The large quantized input and output rows remain in those mappings.
class SentenceModel {
    using Bytes=std::string_view;
    static constexpr size_t vocab=6144,hidden=64,gates=3*hidden;
    static constexpr size_t alphabet=16,outputBias=alphabet+2*vocab;
    static constexpr size_t weights=outputBias+4*vocab,recurrentBias=weights+4*hidden*gates;
    static constexpr size_t inputScale=recurrentBias+4*gates,inputRows=inputScale+4*vocab;
    static constexpr size_t outputScale=inputRows+vocab*gates,outputRows=outputScale+4*vocab;
    using State=std::array<float,hidden>;
    static constexpr size_t common=2560;
    static constexpr size_t gapWidth=96,gapBias=alphabet+2*vocab;
    static constexpr size_t gapScale=gapBias+4*vocab,gapRows=gapScale+4*vocab;
    Bytes data,associations,gapData;
    std::vector<uint16_t> index;
    std::vector<float> matrix;
    std::array<float,gates> bias{};
    struct Node {
        State h;
        double total;
        uint16_t id;
        size_t child=0,sibling=0;
    };
    std::vector<Node> trie;
    size_t used=0;

    // All supported iOS architectures are little endian. memcpy permits
    // unaligned data without aliasing mapped bytes as C++ float objects.
    template<class T> static T read(Bytes bytes,size_t offset){
        T value;
        std::memcpy(&value,bytes.data()+offset,sizeof value);
        return value;
    }
    static double sigmoid(double x){return 1./(1.+std::exp(-x));}
    uint16_t token(Bytes text,size_t pos) const {
        unsigned a=uint8_t(text[pos]),b=uint8_t(text[pos+1]),c=uint8_t(text[pos+2]);
        return index[((a&15)<<12)|((b&63)<<6)|(c&63)];
    }
    State advance(const State &previous,uint16_t input) const {
        auto gate=bias;
        // Contiguous inner loop over independent gates allows SIMD without
        // changing the accumulation order of the 64 recurrent products.
        for(size_t k=0;k<hidden;++k){
            auto row=matrix.data()+k*gates;
            for(size_t i=0;i<gates;++i)gate[i]+=previous[k]*row[i];
        }
        const float scale=read<float>(data,inputScale+4*input);
        const char *x=data.data()+inputRows+gates*input;
        State next;
        for(size_t i=0;i<hidden;++i){
            double r=sigmoid(int8_t(x[i])*scale+gate[i]);
            double z=sigmoid(int8_t(x[hidden+i])*scale+gate[hidden+i]);
            double n=2*sigmoid(2*(int8_t(x[2*hidden+i])*scale+r*gate[2*hidden+i]))-1;
            next[i]=float(n+z*(previous[i]-n));
        }
        return next;
    }
    double output(const State &h,uint16_t target) const {
        const char *o=data.data()+outputRows+hidden*target;
        const float scale=read<float>(data,outputScale+4*target);
        float dot=0;
        for(size_t i=0;i<hidden;++i)dot+=int8_t(o[i])*h[i];
        return dot*scale+read<float>(data,outputBias+4*target)-(target?0.f:5.f);
    }
    double gapTokens(uint16_t a,uint16_t b,uint16_t x,uint16_t d,uint16_t e) const {
        if(!x)return -12;
        const char *rows=gapData.data()+gapRows;
        auto left2=rows+a*gapWidth,left1=rows+(vocab+b)*gapWidth;
        auto right1=rows+(2*vocab+d)*gapWidth,right2=rows+(3*vocab+e)*gapWidth;
        auto output=rows+(4*vocab+x)*gapWidth;
        int total=0;
        for(size_t k=0;k<gapWidth;++k){
            int h=int8_t(left2[k])+int8_t(left1[k])+int8_t(right1[k])+int8_t(right2[k]);
            total+=std::clamp(h,-32,32)*int8_t(output[k]);
        }
        return read<float>(gapData,gapBias+4*x)+total*double(read<float>(gapData,gapScale+4*x))/32;
    }
public:
    bool loaded() const {return !data.empty();}
    void load(Bytes bytes){
        static_assert(sizeof(float)==4);
        if(bytes.size()!=outputRows+vocab*hidden || bytes.substr(0,4)!="YYN1" ||
           read<uint32_t>(bytes,4)!=vocab || read<uint32_t>(bytes,8)!=hidden || read<uint32_t>(bytes,12)!=1)
            throw std::runtime_error("Invalid sentence model");
        std::vector<uint16_t> ids(65536);
        for(size_t i=0;i<vocab;++i){
            uint16_t ch=read<uint16_t>(bytes,alphabet+2*i);
            if((i<3 && ch!=i) || (i>=3 && (ch<0x3400 || ids[ch])))
                throw std::runtime_error("Invalid sentence vocabulary");
            ids[ch]=uint16_t(i);
            for(auto offset:{outputBias,inputScale,outputScale}){
                float f=read<float>(bytes,offset+i*4);
                if(!std::isfinite(f) || std::abs(f)>1024 || (offset!=outputBias && f<=0))
                    throw std::runtime_error("Invalid sentence model scale");
            }
        }
        std::vector<float> transposed(hidden*gates);
        std::array<float,gates> b;
        for(size_t i=0;i<gates;++i){
            b[i]=read<float>(bytes,recurrentBias+4*i);
            if(!std::isfinite(b[i]) || std::abs(b[i])>1024)throw std::runtime_error("Invalid recurrent bias");
            for(size_t k=0;k<hidden;++k){
                float w=read<float>(bytes,weights+4*(i*hidden+k));
                if(!std::isfinite(w) || std::abs(w)>1024)throw std::runtime_error("Invalid recurrent weight");
                transposed[k*gates+i]=w;
            }
        }
        trie.resize(384);
        data=bytes;associations={};gapData={};
        index=std::move(ids);matrix=std::move(transposed);bias=b;
        trie[0]={advance({},1),0.,1};
        forget();
    }
    void loadAssociation(Bytes bytes){
        if(!loaded() || bytes.size()!=8+common*common/2 || bytes.substr(0,4)!="YYS1" ||
           read<uint32_t>(bytes,4)!=common)throw std::runtime_error("Invalid sentence association table");
        associations=bytes.substr(8);
    }
    void loadGap(Bytes bytes){
        if(!loaded() || bytes.size()!=gapRows+5*vocab*gapWidth || bytes.substr(0,4)!="YYG1" ||
           read<uint32_t>(bytes,4)!=vocab || read<uint32_t>(bytes,8)!=gapWidth ||
           read<uint32_t>(bytes,12)!=32 || bytes.substr(alphabet,2*vocab)!=data.substr(alphabet,2*vocab))
            throw std::runtime_error("Invalid gap model or vocabulary");
        for(size_t i=0;i<vocab;++i){
            float bias=read<float>(bytes,gapBias+4*i),scale=read<float>(bytes,gapScale+4*i);
            if(!std::isfinite(bias) || std::abs(bias)>1024 || !std::isfinite(scale) || scale<=0 || scale>1024)
                throw std::runtime_error("Invalid gap model weights");
        }
        gapData=bytes;
    }
    bool hasGap() const {return !gapData.empty();}
    double gap(uint16_t a,uint16_t b,uint16_t c,uint16_t d,uint16_t e) const {
        return hasGap()?gapTokens(index[a],index[b],index[c],index[d],index[e]):0;
    }
    double gapScore(Bytes text) const {
        if(!hasGap())return 0;
        if(text.size()%3 || text.size()>3*48)throw std::runtime_error("Expected BMP Han sentence");
        std::array<uint16_t,52> ids;
        size_t n=text.size()/3;
        ids[0]=ids[1]=1;ids[n+2]=ids[n+3]=2;
        for(size_t i=0;i<n;++i)ids[i+2]=token(text,3*i);
        double score=0;
        for(size_t i=0;i<n;++i)score+=gapTokens(ids[i],ids[i+1],ids[i+2],ids[i+3],ids[i+4]);
        return score;
    }
    // Non-neighbouring characters can disambiguate a sentence even across
    // long spans. The association table uses the same token IDs as YYN1.
    double association(Bytes text) const {
        if(associations.empty())return 0;
        if(text.size()%3 || text.size()>3*48)throw std::runtime_error("Expected BMP Han sentence");
        std::array<uint16_t,48> ids;
        int total=0;
        for(size_t j=0;j<text.size()/3;++j){
            auto b=ids[j]=token(text,j*3);
            if(b<3 || b>=common)continue;
            for(size_t i=0;i+1<j;++i){
                auto a=ids[i];
                if(a<3 || a>=common)continue;
                size_t at=a*common+b;
                int packed=uint8_t(associations[at/2]);
                total+=((at&1)?packed>>4:packed&15)-7;
            }
        }
        return total*.25;
    }

    // Prefix states are per-decoder, bounded, discarded when leaving a
    // preedit and wiped on privacy changes. Slot zero holds only BOS.
    void reset(){
        if(!loaded())return;
        used=1;trie[0].child=0;
    }
    void forget(){
        if(!loaded())return;
        std::fill(trie.begin()+1,trie.end(),Node{});
        reset();
    }
    double score(Bytes text){
        if(!loaded())throw std::runtime_error("Missing sentence model");
        if(text.size()%3 || text.size()>3*48)throw std::runtime_error("Expected BMP Han sentence");
        if(used+text.size()/3>=trie.size())reset();
        size_t at=0;
        for(size_t p=0;p<text.size();p+=3){
            uint16_t id=token(text,p);
            size_t next=trie[at].child;
            while(next && trie[next].id!=id)next=trie[next].sibling;
            if(!next){
                next=used++;
                const auto &parent=trie[at];
                trie[next]={advance(parent.h,id),parent.total+output(parent.h,id),id,0,parent.child};
                trie[at].child=next;
            }
            at=next;
        }
        return trie[at].total+output(trie[at].h,2);
    }
};

} // namespace yuyan
