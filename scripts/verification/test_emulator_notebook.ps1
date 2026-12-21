# Run from the repository root on an unlocked, English, onboarded test AVD.
# Creates one sample note and reopens it after restarting the app. No account is needed.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial,
    [string]$Adb = '.local-android/sdk/platform-tools/adb.exe'
)
$ErrorActionPreference = 'Stop'
$adbExe = (Resolve-Path -LiteralPath $Adb).Path
$pkg = 'com.aistudio.braintool.xkqzps'
function Invoke-NotebookEmulator {
    $out = & $adbExe -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw 'Emulator command failed' }
    $out
}
if ((Invoke-NotebookEmulator shell getprop ro.kernel.qemu).Trim() -ne '1') { throw 'Emulator required' }
$component = (Invoke-NotebookEmulator shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $pkg | Select-Object -Last 1).Trim()
if (!$component.StartsWith("$pkg/")) { throw 'Install the Halo debug APK first' }
$code = [guid]::NewGuid().ToString('N').Substring(0, 6)
$dump = "/data/local/tmp/halo-notebook-$code.xml"

function Open-NotebookLibrary {
    Invoke-NotebookEmulator shell am start -W -S -n $component --es com.halo.app.extra.SCREEN notebook | Out-Null
    Start-Sleep -Seconds 5
}
function Read-NotebookScreen {
    $result = Invoke-NotebookEmulator shell uiautomator dump $dump 2>$null
    if ($result -match 'dumped to:') {
        [xml]$doc = (Invoke-NotebookEmulator shell cat $dump) -join ''
        $doc.SelectNodes("//node[@package='$pkg']")
    }
}
function Select-NotebookAction([string]$Label) {
    for ($i = 0; $i -lt 5; $i++) {
        $node = Read-NotebookScreen | Where-Object { $_.text -eq $Label -or $_.'content-desc' -eq $Label } | Select-Object -First 1
        if ($node) {
            $b = [regex]::Matches($node.bounds, '\d+')
            $x = ([int]$b[0].Value + [int]$b[2].Value) -shr 1
            $y = ([int]$b[1].Value + [int]$b[3].Value) -shr 1
            Invoke-NotebookEmulator shell input tap $x $y
            Start-Sleep -Milliseconds 1200
            return
        }
        Start-Sleep -Seconds 1
    }
    throw "Can't find $Label on the current screen"
}
try {
    Open-NotebookLibrary
    Select-NotebookAction 'New note'
    Select-NotebookAction 'Numbered list'
    # Keep text and Enter adjacent. Waiting for the UI to settle hides stale field callbacks.
    Invoke-NotebookEmulator shell input text 'Plan%sthe%slayout'
    Invoke-NotebookEmulator shell input keyevent KEYCODE_ENTER
    Start-Sleep -Seconds 1
    Invoke-NotebookEmulator shell input text 'Review%sthe%slayers'
    Start-Sleep -Seconds 1
    Invoke-NotebookEmulator shell input keyevent KEYCODE_ENTER
    Start-Sleep -Seconds 1
    Invoke-NotebookEmulator shell input keyevent KEYCODE_ENTER
    Start-Sleep -Seconds 1
    $title = "Beta review $code"
    Invoke-NotebookEmulator shell input text ($title -replace ' ', '%s')
    Invoke-NotebookEmulator shell input keyevent KEYCODE_BACK
    Start-Sleep -Seconds 1
    $screen = Read-NotebookScreen
    if ($screen.'content-desc' -contains 'Find and replace') {
        Invoke-NotebookEmulator shell input keyevent KEYCODE_BACK
        Start-Sleep -Seconds 1
    }
    if (!((Read-NotebookScreen).text -contains $title)) { throw "New note $title missing from Library" }
    Open-NotebookLibrary
    Select-NotebookAction $title
    $rows = (Read-NotebookScreen).text
    foreach ($expected in @('1.', 'Plan the layout', '2.', 'Review the layers', $title)) {
        if ($rows -cnotcontains $expected) { throw "Expected $expected after reopening $title" }
    }
    if ($rows -contains '3.' -or $rows -contains 'List item') { throw 'Extra list item after Enter' }
    Write-Output "Passed rapid entry, list exit and restart for $title."
} finally {
    Invoke-NotebookEmulator shell rm -f $dump
}
