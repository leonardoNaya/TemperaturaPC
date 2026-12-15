#!/usr/bin/env python3
"""Servidor HTTP/JSON liviano de temperaturas de PC para LAN."""

import json
import os
import platform
import random
import re
import socket
import subprocess
import threading
import time
from http.server import BaseHTTPRequestHandler, HTTPServer
from socketserver import ThreadingMixIn
from urllib.error import URLError
from urllib.request import urlopen

HOST = os.environ.get("MONITOR_HOST", "0.0.0.0")
PORT = int(os.environ.get("MONITOR_PORT", "8765"))
LHM_URL = os.environ.get("LHM_DATA_URL", "http://127.0.0.1:8085/data.json")
# Opcional: si lo definis, la app debe enviar el header X-Monitor-Token.
API_TOKEN = os.environ.get("MONITOR_TOKEN", "").strip()

TEMP_PATTERN = re.compile(r"(-?\d+(?:[.,]\d+)?)\s*°?\s*C", re.IGNORECASE)
FAN_PATTERN = re.compile(r"(-?\d+(?:[.,]\d+)?)\s*RPM", re.IGNORECASE)
VOLT_PATTERN = re.compile(r"(-?\d+(?:[.,]\d+)?)\s*V", re.IGNORECASE)
USAGE_PATTERN = re.compile(r"(-?\d+(?:[.,]\d+)?)\s*%", re.IGNORECASE)

_state_lock = threading.Lock()
_state = {
    "poll_count": 0,
    "last_action": "none",
    "last_action_ts": None,
    "cached_metrics": None,
    "cached_at": 0.0,
}


class ThreadedHTTPServer(ThreadingMixIn, HTTPServer):
    daemon_threads = True
    allow_reuse_address = True


def _parse_temp_celsius(raw_value):
    if not raw_value:
        return None
    match = TEMP_PATTERN.search(str(raw_value))
    if not match:
        return None
    try:
        return round(float(match.group(1).replace(",", ".")), 1)
    except ValueError:
        return None


def _parse_fan_rpm(raw_value):
    if not raw_value:
        return None
    match = FAN_PATTERN.search(str(raw_value))
    if not match:
        return None
    try:
        return int(float(match.group(1).replace(",", ".")))
    except ValueError:
        return None


def _parse_voltage(raw_value):
    if not raw_value:
        return None
    match = VOLT_PATTERN.search(str(raw_value))
    if not match:
        return None
    try:
        return round(float(match.group(1).replace(",", ".")), 2)
    except ValueError:
        return None


def _parse_usage(raw_value):
    if not raw_value:
        return None
    match = USAGE_PATTERN.search(str(raw_value))
    if not match:
        return None
    try:
        return round(float(match.group(1).replace(",", ".")), 1)
    except ValueError:
        return None


def _walk_lhm_nodes(node, path_parts, collected):
    text = str(node.get("Text", "")).strip()
    next_path = path_parts + ([text] if text else [])
    sensor_id = str(node.get("SensorId", "")).lower()
    value_str = str(node.get("Value", ""))

    # Temperaturas
    if "/temperature/" in sensor_id or value_str.endswith("°C"):
        temp_c = _parse_temp_celsius(value_str)
        if temp_c is not None:
            collected.append({
                "type": "temperature",
                "label": " / ".join(next_path[-2:]) if len(next_path) >= 2 else text,
                "path": " > ".join(next_path).lower(),
                "sensor_id": sensor_id,
                "value": temp_c,
                "unit": "°C",
            })

    # Ventiladores (RPM)
    elif "/fan/" in sensor_id or value_str.endswith("RPM"):
        rpm = _parse_fan_rpm(value_str)
        if rpm is not None:
            collected.append({
                "type": "fan",
                "label": " / ".join(next_path[-2:]) if len(next_path) >= 2 else text,
                "path": " > ".join(next_path).lower(),
                "sensor_id": sensor_id,
                "value": rpm,
                "unit": "RPM",
            })

    # Voltajes
    elif "/voltage/" in sensor_id or value_str.endswith("V"):
        volt = _parse_voltage(value_str)
        if volt is not None:
            collected.append({
                "type": "voltage",
                "label": " / ".join(next_path[-2:]) if len(next_path) >= 2 else text,
                "path": " > ".join(next_path).lower(),
                "sensor_id": sensor_id,
                "value": volt,
                "unit": "V",
            })

    # Uso % (CPU, GPU, memoria, etc.)
    elif "/load/" in sensor_id or value_str.endswith("%"):
        usage = _parse_usage(value_str)
        if usage is not None:
            collected.append({
                "type": "usage",
                "label": " / ".join(next_path[-2:]) if len(next_path) >= 2 else text,
                "path": " > ".join(next_path).lower(),
                "sensor_id": sensor_id,
                "value": usage,
                "unit": "%",
            })

    for child in node.get("Children", []):
        _walk_lhm_nodes(child, next_path, collected)


