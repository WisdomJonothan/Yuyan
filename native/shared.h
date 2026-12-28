#pragma once
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <msctf.h>
#include <inputscope.h>
#include <strsafe.h>
#include <cstdint>

// The same two IDs are used by registration, profile checks and the tests.
inline constexpr CLSID kService = {0xb1c60297,0xf82c,0x4845,{0x8a,0xa6,0xef,0x80,0x93,0x61,0xbf,0x27}};
inline constexpr GUID kProfile = {0xaa41f732,0x69a4,0x47a8,{0xbc,0xd1,0xb3,0xf5,0xad,0x55,0xf4,0x0e}};
inline constexpr LANGID kLanguage = 0x0804;
inline constexpr wchar_t kDisplay[] = L"语燕拼音";
inline constexpr wchar_t kTip[] = L"0x0804:{B1C60297-F82C-4845-8AA6-EF809361BF27}{AA41F732-69A4-47A8-BCD1-B3F5AD55F40E}";
inline constexpr wchar_t kClassKey[] = L"SOFTWARE\\Classes\\CLSID\\{B1C60297-F82C-4845-8AA6-EF809361BF27}";
inline constexpr UINT kPickMessage = WM_APP + 0x6A3;
inline constexpr DWORD kProtocol = 0x59590101;

template<class T> class ComPtr {
    T* value_ = nullptr;
public:
    ComPtr() = default;
    ComPtr(const ComPtr&) = delete;
    ComPtr& operator=(const ComPtr&) = delete;
    ~ComPtr() { reset(); }
    T** put() { reset(); return &value_; }
    T* get() const { return value_; }
    T* operator->() const { return value_; }
    explicit operator bool() const { return value_ != nullptr; }
    void reset(T* p = nullptr) {
        if (p) p->AddRef();
        T* old = value_; value_ = p;
        if (old) old->Release();
    }
    bool query(IUnknown* source) {
        return source && SUCCEEDED(source->QueryInterface(__uuidof(T), reinterpret_cast<void**>(put())));
    }
    bool create(REFCLSID clsid) {
        return SUCCEEDED(CoCreateInstance(clsid, nullptr, CLSCTX_INPROC_SERVER, __uuidof(T), reinterpret_cast<void**>(put())));
    }
};

struct Request {
    DWORD magic, pid, callback, operation, key, shifted;
    LONG x, top, bottom;
    DWORD serial;
};
struct Reply {
    DWORD magic, flags, chars;
    wchar_t text[256];
};
static_assert(sizeof(Request) == 40 && sizeof(Reply) == 524);

enum Operation : DWORD { Key = 1, Reset = 2, Pick = 3, Relocate = 4, AppendLetter = 5 };
enum ReplyFlags : DWORD { Eaten = 1, Composing = 2, Context = 4, Calculator = 8, CanAppend = 16 };

extern HINSTANCE module;
