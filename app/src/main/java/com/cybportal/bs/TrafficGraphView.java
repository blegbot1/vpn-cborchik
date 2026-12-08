package com.cybportal.bs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Живой график трафика: две неоновые area-линии (вход/выход), сетка,
 * бегущий сканер и пульсирующая точка на последнем замере.
 */
public class TrafficGraphView extends View implements Runnable {

    private final FrameGate gate = new FrameGate(20);

    private static final int N = 48;
    private static final int RX_COLOR = 0xFF4BFFD8;
    private static final int TX_COLOR = 0xFF8A7BFF;

    private final float[] rx = new float[N];
    private final float[] tx = new float[N];
    private int head = 0;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scan = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path area = new Path();

    private float scale = 1024f;
    private long startTs;
    private float density;
    private Shader rxFillShader;
    private Shader txFillShader;
    private Shader scanShader;
    private final Matrix scanMatrix = new Matrix();

    public TrafficGraphView(Context context) {
        super(context);
        init();
    }

    public TrafficGraphView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TrafficGraphView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        density = getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(1.6f * density);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(5.2f * density);
        glow.setStrokeCap(Paint.Cap.ROUND);
        fill.setStyle(Paint.Style.FILL);
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(0.7f * density);
        grid.setColor(0x1A4BFFD8);
        text.setTypeface(android.graphics.Typeface.MONOSPACE);
        text.setTextSize(7.5f * density);
        scan.setStyle(Paint.Style.FILL);
        startTs = SystemClock.uptimeMillis();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float pad = 4f * density;
        float base = h - pad;
        rxFillShader = new LinearGradient(0, pad, 0, base,
                new int[]{0x664BFFD8, 0x084BFFD8}, null, Shader.TileMode.CLAMP);
        txFillShader = new LinearGradient(0, pad, 0, base,
                new int[]{0x558A7BFF, 0x088A7BFF}, null, Shader.TileMode.CLAMP);
        // сканер: один шейдер, двигаем матрицей, а не создаём каждый кадр
        scanShader = new LinearGradient(-10f * density, 0, 10f * density, 0,
                new int[]{0x000BFFD8, 0x224BFFD8, 0x000BFFD8},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
    }

    public void push(long rxBps, long txBps) {
        rx[head] = Math.max(0f, rxBps);
        tx[head] = Math.max(0f, txBps);
        head = (head + 1) % N;
        invalidate();
    }

    public void clear() {
        for (int i = 0; i < N; i++) {
            rx[i] = 0f;
            tx[i] = 0f;
        }
        head = 0;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        float t = (now - startTs) * 0.001f;
        float pad = 4f * density;
        float base = h - pad;
        float plotH = h - pad * 2f;
        float plotW = w - pad * 2f;

        // сетка
        for (int i = 1; i <= 3; i++) {
            float y = pad + plotH * i / 4f;
            canvas.drawLine(pad, y, w - pad, y, grid);
        }

        // плавная шкала
        float target = 1024f;
        for (int i = 0; i < N; i++) {
            target = Math.max(target, Math.max(rx[i], tx[i]));
        }
        target *= 1.18f;
        scale += (target - scale) * 0.06f;

        float stepX = plotW / (N - 1);
        buildPath(rx, pad, base, plotH, stepX);
        drawLayer(canvas, pad, base, plotW, plotH, RX_COLOR, t, 0f);
        buildPath(tx, pad, base, plotH, stepX);
        drawLayer(canvas, pad, base, plotW, plotH, TX_COLOR, t, 1.7f);

        // бегущий сканер
        float sx = pad + ((t * 0.16f) % 1f) * plotW;
        if (scanShader != null) {
            scanMatrix.setTranslate(sx, 0f);
            scanShader.setLocalMatrix(scanMatrix);
            scan.setShader(scanShader);
            canvas.drawRect(sx - 10f * density, pad, sx + 10f * density, h - pad, scan);
            scan.setShader(null);
        }

        // подписи
        text.setColor(0xCC4BFFD8);
        canvas.drawText("RX", pad + 2f * density, pad + 8f * density, text);
        text.setColor(0xCC8A7BFF);
        canvas.drawText("TX", pad + 22f * density, pad + 8f * density, text);
    }

    private void buildPath(float[] data, float pad, float base, float plotH, float stepX) {
        path.reset();
        area.reset();
        area.moveTo(pad, base);
        boolean started = false;
        for (int i = 0; i < N; i++) {
            int idx = (head + i) % N;
            float x = pad + i * stepX;
            float v = Math.min(1f, data[idx] / scale);
            float y = base - v * plotH;
            if (!started) {
                path.moveTo(x, y);
                area.lineTo(x, y);
                started = true;
            } else {
                path.lineTo(x, y);
                area.lineTo(x, y);
            }
        }
        area.lineTo(pad + (N - 1) * stepX, base);
        area.close();
    }

    private void drawLayer(Canvas canvas, float pad, float base, float plotW,
                           float plotH, int color, float t, float phase) {
        // заливка
        fill.setShader(color == RX_COLOR ? rxFillShader : txFillShader);
        canvas.drawPath(area, fill);
        fill.setShader(null);

        // свечение
        glow.setColor(color);
        glow.setAlpha(70);
        canvas.drawPath(path, glow);

        // линия
        line.setColor(color);
        line.setAlpha(240);
        canvas.drawPath(path, line);

        // пульс на последнем замере
        int last = (head + N - 1) % N;
        float x = pad + (N - 1) * (plotW / (N - 1));
        float v = Math.min(1f, (color == RX_COLOR ? rx[last] : tx[last]) / scale);
        float y = base - v * plotH;
        float pulse = 0.5f + 0.5f * (float) Math.sin(t * 5f + phase);
        glow.setColor(color);
        glow.setAlpha((int) (80 + 120 * pulse));
        canvas.drawCircle(x, y, (2.2f + 2.6f * pulse) * density, glow);
        line.setColor(0xFFFFFFFF);
        line.setAlpha(230);
        canvas.drawCircle(x, y, 1.6f * density, line);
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
