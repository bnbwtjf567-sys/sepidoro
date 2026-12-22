package com.sepidoro.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;

/**
 * Crisp hardware-light circular progress ring tailored for Galaxy Tab 3 (Android 5.0).
 */
public class TimerRingView extends View {
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcRect = new RectF();

    private float progress = 0f;
    private boolean isFocusPhase = true;
    private float strokeWidthPx;

    private static final int COLOR_CORAL = Color.rgb(245, 87, 66);
    private static final int COLOR_ROSE = Color.rgb(232, 77, 122);
    private static final int COLOR_MINT = Color.rgb(48, 176, 150);

    public TimerRingView(Context context) {
        super(context);
        init(context);
    }

    public TimerRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public TimerRingView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        strokeWidthPx = 8f * density;

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(strokeWidthPx);
        trackPaint.setColor(Color.argb(48, 128, 128, 136));
        trackPaint.setStrokeCap(Paint.Cap.ROUND);

        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeWidth(strokeWidthPx);
        progressPaint.setStrokeCap(Paint.Cap.ROUND);
        progressPaint.setColor(COLOR_CORAL);
    }

    public void setProgress(float progress, boolean isFocusPhase) {
        this.progress = Math.max(0.002f, Math.min(1f, progress));
        if (this.isFocusPhase != isFocusPhase) {
            this.isFocusPhase = isFocusPhase;
            updateShader();
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float pad = strokeWidthPx / 2f + 2f;
        arcRect.set(pad, pad, w - pad, h - pad);
        updateShader();
    }

    private void updateShader() {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        if (cx <= 0 || cy <= 0) return;

        if (isFocusPhase) {
            SweepGradient sg = new SweepGradient(cx, cy, new int[]{COLOR_CORAL, COLOR_ROSE, COLOR_CORAL}, null);
            progressPaint.setShader(sg);
        } else {
            progressPaint.setShader(null);
            progressPaint.setColor(COLOR_MINT);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawOval(arcRect, trackPaint);
        canvas.save();
        canvas.rotate(-90f, getWidth() / 2f, getHeight() / 2f);
        canvas.drawArc(arcRect, 0f, 360f * progress, false, progressPaint);
        canvas.restore();
    }
}
