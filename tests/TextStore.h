#pragma once
#include "../native/shared.h"
#include <string>
#include <algorithm>

// A minimal, in-process Windows TSF text store. The test client owns the
// document, selection and locks. It never reads another application's text.
class TestStore final : public ITextStoreACP, public ITfContextOwnerCompositionSink {
    LONG refs = 1;
    ComPtr<ITextStoreACPSink> sink;
    TS_SELECTION_ACP selection{};
    HWND hwnd;
    DWORD lock = 0, queued = 0;
public:
    int compositions=0;
    HRESULT STDMETHODCALLTYPE OnStartComposition(ITfCompositionView*,BOOL* ok) override {
        ++compositions;*ok=TRUE;return S_OK;
    }
    HRESULT STDMETHODCALLTYPE OnUpdateComposition(ITfCompositionView*,ITfRange*) override {return S_OK;}
    HRESULT STDMETHODCALLTYPE OnEndComposition(ITfCompositionView*) override {
        if(compositions>0)--compositions;
        return S_OK;
    }
    std::wstring value;
    explicit TestStore(HWND edit) : hwnd(edit) { selection.style.ase=TS_AE_END; }
    void Clear() {
        TS_TEXTCHANGE change{0,static_cast<LONG>(value.size()),0};
        value.clear();
        selection.acpStart=selection.acpEnd=0;
        SetWindowTextW(hwnd,L"");
        if(sink) {
            if(change.acpOldEnd) sink->OnTextChange(0,&change);
            sink->OnSelectionChange();
        }
    }
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID iid, void** out) override {
        if (!out) return E_POINTER;
        *out=nullptr;
        if(iid==__uuidof(ITfContextOwnerCompositionSink))*out=static_cast<ITfContextOwnerCompositionSink*>(this);
        else if(iid==IID_IUnknown || iid==__uuidof(ITextStoreACP))*out=static_cast<ITextStoreACP*>(this);
        else return E_NOINTERFACE;
        AddRef();return S_OK;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return InterlockedIncrement(&refs); }
    ULONG STDMETHODCALLTYPE Release() override {
        ULONG n=InterlockedDecrement(&refs);if(!n)delete this;return n;
    }
    HRESULT STDMETHODCALLTYPE AdviseSink(REFIID iid,IUnknown* who,DWORD) override {
        if(iid!=__uuidof(ITextStoreACPSink))return E_NOINTERFACE;
        return sink.query(who)?S_OK:E_NOINTERFACE;
    }
    HRESULT STDMETHODCALLTYPE UnadviseSink(IUnknown*) override {sink.reset();return S_OK;}
    HRESULT STDMETHODCALLTYPE RequestLock(DWORD flags,HRESULT* result) override {
        if(!sink)return E_FAIL;
        if(lock) {
            if(flags&TS_LF_SYNC){*result=TS_E_SYNCHRONOUS;return S_OK;}
            queued=flags;*result=TS_S_ASYNC;return S_OK;
        }
        lock=flags;*result=sink->OnLockGranted(flags);lock=0;
        while(queued) {
            lock=queued;queued=0;sink->OnLockGranted(lock);lock=0;
        }
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE GetStatus(TS_STATUS* status) override {
        status->dwDynamicFlags=0;status->dwStaticFlags=TS_SS_NOHIDDENTEXT;return S_OK;
    }
    HRESULT STDMETHODCALLTYPE QueryInsert(LONG start,LONG end,ULONG,LONG* left,LONG* right) override {
        *left=start;*right=end;return S_OK;
    }
    HRESULT STDMETHODCALLTYPE GetSelection(ULONG i,ULONG count,TS_SELECTION_ACP* out,ULONG* got) override {
        *got=0;
        if(count && (i==0||i==TS_DEFAULT_SELECTION)){*out=selection;*got=1;}
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE SetSelection(ULONG count,const TS_SELECTION_ACP* in) override {
        if(count!=1 || in->acpStart<0||in->acpEnd<in->acpStart||in->acpEnd>(LONG)value.size())return E_INVALIDARG;
        selection=*in;return S_OK;
    }
    HRESULT STDMETHODCALLTYPE GetText(LONG start,LONG end,WCHAR* out,ULONG cap,ULONG* got,
        TS_RUNINFO* runs,ULONG runCap,ULONG* runCount,LONG* next) override {
        if(end<0)end=(LONG)value.size();
        if(start<0||end<start||end>(LONG)value.size())return TS_E_INVALIDPOS;
        ULONG n=end-start;
        if(cap)n=std::min(cap,n);
        if(out&&cap&&n)CopyMemory(out,value.data()+start,n*sizeof(WCHAR));
        if(got)*got=cap?n:0;
        if(runCount)*runCount=(runCap&&n)?1:0;
        if(runCap&&n){runs[0].uCount=n;runs[0].type=TS_RT_PLAIN;}
        if(next)*next=start+n;
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE SetText(DWORD,LONG start,LONG end,const WCHAR* text,ULONG n,TS_TEXTCHANGE* ch) override {
        if(start<0||end<start||end>(LONG)value.size())return TS_E_INVALIDPOS;
        value.replace(start,end-start,text?text:L"",n);
        if(ch)*ch=TS_TEXTCHANGE{start,end,start+static_cast<LONG>(n)};
        selection.acpStart=selection.acpEnd=start+n;
        SetWindowTextW(hwnd,value.c_str());
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE GetFormattedText(LONG,LONG,IDataObject**) override {return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE GetEmbedded(LONG,REFGUID,REFIID,IUnknown**) override {return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE QueryInsertEmbedded(const GUID*,const FORMATETC*,BOOL* ok) override {*ok=FALSE;return S_OK;}
    HRESULT STDMETHODCALLTYPE InsertEmbedded(DWORD,LONG,LONG,IDataObject*,TS_TEXTCHANGE*) override {return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE InsertTextAtSelection(DWORD flags,const WCHAR* s,ULONG n,LONG* start,LONG* end,TS_TEXTCHANGE* ch) override {
        if (getenv("YUYAN_TRACE")) printf("[insert flags=%lu n=%lu]",flags,n);
        LONG a=selection.acpStart,b=selection.acpEnd;
        if(start)*start=a;
        if(end)*end=(flags&TS_IAS_QUERYONLY)?b:a+static_cast<LONG>(n);
        if(flags&TS_IAS_QUERYONLY)return S_OK;
        return SetText(0,a,b,s,n,ch);
    }
    HRESULT STDMETHODCALLTYPE InsertEmbeddedAtSelection(DWORD,IDataObject*,LONG*,LONG*,TS_TEXTCHANGE*) override {return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE RequestSupportedAttrs(DWORD,ULONG,const TS_ATTRID*) override {return S_OK;}
    HRESULT STDMETHODCALLTYPE RequestAttrsAtPosition(LONG,ULONG,const TS_ATTRID*,DWORD) override {return S_OK;}
    HRESULT STDMETHODCALLTYPE RequestAttrsTransitioningAtPosition(LONG,ULONG,const TS_ATTRID*,DWORD) override {return S_OK;}
    HRESULT STDMETHODCALLTYPE FindNextAttrTransition(LONG,LONG halt,ULONG,const TS_ATTRID*,DWORD,LONG* n,BOOL* f,LONG* off) override {
        *n=halt;*f=FALSE;*off=0;return S_OK;
    }
    HRESULT STDMETHODCALLTYPE RetrieveRequestedAttrs(ULONG,TS_ATTRVAL*,ULONG* n) override {*n=0;return S_OK;}
    HRESULT STDMETHODCALLTYPE GetEndACP(LONG* end) override {*end=(LONG)value.size();return S_OK;}
    HRESULT STDMETHODCALLTYPE GetActiveView(TsViewCookie* view) override {*view=1;return S_OK;}
    HRESULT STDMETHODCALLTYPE GetACPFromPoint(TsViewCookie,const POINT*,DWORD,LONG* pos) override {*pos=selection.acpEnd;return S_OK;}
    HRESULT STDMETHODCALLTYPE GetTextExt(TsViewCookie,LONG,LONG,RECT* r,BOOL* clipped) override {
        *r=RECT{-24990,-24990,-24989,-24968};*clipped=FALSE;return S_OK;
    }
    HRESULT STDMETHODCALLTYPE GetScreenExt(TsViewCookie,RECT* r) override {GetWindowRect(hwnd,r);return S_OK;}
    HRESULT STDMETHODCALLTYPE GetWnd(TsViewCookie,HWND* w) override {*w=hwnd;return S_OK;}
};
