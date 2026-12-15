# PC Temperature Monitor → Android 4.2 Tablet

Solución completa de monitor y control remoto: **Agente en PC (Windows)** + **App nativa Android 4.2 (API 17)** para tablet antigua (1 GB RAM, 8 GB almacenamiento).

---

## 1. Arquitectura

```
┌─────────────────────────────────────────────────────────────────┐
│                        PC (Windows)                             │
│  ┌──────────────────┐     ┌────────────────────────────────┐   │
│  │ LibreHardware    │────▶│ API.py (HTTP/JSON Server)      │   │
│  │ Monitor (LHM)    │     │  - GET  /api/metrics           │   │
│  │  Puerto 8085     │     │  - POST /api/action            │   │
│  └──────────────────┘     │  - POST /api/power             │   │
│                           │  - POST /api/input             │   │
│                           │  - Puerto configurable (8765)  │   │
│                           └──────────────┬─────────────────┘   │
└─────────────────────────────────────────┼───────────────────────┘
                                          │ LAN (Wi-Fi / Ethernet)
                                          ▼
┌─────────────────────────────────────────────────────────────────┐
│                    Tablet Android 4.2                           │
│  ┌──────────────────────────────────────────────────────────┐  │
│  │ MainActivity (Java, API 17)                              │  │
│  │  - 4 Pestañas: Temps | Ventiladores/Uso | Energía | Touchpad  │
│  │  - IP/Puerto guardados en SharedPreferences              │  │
│  │  - Polling 2-5s (pausable) en hilo de fondo              │  │
│  │  - UI táctil: botones ≥ 48dp, textos grandes             │  │
│  │  - Timeouts 2s conect / 2.5s lectura, sin keep-alive     │  │
│  │  - Touchpad con bloqueo de scroll (requestDisallowIntercept)│ │
│  └──────────────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────────────┘
```

**Flujo de datos:**
1. LHM expone `http://127.0.0.1:8085/data.json` (JSON con árbol de sensores).
2. `API.py` consulta LHM, parsea temperaturas/ventiladores/uso/voltajes, cachea 0.7 s y sirve en `http://<IP_PC>:8765`.
3. App Android consulta periódicamente `/api/metrics` y permite control total del PC.

---

## 2. Lado PC – `API.py`

### Requisitos
- **Python 3.8+** (probado en 3.10/3.11)
- **LibreHardwareMonitor** ejecutándose con **Remote Web Server** activado (puerto 8085 por defecto).
  - Abre LHM → *Options* → *Remote Web Server* → *Enabled*, puerto 8085.
  - Verifica en navegador: `http://127.0.0.1:8085/data.json` debe devolver JSON.
- **Firewall de Windows**: permitir entrada en puerto **8765** (TCP) para la red local.

### Variables de entorno (opcionales)
| Variable | Defecto | Descripción |
|----------|---------|-------------|
| `MONITOR_HOST` | `0.0.0.0` | Interfaz de escucha (0.0.0.0 = todas) |
| `MONITOR_PORT` | `8765` | Puerto HTTP del agente |
| `LHM_DATA_URL` | `http://127.0.0.1:8085/data.json` | Endpoint JSON de LHM |
| `MONITOR_TOKEN` | *(vacío)* | Token opcional; si se define, la app debe enviar header `X-Monitor-Token` |

### Ejecución
```bash
# Opción 1: directa
python API.py

# Opción 2: con variables de entorno (PowerShell)
$env:MONITOR_PORT="8765"; $env:LHM_DATA_URL="http://127.0.0.1:8085/data.json"; python API.py

# Opción 3: como servicio (NSSM / Task Scheduler) para arranque automático
```

### Endpoints
| Método | Ruta | Descripción |
|--------|------|-------------|
| `GET` | `/api/health` | Health check simple (`{"status":"ok"}`) |
| `GET` | `/api/metrics` | JSON completo: temps, fans, usage, voltages, sensors |
| `POST` | `/api/action` | Acciones unificadas: refresh, ping, power, input |
| `POST` | `/api/power` | Solo energía: shutdown, restart, sleep, hibernate, cancel_shutdown, wol |
| `POST` | `/api/input` | Solo input: mouse_move, mouse_click, key_press, text_input |

