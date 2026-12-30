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
static void checkSegmentationMass(){
    // A tiny YYM3 fixture with two ways to spell the same output. The
    // repeated reference to the whole word must not count as a third way.
    Text pool,index,records;
    auto u32=[](size_t value){
        Text bytes;
        for(int i=0;i<4;i++)bytes+=char((value>>(8*i))&255);
        return bytes;
    };
    auto word=[&](Text text,Text pronunciation){
        Text ref=u32(pool.size());
        pool+=Text(2,'\0')+char(text.size())+char(pronunciation.size())+text+pronunciation;
        return ref;
    };
    auto key=[&](Text code,Text refs){
        index+=u32(16+3*4+records.size());
        records+=char(code.size())+code+char(refs.size()/4)+refs;
    };
    Text a=word("安","an"),b=word("白","bai"),ab=word("安白","an'bai");
    key("an",a);key("anbai",ab+ab);key("bai",b);
    Text bytes="YYM3"+u32(3)+u32(16+index.size()+records.size())+u32(3)+index+records+pool;
    Decoder test(bytes,{},{},{},{},{});
    test.lookup("an");
    const auto rows=test.lookup("anbai");
    check(rows.at(0).text=="安白" && std::abs(rows.at(0).score-(-1.6+std::log(2.)))<1e-8,
          "two distinct segmentations, no duplicate source bonus");
}
static void editChecks(Decoder &d){
    for(bool nine:{false,true}){
        auto keys=[&](Text letters){return nine?Decoder::digits(letters):letters;};
        Composition q;
        for(auto ch:keys("xian"))check(q.insert(ch),"enter syllables");
        auto sounds=d.tones(q.remaining());
        for(Text reading:{"xi","xian"})
            check(std::find(sounds.begin(),sounds.end(),reading)!=sounds.end(),"ambiguous syllable");
        check(q.pin("xi") && q.pin("an") && q.remaining().empty(),"two syllables");
        auto city=d.lookup(q.code,q.locked);
        check(std::any_of(city.begin(),city.end(),[](auto &w){return w.text=="西安";}),"explicit split");
        for(auto &w:city)check(w.spelling=="xi" || w.spelling=="xi'an","syllable boundary");
        q.undo();
        check(q.locked=="xi" && q.remaining()==keys("an"),"undo last syllable");
        q.clear();
        for(auto ch:keys("nihao"))q.insert(ch);
        check(q.pin("ni") && q.pin("hao") && !q.pin("ma"),"pin bounds");
        for(auto ch:keys("ma"))q.insert(ch);
        auto answers=d.lookup(q.code,q.locked);
        check(!answers.empty() && answers[0].spelling.find("ni'hao'")==0,"continue after lock");
        q.erase();
        check(q.locked=="ni'hao" && q.remaining()==keys("m"),"delete suffix");
        q.move(-1);q.erase();
        check(q.code==keys("niham") && q.locked=="ni" && q.cursor==4,"delete in middle");
        q.insert(keys("o")[0]);
        check(q.code==keys("nihaom") && q.pin("hao"),"insert in middle");
        q.move(40);q.erase();
        check(d.lookup(q.code,q.locked).at(0).text=="你好","corrected choice");
        q.consume(2);
        check(q.code==keys("hao") && q.locked=="hao" && q.cursor==3,"keep suffix after partial choice");
        q.move(-40);q.erase();
        check(q.code==keys("hao") && q.cursor==0,"start boundary");
        q.insert(keys("a")[0]);
        check(q.code==keys("ahao") && q.locked.empty(),"invalidate overlapping locks");
    }
    auto choices=d.tones("92626");
    for(Text py:{"zao","wan"})
        check(std::find(choices.begin(),choices.end(),py)!=choices.end(),"disambiguation chip");
    check(d.lookup("92626","zao","",21).at(0).text=="早安","override evening");
    check(d.lookup("92626","wan","",8).at(0).text=="晚安","override morning");
    check(d.lookup("92626","zao'an","",21).at(0).text=="早安","two locked syllables");
    Composition q;
    for(int i=0;i<48;i++)check(q.insert('2'),"bounded insertion");
    check(!q.insert('2') && !q.pin("ni") && !q.pin("'") && !q.pin(""),"invalid edit");
}
static void checkRandomEdits(Decoder &d){
    std::mt19937 random(31415);
    for(bool nine:{false,true}){
        Composition q;
        for(int step=0;step<300;step++){
            auto rows=d.lookup(q.code,q.locked);
            for(const auto &w:rows){
                check(w.used>0 && w.used<=q.code.size(),"edit choice range");
                if(q.locked.empty())continue;
                const auto &a=w.spelling,&b=q.locked;
                auto n=std::min(a.size(),b.size());
                check(a.compare(0,n,b,0,n)==0 && (a.size()==n || a[n]=='\'') &&
                      (b.size()==n || b[n]=='\''),"respect all explicit syllables");
            }
            auto sounds=d.tones(q.remaining());
            switch(random()%8){
                case 0:q.move(int(random()%7)-3);break;
                case 1:q.erase();break;
                case 2:q.undo();break;
                case 3:if(!sounds.empty())check(q.pin(sounds[random()%sounds.size()]),"select displayed sound");break;
                case 4:if(!rows.empty())q.consume(rows[random()%rows.size()].used);break;
                default:q.insert(nine?'2'+random()%8:'a'+random()%26);break;
            }
            Text letters=q.locked;
            letters.erase(std::remove(letters.begin(),letters.end(),'\''),letters.end());
            check(q.cursor<=q.code.size() && q.code.substr(0,q.pinned())==(nine?Decoder::digits(letters):letters),
                  "cursor and locks after random edits");
        }
    }
}
static void checkContextReuse(Decoder &d){
    // Compare both the order and scores, including the case where a stale
    // context changes only a lower-ranked suggestion, not the first choice.
    for(bool nine:{false,true}) {
        auto code=nine?Decoder::digits("huifuxiaoxi"):Text("huifuxiaoxi");
        for(Text context:{"身体","尽快","明天","今天",""}){
            d.clearPath();
            auto expected=d.lookup(code,{},context);
            d.clearPath();
            for(size_t i=1;i<code.size();++i)d.lookup(code.substr(0,i),{},context);
            auto actual=d.lookup(code,{},context);
            auto checkSame=[&](const auto &rows) {
                check(rows.size()==expected.size(),"context candidate count");
                for(size_t i=0;i<rows.size();++i)
                    check(rows[i].text==expected[i].text && rows[i].used==expected[i].used &&
                          rows[i].score==expected[i].score,"context isolation");
            };
            checkSame(actual);
            d.lookup(code.substr(0,6),{},"项目");
            checkSame(d.lookup(code,{},context));
            d.forget();
            checkSame(d.lookup(code,{},context));
        }
    }
}
int main(int argc,char **argv) {
    checkSegmentationMass();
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
    editChecks(d);
    checkRandomEdits(d);
    checkContextReuse(d);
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
