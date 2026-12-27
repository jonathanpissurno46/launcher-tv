package com.hogar.telefacil;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/** Pantalla de la tele: conecta con su depuración y muestra el QR del panel mientras esté abierta. */
public final class MainActivity extends Activity {
    private static final int PORT = 8766;
    private ExecutorService worker;
    private TextView status, address;
    private ImageView qr;
    private Button action, optimize, unlink;
    /** Estáticos para que el panel sobreviva a la pantalla durante "Ver en la tele". */
    private static Device tv;
    private static volatile PanelServer server;
    private static String url;
    static volatile boolean preview;
    private static volatile boolean optimizing;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(0xFF0D0F17);
        row.setPadding(dp(56), dp(32), dp(56), dp(32));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text("Launcher TV", 34, Color.WHITE));
        status = text("", 18, 0xFFC9D1E0);
        status.setLineSpacing(0, 1.3f);
        status.setPadding(0, dp(12), dp(32), dp(20));
        col.addView(status);
        action = button("Abrir los ajustes");
        action.setOnClickListener(v -> settings());
        col.addView(action, new LinearLayout.LayoutParams(-2, -2));
        optimize = button("Optimizar mi tele");
        optimize.setOnClickListener(v -> askOptimize());
        LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(-2, -2);
        ol.bottomMargin = dp(12);
        col.addView(optimize, ol);
        unlink = button("Desvincular móviles");
        unlink.setOnClickListener(v -> { getPreferences(0).edit().remove("codigo").apply(); stopAll(); startAll(); });
        col.addView(unlink, new LinearLayout.LayoutParams(-2, -2));
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.CENTER_HORIZONTAL);
        qr = new ImageView(this);
        right.addView(qr, new LinearLayout.LayoutParams(dp(260), dp(260)));
        address = text("", 14, 0xFFC9D1E0);
        address.setPadding(0, dp(12), 0, 0);
        right.addView(address);
        row.addView(right);
        setContentView(row);
    }

    @Override protected void onStart() { super.onStart(); startAll(); }
    @Override protected void onStop() { worker.shutdownNow(); if (!preview && !optimizing) stopPanel(); super.onStop(); }

    private void askOptimize() {
        String text = "• Apaga la publicidad, las sugerencias y el seguimiento conocidos\n"
                + "• Acelera las animaciones\n• Limpia la memoria y las cachés\n\n"
                + "Tus apps y cuentas se quedan. Hay una copia guardada: puedes deshacerlo desde el móvil, en Restaurar.";
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("¿Optimizar esta tele?").setNegativeButton("Cancelar", null);
        boolean ours = getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY).activityInfo.packageName.equals(Catalog.LAUNCHER);
        if (ours) b.setMessage(text).setPositiveButton("Optimizar", (d, w) -> optimize(true));
        else b.setMessage("• Pone una pantalla de inicio sin anuncios\n" + text)
                .setPositiveButton("Optimizar", (d, w) -> optimize(true))
                .setNeutralButton("Mantener mi pantalla de inicio", (d, w) -> optimize(false));
        AlertDialog d = b.create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus());
        d.show();
    }

    /** Sigue aunque se salga de la app; al terminar cierra el panel si ya no se ve. */
    private void optimize(boolean home) {
        Device d = tv;
        if (optimizing || d == null) return;
        optimizing = true;
        optimize.setEnabled(false);
        new Thread(() -> {
            String end;
            try {
                Map<String, Object> r = d.optimize(home, t -> show(t, url, false));
                StringBuilder s = new StringBuilder("Listo. Tu tele está optimizada.\n");
                for (Object t : (List<?>) r.get("hecho")) s.append("\n✓ ").append(t);
                for (Object t : (List<?>) r.get("fallos")) s.append("\n✗ ").append(t);
                end = s + "\n\nPulsa el botón Inicio del mando, o escanea el código para personalizarla.";
            } catch (Exception e) { end = "No se pudo optimizar: " + e.getMessage(); }
            optimizing = false;
            String text = end;
            runOnUiThread(() -> {
                optimize.setEnabled(true);
                show(text, url, false);
                if (worker.isShutdown() && !preview) stopPanel();
            });
        }).start();
    }

    private void startAll() {
        ExecutorService w = worker = Executors.newSingleThreadExecutor();
        preview = false;
        stopService(new Intent(this, KeepAlive.class));
        if (server != null) { if (!optimizing) ready(); return; }
        Platform os = new AndroidPlatform(getApplicationContext(), () ->
                show("Acepta el aviso «¿Permitir depuración USB?» y marca «Permitir siempre».", null, false));
        Device d = tv = new Device(os, new File(getFilesDir(), "copia-original.properties"));
        show("Conectando con la tele…", null, false);
        w.execute(() -> {
            while (!w.isShutdown()) {
                try {
                    if (AndroidPlatform.localIp() == null) throw new IOException("Conecta la tele al WiFi.");
                    if (AndroidPlatform.portOpen() == null) throw new IOException(
                            Settings.Global.getInt(getContentResolver(), "adb_enabled", 0) == 1
                            ? "La depuración está activada, pero este aparato no la abre en la red.\n\n"
                            + "Reinícialo y vuelve a probar. Si sigue igual, solo admite depuración inalámbrica con código, "
                            + "que Launcher TV todavía no puede usar."
                            : "Falta activar la depuración:\n\n"
                            + "1. Ajustes → Preferencias del dispositivo → Información\n"
                            + "2. Pulsa OK 7 veces sobre «Compilación»\n"
                            + "3. Vuelve atrás y entra en Opciones de desarrollador\n"
                            + "4. Activa «Depuración USB» y vuelve a esta app");
                    d.open();
                    String code = code();
                    PanelServer s = new PanelServer(d, os, code, PORT);
                    if (w.isShutdown()) { s.stop(); return; }
                    server = s;
                    url = "http://" + AndroidPlatform.localIp() + ":" + PORT + "/?c=" + code;
                    ready();
                    return;
                } catch (Exception e) {
                    if (w.isShutdown()) return;
                    show(e.getMessage() == null ? "No se pudo conectar. Reintentando…" : e.getMessage(), null, true);
                    try { Thread.sleep(3000); } catch (InterruptedException i) { return; }
                }
            }
        });
    }

    private void ready() {
        show("Escanea el código con la cámara del móvil.\n\n"
                + "El móvil tiene que estar en el mismo WiFi que la tele. "
                + "Deja esta pantalla abierta mientras usas el panel.", url, false);
    }

    private void stopAll() { worker.shutdownNow(); stopPanel(); }

    static void stopPanel() {
        PanelServer s = server;
        server = null;
        if (s != null) s.stop();
        Device d = tv;
        if (d != null) new Thread(d::close).start();
    }

    static long idleMs() {
        PanelServer s = server;
        return s == null ? Long.MAX_VALUE : System.currentTimeMillis() - s.lastUse;
    }

    private String code() {
        SharedPreferences p = getPreferences(0);
        String c = p.getString("codigo", null);
        if (c == null) {
            byte[] r = new byte[15];
            new SecureRandom().nextBytes(r);
            c = Base64.getUrlEncoder().withoutPadding().encodeToString(r);
            p.edit().putString("codigo", c).apply();
        }
        return c;
    }

    private void show(String msg, String url, boolean settings) {
        runOnUiThread(() -> {
            status.setText(msg);
            action.setVisibility(settings ? View.VISIBLE : View.GONE);
            optimize.setVisibility(url != null ? View.VISIBLE : View.GONE);
            unlink.setVisibility(url != null ? View.VISIBLE : View.GONE);
            qr.setImageBitmap(url == null ? null : qrBitmap(url, dp(260)));
            address.setText(url == null ? "" : url.substring(7, url.indexOf('/', 7)));
            (settings ? action : optimize).requestFocus();
        });
    }

    private void settings() {
        boolean dev = Settings.Global.getInt(getContentResolver(), "development_settings_enabled", 0) == 1;
        for (String a : dev ? new String[]{Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, Settings.ACTION_SETTINGS}
                : new String[]{Settings.ACTION_DEVICE_INFO_SETTINGS, Settings.ACTION_SETTINGS})
            try { startActivity(new Intent(a)); return; } catch (ActivityNotFoundException ignored) { }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        return t;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setTextSize(17);
        b.setPadding(dp(22), dp(10), dp(22), dp(10));
        GradientDrawable on = new GradientDrawable(), off = new GradientDrawable();
        on.setColor(Color.WHITE); on.setCornerRadius(dp(12));
        off.setColor(0x26FFFFFF); off.setCornerRadius(dp(12));
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[0], off);
        b.setBackground(bg);
        b.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {}}, new int[]{0xFF0D0F17, Color.WHITE}));
        return b;
    }

    private static Bitmap qrBitmap(String text, int size) {
        QrCode q = QrCode.encode(text);
        int n = q.size + 8, m = size / n, off = (size - n * m) / 2;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        for (int y = 0; y < q.size; y++)
            for (int x = 0; x < q.size; x++)
                if (q.dark[y][x]) c.drawRect(off + (x + 4) * m, off + (y + 4) * m,
                        off + (x + 5) * m, off + (y + 5) * m, p);
        return b;
    }
}
