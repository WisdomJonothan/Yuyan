#include "../ios/Editing.hpp"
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
static void checkTerms(Decoder &d,View table){
    Terminology terms;
    terms.load(table);
    check(terms.size()>0,"bundled terminology");
    struct Example {unsigned group;Text spelling,initials,word;};
    for(const auto &e:std::vector<Example>{{1,"shenduxuexi","sdxx","深度学习"},
                                           {2,"xiangmuguanli","xmgl","项目管理"},
                                           {4,"youxianyuanfenxi","yxyfx","有限元分析"}}){
        for(bool nine:{false,true})for(bool shortCode:{false,true}){
            Text code=shortCode?e.initials:e.spelling;
            if(nine)code=Decoder::digits(code);
            std::vector<Candidate> rows{{"原词","yuan'ci",code.size()}};
            terms.apply(d,code,{},0,rows);
            check(rows.size()==1 && rows[0].text=="原词","terminology defaults off");
            terms.apply(d,code,{},e.group,rows);
            auto pos=std::find_if(rows.begin(),rows.end(),[&](const Candidate &w){return w.text==e.word;});
            check(pos!=rows.end() && pos->used==code.size() && pos->shortCode==shortCode,"enabled professional term");
            check(rows.front().text==(shortCode?"原词":e.word),"initials preserve original top");
        }
    }
    for(bool nine:{false,true}){
        Text code="woxueshenduxuexi";
        if(nine)code=Decoder::digits(code);
        std::vector<Candidate> rows{{"原句","yuan'ju",code.size()}};
        terms.apply(d,code,{},1,rows);
        check(rows.size()>=2 && rows[0].text=="原句" && rows[1].text.find("深度学习")!=Text::npos &&
              rows[1].used==code.size(),"term inside sentence");
    }
}
static void checkLearning(){
    WordMemory m;
    std::vector<Candidate> rows{{"回复","hui'fu",5},{"恢复","hui'fu",5}};
    check(!m.record("huifu",rows[1],false) && m.size()==0,"learning disabled");
    check(!m.record("huifuma",rows[1],true) && !m.record("abc42",rows[1],true),"no partial or mixed key");
    check(!m.record("huif",{"恢复","hui'fu",4,0,true},true),"completion is not an exact code");
    check(!m.record("huifu",{"A12345","",5},true) &&
          !m.record("huifu",{"不可保留整句内容","",5},true),"no ASCII or long phrase");
    check(m.record("huifu",rows[1],true),"explicit word");
    WordMemory restored;restored.restore(m.encode());
    restored.rank("huifu",rows,false);
    check(rows[0].text=="回复","private mode suppresses history");
    restored.rank(Decoder::digits("huifu"),rows,true);
    check(rows[0].text=="回复","layout isolation");
    restored.rank("huifu",rows,true);
    check(rows[0].text=="恢复","restore local preference");
    rows.erase(rows.begin());restored.rank("huifu",rows,true);
    check(rows.size()==1 && rows[0].text=="回复","never inject stale choice");
    for(int i=0;i<270;i++){
        auto code=Text("x")+char('a'+i/26)+char('a'+i%26);
        m.record(code,{"示例",code.substr(0,2)+"'"+code.back(),3},true);
    }
    check(m.size()==256 && m.encode().find("huifu")==Text::npos,"bounded history");
    m.clear();check(m.encode().empty(),"forget durable words");
    m.restore("mail\tprivate\nzz\t123\n");check(m.size()==0,"reject invalid stored rows");
}
static void checkSentencePages(){
    for(bool compact:{false,true})for(size_t n:{1,3,5,9,20,21,32,48}){
        size_t cursor=0,requested=0;
        do{
            SentencePage page(n,requested,compact);
            check(page.start==cursor && page.start<page.end && page.end<=n,"valid candidate page");
            for(size_t i=page.start;i<page.end;++i)check(i==cursor++,"all ranks reachable once");
            if(page.end==n)check(page.next()==page.start,"last page");
            else check(SentencePage(n,page.next(),compact).previous()==page.start,"page back");
            requested=page.next();
        }while(cursor<n);
    }
    SentencePage fourth(32,15,false);
    check(fourth.start==15 && fourth.end==20,"rank 20 on fourth page");
    check(changedCharacters("今天晴天","今天青天")==std::vector<size_t>{2},"highlight substitution");
    check(changedCharacters("我去西安玩","我去先玩")==std::vector<size_t>{2},"preserve shared tail");
    check(changedCharacters("我去先玩","我去西安玩")==std::vector<size_t>({2,3}),"highlight split");
    check(changedCharacters("输入法","输入法").empty(),"no spurious differences");
}
static void checkLocalSuggestions(Decoder &d){
    for(bool nine:{false,true}){
        const Text letters="jintianxiannihaopengyou";
        auto code=nine?Decoder::digits(letters):letters;
        Candidate original{"今天西安你好朋友","jin'tian'xi'an'ni'hao'peng'you",code.size()};
        // One alternate sentence has a different syllable boundary before
        // the correction. It must supply the right span or be skipped.
        std::vector<Candidate> anchors{
            {"今添先米号捧友","jin'tian'xian'mi'hao'peng'you",code.size()},
            {"尽添先泥号捧友","jin'tian'xian'ni'hao'peng'you",code.size()},
            {"尽添细暗拟豪鹏邮","jin'tian'xi'an'ni'hao'peng'you",code.size()}};
        Revision picked;
        check(picked.begin(code,{},anchors[1],true),"open a later row");
        std::vector<Candidate> candidates{original,anchors[1]};
        picked.promote(candidates);
        check(candidates.size()==2 && candidates[0].text==anchors[1].text &&
              candidates[1].text==original.text,"finish keeps selected alternative");
        Revision r;check(r.begin(code,{},original),"edit a long sentence");
        const Text target=nine?"米":"泥";
        r.select(4);
        auto single=r.options(d,{},false,false,anchors);
        check(!single.empty() && single[0].text==target && r.replace(single[0],false),"use same-code option");
        check(r.preview().text=="今天西安"+target+"好朋友","keep neighbours after a single change");
        r.undo();r.select(4);
        auto right=r.options(d,{},true,false,anchors);
        check(!right.empty() && right[0].text==target+"号" && r.replace(right[0],true),"replace right span");
        check(r.preview().text=="今天西安"+target+"号朋友","right span only");
        r.undo();r.select(4);
        auto left=r.options(d,{},true,true,anchors);
        check(!left.empty() && left[0].text=="暗拟" && r.replace(left[0],true,true),"replace left span");
        check(r.preview().text=="今天西暗拟好朋友","left span only");
        r.undo();check(!r.changed(),"restore original long sentence");
        check(r.begin(code,"jin'tian'xi'an'ni",original),"locked long sentence");
        r.select(4);
        for(const auto &candidate:r.options(d,{},false,false,anchors))
            check(candidate.spelling=="ni","locked syllable protected in local search");
        auto local=r.options(d,{},true,true);
        check(!local.empty(),"independent adjacent-word search");
        for(const auto &w:local)check(w.spelling=="an'ni" && !w.shortCode,"no abbreviated replacement");
    }
}
static void checkRevisions(Decoder &d){
    for(bool nine:{false,true}){
        Text code="jintiannihaoshijie";
        if(nine)code=Decoder::digits(code);
        Candidate original{"今天你好世界","jin'tian'ni'hao'shi'jie",code.size()};
        Revision edit;
        check(edit.begin(code,"jin",original),"begin in-place change");
        edit.select(2);
        auto sounds=edit.sounds(d);
        check((std::find(sounds.begin(),sounds.end(),"mi")!=sounds.end())==nine,"T9 only alternate reading");
        auto chars=edit.options(d,nine?"mi":"ni",false);
        Text desired=nine?"米":"泥";
        auto selected=std::find_if(chars.begin(),chars.end(),[&](const auto &w){return w.text==desired;});
        check(selected!=chars.end() && edit.replace(*selected,false),"choose middle character");
        check(edit.preview().text=="今天"+desired+"好世界","neighbours preserved");
        check(!edit.matches(code+"a","jin") && !edit.replace({"你","ta",2},false),"reject stale edit or mismatched keys");
        std::vector<Candidate> rows{original};
        edit.promote(rows);
        check(rows.size()==2 && rows[1].text==original.text,"original remains selectable");
        edit.undo();
        check(!edit.changed() && edit.preview().text==original.text,"revert correction");
        Text split=nine?Decoder::digits("xian"):"xian";
        Candidate city{"西安","xi'an",4};
        check(edit.begin(split,{},city),"begin boundary change");
        auto pairs=edit.options(d,{},true);
        auto one=std::find_if(pairs.begin(),pairs.end(),[](const auto &w){return w.text=="先";});
        check(one!=pairs.end() && edit.replace(*one,true) && edit.preview().text=="先","two sounds to one");
        auto singles=edit.options(d,"xian",false);
        auto two=std::find_if(singles.begin(),singles.end(),[](const auto &w){return w.text=="西安";});
        check(two!=singles.end() && edit.replace(*two,false) && edit.preview().text=="西安","one sound to two");
        check(edit.begin(split,"xi",city) && !edit.replace(*one,true),"respect locked boundary");
    }
}
struct TinyLexicon {
    Text pool,records;
    std::vector<size_t> offsets;
    size_t entries=0;
    static Text u32(size_t value){
        Text bytes;
        for(int i=0;i<4;i++)bytes+=char((value>>(8*i))&255);
        return bytes;
    }
    Text word(Text text,Text pronunciation){
        ++entries;
        Text ref=u32(pool.size());
        pool+=Text(2,'\0')+char(text.size())+char(pronunciation.size())+text+pronunciation;
        return ref;
    }
    void key(Text code,Text refs){
        offsets.push_back(records.size());
        records+=char(code.size())+code+char(refs.size()/4)+refs;
    }
    Text bytes() const {
        Text index;
        for(auto offset:offsets)index+=u32(16+4*offsets.size()+offset);
        return "YYM3"+u32(offsets.size())+u32(16+index.size()+records.size())+u32(entries)+index+records+pool;
    }
};
static void checkSegmentationMass(){
    // The repeated reference to the whole word must not count as a third way.
    TinyLexicon lex;
    Text a=lex.word("安","an"),b=lex.word("白","bai"),ab=lex.word("安白","an'bai");
    lex.key("an",a);lex.key("anbai",ab+ab);lex.key("bai",b);
    Text bytes=lex.bytes();
    Decoder test(bytes,{},{},{},{},{});
    test.lookup("an");
    const auto rows=test.lookup("anbai");
    check(rows.at(0).text=="安白" && std::abs(rows.at(0).score-(-1.6+std::log(2.)))<1e-8,
          "two distinct segmentations, no duplicate source bonus");
}
static void checkRecovery(){
    // Deliberately omit the prefix 我想. The local dictionary entries
    // cannot form complete paths by ordinary left-to-right search.
    const Text language="YYB1"+Text(4+65537*4,'\0');
    for(bool nine:{false,true}){
        auto keys=[&](Text letters){return nine?Decoder::digits(letters):letters;};
        Text code=keys("woxiangshuijiao"),refs;
        TinyLexicon lex;
        Text water=lex.word("水","shui"),who=lex.word("谁","shui");
        lex.key(keys("shui"),water+who);
        lex.key(keys("shuijiao"),lex.word("水饺","shui'jiao"));
        for(auto value:{"我想睡觉","我像睡觉","我想睡叫","我享睡觉","我想睡教",
                        "我响睡觉","我想睡交","我想水饺","我想睡娇"})
            refs+=lex.word(value,"wo'xiang'shui'jiao");
        lex.key(code,refs);
        auto bytes=lex.bytes();
        Decoder d(bytes,{},{},{},{},{});
        d.loadLanguage(language);
        auto locked=d.lookup(code,"wo"),rows=d.lookup(code);
        check(locked.size()==9 && rows.size()==11,"recovery only without a syllable lock");
        for(size_t i=0;i<7;++i)
            check(rows[i].text==locked[i].text && rows[i].score==locked[i].score,"first seven untouched");
        check(rows[7].text=="我想水觉" && rows[8].text=="我想水饺" && rows[9].text=="我想谁觉",
              "keep a better existing variant without using a new slot");
        for(const auto &w:rows)check(Revision::available(code,{},w),"recovered rows remain editable");
    }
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
static void checkLengthSwitch(Decoder &d){
    for(bool nine:{false,true}){
        Text code="wojintianxiangqubeijinglvyou";
        if(nine)code=Decoder::digits(code);
        std::vector<std::vector<Candidate>> cold(code.size()+1);
        for(size_t k=9;k<=code.size();++k){
            d.clearPath();cold[k]=d.lookup(code.substr(0,k));
        }
        for(size_t k:{9,10,11,12,11,10,13,10,9,16,22,23,24,25,24,23,26,23,24,10,26}){
            const auto rows=d.lookup(code.substr(0,k));
            check(rows.size()==cold[k].size(),"prefix size across context threshold");
            for(size_t i=0;i<rows.size();++i)
                check(rows[i].text==cold[k][i].text && rows[i].score==cold[k][i].score,
                      "prefix rank across context threshold");
        }
    }
}
// Optional catalogue audit. Each term is tested with only its own category
// enabled. Count typed keys separately from taps and scrolls in the UI.
static void auditTerms(Decoder &d,const Text &data){
    Terminology terms;terms.load(data);
    for(bool nine:{false,true})for(bool initials:{false,true}){
        std::istringstream file(data);
        Text line;
        size_t n=0,keys=0,before=0,after=0,top=0,found=0,eligible=0,repeat=0;
        while(std::getline(file,line)){
            if(line.empty() || line.front()=='#')continue;
            if(line.back()=='\r')line.pop_back();
            auto a=line.find('\t'),b=line.rfind('\t');
            Text category=line.substr(0,a),spelling=line.substr(a+1,b-a-1),word=line.substr(b+1),code;
            unsigned group=category=="tech"?1:category=="office"?2:4;
            for(size_t i=0;i<spelling.size();++i)
                if(spelling[i]!='\'' && (!initials || i==0 || spelling[i-1]=='\''))code+=spelling[i];
            if(nine)code=Decoder::digits(code);
            ++n;keys+=code.size();
            auto rows=d.lookup(code);
            auto rank=[&](){
                auto pos=std::find_if(rows.begin(),rows.end(),[&](const Candidate &w){
                    return w.used==code.size() && w.text==word;
                });
                return pos==rows.end()?size_t(0):size_t(pos-rows.begin()+1);
            };
            auto oldRank=rank();
            if(oldRank && oldRank<=5)++before;
            terms.apply(d,code,{},group,rows);
            size_t newRank=rank();
            if(newRank){
                ++found;
                if(newRank==1)++top;
                if(newRank<=5)++after;
                // Independent single-word replay, not one shared history.
                WordMemory firstRun,restarted;
                if(firstRun.record(code,rows[newRank-1],true))++eligible;
                restarted.restore(firstRun.encode());
                restarted.rank(code,rows,true);
                if(rank()==1)++repeat;
            }
        }
        std::cout<<"terms layout="<<(nine?9:26)<<" initials="<<initials<<" n="<<n<<" keys="<<keys
                 <<" before5="<<before<<" after5="<<after<<" first="<<top<<" found="<<found
                 <<" eligible="<<eligible<<" repeatFirst="<<repeat<<"\n";
        check(n==terms.size() && n==found,"all domain terms reachable");
    }
}
int main(int argc,char **argv) {
    checkSegmentationMass();checkRecovery();
    Text dir=argc>=2?Text(argv[1])+"/":"mobile/ios/Resources/";
    auto dictionary=load(dir+"pinyin.yym"), joins=load(dir+"joins.bin"),
        sounds=load(dir+"syllables.txt"), follow=load(dir+"follow.tsv"),
        qwen=load(dir+"qwen-context.tsv"), symbols=load(dir+"symbols.tsv");
    Decoder d(dictionary,joins,sounds,follow,qwen,symbols);
    const auto language=load(dir+"pairs.bin"),triples=load(dir+"triples.bin");
    d.loadLanguage(language);
    d.loadTriples(triples);
    bool invalid=false;
    try{d.loadLanguage(View(language).substr(0,language.size()-1));}
    catch(const std::runtime_error &){invalid=true;}
    check(invalid,"reject truncated bigram table");
    invalid=false;
    try{d.loadTriples(language);}
    catch(const std::runtime_error &){invalid=true;}
    check(invalid,"reject a table of the wrong kind");
    checkTerms(d,load(dir+"terms.tsv"));checkLearning();checkRevisions(d);
    checkSentencePages();checkLocalSuggestions(d);
    check(d.lookup("nihao").at(0).text=="你好","full");
    check(d.lookup("64426").at(0).text=="你好","nine");
    check(d.lookup("64426","ni").at(0).text=="你好","syllable");
    check(d.lookup("92626","","",8).at(0).text=="早安","morning");
    check(d.lookup("92626","","",21).at(0).text=="晚安","evening");
    auto tones=d.tones("64426");
    check(std::find(tones.begin(),tones.end(),"ni")!=tones.end(),"tones");
    editChecks(d);
    checkRandomEdits(d);
    checkContextReuse(d);checkLengthSwitch(d);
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
    int startArg=2;
    if(argc>2 && Text(argv[2])=="--terms"){auditTerms(d,load(dir+"terms.tsv"));++startArg;}
    for(int a=startArg;a<argc;++a)for(bool nine:{false,true}){
        std::ifstream file(argv[a]);check(bool(file),argv[a]);
        Text row;
        int n=0,hit=0,five=0,twenty=0;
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
            for(size_t k=0;k<std::min(size_t(20),rows.size());++k){
                if(rows[k].text==want && rows[k].used==code.size()){
                    hit+=k==0;five+=k<5;++twenty;break;
                }
            }
        }
        check(n>0,"sample");
        std::sort(times.begin(),times.end());
        std::cout<<argv[a]<<" layout="<<(nine?9:26)<<" top1="<<hit<<"/"<<n<<" top5="<<five<<"/"<<n
                 <<" p50="<<times[times.size()/2]<<"ms p95="<<times[times.size()*95/100]<<"ms"
                 <<" top20="<<twenty<<"/"<<n<<"\n";
    }
    std::cout<<"iOS decoder checks passed.\n";
}
