package com.hogar.inicio;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.CancellationSignal;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Dónde está la tele, para el tiempo. Se detecta sola cada pocas horas:
 * 1) ubicación por WiFi (servicio de ubicación de Google, sin GPS),
 * 2) si no, ubicación aproximada por la conexión a internet,
 * 3) si no, no se muestra el tiempo.
 * Solo se guarda la última posición; no hay historial.
 */
final class Place {
    static final double DEF_LAT = 0, DEF_LON = 0;
    static final String DEF_NAME = "";
    static final long REFRESH_MS = 4 * 60 * 60 * 1000L; // cada 4 horas

    double lat = DEF_LAT, lon = DEF_LON;
    String name = DEF_NAME;
    String source = "fijo"; // wifi | internet | fijo
    long time = 0;

    boolean known() { return lat != DEF_LAT || lon != DEF_LON; }

    boolean stale() { return System.currentTimeMillis() - time > REFRESH_MS; }

    void load(SharedPreferences p) {
        lat = Double.longBitsToDouble(p.getLong("p_lat", Double.doubleToLongBits(DEF_LAT)));
        lon = Double.longBitsToDouble(p.getLong("p_lon", Double.doubleToLongBits(DEF_LON)));
        name = p.getString("p_name", DEF_NAME);
        source = p.getString("p_src", "fijo");
        time = p.getLong("p_time", 0);
    }

    void save(SharedPreferences p) {
        p.edit().putLong("p_lat", Double.doubleToLongBits(lat)).putLong("p_lon", Double.doubleToLongBits(lon))
                .putString("p_name", name).putString("p_src", source).putLong("p_time", time).apply();
    }

    static boolean hasPermission(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** En un hilo de fondo. Devuelve true si la posición cambió de forma apreciable (más de ~2 km). */
    boolean resolve(Context c) {
        double[] pos = null;
        String src = "fijo", ipCity = null;

        if (hasPermission(c)) {
            Location l = wifiLocation(c);
            if (l != null) { pos = new double[]{l.getLatitude(), l.getLongitude()}; src = "wifi"; }
        }
        if (pos == null) {
            JSONObject j = getJson("https://ipwho.is/?fields=success,latitude,longitude,city");
            if (j != null && j.optBoolean("success") && j.has("latitude")) {
                pos = new double[]{j.optDouble("latitude"), j.optDouble("longitude")};
                ipCity = j.optString("city", null);
                src = "internet";
            }
        }
        if (pos == null) {
            // Sin datos nuevos: se mantiene lo último que se supiera.
            time = System.currentTimeMillis() - REFRESH_MS + 30 * 60 * 1000L; // reintento en 30 min
            return false;
        }

        boolean moved = distanceKm(lat, lon, pos[0], pos[1]) > 2 || time == 0;
        String n = (moved || "fijo".equals(source)) ? placeName(c, pos[0], pos[1]) : name;
        if (n == null || n.isEmpty()) n = ipCity != null && !ipCity.isEmpty() ? ipCity : (moved ? "Tu zona" : name);
        lat = round4(pos[0]);
        lon = round4(pos[1]);
        name = n;
        source = src;
        time = System.currentTimeMillis();
        return moved;
    }

    private static Location wifiLocation(Context c) {
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null || !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return null;
            Location last = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (last != null && System.currentTimeMillis() - last.getTime() < REFRESH_MS) return last;
            if (android.os.Build.VERSION.SDK_INT < 30) return oneShotLegacy(lm, last);
            final Location[] got = {null};
            final CountDownLatch done = new CountDownLatch(1);
            CancellationSignal cancel = new CancellationSignal();
            java.util.concurrent.ExecutorService ex = Executors.newSingleThreadExecutor();
            try {
                lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, cancel, ex, l -> {
                    got[0] = l;
                    done.countDown();
                });
                if (!done.await(25, TimeUnit.SECONDS)) cancel.cancel();
            } finally {
                ex.shutdown();
            }
            return got[0] != null ? got[0] : last;
        } catch (Exception e) {
            return null;
        }
    }

    /** Android 9 y 10: petición única a la antigua usanza. */
    @SuppressWarnings("deprecation")
    private static Location oneShotLegacy(LocationManager lm, Location last) throws InterruptedException {
        final Location[] got = {null};
        final CountDownLatch done = new CountDownLatch(1);
        android.os.HandlerThread ht = new android.os.HandlerThread("ubicacion");
        ht.start();
        try {
            lm.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, new android.location.LocationListener() {
                @Override public void onLocationChanged(Location l) { got[0] = l; done.countDown(); }
                @Override public void onStatusChanged(String p, int st, android.os.Bundle b) { }
                @Override public void onProviderEnabled(String p) { }
                @Override public void onProviderDisabled(String p) { }
            }, ht.getLooper());
            done.await(25, TimeUnit.SECONDS);
        } catch (SecurityException e) {
            return last;
        } finally {
            ht.quitSafely();
        }
        return got[0] != null ? got[0] : last;
    }

    /** Nombre del pueblo o ciudad: primero el servicio del propio Android; si falla, BigDataCloud (gratuito). */
    private static String placeName(Context c, double la, double lo) {
        try {
            if (Geocoder.isPresent()) {
                List<Address> a = new Geocoder(c, new Locale("es", "ES")).getFromLocation(la, lo, 1);
                if (a != null && !a.isEmpty()) {
                    Address ad = a.get(0);
                    String n = ad.getLocality();
                    if (n == null || n.isEmpty()) n = ad.getSubAdminArea();
                    if (n != null && !n.isEmpty()) return n;
                }
            }
        } catch (Exception ignored) { }
        JSONObject j = getJson("https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=" + round4(la)
                + "&longitude=" + round4(lo) + "&localityLanguage=es");
        if (j != null) {
            String n = j.optString("city", "");
            if (n.isEmpty()) n = j.optString("locality", "");
            if (!n.isEmpty()) return n;
        }
        return null;
    }

    static JSONObject getJson(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new JSONObject(out.toString("UTF-8"));
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static double round4(double v) { return Math.round(v * 10000d) / 10000d; }

    static double distanceKm(double a1, double o1, double a2, double o2) {
        double r = 6371, dLa = Math.toRadians(a2 - a1), dLo = Math.toRadians(o2 - o1);
        double h = Math.sin(dLa / 2) * Math.sin(dLa / 2)
                + Math.cos(Math.toRadians(a1)) * Math.cos(Math.toRadians(a2)) * Math.sin(dLo / 2) * Math.sin(dLo / 2);
        return 2 * r * Math.asin(Math.sqrt(h));
    }
}
