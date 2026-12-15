package com.local.pctempmonitor;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "pc_temp_monitor_prefs";
    private static final String KEY_HOST = "host";
    private static final String KEY_PORT = "port";
    private static final String KEY_INTERVAL_MS = "interval_ms";

    private static final String DEFAULT_HOST = "192.168.0.25";
    private static final int DEFAULT_PORT = 8765;
    private static final int[] INTERVAL_OPTIONS_MS = new int[] { 2000, 3000, 5000 };

    private static final int CONNECT_TIMEOUT_MS = 2000;
    private static final int READ_TIMEOUT_MS = 2500;
    private static final int MAX_RESPONSE_BYTES = 65536;

    private EditText etHost;
    private EditText etPort;
    private Button btnToggleAuto;
    private Button btnInterval;
    private TextView tvStatus;
    private TextView tvCpuTemp;
    private TextView tvGpuTemp;
    private TextView tvDiskTemp;
    private TextView tvMoboTemp;
    private TextView tvDetails;

    // Tabs
    private Button tabTemps;
    private Button tabFansUsage;
    private Button tabPower;
    private Button tabInput;
    private View viewTemps;
    private View viewFansUsage;
    private View viewPower;
    private View viewInput;
    private int currentTab = 0; // 0=temps, 1=fans/usage, 2=power, 3=input

    // Fans/Usage/Voltage views
    private TextView tvCpuFan;
    private TextView tvGpuFan;
    private TextView tvSysFan;
    private TextView tvCpuUsage;
    private TextView tvGpuUsage;
    private TextView tvMemUsage;
    private TextView tvCpuVoltage;
    private TextView tvGpuVoltage;

    // Power buttons
    private Button btnSleep;
    private Button btnHibernate;
    private Button btnRestart;
    private Button btnShutdown;
    private Button btnCancelShutdown;
    private Button btnWakeOnLan;

    // Input views
    private View touchpadArea;
    private Button btnMouseLeft;
    private Button btnMouseRight;
    private Button btnKeyCtrlC;
    private Button btnKeyCtrlV;
    private Button btnKeyEnter;
    private Button btnKeyAltTab;
    private Button btnKeyWin;
    private Button btnKeyEsc;
    private Button btnKeyCtrlAltDel;
    private Button btnKeyTaskMgr;
    private EditText etTextInput;
    private Button btnSendText;
    private float lastTouchX = -1;
    private float lastTouchY = -1;

    private SharedPreferences prefs;
    private Handler uiHandler;
    private ExecutorService networkExecutor;
    private final AtomicBoolean requestInFlight = new AtomicBoolean(false);
    private volatile boolean isDestroyedFlag = false;

    private boolean autoPollingEnabled = true;
    private int intervalMs = 3000;
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!autoPollingEnabled || isDestroyedFlag) {
                return;
            }
            fetchMetricsAsync(false);
            scheduleNextPoll();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Evita problemas de pool HTTP keep-alive en Android 4.2 contra servidores locales.
        System.setProperty("http.keepAlive", "false");
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        uiHandler = new Handler(Looper.getMainLooper());
        networkExecutor = Executors.newSingleThreadExecutor();

        etHost = (EditText) findViewById(R.id.etHost);
        etPort = (EditText) findViewById(R.id.etPort);
        Button btnSaveConfig = (Button) findViewById(R.id.btnSaveConfig);
        Button btnRefresh = (Button) findViewById(R.id.btnRefresh);
        btnToggleAuto = (Button) findViewById(R.id.btnToggleAuto);
        btnInterval = (Button) findViewById(R.id.btnInterval);
        Button btnRemoteAction = (Button) findViewById(R.id.btnRemoteAction);
        tvStatus = (TextView) findViewById(R.id.tvStatus);
        tvCpuTemp = (TextView) findViewById(R.id.tvCpuTemp);
        tvGpuTemp = (TextView) findViewById(R.id.tvGpuTemp);
        tvDiskTemp = (TextView) findViewById(R.id.tvDiskTemp);
        tvMoboTemp = (TextView) findViewById(R.id.tvMoboTemp);
        tvDetails = (TextView) findViewById(R.id.tvDetails);

        // Tabs
        tabTemps = (Button) findViewById(R.id.tabTemps);
        tabFansUsage = (Button) findViewById(R.id.tabFansUsage);
        tabPower = (Button) findViewById(R.id.tabPower);
        tabInput = (Button) findViewById(R.id.tabInput);
        viewTemps = findViewById(R.id.viewTemps);
        viewFansUsage = findViewById(R.id.viewFansUsage);
        viewPower = findViewById(R.id.viewPower);
        viewInput = findViewById(R.id.viewInput);

        // Fans/Usage/Voltage
        tvCpuFan = (TextView) findViewById(R.id.tvCpuFan);
        tvGpuFan = (TextView) findViewById(R.id.tvGpuFan);
        tvSysFan = (TextView) findViewById(R.id.tvSysFan);
        tvCpuUsage = (TextView) findViewById(R.id.tvCpuUsage);
        tvGpuUsage = (TextView) findViewById(R.id.tvGpuUsage);
        tvMemUsage = (TextView) findViewById(R.id.tvMemUsage);
        tvCpuVoltage = (TextView) findViewById(R.id.tvCpuVoltage);
        tvGpuVoltage = (TextView) findViewById(R.id.tvGpuVoltage);

        // Power buttons
        btnSleep = (Button) findViewById(R.id.btnSleep);
        btnHibernate = (Button) findViewById(R.id.btnHibernate);
        btnRestart = (Button) findViewById(R.id.btnRestart);
        btnShutdown = (Button) findViewById(R.id.btnShutdown);
        btnCancelShutdown = (Button) findViewById(R.id.btnCancelShutdown);
        btnWakeOnLan = (Button) findViewById(R.id.btnWakeOnLan);

        // Input views
        touchpadArea = findViewById(R.id.touchpadArea);
        btnMouseLeft = (Button) findViewById(R.id.btnMouseLeft);
        btnMouseRight = (Button) findViewById(R.id.btnMouseRight);
        btnKeyCtrlC = (Button) findViewById(R.id.btnKeyCtrlC);
        btnKeyCtrlV = (Button) findViewById(R.id.btnKeyCtrlV);
        btnKeyEnter = (Button) findViewById(R.id.btnKeyEnter);
        btnKeyAltTab = (Button) findViewById(R.id.btnKeyAltTab);
        btnKeyWin = (Button) findViewById(R.id.btnKeyWin);
        btnKeyEsc = (Button) findViewById(R.id.btnKeyEsc);
        btnKeyCtrlAltDel = (Button) findViewById(R.id.btnKeyCtrlAltDel);
        btnKeyTaskMgr = (Button) findViewById(R.id.btnKeyTaskMgr);
        etTextInput = (EditText) findViewById(R.id.etTextInput);
        btnSendText = (Button) findViewById(R.id.btnSendText);

        String savedHost = prefs.getString(KEY_HOST, DEFAULT_HOST);
        int savedPort = prefs.getInt(KEY_PORT, DEFAULT_PORT);
        intervalMs = prefs.getInt(KEY_INTERVAL_MS, 3000);

        etHost.setText(savedHost);
        etPort.setText(String.valueOf(savedPort));
        updateControlLabels();

        btnSaveConfig.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (saveEndpointConfig(true)) {
                    fetchMetricsAsync(true);
                }
            }
        });

        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveEndpointConfig(false);
                fetchMetricsAsync(true);
            }
        });

        btnToggleAuto.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                autoPollingEnabled = !autoPollingEnabled;
                updateControlLabels();
                uiHandler.removeCallbacks(pollTask);
                if (autoPollingEnabled) {
                    scheduleNextPoll();
                    setStatus("Actualizacion automatica reanudada", "#94A3B8");
                } else {
                    setStatus("Actualizacion automatica en pausa", "#FBBF24");
                }
            }
        });

        btnInterval.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                intervalMs = nextInterval(intervalMs);
                prefs.edit().putInt(KEY_INTERVAL_MS, intervalMs).apply();
                updateControlLabels();
                if (autoPollingEnabled) {
                    uiHandler.removeCallbacks(pollTask);
                    scheduleNextPoll();
                }
            }
        });

        btnRemoteAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveEndpointConfig(false);
                sendRemoteActionAsync("refresh");
            }
        });

        // Tab listeners
        tabTemps.setOnClickListener(new TabClickListener(0));
        tabFansUsage.setOnClickListener(new TabClickListener(1));
        tabPower.setOnClickListener(new TabClickListener(2));
        tabInput.setOnClickListener(new TabClickListener(3));

        // Power button listeners
        btnSleep.setOnClickListener(new PowerActionListener("sleep"));
        btnHibernate.setOnClickListener(new PowerActionListener("hibernate"));
        btnRestart.setOnClickListener(new PowerActionListener("restart"));
        btnShutdown.setOnClickListener(new PowerActionListener("shutdown"));
        btnCancelShutdown.setOnClickListener(new PowerActionListener("cancel_shutdown"));
        btnWakeOnLan.setOnClickListener(new PowerActionListener("wol"));

        // Input button listeners
        btnMouseLeft.setOnClickListener(new InputActionListener("mouse_click", "left"));
        btnMouseRight.setOnClickListener(new InputActionListener("mouse_click", "right"));
        btnKeyCtrlC.setOnClickListener(new KeyActionListener("ctrl+c"));
        btnKeyCtrlV.setOnClickListener(new KeyActionListener("ctrl+v"));
        btnKeyEnter.setOnClickListener(new KeyActionListener("{ENTER}"));
        btnKeyAltTab.setOnClickListener(new KeyActionListener("%{TAB}"));
        btnKeyWin.setOnClickListener(new KeyActionListener("{ESC}")); // Win key approximation
        btnKeyEsc.setOnClickListener(new KeyActionListener("{ESC}"));
        btnKeyCtrlAltDel.setOnClickListener(new KeyActionListener("^%{DEL}"));
        btnKeyTaskMgr.setOnClickListener(new KeyActionListener("^%{DEL}")); // Ctrl+Alt+Del opens Task Manager
        btnSendText.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = etTextInput.getText().toString();
                if (text.length() > 0) {
                    sendTextInputAsync(text);
                    etTextInput.setText("");
                }
            }
        });

        // Touchpad drag listener
        touchpadArea.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                // Evita que el ScrollView intercepte el toque para scrolling
                v.getParent().requestDisallowInterceptTouchEvent(true);

                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        lastTouchX = event.getX();
                        lastTouchY = event.getY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (lastTouchX >= 0 && lastTouchY >= 0) {
                            float dx = event.getX() - lastTouchX;
                            float dy = event.getY() - lastTouchY;
                            // Scale factor for relative movement
                            int relX = (int) (dx * 3);
                            int relY = (int) (dy * 3);
                            if (Math.abs(relX) > 1 || Math.abs(relY) > 1) {
                                sendMouseMoveAsync(relX, relY);
                                lastTouchX = event.getX();
                                lastTouchY = event.getY();
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        lastTouchX = -1;
                        lastTouchY = -1;
                        return true;
                }
                return false;
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        uiHandler.removeCallbacks(pollTask);
        if (autoPollingEnabled) {
            fetchMetricsAsync(false);
            scheduleNextPoll();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(pollTask);
    }

    @Override
    protected void onDestroy() {
        isDestroyedFlag = true;
        uiHandler.removeCallbacksAndMessages(null);
        networkExecutor.shutdownNow();
        super.onDestroy();
    }

    private void scheduleNextPoll() {
        uiHandler.removeCallbacks(pollTask);
        if (autoPollingEnabled && !isDestroyedFlag) {
            uiHandler.postDelayed(pollTask, intervalMs);
        }
    }

    private int nextInterval(int currentMs) {
        for (int i = 0; i < INTERVAL_OPTIONS_MS.length; i++) {
            if (INTERVAL_OPTIONS_MS[i] == currentMs) {
                return INTERVAL_OPTIONS_MS[(i + 1) % INTERVAL_OPTIONS_MS.length];
            }
        }
        return INTERVAL_OPTIONS_MS[0];
    }

    private void updateControlLabels() {
        int seconds = intervalMs / 1000;
        btnInterval.setText("Intervalo: " + seconds + " s");
        if (autoPollingEnabled) {
            btnToggleAuto.setText("Pausar (" + seconds + "s)");
        } else {
            btnToggleAuto.setText("Reanudar");
        }
    }

    private boolean saveEndpointConfig(boolean showToast) {
        String host = etHost.getText().toString().trim();
        String portText = etPort.getText().toString().trim();

        if (host.length() == 0) {
            if (showToast) {
                Toast.makeText(this, "Ingresa la IP o host de la PC", Toast.LENGTH_SHORT).show();
            }
            return false;
        }

        int port;
        try {
            port = Integer.parseInt(portText);
        } catch (NumberFormatException e) {
            port = -1;
        }
        if (port < 1 || port > 65535) {
            if (showToast) {
                Toast.makeText(this, "Puerto invalido (1-65535)", Toast.LENGTH_SHORT).show();
            }
            return false;
        }

        prefs.edit()
                .putString(KEY_HOST, host)
                .putInt(KEY_PORT, port)
                .apply();

        if (showToast) {
            Toast.makeText(this, "Guardado: " + host + ":" + port, Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private String buildBaseUrl() {
        String host = prefs.getString(KEY_HOST, DEFAULT_HOST).trim();
        int port = prefs.getInt(KEY_PORT, DEFAULT_PORT);
        if (host.startsWith("http://") || host.startsWith("https://")) {
            return host + ":" + port;
        }
        return "http://" + host + ":" + port;
    }

    private void fetchMetricsAsync(final boolean manual) {
        if (!requestInFlight.compareAndSet(false, true)) {
            return;
        }
        final String endpoint = buildBaseUrl() + "/api/metrics";
        if (manual) {
            setStatus("Consultando " + endpoint + "...", "#94A3B8");
        }

        networkExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String raw = executeHttp("GET", endpoint, null);
                    final JSONObject json = new JSONObject(raw);
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isDestroyedFlag) {
                                renderMetrics(json, "Lectura OK (" + clockFormat.format(new Date()) + ")");
                            }
                        }
                    });
                } catch (final Exception e) {
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isDestroyedFlag) {
                                setStatus("Sin conexion: " + safeErrorMessage(e), "#F87171");
                            }
                        }
                    });
                } finally {
                    requestInFlight.set(false);
                }
            }
        });
    }

    private void sendRemoteActionAsync(final String actionName) {
        if (!requestInFlight.compareAndSet(false, true)) {
            Toast.makeText(this, "Espera a que termine la consulta actual", Toast.LENGTH_SHORT).show();
            return;
        }
        final String endpoint = buildBaseUrl() + "/api/action";
        setStatus("Enviando accion '" + actionName + "'...", "#94A3B8");

        networkExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("action", actionName);
                    String raw = executeHttp("POST", endpoint, body.toString());
                    final JSONObject response = new JSONObject(raw);
                    final JSONObject metrics = response.optJSONObject("metrics");
                    final String msg = response.optString("message", "Comando aplicado");

                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isDestroyedFlag) {
                                return;
                            }
                            if (metrics != null) {
                                renderMetrics(metrics, msg);
                            } else {
                                setStatus(msg, "#4ADE80");
                            }
                        }
                    });
                } catch (final Exception e) {
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isDestroyedFlag) {
                                setStatus("Error en accion: " + safeErrorMessage(e), "#F87171");
                            }
                        }
                    });
                } finally {
                    requestInFlight.set(false);
                }
            }
        });
    }

    private String executeHttp(String method, String urlString, String jsonBody)
            throws IOException {
        HttpURLConnection conn = null;
        InputStream in = null;
        OutputStream out = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Connection", "close");

            if (jsonBody != null) {
                byte[] payload = jsonBody.getBytes("UTF-8");
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(payload.length);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                out = conn.getOutputStream();
                out.write(payload);
                out.flush();
                out.close();
                out = null;
            }

            int code = conn.getResponseCode();
            in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String responseText = readStreamUtf8(in);
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            return responseText;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private String readStreamUtf8(InputStream in) throws IOException {
        if (in == null) {
            return "";
        }
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        int total = 0;
        int read;
        while ((read = in.read(chunk)) != -1) {
            total += read;
            if (total > MAX_RESPONSE_BYTES) {
                throw new IOException("Respuesta demasiado grande");
            }
            buffer.write(chunk, 0, read);
        }
        return new String(buffer.toByteArray(), "UTF-8");
    }

    private void renderMetrics(JSONObject json, String statusMessage) {
        applyTemp(tvCpuTemp, "CPU", json, "cpu_temp_c");
        applyTemp(tvGpuTemp, "GPU", json, "gpu_temp_c");
        applyTemp(tvDiskTemp, "Disco", json, "disk_temp_c");
        applyTemp(tvMoboTemp, "Placa madre", json, "mobo_temp_c");

        // Also render fans/usage/voltage if that tab is visible
        if (currentTab == 1) {
            renderFansUsage(json);
        }

        StringBuilder details = new StringBuilder();
        details.append("Host: ").append(json.optString("host", "--"));
        details.append("  |  Origen: ").append(json.optString("source", "--"));
        details.append("\nMuestra #").append(json.optInt("poll_count", 0));
        details.append("  |  Ultima accion: ").append(json.optString("last_action", "none"));

        JSONArray sensors = json.optJSONArray("sensors");
        if (sensors != null && sensors.length() > 0) {
            details.append("\n\nSensores:");
            int limit = Math.min(sensors.length(), 6);
            for (int i = 0; i < limit; i++) {
                try {
                    JSONObject s = sensors.getJSONObject(i);
                    details.append("\n- ")
                            .append(s.optString("name", "Sensor"))
                            .append(": ")
                            .append(String.format(Locale.US, "%.1f °C", s.optDouble("temp_c", 0.0)));
                } catch (JSONException ignored) {
                }
            }
        }

        tvDetails.setText(details.toString());
        setStatus(statusMessage, "#4ADE80");
    }

    private void renderFansUsage(JSONObject json) {
        applyFan(tvCpuFan, "CPU Fan", json, "cpu_fan_rpm");
        applyFan(tvGpuFan, "GPU Fan", json, "gpu_fan_rpm");
        applyFan(tvSysFan, "Sistema Fan", json, "sys_fan_rpm");

        applyUsage(tvCpuUsage, "CPU", json, "cpu_usage_pct");
        applyUsage(tvGpuUsage, "GPU", json, "gpu_usage_pct");
        applyUsage(tvMemUsage, "RAM", json, "mem_usage_pct");

        applyVoltage(tvCpuVoltage, "CPU Vcore", json, "cpu_voltage_v");
        applyVoltage(tvGpuVoltage, "GPU Vcore", json, "gpu_voltage_v");
    }

    private void applyFan(TextView view, String label, JSONObject json, String key) {
        if (json.isNull(key)) {
            view.setText(label + ": N/D");
            view.setTextColor(Color.parseColor("#94A3B8"));
            return;
        }
        double value = json.optDouble(key, Double.NaN);
        if (Double.isNaN(value)) {
            view.setText(label + ": N/D");
            view.setTextColor(Color.parseColor("#94A3B8"));
            return;
        }
        view.setText(String.format(Locale.US, "%s: %.0f RPM", label, value));
        // Color by RPM: low (<800) yellow, normal green, high (>2000) red
        if (value > 2000) {
            view.setTextColor(Color.parseColor("#F87171"));
        } else if (value < 800) {
            view.setTextColor(Color.parseColor("#FBBF24"));
        } else {
            view.setTextColor(Color.parseColor("#4ADE80"));
        }
    }

    private void applyUsage(TextView view, String label, JSONObject json, String key) {
        if (json.isNull(key)) {
            view.setText(label + ": N/D");
            view.setTextColor(Color.parseColor("#94A3B8"));
            return;
        }
        double value = json.optDouble(key, Double.NaN);
        if (Double.isNaN(value)) {
            view.setText(label + ": N/D");
            view.setTextColor(Color.parseColor("#94A3B8"));
            return;
        }
        view.setText(String.format(Locale.US, "%s: %.1f %%", label, value));
        // Color by usage: high (>80) red, medium (>50) yellow, low green
        if (value >= 80.0) {
            view.setTextColor(Color.parseColor("#F87171"));
        } else if (value >= 50.0) {
            view.setTextColor(Color.parseColor("#FBBF24"));
        } else {
            view.setTextColor(Color.parseColor("#4ADE80"));
        }
    }

    private void applyVoltage(TextView view, String label, JSONObject json, String key) {
        if (json.isNull(key)) {
            view.setText(label + ": N/D");
            view.setTextColor(Color.parseColor("#94A3B8"));
            return;
        }
        double value = json.optDouble(key, Double.NaN);
        if (Double.isNaN(value)) {
            view.setText(label + ": N/D");
            view.setTextColor(Color.parseColor("#94A3B8"));
            return;
        }
        view.setText(String.format(Locale.US, "%s: %.2f V", label, value));
        view.setTextColor(Color.parseColor("#60A5FA"));
    }

    private void applyTemp(TextView view, String label, JSONObject json, String key) {
        if (json.isNull(key)) {
            view.setText(label + ": N/D");
            view.setTextColor(Color.parseColor("#94A3B8"));
            return;
        }
        double value = json.optDouble(key, Double.NaN);
        if (Double.isNaN(value)) {
            view.setText(label + ": N/D");
            view.setTextColor(Color.parseColor("#94A3B8"));
            return;
        }
        view.setText(String.format(Locale.US, "%s: %.1f °C", label, value));
        if (value >= 80.0) {
            view.setTextColor(Color.parseColor("#F87171"));
        } else if (value >= 65.0) {
            view.setTextColor(Color.parseColor("#FBBF24"));
        } else {
            view.setTextColor(Color.parseColor("#4ADE80"));
        }
    }

    private void setStatus(String text, String hexColor) {
        tvStatus.setText("Estado: " + text);
        tvStatus.setTextColor(Color.parseColor(hexColor));
    }

    private String safeErrorMessage(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.trim().length() == 0) {
            return e.getClass().getSimpleName();
        }
        return msg;
    }

    // Tab switching
    private void switchTab(int tabIndex) {
        currentTab = tabIndex;
        // Hide all views
        viewTemps.setVisibility(View.GONE);
        viewFansUsage.setVisibility(View.GONE);
        viewPower.setVisibility(View.GONE);
        viewInput.setVisibility(View.GONE);
        // Show selected
        switch (tabIndex) {
            case 0:
                viewTemps.setVisibility(View.VISIBLE);
                break;
            case 1:
                viewFansUsage.setVisibility(View.VISIBLE);
                // Refresh fans/usage data if we have cached metrics
                fetchMetricsAsync(false);
                break;
            case 2:
                viewPower.setVisibility(View.VISIBLE);
                break;
            case 3:
                viewInput.setVisibility(View.VISIBLE);
                break;
        }
        updateTabAppearance();
    }

    private void updateTabAppearance() {
        Button[] tabs = {tabTemps, tabFansUsage, tabPower, tabInput};
        for (int i = 0; i < tabs.length; i++) {
            tabs[i].setSelected(i == currentTab);
        }
    }

    private class TabClickListener implements View.OnClickListener {
        private final int tabIndex;
        TabClickListener(int tabIndex) { this.tabIndex = tabIndex; }
        @Override public void onClick(View v) { switchTab(tabIndex); }
    }

    // Power actions
    private void sendPowerActionAsync(final String action) {
        if (!requestInFlight.compareAndSet(false, true)) {
            Toast.makeText(this, "Espera a que termine la consulta actual", Toast.LENGTH_SHORT).show();
            return;
        }
        final String endpoint = buildBaseUrl() + "/api/power";
        setStatus("Enviando accion '" + action + "'...", "#94A3B8");

        networkExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("action", action);
                    String raw = executeHttp("POST", endpoint, body.toString());
                    final JSONObject response = new JSONObject(raw);
                    final String msg = response.optString("message", "Comando aplicado");

                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isDestroyedFlag) return;
                            setStatus(msg, response.optBoolean("ok", false) ? "#4ADE80" : "#F87171");
                        }
                    });
                } catch (final Exception e) {
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isDestroyedFlag) {
                                setStatus("Error en accion: " + safeErrorMessage(e), "#F87171");
                            }
                        }
                    });
                } finally {
                    requestInFlight.set(false);
                }
            }
        });
    }

    private class PowerActionListener implements View.OnClickListener {
        private final String action;
        PowerActionListener(String action) { this.action = action; }
        @Override public void onClick(View v) {
            saveEndpointConfig(false);
            sendPowerActionAsync(action);
        }
    }

    // Input actions (mouse/keyboard)
    private void sendInputActionAsync(final String action, final String param) {
        if (!requestInFlight.compareAndSet(false, true)) {
            Toast.makeText(this, "Espera a que termine la consulta actual", Toast.LENGTH_SHORT).show();
            return;
        }
        final String endpoint = buildBaseUrl() + "/api/input";
        setStatus("Enviando " + action + "...", "#94A3B8");

        networkExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("action", action);
                    JSONObject params = new JSONObject();
                    if (param != null && !param.isEmpty()) {
                        // For mouse_click: button name
                        if ("mouse_click".equals(action)) {
                            params.put("button", param);
                        } else {
                            params.put("keys", param);
                        }
                    }
                    body.put("params", params);
                    String raw = executeHttp("POST", endpoint, body.toString());
                    final JSONObject response = new JSONObject(raw);
                    final String msg = response.optString("message", "Comando aplicado");

                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isDestroyedFlag) return;
                            setStatus(msg, response.optBoolean("ok", false) ? "#4ADE80" : "#F87171");
                        }
                    });
                } catch (final Exception e) {
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isDestroyedFlag) {
                                setStatus("Error en accion: " + safeErrorMessage(e), "#F87171");
                            }
                        }
                    });
                } finally {
                    requestInFlight.set(false);
                }
            }
        });
    }

    private void sendMouseMoveAsync(final int dx, final int dy) {
        if (!requestInFlight.compareAndSet(false, true)) {
            return; // Silently drop if busy
        }
        final String endpoint = buildBaseUrl() + "/api/input";

        networkExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("action", "mouse_move");
                    JSONObject params = new JSONObject();
                    params.put("x", dx);
                    params.put("y", dy);
                    body.put("params", params);
                    executeHttp("POST", endpoint, body.toString());
                } catch (Exception ignored) {
                } finally {
                    requestInFlight.set(false);
                }
            }
        });
    }

    private void sendTextInputAsync(final String text) {
        if (!requestInFlight.compareAndSet(false, true)) {
            Toast.makeText(this, "Espera a que termine la consulta actual", Toast.LENGTH_SHORT).show();
            return;
        }
        final String endpoint = buildBaseUrl() + "/api/input";
        setStatus("Enviando texto...", "#94A3B8");

        networkExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("action", "text_input");
                    JSONObject params = new JSONObject();
                    params.put("text", text);
                    body.put("params", params);
                    String raw = executeHttp("POST", endpoint, body.toString());
                    final JSONObject response = new JSONObject(raw);
                    final String msg = response.optString("message", "Texto enviado");

                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isDestroyedFlag) return;
                            setStatus(msg, response.optBoolean("ok", false) ? "#4ADE80" : "#F87171");
                        }
                    });
                } catch (final Exception e) {
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isDestroyedFlag) {
                                setStatus("Error enviando texto: " + safeErrorMessage(e), "#F87171");
                            }
                        }
                    });
                } finally {
                    requestInFlight.set(false);
                }
            }
        });
    }

    private class InputActionListener implements View.OnClickListener {
        private final String action;
        private final String param;
        InputActionListener(String action, String param) {
            this.action = action;
            this.param = param;
        }
        @Override public void onClick(View v) {
            saveEndpointConfig(false);
            sendInputActionAsync(action, param);
        }
    }

    private class KeyActionListener implements View.OnClickListener {
        private final String keys;
        KeyActionListener(String keys) { this.keys = keys; }
        @Override public void onClick(View v) {
            saveEndpointConfig(false);
            sendInputActionAsync("key_press", keys);
        }
    }
}