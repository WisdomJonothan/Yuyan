#requires -Version 7.2
[CmdletBinding()]
param([switch]$Release,[switch]$SkipData,[switch]$CheckOnly,[switch]$Preview,[switch]$Voice,[string]$Python=$env:YUYAN_PYTHON)
$ErrorActionPreference="Stop"
if($Preview -and $Release){throw "Preview is a separate debug app. Do not sign it for production."}
$Python=& "$PSScriptRoot\build.ps1" -Target Python -Python $Python
$stage=$null
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    if(!$env:JAVA_HOME){throw "Set JAVA_HOME to your JDK 17 installation."}
    $kit=$env:ANDROID_BUILD_TOOLS
    $android=$env:ANDROID_JAR
    if(!$env:ANDROID_HOME -and (!$kit -or !$android)){throw "Set ANDROID_HOME, or both ANDROID_BUILD_TOOLS and ANDROID_JAR."}
    if(!$kit){$kit=Join-Path $env:ANDROID_HOME 'build-tools\36.0.0'}
    if(!$android){$android=Join-Path $env:ANDROID_HOME 'platforms\android-36\android.jar'}
    $javac=Join-Path $env:JAVA_HOME 'bin\javac.exe'
    $java=Join-Path $env:JAVA_HOME 'bin\java.exe'
    $jar=Join-Path $env:JAVA_HOME 'bin\jar.exe'
    $keytool=Join-Path $env:JAVA_HOME 'bin\keytool.exe'
    foreach($path in @($javac,$java,$jar,$keytool,$android,"$kit\lib\d8.jar","$kit\lib\apksigner.jar","$kit\aapt2.exe","$kit\zipalign.exe")){
        if(!(Test-Path -LiteralPath $path -PathType Leaf)){throw "Android build file missing: $path"}
    }
    if($Release -and (!$env:YUYAN_KEYSTORE -or !$env:YUYAN_STORE_PASS -or !(Test-Path -LiteralPath $env:YUYAN_KEYSTORE -PathType Leaf))){
        throw "Set YUYAN_KEYSTORE and YUYAN_STORE_PASS for release signing."
    }
    Write-Host "Android tools: $kit"
    if($CheckOnly){return}
    function Assert-AndroidExit([string]$step) { if($LASTEXITCODE){throw "$step failed ($LASTEXITCODE)"} }
    if(!$SkipData){
        & $Python scripts\apk.py --prepare-data
        Assert-AndroidExit "Dictionary"
        & $Python scripts\mobile.py
        Assert-AndroidExit "Mobile lexicon"
    }
    $root=New-Item -ItemType Directory -Force -Path out
    if($root.Attributes -band [IO.FileAttributes]::ReparsePoint){throw "out must be a regular directory."}
    $build=Join-Path $root.FullName ("android-"+[guid]::NewGuid().ToString('N'))
    $stage=New-Item -ItemType Directory -Path $build
    New-Item -ItemType Directory -Force -Path "$build\classes","$build\dex","$build\tests","artifacts" | Out-Null
    $src=Get-ChildItem -File -Path mobile\android\src -Recurse -Filter '*.java' | ForEach-Object {$_.FullName}
    $jars=@()
    if($Voice){
        & $Python scripts\android-voice.py prepare $build
        Assert-AndroidExit "Voice dependencies"
        $src+=@(Get-ChildItem -File mobile\android\voice -Filter '*.java'|ForEach-Object {$_.FullName})
        $jars=@("$build\vosk.jar","$build\jna.jar")
    }
    $classpath=(@($android)+$jars) -join ';'
    & $javac "-J-Duser.language=en" -encoding UTF-8 --release 8 -cp $classpath -d "$build\classes" @src
    Assert-AndroidExit "Java compilation"
    & $javac --release 8 -encoding UTF-8 -cp "$build\classes" -d "$build\tests" mobile\tests\TestDecoder.java mobile\tests\TestIdioms.java mobile\tests\TestVoiceText.java
    Assert-AndroidExit "Test compilation"
    & $java "-Dfile.encoding=UTF-8" -cp "$build\classes;$build\tests" TestDecoder out\mobile out\data\joins.bin
    Assert-AndroidExit "Keyboard test"
    & $java "-Dfile.encoding=UTF-8" -cp "$build\classes;$build\tests" io.github.wisdomjonothan.yuyan.TestIdioms data\idioms.tsv
    Assert-AndroidExit "Idiom hints"
    & $java "-Dfile.encoding=UTF-8" -cp "$build\classes;$build\tests" io.github.wisdomjonothan.yuyan.TestVoiceText out\data\readings.tsv
    Assert-AndroidExit "Speech editing"
    & $jar cf "$build\classes.jar" -C "$build\classes" .
    Assert-AndroidExit "Jar"
    & $java -Xmx512m -cp "$kit\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib $android --output "$build\dex" "$build\classes.jar" @jars
    Assert-AndroidExit "D8"
    & "$kit\aapt2.exe" compile --dir mobile\android\res -o "$build\res.zip"
    Assert-AndroidExit "Resource compilation"
    $manifest="mobile\android\AndroidManifest.xml"
    $linkOptions=@()
    if($Voice){
        $xml=Get-Content -Raw -Encoding utf8 -LiteralPath $manifest
        $xml=$xml.Replace('<application ', '<uses-permission android:name="android.permission.RECORD_AUDIO"/><uses-feature android:name="android.hardware.microphone" android:required="false"/><application android:extractNativeLibs="true" ')
        $xml=$xml.Replace('</application>','<activity android:name=".VoiceAccess" android:exported="false" android:excludeFromRecents="true" android:theme="@android:style/Theme.Material.Light.Dialog.NoActionBar"/></application>')
        $manifest="$build\AndroidManifest.xml"
        Set-Content -LiteralPath $manifest -Value $xml -Encoding utf8
    }
    if($Preview){
        # AAPT2 expands the original activity and service names before renaming.
        $xml=(Get-Content -Raw -Encoding utf8 -LiteralPath $manifest).Replace('@string/app_name','语燕试用版')
        $manifest="$build\AndroidManifest.xml"
        Set-Content -LiteralPath $manifest -Value $xml -Encoding utf8
        $linkOptions=@("--rename-manifest-package","io.github.wisdomjonothan.yuyan.preview")
    }
    & "$kit\aapt2.exe" link -o "$build\base.apk" -I $android --manifest $manifest @linkOptions "$build\res.zip"
    Assert-AndroidExit "Android manifest"
    & $Python scripts\apk.py $build
    Assert-AndroidExit "APK packaging"
    if($Voice){
        & $Python scripts\android-voice.py attach $build
        Assert-AndroidExit "Voice packaging"
    }
    & "$kit\zipalign.exe" -f -P 16 4 "$build\base.apk" "$build\aligned.apk"
    Assert-AndroidExit "Zipalign"
    # The aligned APK is the only input to the signing stage.
    Remove-Item -LiteralPath "$build\base.apk"
    $store=$env:YUYAN_KEYSTORE
    $aliasName="yuyan"
    $releaseName="Yuyan-0.1.15-Android.apk"
    $passArg="env:YUYAN_STORE_PASS"
    if(!$Release){
        New-Item -ItemType Directory -Force -Path .cache | Out-Null
        $store=if($Preview){".cache\preview.p12"}else{".cache\debug.p12"}
        $passArg="pass:android"
        $releaseName="Yuyan-0.1.15-Android-debug.apk"
        if($Preview){$releaseName="Yuyan-Android-Preview.apk"}
        if(!(Test-Path -LiteralPath $store)){
            & $keytool -genkeypair -storetype PKCS12 -keystore $store -storepass android -keypass android -alias $aliasName -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Android Debug, O=Android, C=US"
            Assert-AndroidExit "Debug signing identity"
        }
    }
    if($Voice){$releaseName=$releaseName.Replace("-Android","-Android-Voice")}
    $apk=Join-Path $build $releaseName
    & $java -jar "$kit\lib\apksigner.jar" sign --ks $store --ks-key-alias $aliasName --ks-pass $passArg --v4-signing-enabled false --out $apk "$build\aligned.apk"
    Assert-AndroidExit "Signing"
    Remove-Item -LiteralPath "$build\aligned.apk"
    & $java -jar "$kit\lib\apksigner.jar" verify --verbose --print-certs $apk
    Assert-AndroidExit "APK signature"
    & "$kit\zipalign.exe" -c -P 16 4 $apk
    Assert-AndroidExit "APK alignment"
    if($Voice){
        & $javac --release 8 -encoding UTF-8 -cp "$build\classes" -d "$build\tests" mobile\tests\TestVoicePack.java
        Assert-AndroidExit "Model test compilation"
        & $java "-Djava.io.tmpdir=$build" "-Dfile.encoding=UTF-8" -cp "$build\classes;$build\tests" io.github.wisdomjonothan.yuyan.TestVoicePack $apk
        Assert-AndroidExit "Packaged speech assets"
    }
    & "$kit\aapt2.exe" dump permissions $apk
    Assert-AndroidExit "APK permissions"
    Move-Item -LiteralPath $apk -Destination "artifacts\$releaseName" -Force
    Get-FileHash "artifacts\$releaseName" -Algorithm SHA256 | ForEach-Object { "$($_.Hash.ToLowerInvariant())  $releaseName" }
} finally {
    try {
        # Clean only this run's newly created directory. Leave previous builds,
        # signing keys, shared word indexes and all deliverables alone.
        if($stage -and (Test-Path -LiteralPath $stage.FullName -PathType Container)){
            $dir=Get-Item -LiteralPath $stage.FullName -Force
            $parent=Get-Item -LiteralPath (Join-Path $PWD.Path 'out') -Force
            if($dir.FullName -eq $build -and $dir.Parent.FullName -eq $parent.FullName -and
               $dir.Name -match '^android-[0-9a-f]{32}$' -and
               !(($dir.Attributes -bor $parent.Attributes) -band [IO.FileAttributes]::ReparsePoint)){
                Remove-Item -LiteralPath $dir.FullName -Recurse -Force -ErrorAction Continue
            }
        }
    } finally { Pop-Location }
}
