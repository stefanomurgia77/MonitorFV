package it.monitor.fv;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.json.JSONArray;
import org.json.JSONObject;

public class EwelinkLanHelper {
    private static final String PREFS_NAME = "MonitorFVEwelinkLan";
    private static final String KEY_BRIDGE_URL = "bridge_url";
    private static final String KEY_DEVICES_JSON = "devices_json";

    public static final class EwelinkDevice {
        public final String id;
        public final String name;
        public final String endpoint;
        public final int minPvW;
        public final int minSocPct;
        public boolean isOn;
        public String lastResult;
        public String lastTime;

        public EwelinkDevice(String id, String name, String endpoint, boolean isOn) {
            this(id, name, endpoint, 0, 0, isOn, "--", "--:--");
        }

        public EwelinkDevice(String id, String name, String endpoint, boolean isOn, String lastResult, String lastTime) {
            this(id, name, endpoint, 0, 0, isOn, lastResult, lastTime);
        }

        public EwelinkDevice(String id, String name, String endpoint, int minPvW, int minSocPct,
                             boolean isOn, String lastResult, String lastTime) {
            this.id = id;
            this.name = name;
            this.endpoint = endpoint;
            this.minPvW = Math.max(0, minPvW);
            this.minSocPct = Math.max(0, Math.min(100, minSocPct));
            this.isOn = isOn;
            this.lastResult = (lastResult == null || lastResult.length() == 0) ? "--" : lastResult;
            this.lastTime = (lastTime == null || lastTime.length() == 0) ? "--:--" : lastTime;
        }
    }

