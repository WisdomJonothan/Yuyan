#include "../ios/Decoder.hpp"
#include <chrono>
#include <fstream>
#include <iostream>
#include <random>
#include <sstream>

using namespace yuyan;
static Text load(const Text &path){
    std::ifstream file(path,std::ios::binary);
    if(!file)throw std::runtime_error("Cannot read "+path);
    std::ostringstream out;out<<file.rdbuf();return out.str();
}
static void check(bool ok,const Text &name){
    if(!ok)throw std::runtime_error("Failed: "+name);
}
int main(int argc,char **argv) {
    Text dir=argc>=2?Text(argv[1])+"/":"mobile/ios/Resources/";
    auto dictionary=load(dir+"pinyin.yym"), joins=load(dir+"joins.bin"),
        sounds=load(dir+"syllables.txt"), follow=load(dir+"follow.tsv"),
        qwen=load(dir+"qwen-context.tsv"), symbols=load(dir+"symbols.tsv");
    Decoder d(dictionary,joins,sounds,follow,qwen,symbols);
    check(d.lookup("nihao").at(0).text=="你好","full");
    check(d.lookup("64426").at(0).text=="你好","nine");
    check(d.lookup("64426","ni").at(0).text=="你好","syllable");
    check(d.lookup("92626","","",8).at(0).text=="早安","morning");
    check(d.lookup("92626","","",21).at(0).text=="晚安","evening");
    auto tones=d.tones("64426");
    check(std::find(tones.begin(),tones.end(),"ni")!=tones.end(),"tones");
    check(!d.after("电").empty(),"association");
    auto emoticons=d.lookup("xiaolian");
    check(std::any_of(emoticons.begin(),emoticons.end(),[](auto &w){return w.text=="😊";}),"symbols");
    auto original=d.lookup("huifu").at(0).text;
    auto other=d.lookup("huifu").at(1).text;
    d.remember("huifu",other);
    check(d.lookup("huifu").at(0).text==other,"memory");
    check(d.lookup("huifu","","",-1,false).at(0).text==original,"private");
    d.forget();check(d.lookup("huifu").at(0).text==original,"clear");
    for(Text code:{"nihao","64426","woxiangqubeijing","92626","shurufa","xiawuliangdiankaihui"}){
        d.clearPath();
        auto cold=d.lookup(code);
        d.clearPath();
        std::vector<Candidate> warm;
        for(size_t i=1;i<=code.size();++i)warm=d.lookup(code.substr(0,i));
        check(warm.size()==cold.size(),"incremental length");
        for(size_t i=0;i<cold.size();++i)check(warm[i].text==cold[i].text,"incremental rank");
    }
    check(d.lookup("").empty() && d.lookup(Text(49,'2')).empty(),"bounds");
    std::mt19937 r(42);
    for(int i=0;i<1000;++i){
        Text code;
        unsigned count=1+r()%48;
        for(unsigned j=0;j<count;j++) code+=i%2?'2'+r()%8:'a'+r()%26;
        auto rows=d.lookup(code);
        for(auto &w:rows)check(w.used>0 && w.used<=code.size() && !w.text.empty(),"ranges");
    }
    for(int a=2;a<argc;++a)for(bool nine:{false,true}){
        std::ifstream file(argv[a]);check(bool(file),argv[a]);
        Text row;
        int n=0,hit=0,five=0;
        std::vector<double> times;
        while(std::getline(file,row)){
            if(row.empty() || row.front()=='#')continue;
            if(row.back()=='\r')row.pop_back();
            auto i=row.find('\t');
            if(i==Text::npos)continue;
            Text code=row.substr(0,i),want=row.substr(i+1);
            code.erase(std::remove(code.begin(),code.end(),'\''),code.end());
            if(nine)code=Decoder::digits(code);
            ++n;
            std::vector<Candidate> rows;
            for(size_t k=1;k<=code.size();++k){
                auto start=std::chrono::steady_clock::now();
                rows=d.lookup(code.substr(0,k));
                times.push_back(std::chrono::duration<double,std::milli>(std::chrono::steady_clock::now()-start).count());
            }
            for(size_t k=0;k<std::min(size_t(5),rows.size());++k){
                if(rows[k].text==want && rows[k].used==code.size()){if(!k)hit++;five++;break;}
            }
        }
        check(n>0,"sample");
        std::sort(times.begin(),times.end());
        std::cout<<argv[a]<<" layout="<<(nine?9:26)<<" top1="<<hit<<"/"<<n<<" top5="<<five<<"/"<<n
                 <<" p50="<<times[times.size()/2]<<"ms p95="<<times[times.size()*95/100]<<"ms\n";
    }
    std::cout<<"iOS decoder checks passed.\n";
}
