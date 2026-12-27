package com.hogar.telefacil;

import java.io.*;
import java.util.*;
import java.util.regex.*;

/** Acciones sobre la tele. Antes de cualquier cambio existe siempre una copia original. */
final class Device implements Shell {
    /** Copia hecha antes desde un ordenador. En esa carpeta solo puede escribir la depuración. */
    static final String IMPORT = "/data/local/tmp/telefacil-original.properties";
    private final Platform os;
    private final File backup;
    private Adb adb;

    static final class Denied extends IOException { Denied(String m) { super(m); } }

    Device(Platform os, File backup) { this.os = os; this.backup = backup; }

    synchronized void open() throws IOException {
        if (adb == null) adb = os.connect();
        importOriginal();
        Backup.original(this, backup);
    }

    synchronized void close() {
        if (adb != null) try { adb.close(); } catch (IOException ignored) { }
        adb = null;
    }

    /** Si la conexión se cortó se reconecta una vez; todas las órdenes que usamos se pueden repetir. */
    @Override public synchronized String run(String cmd) throws IOException {
        if (adb == null) adb = os.connect();
        try { return adb.run(cmd); }
        catch (IOException e) {
            close();
            adb = os.connect();
            return adb.run(cmd);
        }
    }

    private void importOriginal() throws IOException {
        String text = run("cat " + IMPORT + " 2>/dev/null");
        if (text.isEmpty()) return;
        Properties p = new Properties();
        p.load(new StringReader(text));
        if (!os.model().equals(p.getProperty("modelo"))) return;
        Backup.save(p, backup);
        run("rm " + IMPORT);
    }

    // ------------------------------------------------------------------ lectura

    synchronized Map<String, Object> state() throws IOException {
        Properties now = Backup.capture(this), orig = Backup.original(this, backup);
        long[] s = os.space();
        List<Object> pending = new ArrayList<>();
        Set<String> off = Backup.set(now, "desactivadas");
        Set<String> locked = active(now).keySet();
        for (String p : Catalog.REMOVE.keySet())
            if (Backup.set(now, "instaladas").contains(p) && !off.contains(p) && !locked.contains(p))
                pending.add(Json.map("p", p, "nombre", os.label(p)));
        List<Object> changes = new ArrayList<>(), missing = new ArrayList<>();
        Set<String> origOff = Backup.set(orig, "desactivadas"), installed = Backup.set(now, "instaladas");
        for (String p : Backup.set(orig, "instaladas")) {
            if (!installed.contains(p)) missing.add(p);
            else if (off.contains(p) != origOff.contains(p))
                changes.add(Json.map("tipo", "app", "p", p, "nombre", os.label(p), "quitada", off.contains(p)));
        }
        if (!orig.getProperty("inicio", "").equals(now.getProperty("inicio")))
            changes.add(Json.map("tipo", "inicio", "nombre", "Pantalla de inicio"));
        boolean anim = false;
        for (String k : Backup.SETTINGS)
            if (!orig.getProperty(k, "null").equals(now.getProperty(k))) {
                if (k.contains("animat")) { if (anim) continue; anim = true; }
                changes.add(Json.map("tipo", "ajuste", "nombre",
                        k.contains("animat") ? "Velocidad de las animaciones"
                        : k.contains("saver") ? "Salvapantallas" : "Teclado"));
            }
        String home = now.getProperty("inicio");
        return Json.map("modelo", os.model(), "android", os.version(),
                "ramLibre", s[0], "ramTotal", s[1], "discoLibre", s[2], "discoTotal", s[3],
                "recomendadas", pending, "cambios", changes, "faltan", missing,
                "rapida", "0.5".equals(now.getProperty("global window_animation_scale")),
                "launcher", home.startsWith(Catalog.LAUNCHER + "/"),
                "inicio", os.label(home.split("/")[0]));
    }

