#include "shared.h"
#include <cstdio>

static constexpr GUID kTray = {0x25504fb4,0x7bab,0x4bc1,{0x9c,0x69,0xcf,0x81,0x89,0x0f,0x0e,0xf5}};
static constexpr DWORD kEnabled = 2;
static constexpr DWORD kInputProcessor = 1;

static bool FullPath(const WCHAR* name, WCHAR (&path)[MAX_PATH]) {
    DWORD n = GetModuleFileNameW(nullptr, path, ARRAYSIZE(path));
    if (!n || n >= ARRAYSIZE(path)) return false;
    WCHAR* base = wcsrchr(path, L'\\');
    if (!base) return false;
    ++base;
    return SUCCEEDED(StringCchCopyW(base, ARRAYSIZE(path) - (base - path), name))
        && GetFileAttributesW(path) != INVALID_FILE_ATTRIBUTES;
}

static LONG SetValue(HKEY key, const WCHAR* name, const WCHAR* value) {
    return RegSetValueExW(key, name, 0, REG_SZ, reinterpret_cast<const BYTE*>(value),
                          static_cast<DWORD>((wcslen(value)+1)*sizeof(WCHAR)));
}

static HRESULT RegisterCom(REGSAM view, const WCHAR* dll) {
    WCHAR path[MAX_PATH];
    if (!FullPath(dll, path)) return HRESULT_FROM_WIN32(ERROR_FILE_NOT_FOUND);
    HKEY key = nullptr, inproc = nullptr;
    auto status = RegCreateKeyExW(HKEY_LOCAL_MACHINE, kClassKey, 0, nullptr, 0,
                                  KEY_WRITE | view, nullptr, &key, nullptr);
    if (status == ERROR_SUCCESS) status = SetValue(key, nullptr, kDisplay);
    if (status == ERROR_SUCCESS)
        status = RegCreateKeyExW(key, L"InprocServer32", 0, nullptr, 0, KEY_WRITE | view,
                                 nullptr, &inproc, nullptr);
    if (status == ERROR_SUCCESS) status = SetValue(inproc, nullptr, path);
    if (status == ERROR_SUCCESS) status = SetValue(inproc, L"ThreadingModel", L"Apartment");
    if (inproc) RegCloseKey(inproc);
    if (key) RegCloseKey(key);
    return HRESULT_FROM_WIN32(status);
}

static HRESULT UnregisterCom(REGSAM view) {
    WCHAR subkey[256];
    StringCchPrintfW(subkey, ARRAYSIZE(subkey), L"%s\\InprocServer32", kClassKey);
    LONG s = RegDeleteKeyExW(HKEY_LOCAL_MACHINE, subkey, view, 0);
    if (s != ERROR_SUCCESS && s != ERROR_FILE_NOT_FOUND) return HRESULT_FROM_WIN32(s);
    s = RegDeleteKeyExW(HKEY_LOCAL_MACHINE, kClassKey, view, 0);
    return s == ERROR_FILE_NOT_FOUND ? S_OK : HRESULT_FROM_WIN32(s);
}

static HRESULT Layout(bool enable) {
    auto input = LoadLibraryExW(L"input.dll", nullptr, LOAD_LIBRARY_SEARCH_SYSTEM32);
    if (!input) return HRESULT_FROM_WIN32(GetLastError());
    using Apply = BOOL(WINAPI*)(LPCWSTR, DWORD);
    auto apply = reinterpret_cast<Apply>(GetProcAddress(input, "InstallLayoutOrTip"));
    // ILOT_UNINSTALL = 1. No ILOT_DEFPROFILE flag is ever used.
    BOOL ok = apply && apply(kTip, enable ? 0 : 1);
    FreeLibrary(input);
    return ok ? S_OK : E_FAIL;
}

static HRESULT Run(const WCHAR* mode) {
    ComPtr<ITfInputProcessorProfileMgr> profiles;
    ComPtr<ITfCategoryMgr> categories;
    if (!profiles.create(CLSID_TF_InputProcessorProfiles) || !categories.create(CLSID_TF_CategoryMgr))
        return E_NOINTERFACE;
    TF_INPUTPROCESSORPROFILE found{};
    if (!wcscmp(mode, L"--status")) {
        HRESULT hr = profiles->GetProfile(kInputProcessor, kLanguage, kService, kProfile, nullptr, &found);
        if (hr != S_OK) { printf("Profile absent\n"); return E_FAIL; }
        printf("Profile flags=0x%08lx enabled=%d\n", found.dwFlags, !!(found.dwFlags & kEnabled));
        return (found.dwFlags & kEnabled) ? S_OK : E_FAIL;
    }
    if (!wcscmp(mode, L"--enable") || !wcscmp(mode, L"--disable")) {
        bool enable = !wcscmp(mode, L"--enable");
        ComPtr<ITfInputProcessorProfiles> legacy;
        if (!legacy.query(profiles.get())) return E_NOINTERFACE;
        HRESULT hr = legacy->EnableLanguageProfile(kService, kLanguage, kProfile, enable);
        if (FAILED(hr)) return hr;
        return Layout(enable);
    }
    if (!wcscmp(mode, L"--register")) {
        WCHAR icon[MAX_PATH];
        if (!FullPath(L"Yuyan.exe", icon)) return HRESULT_FROM_WIN32(ERROR_FILE_NOT_FOUND);
        HRESULT hr = RegisterCom(KEY_WOW64_64KEY, L"Yuyan.dll");
        if (SUCCEEDED(hr)) hr = RegisterCom(KEY_WOW64_32KEY, L"Yuyan32.dll");
        if (SUCCEEDED(hr)) hr = categories->RegisterCategory(kService, GUID_TFCAT_TIP_KEYBOARD, kService);
        if (SUCCEEDED(hr)) hr = categories->RegisterCategory(kService, kTray, kService);
        if (SUCCEEDED(hr)) hr = profiles->RegisterProfile(kService, kLanguage, kProfile,
            kDisplay, ARRAYSIZE(kDisplay)-1, icon, static_cast<ULONG>(wcslen(icon)), 0, nullptr, 0, FALSE, 0);
        return hr;
    }
    if (!wcscmp(mode, L"--unregister")) {
        HRESULT result = S_OK;
        if (profiles->GetProfile(kInputProcessor, kLanguage, kService, kProfile, nullptr, &found) == S_OK)
            result = profiles->UnregisterProfile(kService, kLanguage, kProfile, 0);
        categories->UnregisterCategory(kService, kTray, kService);
        categories->UnregisterCategory(kService, GUID_TFCAT_TIP_KEYBOARD, kService);
        auto a = UnregisterCom(KEY_WOW64_64KEY);
        auto b = UnregisterCom(KEY_WOW64_32KEY);
        if (FAILED(a) || FAILED(b)) return E_FAIL;
        return result;
    }
    return E_INVALIDARG;
}

int wmain(int argc, wchar_t** argv) {
    if (argc != 2) return 2;
    HRESULT hr = CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
    if (FAILED(hr)) return 3;
    hr = Run(argv[1]);
    CoUninitialize();
    if (FAILED(hr)) { fprintf(stderr, "TSF HRESULT=0x%08lx\n", static_cast<unsigned long>(hr)); return 1; }
    return 0;
}
