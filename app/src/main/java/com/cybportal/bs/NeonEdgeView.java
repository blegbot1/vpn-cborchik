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
 * Бегущий неоновый контур вокруг карточки: бирюзово-фиолетовый свет
 * обегает периметр. Активен только когда VPN подключён/подключается.
 */
public class NeonEdgeView extends View implements Runnable {

    private final FrameGate gate = new FrameGate(30);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();

    private boolean active;
    private long startTs;
    private float density;
    private Shader sweepShader;

    public NeonEdgeView(Context context) {
        super(context);
        init();
    }

    public NeonEdgeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public NeonEdgeView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        density = getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.6f * density);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(5.5f * density);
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
        // шейдер строим один раз на размер, дальше только крутим матрицей —
        // иначе SweepGradient создаётся каждый кадр и мусорит в GC
        sweepShader = new SweepGradient(w / 2f, h / 2f,
                new int[]{0x004BFFD8, 0xCC4BFFD8, 0x008A7BFF, 0xCC8A7BFF, 0x004BFFD8},
                new float[]{0f, 0.18f, 0.42f, 0.68f, 1f});
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!active) return;
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float t = (SystemClock.uptimeMillis() - startTs) * 0.001f;
        float corner = 18f * density;
        float inset = paint.getStrokeWidth() * 0.5f + 1f;
        rect.set(inset, inset, w - inset, h - inset);

        float cx = w / 2f;
        float cy = h / 2f;
        if (sweepShader == null) return;
        matrix.reset();
        matrix.postRotate(t * 55f, cx, cy);
        sweepShader.setLocalMatrix(matrix);

        glow.setShader(sweepShader);
        glow.setAlpha(70);
        canvas.drawRoundRect(rect, corner, corner, glow);

        paint.setShader(sweepShader);
        canvas.drawRoundRect(rect, corner, corner, paint);

        paint.setShader(null);
        glow.setShader(null);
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
