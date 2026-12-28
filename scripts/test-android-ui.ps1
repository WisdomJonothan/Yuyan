[CmdletBinding()]
param([string]$Qa, [string]$Apk="artifacts\Yuyan-0.1.0-Android-debug.apk")
$ErrorActionPreference="Stop"
Push-Location (Split-Path $PSScriptRoot -Parent)
try{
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
    $classes="$Qa\classes"
    New-Item -ItemType Directory -Path $classes -Force|Out-Null
    $src=Get-ChildItem mobile\android\src -Recurse -Filter '*.java' | ForEach-Object {$_.FullName}
    & $javac "-J-Duser.language=en" --release 11 -encoding UTF-8 -cp "$android;$Qa\lib\*" -d $classes @src mobile\tests\KeyboardUiTest.java
    if($LASTEXITCODE){throw "UI test compilation failed"}
    $props=@("-Drobolectric.dependency.repo.url=https://repo.maven.apache.org/maven2","-Duser.language=en","-Dfile.encoding=UTF-8","-Dapk=$Apk")
    if(Test-Path "$Qa\android-all-instrumented-9-robolectric-4913185-2-i7.jar"){
        $props+="-Drobolectric.dependency.dir=$Qa"
    }
    & $java -Xmx640m "--add-opens=java.base/java.io=ALL-UNNAMED" @props -cp "$classes;$Qa\lib\*;$android" org.junit.runner.JUnitCore io.github.wisdomjonothan.yuyan.KeyboardUiTest
    if($LASTEXITCODE){throw "Android UI tests failed"}
} finally { Pop-Location }
