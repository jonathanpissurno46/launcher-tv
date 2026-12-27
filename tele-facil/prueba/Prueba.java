package com.hogar.telefacil;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.util.*;

public class Prueba {
    static final TreeSet<String> all = new TreeSet<>(List.of("android", "com.a", "com.b", "com.google.android.feedback"));
    static final TreeSet<String> off = new TreeSet<>(List.of("com.b"));
    static final Map<String, String> set = new HashMap<>(Map.of("global window_animation_scale", "0.5"));
    static String home = "com.viejo/.Home";

    static String exec(String c) {
        StringBuilder sb = new StringBuilder();
        for (String one : c.split("; ")) sb.append(one.startsWith("echo ") ? one.substring(5) + "\n" : exec1(one));
        return sb.toString();
    }
    static String exec1(String c) {
        String last = c.substring(c.lastIndexOf(' ') + 1).replace("'", "");
        if (c.startsWith("pm list")) { StringBuilder s = new StringBuilder();
            for (String p : c.contains("-d") ? off : all) if (c.contains("-u") || !p.equals("com.xiaomi.floatingframe")) s.append("package:").append(p).append("\r\n"); return s.toString(); }
        if (c.startsWith("pm enable")) off.remove(last);
        else if (c.startsWith("pm disable")) off.add(last);
        else if (c.startsWith("settings get ")) return set.getOrDefault(c.substring(13), "null") + "\n";
        else if (c.startsWith("settings delete ")) set.remove(c.substring(16));
        else if (c.startsWith("settings put ")) set.put(c.substring(13, c.lastIndexOf(' ')), last);
        else if (c.contains("resolve-activity") && all.contains(Catalog.GOOGLE_TV)) { // Google TV: el guardián la reactiva
            if (!off.contains(Catalog.GUARD)) off.remove(Catalog.GOOGLE_TV);
            return "priority=0\n" + (off.contains(Catalog.GOOGLE_TV) ? home : Catalog.GOOGLE_TV + "/.Home") + "\n"; }
        else if (c.contains("resolve-activity")) return "priority=0\n" + home + "\n";
        else if (c.contains("set-home")) home = last;
        else throw new IllegalStateException(c);
        return "";
    }

    static void device(ServerSocket ss, RSAPublicKey pub, boolean known) throws Exception {
        try (Socket s = ss.accept()) {
            DataInputStream in = new DataInputStream(s.getInputStream()); OutputStream out = s.getOutputStream();
            check(Adb.read(in).cmd == Adb.CNXN, "saludo");
            byte[] token = new byte[20]; new SecureRandom().nextBytes(token);
            Adb.send(out, Adb.AUTH, 1, 0, token);
            Adb.Msg m = Adb.read(in);
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(javax.crypto.Cipher.DECRYPT_MODE, pub);
            byte[] d = c.doFinal(m.data);
            check(m.a0 == 2 && d.length == 35 && Arrays.equals(Arrays.copyOfRange(d, 15, 35), token), "firma");
            if (!known) { Adb.send(out, Adb.AUTH, 1, 0, token); check(Adb.read(in).a0 == 3, "clave ofrecida"); }
            Adb.send(out, Adb.CNXN, 0x01000001, 4096, "device::".getBytes());
            while (true) {
                try { m = Adb.read(in); } catch (EOFException e) { return; }
                if (m.cmd != Adb.OPEN) continue;
                byte[] r = Panel.sh(new String(m.data, 6, m.data.length - 7)).getBytes();
                Adb.send(out, Adb.OKAY, 9, m.a0, new byte[0]);
                for (int i = 0; i < r.length; i += 7) {
                    Adb.send(out, Adb.WRTE, 9, m.a0, Arrays.copyOfRange(r, i, Math.min(r.length, i + 7)));
                    check(Adb.read(in).cmd == Adb.OKAY, "acuse");
                }
                Adb.send(out, Adb.CLSE, 9, m.a0, new byte[0]);
            }
        }
    }

    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) throws Exception {
        File dir = Files.createTempDirectory("tf").toFile(), kf = new File(dir, "key"), bf = new File(dir, "copia");
        KeyPair k = Adb.loadKey(kf);
        check(Adb.loadKey(kf).getPrivate().equals(k.getPrivate()), "clave guardada");
        try (Writer w = new FileWriter(a[0])) {
            w.write("-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(k.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n"); }
        try (Writer w = new FileWriter(a[0] + ".nuestra")) { w.write(Adb.publicKey((RSAPublicKey) k.getPublic())); }
        for (boolean known : new boolean[]{false, true}) {
            ServerSocket ss = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
            Throwable[] err = new Throwable[1]; boolean[] asked = new boolean[1];
            Thread t = new Thread(() -> { try { device(ss, (RSAPublicKey) k.getPublic(), known); } catch (Throwable e) { err[0] = e; } }); t.start();
            try (Adb adb = new Adb("127.0.0.1", ss.getLocalPort(), k, () -> asked[0] = true)) {
                check(asked[0] != known, "aviso solo la primera vez");
                Properties o = Backup.original(adb, bf);
                off.add("com.a"); off.remove("com.b"); set.put("global window_animation_scale", "1");
                set.put("global animator_duration_scale", "0.5"); home = "com.nuevo/.Main"; all.add("com.instalada.despues");
                check(Backup.differences(o, Backup.capture(adb)).size() == 5, "detecta 5 cambios");
                check(Backup.original(adb, bf).equals(o), "la copia original no se sobrescribe");
                List<String> d = Backup.restore(adb, Backup.load(bf));
                check(d.isEmpty(), "restaurada: " + d);
                check(off.equals(Set.of("com.b")) && set.equals(Map.of("global window_animation_scale", "0.5"))
                        && home.equals("com.viejo/.Home"), "estado real");
                check(all.contains("com.instalada.despues"), "conserva apps instaladas despues");
            }
            t.join(3000); if (err[0] != null) throw new Error(err[0]);
        }
        System.out.println("TODO OK");
    }
}
