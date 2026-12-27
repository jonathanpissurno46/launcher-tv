package com.hogar.inicio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    /** App de la tele (TDT y entradas): cambia según el modelo. */
    static final String[] TV_APPS = {"com.mitv.livetv", "com.mediatek.wwtv.tvcenter"};
    static final Locale ES = new Locale("es", "ES");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Weather weather = new Weather();
    private final Place place = new Place();
    private static final int REQ_LOC = 7;
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d 'de' MMMM", ES);
    private SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm", ES);

    private Ui u;
    private Style st;
    private SharedPreferences prefs;
    private Apps apps;
    private List<Apps.App> allApps = new ArrayList<>();

    private FrameLayout root, content, overlay;
    private TextView greet, date, clock, temp, cond, wpLabel, heroTitle, heroHint;
    private ImageView weatherIcon;
    private HorizontalScrollView appScroll;
    private LinearLayout appRow;
    private View firstTile;
    private Drawable currentWp;
    private String wpKey, wpName;
    private PhotoServer server;
    private TextView phoneStatus;
    private int received;
    private boolean firstFill = true;

    // ---------------------------------------------------------------- ciclo de vida

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        u = new Ui(this, Math.max(dm.widthPixels, dm.heightPixels) / 1280f);
        PhotoServer.W = Math.max(dm.widthPixels, dm.heightPixels);
        PhotoServer.H = Math.min(dm.widthPixels, dm.heightPixels);
        prefs = getSharedPreferences("inicio", MODE_PRIVATE);
        apps = new Apps(this, prefs);
        weather.load(prefs);
        place.load(prefs);

        root = new FrameLayout(this);
        content = new FrameLayout(this);
        content.setClipChildren(false);
        root.setClipChildren(false);
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        build(false);
        Clean.schedule(this, false);
        // Al encender, las entradas de la tele aparecen unos segundos después: se actualiza la fila sola.
        try {
            android.media.tv.TvInputManager tim = (android.media.tv.TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim != null) tim.registerCallback(inputCallback, ui);
        } catch (Exception ignored) { }
        reloadApps();
        live = new java.lang.ref.WeakReference<>(this);
    }

    private final android.media.tv.TvInputManager.TvInputCallback inputCallback = new android.media.tv.TvInputManager.TvInputCallback() {
        @Override public void onInputAdded(String id) { refreshInputs(); }
        @Override public void onInputRemoved(String id) { refreshInputs(); }
    };

    private static volatile java.lang.ref.WeakReference<MainActivity> live = new java.lang.ref.WeakReference<>(null);

    /** El panel del móvil ha cambiado algo: se ve al momento si el inicio está abierto. */
    static void changed() {
        MainActivity a = live.get();
        if (a != null) a.ui.post(() -> {
            if (a.isDestroyed()) return;
            a.endMove(false);
            a.closeOverlay();
            a.build(true);
            a.fillAppRow();
        });
    }

    private void build(boolean again) {
        st = new Style(prefs);
        clockFmt = new SimpleDateFormat(st.clockFormat, ES);
        u.accent = st.accent;
        u.family = st.font;
        u.textScale = st.textScale;
        content.removeAllViews();
        content.setBackgroundColor(st.dim);
        String wp = prefs.getString("wp", "liso");
        if (!again || !wp.equals(wpKey)) applyWallpaper(wp, again);
        buildTopLeft();
        buildTopRight();
        buildHero();
        buildAppRow();
        buildInputs();
        tick();
        showWeather();
        if (again) firstFill = true; // devuelve el foco a la primera app
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter t = new IntentFilter(Intent.ACTION_TIME_TICK);
        t.addAction(Intent.ACTION_TIME_CHANGED);
        t.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(timeReceiver, t);
        IntentFilter p = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        p.addAction(Intent.ACTION_PACKAGE_REMOVED);
        p.addAction(Intent.ACTION_PACKAGE_CHANGED);
        p.addDataScheme("package");
        registerReceiver(pkgReceiver, p);
        tick();
        refreshInputs();
        if (!Place.hasPermission(this) && !prefs.getBoolean("loc_asked", false)) {
            // Se pregunta una sola vez; si se rechaza, se usa la ubicación por internet.
            prefs.edit().putBoolean("loc_asked", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC);
        }
        if (weather.stale() || place.stale()) refreshWeather();
        autoClean();
    }

    /** Cierra apps en segundo plano. Android respeta las que están sonando o enviando a la tele. */
    private void autoClean() {
        long last = prefs.getLong("limpiado", 0), now = System.currentTimeMillis();
        if (st.cleanHours == 0 || Math.abs(now - last) < st.cleanHours * 3600_000L) return;
        prefs.edit().putLong("limpiado", now).apply();
        // Unos segundos después: justo al volver, la app que se deja aún cuenta como visible.
        ui.postDelayed(() -> bg.execute(() -> Clean.run(this)), 8000);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_LOC && Place.hasPermission(this)) {
            place.time = 0; // detectar ya con la ubicación por WiFi
            refreshWeather();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        unregisterReceiver(timeReceiver);
        unregisterReceiver(pkgReceiver);
    }

    @Override
    protected void onStop() {
        super.onStop();
        endMove(false);
        if (server != null) closeOverlay();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Botón Inicio estando ya en el inicio: cancelar, cerrar paneles y volver a la primera app.
        endMove(false);
        closeOverlay();
        if (appScroll != null) appScroll.smoothScrollTo(0, 0);
        if (firstTile != null) firstTile.requestFocus();
    }

    @Override
    public void onBackPressed() {
        if (overlay != null) closeOverlay();
        // En el inicio, Atrás no hace nada.
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        bg.shutdownNow();
    }

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            tick();
            if (weather.stale()) refreshWeather();
        }
    };

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { reloadApps(); }
    };

    // ---------------------------------------------------------------- fondo

    static final int PLAIN_BG = 0xFF0D0F17;

    /** Fondo: la foto elegida (enviada desde el móvil) o, si no hay, un fondo oscuro liso. */
    private void applyWallpaper(String key, boolean animate) {
        Drawable next = null;
        String name = "Elegir fondo";
        if (key != null && key.startsWith("foto:")) {
            File f = new File(PhotoServer.photosDir(getFilesDir()), key.substring(5));
            if (f.exists()) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                if (b != null) { next = new BitmapDrawable(getResources(), b); name = "Mi foto"; }
            }
        }
        if (key != null && key.matches("color:[0-9a-f]{6}")) {
            next = new android.graphics.drawable.ColorDrawable(0xFF000000 | Integer.parseInt(key.substring(6), 16));
            name = "Color";
        }
        if (next == null) { key = "liso"; next = new android.graphics.drawable.ColorDrawable(PLAIN_BG); }
        wpKey = key;
        wpName = name;
        final Drawable fin = next;
        if (animate && currentWp != null) {
            TransitionDrawable td = new TransitionDrawable(new Drawable[]{currentWp, fin});
            td.setCrossFadeEnabled(true);
            getWindow().setBackgroundDrawable(td);
            td.startTransition(320);
            ui.postDelayed(() -> { if (currentWp == fin) getWindow().setBackgroundDrawable(fin); }, 380);
        } else {
            getWindow().setBackgroundDrawable(fin);
        }
        currentWp = fin;
        prefs.edit().putString("wp", wpKey).apply();
        if (wpLabel != null) wpLabel.setText(wpName);
    }

    // ---------------------------------------------------------------- cabecera

    private void buildTopLeft() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        greet = u.text("", 22, 600, 0xFFFFFFFF);
        date = u.text("", 16, 400, 0xD9FFFFFF);
        u.shadow(greet);
        u.shadow(date);
        clock = u.text("", st.bigClock ? 72 : 20, 600, 0xFFFFFFFF);
        clock.setFontFeatureSettings("tnum");
        if (st.bigClock) {
            u.shadow(clock);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
            cl.bottomMargin = u.px(8);
            box.addView(clock, cl);
        }
        if (st.greeting) box.addView(greet);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.topMargin = u.px(st.greeting ? 6 : 0);
        if (st.date) box.addView(date, dl);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lp.leftMargin = u.px(64);
        lp.topMargin = u.px(40);
        content.addView(box, lp);
    }

    private void buildTopRight() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);

        // Botón "fondo"
        final LinearLayout wp = new LinearLayout(this);
        wp.setGravity(Gravity.CENTER_VERTICAL);
        wp.setPadding(u.px(18), 0, u.px(18), 0);
        wp.setBackground(u.glass(22));
        wp.setFocusable(true);
        wp.setClickable(true);
        final ImageView wpIcon = new ImageView(this);
        wpIcon.setImageResource(R.drawable.ic_image);
        wp.addView(wpIcon, new LinearLayout.LayoutParams(u.px(18), u.px(18)));
        wpLabel = u.text(wpName, 14, 600, 0xFFFFFFFF);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-2, -2);
        ll.leftMargin = u.px(8);
        wp.addView(wpLabel, ll);
        wp.setOnClickListener(v -> showWallpaperPicker());
        wp.setOnFocusChangeListener((v, has) -> {
            if (movingItem != null) return;
            wp.setBackground(has ? u.round(u.accent, 22) : u.glass(22));
            wpLabel.setTextColor(has ? 0xFF0B0D12 : 0xFFFFFFFF);
            wpIcon.setColorFilter(has ? 0xFF0B0D12 : 0xFFFFFFFF);
            Ui.focusScale(v, has, 1.06f);
            if (has) hero("Fondo de pantalla", "Pon de fondo tus fotos desde el móvil");
        });
        if (st.shows("fondos")) row.addView(wp, new LinearLayout.LayoutParams(-2, u.px(44)));

        // Tiempo + hora
        LinearLayout w = new LinearLayout(this);
        w.setGravity(Gravity.CENTER_VERTICAL);
        w.setPadding(u.px(18), 0, u.px(18), 0);
        w.setBackground(u.glass(22));
        weatherIcon = new ImageView(this);
        w.addView(weatherIcon, new LinearLayout.LayoutParams(u.px(22), u.px(22)));
        temp = u.text("", 18, 600, 0xFFFFFFFF);
        cond = u.text("", 14, 500, 0xE0FFFFFF);
        boolean inPill = st.clock && !st.bigClock;
        LinearLayout.LayoutParams g12 = new LinearLayout.LayoutParams(-2, -2);
        g12.leftMargin = u.px(12);
        w.addView(temp, g12);
        LinearLayout.LayoutParams g10 = new LinearLayout.LayoutParams(-2, -2);
        g10.leftMargin = u.px(10);
        w.addView(cond, g10);
        View div = new View(this);
        div.setBackgroundColor(0x40FFFFFF);
        LinearLayout.LayoutParams dv = new LinearLayout.LayoutParams(Math.max(1, u.px(1)), u.px(18));
        dv.leftMargin = u.px(12);
        w.addView(div, dv);
        if (!st.weather) for (View v : new View[]{weatherIcon, temp, cond, div}) v.setVisibility(View.GONE);
        if (!inPill) div.setVisibility(View.GONE);
        if (inPill) w.addView(clock, st.weather ? g12 : new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, u.px(44));
        wl.leftMargin = u.px(12);
        if (inPill || st.weather) row.addView(w, wl);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        lp.rightMargin = u.px(64);
        lp.topMargin = u.px(36);
        content.addView(row, lp);
    }

    private void buildHero() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        heroTitle = u.text("", 46, 700, 0xFFFFFFFF);
        heroTitle.setLetterSpacing(-0.02f);
        heroHint = u.text("", 18, 400, 0xE0FFFFFF);
        u.shadow(heroTitle);
        u.shadow(heroHint);
        box.addView(heroTitle, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, -2);
        hl.topMargin = u.px(10);
        hl.width = -1;
        box.addView(heroHint, hl);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(u.px(1100), -2, Gravity.BOTTOM | Gravity.START);
        lp.leftMargin = u.px(64);
        lp.bottomMargin = u.px(146 + st.h + st.lift);
        box.setVisibility(st.title ? View.VISIBLE : View.INVISIBLE);
        content.addView(box, lp);
    }

    private void hero(String title, String hint) {
        if (movingItem != null) return; // mientras se mueve una app se mantiene el texto de ayuda
        heroTitle.setText(title);
        heroHint.setText(hint);
    }

    // ---------------------------------------------------------------- fila de apps

    private void buildAppRow() {
        appScroll = new HorizontalScrollView(this);
        appScroll.setHorizontalScrollBarEnabled(false);
        appScroll.setClipChildren(false);
        appScroll.setClipToPadding(false);
        appScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        appScroll.setSmoothScrollingEnabled(true);
        appRow = new LinearLayout(this);
        appRow.setOrientation(LinearLayout.HORIZONTAL);
        appRow.setClipChildren(false);
        appRow.setClipToPadding(false);
        appRow.setPadding(u.px(64), u.px(10), u.px(64), 0);
        appScroll.addView(appRow, new FrameLayout.LayoutParams(-2, -1));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, u.px(42 + st.h), Gravity.BOTTOM);
        lp.bottomMargin = u.px(82 + st.lift);
        content.addView(appScroll, lp);
    }

    private void reloadApps() {
        bg.execute(() -> {
            final List<Apps.App> list = apps.all();
            ui.post(() -> {
                allApps = list;
                fillAppRow();
            });
        });
    }

    private void fillAppRow() {
        View focused = getCurrentFocus();
        boolean hadFocusInRow = focused != null && isInside(focused, appRow);
        appRow.removeAllViews();
        firstTile = null;
        List<Apps.App> pinned = apps.pinned(allApps);
        for (int i = 0; i < pinned.size(); i++) {
            View item = homeTile(pinned.get(i), i);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.px(st.w), -2);
            lp.rightMargin = u.px(18);
            appRow.addView(item, lp);
        }
        if (pinned.isEmpty()) hero("Inicio", "Abre «Todas las apps» para añadir aplicaciones");
        if (firstTile != null && overlay == null && (firstFill || getCurrentFocus() == null || hadFocusInRow)) firstTile.requestFocus();
        firstFill = false;
    }

    /** Tarjeta de app: el banner oficial de la app si lo tiene; si no, su nombre sobre su color. */
    /**
     * Icono de app: un marco exterior (recibe el foco y dibuja el borde blanco) con el contenido redondeado dentro.
     * El marco es RING_GAP más grande por cada lado; se coloca con u.framed() para que no ocupe más sitio.
     */
    private FrameLayout tile(Apps.App a, float w, float h, float radius) {
        FrameLayout outer = new FrameLayout(this);
        FrameLayout t = new FrameLayout(this);
        t.setBackground(u.round(a.brandBg, radius));
        Ui.clipRound(t, u.px(radius));
        int g = u.px(Ui.RING_GAP);
        FrameLayout.LayoutParams in = new FrameLayout.LayoutParams(-1, -1);
        in.setMargins(g, g, g, g);
        outer.addView(t, in);
        boolean square = w == h && a.icon != null;
        if (a.banner != null && !square) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(a.banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            t.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else if (!square && a.mark != null && !a.mark.equals(a.label)) {
            TextView tv = u.text(a.mark, a.markSize * (w / 144f), 800, a.brandFg);
            tv.setGravity(Gravity.CENTER);
            t.addView(tv, new FrameLayout.LayoutParams(-1, -1));
        } else if (a.icon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(a.icon);
            int s = u.px(Math.min(w, h) * (square && w == st.w ? 0.7f : 0.6f));
            t.addView(iv, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        } else {
            TextView tv = u.text(a.label, 15, 700, a.brandFg);
            tv.setGravity(Gravity.CENTER);
            t.addView(tv, new FrameLayout.LayoutParams(-1, -1));
        }
        return outer;
    }

    private View homeTile(final Apps.App a, final int index) {
        final LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setClipChildren(false);
        item.setTag(a.pkg);
        final FrameLayout t = tile(a, st.w, st.h, st.radius);
        t.setFocusable(true);
        t.setClickable(true);
        t.setLongClickable(true);
        item.addView(t, u.framed(new LinearLayout.LayoutParams(u.frameSize(st.w), u.frameSize(st.h))));
        final TextView name = u.text(a.label, 13, 500, 0xFFFFFFFF);
        u.smallShadow(name);
        name.setAlpha(st.names ? 1f : 0f);
        name.setMaxWidth(u.px(st.w));
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
        nl.topMargin = u.px(14);
        item.addView(name, nl);

        t.setOnFocusChangeListener((v, has) -> {
            if (movingItem != null) return; // mientras se mueve, el aspecto lo controla el modo mover
            t.setForeground(has ? u.ring(st.radius) : null);
            Ui.focusScale(v, has, 1.08f);
            name.animate().alpha(has || st.names ? 1f : 0f).setDuration(Ui.FOCUS_MS).start();
            if (has) { hero(a.label, a.hint); keepVisible(item); }
        });
        t.setOnClickListener(v -> launch(a));
        t.setOnLongClickListener(v -> { editPinned(a, item); return true; });
        if (index == 0) firstTile = t;
        return item;
    }

    private void launch(Apps.App a) {
        try {
            apps.launch(a);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir " + a.label, Toast.LENGTH_SHORT).show();
        }
    }

    private void editPinned(final Apps.App a, final LinearLayout item) {
        String[] opts = {"Mover", "Quitar de inicio"};
        new AlertDialog.Builder(this, R.style.Dialogo)
                .setTitle(a.label)
                .setItems(opts, (d, which) -> {
                    if (which == 0) {
                        ui.post(() -> startMove(a, item));
                    } else {
                        List<String> pins = apps.pins();
                        pins.remove(a.pkg);
                        apps.savePins(pins);
                        fillAppRow();
                    }
                })
                .show();
    }

    // ---------------------------------------------------------------- modo mover

    private LinearLayout movingItem;
    private Apps.App movingApp;
    private boolean moveOkDown;

    /** La app queda "levantada" y marcada; con ← → se coloca y con OK se confirma (Atrás cancela). */
    private void startMove(Apps.App a, LinearLayout item) {
        movingItem = item;
        movingApp = a;
        moveOkDown = false;
        View t = item.getChildAt(0);
        TextView name = (TextView) item.getChildAt(1);
        t.requestFocus();
        android.graphics.drawable.GradientDrawable mark = new android.graphics.drawable.GradientDrawable();
        mark.setCornerRadius(u.px(st.radius + Ui.RING_GAP));
        mark.setColor(0x00000000);
        mark.setStroke(u.px(4), 0xFF7DD3FC);
        t.setForeground(mark);
        t.animate().scaleX(1.16f).scaleY(1.16f).translationY(-u.px(10)).setDuration(Ui.FOCUS_MS).setInterpolator(Ui.EASE).withLayer().start();
        name.setText("‹   " + a.label + "   ›");
        name.setTextColor(0xFF7DD3FC);
        name.animate().alpha(1f).setDuration(Ui.FOCUS_MS).start();
        for (int i = 0; i < appRow.getChildCount(); i++) {
            View c = appRow.getChildAt(i);
            if (c != item) c.animate().alpha(0.45f).setDuration(Ui.FOCUS_MS).start();
        }
        heroTitle.setText("Moviendo " + a.label);
        heroHint.setText("Usa ← → para colocarla y pulsa OK para confirmar · Atrás para cancelar");
    }

    private void moveBy(int delta) {
        int i = appRow.indexOfChild(movingItem);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= appRow.getChildCount()) return;
        final View t = movingItem.getChildAt(0);
        appRow.removeViewAt(i);
        appRow.addView(movingItem, j);
        t.requestFocus();
        keepVisible(movingItem);
    }

    /** Desplaza la fila para que la app quede entera con su margen (la primera, pegada al inicio). */
    private void keepVisible(final View item) {
        item.post(() -> {
            int left = item.getLeft() - u.px(64), right = item.getRight() + u.px(64);
            int sx = appScroll.getScrollX(), w = appScroll.getWidth();
            if (left <= u.px(64)) appScroll.smoothScrollTo(0, 0);
            else if (left < sx) appScroll.smoothScrollTo(left, 0);
            else if (right > sx + w) appScroll.smoothScrollTo(right - w, 0);
        });
    }

    private void endMove(boolean confirm) {
        if (movingItem == null) return;
        final String pkg = movingApp.pkg;
        if (confirm) {
            List<String> order = new ArrayList<>();
            for (int i = 0; i < appRow.getChildCount(); i++) order.add((String) appRow.getChildAt(i).getTag());
            for (String p : apps.pins()) if (!order.contains(p)) order.add(p); // fijadas no instaladas: al final
            apps.savePins(order);
        }
        movingItem = null;
        movingApp = null;
        fillAppRow();
        for (int i = 0; i < appRow.getChildCount(); i++) {
            View c = appRow.getChildAt(i);
            if (pkg.equals(c.getTag())) { ((ViewGroup) c).getChildAt(0).requestFocus(); break; }
        }
        if (confirm) Toast.makeText(this, "Posición guardada", Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- entradas

    private LinearLayout inputRow;
    private List<String> shownHdmi;

    private void buildInputs() {
        inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setClipChildren(false);
        fillInputs();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        lp.leftMargin = u.px(64);
        lp.bottomMargin = u.px(32);
        content.addView(inputRow, lp);
    }

    private void refreshInputs() {
        if (inputRow == null || hdmiInputs(this).equals(shownHdmi)) return;
        boolean had = inputRow.findFocus() != null;
        fillInputs();
        if (had && inputRow.getChildCount() > 0) inputRow.getChildAt(0).requestFocus();
    }

    private void fillInputs() {
        LinearLayout row = inputRow;
        row.removeAllViews();
        boolean tv = tvApp(this) != null; // un Mi Box no tiene antena ni entradas HDMI
        if (tv && st.shows("tdt")) addInput(row, "TDT", "Canales de antena", v -> openLiveTv(null));
        List<String> hdmi = hdmiInputs(this);
        shownHdmi = hdmi;
        for (int n = 0; n < hdmi.size(); n++) {
            if (!st.shows("hdmi" + Math.min(n + 1, 4))) continue;
            final String id = hdmi.get(n);
            addInput(row, "HDMI " + (n + 1), "Entrada HDMI " + (n + 1), v -> openLiveTv(id));
        }
        if (st.shows("usb") && hasUsb(this))
            addInput(row, "USB", "Fotos, vídeos y música", v -> openPackage("com.xiaomi.mitv.mediaexplorer"));
        if (st.shows("ajustes")) addInput(row, "Ajustes", "Configuración de la tele", v -> startSafe(new Intent(Settings.ACTION_SETTINGS)));
        addInput(row, "Todas las apps", "Ver y fijar aplicaciones", v -> showAllApps());
    }

    private void addInput(LinearLayout row, final String label, final String hint, View.OnClickListener click) {
        View p = u.pill(label, click);
        final View.OnFocusChangeListener base = p.getOnFocusChangeListener();
        p.setOnFocusChangeListener((v, has) -> {
            if (movingItem != null) return;
            base.onFocusChange(v, has);
            if (has) hero(label, hint);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, u.px(44));
        lp.rightMargin = u.px(10);
        row.addView(p, lp);
    }

    /** Entradas HDMI de esta tele, en orden (HDMI 1, 2, 3…). */
    static List<String> hdmiInputs(Context c) {
        List<String> out = new ArrayList<>();
        try {
            android.media.tv.TvInputManager tim = (android.media.tv.TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            if (tim != null) for (android.media.tv.TvInputInfo in : tim.getTvInputList())
                if (in.getType() == android.media.tv.TvInputInfo.TYPE_HDMI && in.getParentId() == null) out.add(in.getId());
        } catch (Exception ignored) { }
        if (out.isEmpty() && tvApp(c) != null) {
            out.add("com.mediatek.tvinput/.hdmi.HDMIInputService/HW2");
            out.add("com.mediatek.tvinput/.hdmi.HDMIInputService/HW3");
        }
        java.util.Collections.sort(out);
        return out;
    }

    static boolean hasUsb(Context c) {
        String p = "com.xiaomi.mitv.mediaexplorer";
        return c.getPackageManager().getLaunchIntentForPackage(p) != null || c.getPackageManager().getLeanbackLaunchIntentForPackage(p) != null;
    }

    static String tvApp(Context c) {
        for (String p : TV_APPS) {
            try { c.getPackageManager().getPackageInfo(p, 0); return p; } catch (Exception ignored) { }
        }
        return null;
    }

    private void openLiveTv(String inputId) {
        String pkg = tvApp(this);
        if (inputId == null) { openPackage(pkg); return; }
        Uri uri = TvContract.buildChannelUriForPassthroughInput(inputId);
        Intent[] tries = {
                new Intent(Intent.ACTION_VIEW).setDataAndType(uri, TvContract.Channels.CONTENT_ITEM_TYPE).setPackage(pkg),
                new Intent(Intent.ACTION_VIEW, uri).setPackage(pkg),
                new Intent(Intent.ACTION_VIEW).setDataAndType(uri, TvContract.Channels.CONTENT_ITEM_TYPE),
                new Intent(Intent.ACTION_VIEW, uri)
        };
        for (Intent i : tries) {
            if (i.resolveActivity(getPackageManager()) != null) { startSafe(i); return; }
        }
        openPackage(pkg);
    }

    private void openPackage(String pkg) {
        Intent i = pkg == null ? null : getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if (i == null && pkg != null) i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) { Toast.makeText(this, "No disponible", Toast.LENGTH_SHORT).show(); return; }
        startSafe(i);
    }

    private void startSafe(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- paneles

    private LinearLayout panel(String title) {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(u.px(32), u.px(28), u.px(32), u.px(32));
        android.graphics.drawable.GradientDrawable bgd = u.round(0xE6161826, 32);
        bgd.setStroke(Math.max(1, u.px(1)), 0x24FFFFFF);
        p.setBackground(bgd);
        p.setClipChildren(false);
        p.setClipToPadding(false);
        TextView t = u.text(title, 24, 700, 0xFFFFFFFF);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.bottomMargin = u.px(22);
        p.addView(t, tl);
        return p;
    }

    private void showOverlay(View panel, int width, int height) {
        closeOverlay();
        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0x8C04050C);
        overlay.setClickable(true);
        overlay.setClipChildren(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height, Gravity.CENTER);
        overlay.addView(panel, lp);
        content.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(200).start();
        panel.setTranslationY(u.px(24));
        panel.animate().translationY(0).setDuration(240).setInterpolator(Ui.EASE).start();
    }

    private void closeOverlay() {
        if (server != null) { server.shutdown(); server = null; }
        if (overlay == null) return;
        root.removeView(overlay);
        overlay = null;
        content.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    private interface Thumb { Drawable load(); }

    private FrameLayout wallpaperCell(GridLayout grid, int pos, String label, final Thumb thumb, final ImageView[] holder,
                                      View.OnClickListener click, View.OnLongClickListener longClick) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setClipChildren(false);
        final FrameLayout frame = new FrameLayout(this);
        frame.setFocusable(true);
        frame.setClickable(true);
        FrameLayout inner = new FrameLayout(this);
        inner.setBackground(u.round(0xFF2A2F48, 16));
        Ui.clipRound(inner, u.px(16));
        int g = u.px(Ui.RING_GAP);
        FrameLayout.LayoutParams il = new FrameLayout.LayoutParams(-1, -1);
        il.setMargins(g, g, g, g);
        frame.addView(inner, il);
        if (thumb != null) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            inner.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            holder[0] = iv;
        }
        cell.addView(frame, u.framed(new LinearLayout.LayoutParams(u.frameSize(250), u.frameSize(140))));
        TextView name = u.text(label, 15, 500, 0xFFFFFFFF);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
        nl.topMargin = u.px(10);
        cell.addView(name, nl);
        frame.setOnFocusChangeListener((v, has) -> {
            frame.setForeground(has ? u.ring(16) : null);
            Ui.focusScale(v, has, 1.05f);
        });
        frame.setOnClickListener(click);
        if (longClick != null) { frame.setLongClickable(true); frame.setOnLongClickListener(longClick); }
        GridLayout.LayoutParams gl = new GridLayout.LayoutParams();
        gl.rightMargin = (pos % 4 == 3) ? 0 : u.px(22);
        gl.bottomMargin = u.px(20);
        grid.addView(cell, gl);
        return frame;
    }

    private void showWallpaperPicker() {
        LinearLayout p = panel("Fondo de pantalla");
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        grid.setClipChildren(false);
        p.addView(clippedScroll(grid), new LinearLayout.LayoutParams(-1, u.px(500)));

        final List<Runnable> loaders = new ArrayList<>();
        View toFocus = null;
        int pos = 0;

        // 1) Enviar desde el móvil
        FrameLayout phone = wallpaperCell(grid, pos++, "Desde el móvil", null, null, v -> showPhonePanel(), null);
        LinearLayout pc = new LinearLayout(this);
        pc.setOrientation(LinearLayout.VERTICAL);
        pc.setGravity(Gravity.CENTER);
        ImageView pi = new ImageView(this);
        pi.setImageResource(R.drawable.ic_phone);
        pc.addView(pi, new LinearLayout.LayoutParams(u.px(40), u.px(40)));
        TextView pt = u.text("Enviar mis fotos", 15, 600, 0xFFFFFFFF);
        LinearLayout.LayoutParams ptl = new LinearLayout.LayoutParams(-2, -2);
        ptl.topMargin = u.px(10);
        pc.addView(pt, ptl);
        phone.addView(pc, new FrameLayout.LayoutParams(-1, -1));
        toFocus = phone;

        // 2) Mis fotos
        File[] fotos = PhotoServer.photos(PhotoServer.photosDir(getFilesDir()));
        for (final File f : fotos) {
            final ImageView[] h = new ImageView[1];
            final String key = "foto:" + f.getName();
            FrameLayout fr = wallpaperCell(grid, pos++, "Mi foto", () -> {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 4;
                Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                return b == null ? null : new BitmapDrawable(getResources(), b);
            }, h, v -> { closeOverlay(); applyWallpaper(key, true); }, v -> { deletePhoto(f); return true; });
            loaders.add(() -> loadThumb(h[0], f));
            if (key.equals(wpKey)) toFocus = fr;
        }

        if (fotos.length == 0) {
            TextView none = u.text("Aún no has enviado fotos. Elige «Desde el móvil» para empezar.", 16, 400, 0xB3FFFFFF);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-2, -2);
            nl.topMargin = u.px(4);
            p.addView(none, 1, nl);
        }

        showOverlay(p, u.px(1156), u.px(640));
        if (toFocus != null) toFocus.requestFocus();
        bg.execute(() -> { for (Runnable r : loaders) r.run(); });
    }

    /** Se ejecuta en segundo plano: miniatura a 1/4 de resolución. */
    private void loadThumb(final ImageView iv, File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 4;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        final Drawable d = b == null ? null : new BitmapDrawable(getResources(), b);
        if (d != null) ui.post(() -> iv.setImageDrawable(d));
    }

    private void deletePhoto(final File f) {
        new AlertDialog.Builder(this, R.style.Dialogo)
                .setTitle("¿Borrar esta foto?")
                .setMessage("Se quitará de los fondos de la tele. La foto de tu móvil no se borra.")
                .setPositiveButton("Borrar", (d, w) -> {
                    boolean wasCurrent = ("foto:" + f.getName()).equals(wpKey);
                    f.delete();
                    if (wasCurrent) {
                        File[] rest = PhotoServer.photos(PhotoServer.photosDir(getFilesDir()));
                        applyWallpaper(rest.length > 0 ? "foto:" + rest[0].getName() : "liso", true);
                    }
                    showWallpaperPicker();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void showPhonePanel() {
        String ip = PhotoServer.localIp();
        LinearLayout p = panel("Enviar fotos desde el móvil");
        if (ip == null) {
            p.addView(u.text("La tele no está conectada a la red WiFi.", 18, 400, 0xFFFFFFFF));
            showOverlay(p, u.px(980), -2);
            return;
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final ImageView qr = new ImageView(this);
        qr.setBackground(u.round(0xFFFFFFFF, 20));
        Ui.clipRound(qr, u.px(20));
        row.addView(qr, new LinearLayout.LayoutParams(u.px(300), u.px(300)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        String[] steps = {"1.  Conecta el móvil a la misma WiFi que la tele",
                "2.  Abre la cámara del móvil y apunta a este código",
                "3.  Toca el enlace, elige tus fotos y listo"};
        for (String st : steps) {
            TextView t = u.text(st, 18, 500, 0xFFFFFFFF);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
            tl.bottomMargin = u.px(18);
            col.addView(t, tl);
        }
        final TextView urlText = u.text("", 15, 400, 0xB3FFFFFF);
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(-2, -2);
        ul.topMargin = u.px(6);
        col.addView(urlText, ul);
        phoneStatus = u.text("Esperando fotos…", 18, 700, 0xFF8FE3B0);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
        sl.topMargin = u.px(26);
        col.addView(phoneStatus, sl);
        View done = u.pill("Listo", v -> closeOverlay());
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, u.px(44));
        dl.topMargin = u.px(26);
        col.addView(done, dl);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        cl.leftMargin = u.px(40);
        row.addView(col, cl);
        p.addView(row);

        showOverlay(p, u.px(980), -2);
        done.requestFocus();
        received = 0;
        server = new PhotoServer(PhotoServer.photosDir(getFilesDir()), f -> ui.post(() -> onPhotoReceived(f)));
        server.start();
        String url = "http://" + ip + ":" + PhotoServer.PORT + "/" + server.token;
        urlText.setText("o escribe en el navegador:  " + url);
        qr.setImageBitmap(qrBitmap(url, u.px(300)));
    }

    private void onPhotoReceived(File f) {
        received++;
        if (phoneStatus != null)
            phoneStatus.setText("✓  " + received + (received == 1 ? " foto recibida" : " fotos recibidas") + " · ya es tu fondo");
        applyWallpaper("foto:" + f.getName(), true);
    }

    private static Bitmap qrBitmap(String text, int sizePx) {
        QrCode q = QrCode.encode(text);
        int n = q.size + 8;
        int m = Math.max(1, sizePx / n);
        int off = (sizePx - n * m) / 2;
        Bitmap b = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFFFFFFFF);
        int[] row = new int[m];
        java.util.Arrays.fill(row, 0xFF0F1020);
        for (int y = 0; y < q.size; y++)
            for (int x = 0; x < q.size; x++)
                if (q.dark[y][x])
                    for (int k = 0; k < m; k++)
                        b.setPixels(row, 0, m, off + (x + 4) * m, off + (y + 4) * m + k, m, 1);
        return b;
    }

    private void showAllApps() {
        LinearLayout p = panel("Todas las aplicaciones");
        TextView help = u.text("Mantén pulsado OK (o pulsa Menú) sobre una app para añadirla o quitarla del inicio  ·  ● = está en el inicio", 14, 400, 0xB3FFFFFF);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-2, -2);
        hl.topMargin = -u.px(12);
        hl.bottomMargin = u.px(14);
        p.addView(help, hl);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        List<Apps.App> content = new ArrayList<>(), tools = new ArrayList<>();
        for (Apps.App a : allApps) (a.tool ? tools : content).add(a);
        View first = appSection(list, "Aplicaciones", content);
        View firstTool = appSection(list, "Herramientas de la tele", tools);
        if (first == null) first = firstTool;

        p.addView(clippedScroll(list), new LinearLayout.LayoutParams(-1, u.px(494)));
        showOverlay(p, u.px(1156), u.px(640));
        if (first != null) first.requestFocus();
    }

    /** Desplazable que no se dibuja fuera de su hueco (el marco recorta), con margen para el zoom del foco. */
    private View clippedScroll(View inner) {
        ScrollView sv = new ScrollView(this);
        sv.setClipToPadding(false);
        sv.setClipChildren(false); // el recorte lo hace el marco exterior
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(true);
        sv.setPadding(u.px(20), u.px(20), u.px(20), u.px(24));
        sv.addView(inner);
        FrameLayout frame = new FrameLayout(this);
        frame.setClipChildren(true);
        frame.setClipToPadding(true);
        frame.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return frame;
    }

    private View appSection(LinearLayout list, String title, List<Apps.App> items) {
        if (items.isEmpty()) return null;
        TextView h = u.text(title.toUpperCase(ES), 13, 700, 0x99FFFFFF);
        h.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.topMargin = list.getChildCount() == 0 ? 0 : u.px(10);
        tl.bottomMargin = u.px(12);
        list.addView(h, tl);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(5);
        grid.setClipChildren(false);
        list.addView(grid, new LinearLayout.LayoutParams(-2, -2));
        final List<String> pins = apps.pins();
        View first = null;
        for (int i = 0; i < items.size(); i++) {
            final Apps.App a = items.get(i);
            final LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setClipChildren(false);
            final FrameLayout t = tile(a, 192, 108, 16);
            t.setFocusable(true);
            t.setClickable(true);
            t.setLongClickable(true);
            cell.addView(t, u.framed(new LinearLayout.LayoutParams(u.frameSize(192), u.frameSize(108))));
            final TextView name = u.text((pins.contains(a.pkg) ? "● " : "") + a.label, 14, 500, 0xFFFFFFFF);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(u.px(192), -2);
            nl.topMargin = u.px(10);
            cell.addView(name, nl);
            t.setOnFocusChangeListener((v, has) -> {
                t.setForeground(has ? u.ring(16) : null);
                Ui.focusScale(v, has, 1.06f);
                // que se vea también el nombre de debajo, no solo el icono
                if (has) cell.post(() -> cell.requestRectangleOnScreen(
                        new android.graphics.Rect(0, -u.px(12), cell.getWidth(), cell.getHeight() + u.px(14)), false));
            });
            t.setOnClickListener(v -> { closeOverlay(); launch(a); });
            t.setOnLongClickListener(v -> {
                List<String> cur = apps.pins();
                boolean on = cur.contains(a.pkg);
                if (on) cur.remove(a.pkg); else cur.add(a.pkg);
                apps.savePins(cur);
                name.setText((on ? "" : "● ") + a.label);
                Toast.makeText(this, on ? "Quitada del inicio" : "Añadida al inicio", Toast.LENGTH_SHORT).show();
                fillAppRow();
                return true;
            });
            GridLayout.LayoutParams gl = new GridLayout.LayoutParams();
            gl.rightMargin = (i % 5 == 4) ? 0 : u.px(24);
            gl.bottomMargin = u.px(20);
            grid.addView(cell, gl);
            if (first == null) first = t;
        }
        return first;
    }

    // ---------------------------------------------------------------- reloj y tiempo

    private void tick() {
        Date now = new Date();
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        greet.setText(h < 13 ? "Buenos días" : (h < 21 ? "Buenas tardes" : "Buenas noches"));
        String d = dateFmt.format(now);
        date.setText(d.substring(0, 1).toUpperCase(ES) + d.substring(1));
        clock.setText(clockFmt.format(now));
    }

    private void refreshWeather() {
        weather.time = System.currentTimeMillis() - Weather.REFRESH_MS + 5 * 60 * 1000L; // reintento en 5 min si falla
        final boolean placeDue = place.stale();
        if (placeDue) place.time = System.currentTimeMillis() - Place.REFRESH_MS + 10 * 60 * 1000L; // evita repetir mientras busca
        bg.execute(() -> {
            if (placeDue) {
                place.resolve(this);
                place.save(prefs);
                ui.post(this::showWeather);
            }
            if (place.known() && weather.fetch(place.lat, place.lon)) {
                weather.save(prefs);
                ui.post(this::showWeather);
            }
        });
    }

    private void showWeather() {
        if (!weather.valid()) {
            weatherIcon.setImageResource(R.drawable.ic_partly);
            temp.setText("--°");
            cond.setText(place.known() ? place.name : "Buscando tu zona");
            return;
        }
        weatherIcon.setImageResource(weather.icon());
        temp.setText(weather.temp + "°");
        cond.setText(weather.label() + (st.town && !place.name.isEmpty() ? "  ·  " + place.name : ""));
    }

    // ---------------------------------------------------------------- varios

    private static boolean isInside(View v, ViewGroup parent) {
        for (Object p = v; p instanceof View; p = ((View) p).getParent()) if (p == parent) return true;
        return false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (movingItem != null) {
            int k = e.getKeyCode();
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_LEFT: if (down) moveBy(-1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: if (down) moveBy(1); return true;
                case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_MENU: return true;
                case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (down) moveOkDown = true;
                    else if (moveOkDown) endMove(true);
                    return true;
                case KeyEvent.KEYCODE_BACK: if (!down) endMove(false); return true;
                case KeyEvent.KEYCODE_HOME: endMove(false); break;
                default: return true;
            }
        }
        // Botón Menú del mando = lo mismo que mantener pulsado OK (editar, fijar o borrar).
        if (e.getKeyCode() == KeyEvent.KEYCODE_MENU) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                View f = getCurrentFocus();
                if (f != null && f.isLongClickable()) f.performLongClick();
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
}
