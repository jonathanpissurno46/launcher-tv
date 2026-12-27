package com.hogar.inicio;

import android.app.*;
import android.content.*;
import android.os.SystemClock;

/** Limpieza periódica de memoria. No despierta la tele y no toca la app que se está viendo. */
public final class Clean extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        PendingResult r = goAsync();
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try { run(app); schedule(app, false); } finally { r.finish(); }
        }).start();
    }

    /** Cierra apps en segundo plano. Android respeta las que están sonando o enviando a la tele. */
    static void run(Context c) {
        SharedPreferences p = c.getSharedPreferences("inicio", Context.MODE_PRIVATE);
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        for (String k : new Apps(c, p).names().keySet())
            if (!k.equals("com.hogar.telefacil") && !k.equals("com.android.tv.settings")) am.killBackgroundProcesses(k);
    }

    /** Programa la siguiente, o la anula si no toca. soon: recién activada, la primera es al minuto. */
    static void schedule(Context c, boolean soon) {
        String v = Style.get(c.getSharedPreferences("inicio", Context.MODE_PRIVATE), "limpieza");
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, Clean.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        if (!v.matches("\\d+")) return;
        long wait = soon ? 60_000 : Integer.parseInt(v) * 60_000L;
        am.setWindow(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + wait, wait / 6, pi);
    }
}