### Ejemplo de respuesta `/api/metrics`
```json
{
  "host": "DESKTOP-ABC123",
  "os": "Windows",
  "timestamp": 1702567200,
  "poll_count": 42,
  "last_action": "refresh",
  "last_action_ts": 1702567195,
  "source": "librehardwaremonitor",
  "cpu_temp_c": 52.3,
  "gpu_temp_c": 44.1,
  "disk_temp_c": 36.8,
  "mobo_temp_c": 38.2,
  "cpu_fan_rpm": 1350,
  "gpu_fan_rpm": 1100,
  "sys_fan_rpm": 800,
  "cpu_usage_pct": 25.3,
  "gpu_usage_pct": 12.1,
  "mem_usage_pct": 42.7,
  "cpu_voltage_v": 1.12,
  "gpu_voltage_v": 0.95,
  "sensors": [
    {"name": "CPU Package", "value": 52.3, "unit": "°C", "type": "temperature"},
    {"name": "GPU Core", "value": 44.1, "unit": "°C", "type": "temperature"},
    {"name": "CPU Fan", "value": 1350, "unit": "RPM", "type": "fan"},
    {"name": "GPU Fan", "value": 1100, "unit": "RPM", "type": "fan"},
    {"name": "CPU Total", "value": 25.3, "unit": "%", "type": "usage"},
    {"name": "Memory", "value": 42.7, "unit": "%", "type": "usage"},
    {"name": "CPU Vcore", "value": 1.12, "unit": "V", "type": "voltage"}
  ]
}
```

> **Nota:** Si LHM no está disponible, `API.py` devuelve datos **simulados** (`"source":"simulated"`) para probar conectividad LAN sin hardware.

---

## 3. Lado Android – App nativa (API 17)

### Características clave
- **minSdkVersion 17** (Android 4.2 Jelly Bean), **targetSdkVersion 34**.
- **Java 8 compatible** (sin lambdas, *anonymous classes*).
- **Cero dependencias externas** → APK ~ 32 KB, ideal para 1 GB RAM / 8 GB almacenamiento.
- **UI táctil**: botones 48–52 dp, `ScrollView`, `LinearLayout`, colores de contraste alto, tema Holo.
- **Red robusta**: timeouts 2/2.5 s, `Connection: close`, sin keep-alive, límite 64 KB respuesta.
- **Persistencia**: IP, puerto e intervalo en `SharedPreferences`.
- **Ciclo de vida limpio**: `onPause` cancela polling, `onDestroy` apaga executor.

### 4 Pestañas principales

#### 🌡️ **Temps** (Temperaturas principales)
- CPU, GPU, Disco, Placa madre — texto 22–26 sp, color según umbral (≥80°C rojo, ≥65°C amarillo, <65°C verde).

#### 💨 **Ventiladores / Uso % / Voltajes**
- **Ventiladores**: CPU Fan, GPU Fan, Sistema Fan (RPM con color: <800 amarillo, >2000 rojo).
- **Uso %**: CPU, GPU, RAM (color: ≥80% rojo, ≥50% amarillo, <50% verde).
- **Voltajes**: CPU Vcore, GPU Vcore (azul).

#### ⚡ **Energía** (Control de energía PC)
- **Suspender** → `rundll32.exe powrprof.dll,SetSuspendState`
- **Hibernar** → `shutdown /h`
- **Reiniciar (10s)** → `shutdown /r /t 10`
- **Apagar (10s)** → `shutdown /s /t 10`
- **Cancelar apagado/reinicio** → `shutdown /a`
- **Wake-on-LAN** → envía magic packet desde la app (pendiente implementación PC-side)
- ⚠️ Advertencia visual: acciones irreversibles.

#### 🖱️ **Touchpad / Teclado remoto**
- **Área touchpad** (200dp alto): arrastrar mueve ratón relativo (factor ×3).
- **Botones mouse**: Click Izq / Click Der.
- **Teclas rápidas**: Ctrl+C, Ctrl+V, Enter, Alt+Tab, ⊞ Win, Esc, Ctrl+Alt+Del, Admin Tareas.
- **Entrada de texto**: `EditText` + botón "Enviar texto" → `SendKeys` en PC.

