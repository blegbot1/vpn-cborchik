package com.cybportal.bs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Стартовая заставка: чистый чёрный фон, пульсирующее ядро, две орбиты
 * и тонкая полоса прогресса. Ничего лишнего — чтобы fade-out был плавным.
 */
public class BootOverlayView extends View implements Runnable {

    private static final long BOOT_MS = 1500L;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);

    private long startTs;
    private float density;
    private android.graphics.Shader glowShader;
    private android.graphics.Shader barShader;

    public BootOverlayView(Context context) {
        super(context);
        init();
    }

    public BootOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public BootOverlayView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        setClickable(true);
        setFocusable(true);
        density = getResources().getDisplayMetrics().density;
        text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        startTs = SystemClock.uptimeMillis();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f;
        float cy = h * 0.42f;
        float min = Math.min(w, h);
        float core = clamp(min * 0.055f, 20f * density, 40f * density);
        // кэш шейдеров на размер: заставка живёт ~2 с и не должна
        // аллоцировать градиенты каждый кадр
        glowShader = new RadialGradient(cx, cy, core * 5.0f,
                new int[]{0x774BFFD8, 0x224BFFD8, 0x004BFFD8},
                new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP);
        float barW = Math.min(w * 0.5f, 280f * density);
        float barX = cx - barW * 0.5f;
        barShader = new LinearGradient(barX, 0, barX + barW, 0,
                new int[]{0xFF4BFFD8, 0xFF8A7BFF}, null, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long elapsed = SystemClock.uptimeMillis() - startTs;
        float t = elapsed * 0.001f;
        float progress = Math.min(1f, elapsed / (float) BOOT_MS);

        // чистый чёрный фон — переход в приложение без шва
        canvas.drawColor(0xFF000000);

        float cx = w * 0.5f;
        float cy = h * 0.42f;
        float min = Math.min(w, h);
        float core = clamp(min * 0.055f, 20f * density, 40f * density);

        // мягкое свечение ядра
        if (glowShader != null) {
            glow.setShader(glowShader);
            canvas.drawCircle(cx, cy, core * 5.0f, glow);
            glow.setShader(null);
        }

        // орбиты
        drawOrbit(canvas, cx, cy, core * 2.1f, t * 70f, 120f, 0xCC4BFFD8);
        drawOrbit(canvas, cx, cy, core * 2.9f, -t * 46f, 95f, 0xAA8A7BFF);

        // бегущая точка
        float ang = (float) Math.toRadians(t * 105f);
        float rx = core * 2.9f;
        float px = cx + (float) Math.cos(ang) * rx;
        float py = cy + (float) Math.sin(ang) * rx;
        fill.setColor(0xFFFFF6D8);
        canvas.drawCircle(px, py, 2.2f * density, fill);

        // ядро
        float pulse = 1f + 0.05f * (float) Math.sin(t * 6.2f);
        fill.setColor(0xFF0A2A26);
        canvas.drawCircle(cx, cy, core * pulse, fill);
        ring.setColor(0xFF4BFFD8);
        ring.setStrokeWidth(1.8f * density);
        canvas.drawCircle(cx, cy, core * pulse, ring);
        ring.setColor(0xCCB6FFF0);
        ring.setStrokeWidth(1.1f * density);
        canvas.drawCircle(cx, cy, core * 0.6f * pulse, ring);

        // заголовок
        float titleSize = clamp(min * 0.044f, 15f * density, 28f * density);
        text.setTextSize(titleSize);
        text.setLetterSpacing(0.18f);
        text.setColor(0xFFE8FFFA);
        text.setShadowLayer(10f * density, 0f, 0f, 0xCC4BFFD8);
        canvas.drawText("VPN-CBORCHIK", cx, cy + core * 4.6f + titleSize * 0.5f, text);
        text.setShadowLayer(0f, 0f, 0f, 0);

        // тонкая полоса прогресса
        float barW = Math.min(w * 0.5f, 280f * density);
        float barX = cx - barW * 0.5f;
        float barY = h * 0.78f;
        float barH = 2.5f * density;
        fill.setColor(0x3320A090);
        canvas.drawRoundRect(barX, barY, barX + barW, barY + barH, barH, barH, fill);
        if (barShader != null) {
            fill.setShader(barShader);
            canvas.drawRoundRect(barX, barY, barX + barW * progress, barY + barH, barH, barH, fill);
            fill.setShader(null);
        }

        text.setTextSize(9f * density);
        text.setLetterSpacing(0.22f);
        text.setColor(0xFF5A9E96);
        canvas.drawText(progress >= 1f ? "READY" : "SECURE BOOT", cx, barY + 18f * density, text);
    }

    private void drawOrbit(Canvas canvas, float cx, float cy, float r, float angle,
                           float sweep, int color) {
        ring.setColor(color);
        ring.setAlpha(190);
        ring.setStrokeWidth(1.5f * density);
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, angle, sweep, false, ring);
        canvas.drawArc(cx - r, cy - r, cx + r, cy + r, angle + 180f, sweep * 0.7f, false, ring);
        ring.setAlpha(255);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    @Override
    public void run() {
        if (!isShown() || getWindowVisibility() != View.VISIBLE) return;
        invalidate();
        postOnAnimation(this);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == View.VISIBLE) {
            removeCallbacks(this);
            postOnAnimation(this);
        } else {
            removeCallbacks(this);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startTs = SystemClock.uptimeMillis();
        removeCallbacks(this);
        postOnAnimation(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(this);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View view, int visibility) {
        super.onVisibilityChanged(view, visibility);
        if (visibility == View.VISIBLE) {
            removeCallbacks(this);
            postOnAnimation(this);
        } else {
            removeCallbacks(this);
        }
    }
}
