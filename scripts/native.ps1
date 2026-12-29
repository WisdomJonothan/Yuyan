[CmdletBinding()]
param([string]$Toolchain = $env:LLVM_MINGW, [switch]$TestTools)
$ErrorActionPreference = "Stop"
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    New-Item -Type Directory -Path "out" -Force | Out-Null
    if (!$Toolchain) { $Toolchain = ".cache\llvm-mingw-20261215-ucrt-x86_64" }
    $common = @("-std=c++17", "-O2", "-DUNICODE", "-D_UNICODE", "-D_WIN32_WINNT=0x0A00",
        "-Wall", "-Wextra", "-Werror", "-fno-exceptions", "-fno-rtti", "-static", "-s", "-Wl,--no-insert-timestamp")
    $libs = @("-lole32", "-loleaut32", "-luuid", "-luser32", "-ladvapi32")
    $x64 = Join-Path $Toolchain "bin\x86_64-w64-mingw32-clang++.exe"
    $x86 = Join-Path $Toolchain "bin\i686-w64-mingw32-clang++.exe"
    foreach ($arch in @("x64","x86")) {
        $compiler = if ($arch -eq "x64") { $x64 } else { $x86 }
        $name = if ($arch -eq "x64") { "Yuyan" } else { "Yuyan32" }
        & $compiler @common -shared native/service.cpp native/exports.def "-Wl,--kill-at" @libs -o "out/$name.dll"
        if ($LASTEXITCODE) { throw "$arch text service build failed" }
        if ($TestTools) {
            & $compiler @common tests/host-path.cpp @libs -o "out/HostPath-$arch.exe"
            if ($LASTEXITCODE) { throw "$arch host path test build failed" }
            & ".\out\HostPath-$arch.exe"
            if ($LASTEXITCODE) { throw "$arch host path checks failed" }
            New-Item -Type Directory -Force -Path out\local | Out-Null
            & $compiler @common -DYUYAN_QA -shared native/service.cpp native/exports.def "-Wl,--kill-at" @libs -o "out/local/$name.dll"
            if ($LASTEXITCODE) { throw "$arch local test adapter build failed" }
            & $compiler @common -municode tests/windows.cpp @libs -limm32 -o "out/Test-$arch.exe"
            if ($LASTEXITCODE) { throw "$arch harness build failed" }
        }
    }
    & $x64 @common -municode native/profile.cpp @libs -o out/Profile.exe
    if ($LASTEXITCODE) { throw "Profile build failed" }
} finally { Pop-Location }
