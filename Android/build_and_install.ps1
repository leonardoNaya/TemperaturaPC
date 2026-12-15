<#
.SYNOPSIS
    Build APK + Install via ADB en un paso
.REQUIRES
    - Tablet conectada por USB con depuración USB activada
    - ADB en PATH (platform-tools)
    - ANDROID_HOME configurado
#>

# Cambiar al directorio donde está este script
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
Set-Location $scriptDir

# Usar Java 21 si está instalado (requerido por Gradle 8.14)
if (Test-Path "C:\Program Files\Java\jdk-21.0.12\bin\java.exe") {
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12"
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
}

Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  Build & Install - PC Temp Monitor" -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host ""

# Verificar ADB
$adb = Get-Command adb -ErrorAction SilentlyContinue
if (-not $adb) {
    $sdkPath = "$env:LOCALAPPDATA\Android\Sdk\platform-tools"
    if (Test-Path "$sdkPath\adb.exe") {
        $env:PATH = "$env:PATH;$sdkPath"
        $adb = Get-Command adb -ErrorAction SilentlyContinue
    }
}
if (-not $adb) {
    Write-Host "[ERROR] ADB no encontrado en PATH." -ForegroundColor Red
    Write-Host "        Instala Android SDK Platform Tools y añade a PATH." -ForegroundColor Gray
    Write-Host "        Ej: [Environment]::SetEnvironmentVariable('PATH', \$env:PATH + ';C:\Users\$env:USERNAME\AppData\Local\Android\Sdk\platform-tools', 'User')" -ForegroundColor Gray
    Read-Host -Prompt "Presiona Enter para cerrar"
    exit 1
}

# Verificar dispositivo conectado
Write-Host "[INFO] Verificando dispositivo ADB..." -ForegroundColor Gray
$devices = adb devices 2>&1
$deviceLine = $devices | Where-Object { $_ -match '\tdevice$' }
if (-not $deviceLine) {
    Write-Host "[ERROR] No hay dispositivo conectado/autorizado." -ForegroundColor Red
    Write-Host "        1. Conecta tablet por USB" -ForegroundColor Gray
    Write-Host "        2. Activa 'Depuracion USB' en Opciones de desarrollador" -ForegroundColor Gray
    Write-Host "        3. Acepta el dialogo 'Permitir depuracion USB' en la tablet" -ForegroundColor Gray
    Write-Host ""
    Write-Host "Dispositivos detectados:" -ForegroundColor Yellow
    $devices | ForEach-Object { Write-Host "  $_" -ForegroundColor Gray }
    Read-Host -Prompt "Presiona Enter para cerrar"
    exit 1
}

Write-Host "[INFO] Dispositivo detectado:" -ForegroundColor Green
Write-Host "  $deviceLine" -ForegroundColor Gray

# Compilar
Write-Host ""
Write-Host "[INFO] Compilando APK..." -ForegroundColor Cyan
& .\gradlew.bat assembleDebug
if ($LASTEXITCODE -ne 0) {
    Write-Host ""
    Write-Host "[ERROR] Fallo la compilacion." -ForegroundColor Red
    Read-Host -Prompt "Presiona Enter para cerrar"
    exit 1
}

# Instalar
$apkPath = "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $apkPath)) {
    Write-Host "[ERROR] APK no encontrado en $apkPath" -ForegroundColor Red
    Read-Host -Prompt "Presiona Enter para cerrar"
    exit 1
}

Write-Host ""
Write-Host "[INFO] Instalando $apkPath..." -ForegroundColor Cyan
adb install -r $apkPath
if ($LASTEXITCODE -ne 0) {
    Write-Host ""
    Write-Host "[ERROR] Fallo la instalacion. Intenta desinstalar primero:" -ForegroundColor Red
    Write-Host "  adb uninstall com.local.pctempmonitor" -ForegroundColor Gray
    Read-Host -Prompt "Presiona Enter para cerrar"
    exit 1
}

Write-Host ""
Write-Host "==========================================" -ForegroundColor Green
Write-Host "  INSTALACION EXITOSA" -ForegroundColor Green
Write-Host "==========================================" -ForegroundColor Green
Write-Host "La app 'Monitor PC LAN' ya esta en la tablet." -ForegroundColor Gray
Write-Host ""
Write-Host "Para ver logs:" -ForegroundColor Cyan
Write-Host "  adb logcat -s MainActivity *:W" -ForegroundColor Gray
Write-Host ""
Read-Host -Prompt "Presiona Enter para cerrar"