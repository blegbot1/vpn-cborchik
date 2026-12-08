package com.cybportal.bs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Заставка запуска: тёмный экран, пульсирующее ядро, две вращающиеся орбиты,
 * свечение и печатающийся boot-лог. Живёт поверх интерфейса, затем гаснет.
 */
public class BootOverlayView extends View implements Runnable {

    private static final long BOOT_MS = 1750L;
    private static final String[] BOOT_LINES = {
            "> init crypto core ........ OK",
            "> load libgojni.so ....... OK",
            "> mount secure tunnel .... OK",
            "> neon grid .............. ONLINE",
    };

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mono = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private long startTs;
    private float density;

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
        mono.setTypeface(Typeface.MONOSPACE);
        mono.setTextAlign(Paint.Align.LEFT);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        startTs = SystemClock.uptimeMillis();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long elapsed = SystemClock.uptimeMillis() - startTs;
        float t = elapsed * 0.001f;
        float progress = Math.min(1f, elapsed / (float) BOOT_MS);

        // фон
        fill.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF060A14, 0xFF03050B, 0xFF010208},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, w, h, fill);
        fill.setShader(null);

        float cx = w * 0.5f;
        float cy = h * 0.40f;
        float min = Math.min(w, h);
        float core = clamp(min * 0.055f, 20f * density, 44f * density);

        // мягкое ядро
        glow.setShader(new RadialGradient(cx, cy, core * 4.4f,
                new int[]{0x884BFFD8, 0x334BFFD8, 0x000BFFD8},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, core * 4.4f, glow);
        glow.setShader(null);

        // орбиты
        drawOrbit(canvas, cx, cy, core * 2.15f, t * 70f, 120f, 0xCC4BFFD8);
        drawOrbit(canvas, cx, cy, core * 3.0f, -t * 46f, 95f, 0xAA8A7BFF);
        drawOrbit(canvas, cx, cy, core * 3.75f, t * 28f, 60f, 0x664BFFD8);

        // точка на внешней орбите
        float ang = (float) Math.toRadians(t * 105f);
        float rx = core * 3.0f;
        float px = cx + (float) Math.cos(ang) * rx;
        float py = cy + (float) Math.sin(ang) * rx;
        glow.setShader(new RadialGradient(px, py, 7f * density,
                new int[]{0xFFFFF2C8, 0x884BFFD8, 0x004BFFD8},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawCircle(px, py, 7f * density, glow);
        glow.setShader(null);
        fill.setColor(0xFFFFF6D8);
        canvas.drawCircle(px, py, 2.1f * density, fill);

        // ядро
        float pulse = 1f + 0.06f * (float) Math.sin(t * 6.2f);
        fill.setColor(0xFF0A2A26);
        canvas.drawCircle(cx, cy, core * pulse, fill);
        ring.setColor(0xFF4BFFD8);
        ring.setStrokeWidth(1.8f * density);
        canvas.drawCircle(cx, cy, core * pulse, ring);
        ring.setColor(0xCCB6FFF0);
        ring.setStrokeWidth(1.1f * density);
        canvas.drawCircle(cx, cy, core * 0.62f * pulse, ring);

        // заголовок
        float titleSize = clamp(min * 0.048f, 16f * density, 30f * density);
        text.setTextSize(titleSize);
        text.setLetterSpacing(0.18f);
        text.setColor(0xFFE8FFFA);
        text.setShadowLayer(10f * density, 0f, 0f, 0xCC4BFFD8);
        canvas.drawText("VPN-CBORCHIK", cx, cy + core * 4.9f + titleSize * 0.5f, text);
        text.setShadowLayer(0f, 0f, 0f, 0);

        mono.setTextSize(9f * density);
        mono.setLetterSpacing(0.28f);
        mono.setTextAlign(Paint.Align.CENTER);
        mono.setColor(0xFF5A9E96);
        canvas.drawText("SECURE BOOT SEQUENCE", cx, cy + core * 4.9f + titleSize * 1.9f, mono);
        mono.setTextAlign(Paint.Align.LEFT);
        mono.setLetterSpacing(0f);

        // boot-лог с печатью
        float logTop = h * 0.62f;
        float lineH = 15f * density;
        int totalChars = 0;
        for (String s : BOOT_LINES) totalChars += s.length();
        int reveal = (int) (progress * totalChars * 1.18f);
        float logW = Math.min(w * 0.78f, 430f * density);
        float logX = cx - logW * 0.5f;
        mono.setTextSize(10f * density);
        int left = reveal;
        for (int i = 0; i < BOOT_LINES.length; i++) {
            String s = BOOT_LINES[i];
            if (left <= 0) break;
            String part = s.substring(0, Math.min(s.length(), left));
            left -= s.length();
            int done = part.length() == s.length() ? 1 : 0;
            mono.setColor(done == 1 ? 0xFF8AF0C8 : 0xFF5E8A84);
            canvas.drawText(part, logX, logTop + i * lineH, mono);
            if (done == 0 && ((int) (t * 6f)) % 2 == 0) {
                float tw = mono.measureText(part);
                canvas.drawRect(logX + tw, logTop + i * lineH - 8f * density,
                        logX + tw + 5f * density, logTop + i * lineH + 1f * density, mono);
            }
        }
        // курсор в конце
        if (progress < 1f && ((int) (t * 6f)) % 2 == 0) {
            int consumed = Math.min(reveal, totalChars);
            int active = 0;
            while (active < BOOT_LINES.length && consumed >= BOOT_LINES[active].length()) {
                consumed -= BOOT_LINES[active].length();
                active++;
            }
            if (active < BOOT_LINES.length) {
                String part = BOOT_LINES[active].substring(0, consumed);
                float tw = mono.measureText(part);
                canvas.drawRect(logX + tw, logTop + active * lineH - 8f * density,
                        logX + tw + 5f * density, logTop + active * lineH + 1f * density, mono);
            }
        }

        // прогресс-бар
        float barW = Math.min(w * 0.5f, 300f * density);
        float barX = cx - barW * 0.5f;
        float barY = h * 0.87f;
        float barH = 3f * density;
        fill.setColor(0x3320A090);
        canvas.drawRoundRect(new RectF(barX, barY, barX + barW, barY + barH), barH, barH, fill);
        fill.setShader(new LinearGradient(barX, 0, barX + barW, 0,
                new int[]{0xFF4BFFD8, 0xFF8A7BFF}, null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(barX, barY, barX + barW * progress, barY + barH), barH, barH, fill);
        fill.setShader(null);

        mono.setTextSize(8f * density);
        mono.setTextAlign(Paint.Align.CENTER);
        mono.setColor(0xFF6A8F88);
        mono.setLetterSpacing(0.16f);
        String status = progress >= 1f ? "READY" : "LOADING " + (int) (progress * 100f) + "%";
        canvas.drawText(status, cx, barY + 16f * density, mono);
        mono.setTextAlign(Paint.Align.LEFT);
        mono.setLetterSpacing(0f);

        // HUD-уголки
        float m = 18f * density;
        float len = 22f * density;
        ring.setColor(0x884BFFD8);
        ring.setStrokeWidth(1.4f * density);
        canvas.drawLine(m, m, m + len, m, ring);
        canvas.drawLine(m, m, m, m + len, ring);
        canvas.drawLine(w - m, m, w - m - len, m, ring);
        canvas.drawLine(w - m, m, w - m, m + len, ring);
        canvas.drawLine(m, h - m, m + len, h - m, ring);
        canvas.drawLine(m, h - m, m, h - m - len, ring);
        canvas.drawLine(w - m, h - m, w - m - len, h - m, ring);
        canvas.drawLine(w - m, h - m, w - m, h - m - len, ring);

        // бегущий сканлайн
        float scanY = ((t * 0.22f) % 1f) * (h + 80f) - 40f;
        fill.setShader(new LinearGradient(0, scanY - 18f, 0, scanY + 18f,
                new int[]{0x000BFFD8, 0x224BFFD8, 0x000BFFD8},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(0, scanY - 18f, w, scanY + 18f, fill);
        fill.setShader(null);
    }

    private void drawOrbit(Canvas canvas, float cx, float cy, float r, float angle,
                           float sweep, int color) {
        ring.setColor(color);
        ring.setAlpha(190);
        ring.setStrokeWidth(1.5f * density);
        float pad = r;
        oval.set(cx - pad, cy - pad, cx + pad, cy + pad);
        canvas.drawArc(oval, angle, sweep, false, ring);
        canvas.drawArc(oval, angle + 180f, sweep * 0.7f, false, ring);
        ring.setAlpha(255);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    @Override
    public void run() {
        if (getWindowToken() == null || getVisibility() != View.VISIBLE) return;
        invalidate();
        postOnAnimation(this);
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
