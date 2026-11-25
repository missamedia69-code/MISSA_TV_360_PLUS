package com.missatv.admin;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

/** Histogramme vertical (par jour, par heure de la journée). Un doigt affiche la valeur. */
public class BarChartView extends View {

    private float[] values = new float[0];
    private String[] labels = new String[0];
    private int color = 0xFFF5BB00;
    private String unit = "";
    private int selected = -1;

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public BarChartView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        text.setColor(0xFF9BA0A4);
        text.setTextSize(10.5f * d);
        grid.setColor(0x22FFFFFF);
        grid.setStrokeWidth(d);
        bubble.setColor(0xF022252E);
    }

    void setData(String[] labels, float[] values, int color, String unit) {
        this.labels = labels;
        this.values = values;
        this.color = color;
        this.unit = unit == null ? "" : unit;
        selected = -1;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (180 * d));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = values.length;
        if (n == 0) return;
        float left = 6 * d, right = getWidth() - 6 * d, top = 24 * d, bottom = getHeight() - 20 * d;
        float max = 0;
        for (float v : values) max = Math.max(max, v);
        if (max <= 0) max = 1;
        canvas.drawLine(left, bottom, right, bottom, grid);
        float slot = (right - left) / n;
        float w = Math.max(2 * d, slot * 0.62f);
        text.setTextAlign(Paint.Align.CENTER);
        int step = Math.max(1, (int) Math.ceil(n / 8f));
        for (int i = 0; i < n; i++) {
            float cx = left + slot * i + slot / 2;
            float h = (bottom - top) * values[i] / max;
            bar.setColor(i == selected ? Color.WHITE : color);
            canvas.drawRoundRect(cx - w / 2, bottom - Math.max(h, values[i] > 0 ? 2 * d : 0), cx + w / 2, bottom,
                3 * d, 3 * d, bar);
            if (i % step == 0) canvas.drawText(labels[i], cx, getHeight() - 5 * d, text);
        }
        if (selected >= 0 && selected < n) {
            String label = labels[selected] + " : " + Fmt.n(Math.round(values[selected])) + unit;
            text.setColor(Color.WHITE);
            text.setTextAlign(Paint.Align.LEFT);
            float bw = text.measureText(label) + 16 * d;
            float cx = left + slot * selected + slot / 2;
            float bx = Math.max(left, Math.min(cx - bw / 2, right - bw));
            canvas.drawRoundRect(bx, 0, bx + bw, 20 * d, 8 * d, 8 * d, bubble);
            canvas.drawText(label, bx + 8 * d, 14 * d, text);
            text.setColor(0xFF9BA0A4);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int n = values.length;
        if (n == 0) return false;
        if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) {
            getParent().requestDisallowInterceptTouchEvent(true);
            float slot = (getWidth() - 12 * d) / n;
            selected = Math.max(0, Math.min(n - 1, (int) ((e.getX() - 6 * d) / slot)));
            invalidate();
        } else {
            getParent().requestDisallowInterceptTouchEvent(false);
        }
        return true;
    }
}