    synchronized List<Object> apps() throws IOException {
        Properties now = Backup.capture(this);
        Set<String> off = Backup.set(now, "desactivadas"), user = userApps();
        Map<String, String> active = active(now);
        Map<String, Long> sizes = sizes(run("dumpsys diskstats"));
        List<Object> r = new ArrayList<>();
        for (String p : Backup.set(now, "instaladas")) {
            if (p.contains("auto_generated_rro") || p.equals(Catalog.SELF)) continue;
            String why = active.get(p), group = "bloqueada";
            if (why == null && Catalog.REMOVE.containsKey(p)) { group = "quitar"; why = Catalog.REMOVE.get(p); }
            else if (why == null && Catalog.OPTIONAL.containsKey(p)) { group = "opcional"; why = Catalog.OPTIONAL.get(p); }
            else if (why == null && user.contains(p)) { group = "opcional"; why = "Instalada por ti"; }
            else if (why == null) why = "Parte del sistema";
            r.add(Json.map("p", p, "nombre", os.label(p), "grupo", group, "nota", why,
                    "activa", !off.contains(p), "bytes", sizes.getOrDefault(p, 0L),
                    "desinstalable", user.contains(p) && group.equals("opcional")));
        }
        return r;
    }

    private Set<String> userApps() throws IOException {
        Set<String> r = new HashSet<>();
        for (String l : run("pm list packages -3 --user 0").split("\n"))
            if (l.startsWith("package:")) r.add(l.substring(8).trim());
        return r;
    }

    /** Apps en uso ahora mismo: quitarlas dejaría la tele a medias. */
    private Map<String, String> active(Properties now) {
        Map<String, String> m = new HashMap<>();
        m.put(now.getProperty("inicio", "").split("/")[0], "Es tu pantalla de inicio");
        m.put(now.getProperty("secure screensaver_components", "").split("/")[0], "Es tu salvapantallas");
        m.put(now.getProperty("secure default_input_method", "").split("/")[0], "Es tu teclado");
        m.put(Catalog.SELF, "Es esta app");
        return m;
    }

    static Map<String, Long> sizes(String dump) {
        Map<String, Long> r = new HashMap<>();
        String[] names = array(dump, "Package Names").replace("\"", "").split(",");
        for (String k : new String[]{"App Sizes", "App Data Sizes", "Cache Sizes"}) {
            String[] v = array(dump, k).split(",");
            if (v.length != names.length) continue;
            for (int i = 0; i < v.length; i++)
                try { r.merge(names[i], Long.parseLong(v[i].trim()), Long::sum); }
                catch (NumberFormatException ignored) { }
        }
        return r;
    }

    private static String array(String dump, String key) {
        Matcher m = Pattern.compile("(?m)^" + key + ": \\[(.*?)\\]").matcher(dump);
        return m.find() ? m.group(1) : "";
    }

    // ------------------------------------------------------------------ cambios

    synchronized void disable(String p) throws IOException {
        Properties now = Backup.capture(this);
        checkAllowed(p, now);
        turnOff(p);
    }

    synchronized int disableRecommended() throws IOException {
        Properties now = Backup.capture(this);
        Backup.original(this, backup);
        Set<String> active = active(now).keySet();
        int n = 0;
        for (String p : Catalog.REMOVE.keySet())
            if (Backup.set(now, "instaladas").contains(p) && !active.contains(p)
                    && !Backup.set(now, "desactivadas").contains(p))
                try { turnOff(p); n++; } catch (Denied ignored) { } // esa se queda; las demás siguen
        return n;
    }

    interface Progress { void step(String text); }

    /** Todo de una vez, para quien no quiera decidir. Si un paso falla, los demás siguen. */
    synchronized Map<String, Object> optimize(boolean home, Progress on) throws IOException {
        Backup.original(this, backup);
        long before = os.space()[0];
        List<Object> done = new ArrayList<>(), failed = new ArrayList<>();
        // Primero la pantalla: así la anterior deja de estar en uso y se puede quitar si es publicidad.
        if (home) try {
            on.step("Poniendo la pantalla sin anuncios…");
            installLauncher();
            done.add("Pantalla de inicio sin anuncios");
        } catch (IOException e) { failed.add("No se pudo cambiar la pantalla de inicio" + (e instanceof Denied ? ": " + e.getMessage() : "")); }
        try {
            on.step("Quitando publicidad y seguimiento…");
            int n = disableRecommended();
            done.add(n == 0 ? "No quedaba publicidad por quitar" : n == 1 ? "1 app de publicidad o seguimiento apagada"
                    : n + " apps de publicidad o seguimiento apagadas");
        } catch (IOException e) { failed.add("No se pudo quitar la publicidad"); }
        try {
            on.step("Acelerando la tele…");
            animations(true);
            done.add("Animaciones más rápidas");
        } catch (IOException e) { failed.add("No se pudieron acelerar las animaciones"); }
        try {
            String s = os.launcher("estado", "");
            if (s != null) {
                if (s.contains("\"limpieza\":\"no\"")) os.launcher("estilo", "limpieza=60");
                done.add("Limpieza de memoria automática");
            }
        } catch (IOException e) { failed.add("No se pudo programar la limpieza automática"); }
        try {
            on.step("Limpiando memoria y cachés…");
            cleanAll();
            done.add("Memoria y cachés limpias");
        } catch (IOException e) { failed.add("No se pudo limpiar la memoria"); }
        return Json.map("hecho", done, "fallos", failed, "antes", before, "ahora", os.space()[0]);
    }

