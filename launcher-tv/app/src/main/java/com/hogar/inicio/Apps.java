package com.hogar.inicio;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lista de aplicaciones instaladas, favoritas fijadas en inicio y sus datos de marca. */
final class Apps {

    static final class App {
        String pkg, label, hint;
        ComponentName component;
        Drawable banner, icon;
        int brandBg = 0xFF2A2F3D, brandFg = 0xFFFFFFFF;
        String mark;
        float markSize = 22;
        boolean tool; // herramienta de la tele (no es una app de contenido)
    }

    /** Entradas del sistema que no son apps de verdad: no se muestran (no se desactivan ni se borran). */
    private static final java.util.Set<String> HIDDEN = new java.util.HashSet<>(Arrays.asList(
            "com.mediatek.tv.service",                       // com.mstar.netflixobserver (servicio interno)
            "com.mstar.android.tv.disclaimercustomization",  // aviso legal de fábrica
            "com.mitv.updater",                              // actualizaciones: ya están en Ajustes
            "com.mstar.netflixobserver",                     // servicio interno (otros modelos)
            "org.chromium.webview_shell",                    // navegador de pruebas de WebView
            "com.mitv.dream",                                // ajustes del salvapantallas de Xiaomi
            "com.mediatek.androidbox"                        // menú interno de MediaTek
    ));

    /** Herramientas de la tele, con un nombre más claro. */
    private static final Map<String, String> TOOLS = new HashMap<>();
    static {
        TOOLS.put("com.android.tv.settings", "Ajustes");
        TOOLS.put("com.mitv.livetv", "TDT");
        TOOLS.put("com.mediatek.wwtv.tvcenter", "TDT");
        TOOLS.put("com.xiaomi.mitv.mediaexplorer", "USB y archivos");
        TOOLS.put("com.mitv.gallery", "Galería");
        TOOLS.put("com.xiaomi.mitv.smartshare", "Duplicar pantalla");
        TOOLS.put("com.xiaomi.mitv.tvmanager", "TV Manager");
    }

    static final String[] DEFAULT_PINS = {
            "com.netflix.ninja", "com.google.android.youtube.tv", "com.amazon.amazonvideo.livingroom",
            "com.google.android.youtube.tvmusic", "com.android.app.stella.tv", "com.esaba.downloader",
            "com.android.vending"
    };

    private static final Map<String, Object[]> BRAND = new HashMap<>();
    static {
        // paquete -> { texto, fondo, color, tamaño, frase }
        BRAND.put("com.netflix.ninja", new Object[]{"NETFLIX", 0xFF0B0B0B, 0xFFE50914, 20f, "Seguir viendo"});
        BRAND.put("com.google.android.youtube.tv", new Object[]{"YouTube", 0xFFFFFFFF, 0xFFFF0033, 21f, "Vídeos y suscripciones"});
        BRAND.put("com.amazon.amazonvideo.livingroom", new Object[]{"prime video", 0xFF00A8E1, 0xFFFFFFFF, 18f, "Películas y series"});
        BRAND.put("com.google.android.youtube.tvmusic", new Object[]{"Music", 0xFF1A1A1A, 0xFFFF4E45, 23f, "Tu música"});
        BRAND.put("com.android.app.stella.tv", new Object[]{"Stella", 0xFF2B1E5C, 0xFFFFD66B, 23f, "Canales en directo"});
        BRAND.put("com.esaba.downloader", new Object[]{"D↓", 0xFFE87722, 0xFFFFFFFF, 30f, "Instalar apps"});
        BRAND.put("com.android.vending", new Object[]{"Play", 0xFFF1F3F4, 0xFF1A73E8, 23f, "Instalar y actualizar"});
    }

    private final Context ctx;
    private final PackageManager pm;
    private final SharedPreferences prefs;

    Apps(Context ctx, SharedPreferences prefs) {
        this.ctx = ctx;
        this.pm = ctx.getPackageManager();
        this.prefs = prefs;
    }

    /** Todas las apps que se pueden abrir (tele primero, luego móvil), sin repetir paquete. */
    List<App> all() {
        LinkedHashMap<String, App> map = new LinkedHashMap<>();
        addFrom(map, Intent.CATEGORY_LEANBACK_LAUNCHER);
        addFrom(map, Intent.CATEGORY_LAUNCHER);
        map.remove(ctx.getPackageName());
        List<App> list = new ArrayList<>(map.values());
        final Collator col = Collator.getInstance(new Locale("es", "ES"));
        list.sort((a, b) -> col.compare(a.label, b.label));
        return list;
    }