def _pick_first(collected, type_filter, keywords, exclude=()):
    for item in collected:
        if item["type"] != type_filter:
            continue
        haystack = item["path"] + " " + item["sensor_id"]
        if any(bad in haystack for bad in exclude):
            continue
        if any(word in haystack for word in keywords):
            return item
    return None


def _pick_all(collected, type_filter, keywords=(), exclude=()):
    result = []
    for item in collected:
        if item["type"] != type_filter:
            continue
        haystack = item["path"] + " " + item["sensor_id"]
        if any(bad in haystack for bad in exclude):
            continue
        if not keywords or any(word in haystack for word in keywords):
            result.append(item)
    return result


def read_lhm_sensors():
    """Lee sensores reales desde LibreHardwareMonitor Remote Web Server."""
    with urlopen(LHM_URL, timeout=1.2) as resp:
        payload = json.loads(resp.read().decode("utf-8", errors="replace"))

    collected = []
    _walk_lhm_nodes(payload, [], collected)
    if not collected:
        return None

    # Temperaturas principales
    cpu_temp = _pick_first(collected, "temperature",
        ("cpu package", "tctl", "tdie", "cpu core", "/cpu/", "intelcpu", "amdcpu"),
        exclude=("distance", "limit"))
    gpu_temp = _pick_first(collected, "temperature",
        ("gpu core", "gpu hot spot", "/gpu", "nvidia", "radeon"))
    disk_temp = _pick_first(collected, "temperature",
        ("/nvme/", "/hdd/", "/ssd/", "drive", "disk", "composite"))
    mobo_temp = _pick_first(collected, "temperature",
        ("motherboard", "mainboard", "/lpc/", "system", "chipset", "pch"),
        exclude=("cpu", "gpu"))

    # Ventiladores principales
    cpu_fan = _pick_first(collected, "fan", ("cpu fan", "/cpu/", "cpu_fan"))
    gpu_fan = _pick_first(collected, "fan", ("gpu fan", "/gpu/", "gpu_fan"))
    sys_fan = _pick_first(collected, "fan", ("system fan", "chassis fan", "/fan/", "sys_fan"))

    # Uso %
    cpu_usage = _pick_first(collected, "usage", ("cpu total", "cpu package", "/cpu/"))
    gpu_usage = _pick_first(collected, "usage", ("gpu core", "/gpu/", "gpu usage"))
    mem_usage = _pick_first(collected, "usage", ("memory", "ram", "/memory/"))

    # Voltajes principales
    cpu_volt = _pick_first(collected, "voltage", ("cpu core", "vcore", "/cpu/"))
    gpu_volt = _pick_first(collected, "voltage", ("gpu core", "/gpu/"))

    # Todos los sensores para lista detallada (máx 20)
    all_sensors = [
        {"name": s["label"], "value": s["value"], "unit": s["unit"], "type": s["type"]}
        for s in collected[:20]
    ]

    return {
        "source": "librehardwaremonitor",
        # Temperaturas
        "cpu_temp_c": cpu_temp["value"] if cpu_temp else None,
        "gpu_temp_c": gpu_temp["value"] if gpu_temp else None,
        "disk_temp_c": disk_temp["value"] if disk_temp else None,
        "mobo_temp_c": mobo_temp["value"] if mobo_temp else None,
        # Ventiladores
        "cpu_fan_rpm": cpu_fan["value"] if cpu_fan else None,
        "gpu_fan_rpm": gpu_fan["value"] if gpu_fan else None,
        "sys_fan_rpm": sys_fan["value"] if sys_fan else None,
        # Uso %
        "cpu_usage_pct": cpu_usage["value"] if cpu_usage else None,
        "gpu_usage_pct": gpu_usage["value"] if gpu_usage else None,
        "mem_usage_pct": mem_usage["value"] if mem_usage else None,
        # Voltajes
        "cpu_voltage_v": cpu_volt["value"] if cpu_volt else None,
        "gpu_voltage_v": gpu_volt["value"] if gpu_volt else None,
        # Lista completa
        "sensors": all_sensors,
    }


