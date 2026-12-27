package com.hogar.inicio;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.util.DisplayMetrics;
import java.io.*;
import java.util.*;
import org.json.*;

/** Puerta para la app Launcher TV. Solo responde a apps firmadas con la misma clave que esta. */
public final class PanelProvider extends ContentProvider {
    private static final String PHOTO = "foto_\\d+\\.jpg";

    private void check() {
        if (getContext().getPackageManager().checkSignatures(Binder.getCallingUid(), android.os.Process.myUid())
                != PackageManager.SIGNATURE_MATCH) throw new SecurityException("No autorizado");
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        check();
        Bundle out = new Bundle();
        long id = Binder.clearCallingIdentity();
        try { out.putString("json", act(method, arg == null ? "" : arg)); }
        catch (Exception e) { out.putString("error", e.getMessage() == null ? "No se pudo cambiar" : e.getMessage()); }
        finally { Binder.restoreCallingIdentity(id); }
        return out;
    }

    private String act(String method, String arg) throws Exception {
        Context c = getContext();
        SharedPreferences p = c.getSharedPreferences("inicio", Context.MODE_PRIVATE);
        Apps apps = new Apps(c, p);
        File dir = PhotoServer.photosDir(c.getFilesDir());
        switch (method) {
            case "estado": return state(p, apps, dir);
            case "estilo": {
                String[] kv = arg.split("=", 2);
                if (kv.length != 2 || !Style.OPTIONS.containsKey(kv[0]) || !Style.OPTIONS.get(kv[0]).contains(kv[1]))
                    throw new IllegalArgumentException("Estilo no válido");
                p.edit().putString("st_" + kv[0], kv[1]).commit();
                if (kv[0].equals("limpieza")) {
                    p.edit().remove("limpiado").commit(); // empieza a contar ahora
                    Clean.schedule(c, true);
                }
                break;
            }
            case "orden": {
                Map<String, String> known = apps.names();
                List<String> pins = new ArrayList<>();
                for (String k : arg.split(",")) if (known.containsKey(k) && !pins.contains(k)) pins.add(k);
                for (String k : apps.pins()) if (!known.containsKey(k) && !pins.contains(k)) pins.add(k); // apagadas
                p.edit().putString("pins", String.join(",", pins)).commit();
                break;
            }
            case "fondo":
                if (!(arg.equals("liso") || arg.matches("color:[0-9a-f]{6}")
                        || arg.startsWith("foto:") && photo(dir, arg.substring(5)).exists()))
                    throw new IllegalArgumentException("Ese fondo ya no existe");
                p.edit().putString("wp", arg).commit();
                break;
            case "borrar":
                if (!photo(dir, arg).delete()) throw new IllegalArgumentException("Esa foto ya no existe");
                if (("foto:" + arg).equals(p.getString("wp", ""))) p.edit().putString("wp", "liso").commit();
                break;
            case "subida": {
                File up = upload();
                byte[] b = new byte[(int) Math.min(up.length(), PhotoServer.MAX_BYTES)];
                try (DataInputStream in = new DataInputStream(new FileInputStream(up))) { in.readFully(b); }
                up.delete();
                int[] s = screen();
                PhotoServer.W = s[0]; PhotoServer.H = s[1];
                File f = PhotoServer.save(dir, b);
                if (f == null) throw new IllegalArgumentException("No se pudo leer la foto");
                p.edit().putString("wp", "foto:" + f.getName()).commit();
                break;
            }
            default: throw new IllegalArgumentException("Acción desconocida");
        }
        MainActivity.changed();
        return "{}";
    }

    private String state(SharedPreferences p, Apps apps, File dir) throws JSONException {
        JSONObject style = new JSONObject();
        for (String k : Style.OPTIONS.keySet()) style.put(k, Style.get(p, k));
        JSONArray photos = new JSONArray(), pins = new JSONArray(), rest = new JSONArray();
        for (File f : PhotoServer.photos(dir)) if (f.getName().matches(PHOTO)) photos.put(f.getName());
        Map<String, String> names = apps.names();
        List<String> pinned = apps.pins();
        for (String k : pinned) if (names.containsKey(k)) {
            Apps.App a = Apps.look(k, names.get(k));
            pins.put(new JSONObject().put("p", k).put("nombre", a.label).put("frase", a.hint).put("color", String.format("%06x", a.brandBg & 0xFFFFFF)));
        }
        for (Map.Entry<String, String> e : names.entrySet())
            if (!pinned.contains(e.getKey())) rest.put(new JSONObject().put("p", e.getKey()).put("nombre", e.getValue()));
        Context c = getContext();
        JSONArray buttons = new JSONArray();
        if (MainActivity.tvApp(c) != null) buttons.put("tdt");
        for (int n = 1, m = Math.min(4, MainActivity.hdmiInputs(c).size()); n <= m; n++) buttons.put("hdmi" + n);
        if (MainActivity.hasUsb(c)) buttons.put("usb");
        buttons.put("ajustes");
        Weather w = new Weather();
        w.load(p);
        Place place = new Place();
        place.load(p);
        int[] s = screen();
        return new JSONObject().put("botones", buttons).put("grados", w.valid() ? w.temp + "°" : "--°")
                .put("cielo", w.valid() ? w.label() : "").put("lugar", place.name).put("estilo", style).put("opciones", new JSONObject(Style.OPTIONS))
                .put("fondo", p.getString("wp", "liso")).put("fotos", photos).put("puestas", pins).put("resto", rest)
                .put("ancho", s[0]).put("alto", s[1]).put("maximo", PhotoServer.MAX_PHOTOS).toString();
    }

    private int[] screen() {
        DisplayMetrics d = getContext().getResources().getDisplayMetrics();
        return new int[]{Math.max(d.widthPixels, d.heightPixels), Math.min(d.widthPixels, d.heightPixels)};
    }

    private static File photo(File dir, String name) {
        if (!name.matches(PHOTO)) throw new IllegalArgumentException("Foto no válida");
        return new File(dir, name);
    }

    private File upload() { return new File(getContext().getCacheDir(), "subida.jpg"); }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        check();
        String name = uri.getLastPathSegment();
        if (mode.startsWith("w") && "subida".equals(name))
            return ParcelFileDescriptor.open(upload(), ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE | ParcelFileDescriptor.MODE_WRITE_ONLY);
        if (!mode.equals("r") || name == null) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(photo(PhotoServer.photosDir(getContext().getFilesDir()), name),
                ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] a, String b, String[] c, String d) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
