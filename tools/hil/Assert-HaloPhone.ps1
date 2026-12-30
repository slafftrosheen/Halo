# Shared by the phone inventory and the editor installer. No device settings are changed.
function Assert-HaloPhone {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$Adb,
        [Parameter(Mandatory)][ValidatePattern('^[A-Za-z0-9._:-]+$')][string]$Serial
    )
    if ($Serial -like 'emulator-*') { throw 'Select a physical Android device.' }
    $state = (& $Adb -s $Serial get-state | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or $state -ne 'device') { throw 'Connect and authorize the selected phone.' }
    foreach ($key in 'ro.kernel.qemu', 'ro.boot.qemu') {
        $flag = (& $Adb -s $Serial shell getprop $key | Out-String).Trim()
        if ($LASTEXITCODE -ne 0 -or $flag -notin @('', '0', 'false')) { throw 'Physical Android hardware is required.' }
    }
    $hardware = (& $Adb -s $Serial shell getprop ro.hardware | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or !$hardware -or $hardware -match '^(ranchu|goldfish|cuttlefish|vbox86|qemu|vsoc)') {
        throw 'Physical Android hardware could not be verified.'
    }
}
