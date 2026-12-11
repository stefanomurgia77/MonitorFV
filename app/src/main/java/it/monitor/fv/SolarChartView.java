package it.monitor.fv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SolarChartView extends View {
    private static final String HISTORY_FILE = "solar_history_24h.csv";
    private static final long WINDOW_24H_MS = 24L * 60L * 60L * 1000L;
    private static final int MAX_SAMPLES = 360;

    private static final class Sample {
        final long tsMs;
        final int pvW;
        final int soc;
        final int loadW;

        Sample(long tsMs, int pvW, int soc, int loadW) {
            this.tsMs = tsMs;
            this.pvW = pvW;
            this.soc = soc;
            this.loadW = loadW;
        }
    }

    private final List<Sample> samples = new ArrayList<Sample>();
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pvLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint loadLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint socLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pvPath = new Path();
    private final Path loadPath = new Path();
    private final Path socPath = new Path();

    private float dp;

    public SolarChartView(Context c) { super(c); init(c); }
    public SolarChartView(Context c, AttributeSet a) { super(c, a); init(c); }
    public SolarChartView(Context c, AttributeSet a, int s) { super(c, a, s); init(c); }

    private void init(Context c) {
        dp = c.getResources().getDisplayMetrics().density;

        bgPaint.setColor(Color.parseColor("#161B22"));
        bgPaint.setStyle(Paint.Style.FILL);

        gridPaint.setColor(Color.parseColor("#262E38"));
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f * dp);

        textPaint.setColor(Color.parseColor("#8B949E"));
        textPaint.setTextSize(10f * dp);

        pvLinePaint.setColor(Color.parseColor("#F0883E"));
        pvLinePaint.setStyle(Paint.Style.STROKE);
        pvLinePaint.setStrokeWidth(2.2f * dp);
        pvLinePaint.setStrokeCap(Paint.Cap.ROUND);
        pvLinePaint.setStrokeJoin(Paint.Join.ROUND);

        loadLinePaint.setColor(Color.parseColor("#58A6FF"));
        loadLinePaint.setStyle(Paint.Style.STROKE);
        loadLinePaint.setStrokeWidth(1.8f * dp);
        loadLinePaint.setStrokeCap(Paint.Cap.ROUND);
        loadLinePaint.setStrokeJoin(Paint.Join.ROUND);

        socLinePaint.setColor(Color.parseColor("#3FB950"));
        socLinePaint.setStyle(Paint.Style.STROKE);
        socLinePaint.setStrokeWidth(2f * dp);
        socLinePaint.setStrokeCap(Paint.Cap.ROUND);
        socLinePaint.setStrokeJoin(Paint.Join.ROUND);

        loadFromStorage(c);
    }

    public synchronized void addSample(int pvW, int soc) {
        addSample(pvW, soc, 0);
    }

    public synchronized void addSample(int pvW, int soc, int loadW) {
        long now = System.currentTimeMillis();
        pruneOld(now);
        samples.add(new Sample(now, Math.max(0, pvW), Math.max(0, Math.min(100, soc)), Math.max(0, loadW)));
        while (samples.size() > MAX_SAMPLES) {
            samples.remove(0);
        }
        final String csv = buildCsvSnapshot();
        final Context appCtx = getContext() != null ? getContext().getApplicationContext() : null;
        if (appCtx != null) {
            ioExecutor.submit(new Runnable() {
                @Override public void run() {
                    writeCsvToStorage(appCtx, csv);
                }
            });
        }
        invalidate();
    }

    private void pruneOld(long nowMs) {
        long cutoff = nowMs - WINDOW_24H_MS;
        while (!samples.isEmpty() && samples.get(0).tsMs < cutoff) {
            samples.remove(0);
        }
    }

    private void loadFromStorage(Context ctx) {
        samples.clear();
        if (ctx == null) return;
        FileInputStream fis = null;
        BufferedReader br = null;
        try {
            fis = ctx.openFileInput(HISTORY_FILE);
            br = new BufferedReader(new InputStreamReader(fis, "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split(",");
                if (parts.length >= 3) {
                    long ts = Long.parseLong(parts[0].trim());
                    int pv = Integer.parseInt(parts[1].trim());
                    int s = Integer.parseInt(parts[2].trim());
                    int ld = (parts.length >= 4) ? Integer.parseInt(parts[3].trim()) : 0;
                    samples.add(new Sample(ts, Math.max(0, pv), Math.max(0, Math.min(100, s)), Math.max(0, ld)));
                }
            }
            pruneOld(System.currentTimeMillis());
            while (samples.size() > MAX_SAMPLES) {
                samples.remove(0);
            }
        } catch (Exception ignored) {
        } finally {
            try { if (br != null) br.close(); } catch (Exception ignored) {}
            try { if (fis != null) fis.close(); } catch (Exception ignored) {}
        }
    }

    private String buildCsvSnapshot() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < samples.size(); i++) {
            Sample sm = samples.get(i);
            sb.append(sm.tsMs).append(',').append(sm.pvW).append(',').append(sm.soc).append(',').append(sm.loadW).append('\n');
        }
        return sb.toString();
    }

    private static void writeCsvToStorage(Context ctx, String csv) {
        if (ctx == null || csv == null) return;
        FileOutputStream fos = null;
        try {
            fos = ctx.openFileOutput(HISTORY_FILE, Context.MODE_PRIVATE);
            fos.write(csv.getBytes("UTF-8"));
            fos.flush();
        } catch (Exception ignored) {
        } finally {
            try { if (fos != null) fos.close(); } catch (Exception ignored) {}
        }
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.drawRect(0, 0, w, h, bgPaint);

        float padL = 38f * dp;
        float padR = 34f * dp;
        float padT = 20f * dp;
        float padB = 16f * dp;
        float plotW = Math.max(10f * dp, w - padL - padR);
        float plotH = Math.max(10f * dp, h - padT - padB);

        int peakPvW = 0, peakLoadW = 0, minSoc = 100, maxSoc = 0;
        int maxScaleRef = 1000;
        for (int i = 0; i < samples.size(); i++) {
            Sample sm = samples.get(i);
            if (sm.pvW > peakPvW) peakPvW = sm.pvW;
            if (sm.loadW > peakLoadW) peakLoadW = sm.loadW;
            if (sm.pvW > maxScaleRef) maxScaleRef = sm.pvW;
            if (sm.loadW > maxScaleRef) maxScaleRef = sm.loadW;
            if (sm.soc < minSoc) minSoc = sm.soc;
            if (sm.soc > maxSoc) maxSoc = sm.soc;
        }
        int scaleW = ((maxScaleRef + 999) / 1000) * 1000;
        if (scaleW < 2000) scaleW = 2000;

        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(Color.parseColor("#E6EDF3"));
        String header = samples.isEmpty()
            ? "ANDAMENTO 24h"
            : String.format(Locale.US, "ANDAMENTO 24h  (Picco FV %dW | Max Car %dW | SOC %d-%d%%)", peakPvW, peakLoadW, minSoc, maxSoc);
        canvas.drawText(header, 8f * dp, 13f * dp, textPaint);

        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setColor(Color.parseColor("#F0883E"));
        canvas.drawText("FV", w - (68f * dp), 13f * dp, textPaint);
        textPaint.setColor(Color.parseColor("#58A6FF"));
        canvas.drawText("CAR", w - (38f * dp), 13f * dp, textPaint);
        textPaint.setColor(Color.parseColor("#3FB950"));
        canvas.drawText("SOC", w - (8f * dp), 13f * dp, textPaint);

        textPaint.setColor(Color.parseColor("#8B949E"));
        for (int g = 0; g <= 2; g++) {
            float frac = g / 2f;
            float y = padT + plotH - (frac * plotH);
            canvas.drawLine(padL, y, padL + plotW, y, gridPaint);

            textPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(String.format(Locale.US, "%.1fk", (scaleW * frac) / 1000f), padL - (4f * dp), y + (3f * dp), textPaint);

            textPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText((int) (100 * frac) + "%", padL + plotW + (4f * dp), y + (3f * dp), textPaint);
        }

        textPaint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("-24h", padL, h - (3f * dp), textPaint);
        textPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText("Ora", padL + plotW, h - (3f * dp), textPaint);

        int n = samples.size();
        if (n < 2) return;

        long nowMs = System.currentTimeMillis();
        long startMs = nowMs - WINDOW_24H_MS;

        pvPath.reset();
        loadPath.reset();
        socPath.reset();
        boolean started = false;

        for (int i = 0; i < n; i++) {
            Sample sm = samples.get(i);
            float xFrac = (sm.tsMs - startMs) / (float) WINDOW_24H_MS;
            if (xFrac < 0f) xFrac = 0f;
            if (xFrac > 1f) xFrac = 1f;
            float x = padL + (xFrac * plotW);

            float pvFrac = Math.max(0f, Math.min(1f, sm.pvW / (float) scaleW));
            float yPv = padT + plotH - (pvFrac * plotH);

            float ldFrac = Math.max(0f, Math.min(1f, sm.loadW / (float) scaleW));
            float yLoad = padT + plotH - (ldFrac * plotH);

            float socFrac = Math.max(0f, Math.min(1f, sm.soc / 100f));
            float ySoc = padT + plotH - (socFrac * plotH);

            if (!started) {
                pvPath.moveTo(x, yPv);
                loadPath.moveTo(x, yLoad);
                socPath.moveTo(x, ySoc);
                started = true;
            } else {
                pvPath.lineTo(x, yPv);
                loadPath.lineTo(x, yLoad);
                socPath.lineTo(x, ySoc);
            }
        }

        canvas.drawPath(loadPath, loadLinePaint);
        canvas.drawPath(pvPath, pvLinePaint);
        canvas.drawPath(socPath, socLinePaint);
    }
}
