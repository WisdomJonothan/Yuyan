#requires -Version 7.2
[CmdletBinding()]
param(
    [ValidateSet("Windows","Android","All","Python")]
    [string]$Target="Windows",
    [string]$Python=$env:YUYAN_PYTHON,
    [string]$Toolchain=$env:LLVM_MINGW,
    [switch]$Release,
    [switch]$SkipData,
    [switch]$CheckOnly
)
$ErrorActionPreference="Stop"

function Find-YuyanPython {
    param([string]$Requested)
    $probe="import sys;print(sys.executable) if sys.version_info >= (3,10) else sys.exit(1)"
    $candidates=if ($Requested) { $Requested } else { 'py.exe','python.exe','python3.exe' }
    foreach ($name in $candidates) {
        $exe=Get-Command -Name $name -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        if(!$exe){continue}
        $versions=if($exe.Name -eq 'py.exe'){'-3.11','-3'}else{'default'}
        foreach($version in $versions){
            $flags=@()
            if($version -ne 'default') { $flags+=$version }
            try {
                $path=& $exe.Source @flags -c $probe 2>$null
                if($LASTEXITCODE -eq 0 -and $path -and (Test-Path -LiteralPath $path -PathType Leaf)){
                    return $path
                }
            } catch { continue }
        }
    }
    throw 'Python 3.10+ is required. Set YUYAN_PYTHON to the full path of python.exe.'
}

if(!$IsWindows){throw 'Run this build script in PowerShell 7.2+ on Windows.'}
$Python=Find-YuyanPython $Python
if($Target -eq 'Python'){return $Python}
if($Release -and $Target -eq 'Windows'){throw '-Release selects the Android signing key. Use -Target Android or All.'}
Write-Host "Python: $Python"
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    if ($Target -in 'Windows','All') {
        if(!$Toolchain){$Toolchain='.cache\llvm-mingw-20261215-ucrt-x86_64'}
        foreach($arch in 'x86_64','i686'){
            $cpp=Join-Path $Toolchain "bin\$arch-w64-mingw32-clang++.exe"
            if(!(Test-Path -LiteralPath $cpp -PathType Leaf)){throw "Missing $cpp. Set LLVM_MINGW to the extracted toolchain directory."}
        }
        if(!(Test-Path "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\System.Windows.Forms.dll")){
            throw 'Missing .NET Framework x64 desktop runtime.'
        }
        Get-Command tar.exe,dotnet.exe -CommandType Application | Out-Null
        if(!(& dotnet --list-sdks | Where-Object {$_ -match '^(\d+)\.' -and [int]$Matches[1] -ge 8})){
            throw 'Install the .NET 8 or newer SDK.'
        }
        Write-Host "Windows tools: $Toolchain"
        if(!$CheckOnly) {
            if(!$SkipData){
                & $Python scripts\data.py
                if($LASTEXITCODE){throw 'Windows data compilation failed.'}
            }
            & "$PSScriptRoot\native.ps1" -Toolchain $Toolchain -TestTools
            & "$PSScriptRoot\compile.ps1"
            & "$PSScriptRoot\test.ps1" -Fuzz
            & "$PSScriptRoot\package.ps1"
        }
    }
    if($Target -in 'Android','All'){
        & "$PSScriptRoot\android.ps1" -Python $Python -Release:$Release -SkipData:$SkipData -CheckOnly:$CheckOnly
    }
} finally { Pop-Location }
