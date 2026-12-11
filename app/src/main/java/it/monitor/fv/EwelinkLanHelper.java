package it.monitor.fv;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.util.Base64;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;

public class EwelinkLanHelper {
    private static final String PREFS_NAME = "MonitorFVEwelinkLan";
    private static final String KEY_BRIDGE_URL = "bridge_url";
    private static final String KEY_DEVICES_JSON = "devices_json";

    public static final String PROTO_AUTO = "auto";
    public static final String PROTO_SONOFF_DIY = "sonoff_diy";
    public static final String PROTO_EWELINK_LAN = "ewelink_lan";
    public static final String PROTO_TASMOTA = "tasmota";
    public static final String PROTO_SHELLY = "shelly";
    public static final String PROTO_BRIDGE = "bridge";

    private static volatile int seqCounter = (int) (System.currentTimeMillis() & 0x7FFF);

    public static final class EwelinkDevice {
        public final String id;
        public final String name;
        public final String endpoint;
        public final String protocol;
        public final String deviceKey;
        public final int minPvW;
        public final int minSocPct;
        public final boolean autoEnabled;
        public boolean isOn;
        public String lastResult;
        public String lastTime;
        public int autoHoldCycles = 0;

        public EwelinkDevice(String id, String name, String endpoint, boolean isOn) {
            this(id, name, endpoint, PROTO_AUTO, "", 0, 0, false, isOn, "--", "--:--");
        }

        public EwelinkDevice(String id, String name, String endpoint, int minPvW, int minSocPct,
                             boolean isOn, String lastResult, String lastTime) {
            this(id, name, endpoint, PROTO_AUTO, "", minPvW, minSocPct, false, isOn, lastResult, lastTime);
        }

        public EwelinkDevice(String id, String name, String endpoint, String protocol, String deviceKey,
                             int minPvW, int minSocPct, boolean autoEnabled,
                             boolean isOn, String lastResult, String lastTime) {
            this.id = (id == null) ? "" : id.trim();
            this.name = (name == null || name.trim().length() == 0) ? "Dispositivo" : name.trim();
            this.endpoint = (endpoint == null) ? "" : endpoint.trim();
            this.protocol = normalizeProtocol(protocol);
            this.deviceKey = (deviceKey == null) ? "" : deviceKey.trim();
            this.minPvW = Math.max(0, minPvW);
            this.minSocPct = Math.max(0, Math.min(100, minSocPct));
            this.autoEnabled = autoEnabled;
            this.isOn = isOn;
            this.lastResult = (lastResult == null || lastResult.length() == 0) ? "--" : lastResult;
            this.lastTime = (lastTime == null || lastTime.length() == 0) ? "--:--" : lastTime;
        }
    }

    public static String normalizeProtocol(String proto) {
        if (proto == null) return PROTO_AUTO;
        String p = proto.trim().toLowerCase(Locale.US);
        if (PROTO_SONOFF_DIY.equals(p) || PROTO_EWELINK_LAN.equals(p) || PROTO_TASMOTA.equals(p)
                || PROTO_SHELLY.equals(p) || PROTO_BRIDGE.equals(p)) {
            return p;
        }
        return PROTO_AUTO;
    }