    public static String getBridgeUrl(Context ctx) {
        if (ctx == null) return "";
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_BRIDGE_URL, "");
    }

    public static void saveBridgeUrl(Context ctx, String url) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BRIDGE_URL, url == null ? "" : url.trim())
            .apply();
    }

    public static List<EwelinkDevice> loadDevices(Context ctx) {
        List<EwelinkDevice> list = new ArrayList<EwelinkDevice>();
        if (ctx == null) return list;
        String raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_DEVICES_JSON, "");
        if (raw == null || raw.trim().length() == 0) {
            list.add(new EwelinkDevice("sonoff_1", "Sonoff / eWeLink #1", "", 0, 0, false, "--", "--:--"));
            return list;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new EwelinkDevice(
                    o.optString("id", "dev_" + (i + 1)),
                    o.optString("name", "Dispositivo " + (i + 1)),
                    o.optString("endpoint", ""),
                    o.optInt("minPvW", 0),
                    o.optInt("minSocPct", 0),
                    o.optBoolean("on", false),
                    o.optString("res", "--"),
                    o.optString("ts", "--:--")
                ));
            }
        } catch (Exception ignored) {
        }
        if (list.isEmpty()) {
            list.add(new EwelinkDevice("sonoff_1", "Sonoff / eWeLink #1", "", 0, 0, false, "--", "--:--"));
        }
        return list;
    }

    public static void saveDevices(Context ctx, List<EwelinkDevice> list) {
        if (ctx == null || list == null) return;
        JSONArray arr = new JSONArray();
        try {
            for (int i = 0; i < list.size(); i++) {
                EwelinkDevice d = list.get(i);
                JSONObject o = new JSONObject();
                o.put("id", d.id);
                o.put("name", d.name);
                o.put("endpoint", d.endpoint);
                o.put("minPvW", d.minPvW);
                o.put("minSocPct", d.minSocPct);
                o.put("on", d.isOn);
                o.put("res", d.lastResult);
                o.put("ts", d.lastTime);
                arr.put(o);
            }
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DEVICES_JSON, arr.toString())
                .apply();
        } catch (Exception ignored) {
        }
    }

    private static String normalizeUrl(String rawEndpoint, String fallbackBridge) {
        String s = (rawEndpoint != null && rawEndpoint.trim().length() > 0)
            ? rawEndpoint.trim()
            : (fallbackBridge != null ? fallbackBridge.trim() : "");
        if (s.length() == 0) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        return s;
    }

    private static String nowHhMm() {
        return new SimpleDateFormat("HH:mm", Locale.ITALIAN).format(new Date());
    }

    public static boolean isTurnOnAllowed(EwelinkDevice dev, int currentPvW, int currentSocPct) {
        if (dev == null) return false;
        if (dev.minPvW > 0 && currentPvW < dev.minPvW) return false;
        if (dev.minSocPct > 0 && currentSocPct < dev.minSocPct) return false;
        return true;
    }

    public static boolean sendSwitchCommand(String bridgeUrl, EwelinkDevice dev, boolean turnOn,
                                              int currentPvW, int currentSocPct) {
        if (dev == null) return false;
        String nowStr = nowHhMm();
        dev.lastTime = nowStr;
        if (turnOn && !isTurnOnAllowed(dev, currentPvW, currentSocPct)) {
            dev.lastResult = "BLOCCATO FV/SOC";
            return false;
        }
        String target = normalizeUrl(dev.endpoint, bridgeUrl);
        if (target.length() == 0) {
            dev.isOn = turnOn;
            dev.lastResult = "LOCALE";
            return true;
        }
        HttpURLConnection conn = null;
        try {
            URL u = new URL(target);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(4500);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setDoOutput(true);
            String payload;
            if (target.toLowerCase(Locale.US).indexOf("/zeroconf/switch") >= 0) {
                payload = "{\"deviceid\":\"" + escapeJson(dev.id) + "\",\"data\":{\"switch\":\"" + (turnOn ? "on" : "off") + "\"}}";
            } else {
                payload = "{\"id\":\"" + escapeJson(dev.id) + "\",\"name\":\"" + escapeJson(dev.name) + "\",\"state\":\"" + (turnOn ? "ON" : "OFF") + "\"}";
            }
            OutputStream os = conn.getOutputStream();
            os.write(payload.getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                dev.isOn = turnOn;
                dev.lastResult = "OK (" + code + ")";
                return true;
            }
            dev.lastResult = "ERR " + code;
        } catch (Exception e) {
            dev.lastResult = "ERR rete";
        } finally {
            if (conn != null) conn.disconnect();
        }
        return false;
    }

    public static boolean testDeviceEndpoint(String bridgeUrl, EwelinkDevice dev) {
        if (dev == null) return false;
        dev.lastTime = nowHhMm();
        String target = normalizeUrl(dev.endpoint, bridgeUrl);
        if (target.length() == 0) {
            dev.lastResult = "TEST LOCALE";
            return true;
        }
        HttpURLConnection conn = null;
        try {
            URL u = new URL(target);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(3500);
            conn.setReadTimeout(3500);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            if (code >= 200 && code < 500) {
                dev.lastResult = "TEST OK (" + code + ")";
                return true;
            }
            dev.lastResult = "TEST ERR " + code;
        } catch (Exception e) {
            dev.lastResult = "TEST NO-RESP";
        } finally {
            if (conn != null) conn.disconnect();
        }
        return false;
    }

    public static List<EwelinkDevice> fetchFromBridgeJson(String bridgeUrl, List<EwelinkDevice> current) {
        String target = normalizeUrl(bridgeUrl, "");
        if (target.length() == 0) return current;
        HttpURLConnection conn = null;
        BufferedReader br = null;
        try {
            URL u = new URL(target);
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(4500);
            conn.setRequestMethod("GET");
            if (conn.getResponseCode() != 200) return current;
            br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            JSONObject root = new JSONObject(sb.toString());
            JSONArray arr = root.optJSONArray("devices");
            if (arr == null || arr.length() == 0) return current;
            List<EwelinkDevice> out = new ArrayList<EwelinkDevice>();
            String ts = nowHhMm();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new EwelinkDevice(
                    o.optString("id", "lan_" + (i + 1)),
                    o.optString("name", "eWeLink " + (i + 1)),
                    o.optString("endpoint", target),
                    o.optInt("minPvW", 0),
                    o.optInt("minSocPct", 0),
                    o.optBoolean("on", false),
                    "OK JSON",
                    ts
                ));
            }
            return out;
        } catch (Exception e) {
            return current;
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    public static List<EwelinkDevice> scanLanQuick(Context ctx, List<EwelinkDevice> current) {
        List<EwelinkDevice> merged = new ArrayList<EwelinkDevice>();
        if (current != null) merged.addAll(current);
        final String prefix = getLocalSubnetPrefix(ctx);
        if (prefix == null) return merged;

        final String ts = nowHhMm();
        final int[] ports = new int[] { 80, 8081, 1880 };
        ExecutorService pool = Executors.newFixedThreadPool(16);
        List<Future<List<EwelinkDevice>>> futures = new ArrayList<Future<List<EwelinkDevice>>>();
        try {
            for (int h = 1; h <= 254; h++) {
                final int host = h;
                futures.add(pool.submit(new Callable<List<EwelinkDevice>>() {
                    @Override
                    public List<EwelinkDevice> call() {
                        List<EwelinkDevice> foundHost = new ArrayList<EwelinkDevice>();
                        String ip = prefix + host;
                        for (int pIdx = 0; pIdx < ports.length; pIdx++) {
                            int port = ports[pIdx];
                            Socket sock = null;
                            try {
                                sock = new Socket();
                                sock.connect(new InetSocketAddress(ip, port), 120);
                                String ep = "http://" + ip + ((port == 80) ? "/zeroconf/switch" : (":" + port + "/devices"));
                                foundHost.add(new EwelinkDevice("lan_" + host + "_" + port, "LAN " + ip + ":" + port, ep, 0, 0, false, "TROVATO", ts));
                            } catch (Exception ignored) {
                            } finally {
                                try { if (sock != null) sock.close(); } catch (Exception ignored) {}
                            }
                        }
                        return foundHost;
                    }
                }));
            }
            for (int i = 0; i < futures.size(); i++) {
                try {
                    List<EwelinkDevice> res = futures.get(i).get();
                    for (int j = 0; j < res.size(); j++) {
                        EwelinkDevice cand = res.get(j);
                        boolean exists = false;
                        for (int k = 0; k < merged.size(); k++) {
                            if (cand.endpoint.equals(merged.get(k).endpoint)) { exists = true; break; }
                        }
                        if (!exists) merged.add(cand);
                    }
                } catch (Exception ignored) {}
            }
        } finally {
            pool.shutdownNow();
        }
        return merged;
    }

    private static String getLocalSubnetPrefix(Context ctx) {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null || wm.getConnectionInfo() == null) return null;
            int ipInt = wm.getConnectionInfo().getIpAddress();
            if (ipInt == 0) return null;
            return (ipInt & 0xff) + "." + ((ipInt >> 8) & 0xff) + "." + ((ipInt >> 16) & 0xff) + ".";
        } catch (Exception e) {
            return null;
        }
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}