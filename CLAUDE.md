# PC Temperature Monitor - CLAUDE.md

Proyecto: **Monitor remoto de temperaturas PC → Tablet Android 4.2**
Arquitectura: Agente Python en PC (Windows) + App nativa Android (API 17, Java 7)

## ⚠️ CONTEXTO DE ENTORNO - DOS PCs

| PC | Rol | Qué hay ahí |
|----|-----|-------------|
| **PC Principal** (tu PC actual) | Desarrollo / Revisión código | Solo lectura/edición código vía VS Code remoto |
| **PC Servidora** (donde están los archivos físicos) | **Build + Runtime** | Código fuente, LHM, Python, JDK, Android SDK, **dispositivo Android conectado por USB** |

> **IMPORTANTE**: Todos los comandos de build (`gradlew`), ejecución (`python API.py`, `run_agent.ps1`), ADB, LHM, firewall **deben ejecutarse en la PC Servidora**. La PC Principal solo edita archivos.

### Dispositivos de prueba
| Dispositivo | Modelo | Android | Uso |
|-------------|--------|---------|-----|
| **Tablet objetivo** | PCB-T700 | 4.2 (API 17) | Target final - 1 GB RAM, 8 GB storage |
| **Test actual** | Samsung S23+ | 14 (API 34) | Desarrollo/pruebas rápidas |

---

## 🔴 URGENTE (Bloqueadores / Crítico para que funcione)

### Requisitos previos indispensables
| Componente | Versión/Config | Por qué es crítico |
|------------|----------------|---------------------|
| **Python** | 3.8+ (probado 3.10/3.11) | `API.py` usa `ThreadingMixIn`, `walrus operator` no usado pero tipado moderno |
| **LibreHardwareMonitor (LHM)** | Ejecutándose con **Remote Web Server habilitado en puerto 8085** | Fuente real de sensores; sin esto cae a datos simulados |
| **Firewall Windows** | Puerto **8765 TCP entrada** permitido en red privada | La tablet no podrá conectarse sin esta regla |
| **JDK** | **17 u 21** (NO 24/25) | Gradle 8.x soporta hasta Java 21; Java 24+ da error "Unsupported class file major version 68/69" |
| **Android SDK** | `platforms/android-22` + `build-tools 30+` | `targetSdkVersion 22` |

### 🔧 Fix rápido: Java 24/25 instalado → Build falla
Si `java -version` muestra **24.x** (major version 68) o **25.x** (major version 69):
```powershell
# Opción A: Instalar Java 21 y setear JAVA_HOME (recomendado)
# 1. Descargar JDK 21: https://adoptium.net/temurin/releases/?version=21
# 2. Instalar y setear:
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-21.x.x-hotspot"
# 3. Limpiar cache Gradle y rebuild:
Remove-Item "$env:USERPROFILE\.gradle\wrapper\dists" -Recurse -Force -ErrorAction SilentlyContinue
.\gradlew.bat assembleDebug

# Opción B: Usar Gradle 8.14+ (soporta Java 24) - ya aplicado en gradle-wrapper.properties
# Pero Java 25 (major 69) AÚN NO es soportado por ningún Gradle estable
```

### Variables de entorno PC (API.py)
```bash
MONITOR_HOST=0.0.0.0        # Interfaz escucha (todas)
MONITOR_PORT=8765           # Puerto HTTP agente
LHM_DATA_URL=http://127.0.0.1:8085/data.json  # Endpoint LHM
MONITOR_TOKEN=              # Opcional: si definido, app debe enviar header X-Monitor-Token
```

### Verificación rápida "todo verde"
```powershell
# 1. LHM responde
curl http://127.0.0.1:8085/data.json

# 2. Agente arranca
python API.py
# Debe mostrar: "Escuchando en http://0.0.0.0:8765 (fuente LHM: http://127.0.0.1:8085/data.json)"

# 3. Health check desde otra máquina en LAN
curl http://<IP_PC>:8765/api/health
# {"status":"ok","host":"NOMBRE_PC"}
```

---

## 🟡 IMPORTANTE (Configuración / Operación día a día)

### Lado PC - Ejecución
```powershell
# Opción recomendada: script con auto-detección IP + firewall
.\run_agent.ps1 -OpenFirewall   # Abre puerto 8765 en firewall (requiere Admin)

# Opción simple (si firewall ya configurado)
.\run_agent.bat

# Con token de autenticación
.\run_agent.ps1 -Token "mi_token_secreto"
```

### Lado Android - App
- **Package**: `com.local.pctempmonitor`
- **minSdkVersion**: 17 (Android 4.2 Jelly Bean)
- **targetSdkVersion**: 22
- **Java**: 7 compatible (anonymous classes, sin lambdas)
- **APK size**: ~1.5 MB (cero dependencias externas)
- **Permisos**: `INTERNET` + `usesCleartextTraffic="true"` (HTTP plano LAN)

