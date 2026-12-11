package it.monitor.fv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

public class WifiSignalView extends View {
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private float dp;
    private int level = 0;
    private int activeColor = Color.parseColor("#8B949E");
    private String stateText = "Wi-Fi";

    public WifiSignalView(Context c) { super(c); init(c); }
    public WifiSignalView(Context c, AttributeSet a) { super(c, a); init(c); }
    public WifiSignalView(Context c, AttributeSet a, int s) { super(c, a, s); init(c); }

    private void init(Context c) {
        dp = c.getResources().getDisplayMetrics().density;
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        labelPaint.setTextAlign(Paint.Align.LEFT);
        labelPaint.setFakeBoldText(true);
    }

    public void setSignalState(boolean connected, int rssi) {
        if (!connected) {
            level = 0;
            activeColor = Color.parseColor("#FF6B6B");
            stateText = "OFF";
        } else if (rssi <= -100 || rssi >= 0) {
            level = 3;
            activeColor = Color.parseColor("#3FB950");
            stateText = "ON";
        } else if (rssi >= -65) {
            level = 4;
            activeColor = Color.parseColor("#3FB950");
            stateText = "OK";
        } else if (rssi >= -75) {
            level = 3;
            activeColor = Color.parseColor("#3FB950");
            stateText = "OK";
        } else if (rssi >= -85) {
            level = 2;
            activeColor = Color.parseColor("#E3B341");
            stateText = "MED";
        } else {
            level = 1;
            activeColor = Color.parseColor("#FF6B6B");
            stateText = "DEB";
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        arcPaint.setStrokeWidth(2.2f * dp);
        int dimColor = Color.parseColor("#2A313C");
        float cx = 11f * dp;
        float cy = h - (5f * dp);

        for (int i = 1; i <= 3; i++) {
            float rad = i * (4.8f * dp);
            arcPaint.setColor(level >= i ? activeColor : dimColor);
            oval.set(cx - rad, cy - rad, cx + rad, cy + rad);
            canvas.drawArc(oval, 225f, 90f, false, arcPaint);
        }

        dotPaint.setColor(level >= 1 ? activeColor : dimColor);
        canvas.drawCircle(cx, cy, Math.max(2f * dp, 2.2f * dp), dotPaint);

        labelPaint.setColor(activeColor);
        labelPaint.setTextSize(11f * dp);
        canvas.drawText(stateText, 22f * dp, (h / 2f) + (4f * dp), labelPaint);
    }
}