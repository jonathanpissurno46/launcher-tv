package com.hogar.telefacil;

import java.io.*;
import java.util.*;

/**
 * Estado de la tele antes de cambiar nada. La copia original se guarda una sola vez y nunca
 * se sobrescribe. Restaurar solo corrige diferencias: no borra apps, cuentas ni datos.
 */
final class Backup {
    static final String[] SETTINGS = {
        "global window_animation_scale", "global transition_animation_scale",
        "global animator_duration_scale", "secure screensaver_components",
        "secure screensaver_enabled", "secure default_input_method"};
    private static final String HOME =
        "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME";

    private static final String SEP = "@@@";

    /** Todo en una sola orden: en una tele lenta se nota mucho. "-u" incluye las apps que Android oculta. */
    static Properties capture(Shell sh) throws IOException {
        StringBuilder cmd = new StringBuilder("pm list packages -u --user 0; echo " + SEP
                + "; pm list packages -d -u --user 0; echo " + SEP + "; " + HOME);
        for (String s : SETTINGS) cmd.append("; echo " + SEP + "; settings get ").append(s);
        String[] out = sh.run(cmd.toString()).split(SEP, -1);
        if (out.length != 3 + SETTINGS.length) throw new IOException("No se pudo leer el estado de la tele");
        Properties p = new Properties();
        Set<String> all = parse(out[0]);
        if (!all.contains("android")) throw new IOException("No se pudo leer la lista de apps");
        p.setProperty("instaladas", String.join(",", all));
        p.setProperty("desactivadas", String.join(",", parse(out[1])));
        String[] home = out[2].trim().split("\n");
        p.setProperty("inicio", home[home.length - 1].trim());
        for (int i = 0; i < SETTINGS.length; i++) p.setProperty(SETTINGS[i], out[3 + i].trim());
        return p;
    }

    static Properties original(Shell sh, File f) throws IOException {
        if (f.exists()) return load(f);
        Properties p = capture(sh);
        save(p, f);
        return p;
    }

    static void save(Properties p, File f) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) { p.store(o, null); o.getFD().sync(); }
        if (!tmp.renameTo(f)) throw new IOException("No se pudo guardar la copia");
    }

    static Properties load(File f) throws IOException {
        Properties p = new Properties();
        try (FileInputStream i = new FileInputStream(f)) { p.load(i); }
        if (p.getProperty("instaladas", "").isEmpty()) throw new IOException("La copia está dañada");
        return p;
    }

    /** Devuelve lo que no quedó igual que en la copia; vacío si todo coincide. */
    static List<String> restore(Shell sh, Properties want) throws IOException {
        Properties now = capture(sh);
        Set<String> installed = set(now, "instaladas"), off = set(now, "desactivadas"),
                wantOff = set(want, "desactivadas"), before = set(want, "instaladas");
        for (String p : off)
            if (before.contains(p) && !wantOff.contains(p)) sh.run("pm enable --user 0 " + safe(p));
        for (String s : SETTINGS) {
            String v = want.getProperty(s, "null");
            if (v.equals(now.getProperty(s))) continue;
            put(sh, s, v);
        }
        String home = want.getProperty("inicio", "");
        if (home.contains("/") && !home.equals(now.getProperty("inicio")))
            sh.run("cmd package set-home-activity --user 0 " + quote(home));
        for (String p : wantOff)
            if (installed.contains(p) && !off.contains(p)) sh.run("pm disable-user --user 0 " + safe(p));
        return differences(want, capture(sh));
    }

    static List<String> differences(Properties want, Properties now) {
        List<String> d = new ArrayList<>();
        Set<String> installed = set(now, "instaladas"), off = set(now, "desactivadas"),
                wantOff = set(want, "desactivadas");
        for (String p : set(want, "instaladas")) {
            if (!installed.contains(p)) d.add("falta la app " + p);
            else if (off.contains(p) != wantOff.contains(p)) d.add("estado de " + p);
        }
        for (String s : SETTINGS)
            if (!want.getProperty(s, "null").equals(now.getProperty(s))) d.add("ajuste " + s);
        if (!want.getProperty("inicio", "").equals(now.getProperty("inicio"))) d.add("pantalla de inicio");
        return d;
    }

    static Set<String> set(Properties p, String k) {
        Set<String> r = new TreeSet<>(Arrays.asList(p.getProperty(k, "").split(",")));
        r.remove("");
        return r;
    }

    static void put(Shell sh, String key, String v) throws IOException {
        sh.run(v.equals("null") ? "settings delete " + key : "settings put " + key + " " + quote(v));
    }

    static Set<String> packages(Shell sh, String flag) throws IOException {
        return parse(sh.run("pm list packages " + flag + "-u --user 0"));
    }

    private static Set<String> parse(String out) {
        Set<String> r = new TreeSet<>();
        for (String l : out.split("\n")) if (l.startsWith("package:")) r.add(l.substring(8).trim());
        return r;
    }

    static String safe(String pkg) throws IOException {
        if (!pkg.matches("[A-Za-z0-9_.]+")) throw new IOException("Nombre de app no válido");
        return pkg;
    }

    static String quote(String v) { return "'" + v.replace("'", "'\\''") + "'"; }
}
