package com.hogar.inicio;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;

/**
 * Servidor web mínimo que solo funciona mientras el panel "Desde el móvil" está abierto.
 * Sirve una página para elegir fotos y recibe cada foto ya recortada al tamaño de la pantalla por el móvil.
 * Seguridad: solo red local, ruta con código aleatorio, tamaño limitado y solo JPEG.
 */
final class PhotoServer extends Thread {
    static final int PORT = 8765;
    static final int MAX_BYTES = 12 * 1024 * 1024;
    static final int MAX_PHOTOS = 40;

    interface Listener { void onPhoto(File f); }

    final String token;
    private final File dir;
    private final Listener listener;
    private volatile boolean running = true;
    private ServerSocket ss;

    PhotoServer(File dir, Listener listener) {
        this.dir = dir;
        this.listener = listener;
        this.token = randomToken();
        setName("PhotoServer");
        setDaemon(true);
    }

    static File photosDir(File filesDir) {
        File d = new File(filesDir, "fondos");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File[] photos(File dir) {
        File[] fs = dir.listFiles((d, n) -> n.endsWith(".jpg"));
        if (fs == null) return new File[0];
        Arrays.sort(fs, Collections.reverseOrder((a, b) -> Long.compare(a.lastModified(), b.lastModified())));
        return fs;
    }

    private static String randomToken() {
        String abc = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        return sb.toString();
    }

    static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
            }
        } catch (Exception ignored) { }
        return null;
    }

    void shutdown() {
        running = false;
        try { if (ss != null) ss.close(); } catch (Exception ignored) { }
    }

    @Override public void run() {
        try {
            ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(PORT));
            while (running) {
                try (Socket s = ss.accept()) {
                    s.setSoTimeout(30000);
                    handle(s);
                } catch (Exception e) {
                    if (!running) break;
                }
            }
        } catch (Exception ignored) {
        } finally {
            try { if (ss != null) ss.close(); } catch (Exception ignored) { }
        }
    }

    private void handle(Socket s) throws Exception {
        InputStream in = s.getInputStream();
        String requestLine = readLine(in);
        if (requestLine == null) return;
        int length = 0;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            String l = line.toLowerCase(Locale.ROOT);
            if (l.startsWith("content-length:")) length = Integer.parseInt(l.substring(15).trim());
        }
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) return;
        String method = parts[0], path = parts[1];
        OutputStream out = new BufferedOutputStream(s.getOutputStream());
        String base = "/" + token;

        if ("GET".equals(method) && (path.equals(base) || path.equals(base + "/"))) {
            respond(out, 200, "text/html; charset=utf-8", page().getBytes(StandardCharsets.UTF_8));
        } else if ("POST".equals(method) && path.equals(base + "/subir")) {
            if (length <= 0 || length > MAX_BYTES) { respond(out, 413, "text/plain", "Demasiado grande".getBytes()); return; }
            byte[] body = new byte[length];
            int read = 0, n;
            while (read < length && (n = in.read(body, read, length - read)) > 0) read += n;
            if (read != length || length < 3 || (body[0] & 0xFF) != 0xFF || (body[1] & 0xFF) != 0xD8) {
                respond(out, 400, "text/plain", "Formato no válido".getBytes());
                return;
            }
            File f = save(dir, body);
            if (f == null) { respond(out, 400, "text/plain", "No se pudo leer la foto".getBytes()); return; }
            respond(out, 200, "application/json", "{\"ok\":true}".getBytes());
            if (listener != null) listener.onPhoto(f);
        } else {
            respond(out, 404, "text/plain", "No encontrado".getBytes());
        }
    }

    /** Tamaño de la pantalla de esta tele (1280x720 o 1920x1080); lo fija MainActivity. */
    static int W = 1280, H = 720;

    /** Recorta al tamaño de la pantalla si hace falta, añade el oscurecido suave para leer bien los textos y guarda. */
    static File save(File dir, byte[] jpeg) {
        Bitmap src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (src == null) return null;
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        float scale = Math.max((float) W / src.getWidth(), (float) H / src.getHeight());
        int w = Math.round(W / scale), h = Math.round(H / scale);
        int x = (src.getWidth() - w) / 2, y = (src.getHeight() - h) / 2;
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        c.drawBitmap(src, new Rect(x, y, x + w, y + h), new Rect(0, 0, W, H), p);
        src.recycle();
        Paint g = new Paint();
        g.setShader(new LinearGradient(0, 0, 0, H,
                new int[]{0x59060610, 0x00060610, 0x00060610, 0xB8060610},
                new float[]{0f, 0.28f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, g);
        File f = new File(dir, "foto_" + System.currentTimeMillis() + ".jpg");
        try (FileOutputStream fo = new FileOutputStream(f)) {
            out.compress(Bitmap.CompressFormat.JPEG, 92, fo);
        } catch (Exception e) {
            return null;
        } finally {
            out.recycle();
        }
        File[] all = photos(dir);
        for (int i = MAX_PHOTOS; i < all.length; i++) all[i].delete();
        return f;
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) return null;
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("ISO-8859-1");
    }

    private static void respond(OutputStream out, int code, String type, byte[] body) throws Exception {
        String status = code == 200 ? "OK" : code == 404 ? "Not Found" : code == 413 ? "Payload Too Large" : "Bad Request";
        String head = "HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private String page() {
        return "<!doctype html><html lang=es><head><meta charset=utf-8>"
                + "<meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<title>Fondos para la tele</title><style>"
                + "body{margin:0;font-family:-apple-system,system-ui,sans-serif;background:#0f1020;color:#fff;min-height:100vh}"
                + ".w{max-width:560px;margin:0 auto;padding:28px 20px 40px}"
                + "h1{font-size:26px;margin:0 0 6px;letter-spacing:-.02em}p{color:#b9bfd0;margin:0 0 22px;line-height:1.45}"
                + "label.b{display:flex;align-items:center;justify-content:center;gap:10px;height:56px;border-radius:16px;background:#fff;color:#0f1020;font-weight:700;font-size:17px}"
                + "input{display:none}#l{display:grid;grid-template-columns:repeat(2,1fr);gap:12px;margin-top:22px}"
                + ".i{position:relative;border-radius:14px;overflow:hidden;aspect-ratio:16/9;background:#22263a}"
                + ".i img{width:100%;height:100%;object-fit:cover;display:block}"
                + ".s{position:absolute;left:8px;bottom:8px;font-size:13px;font-weight:600;background:rgba(0,0,0,.55);padding:4px 9px;border-radius:999px}"
                + ".n{margin-top:26px;font-size:13px;color:#8d93a6;line-height:1.5}</style></head><body><div class=w>"
                + "<h1>Fondos para la tele</h1><p>Elige una o varias fotos. Se recortan al formato de la tele y aparecen como fondo al momento.</p>"
                + "<label class=b for=f>Elegir fotos</label><input id=f type=file accept='image/*' multiple>"
                + "<div id=l></div><p class=n>Las fotos solo se envían a tu tele por tu WiFi. Esta página deja de funcionar al cerrar el panel en la tele.</p></div>"
                + "<script>"
                + "const L=document.getElementById('l');"
                + "document.getElementById('f').onchange=async e=>{for(const file of e.target.files){await send(file);}e.target.value='';};"
                + "function load(file){return new Promise((ok,ko)=>{const i=new Image();i.onload=()=>ok(i);i.onerror=ko;i.src=URL.createObjectURL(file);});}"
                + "async function send(file){const d=document.createElement('div');d.className='i';const s=document.createElement('div');s.className='s';s.textContent='Preparando…';d.appendChild(s);L.prepend(d);"
                + "try{const img=await load(file);const c=document.createElement('canvas');c.width=" + W + ";c.height=" + H + ";const x=c.getContext('2d');"
                + "const k=Math.max(" + W + "/img.naturalWidth," + H + "/img.naturalHeight);const w=" + W + "/k,h=" + H + "/k;"
                + "x.imageSmoothingQuality='high';x.drawImage(img,(img.naturalWidth-w)/2,(img.naturalHeight-h)/2,w,h,0,0," + W + "," + H + ");"
                + "const t=new Image();t.src=c.toDataURL('image/jpeg',.6);d.prepend(t);s.textContent='Enviando…';"
                + "const blob=await new Promise(r=>c.toBlob(r,'image/jpeg',.92));"
                + "const r=await fetch(location.pathname.replace(/\\/$/,'')+'/subir',{method:'POST',headers:{'Content-Type':'image/jpeg'},body:blob});"
                + "s.textContent=r.ok?'✓ En la tele':'No se pudo enviar';}catch(err){s.textContent='No se pudo enviar';}}"
                + "</script></body></html>";
    }
}