def read_simulated_sensors():
    """Fallback para probar conectividad LAN cuando no hay daemon de sensores."""
    base = time.time()
    return {
        "source": "simulated",
        "cpu_temp_c": round(48.0 + 4.0 * (0.5 + 0.5 * random.random()) + (base % 3), 1),
        "gpu_temp_c": round(41.0 + 3.5 * random.random(), 1),
        "disk_temp_c": round(35.0 + 1.5 * random.random(), 1),
        "mobo_temp_c": round(37.0 + 1.0 * random.random(), 1),
        "cpu_fan_rpm": 1200 + int(800 * random.random()),
        "gpu_fan_rpm": 800 + int(600 * random.random()),
        "sys_fan_rpm": 600 + int(400 * random.random()),
        "cpu_usage_pct": round(10.0 + 30.0 * random.random(), 1),
        "gpu_usage_pct": round(5.0 + 20.0 * random.random(), 1),
        "mem_usage_pct": round(30.0 + 20.0 * random.random(), 1),
        "cpu_voltage_v": round(1.1 + 0.1 * random.random(), 2),
        "gpu_voltage_v": round(0.9 + 0.1 * random.random(), 2),
        "sensors": [
            {"name": "CPU Package (demo)", "value": 51.2, "unit": "°C", "type": "temperature"},
            {"name": "GPU Core (demo)", "value": 42.8, "unit": "°C", "type": "temperature"},
            {"name": "CPU Fan (demo)", "value": 1350, "unit": "RPM", "type": "fan"},
            {"name": "GPU Fan (demo)", "value": 1100, "unit": "RPM", "type": "fan"},
            {"name": "CPU Usage (demo)", "value": 25.3, "unit": "%", "type": "usage"},
            {"name": "Memory Usage (demo)", "value": 42.1, "unit": "%", "type": "usage"},
        ],
    }


def collect_metrics(force_fresh=False):
    now = time.time()
    with _state_lock:
        cached = _state["cached_metrics"]
        if not force_fresh and cached is not None and (now - _state["cached_at"]) < 0.7:
            return dict(cached)

    try:
        reading = read_lhm_sensors()
    except (URLError, OSError, ValueError):
        reading = None

    if reading is None:
        reading = read_simulated_sensors()

    with _state_lock:
        _state["poll_count"] += 1
        data = {
            "host": socket.gethostname(),
            "os": platform.system(),
            "timestamp": int(now),
            "poll_count": _state["poll_count"],
            "last_action": _state["last_action"],
            "last_action_ts": _state["last_action_ts"],
        }
        data.update(reading)
        _state["cached_metrics"] = data
        _state["cached_at"] = now
        return dict(data)


