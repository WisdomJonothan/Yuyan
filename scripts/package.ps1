[CmdletBinding()]
param()
$ErrorActionPreference = "Stop"
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    New-Item -ItemType Directory "artifacts" -Force | Out-Null
    $version = [Diagnostics.FileVersionInfo]::GetVersionInfo((Resolve-Path 'out\Yuyan.exe')).FileVersion
    $version = $version -replace '\.0$',''
    $entries = [ordered]@{}
    foreach ($name in @("Yuyan.exe","Yuyan.dll","Yuyan32.dll","rime.dll","Profile.exe","LICENSE-librime.txt","stroke-LICENSE.txt","stroke-AUTHORS.txt",
                        "data\symbols.tsv","data\english.tsv","data\components.tsv","data\joins.bin","data\build\default.yaml",
                        "data\build\yuyan.table.bin","data\build\yuyan.reverse.bin")) {
        $entries[$name] = "out\$name"
    }
    foreach ($name in @("yuyan","yy_fuzzy","yy_natural","yy_flypy","yy_abc","yy_jiajia","yy_mspy","yy_sogou","yy_ziguang")) {
        foreach ($suffix in @("prism.bin","schema.yaml")) {
            $entries["data\build\$name.$suffix"] = "out\data\build\$name.$suffix"
        }
    }
    $entries["LICENSE.txt"]="LICENSE"
    $entries["NOTICE.txt"]="NOTICE.md"
    $entries["QuickStart.txt"]="docs\quickstart.md"
    $stream = [System.IO.File]::Open("$PWD\out\payload.zip",[System.IO.FileMode]::Create)
    try {
        $package = [System.IO.Compression.ZipArchive]::new($stream, [System.IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($p in $entries.Keys) {
                $path=(Resolve-Path -LiteralPath $entries[$p]).Path
                $e = $package.CreateEntry($p.Replace('\','/'),[System.IO.Compression.CompressionLevel]::Optimal)
                $e.LastWriteTime=[datetimeoffset]'2026-01-01T00:00:00+00:00'
                $src=[IO.File]::OpenRead($path)
                try {
                    $dest=$e.Open()
                    try {$src.CopyTo($dest)} finally {$dest.Dispose()}
                } finally {$src.Dispose()}
            }
        } finally { $package.Dispose() }
    } finally { $stream.Dispose() }
    $hash=(Get-FileHash 'out\payload.zip' -Algorithm SHA256).Hash.ToLowerInvariant().Substring(0,12)
    "namespace Yuyan; internal static class Build { internal const string Folder = ""app-$version-$hash""; }" |
        Set-Content "out\Build.cs" -Encoding ascii
    $setup="Yuyan-$version-Windows-x64-Setup.exe"
    $portable="Yuyan-$version-Windows-x64-Portable.zip"
    & "$PSScriptRoot\compile.ps1" -Setup -Name $setup -Entry Yuyan.Setup -Output artifacts
    Copy-Item -LiteralPath out\payload.zip -Destination "artifacts\$portable" -Force
    Get-FileHash "artifacts\$setup","artifacts\$portable" -Algorithm SHA256 | ForEach-Object {
        "$($_.Hash.ToLowerInvariant())  $([IO.Path]::GetFileName($_.Path))"
    } | Set-Content "artifacts\SHA256SUMS.txt" -Encoding ascii
    Get-Content "artifacts\SHA256SUMS.txt"
} finally { Pop-Location }
