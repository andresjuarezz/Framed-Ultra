param(
    [string]$ApkPath = ""
)

$ErrorActionPreference = "Stop"

function Resolve-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $sdkAdb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
    if (Test-Path $sdkAdb) { return $sdkAdb }
    throw "No se encontro 'adb'. Instala Android Platform Tools o agrega adb al PATH."
}

$adb = Resolve-Adb
Write-Host "Usando ADB: $adb" -ForegroundColor Cyan

if ([string]::IsNullOrWhiteSpace($ApkPath)) {
    $candidates = @(
        "app\build\outputs\apk\release\app-release.apk",
        "app\build\outputs\apk\debug\app-debug.apk",
        "$env:USERPROFILE\Downloads\app-release.apk"
    )
    foreach ($c in $candidates) {
        if (Test-Path $c) {
            $ApkPath = (Resolve-Path $c).Path
            break
        }
    }
}

if ([string]::IsNullOrWhiteSpace($ApkPath) -or -not (Test-Path $ApkPath)) {
    throw "No se encontro ningun APK. Pasa la ruta con: .\scripts\deploy-usb.ps1 -ApkPath 'C:\ruta\app-release.apk'"
}

$devices = & $adb devices | Select-String -Pattern "\tdevice$"
if (-not $devices) {
    throw "No hay ningun telefono detectado por USB. Activa 'Depuracion USB' y 'Instalar via USB' en tu Xiaomi 15 Ultra."
}

Write-Host "Instalando $ApkPath en tu dispositivo..." -ForegroundColor Yellow
& $adb install -r -t $ApkPath
if ($LASTEXITCODE -ne 0) {
    throw "Fallo la instalacion via ADB (codigo $LASTEXITCODE)."
}

Write-Host "Instalacion completada. Abriendo Framed Ultra..." -ForegroundColor Green
& $adb shell monkey -p com.andres.framedultra -c android.intent.category.LAUNCHER 1 | Out-Null
