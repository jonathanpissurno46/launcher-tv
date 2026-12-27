package com.hogar.telefacil;

import java.util.*;

/** Qué se puede quitar. Todo lo que no esté aquí ni lo haya instalado el usuario queda bloqueado. */
final class Catalog {
    static final Map<String, String> REMOVE = new LinkedHashMap<>(), OPTIONAL = new LinkedHashMap<>();
    static final List<String> OLD_HOMES = Arrays.asList(
            "com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx",
            "com.google.android.leanbacklauncher");
    /** En Google TV vuelve a encender la pantalla de Google si la ve apagada. */
    static final String GUARD = "com.google.android.tungsten.setupwraith", GOOGLE_TV = "com.google.android.apps.tv.launcherx";
    static final String LAUNCHER = "com.hogar.inicio", SELF = "com.hogar.telefacil";

    static {
        REMOVE.put("com.mitv.tvhome.atv", "PatchWall: anuncios y sugerencias de Xiaomi");
        REMOVE.put("com.mitv.tvhome.michannel", "Canal de sugerencias de Xiaomi");
        REMOVE.put("com.mitv.tvhome.mitvplus", "Canales promocionados de Xiaomi");
        REMOVE.put("com.google.android.tvrecommendations", "Recomendaciones de Google");
        REMOVE.put("com.google.android.leanbacklauncher.recommendations", "Recomendaciones de Google");
        REMOVE.put("com.xm.webcontent", "Contenido web promocional");
        REMOVE.put("com.miui.tv.analytics", "Envía datos de uso a Xiaomi");
        REMOVE.put("com.xiaomi.statistic", "Envía estadísticas a Xiaomi");
        REMOVE.put("com.google.android.feedback", "Envío de comentarios a Google");
        REMOVE.put("com.xiaomi.floatingframe", "Modo exposición de tienda");
        REMOVE.put("fusion.android.tv.demo", "Vídeos de demostración de tienda");
        REMOVE.put("com.google.android.music", "Google Play Música: el servicio ya cerró");
        OPTIONAL.put("com.mitv.dream", "Salvapantallas de Xiaomi");
        OPTIONAL.put("com.google.android.videos", "Google TV / Play Películas");
        OPTIONAL.put("com.google.android.play.games", "Juegos de Google");
        OPTIONAL.put("com.google.android.youtube.tv", "Vídeos");
        OPTIONAL.put("com.google.android.youtube.tvmusic", "Música");
        OPTIONAL.put("com.netflix.ninja", "Series y películas");
        OPTIONAL.put("com.amazon.amazonvideo.livingroom", "Series y películas");
        OPTIONAL.put("com.mitv.gallery", "Fotos en la tele");
        OPTIONAL.put("com.xiaomi.mimusic2", "Reproductor de música de Xiaomi");
        OPTIONAL.put("com.mitv.videoplayer", "Reproductor de vídeo, lo usa el USB");
        OPTIONAL.put("com.xiaomi.mitv.mediaexplorer", "Explorador de archivos USB");
        OPTIONAL.put("com.xiaomi.mitv.smartshare", "Duplicar la pantalla del móvil");
    }

    private Catalog() { }
}
