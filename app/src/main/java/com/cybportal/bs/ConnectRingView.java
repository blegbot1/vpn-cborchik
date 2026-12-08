package com.cybportal.bs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Кольцо вокруг кнопки подключения.
 * <p>
 * CONNECTING — «полоска загрузки»: дуга обегает круг и вращается комета;
 * CONNECTED — замкнутый неоновый контур, который медленно переливается и дышит.
 * IDLE — не рисуется вообще. Шейдер кэшируется на размер, в кадре нет аллокаций.
 */
public class ConnectRingView extends View implements Runnable {

    private final FrameGate gate = new FrameGate(40);

    public static final int IDLE = 0;
    public static final int CONNECTING = 1;
    public static final int CONNECTED = 2;

    private static final long CONNECT_PERIOD_MS = 1400L;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Matrix matrix = new Matrix();

    private Shader sweep;
    private int state = IDLE;
    private long startTs;
    private float density;

    public ConnectRingView(Context context) {
        super(context);
        init();
    }

    public ConnectRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public ConnectRingView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        density = getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        startTs = SystemClock.uptimeMillis();
    }

    public void setState(int state) {
        if (this.state == state) return;
        this.state = state;
        startTs = SystemClock.uptimeMillis();
        removeCallbacks(this);
        if (state == IDLE) {
            invalidate();
        } else {
            postOnAnimation(this);
        }
    }

    public int getState() {
        return state;
    }

    @Override
    public void run() {
        if (state == IDLE || !isShown() || getWindowVisibility() != View.VISIBLE) return;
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
        sweep = new SweepGradient(w / 2f, h / 2f,
                new int[]{0x004BFFD8, 0xFF4BFFD8, 0xFF8A7BFF, 0x004BFFD8},
                new float[]{0f, 0.45f, 0.75f, 1f});
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (state == IDLE) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || sweep == null) return;

        long now = SystemClock.uptimeMillis();
        long elapsed = now - startTs;
        float t = elapsed * 0.001f;

        float cx = w / 2f;
        float cy = h / 2f;
        float stroke = Math.max(2.4f * density, Math.min(w, h) * 0.023f);
        // контур ровно по краю кнопки: внешняя кромка штриха = край view
        float r = Math.min(w, h) * 0.5f - stroke * 0.5f - density;
        oval.set(cx - r, cy - r, cx + r, cy + r);

        // лёгкая дорожка, чтобы кольцо читалось и на тёмном фоне
        trackPaint.setStrokeWidth(stroke);
        trackPaint.setColor(0x1F4BFFD8);
        canvas.drawArc(oval, 0f, 360f, false, trackPaint);

        matrix.reset();
        matrix.postRotate(t * (state == CONNECTING ? 200f : 48f), cx, cy);
        sweep.setLocalMatrix(matrix);

        if (state == CONNECTING) {
            // «загрузка»: дуга растёт от -90° и перезапускается
            float p = (elapsed % CONNECT_PERIOD_MS) / (float) CONNECT_PERIOD_MS;
            float sweepAngle = 24f + 320f * p;
            float alpha = 0.55f + 0.45f * p;

            // широкое внешнее свечение + плотное ядро: больше неона
            glowPaint.setStrokeWidth(stroke * 5.4f);
            glowPaint.setShader(sweep);
            glowPaint.setAlpha((int) (52 * alpha));
            canvas.drawArc(oval, -90f, sweepAngle, false, glowPaint);

            glowPaint.setStrokeWidth(stroke * 2.8f);
            glowPaint.setShader(sweep);
            glowPaint.setAlpha((int) (132 * alpha));
            canvas.drawArc(oval, -90f, sweepAngle, false, glowPaint);
            glowPaint.setShader(null);

            arcPaint.setStrokeWidth(stroke);
            arcPaint.setShader(sweep);
            arcPaint.setAlpha((int) (255 * alpha));
            canvas.drawArc(oval, -90f, sweepAngle, false, arcPaint);
            arcPaint.setShader(null);

            // светящаяся голова дуги
            double head = Math.toRadians(-90f + sweepAngle);
            dotPaint.setColor(0xFFE9FFF9);
            dotPaint.setAlpha((int) (255 * alpha));
            canvas.drawCircle(cx + (float) Math.cos(head) * r,
                    cy + (float) Math.sin(head) * r, stroke * 0.85f, dotPaint);
            dotPaint.setAlpha(255);
        } else {
            // подключено: замкнутый контур + мягкое дыхание
            float breathe = 0.65f + 0.35f * (0.5f + 0.5f * (float) Math.sin(t * 2.1f));
            float flash = elapsed < 650L ? 1f - (elapsed / 650f) : 0f;

            glowPaint.setStrokeWidth(stroke * 6.0f);
            glowPaint.setShader(sweep);
            glowPaint.setAlpha((int) (46 * breathe + 40 * flash));
            canvas.drawArc(oval, 0f, 360f, false, glowPaint);

            glowPaint.setStrokeWidth(stroke * 3.6f);
            glowPaint.setShader(sweep);
            glowPaint.setAlpha((int) (112 * breathe + 90 * flash));
            canvas.drawArc(oval, 0f, 360f, false, glowPaint);
            glowPaint.setShader(null);

            arcPaint.setStrokeWidth(stroke);
            arcPaint.setShader(sweep);
            arcPaint.setAlpha((int) (235 * breathe + 20 * flash));
            canvas.drawArc(oval, 0f, 360f, false, arcPaint);
            arcPaint.setShader(null);
        }

        arcPaint.setAlpha(255);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == View.VISIBLE) {
            if (state != IDLE) {
                removeCallbacks(this);
                postOnAnimation(this);
            }
        } else {
            removeCallbacks(this);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        removeCallbacks(this);
        if (state != IDLE) postOnAnimation(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(this);
        super.onDetachedFromWindow();
    }
}
