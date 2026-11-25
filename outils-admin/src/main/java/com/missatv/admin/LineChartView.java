package com.missatv.admin;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Courbe d'évolution (une ou plusieurs séries) : lignes lissées, zone colorée sous la première
 * série, quadrillage, étiquettes. Un doigt posé sur la courbe affiche les valeurs du point.
 */
public class LineChartView extends View {

    static final class Series {
        final String name;
        final float[] values;
        final int color;

        Series(String name, float[] values, int color) {
            this.name = name;
            this.values = values;
            this.color = color;
        }
    }

    private final List<Series> series = new ArrayList<>();
    private String[] labels = new String[0];
    private int selected = -1;
    private String unit = "";

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public LineChartView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.5f * d);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        grid.setColor(0x22FFFFFF);
        grid.setStrokeWidth(d);
        text.setColor(0xFF9BA0A4);
        text.setTextSize(10.5f * d);
        bubble.setColor(0xF022252E);
        setMinimumHeight((int) (200 * d));
    }

    void setData(String[] labels, List<Series> list, String unit) {
        this.labels = labels;
        this.unit = unit == null ? "" : unit;
        series.clear();
        series.addAll(list);
        selected = -1;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        setMeasuredDimension(width, (int) (210 * d));
    }

    private float max() {
        float m = 0;
        for (Series s : series) for (float v : s.values) m = Math.max(m, v);
        if (m <= 0) return 1;
        // Échelle « ronde » : 1, 2, 5, 10, 20, 50…
        double p = Math.pow(10, Math.floor(Math.log10(m)));
        double[] steps = {1, 2, 2.5, 5, 10};
        for (double s : steps) if (s * p >= m) return (float) (s * p);
        return (float) (10 * p);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = labels.length;
        if (n < 2 || series.isEmpty()) return;
        float left = 34 * d, right = getWidth() - 10 * d, top = 14 * d, bottom = getHeight() - 22 * d;
        float max = max();

        // Quadrillage et valeurs à gauche.
        text.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i <= 4; i++) {
            float y = bottom - (bottom - top) * i / 4f;
            canvas.drawLine(left, y, right, y, grid);
            canvas.drawText(compact(max * i / 4f), left - 5 * d, y + 3.5f * d, text);
        }
        // Étiquettes du bas (au plus 6).
        text.setTextAlign(Paint.Align.CENTER);
        int step = Math.max(1, (int) Math.ceil(n / 6f));
        for (int i = 0; i < n; i += step) {
            canvas.drawText(labels[i], x(i, n, left, right), getHeight() - 6 * d, text);
        }

        for (int si = series.size() - 1; si >= 0; si--) {
            Series s = series.get(si);
            Path path = new Path();
            for (int i = 0; i < n && i < s.values.length; i++) {
                float px = x(i, n, left, right);
                float py = bottom - (bottom - top) * (s.values[i] / max);
                if (i == 0) {
                    path.moveTo(px, py);
                } else {
                    float prevX = x(i - 1, n, left, right);
                    float prevY = bottom - (bottom - top) * (s.values[i - 1] / max);
                    float cx = (prevX + px) / 2f;
                    path.cubicTo(cx, prevY, cx, py, px, py);
                }
            }
            if (si == 0) {
                Path area = new Path(path);
                area.lineTo(x(Math.min(n, s.values.length) - 1, n, left, right), bottom);
                area.lineTo(left, bottom);
                area.close();
                fill.setShader(new LinearGradient(0, top, 0, bottom,
                    (s.color & 0x00FFFFFF) | 0x55000000, s.color & 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawPath(area, fill);
            }
            line.setColor(s.color);
            canvas.drawPath(path, line);
        }

        // Point touché : repère, points et bulle des valeurs.
        if (selected >= 0 && selected < n) {
            float px = x(selected, n, left, right);
            canvas.drawLine(px, top, px, bottom, grid);
            StringBuilder sb = new StringBuilder(labels[selected]);
            for (Series s : series) {
                if (selected >= s.values.length) continue;
                float py = bottom - (bottom - top) * (s.values[selected] / max);
                dot.setColor(s.color);
                canvas.drawCircle(px, py, 4.5f * d, dot);
                sb.append("   ").append(s.name).append(" : ").append(Fmt.n(Math.round(s.values[selected]))).append(unit);
            }
            String label = sb.toString();
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(Color.WHITE);
            float w = text.measureText(label) + 16 * d;
            float bx = Math.max(left, Math.min(px - w / 2, right - w));
            canvas.drawRoundRect(bx, 0, bx + w, 20 * d, 8 * d, 8 * d, bubble);
            canvas.drawText(label, bx + 8 * d, 14 * d, text);
            text.setColor(0xFF9BA0A4);
        }
    }

    private static float x(int i, int n, float left, float right) {
        return left + (right - left) * i / (float) (n - 1);
    }

    private static String compact(float v) {
        if (v >= 1_000_000) return Math.round(v / 100_000f) / 10f + "M";
        if (v >= 10_000) return Math.round(v / 1000f) + "k";
        if (v >= 1000) return Math.round(v / 100f) / 10f + "k";
        return String.valueOf(Math.round(v));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int n = labels.length;
        if (n < 2) return false;
        float left = 34 * d, right = getWidth() - 10 * d;
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                getParent().requestDisallowInterceptTouchEvent(true);
                float f = (e.getX() - left) / (right - left);
                selected = Math.max(0, Math.min(n - 1, Math.round(f * (n - 1))));
                invalidate();
                return true;
            default:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
    }
}