    private void turnOff(String p) throws IOException {
        Backup.original(this, backup);
        run("pm disable-user --user 0 " + Backup.safe(p));
        if (!Backup.packages(this, "-d ").contains(p)) throw new Denied("La tele no permite quitar esta app");
    }

    synchronized void enable(String p) throws IOException {
        run("pm enable --user 0 " + Backup.safe(p));
        if (Backup.packages(this, "-d ").contains(p)) throw new Denied("No se pudo recuperar la app");
    }

    synchronized void uninstall(String p) throws IOException {
        Properties now = Backup.capture(this);
        checkAllowed(p, now);
        if (!userApps().contains(p)) throw new Denied("Las apps de fábrica solo se desactivan");
        String r = run("pm uninstall --user 0 " + Backup.safe(p));
        if (!r.contains("Success")) throw new Denied("No se pudo desinstalar");
    }

    private void checkAllowed(String p, Properties now) throws IOException {
        Backup.safe(p);
        if (!Backup.set(now, "instaladas").contains(p)) throw new Denied("Esa app no está instalada");
        if (active(now).containsKey(p) || !(Catalog.REMOVE.containsKey(p) || Catalog.OPTIONAL.containsKey(p)
                || userApps().contains(p))) throw new Denied("Esta app está protegida");
    }

    /** Cierra las apps que no se están usando. Devuelve los bytes de memoria recuperados. */
    synchronized long freeMemory() throws IOException {
        Properties now = Backup.capture(this);
        String front = run("dumpsys activity activities | grep -iE 'resumedActivity'");
        Set<String> keep = active(now).keySet(), user = userApps();
        long before = os.space()[0];
        StringBuilder cmd = new StringBuilder();
        for (String p : Backup.set(now, "instaladas"))
            if ((user.contains(p) || Catalog.OPTIONAL.containsKey(p)) && !keep.contains(p)
                    && !p.equals(Catalog.LAUNCHER) && !front.contains(p + "/"))
                cmd.append("am force-stop ").append(Backup.safe(p)).append("; ");
        run(cmd + "am kill-all; sleep 1");
        return Math.max(0, os.space()[0] - before);
    }

    /** Memoria y cachés de una vez. */
    synchronized Map<String, Object> cleanAll() throws IOException {
        long disk = os.space()[2], ram = freeMemory();
        trimCaches();
        return Json.map("ram", ram, "disco", Math.max(0, os.space()[2] - disk));
    }

    private static final String JUNK = "find /sdcard/Download /sdcard/Downloader -type f -iname '*.apk' ";

    /** Instaladores descargados: una vez instalada la app ya no sirven. */
    synchronized List<Object> junk() throws IOException {
        List<Object> r = new ArrayList<>();
        for (String l : run(JUNK + "-exec stat -c '%s %n' {} + 2>/dev/null").split("\n")) {
            String[] v = l.split(" ", 2);
            if (v.length == 2 && v[0].matches("\\d+"))
                r.add(Json.map("nombre", v[1].substring(v[1].lastIndexOf('/') + 1), "bytes", Long.parseLong(v[0])));
        }
        return r;
    }

    synchronized void deleteJunk() throws IOException {
        run(JUNK + "-exec rm -f {} + 2>/dev/null");
        if (!junk().isEmpty()) throw new Denied("No se pudieron borrar todos");
    }

