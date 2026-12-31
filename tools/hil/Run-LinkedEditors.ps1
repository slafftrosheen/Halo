<#
Verify the debug APK on a named phone. -Install replaces a changed APK in place.
-CheckEditors additionally checks the test APK and runs only the isolated linked-editor case.
-SavedAppSha256 selects the saved release copy. With -CheckEditors, also supply -SavedTestSha256.
-PackagesOnly checks local files without using ADB. With -CheckEditors it includes the test APK.
Building and installation are separate. No phone or compiler data is cleared.
#>
[CmdletBinding()]
param(
    [string]$Serial = $env:HALO_HIL_SERIAL,
    [string]$Sdk,
    [switch]$Install,
    [switch]$PackagesOnly,
    [switch]$CheckEditors,
    [ValidatePattern('^[0-9a-fA-F]{64}$')][string]$SavedAppSha256,
    [ValidatePattern('^[0-9a-fA-F]{64}$')][string]$SavedTestSha256
)
$ErrorActionPreference = 'Stop'
if ($PackagesOnly -and $Install) { throw 'Choose package verification or installation.' }
if (!$PackagesOnly -and !$Serial) { throw 'Specify a physical phone with -Serial or HALO_HIL_SERIAL.' }
if ($SavedTestSha256 -and (!$SavedAppSha256 -or !$CheckEditors)) {
    throw 'The saved test digest requires both the saved app digest and -CheckEditors.'
}
if ($SavedAppSha256 -and $CheckEditors -and !$SavedTestSha256) {
    throw 'Supply the matching saved test digest. Do not mix build outputs and saved packages.'
}
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
if (!$Sdk) { $Sdk = Join-Path $root '.local-android/sdk' }
$tools = Get-ChildItem -LiteralPath (Join-Path $Sdk 'build-tools') -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' -and
        (Test-Path -LiteralPath (Join-Path $_.FullName 'apksigner.bat')) -and
        (Test-Path -LiteralPath (Join-Path $_.FullName 'aapt.exe')) } |
    Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
if (!$tools) { throw 'Android build tools with aapt and apksigner are required.' }
$signer = Join-Path $tools.FullName 'apksigner.bat'
$aapt = Join-Path $tools.FullName 'aapt.exe'
$package = 'com.aistudio.braintool.xkqzps'
$runner = "$package.test/androidx.test.runner.AndroidJUnitRunner"
$paths = [ordered]@{ $package = 'app/build/outputs/apk/debug/app-debug.apk' }
if ($CheckEditors) { $paths["$package.test"] = 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk' }
if ($SavedAppSha256) {
    $paths[$package] = 'releases/halo-beta-phone.apk'
    if ($CheckEditors) { $paths["$package.test"] = '.local-android/halo-project-tests.apk' }
}

function Get-HaloInstalledDigest([string]$Id) {
    $location = & $adb -s $Serial shell pm path $Id |
        Where-Object { $_ -match '^package:.+/base\.apk\s*$' } | Select-Object -First 1
    if (!$location) { return $null }
    $base = $location.Substring(8).Trim()
    if ($base -notmatch '^/[A-Za-z0-9._~+/=-]+/base\.apk$') { throw "Unexpected location for $Id" }
    $sum = (& $adb -s $Serial shell sha256sum $base | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or $sum -notmatch '^([0-9a-f]{64})\s') { throw "Cannot verify the installed $Id" }
    return $matches[1].ToUpperInvariant()
}

# Check the complete requested set before changing the first package.
$certificate = $null
$hashes = @{}
foreach ($id in $paths.Keys) {
    $file = (Resolve-Path -LiteralPath (Join-Path $root $paths[$id])).Path
    $hashes[$id] = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash
    if ($SavedAppSha256) {
        $expected = if ($id -eq $package) { $SavedAppSha256 } else { $SavedTestSha256 }
        if ($hashes[$id] -ne $expected) { throw "Saved package changed for $id. Review the current APKs." }
    }
    $cert = & $signer verify --verbose --print-certs $file
    if ($LASTEXITCODE -ne 0 -or !($cert -contains 'Number of signers: 1') -or
        !($cert -match '^Verified using v2 scheme .*: true$')) { throw "Invalid signature for $id" }
    # Build Tools 36 uses 'Signer #1' and 37 uses 'V2 Signer'. Compare the certificate itself.
    $digests = @($cert | ForEach-Object {
        if ($_ -match '^(?:Signer #1 |V2 Signer: )certificate SHA-256 digest: ([0-9a-f]{64})$') { $matches[1] }
    } | Select-Object -Unique)
    if ($digests.Count -ne 1 -or ($certificate -and $digests[0] -ne $certificate)) { throw 'Check APK signers.' }
    $certificate = $digests[0]
    $manifest = & $aapt dump badging $file
    if ($LASTEXITCODE -ne 0 -or !($manifest | Where-Object { $_.StartsWith("package: name='$id'") })) {
        throw "Unexpected package in $file"
    }
}

if ($PackagesOnly) {
    foreach ($id in $paths.Keys) { Write-Host "Verified file $id $($hashes[$id])" }
    Write-Host "Signing certificate SHA-256 $certificate"
    return
}

$adb = (Resolve-Path -LiteralPath (Join-Path $Sdk 'platform-tools/adb.exe')).Path
. (Join-Path $PSScriptRoot 'Assert-HaloPhone.ps1')
foreach ($id in $paths.Keys) {
    Assert-HaloPhone -Adb $adb -Serial $Serial
    if ((Get-HaloInstalledDigest $id) -ne $hashes[$id]) {
        if (!$Install) { throw "Installed $id differs. Review the build and use -Install to update." }
        $file = Join-Path $root $paths[$id]
        if ((Get-FileHash -LiteralPath $file).Hash -ne $hashes[$id]) { throw 'APK changed during verification.' }
        Write-Host "Updating $id. Confirm on the phone if prompted."
        & $adb -s $Serial install -r -t --no-streaming $file
        if ($LASTEXITCODE -ne 0 -or (Get-HaloInstalledDigest $id) -ne $hashes[$id]) {
            throw "Could not verify the update of $id. No uninstall was attempted."
        }
    }
    Write-Host "Verified $id $($hashes[$id])"
}

if ($CheckEditors) {
    Assert-HaloPhone -Adb $adb -Serial $Serial
    $registered = & $adb -s $Serial shell pm list instrumentation $package
    if ($LASTEXITCODE -ne 0 -or !($registered -contains "instrumentation:$runner (target=$package)")) {
        throw 'The expected instrumentation runner is unavailable.'
    }
    $result = & $adb -s $Serial shell am instrument -w -e class com.halo.app.notebook.LinkedEditorsDeviceTest $runner
    if ($LASTEXITCODE -ne 0 -or !($result -match '^\s*OK \(1 test\)\s*$') -or
        ($result -match '(FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed)')) {
        $result | Select-Object -Last 25 | Write-Output
        throw 'Editor verification did not finish successfully.'
    }
    Write-Host 'LinkedEditorsDeviceTest passed on the selected phone.'
}
