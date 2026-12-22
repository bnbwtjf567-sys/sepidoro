package com.sepidoro.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * Lightweight 7-day bar chart rendered directly on Canvas for smooth performance on Android 5.0.
 */
public class WeeklyChartView extends View {
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint countPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int[] counts = new int[7];
    private String[] labels = new String[]{"S", "M", "T", "W", "T", "F", "S"};

    private static final int COLOR_CORAL = Color.rgb(245, 87, 66);
    private static final int COLOR_ROSE = Color.rgb(232, 77, 122);

    public WeeklyChartView(Context context) {
        super(context);
        init(context);
    }

    public WeeklyChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public WeeklyChartView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float sp = context.getResources().getDisplayMetrics().scaledDensity;
        textPaint.setTextSize(11f * sp);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(Color.rgb(120, 120, 130));

        countPaint.setTextSize(11f * sp);
        countPaint.setTextAlign(Paint.Align.CENTER);
        countPaint.setColor(Color.rgb(120, 120, 130));
    }

    public void setData(int[] counts, String[] labels) {
        if (counts != null && counts.length == 7) this.counts = counts;
        if (labels != null && labels.length == 7) this.labels = labels;
        invalidate();
    }

    public void setLabelColor(int color) {
        textPaint.setColor(color);
        countPaint.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float density = getResources().getDisplayMetrics().density;
        float topSpace = 18f * density;
        float bottomSpace = 20f * density;
        float maxBarHeight = Math.max(8f, h - topSpace - bottomSpace);

        int max = 1;
        for (int c : counts) if (c > max) max = c;

        float slotW = w / 7f;
        float barW = Math.min(34f * density, slotW * 0.56f);
        float radius = 6f * density;

        barPaint.setShader(new LinearGradient(0, topSpace, 0, h - bottomSpace,
                COLOR_CORAL, COLOR_ROSE, Shader.TileMode.CLAMP));

        for (int i = 0; i < 7; i++) {
            float cx = slotW * i + slotW / 2f;
            float barH = Math.max(3f * density, maxBarHeight * ((float) counts[i] / (float) max));
            float top = (h - bottomSpace) - barH;
            rect.set(cx - barW / 2f, top, cx + barW / 2f, h - bottomSpace);
            canvas.drawRoundRect(rect, radius, radius, barPaint);

            canvas.drawText(String.valueOf(counts[i]), cx, top - 5f * density, countPaint);
            canvas.drawText(labels[i], cx, h - 4f * density, textPaint);
        }
    }
}
