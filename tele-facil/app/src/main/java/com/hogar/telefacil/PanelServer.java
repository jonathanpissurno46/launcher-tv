package com.hogar.telefacil;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Panel web en la red local. Cada petición necesita el código secreto que lleva el QR. */
final class PanelServer {
    private final Device tv;
    private final Platform os;
    private final byte[] token;
    private final ServerSocket ss;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    private static final int MAX_PHOTO = 12 * 1024 * 1024;
    volatile long lastUse = System.currentTimeMillis();

    PanelServer(Device tv, Platform os, String token, int port) throws IOException {
        this.tv = tv; this.os = os; this.token = token.getBytes(StandardCharsets.UTF_8);
        ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(port));
        Thread t = new Thread(this::accept, "Panel");
        t.setDaemon(true);
        t.start();
    }

    int port() { return ss.getLocalPort(); }

    void stop() {
        try { ss.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    private void accept() {
        while (!ss.isClosed()) {
            try {
                Socket s = ss.accept();
                pool.execute(() -> {
                    try (Socket c = s) { c.setSoTimeout(20000); handle(c); } catch (Exception ignored) { }
                });
            } catch (IOException | RejectedExecutionException ignored) { }
        }
    }

    private void handle(Socket s) throws IOException {
        InputStream in = new BufferedInputStream(s.getInputStream());
        String[] req = line(in).split(" ");
        if (req.length < 2) return;
        String header = "", l;
        int length = 0;
        for (int i = 0; i < 100 && !(l = line(in)).isEmpty(); i++) {
            String low = l.toLowerCase(Locale.ROOT);
            if (low.startsWith("x-codigo:")) header = l.substring(9).trim();
            if (low.startsWith("content-length:")) length = Integer.parseInt(l.substring(15).trim());
        }
        String[] url = req[1].split("\\?", 2);
        Map<String, String> q = query(url.length > 1 ? url[1] : "");
        String path = url[0];
        boolean api = path.startsWith("/api/");
        // Las acciones exigen el código en una cabecera, que otra página web no puede enviar.
        if (!ok(api ? header : q.getOrDefault("c", ""))) {
            send(s, 403, "text/html; charset=utf-8", utf("<meta name=viewport content='width=device-width'>"
                    + "<p style='font:18px system-ui;margin:2em'>Escanea el código QR que muestra la tele."));
            return;
        }
        lastUse = System.currentTimeMillis();
        boolean photo = req[0].equals("POST") && path.equals("/api/subir");
        if (length < 0 || length > (photo ? MAX_PHOTO : 0)) { send(s, 413, "text/plain", new byte[0]); return; }
        if (!api) {
            if (path.equals("/logo")) {
                byte[] png = os.banner(q.getOrDefault("p", ""));
                send(s, png == null ? 404 : 200, "image/png", png == null ? new byte[0] : png);
            } else if (path.equals("/")) send(s, 200, "text/html; charset=utf-8", os.asset("panel.html"));
            else if (path.equals("/app.png")) send(s, 200, "image/png", os.asset("app.png"));
            else if (path.equals("/icono")) {
                byte[] png = os.icon(q.getOrDefault("p", ""));
                send(s, png == null ? 404 : 200, "image/png", png == null ? new byte[0] : png);
            } else if (path.equals("/foto")) {
                byte[] jpg = os.launcherThumb(q.getOrDefault("p", ""));
                send(s, jpg == null ? 404 : 200, "image/jpeg", jpg == null ? new byte[0] : jpg);
            } else send(s, 404, "text/plain", new byte[0]);
            return;
        }
        int code = 200;
        Object body;
        try {
            if (photo) {
                byte[] b = new byte[length];
                new DataInputStream(in).readFully(b);
                if (length < 3 || (b[0] & 255) != 255 || (b[1] & 255) != 0xD8) throw new Device.Denied("Eso no es una foto");
                os.launcherPhoto(b);
                body = Json.map();
            } else body = act(req[0], path.substring(5), q.getOrDefault("p", ""));
        } catch (Device.Denied e) { code = 409; body = Json.map("error", e.getMessage()); }
        catch (Exception e) {
            code = 500;
            body = Json.map("error", e.getMessage() == null ? "No se pudo completar" : e.getMessage());
        }
        send(s, code, "application/json; charset=utf-8", utf(Json.of(body)));
    }

    private Object act(String method, String what, String p) throws IOException {
        if (method.equals("GET")) {
            if (what.equals("estado")) return tv.state();
            if (what.equals("apps")) return tv.apps();
            if (what.equals("sobrantes")) return tv.junk();
            if (what.equals("inicio")) return launcher("estado", "");
        } else if (method.equals("POST")) {
            switch (what) {
                case "quitar": tv.disable(p); return Json.map();
                case "poner": tv.enable(p); return Json.map();
                case "desinstalar": tv.uninstall(p); return Json.map();
                case "optimizar": return tv.optimize(p.equals("inicio"), t -> { });
                case "limpiar": return Json.map("quitadas", tv.disableRecommended());
                case "estilo": case "orden": case "fondo": case "borrar": return launcher(what, p);
                case "ver-directo": return Json.map("vista", tv.showHomeIfIdle());
                case "ver": tv.showHome(); return Json.map();
                case "todo": return tv.cleanAll();
                case "sobrantes": tv.deleteJunk(); return Json.map();
                case "caches": tv.trimCaches(); return Json.map();
                case "rapida": tv.animations(true); return Json.map();
                case "normal": tv.animations(false); return Json.map();
                case "launcher": tv.installLauncher(); return Json.map();
                case "inicio-original": tv.originalHome(); return Json.map();
                case "restaurar": return Json.map("pendiente", tv.restoreAll());
                case "cerrar": tv.closeDebugging(); return Json.map();
                default:
            }
        }
        throw new Device.Denied("Acción desconocida");
    }

    private Object launcher(String method, String arg) throws IOException {
        String r = os.launcher(method, arg);
        if (r != null) return new Json.Raw(r);
        if (method.equals("estado")) return Json.map("falta", true);
        throw new Device.Denied("Instala o actualiza Inicio primero");
    }

    private boolean ok(String c) { return MessageDigest.isEqual(token, utf(c)); }

    private static byte[] utf(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    private static Map<String, String> query(String q) throws IOException {
        Map<String, String> m = new HashMap<>();
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) m.put(kv.substring(0, i), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
        }
        return m;
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.read()) != -1 && c != '\n'; ) {
            if (c != '\r') b.append((char) c);
            if (b.length() > 4096) throw new IOException("Línea demasiado larga");
        }
        return b.toString();
    }

    private static void send(Socket s, int code, String type, byte[] body) throws IOException {
        OutputStream out = new BufferedOutputStream(s.getOutputStream());
        out.write(utf("HTTP/1.1 " + code + " .\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: " + (type.startsWith("image/") ? "private, max-age=86400" : "no-store")
                + "\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY"
                + "\r\nContent-Security-Policy: default-src 'none'; img-src 'self' data: blob:; connect-src 'self'; "
                + "style-src 'unsafe-inline'; script-src 'unsafe-inline'\r\nConnection: close\r\n\r\n"));
        out.write(body);
        out.flush();
    }
}
