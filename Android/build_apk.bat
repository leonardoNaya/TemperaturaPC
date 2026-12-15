@echo off
REM Build script para Windows - compila APK debug de la app Android
REM Requiere: JDK 21+, Android SDK configurado (ANDROID_HOME)

REM Cambiar al directorio donde está este script
cd /d "%~dp0"

REM Usar Java 21 si está instalado (requerido por Gradle 8.14)
if exist "C:\Program Files\Java\jdk-21.0.12\bin\java.exe" (
    set "JAVA_HOME=C:\Program Files\Java\jdk-21.0.12"
    set "PATH=%JAVA_HOME%\bin;%PATH%"
)

echo ==========================================
echo  PC Temp Monitor - Build APK (Debug)
echo ==========================================
echo.

REM Verificar JDK
java -version 2>&1 | findstr /c:"21" >nul
if errorlevel 1 (
    java -version 2>&1 | findstr /c:"17" >nul
    if errorlevel 1 (
        echo [WARN] JDK 21 recomendado (Gradle 8.14). Detectado:
        java -version 2>&1 | findstr /r "^.*version"
    )
)

REM Verificar ANDROID_HOME
if "%ANDROID_HOME%"=="" (
    if "%ANDROID_SDK_ROOT%"=="" (
        echo [ERROR] ANDROID_HOME o ANDROID_SDK_ROOT no definido.
        echo          Configura la variable de entorno al path del SDK de Android.
        echo          Ej: setx ANDROID_HOME "C:\Users\%USERNAME%\AppData\Local\Android\Sdk"
        pause
        exit /b 1
    ) else (
        set ANDROID_HOME=%ANDROID_SDK_ROOT%
    )
)

echo [INFO] ANDROID_HOME = %ANDROID_HOME%
echo [INFO] Compilando con Gradle Wrapper...
echo.

call .\gradlew.bat assembleDebug

if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Fallo la compilacion. Revisa la salida arriba.
    echo.
    echo Posibles causas:
    echo  - Falta platform android-22 (targetSdk 22) en SDK Manager
    echo  - Falta build-tools 30.0.0+
    echo  - JDK incompatible (requiere 17+ para Gradle 8.5)
    pause
    exit /b 1
)

echo.
echo ==========================================
echo  APK generado en:
echo  app\build\outputs\apk\debug\app-debug.apk
echo ==========================================
echo.
echo Para instalar en dispositivo conectado por ADB:
echo   adb install -r app\build\outputs\apk\debug\app-debug.apk
echo.
pause