### Controles UI Tablet
| Botón | Acción |
|-------|--------|
| **Guardar IP y puerto** | Persiste en `SharedPreferences` + fetch inmediato |
| **Refrescar** | Fuerza lectura fresca (`force_fresh=true`) |
| **Pausar/Reanudar** | Toggle polling automático (2/3/5 s) |
| **Intervalo** | Cicla 2s → 3s → 5s → 2s... |
| **Ping / Forzar PC** | POST `/api/action {"action":"refresh"}` |

### Timeouts red (Android - críticos para tablet antigua)
```java
CONNECT_TIMEOUT_MS = 2000   // 2 seg conexión
READ_TIMEOUT_MS    = 2500   // 2.5 seg lectura
MAX_RESPONSE_BYTES = 65536  // 64 KB límite respuesta
Connection: close            // Sin keep-alive (evita bugs Android 4.x)
http.keepAlive=false         // System property en onCreate()
```

---

## 🟢 NECESARIO (Entender el código / Mantenimiento / Extensiones)

### Estructura de archivos clave
```
TemperaturaPC/
├── API.py                    # Servidor HTTP/JSON (PC) - 250 líneas
├── run_agent.ps1             # Launcher PowerShell con auto-IP + firewall
├── run_agent.bat             # Launcher CMD (fallback sin PS)
├── README.md                 # Documentación completa
├── LibreHardwareMonitor/     # Binarios LHM (solo referencia, no se enlazan)
└── Android/                  # Proyecto Gradle (app nativa)
    ├── app/
    │   ├── src/main/
    │   │   ├── java/com/local/pctempmonitor/MainActivity.java  # 484 líneas
    │   │   ├── res/layout/activity_main.xml                     # UI ScrollView + LinearLayout
    │   │   └── AndroidManifest.xml
    │   ├── build.gradle
    │   └── proguard-rules.pro
    ├── build.gradle
    ├── gradle.properties
    ├── gradlew / gradlew.bat
    └── settings.gradle
```

### API.py - Endpoints
| Método | Ruta | Descripción |
|--------|------|-------------|
| `GET` | `/api/health` | Health check simple `{"status":"ok","host":"..."}` |
| `GET` | `/api/metrics` | JSON temperaturas + metadatos (cache 0.7s) |
| `POST` | `/api/action` | Acciones: `{"action":"refresh"}` o `{"action":"ping"}` |

### Respuesta `/api/metrics` (ejemplo)
```json
{
  "host": "DESKTOP-ABC123",
  "os": "Windows",
  "timestamp": 1702567200,
  "poll_count": 42,
  "last_action": "refresh",
  "last_action_ts": 1702567195,
  "source": "librehardwaremonitor",  // o "simulated"
  "cpu_temp_c": 52.3,
  "gpu_temp_c": 44.1,
  "disk_temp_c": 36.8,
  "mobo_temp_c": 38.2,
  "sensors": [
    {"name": "CPU Package", "temp_c": 52.3},
    {"name": "GPU Core", "temp_c": 44.1},
    {"name": "NVMe Disk", "temp_c": 36.8}
  ]
}
```

### Lógica parsing LHM (`_walk_lhm_nodes` + `_pick_temp`)
- Recorre árbol JSON LHM recursivamente
- Filtra sensores con `sensor_id` conteniendo `/temperature/` o valor terminado en `°C`
- Extrae 4 temperaturas principales por palabras clave:
  - **CPU**: `cpu package`, `tctl`, `tdie`, `cpu core`, `/cpu/`, `intelcpu`, `amdcpu` (excluye `distance`, `limit`)
  - **GPU**: `gpu core`, `gpu hot spot`, `/gpu`, `nvidia`, `radeon`
  - **Disco**: `/nvme/`, `/hdd/`, `/ssd/`, `drive`, `disk`, `composite`
  - **Placa**: `motherboard`, `mainboard`, `/lpc/`, `system`, `chipset`, `pch` (excluye `cpu`, `gpu`)

### Fallback simulado
Si LHM no responde → `read_simulated_sensors()` genera datos realistas con variación aleatoria. `source: "simulated"`.

### Android - Ciclo de vida crítico
```java
onResume()  -> fetchMetricsAsync(false) + scheduleNextPoll()
onPause()   -> uiHandler.removeCallbacks(pollTask)
onDestroy() -> isDestroyedFlag=true + removeCallbacksAndMessages + executor.shutdownNow()
```
- `requestInFlight` (AtomicBoolean) evita requests concurrentes
- `isDestroyedFlag` (volatile) evita updates UI tras destroy

