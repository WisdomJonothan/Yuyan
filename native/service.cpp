#include <initguid.h>
#include "shared.h"
#include "scope.h"
#include "transport.h"
#include <new>

HINSTANCE module = nullptr;
static LONG objects = 0;
static constexpr WCHAR windowClass[] = L"Yuyan.TSF.{B1C60297-F82C-4845-8AA6-EF809361BF27}";

// Older MinGW headers expose ITfTextInputProcessor but omit its extension.
#ifndef __ITfTextInputProcessorEx_INTERFACE_DEFINED__
struct ITfTextInputProcessorEx : ITfTextInputProcessor {
    virtual HRESULT STDMETHODCALLTYPE ActivateEx(ITfThreadMgr*, TfClientId, DWORD) = 0;
};
#endif
static constexpr GUID processorEx = {0x6e4e2102,0xf9cd,0x433d,{0xb4,0x96,0x30,0x3c,0xe0,0x3a,0x65,0x07}};

class RefObject {
    LONG refs = 1;
protected:
    RefObject() { InterlockedIncrement(&objects); }
    virtual ~RefObject() { InterlockedDecrement(&objects); }
    ULONG add() { return InterlockedIncrement(&refs); }
    ULONG drop() { auto n = InterlockedDecrement(&refs); if (!n) delete this; return n; }
};
#define REF_METHODS \
    ULONG STDMETHODCALLTYPE AddRef() override { return add(); } \
    ULONG STDMETHODCALLTYPE Release() override { return drop(); }

static bool Pressed(int key) { return (GetKeyState(key) & 0x8000) != 0; }
static bool IsShift(WPARAM vk) { return vk == VK_SHIFT || vk == VK_LSHIFT || vk == VK_RSHIFT; }
static bool Shortcut() {
    return Pressed(VK_CONTROL) || Pressed(VK_MENU) || Pressed(VK_LWIN) || Pressed(VK_RWIN);
}