    /** Paquete y nombre, sin cargar imágenes; mismo criterio y orden que all(). */
    Map<String, String> names() {
        Map<String, String> m = new HashMap<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER})
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String p = r.activityInfo.packageName;
                if (m.containsKey(p) || HIDDEN.contains(p) || p.equals(ctx.getPackageName())) continue;
                m.put(p, TOOLS.containsKey(p) ? TOOLS.get(p) : String.valueOf(r.loadLabel(pm)));
            }
        final Collator col = Collator.getInstance(new Locale("es", "ES"));
        List<String> keys = new ArrayList<>(m.keySet());
        keys.sort((a, b) -> col.compare(m.get(a), m.get(b)));
        Map<String, String> out = new LinkedHashMap<>();
        for (String k : keys) out.put(k, m.get(k));
        return out;
    }

    private void addFrom(Map<String, App> map, String category) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
            ActivityInfo ai = r.activityInfo;
            if (map.containsKey(ai.packageName) || HIDDEN.contains(ai.packageName)) continue;
            App a = new App();
            a.pkg = ai.packageName;
            a.component = new ComponentName(ai.packageName, ai.name);
            CharSequence l = r.loadLabel(pm);
            a.label = l == null ? ai.packageName : l.toString();
            if (TOOLS.containsKey(a.pkg)) { a.label = TOOLS.get(a.pkg); a.tool = true; }
            Drawable b = hiRes(ai.applicationInfo, ai.banner != 0 ? ai.banner : ai.applicationInfo.banner);
            if (b == null) b = ai.loadBanner(pm);
            if (b == null) b = ai.applicationInfo.loadBanner(pm);
            a.banner = b == null ? null : crisp(b);
            a.icon = b == null ? r.loadIcon(pm) : crisp(r.loadIcon(pm));
            brand(a);
            map.put(a.pkg, a);
        }
    }

    /** El logotipo en su versión de más calidad (no la reducida a la densidad de la tele). */
    private Drawable hiRes(android.content.pm.ApplicationInfo app, int res) {
        if (res == 0) return null;
        try {
            return pm.getResourcesForApplication(app).getDrawableForDensity(res, android.util.DisplayMetrics.DENSITY_XXHIGH, null);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Los logotipos vienen a más resolución que el hueco y la tele los reduce mal (se ven pixelados).
     * Se pasan a imagen con "mipmaps": la tarjeta gráfica elige el tamaño más cercano y queda nítido.
     */
    private Drawable crisp(Drawable d) {
        try {
            int w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight();
            if (w <= 0 || h <= 0) { w = 640; h = 360; }
            float k = Math.min(1f, 640f / w);
            w = Math.max(1, Math.round(w * k));
            h = Math.max(1, Math.round(h * k));
            android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(bm);
            d.setBounds(0, 0, w, h);
            d.draw(c);
            bm.setHasMipMap(true);
            android.graphics.drawable.BitmapDrawable out = new android.graphics.drawable.BitmapDrawable(ctx.getResources(), bm);
            out.setFilterBitmap(true);
            out.setAntiAlias(true);
            return out;
        } catch (Throwable t) {
            return d;
        }
    }

    private static void brand(App a) {
        Object[] b = BRAND.get(a.pkg);
        if (b != null) {
            a.mark = (String) b[0];
            a.brandBg = (Integer) b[1];
            a.brandFg = (Integer) b[2];
            a.markSize = (Float) b[3];
            a.hint = (String) b[4];
        } else {
            a.mark = a.label;
            a.hint = "Abrir";
        }
        if ("Stella".equals(a.mark) && a.label != null) a.label = "StellaTv";
    }

    /** Color y frase de una app, para dibujar la vista previa del panel. */
    static App look(String pkg, String label) {
        App a = new App();
        a.pkg = pkg;
        a.label = label;
        brand(a);
        return a;
    }

    List<String> pins() {
        String saved = prefs.getString("pins", null);
        return new ArrayList<>(saved == null ? Arrays.asList(DEFAULT_PINS) : Arrays.asList(TextUtils.split(saved, ",")));
    }

    void savePins(List<String> pins) {
        prefs.edit().putString("pins", TextUtils.join(",", pins)).apply();
    }

    /** Las fijadas que siguen instaladas, en su orden. */
    List<App> pinned(List<App> all) {
        Map<String, App> byPkg = new HashMap<>();
        for (App a : all) byPkg.put(a.pkg, a);
        List<App> out = new ArrayList<>();
        for (String p : pins()) {
            App a = byPkg.get(p);
            if (a != null) out.add(a);
        }
        return out;
    }

    void launch(App a) {
        Intent i = pm.getLeanbackLaunchIntentForPackage(a.pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(a.pkg);
        if (i == null) i = new Intent(Intent.ACTION_MAIN).setComponent(a.component);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
    }
}
