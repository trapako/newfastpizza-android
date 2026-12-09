$ErrorActionPreference = 'Stop'
foreach ($drive in 'V:', 'U:', 'R:') {
    if (Test-Path ($drive + '\')) { throw "Drive $drive is already in use." }
}
$sdk = Join-Path $env:LOCALAPPDATA 'Android/Sdk'
$avds = Join-Path $env:USERPROFILE '.android/avd'
if (-not (Test-Path (Join-Path $avds 'Pixel_7.avd/config.ini'))) {
    throw 'Create the Pixel 7 (API 35) virtual device in Android Studio first.'
}

$mapped = @()
try {
    foreach ($entry in @(@('V:', $sdk), @('U:', $avds), @('R:', $PSScriptRoot))) {
        subst $entry[0] $entry[1]
        if ($LASTEXITCODE -ne 0) { throw "Could not map $($entry[0])." }
        $mapped += $entry[0]
    }

    $dir = 'R:\.gradle\pixel7-test'
    [IO.Directory]::CreateDirectory($dir) | Out-Null
    [IO.File]::WriteAllText("$dir/Pixel_7.ini", "avd.ini.encoding=UTF-8`npath=U:\Pixel_7.avd`ntarget=android-35`n")
    $env:ANDROID_AVD_HOME = $dir
    $env:ANDROID_HOME = 'V:\'
    $env:ANDROID_USER_HOME = Join-Path $env:USERPROFILE '.android'
    $env:ANDROID_EMULATOR_HOME = $dir
    $env:TEMP = $dir
    $env:TMP = $dir

    Push-Location 'V:\emulator'
    try {
        & ./emulator.exe -avd Pixel_7 -port 5566 -no-snapshot -read-only -gpu swiftshader_indirect -feature -Vulkan -no-audio -qemu -L V:/emulator/lib/pc-bios
    } finally {
        Pop-Location
    }
} finally {
    foreach ($drive in $mapped) { subst $drive /D }
}
