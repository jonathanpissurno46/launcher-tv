package com.hogar.telefacil;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

/** Arranca el panel real contra una tele simulada. "ver" lo deja abierto para el navegador. */
public class Panel implements Platform {
    static final Set<String> user = new TreeSet<>(Set.of("com.esaba.downloader", "com.android.app.stella.tv"));
    static KeyPair key; static int adbPort; static boolean rejectHome; static String killed = "", apks = "5000000 /sdcard/Downloader/stella tv.apk\n";

    static String sh(String c) {
        if (c.startsWith("cat /data/local")) return "";
        if (c.startsWith("cat '")) { Prueba.all.add(Catalog.LAUNCHER); return "Success\n"; }
        if (c.startsWith("pm list packages -3")) return "package:" + String.join("\npackage:", user) + "\n";
        if (c.startsWith("pm uninstall")) { String p = c.substring(c.lastIndexOf(' ') + 1); user.remove(p); Prueba.all.remove(p); return "Success"; }
        if (c.startsWith("pm trim") || c.startsWith("input ") || c.startsWith("dumpsys activity")) return "";
        if (c.contains("kill-all")) { killed = c; return ""; }
        if (c.startsWith("find ")) { if (c.contains("rm -f")) apks = ""; return apks; }
        if (c.contains("set-home") && rejectHome) return "Success";
        if (c.startsWith("dumpsys diskstats")) return "App Size: 1\nPackage Names: [\"com.netflix.ninja\",\"com.android.app.stella.tv\"]\nApp Sizes: [99000000,77000000]\nApp Data Sizes: [1000000,196000000]\nCache Sizes: [0,24000000]\n";
        return Prueba.exec(c);
    }

    public Adb connect() throws IOException { return new Adb("127.0.0.1", adbPort, key, () -> { }); }
    public String model() { return "MiTV-MOSR1"; }
    public String version() { return "11"; }
    public String label(String p) { return Map.of("com.mitv.tvhome.atv", "PatchWall", "com.netflix.ninja", "Netflix", "com.android.app.stella.tv", "StellaTv",
            "com.esaba.downloader", "Downloader", "com.google.android.tvlauncher", "Android TV", "com.xiaomi.statistic", "Mi Statistics").getOrDefault(p, p); }
    public byte[] icon(String p) { return null; }
    public byte[] banner(String p) { return null; }
    public long[] space() { return new long[]{430000000L, 1480000000L, 2048000000L, 4300000000L}; }
    public byte[] asset(String n) throws IOException { return Files.readAllBytes(Path.of("app/src/main/assets", n)); }
    public File launcherApk() throws IOException { return File.createTempFile("inicio", ".apk"); }

    static final Map<String, List<String>> opts = new LinkedHashMap<>();
    static final Map<String, String> style = new LinkedHashMap<>();
    static final List<String> photos = new ArrayList<>(List.of("foto_2.jpg", "foto_1.jpg")), pins = new ArrayList<>(List.of("com.netflix.ninja", "com.android.app.stella.tv"));
    static String wp = "foto:foto_2.jpg"; static boolean noLauncher, seen;
    static {
        for (String l : new String[]{"posicion abajo centro", "formato ancha cuadrada circulo", "letra normal condensada clasica informal", "texto normal grande",
                "tamano normal pequeno grande", "esquinas redondas suaves maximas", "color ffffff 7dd3fc 86efac fcd34d f9a8d4 fdba74", "oscuro 0 25 50",
                "nombres foco siempre", "saludo si no", "titulo si no", "tiempo si no", "lugar si no", "fecha si no", "hora normal grande no", "reloj 24 12", "fondos si no", "tdt si no", "hdmi1 si no", "hdmi2 si no", "hdmi3 si no", "hdmi4 si no", "usb si no", "ajustes si no", "limpieza no 15 30 60 diaria siempre"}) {
            List<String> v = List.of(l.split(" ")); opts.put(v.get(0), v.subList(1, v.size())); style.put(v.get(0), v.get(1)); }
    }
    static List<Object> named(Collection<String> l) { List<Object> r = new ArrayList<>(); for (String p : l) r.add(Json.map("p", p, "nombre", new Panel().label(p))); return r; }
    public String launcher(String m, String a) throws IOException {
        if (noLauncher) return null;
        if (m.equals("estilo")) { String[] kv = a.split("="); if (!opts.getOrDefault(kv[0], List.of()).contains(kv[1])) throw new Device.Denied("Estilo no válido"); style.put(kv[0], kv[1]); }
        if (m.equals("orden")) { pins.clear(); pins.addAll(List.of(a.split(","))); }
        if (m.equals("fondo")) wp = a;
        if (m.equals("borrar")) photos.remove(a);
        if (!m.equals("estado")) return "{}";
        List<String> rest = new ArrayList<>(List.of("com.esaba.downloader", "com.netflix.ninja", "com.android.app.stella.tv")); rest.removeAll(pins);
        return Json.of(Json.map("estilo", style, "opciones", opts, "fondo", wp, "fotos", photos, "puestas", named(pins), "resto", named(rest), "ancho", 1280, "alto", 720, "maximo", 40, "botones", List.of("tdt", "hdmi1", "hdmi2", "usb", "ajustes"), "grados", "12°", "cielo", "Nublado", "lugar", "Pueblo"));
    }
    public void launcherPhoto(byte[] b) { photos.add(0, "foto_" + (photos.size() + 1) + ".jpg"); wp = "foto:" + photos.get(0); }
    public byte[] launcherThumb(String n) { return null; }
    public void keepAlive() { seen = true; }

