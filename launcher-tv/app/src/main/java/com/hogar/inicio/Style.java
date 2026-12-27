package com.hogar.inicio;

import android.content.SharedPreferences;
import java.util.*;

/** Aspecto elegido desde el panel. Solo se aceptan los valores de esta lista. */
final class Style {
    static final Map<String, List<String>> OPTIONS = new LinkedHashMap<>();
    static {
        OPTIONS.put("posicion", Arrays.asList("abajo", "centro"));
        OPTIONS.put("formato", Arrays.asList("ancha", "cuadrada", "circulo"));
        OPTIONS.put("letra", Arrays.asList("normal", "condensada", "clasica", "informal"));
        OPTIONS.put("texto", Arrays.asList("normal", "grande"));
        OPTIONS.put("tamano", Arrays.asList("normal", "pequeno", "grande"));
        OPTIONS.put("esquinas", Arrays.asList("redondas", "suaves", "maximas"));
        OPTIONS.put("color", Arrays.asList("ffffff", "7dd3fc", "86efac", "fcd34d", "f9a8d4", "fdba74"));
        OPTIONS.put("oscuro", Arrays.asList("0", "25", "50"));
        OPTIONS.put("nombres", Arrays.asList("foco", "siempre"));
        OPTIONS.put("saludo", Arrays.asList("si", "no"));
        OPTIONS.put("fecha", Arrays.asList("si", "no"));
        OPTIONS.put("hora", Arrays.asList("normal", "grande", "no"));
        OPTIONS.put("reloj", Arrays.asList("24", "12"));
        OPTIONS.put("titulo", Arrays.asList("si", "no"));
        OPTIONS.put("tiempo", Arrays.asList("si", "no"));
        OPTIONS.put("lugar", Arrays.asList("si", "no"));
        // Botones. "Todas las apps" no se puede quitar: desde ahí siempre se llega a Ajustes.
        for (String b : new String[]{"fondos", "tdt", "hdmi1", "hdmi2", "hdmi3", "hdmi4", "usb", "ajustes"})
            OPTIONS.put(b, Arrays.asList("si", "no"));
        OPTIONS.put("limpieza", Arrays.asList("no", "15", "30", "60", "diaria", "siempre"));
    }

    final int w, h, accent, dim, lift;
    final String font;
    final float textScale;
    /** Horas entre limpiezas automáticas de memoria; 0 = nunca. */
    final float cleanHours;
    final float radius;
    final boolean square, names, greeting, date, clock, bigClock, title, weather, town;
    final String clockFormat;
    private final SharedPreferences prefs;

    Style(SharedPreferences p) {
        prefs = p;
        String size = get(p, "tamano"), corners = get(p, "esquinas");
        String format = get(p, "formato"), clean = get(p, "limpieza"), face = get(p, "letra");
        int wide = size.equals("grande") ? 184 : size.equals("pequeno") ? 116 : 144;
        h = Math.round(wide * 90 / 144f);
        square = !format.equals("ancha");
        w = square ? h : wide;
        radius = h * (format.equals("circulo") ? 0.5f : corners.equals("suaves") ? 0.09f : corners.equals("maximas") ? 0.42f : 20 / 90f);
        lift = get(p, "posicion").equals("centro") ? 140 : get(p, "texto").equals("grande") ? 14 : 0;
        font = face.equals("condensada") ? "sans-serif-condensed" : face.equals("clasica") ? "serif"
                : face.equals("informal") ? "casual" : "sans-serif";
        textScale = get(p, "texto").equals("grande") ? 1.15f : 1f;
        cleanHours = clean.equals("diaria") ? 24 : clean.equals("siempre") ? 0.25f : 0;
        accent = 0xFF000000 | Integer.parseInt(get(p, "color"), 16);
        dim = Integer.parseInt(get(p, "oscuro")) * 255 / 100 << 24;
        names = get(p, "nombres").equals("siempre");
        date = shows("fecha");
        clock = !get(p, "hora").equals("no");
        bigClock = get(p, "hora").equals("grande");
        clockFormat = get(p, "reloj").equals("12") ? "h:mm" : "HH:mm";
        town = shows("lugar");
        greeting = get(p, "saludo").equals("si");
        title = get(p, "titulo").equals("si");
        weather = get(p, "tiempo").equals("si");
    }

    boolean shows(String k) { return get(prefs, k).equals("si"); }

    static String get(SharedPreferences p, String k) {
        List<String> o = OPTIONS.get(k);
        String v = p.getString("st_" + k, o.get(0));
        return o.contains(v) ? v : o.get(0);
    }
}