def execute_power_action(action):
    """Ejecuta acciones de energía en Windows."""
    try:
        if action == "shutdown":
            subprocess.run(["shutdown", "/s", "/t", "10", "/c", "Remote shutdown from tablet"], check=True)
            return "Apagado programado en 10s"
        elif action == "restart":
            subprocess.run(["shutdown", "/r", "/t", "10", "/c", "Remote restart from tablet"], check=True)
            return "Reinicio programado en 10s"
        elif action == "sleep":
            subprocess.run(["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"], check=True)
            return "Suspensión iniciada"
        elif action == "hibernate":
            subprocess.run(["shutdown", "/h"], check=True)
            return "Hibernación iniciada"
        elif action == "cancel_shutdown":
            subprocess.run(["shutdown", "/a"], check=True)
            return "Apagado/reinicio cancelado"
        elif action == "wol":
            # Wake-on-LAN se maneja desde la app enviando magic packet
            return "WOL: envía magic packet desde la app"
        return "Acción desconocida"
    except subprocess.CalledProcessError as e:
        return f"Error ejecutando {action}: {e}"


def execute_input_action(action, params):
    """Ejecuta acciones de input (ratón/teclado) via PowerShell."""
    try:
        if action == "mouse_move":
            x = int(params.get("x", 0))
            y = int(params.get("y", 0))
            # Relative move via PowerShell
            ps_cmd = f"Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.Cursor]::Position = New-Object System.Drawing.Point({x}, {y})"
            subprocess.run(["powershell", "-Command", ps_cmd], check=True, capture_output=True)
            return f"Mouse movido a ({x}, {y})"

        elif action == "mouse_click":
            btn = params.get("button", "left")  # left, right, middle
            ps_map = {"left": "Click", "right": "RightClick", "middle": "MiddleClick"}
            ps_cmd = f"Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.Control]::MouseButtons = '{ps_map.get(btn, 'Click')}'"
            # Simular click via SendKeys workaround
            ps_cmd = f"Add-Type -AssemblyName Microsoft.VisualBasic; [Microsoft.VisualBasic.Interaction]::CallByName([System.Windows.Forms.Cursor], 'Position', 0)"
            subprocess.run(["powershell", "-Command", f"Add-Type -AssemblyName System.Windows.Forms; $pt = [System.Windows.Forms.Cursor]::Position; Add-Type -MemberDefinition '[DllImport(\"user32.dll\")] public static extern void mouse_event(int dwFlags, int dx, int dy, int cButtons, int dwExtraInfo);' -Name Win32 -Namespace PInvoke; [PInvoke.Win32]::mouse_event(0x0002, 0, 0, 0, 0); [PInvoke.Win32]::mouse_event(0x0004, 0, 0, 0, 0)"], check=True, capture_output=True)
            return f"Click {btn}"

        elif action == "key_press":
            keys = params.get("keys", "")
            # Usar SendKeys via PowerShell
            ps_cmd = f"Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('{keys}')"
            subprocess.run(["powershell", "-Command", ps_cmd], check=True, capture_output=True)
            return f"Teclas enviadas: {keys}"

        elif action == "text_input":
            text = params.get("text", "")
            ps_cmd = f"Add-Type -AssemblyName System.Windows.Forms; [System.Windows.Forms.SendKeys]::SendWait('{text}')"
            subprocess.run(["powershell", "-Command", ps_cmd], check=True, capture_output=True)
            return f"Texto enviado: {text[:20]}..."

        return "Acción input desconocida"
    except subprocess.CalledProcessError as e:
        return f"Error input {action}: {e.stderr.decode() if e.stderr else e}"


