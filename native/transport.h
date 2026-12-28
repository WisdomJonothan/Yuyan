#pragma once
#include "shared.h"

class Handle {
    HANDLE handle_;
public:
    explicit Handle(HANDLE h) : handle_(h) {}
    ~Handle() { if (handle_ && handle_ != INVALID_HANDLE_VALUE) CloseHandle(handle_); }
    Handle(const Handle&) = delete;
    Handle& operator=(const Handle&) = delete;
    operator HANDLE() const { return handle_; }
};

inline bool TrustedHost(HANDLE pipe) {
    ULONG pid = 0;
    if (!GetNamedPipeServerProcessId(pipe, &pid)) return false;
    Handle process(OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, pid));
    if (!process) return false;
    WCHAR path[1024], dll[1024];
    DWORD length = ARRAYSIZE(path);
    if (!QueryFullProcessImageNameW(process, 0, path, &length)) return false;
    DWORD n = GetModuleFileNameW(module, dll, ARRAYSIZE(dll));
    if (!n || n >= ARRAYSIZE(dll)) return false;
    WCHAR* base = wcsrchr(dll, L'\\');
    if (!base || (_wcsicmp(base + 1, L"Yuyan.dll") != 0 && _wcsicmp(base + 1, L"Yuyan32.dll") != 0))
        return false;
    if (FAILED(StringCchCopyW(base + 1, ARRAYSIZE(dll) - (base + 1 - dll), L"Yuyan.exe"))) return false;
    return _wcsicmp(path, dll) == 0;
}

// One bounded transaction. No disk access, model execution or server startup
// is performed on the application's input thread.
class Transport {
    HANDLE pipe = INVALID_HANDLE_VALUE;
    ULONGLONG last = 0;
    bool Connect() {
    DWORD session = 0;
    if (!ProcessIdToSessionId(GetCurrentProcessId(), &session)) return false;
    WCHAR name[80];
#ifdef YUYAN_QA
    constexpr auto format=L"\\\\.\\pipe\\Yuyan.Test.1.%lu";
#else
    constexpr auto format=L"\\\\.\\pipe\\Yuyan.1.%lu";
#endif
    if (FAILED(StringCchPrintfW(name, ARRAYSIZE(name), format, session))) return false;
    auto connect = [&] {
        return CreateFileW(name, GENERIC_READ | GENERIC_WRITE, 0, nullptr, OPEN_EXISTING,
            FILE_FLAG_OVERLAPPED | SECURITY_SQOS_PRESENT | SECURITY_IDENTIFICATION, nullptr);
    };
    HANDLE raw = connect();
    if (raw == INVALID_HANDLE_VALUE && GetLastError() == ERROR_PIPE_BUSY && WaitNamedPipeW(name, 8))
        raw = connect();
    pipe=raw;
    if (raw == INVALID_HANDLE_VALUE || !TrustedHost(pipe)) return false;
    DWORD mode = PIPE_READMODE_MESSAGE;
    return !!SetNamedPipeHandleState(pipe, &mode, nullptr, nullptr);
    }

    bool Transact(const Request& req, Reply& reply) {
    Handle event(CreateEventW(nullptr, TRUE, FALSE, nullptr));
    if (!event) return false;
    OVERLAPPED ov = {};
    ov.hEvent = event;
    DWORD bytes = 0;
    if (!TransactNamedPipe(pipe, const_cast<Request*>(&req), sizeof(req), &reply, sizeof(reply), &bytes, &ov)) {
        if (GetLastError() != ERROR_IO_PENDING) return false;
        if (WaitForSingleObject(event, req.operation == Reset ? 24 : 120) != WAIT_OBJECT_0) {
            CancelIoEx(pipe, &ov);
            GetOverlappedResult(pipe, &ov, &bytes, TRUE);
            return false;
        }
    }
    if (!GetOverlappedResult(pipe, &ov, &bytes, TRUE)) return false;
    return bytes >= 12 && reply.magic == kProtocol && reply.chars <= ARRAYSIZE(reply.text)
        && bytes == 12 + reply.chars * sizeof(wchar_t);
    }
public:
    void Close() {
        if(pipe!=INVALID_HANDLE_VALUE) CloseHandle(pipe);
        pipe=INVALID_HANDLE_VALUE;
    }
    ~Transport() { Close(); }
    // Only letters inside an established, unconverted composition are
    // one-way. A commit, cancel or selection always waits on the same
    // ordered pipe, so it cannot overtake one of these writes.
    bool Append(const Request& req) {
        if(pipe==INVALID_HANDLE_VALUE || GetTickCount64()-last>1800)return false;
        Handle event(CreateEventW(nullptr,TRUE,FALSE,nullptr));
        if(!event)return false;
        OVERLAPPED ov{};
        ov.hEvent=event;
        DWORD n=0;
        if(!WriteFile(pipe,&req,sizeof(req),&n,&ov)){
            if(GetLastError()!=ERROR_IO_PENDING){Close();return false;}
            if(WaitForSingleObject(event,24)!=WAIT_OBJECT_0)CancelIoEx(pipe,&ov);
            if(!GetOverlappedResult(pipe,&ov,&n,TRUE)){Close();return false;}
        }
        if(n!=sizeof(req)){Close();return false;}
        last=GetTickCount64();
        return true;
    }
    bool Exchange(const Request& req, Reply& reply) {
        if(GetTickCount64() - last > 2500)Close();
        if(pipe==INVALID_HANDLE_VALUE && !Connect()){Close();return false;}
        bool ok=Transact(req,reply);
        last=GetTickCount64();
        if(!ok || !(reply.flags&(Composing|Context)) || req.operation==Reset)Close();
        return ok;
    }
};
