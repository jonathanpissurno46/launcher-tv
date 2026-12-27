package com.hogar.telefacil;

import android.app.ActivityManager;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;

/** Lo que la app necesita de Android. No depende de que la pantalla siga abierta. */
final class AndroidPlatform implements Platform {
    private static final Uri HOME = Uri.parse("content://com.hogar.inicio.panel");
    private final Context app;
    private final Runnable onAuthorize;

    AndroidPlatform(Context app, Runnable onAuthorize) { this.app = app; this.onAuthorize = onAuthorize; }

    static String localIp() throws IOException {
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
            for (InetAddress a : Collections.list(n.getInetAddresses()))
                if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
        return null;
    }

    static String portOpen() throws IOException {
        for (String h : new String[]{"127.0.0.1", localIp()})
            try (Socket s = new Socket()) { s.connect(new InetSocketAddress(h, 5555), 1500); return h; }
            catch (IOException ignored) { }
        return null;
    }

    @Override public Adb connect() throws IOException {
        String h = portOpen();
        if (h == null) throw new IOException("La depuración está cerrada en la tele");
        return new Adb(h, 5555, Adb.loadKey(new File(app.getFilesDir(), "adbkey")), onAuthorize);
    }

    @Override public String model() { return Build.MODEL; }
    @Override public String version() { return Build.VERSION.RELEASE; }

    @Override public String label(String pkg) {
        try {
            PackageManager pm = app.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) { return pkg; }
    }

    @Override public byte[] icon(String pkg) {
        try {
            Drawable d = app.getPackageManager().getApplicationIcon(pkg);
            Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            int w = Math.max(1, d.getIntrinsicWidth()), h = Math.max(1, d.getIntrinsicHeight());
            float k = 96f / Math.max(w, h);
            int dw = Math.round(w * k), dh = Math.round(h * k);
            d.setBounds((96 - dw) / 2, (96 - dh) / 2, (96 + dw) / 2, (96 + dh) / 2);
            d.draw(new Canvas(b));
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
            return o.toByteArray();
        } catch (PackageManager.NameNotFoundException e) { return null; }
    }

    @Override public byte[] banner(String pkg) {
        try {
            PackageManager pm = app.getPackageManager();
            Drawable d = null;
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i != null && i.getComponent() != null) d = pm.getActivityBanner(i.getComponent());
            if (d == null) d = pm.getApplicationBanner(pkg);
            if (d == null) return null;
            int w = 288, h = Math.max(1, Math.round(288f * Math.max(1, d.getIntrinsicHeight()) / Math.max(1, d.getIntrinsicWidth())));
            Bitmap b = Bitmap.createBitmap(w, Math.min(h, 576), Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, b.getWidth(), b.getHeight());
            d.draw(new Canvas(b));
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
            b.recycle();
            return o.toByteArray();
        } catch (PackageManager.NameNotFoundException e) { return null; }
    }

    @Override public long[] space() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        StatFs f = new StatFs(Environment.getDataDirectory().getPath());
        return new long[]{m.availMem, m.totalMem, f.getAvailableBytes(), f.getTotalBytes()};
    }

    @Override public byte[] asset(String name) throws IOException {
        try (InputStream in = app.getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }

    @Override public File launcherApk() throws IOException {
        File f = new File(app.getExternalFilesDir(null), "inicio.apk");
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(asset("inicio.apk")); }
        return f;
    }

    @Override public String launcher(String method, String arg) throws IOException {
        Bundle b;
        try { b = app.getContentResolver().call(HOME, method, arg, null); }
        catch (IllegalArgumentException e) { return null; } // sin launcher, o versión sin panel
        catch (SecurityException e) { throw new Device.Denied("Inicio está firmado con otra clave. Reinstálalo desde aquí."); }
        if (b == null) return null;
        if (b.getString("error") != null) throw new Device.Denied(b.getString("error"));
        return b.getString("json");
    }

    @Override public void launcherPhoto(byte[] jpeg) throws IOException {
        if (launcher("estado", "") == null) throw new Device.Denied("Instala o actualiza Inicio primero");
        try (OutputStream o = app.getContentResolver().openOutputStream(Uri.withAppendedPath(HOME, "subida"), "w")) { o.write(jpeg); }
        launcher("subida", "");
    }

    @Override public byte[] launcherThumb(String name) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 4;
        Bitmap b;
        try (InputStream in = app.getContentResolver().openInputStream(Uri.withAppendedPath(HOME, name))) {
            b = BitmapFactory.decodeStream(in, null, o);
        } catch (FileNotFoundException | RuntimeException e) { return null; }
        if (b == null) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 80, out);
        b.recycle();
        return out.toByteArray();
    }

    @Override public void keepAlive() {
        MainActivity.preview = true;
        app.startForegroundService(new Intent(app, KeepAlive.class));
    }
}
