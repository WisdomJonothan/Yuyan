#pragma once
#include "../native/shared.h"

// No operating-system input profile is switched in --local. This adapter
// routes test events to a separate build of the COM DLL with a test pipe. The context,
// edit sessions and ITextStoreACP are still managed by the real TSF runtime.
class LocalKeys final : public ITfThreadMgr, public ITfKeystrokeMgr {
    LONG refs=1;
    ComPtr<ITfKeyEventSink> sink;
    ITfThreadMgr* manager;
    ComPtr<ITfContext> context;
public:
    explicit LocalKeys(ITfThreadMgr* tm):manager(tm){}
    void SetManager(ITfThreadMgr* tm){manager=tm;}
    void Bind(ITfContext* ctx){context.reset(ctx);}
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID iid,void** out) override {
        if(!out)return E_POINTER;
        *out=nullptr;
        if(iid==IID_IUnknown || iid==__uuidof(ITfThreadMgr))*out=static_cast<ITfThreadMgr*>(this);
        else if(iid==__uuidof(ITfKeystrokeMgr))*out=static_cast<ITfKeystrokeMgr*>(this);
        else return E_NOINTERFACE;
        AddRef();return S_OK;
    }
    ULONG STDMETHODCALLTYPE AddRef() override { return InterlockedIncrement(&refs); }
    ULONG STDMETHODCALLTYPE Release() override {return InterlockedDecrement(&refs);}
    HRESULT STDMETHODCALLTYPE Activate(TfClientId*) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE Deactivate() override{return S_OK;}
    HRESULT STDMETHODCALLTYPE CreateDocumentMgr(ITfDocumentMgr** p) override{return manager->CreateDocumentMgr(p);}
    HRESULT STDMETHODCALLTYPE EnumDocumentMgrs(IEnumTfDocumentMgrs**) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE GetFocus(ITfDocumentMgr** p) override{return manager->GetFocus(p);}
    HRESULT STDMETHODCALLTYPE SetFocus(ITfDocumentMgr* p) override{return manager->SetFocus(p);}
    HRESULT STDMETHODCALLTYPE AssociateFocus(HWND,ITfDocumentMgr*,ITfDocumentMgr**) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE IsThreadFocus(BOOL* b) override{*b=TRUE;return S_OK;}
    HRESULT STDMETHODCALLTYPE GetFunctionProvider(REFCLSID,ITfFunctionProvider**) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE EnumFunctionProviders(IEnumTfFunctionProviders**) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE GetGlobalCompartment(ITfCompartmentMgr**) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE AdviseKeyEventSink(TfClientId,ITfKeyEventSink* p,BOOL) override{
        sink.reset(p);return S_OK;
    }
    HRESULT STDMETHODCALLTYPE UnadviseKeyEventSink(TfClientId) override{sink.reset();return S_OK;}
    HRESULT STDMETHODCALLTYPE GetForeground(CLSID* p) override{*p=kService;return S_OK;}
    HRESULT STDMETHODCALLTYPE TestKeyDown(WPARAM w,LPARAM l,BOOL* b) override{return sink->OnTestKeyDown(context.get(),w,l,b);}
    HRESULT STDMETHODCALLTYPE TestKeyUp(WPARAM w,LPARAM l,BOOL* b) override{return sink->OnTestKeyUp(context.get(),w,l,b);}
    HRESULT STDMETHODCALLTYPE KeyDown(WPARAM w,LPARAM l,BOOL* b) override{return sink->OnKeyDown(context.get(),w,l,b);}
    HRESULT STDMETHODCALLTYPE KeyUp(WPARAM w,LPARAM l,BOOL* b) override{return sink->OnKeyUp(context.get(),w,l,b);}
    HRESULT STDMETHODCALLTYPE GetPreservedKey(ITfContext*,const TF_PRESERVEDKEY*,GUID*) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE IsPreservedKey(REFGUID,const TF_PRESERVEDKEY*,BOOL*) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE PreserveKey(TfClientId,REFGUID,const TF_PRESERVEDKEY*,const WCHAR*,ULONG) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE UnpreserveKey(REFGUID,const TF_PRESERVEDKEY*) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE SetPreservedKeyDescription(REFGUID,const WCHAR*,ULONG) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE GetPreservedKeyDescription(REFGUID,BSTR*) override{return E_NOTIMPL;}
    HRESULT STDMETHODCALLTYPE SimulatePreservedKey(ITfContext*,REFGUID,BOOL*) override{return E_NOTIMPL;}
};
