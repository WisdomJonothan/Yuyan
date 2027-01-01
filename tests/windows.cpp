#include "../native/shared.h"
#include "TextStore.h"
#include "LocalKeys.h"
#include <imm.h>
#include <cstdio>
#include <string>
#include <vector>
#include <algorithm>
#include <fstream>
#include <sstream>
#include <chrono>

// All keys go directly to the test thread's TSF keystroke manager. This
// harness never sends system-wide input and reads only its own Edit control.
static constexpr GUID microsoft={0x81d4e9c9,0x1d3b,0x41bc,{0x9e,0x6c,0x4b,0x40,0xbf,0x79,0xe3,0x5e}};
static constexpr GUID microsoftProfile={0xfa550b04,0x5ad7,0x411f,{0xa5,0xac,0xca,0x03,0x8e,0xc5,0x15,0xd7}};
static constexpr GUID wetype={0x86598fb9,0x66a2,0x463e,{0xb9,0xc2,0xae,0xb9,0x06,0xd4,0x77,0xad}};
static constexpr GUID wetypeProfile={0x607fdf85,0xfcc8,0x4dbd,{0xa3,0x65,0x41,0x29,0x6f,0x98,0x0c,0x9c}};
static constexpr DWORD perProcess=0x10000000;
static HWND host=nullptr, editor=nullptr, password=nullptr;
static bool interrupted=false;
static void Pump(int ms) {
    auto stop=GetTickCount64()+ms;
    for(;;) {
        MSG msg{};
        while(PeekMessageW(&msg,nullptr,0,0,PM_REMOVE)) {
            if (msg.message>=WM_KEYFIRST && msg.message<=WM_KEYLAST) {
                // No synthetic events are delivered through the window queue.
                // Stop the run if the operator starts using the keyboard.
                interrupted=true;
                continue;
            }
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
        auto now=GetTickCount64();
        if(interrupted || now>=stop)break;
        MsgWaitForMultipleObjects(0,nullptr,FALSE,static_cast<DWORD>(stop-now),QS_ALLINPUT);
    }
}

static std::string Text() {
    WCHAR buf[512]{};
    int len=GetWindowTextW(editor,buf,ARRAYSIZE(buf));
    int bytes=WideCharToMultiByte(CP_UTF8,0,buf,len,nullptr,0,nullptr,nullptr);
    std::string text(bytes,'\0');
    WideCharToMultiByte(CP_UTF8,0,buf,len,text.data(),bytes,nullptr,nullptr);
    return text;
}

static bool KeyEvent(ITfKeystrokeMgr* keys, UINT vk) {
    auto scan=MapVirtualKeyW(vk,MAPVK_VK_TO_VSC);
    LPARAM lp=1|(scan<<16);
    BOOL used=FALSE;
    if(SUCCEEDED(keys->TestKeyDown(vk,lp,&used)) && used)
        keys->KeyDown(vk,lp,&used);
    BOOL up=FALSE;lp|=0xc0000000;
    if(SUCCEEDED(keys->TestKeyUp(vk,lp,&up)) && up)
        keys->KeyUp(vk,lp,&up);
    return !!used;
}

static int Run(int argc, wchar_t** argv) {
    ComPtr<ITfThreadMgr> thread;
    LocalKeys local(nullptr);
    ComPtr<ITfKeystrokeMgr> keys;
    ComPtr<ITfInputProcessorProfileMgr> profiles;
    if(!thread.create(CLSID_TF_ThreadMgr) || !keys.query(thread.get()) ||
        !profiles.create(CLSID_TF_InputProcessorProfiles))return 2;
    TfClientId id=0;
    ComPtr<ITfThreadMgrEx> tx;
    if (!tx.query(thread.get()) || FAILED(tx->ActivateEx(&id,0)))return 3;
    TF_INPUTPROCESSORPROFILE old{};
    HRESULT got=profiles->GetActiveProfile(GUID_TFCAT_TIP_KEYBOARD,&old);
    GUID clsid=kService, profile=kProfile;
    const std::wstring mode=argc>1?argv[1]:L"--yuyan";
    bool isLocal=mode==L"--local";
    if(mode==L"--microsoft"){clsid=microsoft;profile=microsoftProfile;}
    if(mode==L"--wetype"){clsid=wetype;profile=wetypeProfile;}
    ComPtr<ITfTextInputProcessor> tip;
    ComPtr<IClassFactory> factory;
    HMODULE plugin=nullptr;
    HRESULT hr;
    if (isLocal) {
        // A registered IME with the same DLL basename may already be loaded.
        // Bind to the test executable's sibling, never to its installed copy.
        wchar_t filename[MAX_PATH];
        DWORD pathLen=GetModuleFileNameW(nullptr,filename,ARRAYSIZE(filename));
        if(!pathLen||pathLen>=ARRAYSIZE(filename))return 4;
        auto dir=std::wstring(filename);
        dir.resize(dir.find_last_of(L"\\")+1);
#ifdef _WIN64
        dir+=L"Yuyan.dll";
#else
        dir+=L"Yuyan32.dll";
#endif
        plugin=LoadLibraryW(dir.c_str());
        if(!plugin)return 4;
        if(!GetModuleFileNameW(plugin,filename,ARRAYSIZE(filename))||_wcsicmp(filename,dir.c_str()))return 4;
        using GetClass=HRESULT(WINAPI*)(REFCLSID,REFIID,void**);
        auto get=reinterpret_cast<GetClass>(GetProcAddress(plugin,"DllGetClassObject"));
        if(!get || FAILED(get(kService,IID_IClassFactory,reinterpret_cast<void**>(factory.put()))))return 5;
        hr=factory->CreateInstance(nullptr,__uuidof(ITfTextInputProcessor),reinterpret_cast<void**>(tip.put()));
        local.SetManager(thread.get());
        keys.reset(&local);
        if(SUCCEEDED(hr))hr=tip->Activate(&local,id);
    } else hr=profiles->ActivateProfile(1,kLanguage,clsid,profile,nullptr,perProcess);
    printf("activate=%08lx previous=%08lx\n",static_cast<unsigned long>(hr),old.clsid.Data1);
    if(FAILED(hr))return 6;
    HWND original=GetForegroundWindow();
    host=CreateWindowExW(WS_EX_TOOLWINDOW,L"STATIC",L"Yuyan TSF QA",WS_POPUP,
        -25000,-25000,460,120,nullptr,nullptr,GetModuleHandle(nullptr),nullptr);
    editor=CreateWindowExW(0,L"EDIT",L"",WS_CHILD|WS_VISIBLE|WS_BORDER|ES_AUTOHSCROLL,
        10,8,430,42,host,nullptr,nullptr,nullptr);
    password=CreateWindowExW(0,L"EDIT",L"",WS_CHILD|WS_VISIBLE|ES_PASSWORD,
        10,64,430,42,host,nullptr,nullptr,nullptr);
    if(!isLocal){
        ShowWindow(host,SW_SHOWNOACTIVATE);
        SetForegroundWindow(host);
    }
    SetFocus(editor);Pump(80);
    ComPtr<ITfDocumentMgr> document;
    ComPtr<ITfContext> context;
    auto* store=new TestStore(editor);
    TfEditCookie cookie=0;
    if (FAILED(thread->CreateDocumentMgr(document.put())) ||
        FAILED(document->CreateContext(id,0,static_cast<ITextStoreACP*>(store),context.put(),&cookie)) ||
        FAILED(document->Push(context.get())) ||
        FAILED(thread->SetFocus(document.get())))return 20;
    if(isLocal)local.Bind(context.get());
    Pump(320);
    ComPtr<ITfCompartmentMgr> cm;
    ComPtr<ITfCompartment> open,modeComp;
    VARIANT previousOpen{}, previousMode{}, enabled{};
    constexpr GUID conversion={0xccf05dd8,0x4a87,0x11d7,{0xa6,0xe2,0x00,0x06,0x5b,0x84,0x43,0x5c}};
    if(!isLocal && cm.query(thread.get()) &&
       SUCCEEDED(cm->GetCompartment(GUID_COMPARTMENT_KEYBOARD_OPENCLOSE,open.put())) &&
       SUCCEEDED(cm->GetCompartment(conversion,modeComp.put()))) {
        open->GetValue(&previousOpen); modeComp->GetValue(&previousMode);
        enabled.vt=VT_I4; enabled.lVal=1;
        open->SetValue(id,&enabled); modeComp->SetValue(id,&enabled);
        Pump(120);
        printf("input open=%ld conversion=%ld\n",previousOpen.lVal,previousMode.lVal);
    }
    DWORD tfFlags=0;
    tx->GetActiveFlags(&tfFlags);
    GUID active{};auto fg=keys->GetForeground(&active);
    TF_INPUTPROCESSORPROFILE now{};
    auto pr=profiles->GetActiveProfile(GUID_TFCAT_TIP_KEYBOARD,&now);
    printf("flags=%lx fg=%lx profile=%lx/%08lx locale=%lx\n",tfFlags,
        (unsigned long)fg,(unsigned long)pr,now.clsid.Data1,
        HandleToULong(GetKeyboardLayout(0)));
    printf("requested=%08lx actual=%08lx front=%d focus=%d doc=%d ctx=%d\n",
        clsid.Data1,active.Data1,GetForegroundWindow()==host,GetFocus()==editor,!!document,!!context);
    int status=0;
    if (!isLocal && clsid!=active && clsid!=now.clsid) status=7;
    if (GetFocus()!=editor || (!isLocal && GetForegroundWindow()!=host))status=8;
    std::vector<double> latencies;
    auto key=[&](UINT vk){
        auto before=std::chrono::steady_clock::now();
        bool ok=KeyEvent(keys.get(),vk);
        auto after=std::chrono::steady_clock::now();
        latencies.push_back(std::chrono::duration<double,std::milli>(after-before).count());
        return ok;
    };
    auto type=[&](const std::string& code,int pause,bool verbose){
        for(char c:code){
            if(interrupted)break;
            UINT vk=c=='\''?VK_OEM_7:(c>='a'&&c<='z'?c-32:(unsigned char)c);
            bool ok=key(vk);if(verbose)printf("%c:%d ",c,ok);
            Pump(pause);
        }
    };
    auto waitCommit=[&](){
        auto until=GetTickCount64()+2500;
        while(!interrupted && (store->compositions>0||store->value.empty()) && GetTickCount64()<until)Pump(4);
        return store->compositions==0 && !store->value.empty();
    };
    if(!status) {
        type("nihao",35,true);
        bool space=key(VK_SPACE);
        if(space)waitCommit();
        Pump(100);
        printf("space=%d output=%s\n",space,Text().c_str());
        if(Text()!=u8"你好")status=9;
    }
    if(!status && argc>=3) {
        std::ifstream file(argv[2]);
        std::string line;
        int hits=0,total=0,missing=0;
        std::vector<double> commits;
        int pause=argc>=4?_wtoi(argv[3]):30;
        latencies.clear();
        while(std::getline(file,line)) {
            if(line.empty()||line[0]=='#')continue;
            if(interrupted||(!isLocal&&(GetFocus()!=editor||GetForegroundWindow()!=host))){status=10;break;}
            auto tab=line.find('\t');
            if(tab==std::string::npos)continue;
            auto code=line.substr(0,tab), want=line.substr(tab+1);
            if(!want.empty() && want.back()=='\r')want.pop_back();
            KeyEvent(keys.get(),VK_ESCAPE);
            store->Clear();Pump(8);
            type(code,pause,false);
            auto at=std::chrono::steady_clock::now();
            key(VK_SPACE);
            if(!waitCommit()){printf("incomplete commit %s\n",code.c_str());status=16;break;}
            commits.push_back(std::chrono::duration<double,std::milli>(std::chrono::steady_clock::now()-at).count());
            Pump(24);
            auto actual=Text();
            printf("%s\t%s\t%s\n",code.c_str(),want.c_str(),actual.c_str());
            hits+=actual==want; total++; missing+=actual.empty();
        }
        if(total==0||missing)status=11;
        if(commits.size()){
            std::sort(commits.begin(),commits.end());
            printf("commit_ms p50=%.3f p95=%.3f max=%.3f\n",commits[commits.size()/2],
                commits[commits.size()*95/100],commits.back());
        }
        printf("hits=%d total=%d empty=%d\n",hits,total,missing);
    }
    if(!status&&clsid==kService&&argc<3){
        store->Clear();Pump(10);
        type("shuru",15,false);
        bool back=key(VK_BACK);
        double backMs=latencies.back();
        type("ufa",15,false);
        bool space=key(VK_SPACE);
        if(space)waitCommit();
        printf("edit_back=%d back_ms=%.3f edit_space=%d space_ms=%.3f\n",back,backMs,space,latencies.back());
        printf("correction=%s\n",Text().c_str());
        if(!back || !space || Text()!=u8"输入法")status=12;
        store->Clear();Pump(10);
        type("zhong",15,false); key(VK_ESCAPE);Pump(15);
        if(!Text().empty())status=13;
        SetFocus(password);Pump(40);
        bool intercepted=key('N');
        printf("password_intercepted=%d\n",intercepted);
        if(intercepted)status=14;
        SetFocus(editor);Pump(40);
        if(key(VK_SPACE))status=15;
    }
    if(!latencies.empty()){
        std::sort(latencies.begin(),latencies.end());
        printf("keys=%zu dispatch_ms p50=%.3f p95=%.3f max=%.3f\n",latencies.size(),
               latencies[latencies.size()/2],latencies[latencies.size()*95/100],latencies.back());
    }
    if(GetForegroundWindow()==host && IsWindow(original))SetForegroundWindow(original);
    if (open && previousOpen.vt==VT_I4) open->SetValue(id,&previousOpen);
    if (modeComp && previousMode.vt==VT_I4) modeComp->SetValue(id,&previousMode);
    VariantClear(&previousOpen);VariantClear(&previousMode);
    thread->SetFocus(nullptr);
    document->Pop(TF_POPF_ALL);
    store->Release();
    DestroyWindow(host);Pump(45);
    if(isLocal){tip->Deactivate();local.Bind(nullptr);}
    else if(got==S_OK && old.dwProfileType)
        profiles->ActivateProfile(old.dwProfileType,old.langid,old.clsid,old.guidProfile,old.hkl,perProcess);
    context.reset();document.reset();tip.reset();factory.reset();
    thread->Deactivate();
    if(plugin)FreeLibrary(plugin);
    return interrupted ? 17 : status;
}

int wmain(int argc,wchar_t** argv) {
    SetConsoleOutputCP(CP_UTF8);
    if(FAILED(CoInitializeEx(nullptr,COINIT_APARTMENTTHREADED)))return 1;
    int rc=Run(argc,argv);
    CoUninitialize();
    printf("result=%d\n",rc);
    return rc;
}

int WINAPI wWinMain(HINSTANCE,HINSTANCE,LPWSTR,int) {
    return wmain(__argc,__wargv);
}