### Estructura del proyecto
```
Android/
├── app/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   ├── java/com/local/pctempmonitor/MainActivity.java
│   │   └── res/layout/activity_main.xml
│   ├── build.gradle
│   └── proguard-rules.pro
├── build.gradle
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── gradlew / gradlew.bat
├── settings.gradle
├── build_and_install.bat / .ps1   # Compila + instala en 1 paso
└── build_apk.bat / .ps1           # Solo compila
```

### Permisos (`AndroidManifest.xml`)
```xml
<uses-permission android:name="android.permission.INTERNET" />
<application
    android:allowBackup="false"
    android:label="Monitor PC LAN"
    android:theme="@android:style/Theme.Holo"
    android:usesCleartextTraffic="true"   <!-- HTTP plano en LAN -->
    ... >
```

### Layout principal (`activity_main.xml`)
- `ScrollView` → `LinearLayout` vertical con padding 16dp.
- Cabecera + estado.
- Fila IP/Puerto (`EditText` 48dp) + botón *Guardar*.
- **Barra de tabs** (4 botones con selector drawable).
- Controles: *Refrescar*, *Pausar/Reanudar*, *Intervalo*, *Ping/Forzar PC*.
- 4 vistas alternables (visibility GONE/VISIBLE): Temps, FansUsage, Power, Input.
- Detalles finales: host, origen, contador, último acción, lista sensores.

---

## 4. Compilación, instalación y prueba

### Prerrequisitos
- **JDK 21** (Gradle 8.14 lo requiere; Java 24/25 NO soportados).
- **Android SDK** con `platforms/android-34` (targetSdk 34) y `build-tools` 34+.
- `ANDROID_HOME` / `ANDROID_SDK_ROOT` apuntando al SDK.
- Dispositivo/emulador Android 4.2+ con **depuración USB** activada.

### Compilar APK (debug)
```bash
cd Android
# Linux/macOS
./gradlew assembleDebug
# Windows PowerShell
.\gradlew.bat assembleDebug
```
Salida: `app/build/outputs/apk/debug/app-debug.apk` (~32 KB).

### Instalar por ADB
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
# O reinstalar limpio:
adb uninstall com.local.pctempmonitor && adb install app/build/outputs/apk/debug/app-debug.apk
```

### Scripts todo-en-uno (Windows)
```cmd
# Compila + desinstala versión anterior + instala
build_and_install.bat

# Solo compila
build_apk.bat
```
> Los `.bat`/.`ps1` detectan Java 21 automáticamente y cambian a su propio directorio (ejecutables desde cualquier ruta).

### Probar en la tablet
1. **En la PC**: ejecuta `python API.py` (o `.\run_agent.ps1 -OpenFirewall`) y anota la IP LAN (ej. `192.168.1.50`).
2. **En la tablet**: abre la app *Monitor PC LAN*.
3. En *IP PC* pon la IP de la PC, *Puerto* `8765`, pulsa **Guardar IP y puerto**.
4. Pulsa **Refrescar** → deberían aparecer temperaturas.
5. Navega por las 4 tabs: **Temps**, **Ventiladores/Uso**, **Energía**, **Touchpad**.
6. Prueba **Pausar/Reanudar**, **Intervalo** (2/3/5 s) y **Ping/Forzar PC**.

### Ver logs en tiempo real
```bash
# Windows
adb logcat -s "MainActivity" "*:W" | findstr /i "temp monitor"
# Linux/macOS
adb logcat | grep -i -e "MainActivity" -e "temp" -e "monitor"
```

---

## 5. Solución de problemas frecuentes

| Síntoma | Causa probable | Solución |
|---------|----------------|----------|
| `Connection refused` / timeout | Firewall Windows bloquea puerto 8765 | `netsh advfirewall firewall add rule name="PC Temp Monitor" dir=in action=allow protocol=TCP localport=8765` |
| `HTTP 401 Unauthorized` | `MONITOR_TOKEN` definido en PC pero app no lo envía | Quita el token en PC o añade header en app (ver código) |
| `Sin conexión: Failed to connect` | IP errónea, PC en otra red, LHM parado | Verifica `ping <IP_PC>` y `curl http://<IP_PC>:8765/api/health` desde PC |
| App crashea al rotar | `onDestroy` mata executor pero `onCreate` recrea vistas | El código ya maneja `isDestroyedFlag` y `requestInFlight`; si persiste, revisa `logcat` |
| LHM no detecta sensores | Drivers faltantes (ej. GPU NVIDIA sin `nvidia-smi`) | Instala drivers completos; LHM requiere WMI/WinRing0 acceso |
| Touchpad hace scroll en vez de mover ratón | ScrollView intercepta toque | Ya fix: `requestDisallowInterceptTouchEvent(true)` en `onTouch` |
| Ventiladores no centrados | LinearLayout sin gravity | Ya fix: `android:gravity="center"` en `viewFansUsage` |

