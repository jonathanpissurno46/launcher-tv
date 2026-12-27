package com.hogar.telefacil;

import android.app.*;
import android.content.Intent;
import android.os.*;

/** Mantiene el panel mientras se ve el resultado en la tele; lo cierra tras 10 minutos sin uso. */
public final class KeepAlive extends Service {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable check = new Runnable() {
        @Override public void run() {
            if (MainActivity.idleMs() < 10 * 60_000L) { h.postDelayed(this, 30_000); return; }
            MainActivity.stopPanel();
            stopSelf();
        }
    };

    @Override public int onStartCommand(Intent i, int flags, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("panel", "Panel abierto", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, "panel").setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("Panel de Launcher TV abierto").build());
        h.removeCallbacks(check);
        h.postDelayed(check, 30_000);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() { h.removeCallbacks(check); super.onDestroy(); }
    @Override public IBinder onBind(Intent i) { return null; }
}
