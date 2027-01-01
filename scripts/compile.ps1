[CmdletBinding()]
param(
    [string]$Output = "out",
    [string]$Entry = "Yuyan.Program",
    [string]$Name = "Yuyan.exe",
    [switch]$Console,
    [switch]$Setup,
    [switch]$TestPipe,
    [switch]$PracticeOnly,
    [string[]]$Extra = @()
)
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
    $sdk = (& dotnet --list-sdks | Where-Object { $_ -match '^\d+\.\d+\.\d+' } | Select-Object -Last 1)
    if ($sdk -notmatch '^(\d+\.\d+\.\d+[^\s]*)\s+\[(.+)\]') { throw "Install the .NET 8+ SDK first." }
    $compiler = Join-Path $Matches[2] "$($Matches[1])\Roslyn\bincore\csc.dll"
    $fx = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319"
    $refs = @("mscorlib", "System", "System.Core", "System.Drawing", "System.Windows.Forms",
        "System.Web.Extensions", "System.Net.Http", "System.Xml", "System.Security", "System.IO.Compression") |
        ForEach-Object { "/reference:$fx\$_.dll" }
    New-Item -Type Directory -Path $Output -Force | Out-Null
    $target = if ($Console) {"exe"} else {"winexe"}
    $files = @(Get-ChildItem src -Filter *.cs | ForEach-Object { $_.FullName }) + $Extra
    $options = @()
    if (!$Setup) {
        if (!(Test-Path -LiteralPath "out\data\readings.tsv")) {
            throw "Missing out\data\readings.tsv. Rebuild the Windows data using scripts/data.py."
        }
        $options += "/resource:out\data\readings.tsv,Yuyan.Readings.tsv"
        $options += "/resource:data\initials.tsv,Yuyan.Initials.tsv"
        $options += "/resource:data\idioms.tsv,Yuyan.Idioms.tsv"
        if (Test-Path -LiteralPath "data\sentence.bin") {
            if ((Get-Item -LiteralPath "data\sentence.bin").Length -ne 1708816) {
                throw "Invalid Windows sentence model size."
            }
            $options += "/resource:data\sentence.bin,Yuyan.Sentence.bin"
            if (Test-Path -LiteralPath "data\association.bin") {
                if ((Get-Item -LiteralPath "data\association.bin").Length -ne 3276808) {
                    throw "Invalid Windows character association table size."
                }
                $options += "/resource:data\association.bin,Yuyan.Association.bin"
            }
        }
        $options += "/resource:data\terms.tsv,Yuyan.Terms.tsv"
        if (Test-Path -LiteralPath "assets\palace.jpg") {
            $options += "/resource:assets\palace.jpg,Yuyan.Palace.jpg"
        }
        if (Test-Path -LiteralPath "assets\mist.jpg") {
            $options += "/resource:assets\mist.jpg,Yuyan.Mist.jpg"
        }
        if (Test-Path -LiteralPath "data\chat.tsv") {
            $options += "/resource:data\chat.tsv,Yuyan.Chat.tsv"
        }
        $options += "/resource:data\pairs.bin,Yuyan.Pairs.bin"
        $options += "/resource:data\triples.bin,Yuyan.Triples.bin"
    }
    if ($PracticeOnly) {
        if($Entry -ne "Yuyan.Program" -or $Setup){throw "PracticeOnly requires the desktop app."}
        $options += "/define:YUYAN_PREVIEW"
    }
    if ($TestPipe) {
        if($Entry -ne "Yuyan.Transport") {throw "Test pipe is only for the test host."}
        $options += "/define:YUYAN_QA"
    }
    if ($Setup) {
        $files = @("setup\Setup.cs","src\Style.cs","out\Build.cs") + $Extra
        $options += "/resource:out\payload.zip,app.zip"
    }
    if (Test-Path "assets\yuyan.ico") { $options += "/win32icon:assets\yuyan.ico" }
    if (Test-Path "src\app.manifest") { $options += "/win32manifest:src\app.manifest" }
    & dotnet $compiler /nologo /noconfig /nostdlib+ /platform:x64 /langversion:12 /utf8output /codepage:65001 /deterministic+ /optimize+ /warnaserror+ "/target:$target" "/main:$Entry" "/out:$Output\$Name" @refs @options @files
    if ($LASTEXITCODE -ne 0) { throw "C# build failed." }
}
finally { Pop-Location }
