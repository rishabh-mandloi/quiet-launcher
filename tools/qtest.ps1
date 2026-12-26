# Builds, installs and drives Quiet on an emulator, saving screenshots to tools\out.
# Example: tools\qtest.ps1 -Build -Start "--ei quiet_demo 4" -Steps "k:20 k:20","shot:name","long:23"
param(
    [switch]$Build,
    [string]$Start = "",          # extra args for am start, e.g. "--ei quiet_demo 4"; "none" = don't restart
    [string[]]$Steps = @(),       # e.g. "k:20", "k:20 k:20", "long:23", "shot:name", "wait:2"
    [string]$Device = "emulator-5554"
)
$ErrorActionPreference = "Continue"
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$adb = "$sdk\platform-tools\adb.exe"
$sp = Join-Path $PSScriptRoot "out"; New-Item -ItemType Directory -Force $sp | Out-Null
$proj = Split-Path $PSScriptRoot -Parent
if ($Build) {
    $p = Start-Process -FilePath "$proj\gradlew.bat" -WorkingDirectory $proj -ArgumentList 'assembleRelease' -RedirectStandardOutput "$sp\q_build.log" -RedirectStandardError "$sp\q_build.err" -NoNewWindow -PassThru
    $p.WaitForExit()
    $ok = Select-String -Path "$sp\q_build.log" -Pattern 'BUILD SUCCESSFUL'
    if (-not $ok) { "BUILD FAILED"; Get-Content "$sp\q_build.err" | Select-String '^e:|What went wrong' -Context 0,3 | Select-Object -First 20; exit 1 }
    "BUILD OK"
    & $adb -s $Device install -r "$proj\app\build\outputs\apk\release\app-release.apk" | Select-Object -Last 1
}
& $adb -s $Device logcat -c
if ($Start -ne "none") {
    & $adb -s $Device shell am force-stop dev.quiet.launcher
    $cmd = "am start -n dev.quiet.launcher/.MainActivity $Start"
    & $adb -s $Device shell $cmd | Out-Null
    Start-Sleep 6
}
foreach ($s in $Steps) {
    foreach ($tok in ($s -split ' ')) {
        $kind, $val = $tok -split ':', 2
        switch ($kind) {
            "k"     { & $adb -s $Device shell input keyevent $val; Start-Sleep -Milliseconds 350 }
            "long"  { & $adb -s $Device shell input keyevent --longpress $val; Start-Sleep 1 }
            "wait"  { Start-Sleep -Milliseconds ([int]([double]$val * 1000)) }
            "shell" { & $adb -s $Device shell ($val -replace '_', ' ') }
            "shot"  {
                Start-Sleep -Milliseconds 900
                & $adb -s $Device shell screencap -p /sdcard/s.png
                & $adb -s $Device pull /sdcard/s.png "$sp\$val.png" | Out-Null
                "shot $val"
            }
        }
    }
}
$crash = & $adb -s $Device logcat -d -s AndroidRuntime:E
if ($crash) { "CRASH:"; $crash | Select-Object -Last 20 }
