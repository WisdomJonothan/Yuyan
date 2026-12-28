$ErrorActionPreference="Stop"
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & "$PSScriptRoot\compile.ps1" -Name Preview.exe -Entry Yuyan.Preview -Console -Extra tests\Preview.cs
    & .\out\Preview.exe
    if($LASTEXITCODE){throw "Preview failed."}
} finally {Pop-Location}