    public static String protocolLabel(String proto) {
        String p = normalizeProtocol(proto);
        if (PROTO_SONOFF_DIY.equals(p)) return "Sonoff DIY";
        if (PROTO_EWELINK_LAN.equals(p)) return "eWeLink LAN (AES)";
        if (PROTO_TASMOTA.equals(p)) return "Tasmota";
        if (PROTO_SHELLY.equals(p)) return "Shelly";
        if (PROTO_BRIDGE.equals(p)) return "Bridge HTTP";
        return "Auto";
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
            list.add(new EwelinkDevice("sonoff_1", "Sonoff / eWeLink #1", "", PROTO_AUTO, "", 0, 0, false, false, "--", "--:--"));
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
                    o.optString("proto", PROTO_AUTO),
                    o.optString("key", ""),
                    o.optInt("minPvW", 0),
                    o.optInt("minSocPct", 0),
                    o.optBoolean("auto", false),
                    o.optBoolean("on", false),
                    o.optString("res", "--"),
                    o.optString("ts", "--:--")
                ));
            }
        } catch (Exception ignored) {
        }
        if (list.isEmpty()) {
            list.add(new EwelinkDevice("sonoff_1", "Sonoff / eWeLink #1", "", PROTO_AUTO, "", 0, 0, false, false, "--", "--:--"));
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
                o.put("proto", d.protocol);
                o.put("key", d.deviceKey);
                o.put("minPvW", d.minPvW);
                o.put("minSocPct", d.minSocPct);
                o.put("auto", d.autoEnabled);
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

    private static String resolveEffectiveProtocol(EwelinkDevice dev, String targetUrl) {
        if (dev != null && !PROTO_AUTO.equals(dev.protocol)) {
            return dev.protocol;
        }
        String lower = targetUrl.toLowerCase(Locale.US);
        if (lower.indexOf("/zeroconf/") >= 0) {
            return (dev != null && dev.deviceKey.length() > 0) ? PROTO_EWELINK_LAN : PROTO_SONOFF_DIY;
        }
        if (lower.indexOf("/cm") >= 0) {
            return PROTO_TASMOTA;
        }
        if (lower.indexOf("/relay/") >= 0 || lower.indexOf("/shelly") >= 0) {
            return PROTO_SHELLY;
        }
        if (lower.indexOf(":8081") >= 0) {
            return (dev != null && dev.deviceKey.length() > 0) ? PROTO_EWELINK_LAN : PROTO_SONOFF_DIY;
        }
        return PROTO_BRIDGE;
    }

    private static String extractBaseUrl(String fullUrl) {
        try {
            URL u = new URL(fullUrl);
            int p = u.getPort();
            return u.getProtocol() + "://" + u.getHost() + (p > 0 ? (":" + p) : "");
        } catch (Exception e) {
            return fullUrl;
        }
    }

    private static String ensureZeroconfSwitchUrl(String targetUrl) {
        String lower = targetUrl.toLowerCase(Locale.US);
        if (lower.indexOf("/zeroconf/switch") >= 0) return targetUrl;
        if (lower.indexOf("/zeroconf/info") >= 0) {
            int idx = lower.indexOf("/zeroconf/info");
            return targetUrl.substring(0, idx) + "/zeroconf/switch";
        }
        return extractBaseUrl(targetUrl) + "/zeroconf/switch";
    }

    private static String ensureZeroconfInfoUrl(String targetUrl) {
        String lower = targetUrl.toLowerCase(Locale.US);
        if (lower.indexOf("/zeroconf/info") >= 0) return targetUrl;
        if (lower.indexOf("/zeroconf/switch") >= 0) {
            int idx = lower.indexOf("/zeroconf/switch");
            return targetUrl.substring(0, idx) + "/zeroconf/info";
        }
        return extractBaseUrl(targetUrl) + "/zeroconf/info";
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

    public static boolean isTurnOffNeededForAuto(EwelinkDevice dev, int currentPvW, int currentSocPct) {
        if (dev == null) return false;
        int offSoc = Math.max(0, dev.minSocPct - 5);
        int offPv = (int) Math.round(dev.minPvW * 0.75);
        boolean socLow = (dev.minSocPct > 0) && (currentSocPct <= offSoc);
        boolean pvLow = (dev.minPvW > 0) && (currentPvW < offPv);
        return socLow || (pvLow && (dev.minSocPct == 0 || currentSocPct < 95));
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

        String proto = resolveEffectiveProtocol(dev, target);
        if (PROTO_SONOFF_DIY.equals(proto)) {
            return sendSonoffDiySwitch(dev, ensureZeroconfSwitchUrl(target), turnOn);
        }
        if (PROTO_EWELINK_LAN.equals(proto)) {
            return sendEwelinkEncryptedSwitch(dev, ensureZeroconfSwitchUrl(target), turnOn);
        }
        if (PROTO_TASMOTA.equals(proto)) {
            return sendTasmotaSwitch(dev, extractBaseUrl(target), turnOn);
        }
        if (PROTO_SHELLY.equals(proto)) {
            return sendShellySwitch(dev, extractBaseUrl(target), turnOn);
        }

        HttpResult res = httpPostJson(target, "{\"id\":\"" + escapeJson(dev.id) + "\",\"name\":\"" + escapeJson(dev.name) + "\",\"state\":\"" + (turnOn ? "ON" : "OFF") + "\"}", 4500);
        if (res.code >= 200 && res.code < 300) {
            dev.isOn = turnOn;
            dev.lastResult = "OK (" + res.code + ")";
            return true;
        }
        dev.lastResult = (res.code > 0) ? ("ERR " + res.code) : "ERR rete";
        return false;
    }

    private static boolean sendSonoffDiySwitch(EwelinkDevice dev, String url, boolean turnOn) {
        String stateStr = turnOn ? "on" : "off";
        String body = "{\"deviceid\":\"" + escapeJson(dev.id) + "\",\"data\":{\"switch\":\"" + stateStr + "\"}}";
        HttpResult res = httpPostJson(url, body, 4500);
        if ((res.code == 422 || (res.body != null && res.body.indexOf("422") >= 0)) && dev.id.length() > 0) {
            res = httpPostJson(url, "{\"deviceid\":\"\",\"data\":{\"switch\":\"" + stateStr + "\"}}", 4500);
        }
        if (res.code >= 200 && res.code < 300) {
            try {
                if (res.body != null && res.body.trim().startsWith("{")) {
                    JSONObject j = new JSONObject(res.body);
                    int err = j.optInt("error", -1);
                    if (err == 0) {
                        dev.isOn = turnOn;
                        dev.lastResult = "OK (DIY)";
                        return true;
                    }
                    dev.lastResult = "DIY ERR " + err;
                    return false;
                }
            } catch (Exception ignored) {}
            dev.isOn = turnOn;
            dev.lastResult = "OK (" + res.code + ")";
            return true;
        }
        dev.lastResult = (res.code > 0) ? ("DIY ERR " + res.code) : "ERR rete DIY";
        return false;
    }

    private static boolean sendEwelinkEncryptedSwitch(EwelinkDevice dev, String url, boolean turnOn) {
        if (dev.deviceKey.length() == 0) {
            dev.lastResult = "Serve DeviceKey";
            return false;
        }
        try {
            byte[] iv = new byte[16];
            new SecureRandom().nextBytes(iv);
            String plainJson = "{\"switch\":\"" + (turnOn ? "on" : "off") + "\"}";
            String encB64 = encryptEwelinkData(plainJson, dev.deviceKey, iv);
            String ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP);
            int seq = ++seqCounter;
            JSONObject payload = new JSONObject();
            payload.put("deviceid", dev.id);
            payload.put("data", encB64);
            payload.put("encrypt", true);
            payload.put("iv", ivB64);
            payload.put("seq", seq);
            HttpResult res = httpPostJson(url, payload.toString(), 4500);
            if (res.code >= 200 && res.code < 300 && res.body != null) {
                JSONObject j = new JSONObject(res.body);
                int err = j.optInt("error", -1);
                if (err == 0) {
                    dev.isOn = turnOn;
                    dev.lastResult = "OK (LAN)";
                    return true;
                }
                dev.lastResult = "ERR Key/ID (" + err + ")";
                return false;
            }
            dev.lastResult = (res.code > 0) ? ("LAN ERR " + res.code) : "ERR rete LAN";
        } catch (Exception e) {
            dev.lastResult = "ERR cifratura";
        }
        return false;
    }

    private static boolean sendTasmotaSwitch(EwelinkDevice dev, String baseUrl, boolean turnOn) {
        String cmd = turnOn ? "Power%20On" : "Power%20Off";
        HttpResult res = httpGet(baseUrl + "/cm?cmnd=" + cmd, 4500);
        if (res.code == 200 && res.body != null) {
            try {
                JSONObject j = new JSONObject(res.body);
                String pwr = j.optString("POWER", j.optString("POWER1", ""));
                if (pwr.length() > 0) {
                    dev.isOn = "ON".equalsIgnoreCase(pwr);
                    dev.lastResult = "OK (Tasmota)";
                    return true;
                }
            } catch (Exception ignored) {}
            dev.isOn = turnOn;
            dev.lastResult = "OK (Tasmota)";
            return true;
        }
        dev.lastResult = (res.code > 0) ? ("Tasmota ERR " + res.code) : "ERR rete Tasmota";
        return false;
    }

    private static boolean sendShellySwitch(EwelinkDevice dev, String baseUrl, boolean turnOn) {
        HttpResult res = httpGet(baseUrl + "/relay/0?turn=" + (turnOn ? "on" : "off"), 4500);
        if (res.code == 200 && res.body != null) {
            try {
                JSONObject j = new JSONObject(res.body);
                if (j.has("ison")) {
                    dev.isOn = j.optBoolean("ison", turnOn);
                    dev.lastResult = "OK (Shelly)";
                    return true;
                }
            } catch (Exception ignored) {}
            dev.isOn = turnOn;
            dev.lastResult = "OK (Shelly)";
            return true;
        }
        dev.lastResult = (res.code > 0) ? ("Shelly ERR " + res.code) : "ERR rete Shelly";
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
        String proto = resolveEffectiveProtocol(dev, target);
        if (PROTO_SONOFF_DIY.equals(proto)) {
            String infoUrl = ensureZeroconfInfoUrl(target);
            HttpResult res = httpPostJson(infoUrl, "{\"deviceid\":\"" + escapeJson(dev.id) + "\",\"data\":{}}", 3500);
            if (res.code == 422 && dev.id.length() > 0) {
                res = httpPostJson(infoUrl, "{\"deviceid\":\"\",\"data\":{}}", 3500);
            }
            if (res.code == 200 && res.body != null) {
                try {
                    JSONObject j = new JSONObject(res.body);
                    JSONObject d = j.optJSONObject("data");
                    if (d != null && d.has("switch")) {
                        dev.isOn = "on".equalsIgnoreCase(d.optString("switch", "off"));
                        dev.lastResult = "DIY OK (" + (dev.isOn ? "ON" : "OFF") + ")";
                        return true;
                    }
                } catch (Exception ignored) {}
            }
            dev.lastResult = (res.code > 0) ? ("DIY TEST " + res.code) : "TEST NO-RESP";
            return res.code >= 200 && res.code < 500;
        }
        if (PROTO_EWELINK_LAN.equals(proto)) {
            HttpResult res = httpPostJson(ensureZeroconfInfoUrl(target), "{\"deviceid\":\"" + escapeJson(dev.id) + "\",\"data\":{}}", 3500);
            if (res.code > 0) {
                dev.lastResult = (dev.deviceKey.length() == 0) ? "Online (serve Key)" : ("eWeLink OK (" + res.code + ")");
                return true;
            }
            dev.lastResult = "TEST NO-RESP";
            return false;
        }
        if (PROTO_TASMOTA.equals(proto)) {
            HttpResult res = httpGet(extractBaseUrl(target) + "/cm?cmnd=Power", 3500);
            if (res.code == 200 && res.body != null) {
                try {
                    JSONObject j = new JSONObject(res.body);
                    String pwr = j.optString("POWER", j.optString("POWER1", ""));
                    if (pwr.length() > 0) dev.isOn = "ON".equalsIgnoreCase(pwr);
                    dev.lastResult = "Tasmota OK";
                    return true;
                } catch (Exception ignored) {}
            }
        }
        if (PROTO_SHELLY.equals(proto)) {
            HttpResult res = httpGet(extractBaseUrl(target) + "/relay/0", 3500);
            if (res.code == 200 && res.body != null) {
                try {
                    JSONObject j = new JSONObject(res.body);
                    if (j.has("ison")) dev.isOn = j.optBoolean("ison", dev.isOn);
                    dev.lastResult = "Shelly OK";
                    return true;
                } catch (Exception ignored) {}
            }
        }

        HttpResult res = httpGet(target, 3500);
        if (res.code >= 200 && res.code < 500) {
            dev.lastResult = "TEST OK (" + res.code + ")";
            return true;
        }
        dev.lastResult = "TEST NO-RESP";
        return false;
    }

    public static List<EwelinkDevice> fetchFromBridgeJson(String bridgeUrl, List<EwelinkDevice> current) {
        String target = normalizeUrl(bridgeUrl, "");
        if (target.length() == 0) return current;
        HttpResult res = httpGet(target, 4500);
        if (res.code != 200 || res.body == null) return current;
        try {
            String raw = res.body.trim();
            JSONArray arr;
            if (raw.startsWith("[")) {
                arr = new JSONArray(raw);
            } else {
                JSONObject root = new JSONObject(raw);
                arr = root.optJSONArray("devices");
            }
            if (arr == null || arr.length() == 0) return current;
            List<EwelinkDevice> out = new ArrayList<EwelinkDevice>();
            String ts = nowHhMm();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new EwelinkDevice(
                    o.optString("id", "lan_" + (i + 1)),
                    o.optString("name", "eWeLink " + (i + 1)),
                    o.optString("endpoint", target),
                    o.optString("proto", PROTO_AUTO),
                    o.optString("key", ""),
                    o.optInt("minPvW", 0),
                    o.optInt("minSocPct", 0),
                    o.optBoolean("auto", false),
                    o.optBoolean("on", false),
                    "OK JSON",
                    ts
                ));
            }
            return out;
        } catch (Exception e) {
            return current;
        }
    }

    public static List<EwelinkDevice> scanLanQuick(Context ctx, List<EwelinkDevice> current) {
        List<EwelinkDevice> merged = new ArrayList<EwelinkDevice>();
        if (current != null) merged.addAll(current);

        // 1. Scoperta mDNS nativa eWeLink/Sonoff (_ewelink._tcp.local.)
        List<EwelinkDevice> mdnsFound = discoverEwelinkMdns(ctx, merged);
        mergeDiscoveredDevices(merged, mdnsFound);

        // 2. Scansione attiva HTTP nella sottorete (/zeroconf/info, Tasmota, Shelly, Bridge)
        final String prefix = getLocalSubnetPrefix(ctx);
        if (prefix == null) return merged;

        final String ts = nowHhMm();
        ExecutorService pool = Executors.newFixedThreadPool(16);
        List<Future<List<EwelinkDevice>>> futures = new ArrayList<Future<List<EwelinkDevice>>>();
        try {
            for (int h = 1; h <= 254; h++) {
                final int host = h;
                futures.add(pool.submit(new Callable<List<EwelinkDevice>>() {
                    @Override
                    public List<EwelinkDevice> call() {
                        return probeHostDevices(prefix + host, ts);
                    }
                }));
            }
            for (int i = 0; i < futures.size(); i++) {
                try {
                    mergeDiscoveredDevices(merged, futures.get(i).get());
                } catch (Exception ignored) {}
            }
        } finally {
            pool.shutdownNow();
        }
        return merged;
    }

    private static boolean isSyntheticId(String id) {
        if (id == null || id.length() == 0) return true;
        return id.startsWith("lan_") || id.startsWith("sonoff_") || id.startsWith("diy_")
            || id.startsWith("ewelink_") || id.startsWith("tasmota_") || id.startsWith("shelly_")
            || id.startsWith("bridge_") || id.startsWith("dev_");
    }

    private static void mergeDiscoveredDevices(List<EwelinkDevice> target, List<EwelinkDevice> found) {
        if (found == null) return;
        for (int i = 0; i < found.size(); i++) {
            EwelinkDevice cand = found.get(i);
            int matchIdx = -1;
            for (int k = 0; k < target.size(); k++) {
                EwelinkDevice ex = target.get(k);
                boolean sameId = cand.id.length() > 0 && cand.id.equals(ex.id);
                boolean sameEp = cand.endpoint.length() > 0 && cand.endpoint.equals(ex.endpoint);
                if (sameId || sameEp) {
                    matchIdx = k;
                    break;
                }
            }
            if (matchIdx < 0) {
                target.add(cand);
            } else {
                EwelinkDevice ex = target.get(matchIdx);
                String keepId = !isSyntheticId(cand.id) ? cand.id : ex.id;
                String keepEp = cand.endpoint.length() > 0 ? cand.endpoint : ex.endpoint;
                String keepProto = PROTO_AUTO.equals(ex.protocol) ? cand.protocol : ex.protocol;
                boolean keepOn = ("eWeLink LAN".equals(cand.lastResult) || "Porta 8081".equals(cand.lastResult)) ? ex.isOn : cand.isOn;
                String keepRes = ("eWeLink OK".equals(ex.lastResult) && "eWeLink LAN".equals(cand.lastResult)) ? ex.lastResult : cand.lastResult;
                EwelinkDevice updated = new EwelinkDevice(
                    keepId,
                    (isSyntheticId(ex.id) && (ex.name.startsWith("LAN ") || ex.name.startsWith("Sonoff / eWeLink") || ex.name.startsWith("eWeLink LAN"))) ? cand.name : ex.name,
                    keepEp,
                    keepProto,
                    ex.deviceKey,
                    ex.minPvW,
                    ex.minSocPct,
                    ex.autoEnabled,
                    keepOn,
                    keepRes,
                    cand.lastTime
                );
                target.set(matchIdx, updated);
            }
        }
    }

    private static List<EwelinkDevice> probeHostDevices(String ip, String ts) {
        List<EwelinkDevice> found = new ArrayList<EwelinkDevice>();

        if (isTcpPortOpen(ip, 8081, 140)) {
            EwelinkDevice d8081 = probeZeroconfEndpoint("http://" + ip + ":8081/zeroconf/info", "http://" + ip + ":8081/zeroconf/switch", ip, ts);
            if (d8081 != null) {
                found.add(d8081);
            } else {
                found.add(new EwelinkDevice("ewelink_" + ip.replace('.', '_'), "eWeLink " + ip, "http://" + ip + ":8081/zeroconf/switch", PROTO_EWELINK_LAN, "", 0, 0, false, false, "Porta 8081", ts));
            }
        }

        if (isTcpPortOpen(ip, 80, 140)) {
            HttpResult tas = httpGet("http://" + ip + "/cm?cmnd=Status%200", 800);
            if (tas.code == 200 && tas.body != null && tas.body.indexOf("Status") >= 0) {
                String dName = "Tasmota " + ip;
                boolean pwrOn = false;
                try {
                    JSONObject root = new JSONObject(tas.body);
                    JSONObject st = root.optJSONObject("Status");
                    if (st != null) {
                        JSONArray fn = st.optJSONArray("FriendlyName");
                        if (fn != null && fn.length() > 0) dName = fn.optString(0, dName);
                        else dName = st.optString("DeviceName", dName);
                        pwrOn = st.optInt("Power", 0) == 1;
                    }
                    JSONObject sts = root.optJSONObject("StatusSTS");
                    if (sts != null && sts.has("POWER")) {
                        pwrOn = "ON".equalsIgnoreCase(sts.optString("POWER", "OFF"));
                    }
                } catch (Exception ignored) {}
                found.add(new EwelinkDevice("tasmota_" + ip.replace('.', '_'), dName, "http://" + ip + "/cm", PROTO_TASMOTA, "", 0, 0, false, pwrOn, "Tasmota", ts));
            } else {
                HttpResult sh = httpGet("http://" + ip + "/shelly", 800);
                if (sh.code == 200 && sh.body != null && sh.body.indexOf("mac") >= 0) {
                    String sName = "Shelly " + ip;
                    boolean sOn = false;
                    try {
                        JSONObject sj = new JSONObject(sh.body);
                        sName = sj.optString("name", sj.optString("type", sName));
                        HttpResult rel = httpGet("http://" + ip + "/relay/0", 700);
                        if (rel.code == 200 && rel.body != null) {
                            sOn = new JSONObject(rel.body).optBoolean("ison", false);
                        }
                    } catch (Exception ignored) {}
                    found.add(new EwelinkDevice("shelly_" + ip.replace('.', '_'), sName, "http://" + ip + "/relay/0", PROTO_SHELLY, "", 0, 0, false, sOn, "Shelly", ts));
                } else {
                    EwelinkDevice d80 = probeZeroconfEndpoint("http://" + ip + "/zeroconf/info", "http://" + ip + "/zeroconf/switch", ip, ts);
                    if (d80 != null) found.add(d80);
                }
            }
        }

        if (isTcpPortOpen(ip, 1880, 140)) {
            HttpResult br = httpGet("http://" + ip + ":1880/ewelink", 800);
            String ep = (br.code == 200) ? ("http://" + ip + ":1880/ewelink") : ("http://" + ip + ":1880/devices");
            found.add(new EwelinkDevice("bridge_" + ip.replace('.', '_'), "Bridge " + ip + ":1880", ep, PROTO_BRIDGE, "", 0, 0, false, false, "Bridge", ts));
        }
        return found;
    }

    private static EwelinkDevice probeZeroconfEndpoint(String infoUrl, String switchUrl, String ip, String ts) {
        HttpResult res = httpPostJson(infoUrl, "{\"deviceid\":\"\",\"data\":{}}", 900);
        if (res.code <= 0 || res.body == null) return null;
        String b = res.body.trim();
        if (!b.startsWith("{")) return null;
        try {
            JSONObject j = new JSONObject(b);
            if (!j.has("error") && !j.has("seq") && !j.has("data")) return null;
            int err = j.optInt("error", -1);
            JSONObject data = j.optJSONObject("data");
            if (err == 0 && data != null) {
                boolean isOn = "on".equalsIgnoreCase(data.optString("switch", "off"));
                String ssid = data.optString("ssid", "");
                String label = (ssid.length() > 0) ? ("Sonoff DIY " + ip + " (" + ssid + ")") : ("Sonoff DIY " + ip);
                return new EwelinkDevice("diy_" + ip.replace('.', '_'), label, switchUrl, PROTO_SONOFF_DIY, "", 0, 0, false, isOn, "Sonoff DIY", ts);
            }
            return new EwelinkDevice("ewelink_" + ip.replace('.', '_'), "eWeLink LAN " + ip, switchUrl, PROTO_EWELINK_LAN, "", 0, 0, false, false, "eWeLink LAN", ts);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isTcpPortOpen(String ip, int port, int timeoutMs) {
        Socket sock = null;
        try {
            sock = new Socket();
            sock.connect(new InetSocketAddress(ip, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            try { if (sock != null) sock.close(); } catch (Exception ignored) {}
        }
    }

    private static List<EwelinkDevice> discoverEwelinkMdns(Context ctx, List<EwelinkDevice> existing) {
        List<EwelinkDevice> out = new ArrayList<EwelinkDevice>();
        WifiManager.MulticastLock mLock = null;
        MulticastSocket sock = null;
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                mLock = wm.createMulticastLock("MonitorFV:MdnsLock");
                mLock.setReferenceCounted(true);
                mLock.acquire();
            }
            InetAddress group = InetAddress.getByName("224.0.0.251");
            sock = new MulticastSocket(5353);
            sock.setReuseAddress(true);
            sock.setSoTimeout(350);
            sock.joinGroup(group);

            byte[] query = buildMdnsPtrQuery("_ewelink._tcp.local.");
            DatagramPacket qPkt = new DatagramPacket(query, query.length, group, 5353);
            sock.send(qPkt);

            Map<String, String> aRecords = new HashMap<String, String>();
            Map<String, String> srvHost = new HashMap<String, String>();
            Map<String, Integer> srvPort = new HashMap<String, Integer>();
            Map<String, Map<String, String>> txtMap = new HashMap<String, Map<String, String>>();
            Map<String, String> senderIps = new HashMap<String, String>();

            long deadline = System.currentTimeMillis() + 2000L;
            byte[] buf = new byte[2048];
            boolean sentSecond = false;
            while (System.currentTimeMillis() < deadline) {
                if (!sentSecond && (deadline - System.currentTimeMillis() < 1400L)) {
                    try { sock.send(qPkt); } catch (Exception ignored) {}
                    sentSecond = true;
                }
                try {
                    DatagramPacket rx = new DatagramPacket(buf, buf.length);
                    sock.receive(rx);
                    String srcIp = rx.getAddress().getHostAddress();
                    parseMdnsPacket(rx.getData(), rx.getLength(), srcIp, aRecords, srvHost, srvPort, txtMap, senderIps);
                } catch (SocketTimeoutException ignored) {
                }
            }

            String ts = nowHhMm();
            for (Map.Entry<String, Map<String, String>> entry : txtMap.entrySet()) {
                String svcName = entry.getKey();
                if (svcName.toLowerCase(Locale.US).indexOf("_ewelink._tcp") < 0) continue;
                Map<String, String> txt = entry.getValue();
                String devId = txt.containsKey("id") ? txt.get("id") : "";
                if (devId.length() == 0) continue;

                String hostTarget = srvHost.get(svcName);
                String ip = (hostTarget != null) ? aRecords.get(hostTarget) : null;
                if (ip == null || ip.length() == 0) ip = senderIps.get(svcName);
                if (ip == null || ip.length() == 0) continue;

                int port = srvPort.containsKey(svcName) ? srvPort.get(svcName) : 8081;
                boolean encrypted = "true".equalsIgnoreCase(txt.get("encrypt"));
                String devType = txt.containsKey("type") ? txt.get("type") : "Sonoff";
                String ep = "http://" + ip + ":" + port + "/zeroconf/switch";

                String existingKey = findExistingDeviceKey(existing, devId, ep);
                boolean isOn = false;
                String statusLbl = encrypted ? (existingKey.length() > 0 ? "eWeLink mDNS" : "Serve DeviceKey") : "DIY mDNS";

                String dataJson = rebuildTxtData(txt);
                if (dataJson.length() > 0) {
                    try {
                        String plain = encrypted ? (existingKey.length() > 0 ? decryptEwelinkData(dataJson, existingKey, txt.get("iv")) : "") : dataJson;
                        if (plain.length() > 0) {
                            JSONObject dj = new JSONObject(plain);
                            if (dj.has("switch")) {
                                isOn = "on".equalsIgnoreCase(dj.optString("switch", "off"));
                                statusLbl = encrypted ? "eWeLink OK" : "DIY OK";
                            }
                        }
                    } catch (Exception ignored) {}
                }

                String proto = encrypted ? PROTO_EWELINK_LAN : PROTO_SONOFF_DIY;
                String label = devType + " [" + devId + "]";
                out.add(new EwelinkDevice(devId, label, ep, proto, existingKey, 0, 0, false, isOn, statusLbl, ts));
            }
        } catch (Exception ignored) {
        } finally {
            try { if (sock != null) sock.close(); } catch (Exception ignored) {}
            try { if (mLock != null && mLock.isHeld()) mLock.release(); } catch (Exception ignored) {}
        }
        return out;
    }

    private static String findExistingDeviceKey(List<EwelinkDevice> list, String id, String ep) {
        if (list == null) return "";
        for (int i = 0; i < list.size(); i++) {
            EwelinkDevice d = list.get(i);
            if ((id.length() > 0 && id.equals(d.id)) || (ep.length() > 0 && ep.equals(d.endpoint))) {
                if (d.deviceKey.length() > 0) return d.deviceKey;
            }
        }
        return "";
    }

    private static String rebuildTxtData(Map<String, String> txt) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 4; i++) {
            String part = txt.get("data" + i);
            if (part != null) sb.append(part);
        }
        return sb.toString();
    }

    private static byte[] buildMdnsPtrQuery(String fqdn) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        // Header: ID=0, Flags=0, QD=1, AN=0, NS=0, AR=0
        byte[] hdr = new byte[] { 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0 };
        baos.write(hdr, 0, hdr.length);
        String[] labels = fqdn.split("\\.");
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].length() == 0) continue;
            byte[] lb = labels[i].getBytes();
            baos.write(lb.length & 0xFF);
            baos.write(lb, 0, lb.length);
        }
        baos.write(0);
        // QTYPE = 12 (PTR), QCLASS = 1 (IN)
        baos.write(0); baos.write(12);
        baos.write(0); baos.write(1);
        return baos.toByteArray();
    }

    private static void parseMdnsPacket(byte[] data, int len, String srcIp,
                                        Map<String, String> aRecords,
                                        Map<String, String> srvHost,
                                        Map<String, Integer> srvPort,
                                        Map<String, Map<String, String>> txtMap,
                                        Map<String, String> senderIps) {
        if (len < 12) return;
        int flags = ((data[2] & 0xFF) << 8) | (data[3] & 0xFF);
        if ((flags & 0x8000) == 0) return; // Solo risposte (QR=1)

        int qd = ((data[4] & 0xFF) << 8) | (data[5] & 0xFF);
        int an = ((data[6] & 0xFF) << 8) | (data[7] & 0xFF);
        int ns = ((data[8] & 0xFF) << 8) | (data[9] & 0xFF);
        int ar = ((data[10] & 0xFF) << 8) | (data[11] & 0xFF);

        int[] pos = new int[] { 12 };
        for (int i = 0; i < qd && pos[0] < len; i++) {
            readDnsName(data, len, pos);
            pos[0] += 4;
        }
        int totalRr = an + ns + ar;
        for (int i = 0; i < totalRr && pos[0] + 10 <= len; i++) {
            String rrName = readDnsName(data, len, pos);
            if (pos[0] + 10 > len) break;
            int rrType = ((data[pos[0]] & 0xFF) << 8) | (data[pos[0] + 1] & 0xFF);
            int rdLen = ((data[pos[0] + 8] & 0xFF) << 8) | (data[pos[0] + 9] & 0xFF);
            pos[0] += 10;
            int rdStart = pos[0];
            int rdEnd = rdStart + rdLen;
            if (rdEnd > len) break;

            if (rrType == 1 && rdLen == 4) { // A
                String ip = (data[rdStart] & 0xFF) + "." + (data[rdStart + 1] & 0xFF) + "." + (data[rdStart + 2] & 0xFF) + "." + (data[rdStart + 3] & 0xFF);
                aRecords.put(rrName.toLowerCase(Locale.US), ip);
            } else if (rrType == 33 && rdLen >= 6) { // SRV
                int port = ((data[rdStart + 4] & 0xFF) << 8) | (data[rdStart + 5] & 0xFF);
                int[] tPos = new int[] { rdStart + 6 };
                String target = readDnsName(data, len, tPos).toLowerCase(Locale.US);
                srvHost.put(rrName, target);
                srvPort.put(rrName, port);
                senderIps.put(rrName, srcIp);
            } else if (rrType == 16) { // TXT
                Map<String, String> kv = txtMap.get(rrName);
                if (kv == null) {
                    kv = new HashMap<String, String>();
                    txtMap.put(rrName, kv);
                }
                senderIps.put(rrName, srcIp);
                int p = rdStart;
                while (p < rdEnd) {
                    int slen = data[p] & 0xFF;
                    p++;
                    if (slen <= 0 || p + slen > rdEnd) break;
                    try {
                        String entry = new String(data, p, slen, "UTF-8");
                        int eq = entry.indexOf('=');
                        if (eq > 0) {
                            kv.put(entry.substring(0, eq), entry.substring(eq + 1));
                        }
                    } catch (Exception ignored) {}
                    p += slen;
                }
            }
            pos[0] = rdEnd;
        }
    }

    private static String readDnsName(byte[] data, int len, int[] pos) {
        StringBuilder sb = new StringBuilder();
        int cur = pos[0];
        boolean jumped = false;
        int jumpCount = 0;
        while (cur < len && jumpCount < 16) {
            int l = data[cur] & 0xFF;
            if (l == 0) {
                if (!jumped) pos[0] = cur + 1;
                break;
            }
            if ((l & 0xC0) == 0xC0) {
                if (cur + 1 >= len) break;
                int ptr = ((l & 0x3F) << 8) | (data[cur + 1] & 0xFF);
                if (!jumped) pos[0] = cur + 2;
                jumped = true;
                cur = ptr;
                jumpCount++;
                continue;
            }
            cur++;
            if (cur + l > len) break;
            if (sb.length() > 0) sb.append('.');
            try {
                sb.append(new String(data, cur, l, "UTF-8"));
            } catch (Exception ignored) {}
            cur += l;
            if (!jumped) pos[0] = cur;
        }
        return sb.toString();
    }

    private static String encryptEwelinkData(String plainJson, String deviceKey, byte[] ivBytes) throws Exception {
        byte[] keyBytes = MessageDigest.getInstance("MD5").digest(deviceKey.getBytes("UTF-8"));
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new IvParameterSpec(ivBytes));
        byte[] encrypted = cipher.doFinal(plainJson.getBytes("UTF-8"));
        return Base64.encodeToString(encrypted, Base64.NO_WRAP);
    }

    private static String decryptEwelinkData(String cipherB64, String deviceKey, String ivB64) throws Exception {
        if (ivB64 == null || ivB64.length() == 0) return "";
        byte[] keyBytes = MessageDigest.getInstance("MD5").digest(deviceKey.getBytes("UTF-8"));
        byte[] ivBytes = Base64.decode(ivB64, Base64.DEFAULT);
        byte[] encBytes = Base64.decode(cipherB64, Base64.DEFAULT);
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new IvParameterSpec(ivBytes));
        return new String(cipher.doFinal(encBytes), "UTF-8");
    }

    private static final class HttpResult {
        final int code;
        final String body;
        HttpResult(int code, String body) { this.code = code; this.body = body; }
    }

    private static HttpResult httpPostJson(String urlStr, String jsonBody, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setDoOutput(true);
            OutputStream os = conn.getOutputStream();
            os.write(jsonBody.getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            InputStream is = (code >= 400) ? conn.getErrorStream() : conn.getInputStream();
            return new HttpResult(code, readAll(is));
        } catch (Exception e) {
            return new HttpResult(-1, null);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static HttpResult httpGet(String urlStr, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            InputStream is = (code >= 400) ? conn.getErrorStream() : conn.getInputStream();
            return new HttpResult(code, readAll(is));
        } catch (Exception e) {
            return new HttpResult(-1, null);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream is) {
        if (is == null) return "";
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        } catch (Exception e) {
            return "";
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) {}
        }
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
