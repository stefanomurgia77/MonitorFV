package it.monitor.fv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class MainActivity extends Activity {
    private static final int MAX_FAILS = 3, OVERLOAD_PAR_W = 10000, OVERLOAD_ONE_W = 5000;
    private static final long BEEP_CD_MS = 300000L, CHART_INT_MS = 300000L, SHIFT_INT_MS = 900000L;
    private static final int C_NORM = Color.parseColor("#161B22"), C_ALARM = Color.parseColor("#5C1111");
    private static final int C_BATT_OK = Color.parseColor("#3FB950"), C_LOAD_OK = Color.parseColor("#FFFFFF"), C_ALERT = Color.parseColor("#FF6B6B");

    private LinearLayout rootContainer, panelLux, panelDeye;
    private TextView txtLastUpdate, txtLuxPv, txtLuxLoad, txtLuxBatt, txtLuxDaily, txtLuxStatus;
    private TextView txtDeyePv, txtDeyeGrid, txtDeyeDaily, txtDeyeStatus;
    private Button btnMute;
    private SolarChartView solarChart;

    private final Handler uiHandler = new Handler();
    private final ExecutorService pollExecutor = Executors.newFixedThreadPool(4);
    private volatile boolean isRunning = true;
    private boolean isMuted = false;
    private long lastBeepMs = 0L, lastChartMs = 0L, lastShiftMs = 0L;
    private int shiftPhase = 0;
    private float curBright = -2.0f;
    private ToneGenerator toneGen;
    private WifiManager.WifiLock wifiLock;
    private LuxpowerClient.LuxData lastL1, lastL2;
    private DeyeSolarmanClient.DeyeData lastD1, lastD2;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        acquireWifiLock();

        rootContainer = (LinearLayout) findViewById(R.id.rootContainer);
        panelLux = (LinearLayout) findViewById(R.id.panelLux);
        panelDeye = (LinearLayout) findViewById(R.id.panelDeye);
        txtLastUpdate = (TextView) findViewById(R.id.txtLastUpdate);
        txtLuxPv = (TextView) findViewById(R.id.txtLuxPv);
        txtLuxLoad = (TextView) findViewById(R.id.txtLuxLoad);
        txtLuxBatt = (TextView) findViewById(R.id.txtLuxBatt);
        txtLuxDaily = (TextView) findViewById(R.id.txtLuxDaily);
        txtLuxStatus = (TextView) findViewById(R.id.txtLuxStatus);
        txtDeyePv = (TextView) findViewById(R.id.txtDeyePv);
        txtDeyeGrid = (TextView) findViewById(R.id.txtDeyeGrid);
        txtDeyeDaily = (TextView) findViewById(R.id.txtDeyeDaily);
        txtDeyeStatus = (TextView) findViewById(R.id.txtDeyeStatus);
        solarChart = (SolarChartView) findViewById(R.id.solarChart);
        btnMute = (Button) findViewById(R.id.btnMute);

        try { toneGen = new ToneGenerator(AudioManager.STREAM_ALARM, 80); } catch (Exception ignored) {}

        panelLux.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showLuxDetail(); } });
        panelDeye.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showDeyeDetail(); } });
        btnMute.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { isMuted = !isMuted; btnMute.setText(isMuted ? "Audio: OFF" : "Audio: ON"); }
        });
        ((Button) findViewById(R.id.btnSettings)).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); }
        });
        startPollingLoop();
    }

    private void acquireWifiLock() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MonitorFV:WifiLock");
                wifiLock.setReferenceCounted(false); wifiLock.acquire();
            }
        } catch (Exception ignored) {}
    }

    private boolean isNetworkConnected() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) { return true; }
    }

    private void applyPixelShift() {
        long nowMs = System.currentTimeMillis();
        if (lastShiftMs == 0L) { lastShiftMs = nowMs; return; }
        if (nowMs - lastShiftMs < SHIFT_INT_MS) return;
        lastShiftMs = nowMs; shiftPhase = (shiftPhase + 1) % 4;
        float dp = getResources().getDisplayMetrics().density;
        int b = (int) (10f * dp), s = (int) (4f * dp);
        int dx = (shiftPhase == 1 || shiftPhase == 2) ? s : 0;
        int dy = (shiftPhase == 2 || shiftPhase == 3) ? s : 0;
        rootContainer.setPadding(b + dx, b + dy, b + (s - dx), b + (s - dy));
    }

    private void showLuxDetail() {
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("Dettaglio Off-Grid (2x SNA6000)")
            .setMessage(fmtLux("LUXPOWER #1", lastL1) + "\n\n" + fmtLux("LUXPOWER #2", lastL2))
            .setPositiveButton("Chiudi", null).show();
    }

    private String fmtLux(String n, LuxpowerClient.LuxData d) {
        if (d == null) return n + ": in attesa...";
        if (!d.online) return n + ": OFFLINE\nErrore: " + d.errorMsg;
        String sg = (d.battPowerW >= 0) ? "+" : "";
        return String.format(Locale.US, "%s: ONLINE\n  FV: %d W (FV1: %d W | FV2: %d W)\n  Carico: %d W\n  Batteria: %d%% (%s%d W | %.1f V)\n  Oggi: FV %.1f kWh | Carico %.1f kWh\n  Temp: Int %dC | Rad %dC",
            n, d.pvPowerW, d.pv1PowerW, d.pv2PowerW, d.loadPowerW, d.soc, sg, d.battPowerW, d.battVolt, d.dailyPvKwh, d.dailyLoadKwh, d.tempInnerC, d.tempRadiatorC);
    }

    private void showDeyeDetail() {
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("Dettaglio On-Grid RID (2x Deye SG05)")
            .setMessage(fmtDeye("DEYE SG05 #1", lastD1) + "\n\n" + fmtDeye("DEYE SG05 #2", lastD2))
            .setPositiveButton("Chiudi", null).show();
    }

    private String fmtDeye(String n, DeyeSolarmanClient.DeyeData d) {
        if (d == null) return n + ": in attesa...";
        if (!d.online) return n + ": OFFLINE\nErrore: " + d.errorMsg;
        return String.format(Locale.US, "%s: ONLINE\n  FV: %d W (FV1: %d W | FV2: %d W)\n  Immissione RID: %d W\n  Oggi immessi: %.1f kWh\n  Temp: DC %.1fC | AC %.1fC",
            n, d.pvPowerW, d.pv1PowerW, d.pv2PowerW, d.gridExportW, d.dailyExportKwh, d.tempDcC, d.tempAcC);
    }

    @Override
    protected void onResume() {
        super.onResume();
        InverterConfig cfg = InverterConfig.load(this);
        updateBrightness(cfg.nightStartHour, cfg.nightEndHour);
    }

    private void updateBrightness(int sH, int eH) {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean night = (sH != eH) && ((sH > eH) ? (h >= sH || h < eH) : (h >= sH && h < eH));
        float t = night ? 0.05f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        if (t != curBright) {
            curBright = t;
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = t;
            getWindow().setAttributes(lp);
        }
    }

    private void handleAlarm(boolean luxAl, boolean deyeAl, boolean lowSoc, boolean ovl) {
        panelLux.setBackgroundColor(luxAl ? C_ALARM : C_NORM);
        panelDeye.setBackgroundColor(deyeAl ? C_ALARM : C_NORM);
        txtLuxBatt.setTextColor(lowSoc ? C_ALERT : C_BATT_OK);
        txtLuxLoad.setTextColor(ovl ? C_ALERT : C_LOAD_OK);
        if (luxAl || deyeAl) {
            long nowMs = System.currentTimeMillis();
            if (!isMuted && toneGen != null && (nowMs - lastBeepMs >= BEEP_CD_MS)) {
                lastBeepMs = nowMs;
                toneGen.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 350);
            }
        } else { lastBeepMs = 0L; }
    }

    private LuxpowerClient.LuxData awaitLux(Future<LuxpowerClient.LuxData> f) {
        try { return f.get(); } catch (Exception e) { LuxpowerClient.LuxData x = new LuxpowerClient.LuxData(); x.errorMsg = "Interrotta"; return x; }
    }
    private DeyeSolarmanClient.DeyeData awaitDeye(Future<DeyeSolarmanClient.DeyeData> f) {
        try { return f.get(); } catch (Exception e) { DeyeSolarmanClient.DeyeData x = new DeyeSolarmanClient.DeyeData(); x.errorMsg = "Interrotta"; return x; }
    }
    private String stLbl(boolean on, boolean offAl) { return on ? "OK" : (offAl ? "OFFLINE" : "ATTESA"); }

    private void startPollingLoop() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
                int l1F = 0, l2F = 0, d1F = 0, d2F = 0;
                LuxpowerClient.LuxData cL1 = null, cL2 = null;
                DeyeSolarmanClient.DeyeData cD1 = null, cD2 = null;

                while (isRunning) {
                    final InverterConfig cfg = InverterConfig.load(getApplicationContext());
                    final String now = sdf.format(new Date());
                    if (!isNetworkConnected()) {
                        uiHandler.post(new Runnable() { @Override public void run() {
                            updateBrightness(cfg.nightStartHour, cfg.nightEndHour); applyPixelShift();
                            txtLastUpdate.setText("Rete Wi-Fi disconnessa (" + now + ")");
                        }});
                        try { Thread.sleep(5000); } catch (InterruptedException ignored) {}
                        continue;
                    }

                    Future<LuxpowerClient.LuxData> fL1 = pollExecutor.submit(new Callable<LuxpowerClient.LuxData>() { @Override public LuxpowerClient.LuxData call() { return LuxpowerClient.readInverter(cfg.lux1Ip, InverterConfig.LUX_PORT, cfg.lux1DongleSn, cfg.lux1InvSn); } });
                    Future<LuxpowerClient.LuxData> fL2 = pollExecutor.submit(new Callable<LuxpowerClient.LuxData>() { @Override public LuxpowerClient.LuxData call() { return LuxpowerClient.readInverter(cfg.lux2Ip, InverterConfig.LUX_PORT, cfg.lux2DongleSn, cfg.lux2InvSn); } });
                    Future<DeyeSolarmanClient.DeyeData> fD1 = pollExecutor.submit(new Callable<DeyeSolarmanClient.DeyeData>() { @Override public DeyeSolarmanClient.DeyeData call() { return DeyeSolarmanClient.readInverter(cfg.deye1Ip, InverterConfig.DEYE_PORT, cfg.deye1LoggerSn); } });
                    Future<DeyeSolarmanClient.DeyeData> fD2 = pollExecutor.submit(new Callable<DeyeSolarmanClient.DeyeData>() { @Override public DeyeSolarmanClient.DeyeData call() { return DeyeSolarmanClient.readInverter(cfg.deye2Ip, InverterConfig.DEYE_PORT, cfg.deye2LoggerSn); } });

                    LuxpowerClient.LuxData rL1 = awaitLux(fL1), rL2 = awaitLux(fL2);
                    DeyeSolarmanClient.DeyeData rD1 = awaitDeye(fD1), rD2 = awaitDeye(fD2);

                    final LuxpowerClient.LuxData l1 = rL1.online ? (cL1 = rL1) : ((++l1F < MAX_FAILS && cL1 != null) ? cL1 : rL1);
                    if (rL1.online) l1F = 0;
                    final LuxpowerClient.LuxData l2 = rL2.online ? (cL2 = rL2) : ((++l2F < MAX_FAILS && cL2 != null) ? cL2 : rL2);
                    if (rL2.online) l2F = 0;
                    final DeyeSolarmanClient.DeyeData d1 = rD1.online ? (cD1 = rD1) : ((++d1F < MAX_FAILS && cD1 != null) ? cD1 : rD1);
                    if (rD1.online) d1F = 0;
                    final DeyeSolarmanClient.DeyeData d2 = rD2.online ? (cD2 = rD2) : ((++d2F < MAX_FAILS && cD2 != null) ? cD2 : rD2);
                    if (rD2.online) d2F = 0;

                    final boolean l1Off = l1F >= MAX_FAILS, l2Off = l2F >= MAX_FAILS, d1Off = d1F >= MAX_FAILS, d2Off = d2F >= MAX_FAILS;
                    final int tLPv = l1.pvPowerW + l2.pvPowerW, tLLoad = l1.loadPowerW + l2.loadPowerW, tLBatt = l1.battPowerW + l2.battPowerW;
                    final double tLDPv = l1.dailyPvKwh + l2.dailyPvKwh, tLDLoad = l1.dailyLoadKwh + l2.dailyLoadKwh;
                    final boolean anyLux = l1.online || l2.online, anyOn = anyLux || d1.online || d2.online;
                    final int soc = l1.online ? l1.soc : l2.soc;
                    final double vBat = l1.online ? l1.battVolt : l2.battVolt;
                    final int maxLT = Math.max(l1.online ? l1.tempRadiatorC : 0, l2.online ? l2.tempRadiatorC : 0);
                    final int tDPv = d1.pvPowerW + d2.pvPowerW, tDGrid = d1.gridExportW + d2.gridExportW;
                    final double tDDay = d1.dailyExportKwh + d2.dailyExportKwh;
                    final double maxDT = Math.max(d1.online ? d1.tempAcC : 0.0, d2.online ? d2.tempAcC : 0.0);
                    final boolean ovl = anyLux && (tLLoad >= ((l1.online && l2.online) ? OVERLOAD_PAR_W : OVERLOAD_ONE_W));
                    final boolean lowSoc = anyLux && (soc < cfg.lowSocThreshold);
                    final boolean luxAl = l1Off || l2Off || lowSoc || ovl, deyeAl = d1Off || d2Off;

                    uiHandler.post(new Runnable() { @Override public void run() {
                        lastL1 = l1; lastL2 = l2; lastD1 = d1; lastD2 = d2;
                        updateBrightness(cfg.nightStartHour, cfg.nightEndHour); applyPixelShift();
                        txtLastUpdate.setText("Ultimo agg.: " + now);
                        txtLuxPv.setText("FV: " + tLPv + " W");
                        txtLuxLoad.setText("Carico Casa: " + tLLoad + " W" + (ovl ? " [SOVRACCARICO]" : ""));
                        txtLuxBatt.setText(String.format(Locale.US, "Batteria: %d%% (%s%d W | %.1f V)", soc, (tLBatt >= 0 ? "+" : ""), tLBatt, vBat));
                        txtLuxDaily.setText(String.format(Locale.US, "Oggi: FV %.1f kWh | Casa %.1f kWh", tLDPv, tLDLoad));
                        txtLuxStatus.setText("INV1: " + stLbl(l1.online, l1Off) + " | INV2: " + stLbl(l2.online, l2Off) + (anyLux && maxLT > 0 ? " | Tmax " + maxLT + "C" : ""));
                        txtDeyePv.setText("FV: " + tDPv + " W");
                        txtDeyeGrid.setText("Immissione RID: " + tDGrid + " W");
                        txtDeyeDaily.setText(String.format(Locale.US, "Oggi immessi: %.1f kWh", tDDay));
                        txtDeyeStatus.setText("INV1: " + stLbl(d1.online, d1Off) + " | INV2: " + stLbl(d2.online, d2Off) + ((d1.online || d2.online) && maxDT > 0.0 ? String.format(Locale.US, " | Tmax %.0fC", maxDT) : ""));
                        if (anyOn) {
                            long ms = System.currentTimeMillis();
                            if (lastChartMs == 0L || (ms - lastChartMs >= CHART_INT_MS)) { lastChartMs = ms; solarChart.addSample(tLPv + tDPv, soc); }
                        }
                        handleAlarm(luxAl, deyeAl, lowSoc, ovl);
                    }});
                    try { Thread.sleep(5000); } catch (InterruptedException ignored) {}
                }
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isRunning = false;
        pollExecutor.shutdownNow();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        if (toneGen != null) { toneGen.release(); toneGen = null; }
    }
}