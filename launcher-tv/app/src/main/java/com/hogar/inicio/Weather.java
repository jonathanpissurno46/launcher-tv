package com.hogar.inicio;

import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Tiempo actual del lugar donde está la tele (ver Place) desde Open-Meteo: gratuito y sin cuenta. */
final class Weather {
    static final long REFRESH_MS = 30 * 60 * 1000L;

    int temp = Integer.MIN_VALUE;
    int code = -1;
    boolean day = true;
    long time = 0;

    boolean valid() { return temp != Integer.MIN_VALUE && code >= 0; }
    boolean stale() { return System.currentTimeMillis() - time > REFRESH_MS; }

    void load(SharedPreferences p) {
        temp = p.getInt("w_temp", Integer.MIN_VALUE);
        code = p.getInt("w_code", -1);
        day = p.getBoolean("w_day", true);
        time = p.getLong("w_time", 0);
    }

    void save(SharedPreferences p) {
        p.edit().putInt("w_temp", temp).putInt("w_code", code).putBoolean("w_day", day).putLong("w_time", time).apply();
    }

    /** Se llama en un hilo de fondo. Devuelve true si consiguió datos nuevos. */
    boolean fetch(double lat, double lon) {
        HttpURLConnection c = null;
        try {
            URL u = new URL("https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                    + "&current=temperature_2m,weather_code,is_day&timezone=auto");
            c = (HttpURLConnection) u.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() != 200) return false;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            JSONObject cur = new JSONObject(out.toString("UTF-8")).getJSONObject("current");
            temp = (int) Math.round(cur.getDouble("temperature_2m"));
            code = cur.getInt("weather_code");
            day = cur.optInt("is_day", 1) == 1;
            time = System.currentTimeMillis();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    String label() {
        int c = code;
        if (c == 0) return day ? "Soleado" : "Despejado";
        if (c <= 2) return "Poco nuboso";
        if (c == 3) return "Nublado";
        if (c <= 48) return "Niebla";
        if (c <= 57) return "Llovizna";
        if (c <= 67) return "Lluvia";
        if (c <= 77) return "Nieve";
        if (c <= 82) return "Chubascos";
        if (c <= 86) return "Nieve";
        return "Tormenta";
    }

    int icon() {
        int c = code;
        if (c == 0) return day ? R.drawable.ic_sun : R.drawable.ic_moon;
        if (c <= 2) return day ? R.drawable.ic_partly : R.drawable.ic_partly_night;
        if (c == 3) return R.drawable.ic_cloud;
        if (c <= 48) return R.drawable.ic_fog;
        if (c <= 67) return R.drawable.ic_rain;
        if (c <= 77) return R.drawable.ic_snow;
        if (c <= 82) return R.drawable.ic_rain;
        if (c <= 86) return R.drawable.ic_snow;
        return R.drawable.ic_storm;
    }
}
