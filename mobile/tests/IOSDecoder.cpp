#include "../ios/Editing.hpp"
#include "../ios/Chat.hpp"
#include "../ios/Idioms.hpp"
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
static Text checkSentenceModel(){
    // A single active cell with nonzero input, biases, recurrence and
    // output weights gives an independent scalar reference for every gate.
    constexpr size_t v=6144,h=64,bias=16+2*v,w=bias+4*v,b=w+12*h*h;
    constexpr size_t xs=b+12*h,x=xs+4*v,os=x+3*v*h,o=os+4*v;
    Text fixture(o+v*h,'\0');
    auto put=[&](size_t pos,auto value){std::memcpy(fixture.data()+pos,&value,sizeof(value));};
    fixture.replace(0,4,"YYN1");put(4,uint32_t(v));put(8,uint32_t(h));put(12,uint32_t(1));
    for(size_t i=0;i<v;++i){
        put(16+2*i,uint16_t(i<3?i:0x4e00+i-3));
        put(xs+4*i,.125f);put(os+4*i,.25f);
    }
    for(size_t i=0;i<5;++i){
        put(bias+4*i,float(i)*.25f);
        fixture[x+3*h*i]=char(i+1);
        fixture[x+3*h*i+h]=char(-2);
        fixture[x+3*h*i+2*h]=char(i);
        fixture[o+h*i]=char(-3);
    }
    put(w,.5f);put(w+4*h*h,-.25f);put(w+8*h*h,.75f);put(b+8*h,.5f);
    SentenceModel model;
    bool invalid=false;
    try{model.load(View(fixture).substr(0,fixture.size()-1));}catch(const std::runtime_error &){invalid=true;}
    check(invalid && !model.loaded(),"truncated sentence model");
    model.load(fixture);
    auto reference=[](std::initializer_list<int> targets){
        int input=1;
        double state=0,total=0;
        for(int target:targets){
            double reset=1./(1.+std::exp(-.125*(input+1)-.5*state));
            double update=1./(1.+std::exp(.25+.25*state));
            double candidate=std::tanh(.125*input+reset*(.5+.75*state));
            state=update*state+(1-update)*candidate;
            total+=target*.25-.75*state-(target?0:5);
            input=target;
        }
        return total;
    };
    auto score=model.score("一丁");
    check(std::abs(score-reference({3,4,2}))<1e-5,"GRU BOS and EOS");
    check(std::abs(model.score("一龘丁")-reference({3,0,4,2}))<1e-5,"unknown token and shared prefix");
    model.forget();
    check(score==model.score("一丁"),"independent model sessions");
    Text associations(8+2560*2560/2,char(0x77));
    associations.replace(0,4,"YYS1");uint32_t n=2560;
    std::memcpy(associations.data()+4,&n,4);
    associations[8+(3*2560+4)/2]=char(0x3b);
    invalid=false;
    try{model.loadAssociation(View(associations).substr(1));}catch(const std::runtime_error &){invalid=true;}
    check(invalid && model.association("一一丁")==0,"reject truncated association table");
    model.loadAssociation(associations);
    check(model.association("一丁")==0 && model.association("一一丁")==1 &&
          model.association("一丁丂")==-1,"nonadjacent even and odd tokens");
    check(model.association("一龘丁丁")==2 && model.association("一一埽")==0,
          "all eligible pairs excluding unknown and out-of-range tokens");
    constexpr size_t width=96,scale=bias+4*v,rows=scale+4*v;
    Text gap(rows+5*v*width,'\0');
    gap.replace(0,4,"YYG1");
    auto set=[&](size_t pos,auto value){std::memcpy(gap.data()+pos,&value,sizeof(value));};
    set(4,uint32_t(v));set(8,uint32_t(width));set(12,uint32_t(32));
    for(size_t i=0;i<v;++i)set(scale+4*i,.5f);
    invalid=false;
    try{model.loadGap(gap);}catch(const std::runtime_error &){invalid=true;}
    check(invalid && !model.hasGap(),"reject a different alphabet");
    gap.replace(16,2*v,fixture,16,2*v);
    set(bias+4*3,.25f);
    gap[rows+width]=8;gap[rows+(v+1)*width]=9;
    gap[rows+(2*v+2)*width]=10;gap[rows+(3*v+2)*width]=10;
    gap[rows+(4*v+3)*width]=char(-2);
    model.loadGap(gap);
    check(model.hasGap() && model.gapScore("一")==-.75 && model.gapScore("龘")==-12,
          "gap clamp, scale and unknown token");
    check(model.gapScore("一丁")==-.59375 && model.gap(1,1,0x4e00,0x4e01,2)==-.59375,
          "gap uses both sides of the target");
    return fixture;
}
static void checkIdioms(Decoder &decoder,View table){
    Idioms hints;
    hints.load("画龙点睛\thua'long'dian'jing\r\n画龙点睛\thua'long'dian'jing\n"
               "点睛之笔\tdian'jing'zhi'bi\n龙点头\tlong'dian'tou\n"
               "一心一意\tyi'xin'yi'yi\n一心一德\tyi'xin'yi'de\n"
               "一步登天\tyi'bu'deng'tian\n一步到位\tyi'bu'dao'wei\n"
               "知己知彼百战不殆\tzhi'ji'zhi'bi'bai'zhan'bu'dai\n"
               "无效数据\twu'xiao\n无效词\twu'xiao'1\n无效！\twu'xiao'ya\n"
               "无效长\twu'xiao'abcdefg\n无效尾\twu'xiao'wei'\n无效空\twu''kong");
    auto expect=[&](View previous,View code,View expected){
        check(hints.suffix(previous,code)==expected,"idiom "+Text(previous)+" + "+Text(code));
    };
    expect("画","","");expect("画龙","","点睛");expect("画，龙","","");
    expect("这就是画龙点","","睛");expect("画龙点","t","");expect("画龙点睛","","");
    expect("画龙","dj","");expect("画龙","di'an","");expect("画龙","dianjinga","");
    expect("一步","","");expect("一步","d","");expect("一步","3","");
    expect("一步","33","登天");expect("一步","32","到位");expect("一步","35","");
    expect("一心","yi","");expect("一心","yiy","一意");expect("无效","","");
    expect("知己","","");expect("知己","z","");expect("知己","zh","知彼百战不殆");
    expect("知己知彼","","百战不殆");

    hints.load(table);
    std::istringstream rows{Text(table)};
    size_t tested=0;
    for(Text line;std::getline(rows,line);){
        if(!line.empty() && line.back()=='\r')line.pop_back();
        auto tab=line.find('\t');
        check(tab!=Text::npos && tab>=9 && tab<=48,"bundled idiom format");
        Text text=line.substr(0,tab),prefix=text.substr(0,tab-3),last=line.substr(line.rfind('\'')+1);
        for(auto code:{Text(),last,Decoder::digits(last)}){
            Text result=hints.suffix(prefix,code);
            check(result.empty() || prefix+result==text,"no spurious suffix for "+text);
            if(!result.empty())++tested;
        }
    }
    check(tested>2000,"coverage of bundled idioms");
    for(bool nine:{false,true}){
        RecentInput context;
        Composition draft;
        context.append("我们今天来画",10);
        context.append("龙",11);
        check(context.previous()=="天来画龙" && context.offer(hints,draft,true)=="点睛","committed prefix");
        Text code=nine?Decoder::digits("dianj"):Text("dianj");
        for(char ch:code)check(draft.insert(ch),"enter idiom prefix");
        auto normal=decoder.lookup(code,{},context.previous());
        check(!normal.empty() && context.offer(hints,draft,true)=="点睛","independent continuation");
        check(decoder.lookup(code,{},context.previous()).front().text==normal.front().text,"ordinary Space unchanged");
        check(context.offer(hints,draft,false).empty(),"disabled or private");
        draft.move(-1);check(context.offer(hints,draft,true).empty(),"middle of spelling");
        draft.move(1);check(draft.pin("dian") && context.offer(hints,draft,true).empty(),"locked reading");
        draft.undo();check(context.offer(hints,draft,true)=="点睛","unlock reading");
        context.append("点睛",12);context.trackTail(2,draft.code);draft.clear();
        check(!context.backspace() && !context.restore(draft),"one backspace too few");
        check(context.backspace() && context.restore(draft) && draft.code==code && draft.cursor==code.size(),
              "stop repeat and optionally restore keys");
        check(context.empty() && !context.restore(draft),"one restoration only");
        context.append("画",20);context.append("，",21);context.append("龙",22);
        check(context.offer(hints,draft,true).empty(),"punctuation ends context");
        context.append("画",30);context.append("龙",61);
        check(context.offer(hints,draft,true).empty(),"no cross-timeout match");
        context.append("画龙",62);context.expire(92);
        check(context.empty(),"stale button expires");
        context.append("画龙",93);context.append("点睛",94);context.trackTail(2,code);
        context.backspace();context.backspace();context.expire(90);
        check(context.empty(),"clock reversal clears pending restoration");
        context.append("画龙",95);context.append("点睛",96);context.trackTail(2,code);
        context.backspace();context.clear();
        check(!context.backspace() && !context.canRestore(),"field change cancels undo");
        decoder.clearPath();
    }
    std::cout<<tested<<" iOS idiom continuations checked\n";
}
static void checkChat(View table){
    Chat shipped;shipped.load(table);
    size_t count=std::count(table.begin(),table.end(),'\n')+(!table.empty() && table.back()!='\n');
    check(count && shipped.size()==count,"valid bundled chat suggestions");
    Chat chat;
    chat.load("你好吗\tni'hao'ma\t99\n你好呀\tni'hao'ya\t98\n你很忙\tni'hen'mang\t97\n"
              "错项\tcuo'xiang\t10\n坏读音\thuai''yin\t10\ninvalid");
    check(chat.size()==3,"discard malformed chat entries");
    for(bool nine:{false,true}){
        auto draft=[&](Text code){
            Composition result;
            for(char ch:nine?Decoder::digits(code):code)check(result.insert(ch),"chat input");
            return result;
        };
        for(auto keys:{"nhm","nihm"}){
            auto q=draft(keys);
            auto offers=chat.matches(q,true);
            check(offers==std::vector<Text>({"你好吗","你很忙"}),"initials, mixed pinyin and rank");
            check(chat.matches(q,true,"你好吗")==std::vector<Text>{"你很忙"},"hide duplicate first choice");
            check(chat.matches(q,false).empty(),"respect private and disabled suggestions");
            q.move(-1);check(chat.matches(q,true).empty(),"no shortcut while correcting");
            q.move(1);check(chat.matches(q,true)==offers,"cursor restored without accepting text");
            q.erase();check(q.code.size()+1==Text(keys).size(),"backspace only removes a key");
        }
        auto q=draft("nih");
        check(chat.matches(q,true)==std::vector<Text>({"你好吗","你好呀"}),"two frequent prefix matches");
        check(q.pin("ni") && chat.matches(q,true).empty(),"no shortcut with a locked reading");
        check(chat.matches(draft("ni"),true).empty() && chat.matches(draft("nihaoma"),true).empty(),
              "no premature or complete-word shortcut");
        check(!shipped.matches(draft("srkl"),true).empty(),"bundled birthday shortcut");
    }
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
            check(terms.lexical(code,*pos,e.group) && !terms.lexical(code,*pos,7^e.group),
                  "only matching enabled group qualifies");
            auto wrong=*pos;
            wrong.shortCode=!wrong.shortCode;
            check(!terms.lexical(code,wrong,e.group),"separate initials from full spelling");
            wrong=*pos;wrong.spelling+="a";
            check(!terms.lexical(code,wrong,e.group),"reject a different reading");
            wrong=*pos;--wrong.used;
            check(!terms.lexical(code,wrong,e.group),"reject partial input");
            wrong=*pos;wrong.text="其他";
            check(!terms.lexical(code,wrong,e.group),"reject another word");
            auto other=code;other[0]=nine?(code[0]=='2'?'3':'2'):(code[0]=='a'?'b':'a');
            check(!terms.lexical(other,*pos,e.group),"reject a different code");
            WordMemory memory;
            check(memory.record(code,*pos,terms.lexical(code,*pos,e.group)),"select an independent term");
            WordMemory restored;restored.restore(memory.encode());restored.rank(code,rows,true);
            check(rows.front().text==e.word,"repeat selection promotes a term");
            rows={{"原词","yuan'ci",code.size()}};
            terms.apply(d,code,{},0,rows);restored.rank(code,rows,true);
            check(rows.size()==1 && rows.front().text=="原词","disabled term is not reinserted");
        }
    }
    for(bool nine:{false,true}){
        Text code="woxueshenduxuexi";
        if(nine)code=Decoder::digits(code);
        std::vector<Candidate> rows{{"原句","yuan'ju",code.size()}};
        terms.apply(d,code,{},1,rows);
        check(rows.size()>=2 && rows[0].text=="原句" && rows[1].text.find("深度学习")!=Text::npos &&
              rows[1].used==code.size(),"term inside sentence");
        check(!terms.lexical(code,rows[1],7),"do not learn a generated sentence as a term");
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
static void checkLearnTwice(Decoder &decoder){
    for(bool nine:{false,true}){
        auto keys=[&](Text letters){return nine?Decoder::digits(letters):letters;};
        auto code=keys("huifu"),other=keys("liming");
        Candidate reply{"回复","hui'fu",5},restore{"恢复","hui'fu",5},name{"李明","li'ming",6};
        WordMemory m;
        check(!m.learnTwice() && m.record(code,reply,true),"one selection by default");
        m.setLearnTwice(true);
        Text existing=m.encode();
        decoder.remember(code,restore.text);
        check(!m.record(code,restore,true) && m.encode()==existing && decoder.manuallyChosen(code,restore.text),
              "first pick keeps durable preference and permits temporary memory");
        decoder.forgetChoice(code);
        std::vector<Candidate> choices{reply,restore};
        m.rank(code,choices,true);
        check(choices.front().text==reply.text,"pending pick does not affect durable ranking");
        check(!m.record(code,reply,true) && !m.record(code,restore,true),"switching words restarts count");
        check(!m.record(other,name,true) && m.record(code,restore,true),"interleaved codes are independent");
        check(m.size()==1 && m.at(0).confirmed && m.at(0).word==restore.text &&
              m.encode().find(other)==Text::npos,"pair saves and confirms only the matching code");
        check(m.record(other,name,true) && m.size()==2,"interleaved first selection retained");
        check(!m.record(code,reply,true) && m.record(code,restore,true,true) && m.at(0).explicitSave,
              "manual save immediately succeeds");
        check(!m.record(code,reply,true) && m.remove(0) && !m.record(code,reply,true),
              "explicit save and removal discard that pending code");
        m.discardPending(code);
        check(!m.record(code,reply,true),"ineligible tap cancels prior tap");
        m.clearPending();
        check(!m.record(code,reply,true),"settings clear pending picks");
        auto saved=m.encode();m.restore(saved);
        check(!m.record(code,reply,true) && m.encode()==saved,"field changes keep only saved entries");
        check(!m.record(code,reply,false) && !m.record(code,reply,true),"privacy clears pending picks");
        m.setLearnTwice(false);m.setLearnTwice(true);
        check(!m.record(code,reply,true),"toggle clears pending picks");
        m.clear();
        check(!m.record(code,reply,true) && m.encode().empty(),"clear resets both stores");
        Candidate abbreviated{"恢复","hui'fu",2,0,true};
        check(!m.record(keys("hf"),abbreviated,true) && m.record(keys("hf"),abbreviated,true) &&
              !m.at(0).confirmed && m.at(0).spelling.empty(),"initials never confirm a sentence reading");
    }
    WordMemory bounded;
    bounded.setLearnTwice(true);
    for(int i=0;i<33;i++){
        Text code=Text(1,char('a'+i/26))+char('a'+i%26);
        check(!bounded.record(code,{"示例",code.substr(0,1)+"'"+code.back(),2},true),"queue first pick");
    }
    check(bounded.record("ab",{"示例","a'b",2},true) &&
          !bounded.record("aa",{"示例","a'a",2},true),"evict only the oldest of 33 picks");
}
static void checkEmbeddedWords(){
    for(bool nine:{false,true}){
        auto keys=[&](Text letters){return nine?Decoder::digits(letters):letters;};
        WordMemory memory;
        auto input=keys("jintianlimingzhaoliming"),name=keys("liming");
        Candidate person{"李明","li'ming",6};
        Candidate base{"今天黎明找黎明","jin'tian'li'ming'zhao'li'ming",input.size()};
        std::vector<Candidate> rows{base};
        memory.restore(name+"\t李明\n");
        check(memory.rank(input,rows,true).text.empty(),"legacy record has no verified syllables");
        check(memory.record(name,person,true),"learn full name");
        check(memory.rank(input,rows,false).text.empty() && rows.size()==1,"no private preference");
        check(memory.rank(input,rows,true,"jin").text.empty() && rows.size()==1,"lock suppresses preference");
        auto proposed=memory.rank(input,rows,true);
        check(!proposed.first && rows.size()==2 && rows[0].text==base.text &&
              rows[1].text=="今天李明找李明","first tap offers all matching spans");
        check(memory.record(name,person,true),"confirm name");
        WordMemory reopened;reopened.restore(memory.encode());
        auto preferred=reopened.rank(input,rows,true);
        check(preferred.first && rows.size()==2 && rows[0].text=="今天李明找李明" &&
              rows[1].text==base.text,"confirmed name with original retained");
        check(Revision::available(input,{},rows[0]),"preference is editable");
        auto alternate=nine?Text("jintianlimingzhaoliming"):Decoder::digits(input);
        rows={base};
        check(reopened.rank(alternate,rows,true).text.empty(),"no cross-layout use");
        check(reopened.record(keys("jintianli"),{"今田李","jin'tian'li",9},true,true),"explicit span");
        WordMemory names;names.restore(reopened.encode());
        std::vector<Candidate> empty;
        check(names.rank(keys("jintianli"),empty,false).text.empty() && empty.empty(),"private names hidden");
        check(names.rank(keys("jintianli"),empty,true).first && empty.at(0).text=="今田李",
              "explicitly saved name stands alone");
        empty.clear();
        check(names.rank(name,empty,true).text.empty() && empty.empty(),"ordinary absent name not reinserted");
        reopened.rank(input,rows,true);
        check(rows.front().text=="今田李明找李明","longer span wins with disjoint names");
        check(reopened.remove(0) && reopened.remove(0) && !reopened.remove(0) && reopened.encode().empty(),
              "forget only selected records");
        auto other=keys("woquxian");
        rows={{"我去先","wo'qu'xian",other.size()}};
        memory.record(keys("xian"),{"西安","xi'an",4},true,true);
        auto split=memory.rank(other,rows,true);
        check(!split.first && rows.size()==2 && rows[1].text=="我去西安" &&
              rows[1].spelling=="wo'qu'xi'an","different split is an alternative only");
        rows={{"尽甜","jin'tian",7}};
        check(memory.record(keys("inti"),{"隐藏","in'ti",4},true,true),"interior substring fixture");
        check(memory.rank(keys("jintian"),rows,true).text.empty(),"no partial syllable substitution");
    }
    WordMemory memory;
    check(memory.record("64426",{"米号","mi'hao",5},true,true),"explicit nine-key reading");
    std::vector<Candidate> rows{{"我你好","wo'ni'hao",7}};
    auto suggestion=memory.rank("9664426",rows,true);
    check(!suggestion.first && rows[0].text=="我你好" && rows[1].text=="我米号" &&
          rows[1].spelling=="wo'mi'hao","different nine-key reading never auto-promoted");
}
static void checkLinkedEdits(Decoder &d){
    for(bool nine:{false,true}){
        Text code="jintianlimingzhaoliming";
        if(nine)code=Decoder::digits(code);
        Candidate original{"今天黎明找黎明","jin'tian'li'ming'zhao'li'ming",code.size()};
        Candidate left=original,right=original,both=original;
        left.text="今天李明找黎明";right.text="今天黎明找黎名";both.text="今天李明找李明";
        Revision edit;
        check(edit.begin(code,{},original),"start linked edit");
        edit.select(2);
        auto choices=edit.linked(d,{left,right});
        auto match=[&](View word){
            return std::find_if(choices.begin(),choices.end(),[&](const auto &r){return r.text==word;});
        };
        check(match("今天李明找黎名")!=choices.end(),"compose two separated changes");
        check(match(both.text)!=choices.end() && edit.replaceLinked(*match(both.text)),"replace repetitions");
        check(edit.word(3).text=="李明" && edit.word(3).spelling=="li'ming" &&
              edit.word(3).used==6 && !edit.word(2).used,"remember selected range only");
        check(!edit.canLink(),"keep previous edits");
        edit.undo();check(edit.preview().text==original.text && edit.canLink(),"undo entire batch");
        check(edit.replace({"李","li",2},false),"fix the first surname");
        auto repeats=edit.followUps({right});
        check(repeats.size()==1 && repeats.front().text==both.text && edit.replaceLinked(repeats.front(),true),
              "one tap for the same surname elsewhere");
        edit.undo();check(edit.preview().text==left.text,"undo repeats keeps the initial correction");
        edit.undo();
        edit.select(5);check(edit.replace({"里","li",2},false),"explicit prior edit");
        edit.select(2);
        check(!edit.replaceLinked(both),"linked change must not override a previous choice");
        auto follow=edit.followUps({left});
        check(follow.size()==1 && follow.front().text=="今天里明找里明","additional changes preserve prior edit");
        choices=edit.linked(d,{left,right});
        for(const auto &r:choices)check(r.text.substr(15,3)=="里","protect manually chosen character");
        edit.select(1);check(edit.replace({"添","tian",4},false),"second independent change");
        follow=edit.followUps({left});
        check(follow.size()==1 && follow.front().text=="今添李明找里明","combine with secondary differences");
        check(edit.begin(code,"jin'tian'li",original),"locked edit");
        edit.select(5);check(!edit.replaceLinked(both),"do not change pinned syllable during linked edit");
        if(nine){
            check(edit.begin(Decoder::digits("milaimilai"),{},{"米来米来","mi'lai'mi'lai",10}),"same digit positions");
            check(edit.replace({"你","ni",2},false),"different reading of the same keys");
            auto repeat=edit.followUps({});
            check(repeat.size()==1 && edit.replaceLinked(repeat.front(),true) &&
                  edit.preview().text=="你来你来" && edit.preview().spelling=="ni'lai'ni'lai",
                  "keep pronunciation in sync across repeats");
        }
    }
}
static void checkSentencePages(){
    for(bool compact:{false,true})for(size_t n:{1,3,5,9,20,21,32,48,64}){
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
static void checkUsage(){
    const auto le=TinyLexicon::u32;
    TinyLexicon lex;
    Text name=lex.word("黄小明","huang'xiao'ming");
    Text other=lex.word("黄晓明","huang'xiao'ming");
    lex.key("huangxiaoming",other+name);
    lex.key("huangxiaomingshuo",lex.word("黄小明说","huang'xiao'ming'shuo"));
    lex.key("shuo",lex.word("说","shuo"));
    const auto bytes=lex.bytes();
    const Text language="YYB1"+Text(4+65537*4,'\0');
    Decoder d(bytes,{},{},{},{},{});
    d.loadLanguage(language);
    check(d.lookup("huangxiaoming").front().text=="黄晓明","usage fallback keeps dictionary ordering");
    // Two little-endian keys followed by the packed frequency/name bytes.
    // The second key has its top bit set and needs unsigned comparisons.
    const Text table="YYU1"+le(2)+le(0x5c0f660e)+le(0x9ec4)+le(0x660e8bf4)+le(0x9ec45c0f)+char(200)+char(96);
    d.loadUsage(table);
    bool invalid=false;
    try{d.loadUsage(View(table).substr(0,table.size()-1));}catch(const std::runtime_error &){invalid=true;}
    check(invalid,"reject truncated usage table");
    auto rows=d.lookup("huangxiaomingshuo");
    auto word=d.replacements("huangxiaomingshuo").at(0);
    check(!word.properName && std::abs(word.usageBias-.31)<1e-8,"unsigned four-character frequency");
    check(rows.at(0).text=="黄小明说" && rows.at(0).roles=="他说",
          "name normalization survives merged segmentations without changing the typed words");
    check(d.lookup("huangxiaoming").at(0).text=="黄小明","refresh cached words after loading usage");
}
static void checkModelSelection(const Text &fixture){
    // Three otherwise tied paths. The model knows the last two.
    // Its preferred path must not displace a chosen reading or a user pick.
    const Text language="YYB1"+Text(4+65537*4,'\0');
    Text spelling="zhuang'zhuang'zhuang'zhuang";
    Text code=Decoder::digits(spelling);
    TinyLexicon lex;
    Text unknown=lex.word("龘龘龘龘",spelling),known=lex.word("一丁一丁",spelling);
    lex.key(code,unknown+known+lex.word("一一一丁",spelling));
    auto data=lex.bytes();
    Decoder d(data,{},{},{},{},{});
    d.loadLanguage(language);
    auto plain=d.lookup(code);
    check(plain.size()==3 && plain.front().text=="龘龘龘龘","fallback without a model");
    d.loadSentence(fixture);
    auto ranked=d.lookup(code);
    check(ranked.size()==3 && ranked.front().text!=plain.front().text && ranked[1].text==plain.front().text,
          "former first choice kept second even when multiple candidates outrank it");
    check(d.lookup(code,"zhuang").front().text==plain.front().text,"do not rerank a locked reading");
    d.remember(code,plain.front().text);
    check(d.lookup(code).front().text==plain.front().text,"manual choice outranks model");
    check(d.lookup(code,{},{},-1,false).front().text==ranked.front().text,"private search ignores selection");
    d.forget();
    check(d.lookup(code).front().text==ranked.front().text,"model after forgetting");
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
        TinyLexicon names;
        refs.clear();code=keys("tashuotahao");
        for(auto value:{"他说他好","她说他好","他说她好","塔说塔好","它说它好","塌说塌好","踏说踏好"})
            refs+=names.word(value,"ta'shuo'ta'hao");
        names.key(code,refs);
        auto otherBytes=names.bytes();
        Decoder other(otherBytes,{},{},{},{},{});
        other.loadLanguage(language);
        auto alts=other.lookup(code);
        check(alts.size()==8 && alts.front().text=="他说他好" && alts.back().text=="她说她好" &&
              Revision::available(code,{},alts.back()),"one alternate pronoun reading with repeated occurrences");
        check(other.lookup(code,"ta").size()==7,"pronoun variants never overwrite a syllable lock");
        TinyLexicon common;
        refs.clear();code=keys("qitashiqing");
        for(auto value:{"其他事情","其它事情","其塔事情","七塔事情","奇塔事情","齐塔事情","棋塔事情"})
            refs+=common.word(value,"qi'ta'shi'qing");
        common.key(code,refs);
        auto dict=common.bytes();
        Decoder plain(dict,{},{},{},{},{});
        plain.loadLanguage(language);
        check(plain.lookup(code).size()==7,"do not rewrite non-pronominal 他 in 其他");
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
                const auto &choice=rows[newRank-1];
                if((d.lexical(code,choice) || terms.lexical(code,choice,group)) &&
                   firstRun.record(code,choice,true))++eligible;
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
    checkSegmentationMass();checkUsage();checkRecovery();checkModelSelection(checkSentenceModel());
    Text dir=argc>=2?Text(argv[1])+"/":"mobile/ios/Resources/";
    auto dictionary=load(dir+"pinyin.yym"), joins=load(dir+"joins.bin"),
        sounds=load(dir+"syllables.txt"), follow=load(dir+"follow.tsv"),
        qwen=load(dir+"qwen-context.tsv"), symbols=load(dir+"symbols.tsv");
    Decoder d(dictionary,joins,sounds,follow,qwen,symbols);
    const auto language=load(dir+"pairs.bin"),triples=load(dir+"triples.bin");
    d.loadLanguage(language);
    d.loadTriples(triples);
    const auto sentence=load(dir+"sentence.bin");
    d.loadSentence(sentence);
    const auto association=load(dir+"association.bin");
    d.loadAssociation(association);
    const auto gap=load(dir+"gap.bin");
    d.loadGap(gap);
    const auto usage=load(dir+"usage.bin");
    d.loadUsage(usage);
    bool invalid=false;
    try{d.loadLanguage(View(language).substr(0,language.size()-1));}
    catch(const std::runtime_error &){invalid=true;}
    check(invalid,"reject truncated bigram table");
    invalid=false;
    try{d.loadTriples(language);}
    catch(const std::runtime_error &){invalid=true;}
    check(invalid,"reject a table of the wrong kind");
    checkIdioms(d,load(dir+"idioms.tsv"));checkChat(load(dir+"chat.tsv"));
    checkTerms(d,load(dir+"terms.tsv"));checkLearning();checkLearnTwice(d);checkRevisions(d);
    Chat chat;chat.load(load(dir+"chat.tsv"));
    for(bool nine:{false,true}){
        Text py="wanshangyiqichif";
        Composition draft;
        for(char c:nine?Decoder::digits(py):py)draft.insert(c);
        auto first=d.lookup(draft.code).front().text;
        check(chat.matches(draft,true,first,&d)==std::vector<Text>{"晚上一起吃饭"},"unfinished final syllable");
        check(chat.matches(draft,false,first,&d).empty(),"no sentence shortcut in private mode");
        check(d.lookup(draft.code).front().text==first,"chat leaves first choice alone");
        d.clearPath();
        check(chat.matches(draft,true,first,&d).empty(),"discard stale sentence prefix");
    }
    checkSentencePages();checkLocalSuggestions(d);checkEmbeddedWords();checkLinkedEdits(d);
    check(d.lookup("nihao").at(0).text=="你好","full");
    check(d.lexical("nihao",d.lookup("nihao").front()) && !d.lexical("nihao",{"语燕","ni'hao",5}),
          "only learn dictionary words implicitly");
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
    check(d.manuallyChosen("huifu",other) && !d.manuallyChosen("huifu",original),"manual override");
    check(d.lookup("huifu").at(0).text==other,"memory");
    check(d.lookup("huifu","","",-1,false).at(0).text==original,"private");
    d.forgetChoice("huifu");check(!d.manuallyChosen("huifu",other),"forget specific selection");
    d.remember("huifu",other);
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
    // Editing an impossible prefix must reopen the previous search range.
    for(bool nine:{false,true}){
        Text code=nine?Decoder::digits("zhongguoren"):"zhongguoren";
        for(Text prefix:{"zhonggzzzzzzzz","zhongguorenzzz"}){
            d.lookup(nine?Decoder::digits(prefix):prefix);
            auto edited=d.lookup(code);
            d.clearPath();
            auto clean=d.lookup(code);
            check(edited.size()==clean.size(),"edited prefix count");
            for(size_t i=0;i<clean.size();++i)
                check(edited[i].text==clean[i].text && edited[i].spelling==clean[i].spelling
                      && edited[i].used==clean[i].used,"edited prefix rank");
        }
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
