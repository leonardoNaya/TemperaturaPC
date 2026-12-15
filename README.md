# PC Temperature Monitor → Android 4.2 Tablet

Solución completa de monitor remoto de temperaturas: **Agente en PC (Windows)** + **App nativa Android 4.2 (API 17)** para tablet antigua (1 GB RAM, 8 GB almacenamiento).

---

## 1. Arquitectura

```
┌─────────────────────────────────────────────────────────────────┐
│                        PC (Windows)                             │
│  ┌──────────────────┐     ┌────────────────────────────────┐   │
│  │ LibreHardware    │────▶│ API.py (HTTP/JSON Server)      │   │
│  │ Monitor (LHM)    │     │  - GET  /api/metrics           │   │
│  │  Puerto 8085     │     │  - POST /api/action            │   │
│  └──────────────────┘     │  - Puerto configurable (8765)  │   │
│                           └──────────────┬─────────────────┘   │
└─────────────────────────────────────────┼───────────────────────┘
                                          │ LAN (Wi-Fi / Ethernet)
                                          ▼
┌─────────────────────────────────────────────────────────────────┐
│                    Tablet Android 4.2                           │
│  ┌──────────────────────────────────────────────────────────┐  │
│  │ MainActivity (Java, API 17)                              │  │
│  │  - IP/Puerto guardados en SharedPreferences              │  │
│  │  - Polling 2-5s (pausable) en hilo de fondo              │  │
│  │  - UI táctil: botones ≥ 48dp, textos grandes             │  │
│  │  - Timeouts 2s conect / 2.5s lectura, sin keep-alive     │  │
│  └──────────────────────────────────────────────────────────┘  │
└─────────────────────────────────────────────────────────────────┘
```

**Flujo de datos:**
1. LHM expone `http://127.0.0.1:8085/data.json` (JSON con árbol de sensores).
2. `API.py` consulta LHM, parsea temperaturas (CPU/GPU/Disco/Placa), cachea 0.7 s y sirve en `http://<IP_PC>:8765/api/metrics`.
3. App Android consulta periódicamente `/api/metrics`, muestra 4 temperaturas principales + lista de sensores, y permite:
   - **Refrescar** (forzar lectura fresca)
   - **Pausar/Reanudar** polling automático
   - **Cambiar intervalo** (2 / 3 / 5 s)
   - **Ping/Forzar PC** (POST `/api/action` con `{"action":"refresh"}`)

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
| `GET` | `/api/metrics` | JSON con temperaturas + metadatos |
| `POST` | `/api/action` | Acciones: `{"action":"refresh"}` o `{"action":"ping"}` |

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
  "sensors": [
    {"name": "CPU Package", "temp_c": 52.3},
    {"name": "GPU Core", "temp_c": 44.1},
    {"name": "NVMe Disk", "temp_c": 36.8}
  ]
}
```

> **Nota:** Si LHM no está disponible, `API.py` devuelve datos **simulados** (`"source":"simulated"`) para probar conectividad LAN sin hardware.

---

## 3. Lado Android – App nativa (API 17)

### Características clave
- **minSdkVersion 17** (Android 4.2 Jelly Bean), **targetSdkVersion 22**.
- **Java 7 compatible** (sin lambdas, *anonymous classes*).
- **Cero dependencias externas** → APK ~ 1.5 MB, ideal para 1 GB RAM / 8 GB almacenamiento.
- **UI táctil**: botones 48–52 dp, `ScrollView`, `LinearLayout`, colores de contraste alto.
- **Red robusta**: timeouts 2/2.5 s, `Connection: close`, sin keep-alive, límite 64 KB respuesta.
- **Persistencia**: IP, puerto e intervalo en `SharedPreferences`.
- **Ciclo de vida limpio**: `onPause` cancela polling, `onDestroy` apaga executor.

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
└── settings.gradle
```

### Permisos (`AndroidManifest.xml`)
```xml
<uses-permission android:name="android.permission.INTERNET" />
<application
    android:usesCleartextTraffic="true"   <!-- HTTP plano en LAN -->
    android:theme="@android:style/Theme.Holo"
    ... >
```

### Layout principal (`activity_main.xml`)
- `ScrollView` → `LinearLayout` vertical.
- Cabecera + estado.
- Fila IP/Puerto (`EditText` 48dp) + botón *Guardar*.
- Controles: *Refrescar*, *Pausar/Reanudar*, *Intervalo*, *Ping/Forzar PC*.
- Tarjeta de temperaturas (CPU, GPU, Disco, Placa) con texto 22–26 sp.
- Detalles: host, origen, contador, últimos sensores.

---

## 4. Compilación, instalación y prueba

### Prerrequisitos
- **JDK 17+** (Gradle 8.5 lo requiere).
- **Android SDK** con `platforms/android-22` (para targetSdk 22) y `build-tools` 30+.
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
Salida: `app/build/outputs/apk/debug/app-debug.apk` (~1.5 MB).

### Instalar por ADB
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
# O reinstalar limpio:
adb uninstall com.local.pctempmonitor && adb install app/build/outputs/apk/debug/app-debug.apk
```

### Probar en la tablet
1. **En la PC**: ejecuta `python API.py` y anota la IP LAN (ej. `192.168.1.50`).
2. **En la tablet**: abre la app *Monitor PC LAN*.
3. En *IP PC* pon la IP de la PC, *Puerto* `8765`, pulsa **Guardar IP y puerto**.
4. Pulsa **Refrescar** → deberían aparecer temperaturas.
5. Prueba **Pausar/Reanudar**, **Intervalo** (2/3/5 s) y **Ping/Forzar PC**.

### Ver logs en tiempo real
```bash
adb logcat -s "MainActivity" "*:W" | findstr /i "temp monitor"
# o en Linux/macOS:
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

---

## 6. Extensiones futuras (opcionales)

- **Autenticación**: implementar header `X-Monitor-Token` en app (añadir campo en UI y enviarlo en `executeHttp`).
- **Métricas extra**: ventiladores (RPM), voltajes, uso CPU/GPU – ya vienen en `sensors[]`.
- **Notificación persistente** (Android 4.2+): `NotificationCompat` con `startForeground` para mantener polling con pantalla apagada.
- **Discovery automático**: UDP broadcast/mDNS para que la app encuentre la PC sin teclear IP.
- **Gráficas históricas**: `ArrayList` circular en memoria + `Canvas` simple (sin librerías externas).

---

## 7. Licencia

Código de ejemplo, uso libre para fines personales/educativos. Incluye *LibreHardwareMonitor* (MPL-2.0) en carpeta `LibreHardwareMonitor/` solo para referencia; el agente Python se comunica con LHM vía HTTP, no lo enlaza.