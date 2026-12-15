<#
.SYNOPSIS
    Build script para PowerShell - compila APK debug de la app Android
.REQUIRES
    - JDK 21+
    - Android SDK (ANDROID_HOME o ANDROID_SDK_ROOT)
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
Write-Host "  PC Temp Monitor - Build APK (Debug)" -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host ""

# Verificar JDK
$javaVersion = java -version 2>&1 | Select-Object -First 1
Write-Host "[INFO] Java: $javaVersion" -ForegroundColor Gray
if ($javaVersion -notmatch '21|17') {
    Write-Host "[WARN] Se recomienda JDK 21 para Gradle 8.14" -ForegroundColor Yellow
}

# Verificar ANDROID_HOME
$androidHome = $env:ANDROID_HOME ?? $env:ANDROID_SDK_ROOT
if (-not $androidHome) {
    Write-Host "[ERROR] ANDROID_HOME o ANDROID_SDK_ROOT no definido." -ForegroundColor Red
    Write-Host "        Configura la variable de entorno al path del SDK de Android." -ForegroundColor Red
    Write-Host "        Ej: [Environment]::SetEnvironmentVariable('ANDROID_HOME', 'C:\Users\$env:USERNAME\AppData\Local\Android\Sdk', 'User')" -ForegroundColor Gray
    exit 1
}
Write-Host "[INFO] ANDROID_HOME = $androidHome" -ForegroundColor Gray

# Verificar platform android-22
$platformPath = Join-Path $androidHome "platforms\android-22"
if (-not (Test-Path $platformPath)) {
    Write-Host "[WARN] No se encuentra platform android-22 (targetSdk 22)." -ForegroundColor Yellow
    Write-Host "       Instala via SDK Manager: 'platforms;android-22'" -ForegroundColor Gray
}

Write-Host "[INFO] Compilando con Gradle Wrapper..." -ForegroundColor Cyan
Write-Host ""

& .\gradlew.bat assembleDebug

if ($LASTEXITCODE -ne 0) {
    Write-Host ""
    Write-Host "[ERROR] Fallo la compilacion. Revisa la salida arriba." -ForegroundColor Red
    Write-Host ""
    Write-Host "Posibles causas:" -ForegroundColor Yellow
    Write-Host "  - Falta platform android-22 (targetSdk 22) en SDK Manager"
    Write-Host "  - Falta build-tools 30.0.0+"
    Write-Host "  - JDK incompatible (requiere 17+ para Gradle 8.5)"
    exit 1
}

$apkPath = "app\build\outputs\apk\debug\app-debug.apk"
if (Test-Path $apkPath) {
    $sizeKB = [math]::Round((Get-Item $apkPath).Length / 1KB, 1)
    Write-Host ""
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host "  APK generado correctamente" -ForegroundColor Green
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host "  Ubicacion: $apkPath" -ForegroundColor Gray
    Write-Host "  Tamano: ${sizeKB} KB" -ForegroundColor Gray
    Write-Host ""
    Write-Host "Para instalar en dispositivo conectado por ADB:" -ForegroundColor Cyan
    Write-Host "  adb install -r $apkPath" -ForegroundColor Gray
    Write-Host ""
    Write-Host "Para ver logs en tiempo real:" -ForegroundColor Cyan
    Write-Host "  adb logcat -s MainActivity *:W" -ForegroundColor Gray
} else {
    Write-Host "[ERROR] APK no encontrado en ruta esperada" -ForegroundColor Red
    exit 1
}

Write-Host ""
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  Proceso finalizado." -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan
Read-Host -Prompt "Presiona Enter para cerrar"