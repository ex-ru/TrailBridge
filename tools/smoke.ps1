param([string]$SigningKey = "$env:LOCALAPPDATA\TrailBridge\developer_key.der")
$ErrorActionPreference = 'Stop'
$bin = Join-Path (Get-Content "$env:APPDATA\Garmin\ConnectIQ\current-sdk.cfg" -Raw).Trim() 'bin'
$SigningKey = (Resolve-Path -LiteralPath $SigningKey).Path
Push-Location (Join-Path (Split-Path $PSScriptRoot) 'watch')
try {
    New-Item -ItemType Directory -Force build/smoke | Out-Null
    (Get-Content manifest.xml -Raw).Replace('entry="TrailBridge"', 'entry="ActivitySmoke"') | Set-Content build/smoke.xml -Encoding utf8
    @('project.manifest = smoke.xml', 'base.sourcePath = ../source;../smoke', 'base.resourcePath = ../resources') | Set-Content build/smoke.jungle -Encoding ascii
    & "$bin\monkeyc.bat" -f build/smoke.jungle -d venu3 -w -y $SigningKey -o build/smoke/TrailBridge.prg
    if ($LASTEXITCODE) {throw 'Simulator build failed'}
    & "$bin\monkeydo.bat" build/smoke/TrailBridge.prg venu3
} finally {Pop-Location}
