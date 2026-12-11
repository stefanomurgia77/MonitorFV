package it.monitor.fv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import java.util.Locale;

public class EnergyFlowBarView extends View {
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tempPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float dp;
    private int pvW = 0, battW = 0, loadW = 0, ridW = 0, maxLuxTempC = 0;
    private boolean overload = false;
    private double maxDeyeTempC = 0.0;

    public EnergyFlowBarView(Context c) { super(c); init(c); }
    public EnergyFlowBarView(Context c, AttributeSet a) { super(c, a); init(c); }
    public EnergyFlowBarView(Context c, AttributeSet a, int s) { super(c, a, s); init(c); }

    private void init(Context c) {
        dp = c.getResources().getDisplayMetrics().density;
        bgPaint.setColor(Color.parseColor("#161B22")); bgPaint.setStyle(Paint.Style.FILL);
        flowPaint.setTextAlign(Paint.Align.LEFT); flowPaint.setTextSize(11.5f * dp); flowPaint.setFakeBoldText(true);
        tempPaint.setTextAlign(Paint.Align.RIGHT); tempPaint.setTextSize(11.5f * dp); tempPaint.setFakeBoldText(true);
    }

    public void setFlowAndTemps(int pvTotalW, int battTotalW, int loadTotalW, int ridTotalW,
                                 boolean isOverload, int luxMaxTemp, double deyeMaxTemp) {
        this.pvW = pvTotalW; this.battW = battTotalW; this.loadW = loadTotalW; this.ridW = ridTotalW;
        this.overload = isOverload; this.maxLuxTempC = luxMaxTemp; this.maxDeyeTempC = deyeMaxTemp;
        invalidate();
    }

    private int colorForTemp(double tempC) {
        if (tempC >= 65.0) return Color.parseColor("#FF6B6B");
        if (tempC >= 50.0) return Color.parseColor("#E3B341");
        if (tempC > 0.0) return Color.parseColor("#8BD49C");
        return Color.parseColor("#8B949E");
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        canvas.drawRect(0, 0, w, h, bgPaint);
        float ts = Math.max(10f * dp, Math.min(12.5f * dp, h * 0.40f));
        flowPaint.setTextSize(ts); tempPaint.setTextSize(ts);
        float yText = (h / 2f) + (ts * 0.35f), padX = 10f * dp;

        String luxT = (maxLuxTempC > 0) ? ("LUX " + maxLuxTempC + "C") : "LUX --C";
        String deyeT = (maxDeyeTempC > 0.0) ? String.format(Locale.US, "DEYE %.0fC", maxDeyeTempC) : "DEYE --C";
        String tempSummary = luxT + "  |  " + deyeT;
        tempPaint.setColor(colorForTemp(Math.max(maxLuxTempC, maxDeyeTempC)));
        canvas.drawText(tempSummary, w - padX, yText, tempPaint);

        float rightLimit = w - padX - tempPaint.measureText(tempSummary) - (12f * dp);
        if (rightLimit <= padX) return;

        String battDir = (battW > 10) ? ("BAT +" + battW + "W (Carica)")
                : ((battW < -10) ? ("BAT " + battW + "W (Scarica)") : "BAT 0W");
        String ridDir = (ridW > 10) ? ("RID +" + ridW + "W (Imm.)")
                : ((ridW < -10) ? ("RID " + ridW + "W (Prel.)") : "RID 0W");
        String flowText = String.format(Locale.US, "FV %dW > %s > CASA %dW | %s", pvW, battDir, loadW, ridDir);

        flowPaint.setColor(overload ? Color.parseColor("#FF6B6B") : (pvW > 0 ? Color.parseColor("#E3B341") : Color.parseColor("#58A6FF")));
        while (flowText.length() > 12 && flowPaint.measureText(flowText) > rightLimit - padX) {
            flowText = flowText.substring(0, flowText.length() - 2) + "...";
        }
        canvas.drawText(flowText, padX, yText, flowPaint);
    }
}