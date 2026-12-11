package com.cyberportal.lite;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Kill Switch / Always-on VPN: при неожиданном обрыве туннеля не пускает
 * трафик «голым», показывает постоянное уведомление и пытается авто-восстановить
 * соединение. Без root полная блокировка трафика невозможна, поэтому режим
 * работает как «тревожный» — предупреждает пользователя и не даёт приложению
 * молча работать без защиты.
 */
public final class KillSwitchManager {

    private static final String CHANNEL_ID = "cplite_killswitch";
    private static final int NOTIF_ID = 2001;

    private final Context ctx;
    private final NotificationManager nm;
    private volatile boolean active = false;
    private volatile long brokeAt = 0;

    public KillSwitchManager(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL_ID,
                    "Kill Switch", NotificationManager.IMPORTANCE_HIGH));
        }
    }

    /** Включить режим защиты: туннель был, но оборвался не по воле пользователя. */
    public void activate() {
        if (active) return;
        active = true;
        brokeAt = System.currentTimeMillis();
        showNotification();
        AppLog.w("CPLite/KillSwitch", "АКТИВЕН: туннель оборван, трафик не защищён");
    }

    /** Выключить защиту: пользователь сам отключил VPN или туннель восстановлен. */
    public void deactivate() {
        if (!active) return;
        active = false;
        brokeAt = 0;
        hideNotification();
        AppLog.i("CPLite/KillSwitch", "деактивирован");
    }

    public boolean isActive() {
        return active;
    }

    public long brokeAt() {
        return brokeAt;
    }

    private void showNotification() {
        if (nm == null) return;
        Intent intent = new Intent(ctx, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(ctx, 0, intent,
                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);
        b.setContentTitle("vpn-cborchik · Kill Switch")
                .setContentText("Туннель оборван — интернет не защищён. Нажмите, чтобы восстановить.")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setWhen(brokeAt)
                .setPriority(Notification.PRIORITY_HIGH);
        nm.notify(NOTIF_ID, b.build());
    }

    private void hideNotification() {
        if (nm != null) nm.cancel(NOTIF_ID);
    }
}