    /** Pasa del QR a la pantalla de inicio. Si en la tele se está viendo otra cosa, no la interrumpe. */
    synchronized boolean showHomeIfIdle() throws IOException {
        if (!run("dumpsys activity activities | grep -iE 'resumedActivity'").contains(Catalog.SELF + "/")) return false;
        showHome();
        return true;
    }

    /** Muestra la pantalla de inicio en la tele sin cortar el panel. */
    synchronized void showHome() throws IOException {
        os.keepAlive();
        run("input keyevent KEYCODE_HOME");
    }

    synchronized void trimCaches() throws IOException { run("pm trim-caches 999G"); }

    synchronized void animations(boolean fast) throws IOException {
        Properties orig = Backup.original(this, backup);
        for (String k : Backup.SETTINGS)
            if (k.contains("animat")) Backup.put(this, k, fast ? "0.5" : orig.getProperty(k, "null"));
    }

    synchronized void installLauncher() throws IOException {
        Properties now = Backup.capture(this);
        Backup.original(this, backup);
        File apk = os.launcherApk();
        try {
            String r = run("cat " + Backup.quote(apk.getPath()) + " | pm install -r -S " + apk.length());
            if (!r.contains("Success")) throw new Denied("No se pudo instalar: " + r);
        } finally { apk.delete(); }
        String ours = Catalog.LAUNCHER + "/.MainActivity";
        run("cmd package set-home-activity --user 0 " + ours);
        List<String> turnedOff = new ArrayList<>();
        Set<String> old = new LinkedHashSet<>();
        if (Backup.set(now, "instaladas").contains(Catalog.GOOGLE_TV)) old.add(Catalog.GUARD); // antes que la pantalla que vigila
        old.addAll(Catalog.OLD_HOMES);
        String current = now.getProperty("inicio", "").split("/")[0]; // la de otras marcas u operadores
        if (!Arrays.asList("", "android", "com.android.settings", "com.android.tv.settings", Catalog.LAUNCHER).contains(current)) old.add(current);
        String winner;
        try {
            for (String p : old)
                if (Backup.set(now, "instaladas").contains(p) && !Backup.set(now, "desactivadas").contains(p)) {
                    turnedOff.add(p);
                    run("pm disable-user --user 0 " + Backup.safe(p));
                }
            winner = "";
            for (int i = 0; i < 3 && !ours.equals(winner); i++) { // algunas teles tardan en aplicarlo
                if (i > 0) try { Thread.sleep(700); } catch (InterruptedException e) { break; }
                run("cmd package set-home-activity --user 0 " + ours);
                winner = Backup.capture(this).getProperty("inicio", "");
            }
        } catch (IOException e) { undo(turnedOff); throw e; }
        if (!ours.equals(winner)) {
            undo(turnedOff);
            throw new Denied("La tele no aceptó la pantalla nueva. Sigue la que tenías. (" + winner.split("/")[0] + ")");
        }
    }

    private void undo(List<String> off) throws IOException {
        for (String p : off) run("pm enable --user 0 " + Backup.safe(p));
    }

    /** Vuelve a la pantalla de inicio original sin tocar nada más. */
    synchronized void originalHome() throws IOException {
        Properties orig = Backup.original(this, backup);
        String home = orig.getProperty("inicio", "");
        String pkg = home.split("/")[0];
        if (!Backup.packages(this, "").contains(pkg)) throw new Denied("La pantalla original ya no está instalada");
        run("pm enable --user 0 " + Backup.safe(pkg));
        if (Backup.set(orig, "instaladas").contains(Catalog.GUARD) && !Backup.set(orig, "desactivadas").contains(Catalog.GUARD))
            run("pm enable --user 0 " + Catalog.GUARD);
        run("cmd package set-home-activity --user 0 " + Backup.quote(home));
        if (!home.equals(Backup.capture(this).getProperty("inicio"))) throw new Denied("No se pudo cambiar");
    }

    synchronized List<String> restoreAll() throws IOException {
        return Backup.restore(this, Backup.original(this, backup));
    }

    /** Corta también nuestra conexión, así que la respuesta se pierde a propósito. */
    synchronized void closeDebugging() throws IOException {
        run("(sleep 2; settings put global development_settings_enabled 0; settings put global adb_enabled 0) >/dev/null 2>&1 &");
    }
}
