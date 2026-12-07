package com.cybportal.bs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Кибер-фон: «матричный дождь» из символов, как в БС.
 * Скопировано из com.cybportal.bs.ModMatrixBg (убран okhttp).
 */
public class ModMatrixBg extends View implements Runnable {

    private static final String GLYPHS = "01ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉﾊﾋﾌﾍﾎﾏﾐﾑﾒﾓﾔﾕﾖﾗﾘﾙﾚﾛﾜﾝABCDEF<>{}[]#$%&*+/=";

    private final Paint bgPaint = new Paint();
    private final Paint paint = new Paint(1);

    private float colW;
    private int cols;
    private float fontSize;
    private long lastTs;
    private int[] len;
    private float[] phase;
    private float[] phaseSpeed;
    private boolean ready;
    private int[] seed;
    private float[] speed;
    private long startTs;
    private float[] y;

    public ModMatrixBg(Context context) {
        super(context);
        init();
    }

    public ModMatrixBg(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        init();
    }

    public ModMatrixBg(Context context, AttributeSet attributeSet, int i) {
        super(context, attributeSet, i);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        bgPaint.setColor(-16447992); // #ff050608
        paint.setTypeface(Typeface.MONOSPACE);
        paint.setTextAlign(Paint.Align.CENTER);
        setLayerType(2, null);
        startTs = SystemClock.uptimeMillis();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        float f = w;
        fontSize = Math.max(11.0f, f / 28.0f);
        paint.setTextSize(fontSize);
        colW = fontSize * 1.15f;
        cols = Math.max(8, ((int) (f / colW)) + 1);
        y = new float[cols];
        speed = new float[cols];
        len = new int[cols];
        seed = new int[cols];
        phase = new float[cols];
        phaseSpeed = new float[cols];
        for (int i = 0; i < cols; i++) resetCol(i, true);
        ready = true;
        lastTs = SystemClock.uptimeMillis();
    }

    private void resetCol(int i, boolean first) {
        seed[i] = (seed[i] == 0 ? (i * 131) + 17 : (seed[i] * 1103515245) + 12345) & Integer.MAX_VALUE;
        len[i] = (seed[i] % 16) + 10;
        speed[i] = ((seed[i] % 140) * 0.0014f) + 0.2f;
        phaseSpeed[i] = ((seed[i] % 90) * 1.2E-4f) + 0.008f;
        phase[i] = (seed[i] % 1000) / 10.0f;
        if (first) {
            y[i] = (-((seed[i] % 1000) / 1000.0f)) * getHeight() * 1.2f;
        } else {
            y[i] = ((-len[i]) * fontSize) - (seed[i] % 180);
        }
    }

    private char glyphAt(int i, int row, float f) {
        int n = GLYPHS.length();
        int k = ((int) ((((seed[i] * 0.13f) + (row * 3.7f)) + f) + phase[i])) % n;
        if (k < 0) k += n;
        return GLYPHS.charAt(k);
    }

    private char glyphNext(int i, int row, float f) {
        int n = GLYPHS.length();
        int k = (((int) ((((seed[i] * 0.13f) + (row * 3.7f)) + f) + phase[i])) + 1) % n;
        if (k < 0) k += n;
        return GLYPHS.charAt(k);
    }

    @Override
    public void run() {
        if (getWindowToken() == null || getVisibility() != 0) return;
        invalidate();
        postOnAnimation(this);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        float height = getHeight();
        canvas.drawRect(0.0f, 0.0f, width, height, bgPaint);
        if (!ready) return;

        long now = SystemClock.uptimeMillis();
        float dt = Math.min(32.0f, now - lastTs);
        lastTs = now;
        float drift = (now - startTs) * 0.012f;
        float baseline = fontSize * 0.85f;

        for (int i = 0; i < cols; i++) {
            y[i] = y[i] + (speed[i] * dt);
            phase[i] = phase[i] + (phaseSpeed[i] * dt);
            float head = y[i];
            if (head - (len[i] * fontSize) > fontSize + height) {
                resetCol(i, false);
                head = y[i];
            }
            float x = (i * colW) + (colW * 0.5f);
            int count = len[i];
            float f13 = phase[i] + drift;
            for (int row = 0; row < count; row++) {
                float yy = head - (fontSize * row);
                if (yy < (-fontSize) || yy > fontSize + height) continue;

                float f16 = (0.37f * row) + f13;
                float frac = f16 - ((float) Math.floor(f16));
                float smooth = frac * frac * (3.0f - (frac * 2.0f));

                int alpha;
                int r;
                int g;
                int b;
                if (row == 0) {
                    alpha = 88; r = 124; g = 128; b = 120;
                } else if (row == 1) {
                    alpha = 55; r = 95; g = 98; b = 102;
                } else {
                    float fade = 1.0f - (((float) row) / count);
                    alpha = (int) ((fade * 32.0f * fade) + 8.0f);
                    r = 70; g = 72; b = 76;
                }
                char cur = glyphAt(i, row, f16);
                char next = glyphNext(i, row, f16);
                float a0 = 1.0f - smooth;
                int ai = (int) (alpha * a0);
                int an = (int) (alpha * smooth);
                if (ai > 4) {
                    paint.setColor(Color.argb(ai, r, g, b));
                    canvas.drawText(String.valueOf(cur), x, yy + baseline, paint);
                }
                if (an > 4) {
                    paint.setColor(Color.argb(an, r, g, b));
                    canvas.drawText(String.valueOf(next), x, yy + baseline + (a0 * 0.8f), paint);
                }
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        lastTs = SystemClock.uptimeMillis();
        startTs = lastTs;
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
        if (visibility == 0) {
            lastTs = SystemClock.uptimeMillis();
            removeCallbacks(this);
            postOnAnimation(this);
        } else {
            removeCallbacks(this);
        }
    }
}
