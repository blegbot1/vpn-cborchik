package com.cybportal.bs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/**
 * Кибер-космос: звёзды с параллаксом, туманности, неоновая сетка горизонта,
 * матричный дождь и падающие кометы. Статика (фон, сетка, виньетка, сканлайны)
 * запекается в битмапы, динамика рисуется каждый кадр.
 */
public class ModMatrixBg extends View implements Runnable {

    private final FrameGate bgGate = new FrameGate(30);

    private static final String GLYPHS =
            "01ｱｲｳｴｵｶｷｸｹｺｻｼｽｾｿﾀﾁﾂﾃﾄﾅﾆﾇﾈﾉﾊﾋﾌﾍﾎﾏﾐﾑﾒﾓﾔﾕﾖﾗﾘﾙﾚﾛﾜﾝABCDEF<>{}[]#$%&*+/=";

    private static final int BG_TOP = 0xFF05070F;
    private static final int BG_BOTTOM = 0xFF010208;

    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fillPaint = new Paint();
    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shootPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scanPaint = new Paint();
    private final Random rnd = new Random(0xC0FFEE);

    private Bitmap bgBmp;
    private Bitmap nebulaBmp;

    // ---- звёзды
    private int[] starX, starR;
    private float[] starY;
    private float[] starPh, starSpd;
    private int[] starTint;
    private int starCount;

    // ---- матрица
    private float colW;
    private int cols;
    private float fontSize;
    private int[] len;
    private float[] phase;
    private float[] phaseSpeed;
    private int[] seed;
    private float[] speed;
    private float[] y;
    private boolean ready;
    private boolean built;

    // ---- комета
    private float shootX, shootY, shootVX, shootVY, shootLife;
    private Shader shootShader;
    private long nextShootAt;

    private Shader scanShader;
    private final Matrix scanMatrix = new Matrix();

    private long startTs;
    private long lastTs;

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
        setBackgroundColor(0xFF010208);
        glyphPaint.setTypeface(Typeface.MONOSPACE);
        glyphPaint.setTextAlign(Paint.Align.CENTER);
        fillPaint.setStyle(Paint.Style.FILL);
        starPaint.setStyle(Paint.Style.FILL);
        glowPaint.setStyle(Paint.Style.FILL);
        startTs = SystemClock.uptimeMillis();
        nextShootAt = startTs + 2500;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;

        buildStars(w, h);
        buildStatics(w, h);

        fontSize = clamp(w / 40f, 13f, 19f);
        glyphPaint.setTextSize(fontSize);
        colW = fontSize * 1.16f;
        cols = Math.max(10, ((int) (w / colW)) + 1);
        y = new float[cols];
        speed = new float[cols];
        len = new int[cols];
        seed = new int[cols];
        phase = new float[cols];
        phaseSpeed = new float[cols];
        for (int i = 0; i < cols; i++) resetCol(i, true);

        glowPaint.setShader(new RadialGradient(0f, 0f, fontSize * 2.2f,
                new int[]{0x6639FFC0, 0x2239FFC0, 0x0039FFC0},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));

        scanShader = new LinearGradient(0f, -26f, 0f, 26f,
                new int[]{0x0000FFC8, 0x1E4BFFD8, 0x0000FFC8},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);

        ready = true;
        built = true;
        lastTs = SystemClock.uptimeMillis();
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ------------------------------------------------------------------ статика

    private void buildStatics(int w, int h) {
        // старые битмапы (например, после ресайза окна) надо освободить,
        // иначе createBitmap копит нативную память до GC
        if (bgBmp != null && !bgBmp.isRecycled()) bgBmp.recycle();
        if (nebulaBmp != null && !nebulaBmp.isRecycled()) nebulaBmp.recycle();
        bgBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bgBmp);

        c.drawRect(0, 0, w, h, gradientPaint(BG_TOP, BG_BOTTOM, h));

        // неоновая сетка горизонта (нижняя треть)
        float horizon = h * 0.70f;
        Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(1f);

        // свечение над горизонтом
        Paint glowBand = new Paint();
        glowBand.setShader(new LinearGradient(0, horizon - h * 0.16f, 0, horizon,
                0x0016FFB4, 0x2A16FFB4, Shader.TileMode.CLAMP));
        c.drawRect(0, horizon - h * 0.16f, w, horizon, glowBand);