### Build Android
```bash
cd Android
# Windows
.\gradlew.bat assembleDebug
# Linux/macOS
./gradlew assembleDebug
# Salida: app/build/outputs/apk/debug/app-debug.apk (~1.5 MB)
```

### Instalación ADB
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
# Reinstalación limpia:
adb uninstall com.local.pctempmonitor && adb install app/build/outputs/apk/debug/app-debug.apk
```

### Logs debug
```bash
# Windows
adb logcat -s "MainActivity" "*:W" | findstr /i "temp monitor"
# Linux/macOS
adb logcat | grep -i -e "MainActivity" -e "temp" -e "monitor"
```

---

## 🔵 CONTEXTO (Arquitectura / Decisiones / Futuro)

### ¿Por qué esta arquitectura?
| Decisión | Razón |
|----------|-------|
| **Python HTTP server** | Ligero, sin dependencias externas, threading nativo para requests concurrentes |
| **LHM Remote Web Server** | Expone JSON estándar en puerto 8085; no requiere enlazar librería .NET |
| **Android API 17 + Java 7** | Tablet antigua (1 GB RAM, 8 GB storage); APK < 3 MB sin librerías externas |
| **HTTP plano (cleartext)** | LAN confiable; `usesCleartextTraffic=true` evita configuración HTTPS compleja |
| **Polling 2-5s** | Balance batería/red vs latencia; pausable para ahorrar recursos |
| **Connection: close** | Android 4.x `HttpURLConnection` tiene bugs con keep-alive contra servidores locales |

### Extensiones futuras (estado actual en README)

#### ✅ YA IMPLEMENTADAS
1. **Métricas extra**: Ventiladores (RPM), voltajes, uso CPU/GPU/RAM → `API.py` + tab `FansUsage` en app
2. **Control de energía PC**: Sleep, Hibernate, Restart, Shutdown, Cancel, WOL → `API.py` `/api/power` + tab `Power`
3. **Control input remoto**: Touchpad, mouse clicks, hotkeys (Ctrl+C, Alt+Tab, etc.), text input → `API.py` `/api/input` + tab `Input`
4. **Tabs navegación**: 4 tabs (Temps, FansUsage, Power, Input) con drawables selector
4. **Autenticación token (backend)**: Header `X-Monitor-Token` validado en `API.py` (_is_authorized)

#### 🔄 EN PROGRESO / PARCIAL
5. **Autenticación token (frontend)**: Falta UI en app (campo token + envío header en `executeHttp`)
6. **Wake-on-LAN real**: UI lista en app; falta implementar magic packet en `execute_power_action("wol")`

#### 📋 PENDIENTES (futuras reales)
7. **Notificación persistente**: `NotificationCompat` + `startForeground` para polling con pantalla apagada
8. **Discovery automático**: UDP broadcast/mDNS para encontrar PC sin teclear IP
9. **Gráficas históricas**: `ArrayList` circular en memoria + `Canvas` simple (sin librerías)
10. **Configuración token en UI**: Campo para `MONITOR_TOKEN` + toggle "Usar autenticación"

#### 💡 IDEAS NUEVAS (eval pending)
- Modo "Kiosk" / Launcher para tablet dedicada
- Widget pantalla de bloqueo (AppWidgetProvider)
- Comandos personalizables via JSON en SharedPreferences
- Exportar logs CSV a Downloads/
- MQTT bridge para Home Assistant / Node-RED
- TLS/HTTPS local con cert auto-firmado
- Soporte multi-PC (dropdown agentes guardados)
- Vibración háptica en touchpad/botones
- Accesibilidad TalkBack (contentDescription)

### Troubleshooting común
| Síntoma | Causa | Solución |
|---------|-------|----------|
| `Connection refused` | Firewall bloquea 8765 | `netsh advfirewall firewall add rule name="PC Temp Monitor" dir=in action=allow protocol=TCP localport=8765` |
| `HTTP 401` | `MONITOR_TOKEN` definido pero app no lo envía | Quitar token en PC o añadir header en app |
| `Sin conexión` | IP errónea / LHM parado | `ping <IP_PC>` + `curl http://<IP_PC>:8765/api/health` |
| App crashea al rotar | `onDestroy` mata executor | Código maneja `isDestroyedFlag` + `requestInFlight` |
| LHM sin sensores | Drivers faltantes (ej. NVIDIA sin `nvidia-smi`) | Instalar drivers completos; LHM requiere WMI/WinRing0 |

### Licencia
Código de ejemplo, uso libre personal/educativo. Incluye *LibreHardwareMonitor* (MPL-2.0) en carpeta `LibreHardwareMonitor/` solo para referencia; el agente Python se comunica con LHM vía HTTP, no lo enlaza.