    static int port; static String body;
    static int http(String method, String path, String code) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(method);
        if (code != null) c.setRequestProperty("X-Codigo", code);
        int r = c.getResponseCode();
        InputStream i = r < 400 ? c.getInputStream() : c.getErrorStream();
        body = i == null ? "" : new String(i.readAllBytes(), "UTF-8");
        return r;
    }
    static int send(String code, byte[] b) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/api/subir").openConnection();
        c.setRequestMethod("POST"); c.setDoOutput(true); c.setRequestProperty("X-Codigo", code); c.getOutputStream().write(b);
        return c.getResponseCode();
    }
    static void want(int code, String method, String path) throws IOException {
        int r = http(method, path, "secreto");
        Prueba.check(r == code, method + " " + path + " -> " + r + " " + body);
    }

    public static void main(String[] a) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { e.printStackTrace(); System.exit(1); }); // no dejar el servidor colgado
        Prueba.all.clear(); Prueba.off.clear(); Prueba.set.clear();
        Prueba.all.addAll(Set.of("android", "com.google.android.gms", "com.google.android.tvlauncher", "com.google.android.backdrop",
                "com.mitv.tvhome.atv", "com.xiaomi.floatingframe", "com.xiaomi.statistic", "com.google.android.feedback", "com.netflix.ninja", "com.mitv.dream"));
        Prueba.all.addAll(user);
        Prueba.set.put("secure screensaver_components", "com.mitv.dream/.D");
        Prueba.home = a.length > 0 ? "com.hogar.inicio/.MainActivity" : "com.google.android.tvlauncher/.MainActivity";
        File dir = Files.createTempDirectory("tf").toFile();
        key = Adb.loadKey(new File(dir, "k"));
        ServerSocket ss = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        adbPort = ss.getLocalPort();
        Thread t = new Thread(() -> { while (true) try { Prueba.device(ss, (RSAPublicKey) key.getPublic(), true); } catch (Throwable e) { e.printStackTrace(); return; } });
        t.setDaemon(true); t.start();
        Panel os = new Panel();
        Device d = new Device(os, new File(dir, "copia"));
        d.open();
        PanelServer s = new PanelServer(d, os, "secreto", a.length > 0 ? 8799 : 0);
        port = s.port();
        if (a.length > 0) { System.out.println("abierto"); Thread.sleep(Long.MAX_VALUE); }

        Prueba.check(http("GET", "/api/estado", null) == 403 && http("GET", "/api/estado", "mal") == 403, "sin codigo");
        Prueba.check(http("POST", "/api/limpiar?c=secreto", null) == 403, "accion exige cabecera");
        Prueba.check(http("GET", "/", null) == 403 && http("GET", "/?c=secreto", null) == 200, "pagina");
        Prueba.check(http("GET", "/app.png?c=secreto", null) == 200 && http("GET", "/app.png", null) == 403, "icono");
        want(409, "GET", "/api/limpiar"); Prueba.check(Prueba.off.isEmpty(), "GET no cambia nada");
        want(200, "GET", "/api/estado"); Prueba.check(body.contains("\"cambios\":[]"), body);
        for (String p : new String[]{"com.google.android.gms", "android", "com.google.android.tvlauncher", "com.mitv.dream", "noexiste", "a%3Breboot"})
            { int r = http("POST", "/api/quitar?p=" + p, "secreto"); Prueba.check(r >= 400, "protegida " + p); }
        Prueba.check(Prueba.off.isEmpty(), "protegidas intactas");
        want(409, "POST", "/api/desinstalar?p=com.netflix.ninja");
        want(200, "POST", "/api/limpiar"); Prueba.check(body.contains("4") && Prueba.off.size() == 4, body);
        want(200, "POST", "/api/quitar?p=com.netflix.ninja"); want(200, "POST", "/api/poner?p=com.netflix.ninja");
        want(200, "POST", "/api/rapida"); want(200, "POST", "/api/caches");
        rejectHome = true; want(409, "POST", "/api/launcher");
        Prueba.check(!Prueba.off.contains("com.google.android.tvlauncher"), "si falla sigue el inicio antiguo");
        rejectHome = false; want(200, "POST", "/api/launcher");
        Prueba.check(Prueba.home.startsWith("com.hogar.inicio") && Prueba.off.contains("com.google.android.tvlauncher"), "launcher");
        want(409, "POST", "/api/quitar?p=com.hogar.inicio");
        want(200, "POST", "/api/inicio-original"); want(200, "POST", "/api/launcher");
        want(200, "GET", "/api/apps"); Prueba.check(body.contains("\"bytes\":297000000"), "tamaños");
        want(200, "POST", "/api/restaurar"); Prueba.check(body.equals("{\"pendiente\":[]}"), body);
        Prueba.check(Prueba.off.isEmpty() && Prueba.home.startsWith("com.google.android.tvlauncher") && Prueba.set.size() == 1
                && Prueba.all.contains("com.hogar.inicio"), "restaurada");
        want(200, "POST", "/api/desinstalar?p=com.esaba.downloader");
        want(200, "GET", "/api/estado"); Prueba.check(body.contains("\"faltan\":[\"com.esaba.downloader\"]"), body);
        want(200, "POST", "/api/todo"); Prueba.check(body.contains("\"ram\":0") && killed.contains("force-stop com.netflix.ninja;") && !killed.contains("gms") && !killed.contains("com.mitv.dream"), killed);
        want(200, "GET", "/api/sobrantes"); Prueba.check(body.contains("stella tv.apk"), body);
        want(200, "POST", "/api/sobrantes"); want(200, "GET", "/api/sobrantes"); Prueba.check(body.equals("[]"), body);
        want(200, "POST", "/api/estilo?p=formato%3Dcirculo"); Prueba.check(style.get("formato").equals("circulo"), "estilo");
        want(409, "POST", "/api/estilo?p=formato%3Dotro");
        want(200, "POST", "/api/ver-directo"); Prueba.check(body.equals("{\"vista\":false}") && !seen, "no interrumpe");
        want(200, "POST", "/api/ver"); Prueba.check(seen, "sigue vivo");
        want(200, "GET", "/api/inicio"); Prueba.check(body.contains("\"formato\":\"circulo\""), body);
        Prueba.check(send("secreto", new byte[]{(byte) 255, (byte) 0xD8, 1}) == 200 && photos.size() == 3, "foto");
        Prueba.check(send("secreto", new byte[]{1, 2, 3}) == 409 && send("mal", new byte[]{1}) == 403, "foto no valida");
        want(200, "POST", "/api/restaurar"); rejectHome = true; want(200, "POST", "/api/optimizar?p=inicio");
        Prueba.check(body.contains("\"fallos\":[\"No se pudo cambiar la pantalla de inicio: La tele no acept") && Prueba.off.size() == 4, "un fallo no frena el resto " + body);
        rejectHome = false; want(200, "POST", "/api/restaurar"); Prueba.check(Prueba.off.isEmpty(), "limpia");
        want(200, "POST", "/api/optimizar"); Prueba.check(!Prueba.home.startsWith("com.hogar") && Prueba.off.size() == 4, "sin cambiar inicio " + body);
        want(200, "POST", "/api/optimizar?p=inicio"); Prueba.check(body.contains("\"fallos\":[]") && Prueba.home.startsWith("com.hogar.inicio")
                && style.get("limpieza").equals("60") && !Prueba.off.contains("com.netflix.ninja") && !Prueba.off.contains("com.mitv.dream"), "optimizada " + body);
        want(200, "POST", "/api/restaurar"); Prueba.check(Prueba.off.isEmpty() && Prueba.home.startsWith("com.google.android.tvlauncher"), "y vuelta " + body);
        // Otra marca: su pantalla propia se apaga y vuelve
        Prueba.all.add("com.marca.home"); Prueba.home = "com.marca.home/.H"; new File(dir, "copia").delete();
        rejectHome = true; want(409, "POST", "/api/launcher"); Prueba.check(Prueba.off.isEmpty() && body.contains("com.marca.home"), "otra marca intacta " + body);
        rejectHome = false; want(200, "POST", "/api/launcher"); Prueba.check(Prueba.off.contains("com.marca.home"), "otra marca");
        want(200, "POST", "/api/restaurar"); Prueba.check(Prueba.off.isEmpty() && Prueba.home.equals("com.marca.home/.H"), "otra marca vuelve " + body);
        // Google TV, con el componente que reactiva su pantalla
        Prueba.all.addAll(Set.of(Catalog.GOOGLE_TV, Catalog.GUARD)); Prueba.home = Catalog.GOOGLE_TV + "/.Home"; new File(dir, "copia").delete();
        want(200, "POST", "/api/optimizar?p=inicio"); Prueba.check(body.contains("\"fallos\":[]") && Prueba.off.containsAll(Set.of(Catalog.GOOGLE_TV, Catalog.GUARD)), "google tv " + body);
        want(200, "POST", "/api/inicio-original"); Prueba.check(!Prueba.off.contains(Catalog.GUARD) && !Prueba.off.contains(Catalog.GOOGLE_TV), "google tv original");
        want(200, "POST", "/api/launcher"); want(200, "POST", "/api/restaurar"); Prueba.check(Prueba.off.isEmpty() && body.equals("{\"pendiente\":[]}"), "google tv restaurada " + body);
        noLauncher = true; want(200, "GET", "/api/inicio"); Prueba.check(body.equals("{\"falta\":true}"), body); want(409, "POST", "/api/fondo?p=liso");
        s.stop(); System.out.println("PANEL OK");
    }
}
