@echo off
REM Build APK + Install via ADB en un paso
REM Requiere: tablet conectada por USB con depuración USB activada

REM Cambiar al directorio donde está este script (permite ejecutar desde cualquier ruta)
cd /d "%~dp0"

echo ==========================================
echo  Build ^& Install - PC Temp Monitor
echo ==========================================
echo.

REM Añadir Android SDK platform-tools al PATH si existe
set "ANDROID_SDK=%LOCALAPPDATA%\Android\Sdk\platform-tools"
if exist "%ANDROID_SDK%\adb.exe" (
    set "PATH=%PATH%;%ANDROID_SDK%"
)

REM Usar Java 21 si está instalado (requerido por Gradle 8.14)
if exist "C:\Program Files\Java\jdk-21.0.12\bin\java.exe" (
    set "JAVA_HOME=C:\Program Files\Java\jdk-21.0.12"
    set "PATH=%JAVA_HOME%\bin;%PATH%"
)

REM Verificar ADB
where adb >nul 2>&1
if %errorlevel% neq 0 (
    echo [ERROR] ADB no encontrado en PATH.
    echo         Instala Android SDK Platform Tools y añade a PATH.
    echo         Ej: setx PATH "%%PATH%%;C:\Users\%%USERNAME%%\AppData\Local\Android\Sdk\platform-tools"
    pause
    exit /b 1
)

REM Verificar dispositivo conectado
echo [INFO] Verificando dispositivo ADB...
adb devices | findstr /r /c:"device$" >nul
if %errorlevel% neq 0 (
    echo [ERROR] No hay dispositivo conectado/autorizado.
    echo         1. Conecta tablet por USB
    echo         2. Activa "Depuracion USB" en Opciones de desarrollador
    echo         3. Acepta el dialogo "Permitir depuracion USB" en la tablet
    echo.
    adb devices
    pause
    exit /b 1
)

echo [INFO] Dispositivo detectado:
adb devices | findstr /v "List"

REM Compilar
echo.
echo [INFO] Limpiando cache Gradle (necesario si cambió Java/Gradle)...
if exist "%USERPROFILE%\.gradle\wrapper\dists" rmdir /s /q "%USERPROFILE%\.gradle\wrapper\dists" 2>nul
echo [INFO] Compilando APK...
call .\gradlew.bat assembleDebug
if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Fallo la compilacion.
    pause
    exit /b 1
)

REM Instalar (con desinstalacion previa para evitar conflictos)
set APK_PATH=app\build\outputs\apk\debug\app-debug.apk
echo.
echo [INFO] Desinstalando version anterior (si existe)...
adb uninstall com.local.pctempmonitor >nul 2>&1
echo [INFO] Instalando %APK_PATH%...
adb install "%APK_PATH%"
if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Fallo la instalacion.
    echo         Verifica que la tablet tenga espacio y depuracion USB activa.
    pause
    exit /b 1
)

echo.
echo ==========================================
echo  INSTALACION EXITOSA
echo ==========================================
echo La app "Monitor PC LAN" ya esta en la tablet.
echo.
echo Para ver logs:
echo   adb logcat -s MainActivity *:W
echo.
pause