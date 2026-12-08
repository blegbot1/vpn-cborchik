package com.cybportal.bs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Орбитальные неоновые дуги вокруг кнопки питания: два кольца разного радиуса
 * вращаются в противоположные стороны, яркость дышит. Рисуется только когда
 * активен (VPN подключён/подключается).
 */
public class OrbitRingView extends View implements Runnable {

    private final FrameGate gate = new FrameGate(30);

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private android.graphics.Shader glowShader;
    private android.graphics.Shader outerSweep;
    private android.graphics.Shader innerSweep;

    private boolean active;
    private long startTs;

    public OrbitRingView(Context context) {
        super(context);
        init();
    }

    public OrbitRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public OrbitRingView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        startTs = SystemClock.uptimeMillis();
    }

    public void setActive(boolean active) {
        if (this.active == active) return;
        this.active = active;
        if (active) {
            startTs = SystemClock.uptimeMillis();
            removeCallbacks(this);
            postOnAnimation(this);
        } else {
            removeCallbacks(this);
            invalidate();
        }
    }

    @Override
    public void run() {
        if (!active || getWindowToken() == null || getVisibility() != View.VISIBLE) return;
        if (!gate.tick()) {
            postOnAnimation(this);
            return;
        }
        invalidate();
        postOnAnimation(this);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) * 0.52f;
        glowShader = new android.graphics.RadialGradient(cx, cy, r,
                new int[]{0x5539FFC0, 0x2239FFC0, 0x0039FFC0},
                new float[]{0f, 0.55f, 1f}, android.graphics.Shader.TileMode.CLAMP);
        // кольцевые градиенты кэшируем на размер: раньше создавались каждый кадр
        outerSweep = new SweepGradient(cx, cy,
                new int[]{0x004BFFD8, 0xCC4BFFD8, 0x004BFFD8, 0x0016FFB4},
                new float[]{0f, 0.28f, 0.55f, 1f});
        innerSweep = new SweepGradient(cx, cy,
                new int[]{0x008A7BFF, 0xAA8A7BFF, 0x00B24BFF, 0x008A7BFF},
                new float[]{0f, 0.2f, 0.6f, 1f});
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!active) return;

        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float t = (SystemClock.uptimeMillis() - startTs) * 0.001f;
        float cx = w / 2f;
        float cy = h / 2f;
        float breathe = 0.62f + 0.38f * (0.5f + 0.5f * (float) Math.sin(t * 2.3f));

        // мягкое неоновое свечение под кнопкой
        if (glowShader != null) {
            float gr = Math.min(w, h) * 0.52f;
            glowPaint.setShader(glowShader);
            glowPaint.setAlpha((int) (58 * breathe));
            canvas.drawCircle(cx, cy, gr, glowPaint);
            glowPaint.setShader(null);
            glowPaint.setAlpha(255);
        }

        // внешняя дуга: бирюза, по часовой
        float r1 = Math.min(w, h) * 0.48f;
        oval.set(cx - r1, cy - r1, cx + r1, cy + r1);
        arcPaint.setStrokeWidth(Math.max(2f, w * 0.016f));
        arcPaint.setShader(outerSweep);
        canvas.save();
        canvas.rotate(t * 62f, cx, cy);
        arcPaint.setAlpha((int) (210 * breathe));
        canvas.drawArc(oval, 0f, 235f, false, arcPaint);
        canvas.drawArc(oval, 268f, 42f, false, arcPaint);
        canvas.restore();

        // внутренняя дуга: фиолет, против часовой
        float r2 = Math.min(w, h) * 0.40f;
        oval.set(cx - r2, cy - r2, cx + r2, cy + r2);
        arcPaint.setStrokeWidth(Math.max(1.4f, w * 0.009f));
        arcPaint.setShader(innerSweep);
        canvas.save();
        canvas.rotate(-t * 41f, cx, cy);
        arcPaint.setAlpha((int) (170 * (1.1f - breathe)));
        canvas.drawArc(oval, 30f, 150f, false, arcPaint);
        canvas.restore();

        // светящаяся точка на внешней орбите
        float angle = (float) Math.toRadians(t * 62f);
        float dx = cx + (float) Math.cos(angle) * r1;
        float dy = cy + (float) Math.sin(angle) * r1;
        dotPaint.setColor(Color.argb((int) (235 * breathe), 190, 255, 238));
        canvas.drawCircle(dx, dy, Math.max(2f, w * 0.013f), dotPaint);

        arcPaint.setShader(null);
        arcPaint.setAlpha(255);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startTs = SystemClock.uptimeMillis();
        removeCallbacks(this);
        if (active) postOnAnimation(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(this);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View view, int visibility) {
        super.onVisibilityChanged(view, visibility);
        if (visibility == View.VISIBLE && active) {
            removeCallbacks(this);
            postOnAnimation(this);
        } else if (visibility != View.VISIBLE) {
            removeCallbacks(this);
        }
    }
}
