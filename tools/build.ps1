param([string]$SigningKey = "$env:LOCALAPPDATA\TrailBridge\developer_key.der")
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$ciq = Join-Path $env:APPDATA 'Garmin\ConnectIQ'
$compiler = Join-Path (Get-Content "$ciq\current-sdk.cfg" -Raw).Trim() 'bin\monkeyc.bat'
if (!(Test-Path -LiteralPath $SigningKey -PathType Leaf)) { throw 'Set -SigningKey to a Connect IQ DER key.' }
$SigningKey = (Resolve-Path -LiteralPath $SigningKey).Path
if (!(Test-Path "$ciq\Devices\venu3\compiler.json")) { throw 'Install venu3 in Garmin SDK Manager.' }
if (!(Test-Path "$ciq\Devices\venu445mm\compiler.json")) { throw 'Install venu445mm in Garmin SDK Manager.' }
if (!$env:ANDROID_HOME) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }
if (!$env:JAVA_HOME -and (Test-Path 'C:\Program Files\Android\Android Studio\jbr')) {
    $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
}
New-Item -ItemType Directory -Force "$root\dist" | Out-Null
Push-Location "$root\watch"
try {
    & $compiler -f monkey.jungle -d venu3 -w -r -y $SigningKey -o ../dist/TrailBridge.prg
    if ($LASTEXITCODE) {throw 'Connect IQ build failed'}
    & $compiler -f monkey.jungle -d venu445mm -w -r -y $SigningKey -o ../dist/TrailBridge-venu445mm.prg
    if ($LASTEXITCODE) {throw 'Connect IQ Venu 4 45 mm build failed'}
} finally {Pop-Location}
Push-Location "$root\android"
try {
    & .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest -PtrailSimulator=false
    if ($LASTEXITCODE) {throw 'Android build failed'}
    Copy-Item app\build\outputs\apk\debug\app-debug.apk ..\dist\TrailBridge.apk
} finally {Pop-Location}
Get-FileHash "$root\dist\TrailBridge.prg","$root\dist\TrailBridge-venu445mm.prg","$root\dist\TrailBridge.apk"
