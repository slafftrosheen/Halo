# Run from repository root with Windows PowerShell 5.1 and an English system voice.
# Requires the matching debug and androidTest APKs. Install the debug APK on the AVD first.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial,
    [string]$Adb = '.local-android/sdk/platform-tools/adb.exe',
    [string]$FixtureDirectory = '.local-android/voice-fixture'
)
$ErrorActionPreference = 'Stop'
$adbExe = (Resolve-Path -LiteralPath $Adb).Path
$pkg = 'com.aistudio.braintool.xkqzps'
function Invoke-HaloFixtureDevice {
    $out = & $adbExe -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw 'Emulator command failed' }
    $out
}
if ((Invoke-HaloFixtureDevice shell getprop ro.kernel.qemu).Trim() -ne '1') { throw 'Emulator required' }
$fixture = (Resolve-Path -LiteralPath $FixtureDirectory).Path
$testApk = Get-Item -LiteralPath 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
$catalog = Get-Content 'providers/sherpa-stt/src/main/java/com/halo/providers/sherpa/stt/SherpaSpeechModelCatalog.kt' -Raw
$files = [regex]::Matches($catalog, 'FileSpec\("(tiny-[^"]+)", \d+L, (\d+)L, "([a-f0-9]{64})"')
if ($files.Count -ne 3) { throw 'Whisper Tiny catalog not found' }
$names = foreach ($entry in $files) {
    $name = $entry.Groups[1].Value
    $path = Join-Path $fixture $name
    if ((Get-FileHash -LiteralPath $path).Hash -ne $entry.Groups[3].Value) { throw "Invalid fixture $name" }
    $name
}
Add-Type -AssemblyName System.Speech
$voice = New-Object System.Speech.Synthesis.SpeechSynthesizer
$memory = New-Object System.IO.MemoryStream
try {
    $voice.SelectVoiceByHints([System.Speech.Synthesis.VoiceGender]::NotSet,
        [System.Speech.Synthesis.VoiceAge]::NotSet, 0, [Globalization.CultureInfo]::GetCultureInfo('en-US'))
    $format = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(16000,
        [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
    $voice.SetOutputToAudioStream($memory, $format)
    $voice.Speak('Open the calculator and show me the time.')
    $voice.SetOutputToNull()
    [IO.File]::WriteAllBytes((Join-Path $fixture 'fixture.pcm'), $memory.ToArray())
} finally {
    $voice.Dispose()
    $memory.Dispose()
}
Invoke-HaloFixtureDevice install --no-streaming -r $testApk.FullName
$runner = Invoke-HaloFixtureDevice shell pm list instrumentation | Where-Object { $_ -like "*target=$pkg)*" } |
    Select-Object -First 1
if (!$runner) { throw 'Missing test runner' }
$instrument = $runner.Split(' ')[0].Replace('instrumentation:', '')
if ($instrument -ne "$pkg.test/androidx.test.runner.AndroidJUnitRunner") { throw 'Unexpected instrumentation runner' }
Invoke-HaloFixtureDevice shell run-as $pkg mkdir -p cache/halo-voice-test
# Stage only these public model artifacts and the generated phrase in a fresh emulator temp directory.
$stage = "/data/local/tmp/halo-voice-test-" + [guid]::NewGuid().ToString('N')
Invoke-HaloFixtureDevice shell mkdir $stage
try {
    foreach ($name in ($names + 'fixture.pcm')) {
        if ($name -notmatch '^[a-z0-9.-]+$') { throw 'Unexpected file name' }
        $file = Join-Path $fixture $name
        Invoke-HaloFixtureDevice push $file "$stage/$name"
        Invoke-HaloFixtureDevice shell "cat $stage/$name | run-as $pkg tee cache/halo-voice-test/$name >/dev/null"
        $remote = (Invoke-HaloFixtureDevice shell run-as $pkg sha256sum "cache/halo-voice-test/$name").Split(' ')[0]
        if ($remote -ne (Get-FileHash -LiteralPath $file).Hash) { throw "Staged file differs $name" }
    }
} finally {
    foreach ($name in ($names + 'fixture.pcm')) { Invoke-HaloFixtureDevice shell rm -f "$stage/$name" }
    Invoke-HaloFixtureDevice shell rmdir $stage
}
$result = Invoke-HaloFixtureDevice shell am instrument -w -e haloSpeechFixture tiny -e class com.halo.app.audio.EmulatorSpeechFixtureTest $instrument
$result
if (($result -join " ") -notmatch 'OK \(1 test\)') { throw 'Whisper Tiny recognition failed' }
