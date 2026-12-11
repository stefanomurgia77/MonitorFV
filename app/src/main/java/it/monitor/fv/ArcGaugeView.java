package it.monitor.fv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

public class ArcGaugeView extends View {
    private static final float START_ANGLE = 135f;
    private static final float SWEEP_ANGLE = 270f;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private float dp, fraction = 0f;
    private int activeColor = Color.parseColor("#58A6FF");
    private String titleText = "", valueText = "--", subText = "";

    public ArcGaugeView(Context c) { super(c); init(c); }
    public ArcGaugeView(Context c, AttributeSet a) { super(c, a); init(c); }
    public ArcGaugeView(Context c, AttributeSet a, int s) { super(c, a, s); init(c); }

    private void init(Context c) {
        dp = c.getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.STROKE); trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setColor(Color.parseColor("#262E38")); trackPaint.setStrokeWidth(8f * dp);
        progressPaint.setStyle(Paint.Style.STROKE); progressPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setColor(activeColor); progressPaint.setStrokeWidth(8f * dp);
        titlePaint.setColor(Color.parseColor("#8B949E")); titlePaint.setTextAlign(Paint.Align.CENTER); titlePaint.setTextSize(10.5f * dp);
        valuePaint.setColor(Color.parseColor("#FFFFFF")); valuePaint.setTextAlign(Paint.Align.CENTER); valuePaint.setFakeBoldText(true); valuePaint.setTextSize(15f * dp);
        subPaint.setColor(Color.parseColor("#C9D1D9")); subPaint.setTextAlign(Paint.Align.CENTER); subPaint.setTextSize(10f * dp);
    }

    public void setGaugeState(String title, String value, String sub, float pct01, int color) {
        this.titleText = (title != null) ? title : "";
        this.valueText = (value != null) ? value : "";
        this.subText = (sub != null) ? sub : "";
        this.fraction = Math.max(0f, Math.min(1f, pct01));
        this.activeColor = color;
        progressPaint.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        float strokeW = Math.max(5f * dp, Math.min(w, h) * 0.085f);
        trackPaint.setStrokeWidth(strokeW);
        progressPaint.setStrokeWidth(strokeW);

        float topR = 16f * dp, botR = 14f * dp;
        float dia = Math.max(24f * dp, Math.min(w - strokeW - (6f * dp), h - strokeW - topR - botR));
        float cx = w / 2f, cy = topR + (h - topR - botR) / 2f, r = dia / 2f;

        arcRect.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(arcRect, START_ANGLE, SWEEP_ANGLE, false, trackPaint);
        if (fraction > 0f) canvas.drawArc(arcRect, START_ANGLE, SWEEP_ANGLE * fraction, false, progressPaint);

        titlePaint.setTextSize(Math.max(8.5f * dp, Math.min(10.5f * dp, h * 0.095f)));
        valuePaint.setTextSize(Math.max(11.5f * dp, Math.min(16f * dp, dia * 0.22f)));
        subPaint.setTextSize(Math.max(8.5f * dp, Math.min(10.5f * dp, h * 0.09f)));

        canvas.drawText(titleText, cx, topR - (2f * dp), titlePaint);
        canvas.drawText(valueText, cx, cy + (valuePaint.getTextSize() * 0.35f), valuePaint);
        canvas.drawText(subText, cx, h - (3f * dp), subPaint);
    }
}