#include "../native/transport.h"
#include <cstdio>
#include <string>

// These paths need not exist. Machine integration below is read-only.
int main() {
    using namespace host_path;
    int checks=0;
#define CHECK(expr) do { ++checks; if (!(expr)) { std::printf("Failed line %d\n", __LINE__); return 1; } } while (false)
    constexpr auto root=L"C:\\Program Files\\Yuyan";
    constexpr auto installed=L"C:\\Program Files\\Yuyan\\app-12.34.56-0123456789ab";
    constexpr auto exe=L"C:\\Program Files\\Yuyan\\app-12.34.56-0123456789ab\\Yuyan.exe";
    constexpr auto old=L"C:\\Program Files\\Yuyan\\app-0.1.0-1234ABCDEF98\\Yuyan.dll";
    constexpr auto old32=L"C:\\Program Files\\Yuyan\\app-0.1.0-1234ABCDEF98\\Yuyan32.dll";
    CHECK(Trusted(old,L"C:\\Program Files\\Yuyan\\app-0.1.0-1234ABCDEF98\\Yuyan.exe"));
    CHECK(Trusted(L"C:\\QA\\Yuyan32.dll",L"c:\\QA\\Yuyan.exe"));
    CHECK(!Trusted(L"C:\\QA\\other.dll",L"C:\\QA\\Yuyan.exe"));
    CHECK(!Trusted(L"C:\\QA\\Yuyan.dll",L"C:\\QA\\Other.exe"));
    CHECK(Upgrade(old,exe,root,installed));
    CHECK(Upgrade(old32,exe,root,installed));
    CHECK(!Upgrade(old,exe,root,L""));
    CHECK(!Upgrade(old,exe,root,L"C:\\Program Files\\Yuyan\\app-12.34.56-abcdef654321"));
    CHECK(!Upgrade(old,L"C:\\Portable\\Yuyan.exe",root,installed));
    CHECK(!Upgrade(old,L"C:\\Program Files\\Yuyan\\app-12.34.56-0123456789ab\\other.exe",root,installed));
    CHECK(!Upgrade(old,L"C:\\Program Files\\Yuyan\\app-12.34.56-0123456789ab\\Yuyan.exe.bak",root,installed));
    CHECK(!Upgrade(old,L"C:\\Program Files\\Yuyan\\app-12.34.56-0123456789ab\\sub\\Yuyan.exe",root,installed));
    CHECK(!Upgrade(L"C:\\Portable\\Yuyan\\app-0.1.0-1234abcdef98\\Yuyan.dll",exe,root,installed));
    CHECK(!Upgrade(L"C:\\Program Files\\Yuyan2\\app-0.1.0-1234abcdef98\\Yuyan.dll",exe,root,installed));
    CHECK(!Upgrade(L"C:\\Program Files (x86)\\Yuyan\\app-0.1.0-1234abcdef98\\Yuyan32.dll",exe,root,installed));
    CHECK(!Upgrade(old,L"C:\\Users\\app-0.1.1-012345abcdef\\Yuyan.exe",root,L"C:\\Users\\app-0.1.1-012345abcdef"));
    const WCHAR* invalid[]={L"app-1.2-0123456789ab",L"app-1.2.3.4-0123456789ab",L"app-1..3-0123456789ab",
        L"app-1.2.3-0123456789a",L"app-1.2.3-0123456789abc",L"app-1.2.3-0123456789ag",
        L"app-a.2.3-0123456789ab",L"sub\\app-1.2.3-0123456789ab",L"..\\app-1.2.3-0123456789ab",
        L"app-1.2.3-0123456789ab\\",L"app-1.2.3-0123456789ab ",L"app-1.2.3-0123456789ab:extra"};
    for (auto part: invalid) {
        std::wstring dir=std::wstring(root)+L"\\"+part;
        CHECK(!Upgrade((dir+L"\\Yuyan.dll").c_str(),exe,root,installed));
        CHECK(!Upgrade(old,(dir+L"\\Yuyan.exe").c_str(),root,dir.c_str()));
    }
    WCHAR current[1024], programFiles[1024];
    if (MachineString(L"SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\Yuyan",L"InstallLocation",current)) {
        CHECK(MachineString(L"SOFTWARE\\Microsoft\\Windows\\CurrentVersion",L"ProgramFilesDir",programFiles));
        std::wstring previous=std::wstring(programFiles)+L"\\Yuyan\\app-0.0.0-000000000000\\";
        std::wstring server=std::wstring(current)+L"\\Yuyan.exe";
        CHECK(Trusted((previous+L"Yuyan.dll").c_str(),server.c_str()));
        CHECK(Trusted((previous+L"Yuyan32.dll").c_str(),server.c_str()));
        CHECK(!Trusted((previous+L"unrelated.dll").c_str(),server.c_str()));
        CHECK(!Trusted(L"C:\\Portable\\app-0.1.0-1234abcdef98\\Yuyan.dll",server.c_str()));
        std::puts("Machine installation verified.");
    }
    std::printf("Host path checks passed: %d\n",checks);
}
