param([switch]$CheckProfiles, [string]$SigningKey = "$env:LOCALAPPDATA\TrailBridge\developer_key.der")
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$ciq = Join-Path $env:APPDATA 'Garmin\ConnectIQ'
$compiler = Join-Path (Get-Content "$ciq\current-sdk.cfg" -Raw).Trim() 'bin\monkeyc.bat'
if (!(Test-Path -LiteralPath $SigningKey -PathType Leaf)) { throw 'Set -SigningKey to a Connect IQ DER key.' }
$SigningKey = (Resolve-Path -LiteralPath $SigningKey).Path
$profiles = Get-Content (Join-Path $root 'tools/devices.json') -Raw | ConvertFrom-Json
$devices = @($profiles.PSObject.Properties.Name)
$manifest = [xml](Get-Content "$root/watch/manifest.xml" -Raw)
$products = @($manifest.GetElementsByTagName('iq:product') | ForEach-Object { $_.GetAttribute('id') })
if (Compare-Object $devices $products) { throw 'Device list differs from manifest.xml' }
foreach ($device in $devices) {
    $dir = Join-Path $ciq "Devices/$device"
    if (!(Test-Path "$dir/compiler.json")) { throw "Install $device in Garmin SDK Manager." }
    $profile = Get-Content "$dir/simulator.json" -Raw | ConvertFrom-Json
    $app = (Get-Content "$dir/compiler.json" -Raw | ConvertFrom-Json).appTypes | Where-Object type -eq 'watchApp'
    $display = $profile.display
    $size = $profiles.$device
    if ($size -notin 360,390,416,454 -or $display.shape -ne 'round' -or !$display.isTouch -or
        $display.location.width -ne $size -or $display.location.height -ne $size -or
        $app.memoryLimit -lt 786432 -or $profile.appStorageCapacity -lt 10485760 -or
        'enter' -notin $profile.keys.id -or 'esc' -notin $profile.keys.id) {
        throw "Unsupported display, controls or memory profile: $device"
    }
}
if ($CheckProfiles) { $devices; return }
if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }
if (!$env:JAVA_HOME -and (Test-Path 'C:\Program Files\Android\Android Studio\jbr')) {
    $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
}
New-Item -ItemType Directory -Force "$root\dist" | Out-Null
Push-Location "$root\watch"
try {
    foreach ($device in $devices) {
        $output = if ($device -eq 'venu3') { 'TrailBridge' } else { "TrailBridge-$device" }
        & $compiler -f monkey.jungle -d $device -w -r -y $SigningKey -o "../dist/$output.prg"
        if ($LASTEXITCODE) { throw "Connect IQ build failed for $device" }
    }
} finally { Pop-Location }
Push-Location "$root\android"
try {
    & .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest -PtrailSimulator=false
    if ($LASTEXITCODE) {throw 'Android build failed'}
    Copy-Item app\build\outputs\apk\debug\app-debug.apk ..\dist\TrailBridge.apk
} finally {Pop-Location}
$hashFiles = @($devices | ForEach-Object { if ($_ -eq 'venu3') { "$root\dist\TrailBridge.prg" } else { "$root\dist\TrailBridge-$_.prg" } }) + @("$root\dist\TrailBridge.apk")
Get-FileHash -Path $hashFiles
