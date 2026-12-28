#pragma once
#include "shared.h"

// A protected context never reaches the IPC client. No surrounding document
// text is requested, even in an ordinary edit control.
inline bool IsDisabled(ITfContext* context) {
    if (!context) return true;
    TF_STATUS status{};
    if (SUCCEEDED(context->GetStatus(&status)) && (status.dwStaticFlags & TF_SD_READONLY)) return true;
    ComPtr<ITfCompartmentMgr> manager;
    if (manager.query(context)) {
        const GUID* flags[] = { &GUID_COMPARTMENT_KEYBOARD_DISABLED, &GUID_COMPARTMENT_EMPTYCONTEXT };
        for (const GUID* flag : flags) {
            ComPtr<ITfCompartment> compartment;
            VARIANT v;
            VariantInit(&v);
            if (SUCCEEDED(manager->GetCompartment(*flag, compartment.put())) && compartment &&
                SUCCEEDED(compartment->GetValue(&v))) {
                bool disabled = (v.vt == VT_I4 && v.lVal != 0);
                VariantClear(&v);
                if (disabled) return true;
            }
        }
    }
    if (HWND hwnd = GetFocus()) {
        WCHAR name[64]{};
        GetClassNameW(hwnd, name, ARRAYSIZE(name));
        if ((!_wcsicmp(name, L"Edit") || !_wcsnicmp(name, L"RichEdit", 8) ||
             wcsstr(name, L".EDIT.")) && (GetWindowLongPtrW(hwnd, GWL_STYLE) & ES_PASSWORD)) return true;
    }
    return false;
}

inline bool ExcludedScope(ITfContext* context, TfEditCookie ec, ITfRange* range) {
    ComPtr<ITfReadOnlyProperty> property;
    if (FAILED(context->GetAppProperty(GUID_PROP_INPUTSCOPE, property.put())) || !property) return false;
    VARIANT v;
    VariantInit(&v);
    bool excluded = false;
    if (SUCCEEDED(property->GetValue(ec, range, &v)) && v.vt == VT_UNKNOWN && v.punkVal) {
        ComPtr<ITfInputScope> scope;
        if (scope.query(v.punkVal)) {
            InputScope* values = nullptr;
            UINT count = 0;
            if (SUCCEEDED(scope->GetInputScopes(&values, &count))) {
                for (UINT i = 0; i < count; i++) {
                    switch (values[i]) {
                    case IS_PASSWORD: case IS_PRIVATE: case IS_NUMERIC_PASSWORD:
                    case IS_NUMERIC_PIN: case IS_ALPHANUMERIC_PIN: case IS_ALPHANUMERIC_PIN_SET:
                    case IS_LOGINNAME: case IS_EMAIL_USERNAME: case IS_EMAIL_SMTPEMAILADDRESS:
                    case IS_URL: case IS_DIGITS: case IS_NUMBER: case IS_TELEPHONE_FULLTELEPHONENUMBER:
                        excluded = true;
                        break;
                    default: break;
                    }
                }
            }
            CoTaskMemFree(values);
        }
    }
    VariantClear(&v);
    return excluded;
}

inline RECT CaretBounds(ITfContext* context, TfEditCookie ec, ITfRange* range) {
    RECT r{};
    BOOL clipped = FALSE;
    ComPtr<ITfContextView> view;
    if (SUCCEEDED(context->GetActiveView(view.put())) && view &&
        SUCCEEDED(view->GetTextExt(ec, range, &r, &clipped)) && r.bottom > r.top) return r;
    GUITHREADINFO gui{};
    gui.cbSize = sizeof(gui);
    if (GetGUIThreadInfo(GetCurrentThreadId(), &gui) && gui.hwndCaret) {
        r = gui.rcCaret;
        MapWindowPoints(gui.hwndCaret, HWND_DESKTOP, reinterpret_cast<POINT*>(&r), 2);
        if (r.bottom > r.top) return r;
    }
    POINT pt{};
    GetCursorPos(&pt);
    return RECT{pt.x, pt.y, pt.x + 1, pt.y + 20};
}