class MonitorHandler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        print("[%s] %s - %s" % (time.strftime("%H:%M:%S"), self.address_string(), fmt % args))

    def _is_authorized(self):
        if not API_TOKEN:
            return True
        return self.headers.get("X-Monitor-Token", "").strip() == API_TOKEN

    def _send_json(self, status_code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(status_code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if not self._is_authorized():
            self._send_json(401, {"error": "unauthorized"})
            return

        path = self.path.split("?", 1)[0]
        if path == "/api/metrics":
            self._send_json(200, collect_metrics(force_fresh=False))
        elif path == "/api/health":
            self._send_json(200, {"status": "ok", "host": socket.gethostname()})
        else:
            self._send_json(404, {"error": "not_found"})

    def do_POST(self):
        if not self._is_authorized():
            self._send_json(401, {"error": "unauthorized"})
            return

        path = self.path.split("?", 1)[0]

        try:
            length = min(int(self.headers.get("Content-Length", "0")), 8192)
        except ValueError:
            length = 0
        raw = self.rfile.read(length) if length > 0 else b"{}"
        try:
            payload = json.loads(raw.decode("utf-8"))
        except ValueError:
            self._send_json(400, {"error": "invalid_json"})
            return

        # Endpoint /api/action - acciones varias
        if path == "/api/action":
            action = str(payload.get("action", "")).strip().lower()
            allowed_actions = ["refresh", "ping", "shutdown", "restart", "sleep", "hibernate", "cancel_shutdown",
                              "mouse_move", "mouse_click", "key_press", "text_input"]
            if action not in allowed_actions:
                self._send_json(400, {"error": "unsupported_action", "allowed": allowed_actions})
                return

            now = int(time.time())
            with _state_lock:
                _state["last_action"] = action
                _state["last_action_ts"] = now

            # Acciones de energía
            if action in ("shutdown", "restart", "sleep", "hibernate", "cancel_shutdown"):
                msg = execute_power_action(action)
                self._send_json(200, {"ok": True, "action": action, "message": msg})
                return

            # Acciones de input (ratón/teclado)
            if action in ("mouse_move", "mouse_click", "key_press", "text_input"):
                msg = execute_input_action(action, payload.get("params", {}))
                self._send_json(200, {"ok": True, "action": action, "message": msg})
                return

            # refresh / ping
            metrics = collect_metrics(force_fresh=(action == "refresh"))
            self._send_json(200, {
                "ok": True,
                "action": action,
                "message": "Accion '%s' ejecutada en %s" % (action, metrics["host"]),
                "metrics": metrics,
            })
            return

        # Endpoint /api/power - solo energía (más limpio)
        elif path == "/api/power":
            action = str(payload.get("action", "")).strip().lower()
            allowed = ["shutdown", "restart", "sleep", "hibernate", "cancel_shutdown", "wol"]
            if action not in allowed:
                self._send_json(400, {"error": "unsupported_action", "allowed": allowed})
                return

            msg = execute_power_action(action)
            self._send_json(200, {"ok": True, "action": action, "message": msg})
            return

        # Endpoint /api/input - solo input
        elif path == "/api/input":
            action = str(payload.get("action", "")).strip().lower()
            allowed = ["mouse_move", "mouse_click", "key_press", "text_input"]
            if action not in allowed:
                self._send_json(400, {"error": "unsupported_action", "allowed": allowed})
                return

            msg = execute_input_action(action, payload.get("params", {}))
            self._send_json(200, {"ok": True, "action": action, "message": msg})
            return

        else:
            self._send_json(404, {"error": "not_found"})


if __name__ == "__main__":
    server = ThreadedHTTPServer((HOST, PORT), MonitorHandler)
    print("Escuchando en http://%s:%d (fuente LHM: %s)" % (HOST, PORT, LHM_URL))
    print("Endpoints:")
    print("  GET  /api/health")
    print("  GET  /api/metrics")
    print("  POST /api/action   {action: refresh|ping|shutdown|restart|sleep|hibernate|cancel_shutdown|mouse_move|mouse_click|key_press|text_input}")
    print("  POST /api/power    {action: shutdown|restart|sleep|hibernate|cancel_shutdown|wol}")
    print("  POST /api/input    {action: mouse_move|mouse_click|key_press|text_input, params: {...}}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nDetenido.")
    finally:
        server.server_close()