class Service final : public ITfTextInputProcessorEx, public ITfKeyEventSink,
    public ITfThreadMgrEventSink, public ITfThreadFocusSink, public RefObject {
    ComPtr<ITfThreadMgr> manager;
    ComPtr<ITfContext> current;
    TfClientId client = 0;
    DWORD mgrCookie = TF_INVALID_COOKIE, focusCookie = TF_INVALID_COOKIE;
    HWND window = nullptr;
    bool composing = false, hasContext = false, shiftTap = false, canAppend = false;
    bool disabled = false, inEdit = false, calculator = false, afterNumber = false;
    DWORD epoch = 1, serial = 0;
    Transport transport;

    class Edit final : public ITfEditSession, public RefObject {
        Service* owner;
        ComPtr<ITfContext> context;
        DWORD action, key, shifted, epoch;
    public:
        BOOL handled = FALSE;
        Edit(Service* s, ITfContext* c, DWORD op, DWORD k, bool shift)
          : owner(s), action(op), key(k), shifted(shift), epoch(s->epoch) {
            owner->AddRef(); context.reset(c);
        }
        ~Edit() override { owner->Release(); }
        REF_METHODS
        HRESULT STDMETHODCALLTYPE QueryInterface(REFIID iid, void** out) override {
            if (!out) return E_POINTER;
            *out = nullptr;
            if (iid != IID_IUnknown && iid != __uuidof(ITfEditSession)) return E_NOINTERFACE;
            *out = static_cast<ITfEditSession*>(this);
            AddRef(); return S_OK;
        }
        HRESULT STDMETHODCALLTYPE DoEditSession(TfEditCookie ec) override {
            if (epoch != owner->epoch || !owner->window || owner->inEdit) return S_FALSE;
            owner->inEdit = true;
            auto hr = owner->EditKey(context.get(), ec, action, key, shifted, handled);
            owner->inEdit = false;
            return hr;
        }
    };

    static LRESULT CALLBACK Procedure(HWND h, UINT msg, WPARAM w, LPARAM l) {
        if (msg == WM_NCCREATE) {
            auto* p = reinterpret_cast<CREATESTRUCTW*>(l);
            SetWindowLongPtrW(h, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(p->lpCreateParams));
        }
        auto* self = reinterpret_cast<Service*>(GetWindowLongPtrW(h, GWLP_USERDATA));
        if (msg == kPickMessage + 1 && self && self->current && self->window == h &&
            self->serial == static_cast<DWORD>(w) && !self->inEdit) {
            self->AddRef();
            self->Run(self->current.get(), Relocate, 0, false);
            self->Release();
            return 0;
        }
        if (msg == kPickMessage && self && self->current && self->window == h &&
            self->serial == static_cast<DWORD>(w) && !self->disabled && !self->inEdit) {
            self->AddRef();
            self->Run(self->current.get(), Pick, 0, false);
            self->Release();
            return 0;
        }
        return DefWindowProcW(h, msg, w, l);
    }

    Request MakeRequest(DWORD op, DWORD key, DWORD shifted, RECT r) {
        return Request{kProtocol, GetCurrentProcessId(), HandleToULong(window), op, key, shifted,
                       r.left, r.top, r.bottom, ++serial};
    }

    void Cancel() {
        ++epoch;
        bool notify = composing || hasContext;
        composing = hasContext = shiftTap = calculator = canAppend = false;
        current.reset();
        if (notify && window) {
            Reply reply{};
            transport.Exchange(MakeRequest(Reset, 0, 0, RECT{}), reply);
        }
        transport.Close();
    }

    HRESULT EditKey(ITfContext* context, TfEditCookie ec, DWORD op, DWORD vk, DWORD shifted, BOOL& handled) {
        if (disabled || IsDisabled(context)) { Cancel(); return S_FALSE; }
        TF_SELECTION sel{};
        ULONG n = 0;
        if (FAILED(context->GetSelection(ec, TF_DEFAULT_SELECTION, 1, &sel, &n)) || n != 1 || !sel.range) {
            Cancel(); return S_FALSE;
        }
        bool exclude = ExcludedScope(context, ec, sel.range);
        auto r = exclude ? RECT{} : CaretBounds(context, ec, sel.range);
        sel.range->Release();
        if (exclude) { Cancel(); return S_FALSE; }
        if (op==Key && composing && canAppend && !shifted && vk>='A' && vk<='Z' &&
            transport.Append(MakeRequest(AppendLetter,vk,0,r))) {
            handled=TRUE;
            return S_OK;
        }
        Reply reply{};
        if (!transport.Exchange(MakeRequest(op, vk, shifted, r), reply)) {
            Cancel();
            return S_FALSE;
        }
        composing = (reply.flags & Composing) != 0;
        canAppend = (reply.flags & CanAppend) != 0;
        calculator = (reply.flags & Calculator) != 0;
        hasContext = (reply.flags & Context) != 0;
        current.reset(composing || hasContext ? context : nullptr);
        if (reply.chars && (reply.flags & Eaten)) {
            ComPtr<ITfInsertAtSelection> insert;
            if (!insert.query(context)) { Cancel(); return E_NOINTERFACE; }
            ComPtr<ITfRange> inserted;
            HRESULT hr = insert->InsertTextAtSelection(ec, 0, reply.text,
                static_cast<LONG>(reply.chars), inserted.put());
            if (SUCCEEDED(hr) && inserted && SUCCEEDED(inserted->Collapse(ec,TF_ANCHOR_END))) {
                TF_SELECTION caret{inserted.get(),{TF_AE_NONE,FALSE}};
                context->SetSelection(ec,1,&caret);
            }
            if (FAILED(hr)) { Cancel(); return hr; }
            if (hasContext) PostMessageW(window, kPickMessage+1, serial, 0);
        }
        handled = (reply.flags & Eaten) != 0;
        return S_OK;
    }

    BOOL Run(ITfContext* context, DWORD op, DWORD key, bool shifted) {
        if (!window || !context || disabled || inEdit) return FALSE;
        if (current && current.get() != context) {
            if (op == Pick) return FALSE;
            Cancel();
        }
        auto* edit = new(std::nothrow) Edit(this, context, op, key, shifted);
        if (!edit) return FALSE;
        HRESULT result = E_FAIL;
        HRESULT hr = context->RequestEditSession(client, edit, TF_ES_SYNC | TF_ES_READWRITE, &result);
        BOOL eat = SUCCEEDED(hr) && SUCCEEDED(result) && edit->handled;
        if (hr == TF_E_SYNCHRONOUS || result == TF_E_SYNCHRONOUS) {
            // A host may defer write locks. Only queue a conversion when the
            // service already owns the composition or this is a mouse choice.
            if (composing || op == Pick) {
                hr = context->RequestEditSession(client, edit, TF_ES_ASYNC | TF_ES_READWRITE, &result);
                eat = SUCCEEDED(hr) && SUCCEEDED(result);
            }
        }
        edit->Release();
        return eat;
    }

    bool Interested(ITfContext* context, WPARAM key) {
        if (!context || disabled || inEdit || !window || Shortcut() || (GetKeyState(VK_CAPITAL) & 1)) return false;
        if (IsShift(key)) return !IsDisabled(context);
        bool shift = Pressed(VK_SHIFT);
        if (calculator && ((key >= '0' && key <= '9') || (key >= VK_NUMPAD0 && key <= VK_DIVIDE)
            || key == VK_OEM_PLUS || key == VK_OEM_MINUS)) return true;
        if (shift) {
            return key == '1' || key == '6' || key == '9' || key == '0' ||
                key == VK_OEM_COMMA || key == VK_OEM_PERIOD || key == VK_OEM_2 || key == VK_OEM_1 ||
                key == VK_OEM_4 || key == VK_OEM_6 || key == VK_OEM_7 || key == VK_OEM_MINUS;
        }
        if (key >= 'A' && key <= 'Z') return !IsDisabled(context);
        if (afterNumber && key == VK_OEM_PERIOD && !composing) return false;
        if (key == VK_TAB || key == VK_ESCAPE) return composing || hasContext;
        if (key == VK_OEM_COMMA || key == VK_OEM_PERIOD || key == VK_OEM_2 || key == VK_OEM_1 ||
            key == VK_OEM_4 || key == VK_OEM_6 || key == VK_OEM_7) return true;
        if (!composing) return false;
        if ((key >= '1' && key <= '5') || (key >= VK_NUMPAD1 && key <= VK_NUMPAD5)) return true;
        switch (key) {
            case VK_SPACE: case VK_RETURN: case VK_BACK: case VK_DELETE:
            case VK_LEFT: case VK_RIGHT: case VK_HOME: case VK_END:
            case VK_PRIOR: case VK_NEXT: case VK_OEM_PLUS: case VK_OEM_MINUS:
            case VK_UP: case VK_DOWN: return true;
            default: return false;
        }
    }

public:
    REF_METHODS
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID iid, void** out) override {
        if (!out) return E_POINTER;
        *out = nullptr;
        if (iid == IID_IUnknown || iid == __uuidof(ITfTextInputProcessor) || iid == processorEx)
            *out = static_cast<ITfTextInputProcessorEx*>(this);
        else if (iid == __uuidof(ITfKeyEventSink)) *out = static_cast<ITfKeyEventSink*>(this);
        else if (iid == __uuidof(ITfThreadMgrEventSink)) *out = static_cast<ITfThreadMgrEventSink*>(this);
        else if (iid == __uuidof(ITfThreadFocusSink)) *out = static_cast<ITfThreadFocusSink*>(this);
        else return E_NOINTERFACE;
        AddRef(); return S_OK;
    }
    HRESULT STDMETHODCALLTYPE Activate(ITfThreadMgr* tm, TfClientId id) override {
        DWORD flags = 0;
        ComPtr<ITfThreadMgrEx> ex;
        if (ex.query(tm)) ex->GetActiveFlags(&flags);
        return ActivateEx(tm, id, flags);
    }
    HRESULT STDMETHODCALLTYPE ActivateEx(ITfThreadMgr* tm, TfClientId id, DWORD flags) override {
        if (!tm || manager) return E_INVALIDARG;
        disabled = (flags & TF_TMAE_SECUREMODE) != 0;
        if (disabled) return S_OK;
        WNDCLASSW wc{};
        wc.hInstance = module;
        wc.lpszClassName = windowClass;
        wc.lpfnWndProc = Procedure;
        if (!RegisterClassW(&wc) && GetLastError() != ERROR_CLASS_ALREADY_EXISTS)
            return HRESULT_FROM_WIN32(GetLastError());
        window = CreateWindowExW(0, windowClass, nullptr, 0, 0, 0, 0, 0, HWND_MESSAGE, nullptr, module, this);
        if (!window) return HRESULT_FROM_WIN32(GetLastError());
        client = id;
        manager.reset(tm);
        ComPtr<ITfKeystrokeMgr> keys;
        auto hr = keys.query(tm) ? keys->AdviseKeyEventSink(client, this, TRUE) : E_NOINTERFACE;
        if (FAILED(hr)) {
            manager.reset(); DestroyWindow(window); window = nullptr; return hr;
        }
        ComPtr<ITfSource> sink;
        if (sink.query(tm)) {
            sink->AdviseSink(__uuidof(ITfThreadMgrEventSink), static_cast<ITfThreadMgrEventSink*>(this), &mgrCookie);
            sink->AdviseSink(__uuidof(ITfThreadFocusSink), static_cast<ITfThreadFocusSink*>(this), &focusCookie);
        }
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE Deactivate() override {
        Cancel();
        if (window) {
            SetWindowLongPtrW(window, GWLP_USERDATA, 0);
            DestroyWindow(window);
            window = nullptr;
            UnregisterClassW(windowClass, module);
        }
        ComPtr<ITfSource> sink;
        if (sink.query(manager.get())) {
            if (mgrCookie != TF_INVALID_COOKIE) sink->UnadviseSink(mgrCookie);
            if (focusCookie != TF_INVALID_COOKIE) sink->UnadviseSink(focusCookie);
        }
        mgrCookie = focusCookie = TF_INVALID_COOKIE;
        ComPtr<ITfKeystrokeMgr> keys;
        if (keys.query(manager.get())) keys->UnadviseKeyEventSink(client);
        manager.reset(); client = 0;
        return S_OK;
    }

    HRESULT STDMETHODCALLTYPE OnTestKeyDown(ITfContext* c, WPARAM k, LPARAM, BOOL* eat) override {
        if (!eat) return E_POINTER;
        if (!IsShift(k)) shiftTap = false;
        *eat = Interested(c, k);
        if (!IsShift(k)) afterNumber = !*eat && !Pressed(VK_SHIFT) &&
            ((k >= '0' && k <= '9') || (k >= VK_NUMPAD0 && k <= VK_NUMPAD9));
        if (!*eat && (composing || hasContext) && !IsShift(k)) Cancel();
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE OnTestKeyUp(ITfContext*, WPARAM k, LPARAM, BOOL* eat) override {
        if (!eat) return E_POINTER;
        *eat = IsShift(k) && shiftTap;
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE OnKeyDown(ITfContext* c, WPARAM k, LPARAM lp, BOOL* eat) override {
        if (!eat) return E_POINTER;
        *eat = FALSE;
        if (!Interested(c, k)) { Cancel(); return S_OK; }
        if (IsShift(k)) {
            if (!(lp & 0x40000000)) shiftTap = true;
            *eat = TRUE;
        } else {
            shiftTap = false;
            *eat = Run(c, Key, static_cast<DWORD>(k), Pressed(VK_SHIFT));
        }
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE OnKeyUp(ITfContext* c, WPARAM k, LPARAM, BOOL* eat) override {
        if (!eat) return E_POINTER;
        *eat = FALSE;
        if (IsShift(k) && shiftTap) {
            shiftTap = false;
            if (!Shortcut()) *eat = Run(c, Key, VK_SHIFT, false);
        }
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE OnPreservedKey(ITfContext*, REFGUID, BOOL* eat) override {
        if (!eat) return E_POINTER;
        *eat = FALSE; return S_OK;
    }
    HRESULT STDMETHODCALLTYPE OnSetFocus(BOOL foreground) override { if (!foreground) Cancel(); return S_OK; }
    HRESULT STDMETHODCALLTYPE OnSetFocus(ITfDocumentMgr* a, ITfDocumentMgr* b) override {
        if (a != b) Cancel();
        return S_OK;
    }
    HRESULT STDMETHODCALLTYPE OnInitDocumentMgr(ITfDocumentMgr*) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE OnUninitDocumentMgr(ITfDocumentMgr*) override { return S_OK; }
    HRESULT STDMETHODCALLTYPE OnPushContext(ITfContext*) override { Cancel(); return S_OK; }
    HRESULT STDMETHODCALLTYPE OnPopContext(ITfContext*) override { Cancel(); return S_OK; }
    HRESULT STDMETHODCALLTYPE OnSetThreadFocus() override { return S_OK; }
    HRESULT STDMETHODCALLTYPE OnKillThreadFocus() override { Cancel(); return S_OK; }
};

class Factory final : public IClassFactory, public RefObject {
public:
    REF_METHODS
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID iid, void** out) override {
        if (!out) return E_POINTER;
        *out = nullptr;
        if (iid != IID_IUnknown && iid != IID_IClassFactory) return E_NOINTERFACE;
        *out = static_cast<IClassFactory*>(this);
        AddRef(); return S_OK;
    }
    HRESULT STDMETHODCALLTYPE CreateInstance(IUnknown* outer, REFIID iid, void** out) override {
        if (!out) return E_POINTER;
        *out = nullptr;
        if (outer) return CLASS_E_NOAGGREGATION;
        auto* s = new(std::nothrow) Service();
        if (!s) return E_OUTOFMEMORY;
        HRESULT hr = s->QueryInterface(iid, out);
        s->Release(); return hr;
    }
    HRESULT STDMETHODCALLTYPE LockServer(BOOL lock) override {
        if (lock) InterlockedIncrement(&objects);
        else InterlockedDecrement(&objects);
        return S_OK;
    }
};

extern "C" HRESULT WINAPI DllGetClassObject(REFCLSID clsid, REFIID iid, void** out) {
    if (clsid != kService) return CLASS_E_CLASSNOTAVAILABLE;
    auto* f = new(std::nothrow) Factory();
    if (!f) return E_OUTOFMEMORY;
    HRESULT hr = f->QueryInterface(iid, out);
    f->Release(); return hr;
}
extern "C" HRESULT WINAPI DllCanUnloadNow() {
    return InterlockedCompareExchange(&objects, 0, 0) == 0 ? S_OK : S_FALSE;
}
BOOL WINAPI DllMain(HINSTANCE instance, DWORD reason, LPVOID) {
    if (reason == DLL_PROCESS_ATTACH) module = instance;
    return TRUE;
}
