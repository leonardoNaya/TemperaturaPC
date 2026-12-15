<#
.SYNOPSIS
    Lanza el agente PC (API.py) con detección automática de IP LAN y configuración de firewall.
.REQUIRES
    - Python 3.8+
    - LibreHardwareMonitor ejecutándose con Remote Web Server (puerto 8085)
#>

param(
    [int]$Port = 8765,
    [string]$LhmUrl = "http://127.0.0.1:8085/data.json",
    [string]$Token = "",
    [switch]$OpenFirewall,
    [switch]$ShowIpOnly
)

Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  PC Temperature Monitor Agent" -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host ""

# Detectar IP LAN principal
$ipAddresses = Get-NetIPAddress -AddressFamily IPv4 | Where-Object {
    $_.IPAddress -notmatch '^127\.' -and
    $_.IPAddress -notmatch '^169\.254\.' -and
    $_.PrefixOrigin -ne 'WellKnown'
} | Select-Object -ExpandProperty IPAddress

if ($ipAddresses.Count -eq 0) {
    Write-Host "[WARN] No se detecto IP LAN activa. Usa IP manual en la tablet." -ForegroundColor Yellow
    $lanIp = "???"
} else {
    $lanIp = $ipAddresses[0]
    Write-Host "[INFO] IP LAN detectada: $lanIp" -ForegroundColor Green
}

if ($ShowIpOnly) {
    Write-Host "$lanIp"
    exit 0
}

# Verificar Python
$pythonCmd = "python"
if (-not (Get-Command $pythonCmd -ErrorAction SilentlyContinue)) {
    $pythonCmd = "python3"
    if (-not (Get-Command $pythonCmd -ErrorAction SilentlyContinue)) {
        Write-Host "[ERROR] Python no encontrado en PATH. Instala Python 3.8+ desde python.org" -ForegroundColor Red
        exit 1
    }
}
$pyVersion = & $pythonCmd --version
Write-Host "[INFO] $pyVersion" -ForegroundColor Gray

# Verificar LHM endpoint
Write-Host "[INFO] Verificando LibreHardwareMonitor en $LhmUrl ..." -ForegroundColor Gray
try {
    $resp = Invoke-WebRequest -Uri $LhmUrl -TimeoutSec 3 -UseBasicParsing -ErrorAction Stop
    if ($resp.StatusCode -eq 200) {
        Write-Host "[OK] LHM responde correctamente (JSON recibido)" -ForegroundColor Green
    } else {
        Write-Host "[WARN] LHM respondio HTTP $($resp.StatusCode)" -ForegroundColor Yellow
    }
} catch {
    Write-Host "[WARN] No se pudo conectar a LHM: $($_.Exception.Message)" -ForegroundColor Yellow
    Write-Host "       El agente usara datos simulados. Verifica:" -ForegroundColor Gray
    Write-Host "       1. LHM esta ejecutandose" -ForegroundColor Gray
    Write-Host "       2. Options -> Remote Web Server -> Enabled, puerto 8085" -ForegroundColor Gray
    Write-Host "       3. http://127.0.0.1:8085/data.json abre en navegador" -ForegroundColor Gray
}

# Configurar firewall si se pide
if ($OpenFirewall) {
    Write-Host "[INFO] Abriendo puerto $Port en Firewall de Windows (requiere Admin)..." -ForegroundColor Cyan
    $ruleName = "PC Temp Monitor Agent"
    $existing = Get-NetFirewallRule -DisplayName $ruleName -ErrorAction SilentlyContinue
    if ($existing) {
        Write-Host "[INFO] Regla ya existe, actualizando..." -ForegroundColor Gray
        Remove-NetFirewallRule -DisplayName $ruleName -ErrorAction SilentlyContinue
    }
    New-NetFirewallRule -DisplayName $ruleName -Direction Inbound -Protocol TCP -LocalPort $Port -Action Allow -Profile Private -ErrorAction Stop
    Write-Host "[OK] Puerto $Port abierto para red privada" -ForegroundColor Green
}

# Preparar variables de entorno
$env:MONITOR_PORT = $Port.ToString()
$env:LHM_DATA_URL = $LhmUrl
if ($Token) { $env:MONITOR_TOKEN = $Token }

Write-Host ""
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  Iniciando agente en http://0.0.0.0:$Port" -ForegroundColor Cyan
Write-Host "  Endpoint para tablet: http://${lanIp}:${Port}/api/metrics" -ForegroundColor Cyan
Write-Host "  Health check:       http://${lanIp}:${Port}/api/health" -ForegroundColor Cyan
if ($Token) { Write-Host "  Token: $Token (header X-Monitor-Token requerido)" -ForegroundColor Yellow }
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  Presiona Ctrl+C para detener" -ForegroundColor Gray
Write-Host ""

# Ejecutar agente
& $pythonCmd API.py

Write-Host ""
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "  Agente detenido." -ForegroundColor Cyan
Write-Host "==========================================" -ForegroundColor Cyan
Read-Host -Prompt "Presiona Enter para cerrar"