---

## 6. Estado de extensiones (implementadas / pendientes)

### ✅ **YA IMPLEMENTADAS** (movidas de "futuras" a "hechas")

| Feature | Ubicación | Detalles |
|---------|-----------|----------|
| **Métricas extra: ventiladores (RPM)** | `API.py` + `MainActivity` tab FansUsage | CPU/GPU/System fan RPM con colores |
| **Métricas extra: uso CPU/GPU/RAM %** | `API.py` + `MainActivity` tab FansUsage | CPU/GPU/Memory usage % con colores |
| **Métricas extra: voltajes** | `API.py` + `MainActivity` tab FansUsage | CPU Vcore, GPU Vcore |
| **Autenticación token** | `API.py` (header `X-Monitor-Token`) | Backend listo; **falta UI en app** (campo token + envío header) |
| **Control de energía PC** | `API.py` `/api/power` + `MainActivity` tab Power | Sleep, Hibernate, Restart, Shutdown, Cancel, WOL |
| **Control input remoto (ratón/teclado)** | `API.py` `/api/input` + `MainActivity` tab Input | Touchpad, clicks, hotkeys, text input |
| **Tabs navegación** | `activity_main.xml` + `MainActivity` | 4 tabs con drawables selector |
| **Persistencia intervalo/IP/puerto** | `SharedPreferences` | Ya implementado |

### 🔄 **EN PROGRESO / PARCIAL**

| Feature | Estado | Queda por hacer |
|---------|--------|-----------------|
| **Autenticación token en app** | Backend ✅, Frontend ❌ | Añadir `EditText` token en UI + header `X-Monitor-Token` en `executeHttp` |
| **Wake-on-LAN real** | UI ✅, PC-side ❌ | Implementar envío magic packet en `execute_power_action("wol")` |

### 📋 **PENDIENTES (futuras reales)**

- **Notificación persistente** (Android 4.2+): `NotificationCompat` + `startForeground` para mantener polling con pantalla apagada.
- **Discovery automático**: UDP broadcast/mDNS para que la app encuentre la PC sin teclear IP.
- **Gráficas históricas**: `ArrayList` circular en memoria + `Canvas` simple (sin librerías externas).
- **Configuración token en UI**: Campo para `MONITOR_TOKEN` + toggle "Usar autenticación".

---

## 7. Ideas nuevas (para evaluar)

> *Añadidas al final para consideración futura. No bloquean release actual.*

- **Modo "Kiosk" / Launcher**: `android:launchMode="singleTask"` + `HOME` category para que la tablet arranque directo en la app (tableta dedicada).
- **Widget pantalla de bloqueo** (Android 4.2+): `AppWidgetProvider` mostrando CPU/GPU temp sin desbloquear.
- **Comandos personalizables**: JSON de acciones en `SharedPreferences` → botones dinámicos en tab Power/Input.
- **Tema oscuro/claro automático**: `AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM` (requiere AppCompat).
- **Exportar logs CSV**: Botón "Exportar" → escribe CSV en `Downloads/` con timestamp, temps, fans, usage.
- **MQTT bridge**: Publicar `/api/metrics` a broker MQTT local para integración Home Assistant / Node-RED.
- **TLS/HTTPS local**: `SSLServerSocket` + certificado auto-firmado + `network_security_config.xml` para LAN "zero trust".
- **Soporte multi-PC**: Dropdown en app para cambiar entre varios agentes guardados.
- **Vibración háptica**: `Vibrator` en clicks touchpad/botones para feedback táctil.
- **Accesibilidad**: `contentDescription` en todos los botones, `TalkBack` friendly.

---

## 8. Licencia

Código de ejemplo, uso libre para fines personales/educativos. Incluye *LibreHardwareMonitor* (MPL-2.0) en carpeta `LibreHardwareMonitor/` solo para referencia; el agente Python se comunica con LHM vía HTTP, no lo enlaza.