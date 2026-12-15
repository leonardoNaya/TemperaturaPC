@echo off
REM Lanza el agente PC (API.py) con detección automática de IP LAN
REM Requiere: Python 3.8+, LibreHardwareMonitor con Remote Web Server (puerto 8085)

echo ==========================================
echo  PC Temperature Monitor Agent
echo ==========================================
echo.

REM Detectar IP LAN principal (primera IPv4 no loopback/no link-local)
for /f "tokens=2 delims=[]" %%a in ('ping -4 -n 1 %COMPUTERNAME% ^| findstr /r /c:"\["') do set LAN_IP=%%a
if "%LAN_IP%"=="" (
    echo [WARN] No se detecto IP LAN automaticamente.
    set LAN_IP=???
) else (
    echo [INFO] IP LAN detectada: %LAN_IP%
)

REM Verificar Python
where python >nul 2>&1
if %errorlevel% neq 0 (
    where python3 >nul 2>&1
    if %errorlevel% neq 0 (
        echo [ERROR] Python no encontrado en PATH. Instala Python 3.8+ desde python.org
        pause
        exit /b 1
    ) else (
        set PY_CMD=python3
    )
) else (
    set PY_CMD=python
)
for /f "tokens=*" %%v in ('%PY_CMD% --version') do set PY_VER=%%v
echo [INFO] %PY_VER%

REM Nota: La verificación de LHM la hace el propio API.py (fallback a simulado si no responde)

REM Configurar variables de entorno
set MONITOR_PORT=8765
set LHM_DATA_URL=http://127.0.0.1:8085/data.json
REM set MONITOR_TOKEN=tu_token_aqui  (descomenta si quieres autenticacion)

echo.
echo ==========================================
echo  Iniciando agente en http://0.0.0.0:8765
echo  Endpoint para tablet: http://%LAN_IP%:8765/api/metrics
echo  Health check:       http://%LAN_IP%:8765/api/health
echo ==========================================
echo  Presiona Ctrl+C para detener
echo.

%PY_CMD% API.py

echo.
echo ==========================================
echo  Agente detenido.
echo ==========================================
pause