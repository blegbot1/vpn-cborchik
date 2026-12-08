package com.cybportal.bs;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.widget.TextView;

import java.util.Random;

/**
 * Заголовок с редким «глитчем»: раз в несколько секунд на пару кадров
 * расходится в циан/магента, как сбойный CRT. В обычное время — обычный TextView.
 */
public class GlitchTextView extends TextView {

    private final Random rnd = new Random();
    private long nextGlitchAt;
    private long glitchUntil;

    public GlitchTextView(Context context) {
        super(context);
        init();
    }

    public GlitchTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public GlitchTextView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        init();
    }

    private void init() {
        nextGlitchAt = SystemClock.uptimeMillis() + 3200;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        if (now >= nextGlitchAt) {
            glitchUntil = now + 80 + rnd.nextInt(130);
            nextGlitchAt = now + 2400 + rnd.nextInt(4200);
        }
        if (now >= glitchUntil) {
            super.onDraw(canvas);
            return;
        }

        int original = getCurrentTextColor();
        float dx = 1.2f + rnd.nextFloat() * 1.8f;

        setTextColor(0xB000FFFF);
        canvas.save();
        canvas.translate(-dx, 0f);
        super.onDraw(canvas);
        canvas.restore();

        setTextColor(0xB0FF2BD6);
        canvas.save();
        canvas.translate(dx, 0f);
        super.onDraw(canvas);
        canvas.restore();

        setTextColor(original);
        canvas.save();
        canvas.translate(rnd.nextFloat() * 1.8f - 0.9f, 0f);
        super.onDraw(canvas);
        canvas.restore();
    }
}
