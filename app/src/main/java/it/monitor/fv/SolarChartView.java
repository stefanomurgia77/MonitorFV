package it.monitor.fv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import java.util.Locale;

public class SolarChartView extends View {
    private static final int MAX_SAMPLES = 288;
    private final int[] pvSamples = new int[MAX_SAMPLES];
    private final int[] socSamples = new int[MAX_SAMPLES];
    private int count = 0, head = 0;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pvLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pvFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint socLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path pvLinePath = new Path(), pvFillPath = new Path(), socLinePath = new Path();
    private float dp;

    public SolarChartView(Context c) { super(c); init(c); }
    public SolarChartView(Context c, AttributeSet a) { super(c, a); init(c); }
    public SolarChartView(Context c, AttributeSet a, int s) { super(c, a, s); init(c); }

    private void init(Context c) {
        dp = c.getResources().getDisplayMetrics().density;
        gridPaint.setColor(Color.parseColor("#2A313C")); gridPaint.setStrokeWidth(1f * dp); gridPaint.setStyle(Paint.Style.STROKE);
        textPaint.setColor(Color.parseColor("#8B949E")); textPaint.setTextSize(11f * dp);
        pvLinePaint.setColor(Color.parseColor("#F0883E")); pvLinePaint.setStrokeWidth(2f * dp); pvLinePaint.setStyle(Paint.Style.STROKE);
        pvFillPaint.setColor(Color.argb(65, 240, 136, 62)); pvFillPaint.setStyle(Paint.Style.FILL);
        socLinePaint.setColor(Color.parseColor("#3FB950")); socLinePaint.setStrokeWidth(2f * dp); socLinePaint.setStyle(Paint.Style.STROKE);
    }

    public void addSample(int pvTotalW, int soc) {
        int p = Math.max(0, pvTotalW), s = Math.max(0, Math.min(100, soc));
        if (count < MAX_SAMPLES) { pvSamples[count] = p; socSamples[count] = s; count++; }
        else { pvSamples[head] = p; socSamples[head] = s; head = (head + 1) % MAX_SAMPLES; }
        invalidate();
    }

    private int getPvAt(int i) { return pvSamples[(count < MAX_SAMPLES) ? i : (head + i) % MAX_SAMPLES]; }
    private int getSocAt(int i) { return socSamples[(count < MAX_SAMPLES) ? i : (head + i) % MAX_SAMPLES]; }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.parseColor("#161B22"));
        float w = getWidth(), h = getHeight();
        float padL = 46f * dp, padR = 38f * dp, padT = 24f * dp, padB = 20f * dp;
        float chartW = w - padL - padR, chartH = h - padT - padB;
        if (chartW <= 0 || chartH <= 0) return;

        int maxPvW = 2000;
        for (int i = 0; i < count; i++) { int v = getPvAt(i); if (v > maxPvW) maxPvW = v; }
        maxPvW = ((maxPvW + 999) / 1000) * 1000;

        for (int step = 0; step <= 2; step++) {
            float y = padT + chartH * (1f - (step / 2f));
            canvas.drawLine(padL, y, padL + chartW, y, gridPaint);
            textPaint.setTextAlign(Paint.Align.RIGHT); textPaint.setColor(Color.parseColor("#F0883E"));
            canvas.drawText(String.format(Locale.US, "%.1fkW", (maxPvW / 1000f) * (step / 2f)), padL - 5f * dp, y + 4f * dp, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT); textPaint.setColor(Color.parseColor("#3FB950"));
            canvas.drawText((step * 50) + "%", padL + chartW + 5f * dp, y + 4f * dp, textPaint);
        }

        textPaint.setTextAlign(Paint.Align.LEFT); textPaint.setColor(Color.parseColor("#C9D1D9"));
        canvas.drawText("ANDAMENTO 24h (campioni ogni 5 min)", padL, 15f * dp, textPaint);
        textPaint.setTextAlign(Paint.Align.RIGHT); textPaint.setColor(Color.parseColor("#F0883E"));
        canvas.drawText("FV Totale", padL + chartW - 75f * dp, 15f * dp, textPaint);
        textPaint.setColor(Color.parseColor("#3FB950"));
        canvas.drawText("SOC Batt", padL + chartW, 15f * dp, textPaint);

        textPaint.setColor(Color.parseColor("#8B949E"));
        textPaint.setTextAlign(Paint.Align.LEFT); canvas.drawText("-24h", padL, h - 5f * dp, textPaint);
        textPaint.setTextAlign(Paint.Align.CENTER); canvas.drawText("-12h", padL + chartW / 2f, h - 5f * dp, textPaint);
        textPaint.setTextAlign(Paint.Align.RIGHT); canvas.drawText("Ora", padL + chartW, h - 5f * dp, textPaint);

        if (count < 2) {
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("Raccolta dati grafico 24h in corso...", padL + chartW / 2f, padT + chartH / 2f, textPaint);
            return;
        }

        pvLinePath.reset(); pvFillPath.reset(); socLinePath.reset();
        float stepX = chartW / (MAX_SAMPLES - 1);
        float startX = padL + chartW - ((count - 1) * stepX);
        float bottomY = padT + chartH;

        for (int i = 0; i < count; i++) {
            float x = startX + (i * stepX);
            float pvY = bottomY - ((getPvAt(i) / (float) maxPvW) * chartH);
            float socY = bottomY - ((getSocAt(i) / 100f) * chartH);
            if (i == 0) {
                pvLinePath.moveTo(x, pvY); pvFillPath.moveTo(x, bottomY); pvFillPath.lineTo(x, pvY); socLinePath.moveTo(x, socY);
            } else {
                pvLinePath.lineTo(x, pvY); pvFillPath.lineTo(x, pvY); socLinePath.lineTo(x, socY);
            }
            if (i == count - 1) { pvFillPath.lineTo(x, bottomY); pvFillPath.close(); }
        }
        canvas.drawPath(pvFillPath, pvFillPaint);
        canvas.drawPath(pvLinePath, pvLinePaint);
        canvas.drawPath(socLinePath, socLinePaint);
    }
}