[CmdletBinding()]
param([switch]$Model, [switch]$Fuzz, [switch]$External, [switch]$Replay)
$ErrorActionPreference = "Stop"
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & "$PSScriptRoot\compile.ps1" -Name Checks.exe -Entry Yuyan.Checks -Console -Extra tests\Checks.cs
    $flags = @()
    if ($Model) { $flags += "--model" }
    if ($Fuzz) { $flags += "--fuzz" }
    if ($External) { $flags += "--external" }
    if ($Replay) { $flags += "--replay" }
    & .\out\Checks.exe @flags
    if ($LASTEXITCODE) { throw "Checks failed ($LASTEXITCODE)" }
} finally { Pop-Location }
