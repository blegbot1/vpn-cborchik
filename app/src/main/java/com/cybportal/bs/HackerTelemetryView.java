package com.cybportal.bs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/**
 * Живая «телеметрия ядра» для настроек: радар с разворотом, бегущие цифры,
 * эквалайзер и ползущая hex-строка. Чисто декоративная панель.
 */
public class HackerTelemetryView extends View implements Runnable {

    private final FrameGate gate = new FrameGate(20);

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweep = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final RectF rect = new RectF();
    private final Random rnd = new Random(0xC0DE);

    private final String[] hex = new String[4];
    private long startTs;
    private long lastRefresh;
    private float density;

    private Shader bgShader;
    private Shader glowShader;
    private Shader sweepShader;
    private float cx, cy, radarR;
    private long usedMb, maxMb;
    private int threads;

    public HackerTelemetryView(Context context) {
        super(context);
        init();
    }

    public HackerTelemetryView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public HackerTelemetryView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        density = getResources().getDisplayMetrics().density;
        text.setTypeface(Typeface.MONOSPACE);
        for (int i = 0; i < hex.length; i++) hex[i] = randomHex();
        startTs = SystemClock.uptimeMillis();
        lastRefresh = startTs;
    }

    private String randomHex() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            int v = rnd.nextInt(16);
            sb.append("0123456789ABCDEF".charAt(v));
            if (i % 3 == 2) sb.append(' ');
        }
        return sb.toString();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float pad = 9f * density;
        radarR = Math.min(h * 0.30f, 32f * density);
        cx = pad + radarR;
        cy = h * 0.44f;
        bgShader = new LinearGradient(0, 0, 0, h,
                new int[]{0xF0121E24, 0xF0080D12}, null, Shader.TileMode.CLAMP);
        glowShader = new RadialGradient(cx, cy, radarR * 1.55f,
                new int[]{0x554BFFD8, 0x224BFFD8, 0x004BFFD8},
                new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP);
        sweepShader = new SweepGradient(cx, cy,
                new int[]{0x004BFFD8, 0x884BFFD8, 0x004BFFD8},
                new float[]{0f, 0.11f, 0.24f});
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        long now = SystemClock.uptimeMillis();
        float t = (now - startTs) * 0.001f;
        float pad = 9f * density;

        if (now - lastRefresh > 160) {
            hex[(int) ((now / 160) % hex.length)] = randomHex();
            Runtime rt = Runtime.getRuntime();
            usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
            maxMb = rt.maxMemory() / (1024 * 1024);
            threads = Thread.activeCount();
            lastRefresh = now;
        }

        // корпус
        rect.set(0.5f, 0.5f, w - 0.5f, h - 0.5f);
        bg.setShader(bgShader);
        canvas.drawRoundRect(rect, 14f * density, 14f * density, bg);
        bg.setShader(null);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(1f * density);
        line.setColor(0x664BFFD8);
        canvas.drawRoundRect(rect, 14f * density, 14f * density, line);

        // радар
        glow.setShader(glowShader);
        canvas.drawCircle(cx, cy, radarR * 1.55f, glow);
        glow.setShader(null);

        bg.setColor(0x330B2A26);
        canvas.drawCircle(cx, cy, radarR, bg);

        line.setStyle(Paint.Style.STROKE);
        line.setColor(0x5550C8C0);
        line.setStrokeWidth(0.8f * density);
        canvas.drawCircle(cx, cy, radarR, line);
        canvas.drawCircle(cx, cy, radarR * 0.62f, line);
        canvas.drawCircle(cx, cy, radarR * 0.28f, line);
        canvas.drawLine(cx - radarR, cy, cx + radarR, cy, line);
        canvas.drawLine(cx, cy - radarR, cx, cy + radarR, line);

        // разворот
        matrix.reset();
        matrix.postRotate((t * 95f) % 360f, cx, cy);
        sweepShader.setLocalMatrix(matrix);
        sweep.setShader(sweepShader);
        sweep.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy, radarR, sweep);
        sweep.setShader(null);

        // точки-цели
        for (int i = 0; i < 3; i++) {
            float a = (float) Math.toRadians(t * (12f + i * 7f) + i * 130f);
            float rr = radarR * (0.42f + 0.16f * i);
            float bx = cx + (float) Math.cos(a) * rr;
            float by = cy + (float) Math.sin(a) * rr;
            int blink = 130 + (int) (110 * (0.5f + 0.5f * Math.sin(t * 4f + i)));
            bg.setColor(0xFF6CFFD0);
            bg.setAlpha(blink);
            canvas.drawCircle(bx, by, 1.7f * density, bg);
        }
        bg.setAlpha(255);

        // текст телеметрии
        float tx = cx + radarR + 12f * density;
        float ty = pad + 10f * density;
        float ts = 8.6f * density;
        text.setTextSize(ts);
        text.setColor(0xFF8AF0C8);
        text.setLetterSpacing(0.1f);
        canvas.drawText("CORE :: ONLINE", tx, ty, text);

        text.setColor(0xFF7AA8A0);
        text.setLetterSpacing(0.04f);
        canvas.drawText("HEAP " + usedMb + "/" + maxMb + " MB", tx, ty + ts * 1.55f, text);
        canvas.drawText("THREADS " + threads, tx, ty + ts * 2.95f, text);

        int sec = (int) ((now / 1000) % 3600);
        String up = String.format(java.util.Locale.ROOT, "%02d:%02d", sec / 60, sec % 60);
        text.setColor(0xFF6A8F88);
        canvas.drawText("UPTIME " + up + "   ENTROPY 0.998", tx, ty + ts * 4.35f, text);

        // эквалайзер — ниже строки UPTIME, чтобы полоски её не перекрывали
        float eqX = tx;
        float eqBase = h - pad - 1f * density;
        float barW = 3.2f * density;
        float gap = 2.4f * density;
        for (int i = 0; i < 12; i++) {
            float amp = 0.35f + 0.65f * (0.5f + 0.5f * (float) Math.sin(t * (2.4f + i * 0.34f) + i));
            float bh = (1.5f + 7f * amp) * density;
            int a = 90 + (int) (140 * amp);
            bg.setColor(0xFF4BFFD8);
            bg.setAlpha(a);
            canvas.drawRect(eqX + i * (barW + gap), eqBase - bh, eqX + i * (barW + gap) + barW, eqBase, bg);
        }
        bg.setAlpha(255);

        // hex-строка
        int hi = (int) ((now / 160) % hex.length);
        text.setColor(0x663FA98F);
        text.setTextSize(7f * density);
        text.setLetterSpacing(0.08f);
        canvas.drawText(hex[hi], pad, h - pad - 1f * density, text);
        text.setLetterSpacing(0f);

        // уголки
        line.setColor(0x9950E8C0);
        line.setStrokeWidth(1.2f * density);
        float cl = 8f * density;
        float m = 6f * density;
        canvas.drawLine(m, m, m + cl, m, line);
        canvas.drawLine(m, m, m, m + cl, line);
        canvas.drawLine(w - m, m, w - m - cl, m, line);
        canvas.drawLine(w - m, m, w - m, m + cl, line);
        canvas.drawLine(m, h - m, m + cl, h - m, line);
        canvas.drawLine(m, h - m, m, h - m - cl, line);
        canvas.drawLine(w - m, h - m, w - m - cl, h - m, line);
        canvas.drawLine(w - m, h - m, w - m, h - m - cl, line);
    }

    @Override
    public void run() {
        if (!isShown() || getWindowVisibility() != View.VISIBLE) return;
        if (!gate.tick()) {
            postOnAnimation(this);
            return;
        }
        invalidate();
        postOnAnimation(this);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == View.VISIBLE) {
            startTs = SystemClock.uptimeMillis();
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