        // горизонтальные линии с перспективой
        int rows = 14;
        for (int i = 1; i <= rows; i++) {
            float t = i / (float) rows;
            float yy = horizon + (h - horizon) * t * t;
            int a = (int) (10 + 42 * t);
            grid.setColor(Color.argb(a, 34, 140, 128));
            c.drawLine(0, yy, w, yy, grid);
        }
        // вертикали, сходящиеся к точке схода
        float cx = w * 0.5f;
        for (int i = -9; i <= 9; i++) {
            float xb = cx + i * w * 0.11f;
            int a = (int) (30 - Math.abs(i) * 2.2f);
            if (a < 6) continue;
            grid.setColor(Color.argb(a, 30, 120, 112));
            c.drawLine(cx + i * 2.2f, horizon, xb, h, grid);
        }
        // сама линия горизонта
        Paint horizonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        horizonPaint.setColor(0x664BFFD8);
        horizonPaint.setStrokeWidth(1.4f);
        c.drawLine(0, horizon, w, horizon, horizonPaint);

        // редкие базовые звёзды (для плотности)
        Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < 90; i++) {
            float x = rnd.nextFloat() * w;
            float yy = rnd.nextFloat() * h * 0.72f;
            float r = 0.4f + rnd.nextFloat() * 0.8f;
            int a = 20 + rnd.nextInt(60);
            dim.setColor(Color.argb(a, 190, 220, 235));
            c.drawCircle(x, yy, r, dim);
        }

        // сеть созвездий: тонкие линии между близкими звёздами
        if (starX != null && starCount > 1) {
            Paint link = new Paint(Paint.ANTI_ALIAS_FLAG);
            link.setStrokeWidth(0.7f);
            float maxD = Math.min(w, h) * 0.17f;
            float maxD2 = maxD * maxD;
            for (int i = 0; i < starCount; i++) {
                if (starY[i] > h * 0.78f) continue;
                for (int j = i + 1; j < starCount; j++) {
                    if (starY[j] > h * 0.78f) continue;
                    float dx = starX[i] - starX[j];
                    float dy = starY[i] - starY[j];
                    float d2 = dx * dx + dy * dy;
                    if (d2 > maxD2) continue;
                    float near = 1f - (float) Math.sqrt(d2) / maxD;
                    int a = (int) (8 + 26 * near);
                    link.setColor(Color.argb(a, 90, 220, 205));
                    c.drawLine(starX[i], starY[i], starX[j], starY[j], link);
                }
            }
        }

        // виньетка
        Paint vig = new Paint();
        vig.setShader(new RadialGradient(cx, h * 0.42f, Math.max(w, h) * 0.78f,
                new int[]{0x00000000, 0x00000000, 0xCC000000},
                new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, vig);

        // сканлайны
        Paint scan = new Paint();
        scan.setColor(0x0E000000);
        scan.setStrokeWidth(1f);
        for (float yy = 0; yy < h; yy += 3f) c.drawLine(0, yy, w, yy, scan);

        // туманности (отдельный слой, двигается)
        nebulaBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas n = new Canvas(nebulaBmp);
        Paint neb = new Paint(Paint.ANTI_ALIAS_FLAG);
        neb.setShader(new RadialGradient(w * 0.18f, h * 0.16f, w * 0.52f,
                new int[]{0x2A18FFC4, 0x1218FFC4, 0x0018FFC4},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        n.drawCircle(w * 0.18f, h * 0.16f, w * 0.52f, neb);
        neb.setShader(new RadialGradient(w * 0.88f, h * 0.34f, w * 0.46f,
                new int[]{0x282B4BFF, 0x0F2B4BFF, 0x002B4BFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        n.drawCircle(w * 0.88f, h * 0.34f, w * 0.46f, neb);
        neb.setShader(new RadialGradient(w * 0.52f, h * 0.86f, w * 0.6f,
                new int[]{0x1E7B2BFF, 0x0C7B2BFF, 0x007B2BFF},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        n.drawCircle(w * 0.52f, h * 0.86f, w * 0.6f, neb);
    }

    private Paint gradientPaint(int top, int bottom, int h) {
        Paint p = new Paint();
        p.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
        return p;
    }

    private void buildStars(int w, int h) {
        starCount = 150;
        starX = new int[starCount];
        starY = new float[starCount];
        starR = new int[starCount];
        starPh = new float[starCount];
        starSpd = new float[starCount];
        starTint = new int[starCount];
        for (int i = 0; i < starCount; i++) {
            starX[i] = (int) (rnd.nextFloat() * w);
            starY[i] = rnd.nextFloat() * h;
            starR[i] = rnd.nextInt(10) < 3 ? 2 : 1;
            starPh[i] = rnd.nextFloat() * 6.2832f;
            starSpd[i] = 0.4f + rnd.nextFloat() * 1.6f;
            int pick = rnd.nextInt(10);
            starTint[i] = pick < 5 ? 0xFFEAF6FF : (pick < 8 ? 0xFF9FF7E2 : 0xFFBFD4FF);
        }
    }

    private void resetCol(int i, boolean first) {
        seed[i] = (seed[i] == 0 ? (i * 131) + 17 : (seed[i] * 1103515245) + 12345) & Integer.MAX_VALUE;
        len[i] = (seed[i] % 12) + 8;
        speed[i] = ((seed[i] % 130) * 0.0016f) + 0.22f;
        phaseSpeed[i] = ((seed[i] % 90) * 1.2E-4f) + 0.008f;
        phase[i] = (seed[i] % 1000) / 10.0f;
        if (first) {
            y[i] = -((seed[i] % 1000) / 1000.0f) * getHeight() * 1.2f;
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

    // ------------------------------------------------------------------ кадр

    @Override
    public void run() {
        if (!isShown() || getWindowVisibility() != View.VISIBLE) return;
        if (!bgGate.tick()) {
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
            lastTs = SystemClock.uptimeMillis();
            removeCallbacks(this);
            postOnAnimation(this);
        } else {
            removeCallbacks(this);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        float dt = Math.min(32f, now - lastTs);
        lastTs = now;
        float t = now * 0.001f;

        if (bgBmp != null) canvas.drawBitmap(bgBmp, 0, 0, bmpPaint);

        // туманности дышат и медленно плывут
        if (nebulaBmp != null) {
            int nx = (int) (Math.sin(t * 0.05f) * 14f);
            int ny = (int) (Math.cos(t * 0.037f) * 10f);
            bmpPaint.setAlpha(190);
            canvas.drawBitmap(nebulaBmp, nx, ny, bmpPaint);
            bmpPaint.setAlpha(255);
        }

        drawStars(canvas, w, h, t, dt);
        drawShootingStar(canvas, w, h, now, dt, t);
        drawMatrix(canvas, h, dt, t);
        drawScanLine(canvas, w, h, t);
    }

    private void drawStars(Canvas canvas, int w, int h, float t, float dt) {
        for (int i = 0; i < starCount; i++) {
            // пиксели в секунду, а не в кадр: на 120 Гц звёзды не летят вдвое быстрее
            starY[i] -= dtDrift(i) * 3.6f * dt * 0.001f;
            if (starY[i] < -4f) starY[i] = h + 4f;
            float tw = 0.45f + 0.55f * (0.5f + 0.5f * (float) Math.sin(t * starSpd[i] + starPh[i]));
            int a = (int) (255 * tw);
            starPaint.setColor(starTint[i]);
            starPaint.setAlpha(a);
            canvas.drawCircle(starX[i], starY[i], starR[i], starPaint);
        }
    }

    private int dtDrift(int i) {
        return 1 + (i % 3);
    }

    private void drawShootingStar(Canvas canvas, int w, int h, long now, float dt, float t) {
        if (shootLife <= 0f && now >= nextShootAt) {
            boolean right = rnd.nextBoolean();
            shootX = right ? w * (0.05f + rnd.nextFloat() * 0.3f) : w * (0.65f + rnd.nextFloat() * 0.3f);
            shootY = h * (0.05f + rnd.nextFloat() * 0.35f);
            shootVX = (right ? 1f : -1f) * (0.55f + rnd.nextFloat() * 0.35f);
            shootVY = 0.32f + rnd.nextFloat() * 0.2f;
            shootLife = 1f;
            nextShootAt = now + 3200 + rnd.nextInt(5200);
        }
        if (shootLife <= 0f) return;

        float dist = (w + h) * 0.62f;
        float dx = shootVX * dist * dt * 0.0011f;
        float dy = shootVY * dist * dt * 0.0011f;
        shootX += dx;
        shootY += dy;
        shootLife -= dt * 0.00055f;
        if (shootLife <= 0f || shootX < -w * 0.4f || shootX > w * 1.4f || shootY > h) {
            shootLife = 0f;
            return;
        }

        // градиент хвоста строим от текущей головы, иначе шейдер остаётся
        // прибитым к точке спавна и комета летит с «отклеившимся» хвостом
        float tail = w * 0.28f * shootLife;
        shootShader = new LinearGradient(shootX, shootY,
                shootX - shootVX * tail, shootY - shootVY * tail,
                0x00E8FFF8, 0xFFB8FFF0, Shader.TileMode.CLAMP);
        shootPaint.setShader(shootShader);
        shootPaint.setStrokeWidth(2.2f);
        shootPaint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(shootX, shootY,
                shootX - shootVX * tail, shootY - shootVY * tail, shootPaint);
        shootPaint.setShader(null);
        shootPaint.setColor(0xFFE9FFF9);
        shootPaint.setAlpha((int) (235 * shootLife));
        canvas.drawCircle(shootX, shootY, 1.9f, shootPaint);
        shootPaint.setAlpha(255);
    }

    private void drawMatrix(Canvas canvas, int h, float dt, float t) {
        if (!ready) return;
        float baseline = fontSize * 0.84f;
        float drift = t * 10f;

        for (int i = 0; i < cols; i++) {
            y[i] = y[i] + (speed[i] * dt);
            phase[i] = phase[i] + (phaseSpeed[i] * dt);
            float head = y[i];
            if (head - (len[i] * fontSize) > fontSize + h) {
                resetCol(i, false);
                head = y[i];
            }
            float x = (i * colW) + (colW * 0.5f);
            float f = phase[i] + drift;

            // свечение головы
            if (head > -fontSize && head < h + fontSize) {
                canvas.save();
                canvas.translate(x, head + baseline - fontSize * 0.3f);
                glowPaint.setAlpha(150);
                canvas.drawCircle(0, 0, fontSize * 1.15f, glowPaint);
                canvas.restore();
            }

            int count = len[i];
            for (int row = 0; row < count; row++) {
                float yy = head - (fontSize * row);
                if (yy < -fontSize || yy > h + fontSize) continue;

                float f16 = (0.37f * row) + f;
                float frac = f16 - ((float) Math.floor(f16));
                float smooth = frac * frac * (3f - (frac * 2f));

                int alpha;
                int r, g, b;
                if (row == 0) {
                    alpha = 235; r = 190; g = 255; b = 226;          // белая голова
                } else if (row == 1) {
                    alpha = 130; r = 90; g = 255; b = 190;
                } else {
                    float fade = 1f - (((float) row) / count);
                    alpha = (int) (fade * fade * 90f + 6f);
                    r = 24; g = 214; b = 156;                        // неоновый бирюзовый
                }
                char cur = glyphAt(i, row, f16);
                int a0 = (int) (alpha * (1f - smooth));
                int a1 = (int) (alpha * smooth);
                if (a0 > 4) {
                    glyphPaint.setColor(Color.argb(a0, r, g, b));
                    canvas.drawText(String.valueOf(cur), x, yy + baseline, glyphPaint);
                }
                if (a1 > 4) {
                    glyphPaint.setColor(Color.argb(a1, r, g, b));
                    int n = GLYPHS.length();
                    int k = (((int) ((((seed[i] * 0.13f) + (row * 3.7f)) + f16) + phase[i])) + 1) % n;
                    if (k < 0) k += n;
                    canvas.drawText(String.valueOf(GLYPHS.charAt(k)),
                            x, yy + baseline + ((1f - smooth) * 0.8f), glyphPaint);
                }
            }
        }
    }

    private void drawScanLine(Canvas canvas, int w, int h, float t) {
        float period = 11f;
        float p = (t % period) / period;
        float yy = p * (h + 120f) - 60f;
        if (scanShader != null) {
            scanMatrix.setTranslate(0f, yy);
            scanShader.setLocalMatrix(scanMatrix);
            scanPaint.setShader(scanShader);
            canvas.drawRect(0, yy - 26f, w, yy + 26f, scanPaint);
            scanPaint.setShader(null);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (built && bgBmp == null && getWidth() > 0 && getHeight() > 0) {
            buildStars(getWidth(), getHeight());
            buildStatics(getWidth(), getHeight());
        }
        lastTs = SystemClock.uptimeMillis();
        startTs = lastTs;
        removeCallbacks(this);
        postOnAnimation(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(this);
        if (bgBmp != null) {
            bgBmp.recycle();
            bgBmp = null;
        }
        if (nebulaBmp != null) {
            nebulaBmp.recycle();
            nebulaBmp = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View view, int visibility) {
        super.onVisibilityChanged(view, visibility);
        if (visibility == View.VISIBLE) {
            lastTs = SystemClock.uptimeMillis();
            removeCallbacks(this);
            postOnAnimation(this);
        } else {
            removeCallbacks(this);
        }
    }
}
