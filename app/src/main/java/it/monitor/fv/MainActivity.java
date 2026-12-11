package it.monitor.fv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class MainActivity extends Activity {
    private static final int MAX_FAILS = 3, OVERLOAD_PAR_W = 10000, OVERLOAD_ONE_W = 5000;
    private static final int MIN_POLL_SEC = 20, STEP_POLL_SEC = 20, MAX_POLL_SEC = 300;
    private static final int SCREEN_AUTO = 0, SCREEN_BRIGHT = 1, SCREEN_NIGHT = 2;
    private static final float BRIGHT_DIM_DAY = 0.15f, BRIGHT_DIM_NIGHT = 0.05f, BRIGHT_TOUCH_BOOST = 1.0f;
    private static final long TOUCH_BOOST_MS = 90000L; // 90s (entro 60-120s)
    private static final long BEEP_CD_MS = 300000L, CHART_INT_MS = 300000L, SHIFT_INT_MS = 900000L;
    private static final int C_NORM = Color.parseColor("#161B22"), C_ALARM = Color.parseColor("#5C1111");

    private static final String[] EWELINK_PROTO_VALUES = new String[] {
        EwelinkLanHelper.PROTO_AUTO,
        EwelinkLanHelper.PROTO_SONOFF_DIY,
        EwelinkLanHelper.PROTO_EWELINK_LAN,
        EwelinkLanHelper.PROTO_TASMOTA,
        EwelinkLanHelper.PROTO_SHELLY,
        EwelinkLanHelper.PROTO_BRIDGE
    };
    private static final String[] EWELINK_PROTO_LABELS = new String[] {
        "Auto (da URL/porta)",
        "Sonoff DIY (:8081)",
        "eWeLink LAN cifrata (AES + Key)",
        "Tasmota (HTTP /cm)",
        "Shelly (HTTP /relay/0)",
        "Bridge HTTP / Node-RED"
    };

    private LinearLayout rootContainer, panelLux, panelDeye, idleOverlay;
    private ImageView imgIdleLogo;
    private TextView txtDateTime, txtIdleDate, txtIdleTime, txtIdleMeta, txtIdleAuthor, txtDashboardMeta, txtDashboardAuthor;
    private TextView txtAlarmBanner, txtEventAlertBar, txtWeatherBottom, txtGesenuBottom;
    private TextView txtLuxTotBadge, txtLuxMppt1, txtLuxMppt2, txtLuxMppt3, txtLuxMppt4, txtLuxSummary;
    private TextView txtDeyeTotBadge, txtDeyeMppt1, txtDeyeMppt2, txtDeyeMppt3, txtDeyeMppt4, txtDeyeSummary;
    private Button btnInterval, btnRefresh, btnScreen, btnMute, btnAckAlarm, btnEwelink, btnSettings;
    private WifiSignalView wifiSignalView;
    private ArcGaugeView gaugePvTotal, gaugeLuxPv, gaugeDeyePv, gaugeLoad, gaugeLuxSoc, gaugeDeyeSoc;
    private EnergyFlowBarView energyFlowBar;
    private SolarChartView solarChart;

    private final Handler uiHandler = new Handler();
    private final ExecutorService pollExecutor = Executors.newFixedThreadPool(4);
    private final Object pollLock = new Object();
    private volatile boolean isRunning = true, manualRefreshRequested = false, ewelinkConfigDirty = true;
    private volatile int pollIntervalSec = 20;
    private volatile long touchBoostUntilMs = 0L;
    private volatile int latestAllPvW = 0, latestSocPct = 0;
    private int screenMode = SCREEN_AUTO;
    private int gesenuZona = GesenuMaracalagonisHelper.ZONA_URBANA;
    private boolean isMuted = false, alarmAcked = false, hasActiveAlarm = false, isIdleMode = false;
    private String lastAlarmSummary = "";
    private long lastBeepMs = 0L, lastChartMs = 0L, lastShiftMs = 0L;
    private int shiftPhase = 0;
    private float curBright = -2.0f;
    private ToneGenerator toneGen;
    private WifiManager.WifiLock wifiLock;
    private BroadcastReceiver netReceiver;
    private LuxpowerClient.LuxData lastL1, lastL2;
    private DeyeSolarmanClient.DeyeData lastD1, lastD2;

    private final Runnable idleTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isRunning) return;
            refreshDateTimeHeader();
            refreshCalendarEventAlert();
            InverterConfig cfg = InverterConfig.load(MainActivity.this);
            if (screenMode == SCREEN_AUTO && System.currentTimeMillis() >= touchBoostUntilMs && !isIdleMode) {
                enterIdleMode();
            } else if (isIdleMode) {
                updateBrightness(cfg.nightStartHour, cfg.nightEndHour);
                applyPixelShift();
            }
            uiHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);
        acquireWifiLock();
        registerNetReceiver();

        rootContainer = (LinearLayout) findViewById(R.id.rootContainer);
        idleOverlay = (LinearLayout) findViewById(R.id.idleOverlay);
        imgIdleLogo = (ImageView) findViewById(R.id.imgIdleLogo);
        panelLux = (LinearLayout) findViewById(R.id.panelLux);
        panelDeye = (LinearLayout) findViewById(R.id.panelDeye);
        txtDateTime = (TextView) findViewById(R.id.txtDateTime);
        txtIdleDate = (TextView) findViewById(R.id.txtIdleDate);
        txtIdleTime = (TextView) findViewById(R.id.txtIdleTime);
        txtIdleMeta = (TextView) findViewById(R.id.txtIdleMeta);
        txtIdleAuthor = (TextView) findViewById(R.id.txtIdleAuthor);
        txtDashboardMeta = (TextView) findViewById(R.id.txtDashboardMeta);
        txtDashboardAuthor = (TextView) findViewById(R.id.txtDashboardAuthor);
        txtAlarmBanner = (TextView) findViewById(R.id.txtAlarmBanner);
        txtEventAlertBar = (TextView) findViewById(R.id.txtEventAlertBar);
        wifiSignalView = (WifiSignalView) findViewById(R.id.wifiSignalView);
        txtWeatherBottom = (TextView) findViewById(R.id.txtWeatherBottom);
        txtGesenuBottom = (TextView) findViewById(R.id.txtGesenuBottom);

        txtLuxTotBadge = (TextView) findViewById(R.id.txtLuxTotBadge);
        txtLuxMppt1 = (TextView) findViewById(R.id.txtLuxMppt1);
        txtLuxMppt2 = (TextView) findViewById(R.id.txtLuxMppt2);
        txtLuxMppt3 = (TextView) findViewById(R.id.txtLuxMppt3);
        txtLuxMppt4 = (TextView) findViewById(R.id.txtLuxMppt4);
        txtLuxSummary = (TextView) findViewById(R.id.txtLuxSummary);

        txtDeyeTotBadge = (TextView) findViewById(R.id.txtDeyeTotBadge);
        txtDeyeMppt1 = (TextView) findViewById(R.id.txtDeyeMppt1);
        txtDeyeMppt2 = (TextView) findViewById(R.id.txtDeyeMppt2);
        txtDeyeMppt3 = (TextView) findViewById(R.id.txtDeyeMppt3);
        txtDeyeMppt4 = (TextView) findViewById(R.id.txtDeyeMppt4);
        txtDeyeSummary = (TextView) findViewById(R.id.txtDeyeSummary);

        gaugePvTotal = (ArcGaugeView) findViewById(R.id.gaugePvTotal);
        gaugeLuxPv = (ArcGaugeView) findViewById(R.id.gaugeLuxPv);
        gaugeDeyePv = (ArcGaugeView) findViewById(R.id.gaugeDeyePv);
        gaugeLoad = (ArcGaugeView) findViewById(R.id.gaugeLoad);
        gaugeLuxSoc = (ArcGaugeView) findViewById(R.id.gaugeLuxSoc);
        gaugeDeyeSoc = (ArcGaugeView) findViewById(R.id.gaugeDeyeSoc);
        energyFlowBar = (EnergyFlowBarView) findViewById(R.id.energyFlowBar);
        solarChart = (SolarChartView) findViewById(R.id.solarChart);

        btnInterval = (Button) findViewById(R.id.btnInterval);
        btnRefresh = (Button) findViewById(R.id.btnRefresh);
        btnScreen = (Button) findViewById(R.id.btnScreen);
        btnMute = (Button) findViewById(R.id.btnMute);
        btnAckAlarm = (Button) findViewById(R.id.btnAckAlarm);
        btnEwelink = (Button) findViewById(R.id.btnEwelink);
        btnSettings = (Button) findViewById(R.id.btnSettings);

        styleBadge(txtLuxTotBadge, Color.parseColor("#3A2410"), Color.parseColor("#F0883E"), Color.parseColor("#FFB84D"));
        styleBadge(txtDeyeTotBadge, Color.parseColor("#2B1B47"), Color.parseColor("#A371F7"), Color.parseColor("#D2A8FF"));
        TextView[] mpptBoxes = new TextView[] { txtLuxMppt1, txtLuxMppt2, txtLuxMppt3, txtLuxMppt4, txtDeyeMppt1, txtDeyeMppt2, txtDeyeMppt3, txtDeyeMppt4 };
        for (int i = 0; i < mpptBoxes.length; i++) {
            styleBadge(mpptBoxes[i], Color.parseColor("#1D232B"), Color.parseColor("#30363D"), Color.parseColor("#E6EDF3"));
        }

        try { toneGen = new ToneGenerator(AudioManager.STREAM_ALARM, 80); } catch (Exception ignored) {}

        String metaStr = "v1.6 \u2022 Agg. 11 Dic 2026";
        String authorStr = "by Stefano Murgia";
        if (txtIdleMeta != null) txtIdleMeta.setText(metaStr);
        if (txtIdleAuthor != null) txtIdleAuthor.setText(authorStr);
        if (txtDashboardMeta != null) txtDashboardMeta.setText(metaStr);
        if (txtDashboardAuthor != null) txtDashboardAuthor.setText(authorStr);

        gesenuZona = getSharedPreferences("MonitorFVPrefs", MODE_PRIVATE).getInt("gesenu_zona", GesenuMaracalagonisHelper.ZONA_URBANA);
        refreshGesenuBar();
        refreshCalendarEventAlert();
        loadPollInterval();
        updateTopButtonStyles(false);

        txtDateTime.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showCalendarNoteDialog(); } });
        panelLux.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showLuxDetail(); } });
        panelDeye.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showDeyeDetail(); } });
        txtWeatherBottom.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showWeatherDialog(); } });
        txtGesenuBottom.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                gesenuZona = (gesenuZona == GesenuMaracalagonisHelper.ZONA_URBANA)
                    ? GesenuMaracalagonisHelper.ZONA_MARINA : GesenuMaracalagonisHelper.ZONA_URBANA;
                getSharedPreferences("MonitorFVPrefs", MODE_PRIVATE).edit().putInt("gesenu_zona", gesenuZona).apply();
                refreshGesenuBar();
            }
        });

        btnInterval.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { cyclePollInterval(); } });
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                manualRefreshRequested = true;
                updateTopButtonStyles(true);
                synchronized (pollLock) { pollLock.notifyAll(); }
            }
        });
        btnScreen.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                screenMode = (screenMode + 1) % 3;
                if (screenMode != SCREEN_AUTO) exitIdleMode();
                InverterConfig cfg = InverterConfig.load(MainActivity.this);
                updateBrightness(cfg.nightStartHour, cfg.nightEndHour);
                updateTopButtonStyles(manualRefreshRequested);
            }
        });
        btnMute.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                isMuted = !isMuted;
                updateTopButtonStyles(manualRefreshRequested);
            }
        });
        btnAckAlarm.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                alarmAcked = true;
                updateTopButtonStyles(manualRefreshRequested);
            }
        });
        btnEwelink.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showEwelinkDialog(); }
        });
        btnSettings.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(MainActivity.this, SettingsActivity.class)); }
        });

        touchBoostUntilMs = System.currentTimeMillis() + TOUCH_BOOST_MS;
        uiHandler.postDelayed(idleTickRunnable, 1000L);
        startPollingLoop();
    }

    private void showEwelinkDialog() {
        final List<EwelinkLanHelper.EwelinkDevice> devices = EwelinkLanHelper.loadDevices(this);

        ScrollView sv = new ScrollView(this);
        final LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        final float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(8f * d);
        container.setPadding(pad, pad, pad, pad);
        sv.addView(container);

        final TextView tvCtx = new TextView(this);
        tvCtx.setText("FV attuale: " + latestAllPvW + " W | SOC batteria: " + latestSocPct + "%");
        tvCtx.setTextColor(Color.parseColor("#79C0FF"));
        tvCtx.setTextSize(11f);
        container.addView(tvCtx);

        final EditText edtBridge = new EditText(this);
        edtBridge.setHint("URL bridge/lista JSON LAN (es. http://192.168.1.50:1880/ewelink)");
        edtBridge.setText(EwelinkLanHelper.getBridgeUrl(this));
        container.addView(edtBridge);

        LinearLayout topActions1 = new LinearLayout(this);
        topActions1.setOrientation(LinearLayout.HORIZONTAL);
        Button btnAdd = new Button(this);
        btnAdd.setText("+ Aggiungi");
        Button btnFetchJson = new Button(this);
        btnFetchJson.setText("Carica JSON");
        final Button btnScanLan = new Button(this);
        btnScanLan.setText("Scansiona LAN");
        topActions1.addView(btnAdd);
        topActions1.addView(btnFetchJson);
        topActions1.addView(btnScanLan);
        container.addView(topActions1);

        LinearLayout topActions2 = new LinearLayout(this);
        topActions2.setOrientation(LinearLayout.HORIZONTAL);
        final Button btnRefreshAll = new Button(this);
        btnRefreshAll.setText("Aggiorna Stati");
        final Button btnAllOn = new Button(this);
        btnAllOn.setText("Tutto ON");
        final Button btnAllOff = new Button(this);
        btnAllOff.setText("Tutto OFF");
        topActions2.addView(btnRefreshAll);
        topActions2.addView(btnAllOn);
        topActions2.addView(btnAllOff);
        container.addView(topActions2);

        final LinearLayout listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        container.addView(listContainer);

        final Runnable[] rebuildHolder = new Runnable[1];
        rebuildHolder[0] = new Runnable() {
            @Override
            public void run() {
                tvCtx.setText("FV attuale: " + latestAllPvW + " W | SOC batteria: " + latestSocPct + "%");
                listContainer.removeAllViews();
                for (int i = 0; i < devices.size(); i++) {
                    final EwelinkLanHelper.EwelinkDevice item = devices.get(i);
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setPadding(0, Math.round(4f * d), 0, Math.round(4f * d));

                    String thr = (item.minPvW > 0 || item.minSocPct > 0)
                        ? (" [FV>=" + item.minPvW + "W, SOC>=" + item.minSocPct + "%]") : "";
                    String autoTag = item.autoEnabled ? " [AUTO]" : "";
                    String protoTag = " (" + EwelinkLanHelper.protocolLabel(item.protocol) + ")";

                    TextView tv = new TextView(MainActivity.this);
                    tv.setLayoutParams(new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    tv.setText(item.name + " [" + item.id + "]" + protoTag + autoTag + thr + " \u2022 " + (item.isOn ? "ON" : "OFF") + " \u2022 " + item.lastResult + " (" + item.lastTime + ")" + (item.endpoint.length() > 0 ? "\n" + item.endpoint : ""));
                    tv.setTextColor(item.isOn ? Color.parseColor("#3FB950") : Color.parseColor("#E6EDF3"));
                    tv.setTextSize(11f);

                    final Button bOn = new Button(MainActivity.this);
                    bOn.setText("ON");
                    final Button bOff = new Button(MainActivity.this);
                    bOff.setText("OFF");
                    Button bTog = new Button(MainActivity.this);
                    bTog.setText("Toggle");
                    Button bTest = new Button(MainActivity.this);
                    bTest.setText("Test");
                    Button bEdit = new Button(MainActivity.this);
                    bEdit.setText("Mod");

                    View.OnClickListener cmdClick = new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            final boolean targetOn = (v == bOn) ? true : ((v == bOff) ? false : !item.isOn);
                            final String brUrl = edtBridge.getText().toString().trim();
                            final int pvNow = latestAllPvW;
                            final int socNow = latestSocPct;
                            EwelinkLanHelper.saveBridgeUrl(MainActivity.this, brUrl);
                            pollExecutor.submit(new Callable<Void>() {
                                @Override
                                public Void call() {
                                    EwelinkLanHelper.sendSwitchCommand(brUrl, item, targetOn, pvNow, socNow);
                                    uiHandler.post(new Runnable() {
                                        @Override public void run() {
                                            EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                                            ewelinkConfigDirty = true;
                                            rebuildHolder[0].run();
                                        }
                                    });
                                    return null;
                                }
                            });
                        }
                    };
                    bOn.setOnClickListener(cmdClick);
                    bOff.setOnClickListener(cmdClick);
                    bTog.setOnClickListener(cmdClick);

                    bTest.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            final String brUrl = edtBridge.getText().toString().trim();
                            EwelinkLanHelper.saveBridgeUrl(MainActivity.this, brUrl);
                            pollExecutor.submit(new Callable<Void>() {
                                @Override
                                public Void call() {
                                    EwelinkLanHelper.testDeviceEndpoint(brUrl, item);
                                    uiHandler.post(new Runnable() {
                                        @Override public void run() {
                                            EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                                            ewelinkConfigDirty = true;
                                            rebuildHolder[0].run();
                                        }
                                    });
                                    return null;
                                }
                            });
                        }
                    });

                    bEdit.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showEditDeviceDialog(devices, item, rebuildHolder[0]);
                        }
                    });

                    row.addView(tv);
                    row.addView(bOn);
                    row.addView(bOff);
                    row.addView(bTog);
                    row.addView(bTest);
                    row.addView(bEdit);
                    listContainer.addView(row);
                }
            }
        };

        View.OnClickListener bulkClick = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final boolean turnAllOn = (v == btnAllOn);
                final String brUrl = edtBridge.getText().toString().trim();
                final int pvNow = latestAllPvW;
                final int socNow = latestSocPct;
                final List<EwelinkLanHelper.EwelinkDevice> snapshot = new ArrayList<EwelinkLanHelper.EwelinkDevice>(devices);
                EwelinkLanHelper.saveBridgeUrl(MainActivity.this, brUrl);
                pollExecutor.submit(new Callable<Void>() {
                    @Override
                    public Void call() {
                        for (int i = 0; i < snapshot.size(); i++) {
                            EwelinkLanHelper.sendSwitchCommand(brUrl, snapshot.get(i), turnAllOn, pvNow, socNow);
                        }
                        uiHandler.post(new Runnable() {
                            @Override public void run() {
                                EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                                ewelinkConfigDirty = true;
                                rebuildHolder[0].run();
                            }
                        });
                        return null;
                    }
                });
            }
        };
        btnAllOn.setOnClickListener(bulkClick);
        btnAllOff.setOnClickListener(bulkClick);

        btnRefreshAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String brUrl = edtBridge.getText().toString().trim();
                final List<EwelinkLanHelper.EwelinkDevice> snapshot = new ArrayList<EwelinkLanHelper.EwelinkDevice>(devices);
                EwelinkLanHelper.saveBridgeUrl(MainActivity.this, brUrl);
                pollExecutor.submit(new Callable<Void>() {
                    @Override
                    public Void call() {
                        for (int i = 0; i < snapshot.size(); i++) {
                            EwelinkLanHelper.testDeviceEndpoint(brUrl, snapshot.get(i));
                        }
                        uiHandler.post(new Runnable() {
                            @Override public void run() {
                                EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                                ewelinkConfigDirty = true;
                                rebuildHolder[0].run();
                            }
                        });
                        return null;
                    }
                });
            }
        });

        btnAdd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                EwelinkLanHelper.EwelinkDevice neu = new EwelinkLanHelper.EwelinkDevice(
                    "dev_" + (devices.size() + 1),
                    "Dispositivo " + (devices.size() + 1),
                    edtBridge.getText().toString().trim(),
                    EwelinkLanHelper.PROTO_AUTO,
                    "",
                    0, 0, false, false, "--", "--:--"
                );
                devices.add(neu);
                EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                ewelinkConfigDirty = true;
                rebuildHolder[0].run();
            }
        });

        btnFetchJson.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String brUrl = edtBridge.getText().toString().trim();
                final List<EwelinkLanHelper.EwelinkDevice> snapshot = new ArrayList<EwelinkLanHelper.EwelinkDevice>(devices);
                EwelinkLanHelper.saveBridgeUrl(MainActivity.this, brUrl);
                pollExecutor.submit(new Callable<Void>() {
                    @Override
                    public Void call() {
                        final List<EwelinkLanHelper.EwelinkDevice> fetched = EwelinkLanHelper.fetchFromBridgeJson(brUrl, snapshot);
                        uiHandler.post(new Runnable() {
                            @Override public void run() {
                                devices.clear();
                                devices.addAll(fetched);
                                EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                                ewelinkConfigDirty = true;
                                rebuildHolder[0].run();
                            }
                        });
                        return null;
                    }
                });
            }
        });

        btnScanLan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                btnScanLan.setEnabled(false);
                btnScanLan.setText("Scansione mDNS+LAN...");
                final List<EwelinkLanHelper.EwelinkDevice> snapshot = new ArrayList<EwelinkLanHelper.EwelinkDevice>(devices);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final List<EwelinkLanHelper.EwelinkDevice> found = EwelinkLanHelper.scanLanQuick(getApplicationContext(), snapshot);
                        uiHandler.post(new Runnable() {
                            @Override public void run() {
                                devices.clear();
                                devices.addAll(found);
                                EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                                ewelinkConfigDirty = true;
                                btnScanLan.setEnabled(true);
                                btnScanLan.setText("Scansiona LAN");
                                rebuildHolder[0].run();
                            }
                        });
                    }
                }).start();
            }
        });

        rebuildHolder[0].run();

        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("eWeLink / Sonoff - Controllo LAN")
            .setView(sv)
            .setPositiveButton("Salva", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    EwelinkLanHelper.saveBridgeUrl(MainActivity.this, edtBridge.getText().toString().trim());
                    EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                    ewelinkConfigDirty = true;
                }
            })
            .setNegativeButton("Chiudi", null)
            .show();
    }

    private void showEditDeviceDialog(final List<EwelinkLanHelper.EwelinkDevice> devices, final EwelinkLanHelper.EwelinkDevice current, final Runnable onDone) {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(8f * d);
        box.setPadding(pad, pad, pad, pad);
        sv.addView(box);

        final EditText edtId = new EditText(this);
        edtId.setHint("ID dispositivo (es. 1000853db7)");
        edtId.setText(current.id);

        final EditText edtName = new EditText(this);
        edtName.setHint("Nome dispositivo");
        edtName.setText(current.name);

        final EditText edtEp = new EditText(this);
        edtEp.setHint("URL locale (es. http://192.168.1.105:8081/zeroconf/switch)");
        edtEp.setText(current.endpoint);

        final Spinner spProto = new Spinner(this);
        ArrayAdapter<String> protoAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, EWELINK_PROTO_LABELS);
        protoAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spProto.setAdapter(protoAdapter);
        for (int i = 0; i < EWELINK_PROTO_VALUES.length; i++) {
            if (EWELINK_PROTO_VALUES[i].equals(current.protocol)) {
                spProto.setSelection(i);
                break;
            }
        }

        final EditText edtKey = new EditText(this);
        edtKey.setHint("DeviceKey eWeLink (solo per LAN cifrata AES)");
        edtKey.setText(current.deviceKey);

        final EditText edtMinPv = new EditText(this);
        edtMinPv.setHint("Soglia minima FV (W, 0 = nessuna)");
        edtMinPv.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        edtMinPv.setText(String.valueOf(current.minPvW));

        final EditText edtMinSoc = new EditText(this);
        edtMinSoc.setHint("Soglia minima SOC batteria (%, 0 = nessuna)");
        edtMinSoc.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        edtMinSoc.setText(String.valueOf(current.minSocPct));

        final CheckBox cbAuto = new CheckBox(this);
        cbAuto.setText("Controllo automatico eccesso FV/SOC");
        cbAuto.setTextColor(Color.parseColor("#E6EDF3"));
        cbAuto.setChecked(current.autoEnabled);

        box.addView(edtId);
        box.addView(edtName);
        box.addView(edtEp);
        box.addView(spProto);
        box.addView(edtKey);
        box.addView(edtMinPv);
        box.addView(edtMinSoc);
        box.addView(cbAuto);

        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("Configura Dispositivo eWeLink / Sonoff")
            .setView(sv)
            .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    int idx = devices.indexOf(current);
                    int pvTh = 0, socTh = 0;
                    try { pvTh = Integer.parseInt(edtMinPv.getText().toString().trim()); } catch (Exception ignored) {}
                    try { socTh = Integer.parseInt(edtMinSoc.getText().toString().trim()); } catch (Exception ignored) {}
                    int pIdx = spProto.getSelectedItemPosition();
                    String selProto = (pIdx >= 0 && pIdx < EWELINK_PROTO_VALUES.length) ? EWELINK_PROTO_VALUES[pIdx] : EwelinkLanHelper.PROTO_AUTO;
                    EwelinkLanHelper.EwelinkDevice upd = new EwelinkLanHelper.EwelinkDevice(
                        edtId.getText().toString().trim(),
                        edtName.getText().toString().trim(),
                        edtEp.getText().toString().trim(),
                        selProto,
                        edtKey.getText().toString().trim(),
                        pvTh,
                        socTh,
                        cbAuto.isChecked(),
                        current.isOn,
                        current.lastResult,
                        current.lastTime
                    );
                    if (idx >= 0) devices.set(idx, upd);
                    EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                    ewelinkConfigDirty = true;
                    if (onDone != null) onDone.run();
                }
            })
            .setNeutralButton("Rimuovi", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    devices.remove(current);
                    EwelinkLanHelper.saveDevices(MainActivity.this, devices);
                    ewelinkConfigDirty = true;
                    if (onDone != null) onDone.run();
                }
            })
            .setNegativeButton("Annulla", null)
            .show();
    }

    private void updateCalendarHighlight(TextView tvMonthYear, TextView tvHolidayInfo, DatePicker dp, EditText edtNote) {
        int y = dp.getYear();
        int m = dp.getMonth();
        int d = dp.getDayOfMonth();
        if (tvMonthYear != null) {
            tvMonthYear.setText(CalendarNotesHelper.formatMonthYearLabel(y, m));
        }
        if (tvHolidayInfo != null) {
            String specific = CalendarNotesHelper.getHolidayLabel(y, m, d);
            String monthSum = CalendarNotesHelper.getMonthHolidaysSummary(y, m);
            if (specific.length() > 0) {
                tvHolidayInfo.setText("Festivo selezionato: " + specific + " \u2022 " + monthSum);
                tvHolidayInfo.setTextColor(Color.parseColor("#FF6B6B"));
            } else {
                tvHolidayInfo.setText(monthSum);
                tvHolidayInfo.setTextColor(Color.parseColor("#8B949E"));
            }
        }
        if (edtNote != null) {
            edtNote.setText(CalendarNotesHelper.getNote(this, CalendarNotesHelper.formatKey(y, m, d)));
        }
    }

    private void showCalendarNoteDialog() {
        Calendar now = Calendar.getInstance();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(10f * d);
        box.setPadding(pad, pad, pad, pad);

        final TextView tvMonthYear = new TextView(this);
        tvMonthYear.setTextColor(Color.parseColor("#E3B341"));
        tvMonthYear.setBackgroundColor(Color.parseColor("#241E0E"));
        tvMonthYear.setTextSize(15f);
        tvMonthYear.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        tvMonthYear.setGravity(android.view.Gravity.CENTER);
        tvMonthYear.setPadding(pad, Math.round(6f * d), pad, Math.round(6f * d));

        final TextView tvHolidayInfo = new TextView(this);
        tvHolidayInfo.setTextSize(11f);
        tvHolidayInfo.setPadding(0, Math.round(4f * d), 0, Math.round(4f * d));

        final EditText edtNote = new EditText(this);
        edtNote.setHint("Scrivi nota o evento per la data scelta...");

        final DatePicker dp = new DatePicker(this);
        dp.init(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH), new DatePicker.OnDateChangedListener() {
            @Override
            public void onDateChanged(DatePicker view, int year, int monthOfYear, int dayOfMonth) {
                updateCalendarHighlight(tvMonthYear, tvHolidayInfo, dp, edtNote);
            }
        });

        updateCalendarHighlight(tvMonthYear, tvHolidayInfo, dp, edtNote);

        box.addView(tvMonthYear);
        box.addView(dp);
        box.addView(tvHolidayInfo);
        box.addView(edtNote);

        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("Calendario e Note Evento")
            .setView(box)
            .setPositiveButton("Salva", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    String key = CalendarNotesHelper.formatKey(dp.getYear(), dp.getMonth(), dp.getDayOfMonth());
                    String note = edtNote.getText().toString().trim();
                    CalendarNotesHelper.saveNote(MainActivity.this, key, note);
                    if (note.length() > 0 && (key.equals(CalendarNotesHelper.getTodayKey()) || key.equals(CalendarNotesHelper.getTomorrowKey()))) {
                        CalendarNotesHelper.notifyIfDue(MainActivity.this, key, "SOLAR MASTER PRO - Evento", note);
                    }
                    refreshCalendarEventAlert();
                }
            })
            .setNeutralButton("Cancella Nota", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    String key = CalendarNotesHelper.formatKey(dp.getYear(), dp.getMonth(), dp.getDayOfMonth());
                    CalendarNotesHelper.saveNote(MainActivity.this, key, "");
                    refreshCalendarEventAlert();
                }
            })
            .setNegativeButton("Chiudi", null)
            .show();
    }

    private void refreshCalendarEventAlert() {
        if (txtEventAlertBar == null) return;
        String msg = CalendarNotesHelper.getUpcomingAlertMessage(this);
        if (msg != null && msg.length() > 0) {
            txtEventAlertBar.setText("PROMEMORIA: " + msg);
            txtEventAlertBar.setVisibility(View.VISIBLE);
            String todayKey = CalendarNotesHelper.getTodayKey();
            String tomKey = CalendarNotesHelper.getTomorrowKey();
            if (CalendarNotesHelper.getNote(this, todayKey).length() > 0) {
                CalendarNotesHelper.notifyIfDue(this, todayKey, "SOLAR MASTER PRO - Oggi", msg);
            } else if (CalendarNotesHelper.getNote(this, tomKey).length() > 0) {
                CalendarNotesHelper.notifyIfDue(this, tomKey, "SOLAR MASTER PRO - Domani", msg);
            }
        } else {
            txtEventAlertBar.setText("");
            txtEventAlertBar.setVisibility(View.GONE);
        }
    }

    private void enterIdleMode() {
        isIdleMode = true;
        if (idleOverlay != null) idleOverlay.setVisibility(View.VISIBLE);
        if (rootContainer != null) rootContainer.setVisibility(View.GONE);
        refreshDateTimeHeader();
        InverterConfig cfg = InverterConfig.load(this);
        updateBrightness(cfg.nightStartHour, cfg.nightEndHour);
    }

    private void exitIdleMode() {
        isIdleMode = false;
        if (idleOverlay != null) idleOverlay.setVisibility(View.GONE);
        if (rootContainer != null) rootContainer.setVisibility(View.VISIBLE);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev != null && ev.getAction() == MotionEvent.ACTION_DOWN) {
            boolean wasIdle = isIdleMode;
            if (wasIdle) exitIdleMode();
            if (screenMode == SCREEN_AUTO) {
                touchBoostUntilMs = System.currentTimeMillis() + TOUCH_BOOST_MS;
                InverterConfig cfg = InverterConfig.load(this);
                updateBrightness(cfg.nightStartHour, cfg.nightEndHour);
            }
            if (wasIdle) return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void refreshDateTimeHeader() {
        Date nowDate = new Date();
        if (txtDateTime != null) {
            SimpleDateFormat sdf = new SimpleDateFormat("EEE dd MMM yyyy \u2022 HH:mm:ss", Locale.ITALIAN);
            String s = sdf.format(nowDate);
            if (s.length() > 1) s = s.substring(0, 1).toUpperCase(Locale.ITALIAN) + s.substring(1);
            txtDateTime.setText(s);
        }
        if (txtIdleDate != null) {
            SimpleDateFormat dSdf = new SimpleDateFormat("EEE dd MMM yyyy", Locale.ITALIAN);
            txtIdleDate.setText(dSdf.format(nowDate).toUpperCase(Locale.ITALIAN));
        }
        if (txtIdleTime != null) {
            SimpleDateFormat tSdf = new SimpleDateFormat("HH:mm:ss", Locale.ITALIAN);
            txtIdleTime.setText(tSdf.format(nowDate));
        }
    }

    private void refreshGesenuBar() {
        if (txtGesenuBottom != null) {
            txtGesenuBottom.setText(GesenuMaracalagonisHelper.getSintesiConferimento(gesenuZona));
        }
    }

    private void applyWeatherToBar(final WeatherHelper.WeatherForecast wf) {
        if (wf == null || txtWeatherBottom == null) return;
        uiHandler.post(new Runnable() {
            @Override public void run() {
                txtWeatherBottom.setText("METEO [" + wf.locationLabel + "] \u2022 Oggi: " + wf.todaySummary + " | Domani: " + wf.tomorrowSummary);
            }
        });
    }

    private void showWeatherDialog() {
        final EditText inputCity = new EditText(this);
        inputCity.setText(WeatherHelper.getCityName(this));
        final boolean currentGps = WeatherHelper.isUseGps(this);
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("Posizione Meteo (GPS o Comune)")
            .setMessage("Modalita' attuale: " + (currentGps ? "GPS tablet (con fallback Comune)" : "Comune manuale") + "\nInserisci comune/localita':")
            .setView(inputCity)
            .setPositiveButton("Usa Comune", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    WeatherHelper.saveLocationPrefs(MainActivity.this, false, inputCity.getText().toString());
                    pollExecutor.submit(new Callable<Void>() {
                        @Override public Void call() {
                            applyWeatherToBar(WeatherHelper.getCachedOrFetch(getApplicationContext(), true));
                            return null;
                        }
                    });
                }
            })
            .setNeutralButton("Usa GPS", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    WeatherHelper.saveLocationPrefs(MainActivity.this, true, inputCity.getText().toString());
                    pollExecutor.submit(new Callable<Void>() {
                        @Override public Void call() {
                            applyWeatherToBar(WeatherHelper.getCachedOrFetch(getApplicationContext(), true));
                            return null;
                        }
                    });
                }
            })
            .setNegativeButton("Chiudi", null)
            .show();
    }

    private void stylePillButton(Button btn, String text, int fillColor, int strokeColor, int textColor) {
        if (btn == null) return;
        float d = getResources().getDisplayMetrics().density;
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(6f * d);
        gd.setStroke(Math.max(1, Math.round(1.5f * d)), strokeColor);
        btn.setBackgroundDrawable(gd);
        btn.setTextColor(textColor);
        btn.setText(text);
    }

    private void styleBadge(TextView tv, int fillColor, int strokeColor, int textColor) {
        if (tv == null) return;
        float d = getResources().getDisplayMetrics().density;
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(5f * d);
        gd.setStroke(Math.max(1, Math.round(1f * d)), strokeColor);
        tv.setBackgroundDrawable(gd);
        tv.setTextColor(textColor);
        int px = Math.round(6f * d), py = Math.round(3f * d);
        tv.setPadding(px, py, px, py);
    }

    private void updateTopButtonStyles(boolean refreshing) {
        stylePillButton(btnInterval, formatIntervalLabel(pollIntervalSec), Color.parseColor("#162B44"), Color.parseColor("#58A6FF"), Color.parseColor("#79C0FF"));
        if (refreshing) {
            stylePillButton(btnRefresh, "Lettura...", Color.parseColor("#3A2B10"), Color.parseColor("#E3B341"), Color.parseColor("#F2CC60"));
        } else {
            stylePillButton(btnRefresh, "Aggiorna", Color.parseColor("#133322"), Color.parseColor("#3FB950"), Color.parseColor("#56D364"));
        }
        if (screenMode == SCREEN_BRIGHT) {
            stylePillButton(btnScreen, "Schermo: 100%", Color.parseColor("#3A2B10"), Color.parseColor("#E3B341"), Color.parseColor("#F2CC60"));
        } else if (screenMode == SCREEN_NIGHT) {
            stylePillButton(btnScreen, "Schermo: Notte", Color.parseColor("#21262D"), Color.parseColor("#8B949E"), Color.parseColor("#C9D1D9"));
        } else {
            stylePillButton(btnScreen, "Schermo: Auto", Color.parseColor("#11323A"), Color.parseColor("#39C5CF"), Color.parseColor("#56D4DD"));
        }
        if (isMuted) {
            stylePillButton(btnMute, "Audio: OFF", Color.parseColor("#36191D"), Color.parseColor("#FF6B6B"), Color.parseColor("#FF8E8E"));
        } else {
            stylePillButton(btnMute, "Audio: ON", Color.parseColor("#133322"), Color.parseColor("#3FB950"), Color.parseColor("#56D364"));
        }
        if (hasActiveAlarm && !alarmAcked) {
            stylePillButton(btnAckAlarm, "Ack Allarmi", Color.parseColor("#5C1111"), Color.parseColor("#FF6B6B"), Color.parseColor("#FFFFFF"));
        } else if (alarmAcked) {
            stylePillButton(btnAckAlarm, "Ack OK", Color.parseColor("#3A2B10"), Color.parseColor("#E3B341"), Color.parseColor("#F2CC60"));
        } else {
            stylePillButton(btnAckAlarm, "Ack Allarmi", Color.parseColor("#1E242C"), Color.parseColor("#484F58"), Color.parseColor("#8B949E"));
        }
        stylePillButton(btnEwelink, "eWeLink", Color.parseColor("#122B36"), Color.parseColor("#39C5CF"), Color.parseColor("#56D4DD"));
        stylePillButton(btnSettings, "Impostazioni", Color.parseColor("#1C2128"), Color.parseColor("#30363D"), Color.parseColor("#C9D1D9"));
    }

    private String formatIntervalLabel(int sec) {
        if (sec >= 60 && sec % 60 == 0) return "Int: " + (sec / 60) + "m";
        return "Int: " + sec + "s";
    }

    private void loadPollInterval() {
        int saved = getSharedPreferences("MonitorFVPrefs", MODE_PRIVATE).getInt("poll_interval_sec", MIN_POLL_SEC);
        if (saved < MIN_POLL_SEC || saved > MAX_POLL_SEC || (saved % STEP_POLL_SEC != 0)) saved = MIN_POLL_SEC;
        pollIntervalSec = saved;
    }

    private void cyclePollInterval() {
        int next = pollIntervalSec + STEP_POLL_SEC;
        if (next > MAX_POLL_SEC) next = MIN_POLL_SEC;
        pollIntervalSec = next;
        getSharedPreferences("MonitorFVPrefs", MODE_PRIVATE).edit().putInt("poll_interval_sec", pollIntervalSec).apply();
        updateTopButtonStyles(manualRefreshRequested);
        synchronized (pollLock) { pollLock.notifyAll(); }
    }

    private void registerNetReceiver() {
        netReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                updateWifiIndicator();
                if (isNetworkConnected()) {
                    manualRefreshRequested = true;
                    synchronized (pollLock) { pollLock.notifyAll(); }
                }
            }
        };
        try { registerReceiver(netReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION)); } catch (Exception ignored) {}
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

    private void updateWifiIndicator() {
        if (wifiSignalView == null) return;
        boolean conn = isNetworkConnected();
        int rssi = -127;
        if (conn) {
            try {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null && wm.getConnectionInfo() != null) rssi = wm.getConnectionInfo().getRssi();
            } catch (Exception ignored) {}
        }
        wifiSignalView.setSignalState(conn, rssi);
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
        if (rootContainer != null) rootContainer.setPadding(b + dx, b + dy, b + (s - dx), b + (s - dy));
        if (idleOverlay != null) idleOverlay.setPadding(16 + dx * 2, 16 + dy * 2, 16 + (s - dx) * 2, 16 + (s - dy) * 2);
    }

    private void showLuxDetail() {
        InverterConfig cfg = InverterConfig.load(this);
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("Dettaglio Off-Grid (2x SNA6000)")
            .setMessage(fmtLux("LUXPOWER #1", lastL1, cfg.lux1Enabled) + "\n\n" + fmtLux("LUXPOWER #2", lastL2, cfg.lux2Enabled))
            .setPositiveButton("Chiudi", null).show();
    }

    private String fmtLux(String n, LuxpowerClient.LuxData d, boolean enabled) {
        if (!enabled) return n + ": DISABILITATO";
        if (d == null) return n + ": in attesa...";
        if (!d.online) return n + ": OFFLINE\nErrore: " + d.errorMsg;
        String sg = (d.battPowerW >= 0) ? "+" : "";
        return String.format(Locale.US,
            "%s: ONLINE\n  FV: %d W (FV1: %d W @ %.1fV | FV2: %d W @ %.1fV)\n  Carico EPS: %d W (%.2f Hz)\n  Batteria: %d%% (SOH %d%% | %s%d W | %.1f V)\n  Oggi: FV %.1f kWh | Carico %.1f kWh | Batt +%.1f / -%.1f kWh\n  Temp: Int %dC | Rad %dC",
            n, d.pvPowerW, d.pv1PowerW, d.pv1Volt, d.pv2PowerW, d.pv2Volt,
            d.loadPowerW, d.epsFreqHz, d.soc, d.soh, sg, d.battPowerW, d.battVolt,
            d.dailyPvKwh, d.dailyLoadKwh, d.dailyBattChgKwh, d.dailyBattDischgKwh,
            d.tempInnerC, d.tempRadiatorC);
    }

    private void showDeyeDetail() {
        InverterConfig cfg = InverterConfig.load(this);
        new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK)
            .setTitle("Dettaglio On-Grid RID (2x Deye SG05)")
            .setMessage(fmtDeye("DEYE SG05 #1", lastD1, cfg.deye1Enabled) + "\n\n" + fmtDeye("DEYE SG05 #2", lastD2, cfg.deye2Enabled))
            .setPositiveButton("Chiudi", null).show();
    }

    private String fmtDeye(String n, DeyeSolarmanClient.DeyeData d, boolean enabled) {
        if (!enabled) return n + ": DISABILITATO";
        if (d == null) return n + ": in attesa...";
        if (!d.online) return n + ": OFFLINE\nErrore: " + d.errorMsg;
        String battLine = d.hasBattery
            ? String.format(Locale.US, "\n  Batteria: %d%% (%+d W | %.2f V)", d.soc, d.battPowerW, d.battVolt)
            : "";
        return String.format(Locale.US, "%s: ONLINE\n  FV: %d W (FV1: %d W | FV2: %d W)\n  Immissione RID: %d W\n  Oggi immessi: %.1f kWh%s\n  Temp: DC %.1fC | AC %.1fC",
            n, d.pvPowerW, d.pv1PowerW, d.pv2PowerW, d.gridExportW, d.dailyExportKwh, battLine, d.tempDcC, d.tempAcC);
    }

    @Override
    protected void onResume() {
        super.onResume();
        InverterConfig cfg = InverterConfig.load(this);
        updateBrightness(cfg.nightStartHour, cfg.nightEndHour);
        refreshDateTimeHeader();
        refreshGesenuBar();
        refreshCalendarEventAlert();
        updateWifiIndicator();
        updateTopButtonStyles(manualRefreshRequested);
        synchronized (pollLock) { pollLock.notifyAll(); }
    }

    private boolean isNightHour(int sH, int eH) {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return (sH != eH) && ((sH > eH) ? (h >= sH || h < eH) : (h >= sH && h < eH));
    }

    private void updateBrightness(int sH, int eH) {
        float t;
        if (screenMode == SCREEN_BRIGHT) {
            t = 1.0f;
        } else if (screenMode == SCREEN_NIGHT) {
            t = BRIGHT_DIM_NIGHT;
        } else {
            boolean night = isNightHour(sH, eH);
            t = (System.currentTimeMillis() < touchBoostUntilMs) ? BRIGHT_TOUCH_BOOST : (night ? BRIGHT_DIM_NIGHT : BRIGHT_DIM_DAY);
        }
        if (Math.abs(t - curBright) > 0.005f) {
            curBright = t;
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = t;
            getWindow().setAttributes(lp);
        }
    }

    private void handleAlarm(String alarmSummary, boolean luxAl, boolean deyeAl, boolean isNight, boolean quietNight) {
        boolean active = alarmSummary.length() > 0;
        if (!active) {
            hasActiveAlarm = false;
            alarmAcked = false;
            lastAlarmSummary = "";
            lastBeepMs = 0L;
        } else if (!hasActiveAlarm || !alarmSummary.equals(lastAlarmSummary)) {
            hasActiveAlarm = true;
            alarmAcked = false;
            lastAlarmSummary = alarmSummary;
        }
        if (txtAlarmBanner != null) {
            if (active) {
                txtAlarmBanner.setText("ALLARME: " + alarmSummary);
                txtAlarmBanner.setVisibility(View.VISIBLE);
            } else {
                txtAlarmBanner.setText("");
                txtAlarmBanner.setVisibility(View.GONE);
            }
        }
        panelLux.setBackgroundColor(luxAl ? C_ALARM : C_NORM);
        panelDeye.setBackgroundColor(deyeAl ? C_ALARM : C_NORM);
        if (active && !alarmAcked && !(quietNight && isNight)) {
            long nowMs = System.currentTimeMillis();
            if (!isMuted && toneGen != null && (nowMs - lastBeepMs >= BEEP_CD_MS)) {
                lastBeepMs = nowMs;
                toneGen.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 350);
            }
        }
    }

    private LuxpowerClient.LuxData awaitLux(Future<LuxpowerClient.LuxData> f) {
        try { return f.get(); } catch (Exception e) { LuxpowerClient.LuxData x = new LuxpowerClient.LuxData(); x.errorMsg = "Interrotta"; return x; }
    }
    private DeyeSolarmanClient.DeyeData awaitDeye(Future<DeyeSolarmanClient.DeyeData> f) {
        try { return f.get(); } catch (Exception e) { DeyeSolarmanClient.DeyeData x = new DeyeSolarmanClient.DeyeData(); x.errorMsg = "Interrotta"; return x; }
    }
    private String stLbl(boolean enabled, boolean on, boolean offAl) {
        if (!enabled) return "DISAB";
        return on ? "OK" : (offAl ? "OFFLINE" : "ATTESA");
    }

    private static String formatAutonomy(double capKwh, int socPct, int netBattW) {
        if (capKwh <= 0.0 || socPct <= 0 || netBattW >= -50) return "";
        double remKwh = capKwh * (socPct / 100.0);
        double drawKw = (-netBattW) / 1000.0;
        double hrs = remKwh / drawKw;
        if (hrs <= 0.0 || hrs > 99.0) return "";
        int totalMin = (int) Math.round(hrs * 60.0);
        int h = totalMin / 60;
        int m = totalMin % 60;
        return (h > 0) ? ("~" + h + "h" + String.format(Locale.US, "%02dm", m)) : ("~" + m + "m");
    }

    private void startPollingLoop() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                int l1F = 0, l2F = 0, d1F = 0, d2F = 0;
                LuxpowerClient.LuxData cL1 = null, cL2 = null;
                DeyeSolarmanClient.DeyeData cD1 = null, cD2 = null;
                List<EwelinkLanHelper.EwelinkDevice> autoDevices = new ArrayList<EwelinkLanHelper.EwelinkDevice>();

                while (isRunning) {
                    final InverterConfig cfg = InverterConfig.load(getApplicationContext());
                    final boolean forceWeather = manualRefreshRequested;

                    if (isNetworkConnected()) {
                        pollExecutor.submit(new Callable<Void>() {
                            @Override public Void call() {
                                applyWeatherToBar(WeatherHelper.getCachedOrFetch(getApplicationContext(), forceWeather));
                                return null;
                            }
                        });
                    }

                    if (!isNetworkConnected()) {
                        uiHandler.post(new Runnable() { @Override public void run() {
                            updateBrightness(cfg.nightStartHour, cfg.nightEndHour); applyPixelShift(); updateWifiIndicator();
                            refreshDateTimeHeader(); refreshGesenuBar(); refreshCalendarEventAlert();
                            manualRefreshRequested = false;
                            updateTopButtonStyles(false);
                        }});
                        waitNextCycle();
                        continue;
                    }

                    Future<LuxpowerClient.LuxData> fL1 = cfg.lux1Enabled
                        ? pollExecutor.submit(new Callable<LuxpowerClient.LuxData>() { @Override public LuxpowerClient.LuxData call() { return LuxpowerClient.readInverter(cfg.lux1Ip, InverterConfig.LUX_PORT, cfg.lux1DongleSn, cfg.lux1InvSn); } })
                        : null;
                    Future<LuxpowerClient.LuxData> fL2 = cfg.lux2Enabled
                        ? pollExecutor.submit(new Callable<LuxpowerClient.LuxData>() { @Override public LuxpowerClient.LuxData call() { return LuxpowerClient.readInverter(cfg.lux2Ip, InverterConfig.LUX_PORT, cfg.lux2DongleSn, cfg.lux2InvSn); } })
                        : null;
                    Future<DeyeSolarmanClient.DeyeData> fD1 = cfg.deye1Enabled
                        ? pollExecutor.submit(new Callable<DeyeSolarmanClient.DeyeData>() { @Override public DeyeSolarmanClient.DeyeData call() { return DeyeSolarmanClient.readInverter(cfg.deye1Ip, InverterConfig.DEYE_PORT, cfg.deye1LoggerSn); } })
                        : null;
                    Future<DeyeSolarmanClient.DeyeData> fD2 = cfg.deye2Enabled
                        ? pollExecutor.submit(new Callable<DeyeSolarmanClient.DeyeData>() { @Override public DeyeSolarmanClient.DeyeData call() { return DeyeSolarmanClient.readInverter(cfg.deye2Ip, InverterConfig.DEYE_PORT, cfg.deye2LoggerSn); } })
                        : null;

                    LuxpowerClient.LuxData rL1 = (fL1 != null) ? awaitLux(fL1) : new LuxpowerClient.LuxData();
                    LuxpowerClient.LuxData rL2 = (fL2 != null) ? awaitLux(fL2) : new LuxpowerClient.LuxData();
                    DeyeSolarmanClient.DeyeData rD1 = (fD1 != null) ? awaitDeye(fD1) : new DeyeSolarmanClient.DeyeData();
                    DeyeSolarmanClient.DeyeData rD2 = (fD2 != null) ? awaitDeye(fD2) : new DeyeSolarmanClient.DeyeData();

                    if (!cfg.lux1Enabled) { l1F = 0; cL1 = null; }
                    if (!cfg.lux2Enabled) { l2F = 0; cL2 = null; }
                    if (!cfg.deye1Enabled) { d1F = 0; cD1 = null; }
                    if (!cfg.deye2Enabled) { d2F = 0; cD2 = null; }

                    final LuxpowerClient.LuxData l1 = cfg.lux1Enabled ? (rL1.online ? (cL1 = rL1) : ((++l1F < MAX_FAILS && cL1 != null) ? cL1 : rL1)) : rL1;
                    if (cfg.lux1Enabled && rL1.online) l1F = 0;
                    final LuxpowerClient.LuxData l2 = cfg.lux2Enabled ? (rL2.online ? (cL2 = rL2) : ((++l2F < MAX_FAILS && cL2 != null) ? cL2 : rL2)) : rL2;
                    if (cfg.lux2Enabled && rL2.online) l2F = 0;
                    final DeyeSolarmanClient.DeyeData d1 = cfg.deye1Enabled ? (rD1.online ? (cD1 = rD1) : ((++d1F < MAX_FAILS && cD1 != null) ? cD1 : rD1)) : rD1;
                    if (cfg.deye1Enabled && rD1.online) d1F = 0;
                    final DeyeSolarmanClient.DeyeData d2 = cfg.deye2Enabled ? (rD2.online ? (cD2 = rD2) : ((++d2F < MAX_FAILS && cD2 != null) ? cD2 : rD2)) : rD2;
                    if (cfg.deye2Enabled && rD2.online) d2F = 0;

                    final boolean l1Off = cfg.lux1Enabled && l1F >= MAX_FAILS;
                    final boolean l2Off = cfg.lux2Enabled && l2F >= MAX_FAILS;
                    final boolean d1Off = cfg.deye1Enabled && d1F >= MAX_FAILS;
                    final boolean d2Off = cfg.deye2Enabled && d2F >= MAX_FAILS;

                    final int tLPv = l1.pvPowerW + l2.pvPowerW, tLLoad = l1.loadPowerW + l2.loadPowerW, tLBatt = l1.battPowerW + l2.battPowerW;
                    final double tLDPv = l1.dailyPvKwh + l2.dailyPvKwh, tLDLoad = l1.dailyLoadKwh + l2.dailyLoadKwh;
                    final boolean anyLux = l1.online || l2.online, anyDeye = d1.online || d2.online, anyOn = anyLux || anyDeye;
                    final double vBat = (l1.online && l1.battVolt > 0.0) ? l1.battVolt
                        : ((l2.online && l2.battVolt > 0.0) ? l2.battVolt : (l1.online ? l1.battVolt : l2.battVolt));
                    final int soc = (l1.online && (l1.soc > 0 || l1.battVolt > 0.0)) ? l1.soc
                        : ((l2.online && (l2.soc > 0 || l2.battVolt > 0.0)) ? l2.soc : (l1.online ? l1.soc : l2.soc));
                    final int maxLT = Math.max(l1.online ? l1.tempRadiatorC : 0, l2.online ? l2.tempRadiatorC : 0);

                    final int tDPv = d1.pvPowerW + d2.pvPowerW, tDGrid = d1.gridExportW + d2.gridExportW;
                    final double tDDay = d1.dailyExportKwh + d2.dailyExportKwh;
                    final double maxDT = Math.max(d1.online ? d1.tempAcC : 0.0, d2.online ? d2.tempAcC : 0.0);

                    final boolean deyeHasBatt = (d1.online && d1.hasBattery) || (d2.online && d2.hasBattery);
                    final int deyeBattSoc = (d1.online && d1.hasBattery && d2.online && d2.hasBattery)
                        ? Math.round((d1.soc + d2.soc) / 2.0f)
                        : ((d1.online && d1.hasBattery) ? d1.soc : ((d2.online && d2.hasBattery) ? d2.soc : 0));
                    final double deyeBattV = (d1.online && d1.hasBattery) ? d1.battVolt : ((d2.online && d2.hasBattery) ? d2.battVolt : 0.0);
                    final int deyeBattW = (d1.hasBattery ? d1.battPowerW : 0) + (d2.hasBattery ? d2.battPowerW : 0);

                    final boolean ovl = anyLux && (tLLoad >= ((l1.online && l2.online) ? OVERLOAD_PAR_W : OVERLOAD_ONE_W));
                    final boolean lowSoc = anyLux && (soc < cfg.lowSocThreshold);
                    final boolean luxAl = l1Off || l2Off || lowSoc || ovl, deyeAl = d1Off || d2Off;

                    final StringBuilder alSb = new StringBuilder();
                    if (l1Off) alSb.append("LUX #1 OFFLINE");
                    if (l2Off) { if (alSb.length() > 0) alSb.append(" \u2022 "); alSb.append("LUX #2 OFFLINE"); }
                    if (d1Off) { if (alSb.length() > 0) alSb.append(" \u2022 "); alSb.append("DEYE #1 OFFLINE"); }
                    if (d2Off) { if (alSb.length() > 0) alSb.append(" \u2022 "); alSb.append("DEYE #2 OFFLINE"); }
                    if (lowSoc) { if (alSb.length() > 0) alSb.append(" \u2022 "); alSb.append("SOC BASSO (" + soc + "% < " + cfg.lowSocThreshold + "%)"); }
                    if (ovl) { if (alSb.length() > 0) alSb.append(" \u2022 "); alSb.append("SOVRACCARICO (" + tLLoad + " W)"); }
                    final String alarmSummary = alSb.toString();

                    final int allPvNow = tLPv + tDPv;
                    if (anyOn) {
                        if (ewelinkConfigDirty) {
                            autoDevices = EwelinkLanHelper.loadDevices(getApplicationContext());
                            ewelinkConfigDirty = false;
                        }
                        String brUrl = EwelinkLanHelper.getBridgeUrl(getApplicationContext());
                        boolean autoChanged = false;
                        for (int i = 0; i < autoDevices.size(); i++) {
                            EwelinkLanHelper.EwelinkDevice dev = autoDevices.get(i);
                            if (!dev.autoEnabled) continue;
                            if (!dev.isOn && EwelinkLanHelper.isTurnOnAllowed(dev, allPvNow, soc)) {
                                dev.autoHoldCycles++;
                                if (dev.autoHoldCycles >= 2) {
                                    if (EwelinkLanHelper.sendSwitchCommand(brUrl, dev, true, allPvNow, soc)) {
                                        autoChanged = true;
                                    }
                                    dev.autoHoldCycles = 0;
                                }
                            } else if (dev.isOn && EwelinkLanHelper.isTurnOffNeededForAuto(dev, allPvNow, soc)) {
                                dev.autoHoldCycles++;
                                if (dev.autoHoldCycles >= 2) {
                                    if (EwelinkLanHelper.sendSwitchCommand(brUrl, dev, false, allPvNow, soc)) {
                                        autoChanged = true;
                                    }
                                    dev.autoHoldCycles = 0;
                                }
                            } else {
                                dev.autoHoldCycles = 0;
                            }
                        }
                        if (autoChanged) {
                            EwelinkLanHelper.saveDevices(getApplicationContext(), autoDevices);
                        }
                    }

                    final boolean nightNow = isNightHour(cfg.nightStartHour, cfg.nightEndHour);
                    uiHandler.post(new Runnable() { @Override public void run() {
                        lastL1 = l1; lastL2 = l2; lastD1 = d1; lastD2 = d2;
                        updateBrightness(cfg.nightStartHour, cfg.nightEndHour); applyPixelShift(); updateWifiIndicator();
                        refreshDateTimeHeader(); refreshGesenuBar(); refreshCalendarEventAlert();

                        final int allPv = tLPv + tDPv;
                        latestAllPvW = allPv;
                        latestSocPct = soc;
                        gaugePvTotal.setGaugeState("PRODUZIONE TOTALE", String.format(Locale.US, "%.1f kW", allPv / 1000f),
                            "Off " + tLPv + "W + On " + tDPv + "W", allPv / Math.max(12000f, allPv), Color.parseColor("#E3B341"));
                        gaugeLuxPv.setGaugeState("PRODUZIONE LUXPOWER", tLPv + " W",
                            "2x SNA6000", tLPv / Math.max(8000f, tLPv), Color.parseColor("#F0883E"));
                        gaugeDeyePv.setGaugeState("PRODUZIONE DEYE", tDPv + " W",
                            "2x SG05", tDPv / Math.max(8000f, tDPv), Color.parseColor("#A371F7"));

                        final int loadCol = ovl ? Color.parseColor("#FF6B6B") : Color.parseColor("#58A6FF");
                        gaugeLoad.setGaugeState("CONSUMO ABITAZIONE", tLLoad + " W",
                            ovl ? "SOVRACCARICO" : "RID " + tDGrid + " W", tLLoad / Math.max(10000f, tLLoad), loadCol);

                        final int luxSocCol = lowSoc ? Color.parseColor("#FF6B6B") : Color.parseColor("#3FB950");
                        String autoStr = formatAutonomy(cfg.batteryCapacityKwh, soc, tLBatt);
                        String luxBatSub = (tLBatt >= 0 ? "+" : "") + tLBatt + "W | " + String.format(Locale.US, "%.1fV", vBat)
                            + (autoStr.length() > 0 ? (" | " + autoStr) : "");
                        gaugeLuxSoc.setGaugeState("BATTERIA PRINCIPALE LUXPOWER", soc + "%", luxBatSub, soc / 100f, luxSocCol);

                        if (deyeHasBatt) {
                            gaugeDeyeSoc.setGaugeState("BATTERIA DEYE", deyeBattSoc + "%",
                                String.format(Locale.US, "%+dW | %.1fV", deyeBattW, deyeBattV), deyeBattSoc / 100f, Color.parseColor("#39C5CF"));
                        } else {
                            gaugeDeyeSoc.setGaugeState("IMMISSIONE RID DEYE", anyDeye ? (tDGrid + " W") : "-- W",
                                anyDeye ? String.format(Locale.US, "Oggi: %.1f kWh", tDDay) : "In attesa",
                                anyDeye ? (Math.max(0, tDGrid) / Math.max(8000f, Math.max(0, tDGrid))) : 0f, Color.parseColor("#39C5CF"));
                        }

                        energyFlowBar.setFlowAndTemps(allPv, tLBatt, tLLoad, tDGrid, ovl, maxLT, maxDT);

                        txtLuxTotBadge.setText("LUX FV TOT: " + tLPv + " W");
                        txtLuxMppt1.setText("MPPT1: " + l1.pv1PowerW + " W");
                        txtLuxMppt2.setText("MPPT2: " + l1.pv2PowerW + " W");
                        txtLuxMppt3.setText("MPPT3: " + l2.pv1PowerW + " W");
                        txtLuxMppt4.setText("MPPT4: " + l2.pv2PowerW + " W");
                        txtLuxSummary.setText(String.format(Locale.US, "Carico: %d W | Oggi: FV %.1f / Casa %.1f kWh | INV1: %s | INV2: %s",
                            tLLoad, tLDPv, tLDLoad, stLbl(cfg.lux1Enabled, l1.online, l1Off), stLbl(cfg.lux2Enabled, l2.online, l2Off)));

                        txtDeyeTotBadge.setText("DEYE FV TOT: " + tDPv + " W");
                        txtDeyeMppt1.setText("MPPT1: " + d1.pv1PowerW + " W");
                        txtDeyeMppt2.setText("MPPT2: " + d1.pv2PowerW + " W");
                        txtDeyeMppt3.setText("MPPT3: " + d2.pv1PowerW + " W");
                        txtDeyeMppt4.setText("MPPT4: " + d2.pv2PowerW + " W");
                        txtDeyeSummary.setText(String.format(Locale.US, "RID: %d W | Oggi imm.: %.1f kWh | INV1: %s | INV2: %s",
                            tDGrid, tDDay, stLbl(cfg.deye1Enabled, d1.online, d1Off), stLbl(cfg.deye2Enabled, d2.online, d2Off)));

                        if (anyOn) {
                            long ms = System.currentTimeMillis();
                            if (lastChartMs == 0L || (ms - lastChartMs >= CHART_INT_MS)) { lastChartMs = ms; solarChart.addSample(allPv, soc, tLLoad); }
                        }
                        handleAlarm(alarmSummary, luxAl, deyeAl, nightNow, cfg.quietNightAlarms);
                        manualRefreshRequested = false;
                        updateTopButtonStyles(false);
                    }});
                    waitNextCycle();
                }
            }
        }).start();
    }

    private void waitNextCycle() {
        manualRefreshRequested = false;
        long waitUntil = System.currentTimeMillis() + (pollIntervalSec * 1000L);
        synchronized (pollLock) {
            while (isRunning && !manualRefreshRequested) {
                long rem = waitUntil - System.currentTimeMillis();
                if (rem <= 0L) break;
                try { pollLock.wait(rem); } catch (InterruptedException ignored) { break; }
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isRunning = false;
        uiHandler.removeCallbacks(idleTickRunnable);
        synchronized (pollLock) { pollLock.notifyAll(); }
        try { if (netReceiver != null) unregisterReceiver(netReceiver); } catch (Exception ignored) {}
        pollExecutor.shutdownNow();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        if (toneGen != null) { toneGen.release(); toneGen = null; }
    }
}
