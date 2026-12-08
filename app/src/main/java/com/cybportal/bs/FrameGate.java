package com.cybportal.bs;

import android.os.SystemClock;

/**
 * Ограничитель кадров для анимаций. Экономит GPU/CPU: на 120 Гц экране
 * фон и мелкие кольца не нужно перерисовывать чаще 30 раз в секунду.
 */
public final class FrameGate {

    private final long interval;
    private long last;

    public FrameGate(int fps) {
        interval = Math.max(1L, 1000L / Math.max(1, fps));
    }

    /** true, если с прошлого разрешённого кадра прошёл интервал. */
    public boolean tick() {
        long now = SystemClock.uptimeMillis();
        if (now - last < interval) return false;
        last = now;
        return true;
    }

    public void reset() {
        last = 0L;
    }
}
