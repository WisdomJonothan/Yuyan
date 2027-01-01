[CmdletBinding()]
param(
    [string]$Qa,
    [string]$Apk="artifacts\Yuyan-0.1.14-Android-debug.apk",
    [switch]$Replay,
    [switch]$Daily,
    [switch]$Personal,
    [switch]$Chat,
    [string]$Legacy
)
# For -Replay -Legacy pass the root of a v0.1.3 checkout or source archive.
# For -Daily -Legacy, use v0.1.4. Without -Legacy, use the current source.
# For -Personal -Legacy, use v0.1.5. For -Daily on v0.1.5 pass -Apk too.
# For -Chat -Legacy use v0.1.6.
# Only its Java sources are read. Both APKs and all build outputs stay external.
if(@($Replay,$Daily,$Personal,$Chat | Where-Object {$_}).Count -gt 1){throw "Use one replay mode at a time"}
if($Legacy){
    if(!$Replay -and !$Daily -and !$Personal -and !$Chat){throw "-Legacy requires -Replay, -Daily, -Personal or -Chat"}
    $Legacy=(Resolve-Path -LiteralPath $Legacy).Path
    if(!$PSBoundParameters.ContainsKey("Apk")){
        $Apk=if($Chat){"artifacts\Yuyan-0.1.6-Android.apk"}elseif($Personal){"artifacts\Yuyan-0.1.5-Android.apk"}elseif($Daily){"artifacts\Yuyan-0.1.4-Android.apk"}else{"artifacts\Yuyan-0.1.3-Android.apk"}
    }
}
$ErrorActionPreference="Stop"
Push-Location (Split-Path $PSScriptRoot -Parent)
try{
    # Render tests save screenshots here even when the APK is external.
    New-Item -ItemType Directory -Path "artifacts" -Force | Out-Null
    if(!$Qa){$Qa="$PWD\.cache\mobile-qa"}
    $java=Join-Path $env:JAVA_HOME "bin\java.exe"
    $javac=Join-Path $env:JAVA_HOME "bin\javac.exe"
    $android=$env:ANDROID_JAR
    if(!$android){$android=Join-Path $env:ANDROID_HOME "platforms\android-36\android.jar"}
    if(!(Test-Path "$Qa\lib\robolectric-4.14.1.jar")){
        mvn -B -ntp -f mobile\tests\pom.xml org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies "-DoutputDirectory=$Qa\lib"
        if($LASTEXITCODE){throw "Dependency resolution failed"}
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    foreach($file in (Get-ChildItem "$Qa\lib" -Filter "*.aar")){
        $archive=[IO.Compression.ZipFile]::OpenRead($file.FullName)
        try {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($archive.GetEntry("classes.jar"),"$Qa\lib\$($file.BaseName).jar",$true)
        }finally{$archive.Dispose()}
    }
    $test=if($Chat){"ChatReplay"}elseif($Personal){"PersonalReplay"}elseif($Daily){"DailyReplay"}elseif($Replay){"TouchReplay"}else{"KeyboardUiTest"}
    $root=if($Legacy){Join-Path $Legacy "mobile\android\src"}else{"mobile\android\src"}
    $classes=if($Chat -and $Legacy){"$Qa\chat-old"}elseif($Chat){"$Qa\chat-current"}elseif($Personal -and $Legacy){"$Qa\personal-old"}elseif($Personal){"$Qa\personal-current"}elseif($Daily -and $Legacy){"$Qa\daily-old"}elseif($Daily){"$Qa\daily-current"}elseif($Legacy){"$Qa\replay-old"}elseif($Replay){"$Qa\replay-current"}else{"$Qa\classes"}
    New-Item -ItemType Directory -Path $classes -Force|Out-Null
    $src=@(Get-ChildItem -LiteralPath $root -Recurse -Filter '*.java' | ForEach-Object {$_.FullName})
    if($Personal -or $Chat){$src+="mobile\tests\DailyReplay.java"}
    if($Daily -or $Replay -or $Personal -or $Chat){$src+="mobile\tests\ReplayKeyboard.java"}
    & $javac "-J-Duser.language=en" --release 11 -encoding UTF-8 -cp "$android;$Qa\lib\*" -d $classes @src "mobile\tests\$test.java"
    if($LASTEXITCODE){throw "UI test compilation failed"}
    $props=@("-Drobolectric.dependency.repo.url=https://repo.maven.apache.org/maven2","-Duser.language=en","-Dfile.encoding=UTF-8","-Dapk=$Apk")
    if($Legacy){$props+="-Dlegacy=true"}
    if(Test-Path "$Qa\android-all-instrumented-9-robolectric-4913185-2-i7.jar"){
        $props+="-Drobolectric.dependency.dir=$Qa"
    }
    & $java -Xmx640m "--add-opens=java.base/java.io=ALL-UNNAMED" @props -cp "$classes;$Qa\lib\*;$android" org.junit.runner.JUnitCore "io.github.wisdomjonothan.yuyan.$test"
    if($LASTEXITCODE){throw "Android UI tests failed"}
} finally { Pop-Location }
