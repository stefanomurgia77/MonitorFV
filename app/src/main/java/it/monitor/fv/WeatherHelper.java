package it.monitor.fv;

import android.content.Context;
import android.content.SharedPreferences;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import org.json.JSONArray;
import org.json.JSONObject;

public class WeatherHelper {
    public static final class WeatherForecast {
        public final String locationLabel;
        public final String todaySummary;
        public final String tomorrowSummary;
        public final boolean fromCache;

        public WeatherForecast(String locationLabel, String todaySummary, String tomorrowSummary, boolean fromCache) {
            this.locationLabel = locationLabel;
            this.todaySummary = todaySummary;
            this.tomorrowSummary = tomorrowSummary;
            this.fromCache = fromCache;
        }
    }

    private static final String PREFS_NAME = "MonitorFVWeatherPrefs";
    private static final String KEY_USE_GPS = "use_gps";
    private static final String KEY_CITY = "city_name";
    private static final String KEY_C_LOC = "cache_loc";
    private static final String KEY_C_TODAY = "cache_today";
    private static final String KEY_C_TOM = "cache_tom";
    private static final String KEY_C_TS = "cache_ts";
    private static final long CACHE_TTL_MS = 2L * 60L * 60L * 1000L;

    public static boolean isUseGps(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_USE_GPS, true);
    }

    public static String getCityName(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_CITY, "Maracalagonis");
    }

    public static void saveLocationPrefs(Context ctx, boolean useGps, String cityName) {
        String cleanCity = (cityName == null || cityName.trim().length() == 0) ? "Maracalagonis" : cityName.trim();
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_USE_GPS, useGps)
            .putString(KEY_CITY, cleanCity)
            .apply();
    }

    public static WeatherForecast getCachedOrFetch(Context ctx, boolean forceRefresh) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long lastTs = prefs.getLong(KEY_C_TS, 0L);
        String cLoc = prefs.getString(KEY_C_LOC, "");
        String cToday = prefs.getString(KEY_C_TODAY, "");
        String cTom = prefs.getString(KEY_C_TOM, "");

        if (!forceRefresh && lastTs > 0L && (now - lastTs < CACHE_TTL_MS) && cToday.length() > 0) {
            return new WeatherForecast(cLoc, cToday, cTom, true);
        }

        try {
            boolean useGps = isUseGps(ctx);
            String cityPref = getCityName(ctx);
            double lat = 0.0, lon = 0.0;
            boolean hasCoords = false;
            String resolvedLabel = cityPref;

            if (useGps) {
                Location loc = findBestLocation(ctx);
                if (loc != null) {
                    lat = loc.getLatitude();
                    lon = loc.getLongitude();
                    hasCoords = true;
                    resolvedLabel = resolveLocalityName(ctx, lat, lon, "GPS");
                }
            }

            if (!hasCoords) {
                double[] coords = geocodeCity(cityPref);
                if (coords != null) {
                    lat = coords[0];
                    lon = coords[1];
                    hasCoords = true;
                    resolvedLabel = cityPref;
                }
            }

            if (!hasCoords) {
                if (cToday.length() > 0) return new WeatherForecast(cLoc, cToday, cTom, true);
                return new WeatherForecast(cityPref, "Meteo non disponibile", "Controlla GPS/rete", true);
            }

            String urlStr = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&daily=weathercode,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=2",
                lat, lon);
            String rawJson = httpGet(urlStr);
            if (rawJson != null && rawJson.length() > 0) {
                JSONObject root = new JSONObject(rawJson);
                JSONObject daily = root.getJSONObject("daily");
                JSONArray codes = daily.getJSONArray("weathercode");
                JSONArray maxArr = daily.getJSONArray("temperature_2m_max");
                JSONArray minArr = daily.getJSONArray("temperature_2m_min");

                String todayStr = formatDay(codes.optInt(0, 0), minArr.optDouble(0, 0.0), maxArr.optDouble(0, 0.0));
                String tomStr = formatDay(codes.optInt(1, 0), minArr.optDouble(1, 0.0), maxArr.optDouble(1, 0.0));

                prefs.edit()
                    .putString(KEY_C_LOC, resolvedLabel)
                    .putString(KEY_C_TODAY, todayStr)
                    .putString(KEY_C_TOM, tomStr)
                    .putLong(KEY_C_TS, now)
                    .apply();

                return new WeatherForecast(resolvedLabel, todayStr, tomStr, false);
            }
        } catch (Exception ignored) {
        }

        if (cToday.length() > 0) {
            return new WeatherForecast(cLoc, cToday, cTom, true);
        }
        return new WeatherForecast(getCityName(ctx), "In attesa rete meteo", "--", true);
    }

    private static Location findBestLocation(Context ctx) {
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            Location best = null;
            List<String> providers = lm.getAllProviders();
            if (providers != null) {
                for (int i = 0; i < providers.size(); i++) {
                    String p = providers.get(i);
                    try {
                        Location l = lm.getLastKnownLocation(p);
                        if (l != null && isBetterLocation(l, best)) {
                            best = l;
                        }
                    } catch (Exception ignored) {}
                }
            }
            return best;
        } catch (Exception e) {
            return null;
        }
    }

    private static String resolveLocalityName(Context ctx, double lat, double lon, String fallbackTag) {
        try {
            if (Geocoder.isPresent()) {
                Geocoder gc = new Geocoder(ctx, Locale.ITALIAN);
                List<Address> list = gc.getFromLocation(lat, lon, 1);
                if (list != null && !list.isEmpty()) {
                    Address a = list.get(0);
                    String locality = a.getLocality();
                    if (locality != null && locality.trim().length() > 0) {
                        return locality.trim() + " (" + fallbackTag + ")";
                    }
                }
            }
        } catch (Exception ignored) {}
        return String.format(Locale.US, "%s %.2f,%.2f", fallbackTag, lat, lon);
    }

    private static double[] geocodeCity(String city) {
        try {
            String q = URLEncoder.encode(city, "UTF-8");
            String url = "https://geocoding-api.open-meteo.com/v1/search?name=" + q + "&count=1&language=it&format=json";
            String res = httpGet(url);
            if (res == null) return null;
            JSONObject root = new JSONObject(res);
            JSONArray arr = root.optJSONArray("results");
            if (arr == null || arr.length() == 0) return null;
            JSONObject first = arr.getJSONObject(0);
            return new double[] { first.getDouble("latitude"), first.getDouble("longitude") };
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isBetterLocation(Location cand, Location currentBest) {
        if (currentBest == null) return true;
        long timeDelta = cand.getTime() - currentBest.getTime();
        if (timeDelta > 120000L) return true;
        if (timeDelta < -120000L) return false;
        int accDelta = (int) (cand.getAccuracy() - currentBest.getAccuracy());
        if (accDelta < 0) return true;
        return timeDelta > 0 && accDelta <= 200;
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        BufferedReader br = null;
        try {
            URL u = new URL(urlStr);
            conn = (HttpURLConnection) u.openConnection();
            if (conn instanceof HttpsURLConnection && Build.VERSION.SDK_INT >= 16 && Build.VERSION.SDK_INT < 21) {
                try {
                    SSLContext sc = SSLContext.getInstance("TLSv1.2");
                    sc.init(null, null, null);
                    ((HttpsURLConnection) conn).setSSLSocketFactory(new Tls12SocketFactory(sc.getSocketFactory()));
                } catch (Exception ignored) {}
            }
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestMethod("GET");
            if (conn.getResponseCode() != 200) return null;
            br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
    }

    private static String formatDay(int code, double minC, double maxC) {
        String desc;
        String pvHint;
        if (code == 0) {
            desc = "Sereno";
            pvHint = "FV Alto";
        } else if (code == 1 || code == 2) {
            desc = "Parz. nuvoloso";
            pvHint = "FV Buono";
        } else if (code == 3) {
            desc = "Nuvoloso";
            pvHint = "FV Ridotto";
        } else if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) {
            desc = "Pioggia";
            pvHint = "FV Basso";
        } else if (code >= 95) {
            desc = "Temporale";
            pvHint = "FV Basso";
        } else {
            desc = "Variabile";
            pvHint = "FV Medio";
        }
        return String.format(Locale.US, "%s %.0f/%.0fC (%s)", desc, minC, maxC, pvHint);
    }

    private static final class Tls12SocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;

        Tls12SocketFactory(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return enableTls12(delegate.createSocket(s, host, port, autoClose));
        }
        @Override
        public Socket createSocket(String host, int port) throws IOException, UnknownHostException {
            return enableTls12(delegate.createSocket(host, port));
        }
        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException, UnknownHostException {
            return enableTls12(delegate.createSocket(host, port, localHost, localPort));
        }
        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return enableTls12(delegate.createSocket(host, port));
        }
        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return enableTls12(delegate.createSocket(address, port, localAddress, localPort));
        }

        private Socket enableTls12(Socket s) {
            if (s instanceof SSLSocket) {
                ((SSLSocket) s).setEnabledProtocols(new String[] { "TLSv1.2" });
            }
            return s;
        }
    }
}