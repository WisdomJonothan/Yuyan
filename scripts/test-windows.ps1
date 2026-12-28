[CmdletBinding()]
param([ValidateSet("local","yuyan","microsoft","wetype")][string]$Mode="local",
    [ValidateRange(0,300)][int]$Delay=45,[switch]$Benchmark,[string]$Cases="tests\typing.tsv",[switch]$Preview)
$ErrorActionPreference="Stop"
Push-Location (Split-Path $PSScriptRoot -Parent)
$hostProcess=$null
try {
    $archs=@("x64")
    $folder="out"
    if($Mode -eq "local") {
        $archs=@("x64","x86")
        $folder="out\local"
        & "$PSScriptRoot\compile.ps1" -Name Yuyan.exe -TestPipe -Console -Entry Yuyan.Transport -Output $folder -Extra tests\Transport.cs
        foreach ($name in @("rime.dll","Test-x64.exe","Test-x86.exe","data")) {
            Copy-Item -LiteralPath "out\$name" -Destination $folder -Recurse -Force
        }
        $option=if($Preview){'--preview'}else{'--headless'}
        $hostProcess=Start-Process -FilePath "$PWD\$folder\Yuyan.exe" -ArgumentList $option -PassThru -WindowStyle Hidden
        Start-Sleep -Milliseconds 1350
        if ($hostProcess.HasExited){throw "Test host exited."}
    }
    $params=@("--$Mode")
    if($Benchmark){$params+=(Resolve-Path -LiteralPath $Cases).Path; $params+=$Delay}
    foreach ($arch in $archs) {
        & "$PWD\$folder\Test-$arch.exe" @params
        if($LASTEXITCODE){throw "$arch $Mode test failed. A failed activation or empty warm-up is not a score."}
    }
} finally {
    if($null -ne $hostProcess -and !$hostProcess.HasExited) { $hostProcess.Kill();$hostProcess.WaitForExit() }
    Pop-Location
}
