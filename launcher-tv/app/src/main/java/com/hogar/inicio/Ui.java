package com.hogar.inicio;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.widget.TextView;

/** Utilidades de interfaz: medidas escaladas a 1280x720, textos, fondos y animación de foco. */
final class Ui {
    /** Curva suave de salida (como en Apple TV). */
    static final Interpolator EASE = new android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f);
    /** Duración base; el sistema la acorta a la mitad (animaciones a 0.5x), así que quedan unos 130 ms. */
    static final int FOCUS_MS = 260;
    /** Hueco entre el icono y el marco blanco de selección. */
    static final float RING_GAP = 5;

    final Context ctx;
    final float s;
    /** Color de lo seleccionado. */
    int accent = 0xFFFFFFFF;
    String family = "sans-serif";
    float textScale = 1f;

    Ui(Context ctx, float scale) { this.ctx = ctx; this.s = scale; }

    int px(float v) { return Math.round(v * s); }

    /** Solo grosores que existen de verdad en la tele (normal, medio y negrita): así Android no "engorda" la letra. */
    Typeface font(int weight) {
        if (weight >= 650) return Typeface.create(family, Typeface.BOLD);
        if (weight >= 450 && family.equals("sans-serif")) return Typeface.create("sans-serif-medium", Typeface.NORMAL);
        return Typeface.create(family, Typeface.NORMAL);
    }

    TextView text(String t, float size, int weight, int color) {
        TextView v = new TextView(ctx);
        v.setText(t);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s * textScale);
        v.setTypeface(font(weight));
        v.setTextColor(color);
        v.setIncludeFontPadding(false);
        v.setPaintFlags(v.getPaintFlags() | android.graphics.Paint.SUBPIXEL_TEXT_FLAG | android.graphics.Paint.ANTI_ALIAS_FLAG);
        v.setSingleLine(true);
        return v;
    }

    void shadow(TextView v) { v.setShadowLayer(px(10), 0, px(1), 0x4D000000); }

    /** Sombra corta y nítida para textos pequeños sobre la foto de fondo. */
    void smallShadow(TextView v) { v.setShadowLayer(Math.max(1, px(2.5f)), 0, Math.max(1, px(1)), 0x80000000); }

    GradientDrawable round(int fill, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(px(radius));
        return d;
    }

    GradientDrawable glass(float radius) {
        GradientDrawable d = round(0x1FFFFFFF, radius);
        d.setStroke(Math.max(1, px(1)), 0x38FFFFFF);
        return d;
    }

    /** Marco de selección: blanco, separado del icono por un pequeño hueco (no se recorta con las esquinas). */
    android.graphics.drawable.Drawable ring(float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0x00000000);
        d.setCornerRadius(px(radius + RING_GAP));
        d.setStroke(px(3), accent);
        return d;
    }

    /** Medidas de un icono con marco: el marco sobresale RING_GAP por cada lado sin mover nada. */
    <T extends android.view.ViewGroup.MarginLayoutParams> T framed(T lp) {
        int g = px(RING_GAP);
        lp.setMargins(lp.leftMargin - g, lp.topMargin - g, lp.rightMargin - g, lp.bottomMargin - g);
        return lp;
    }

    int frameSize(float v) { return px(v) + 2 * px(RING_GAP); }

    static void clipRound(View v, final float radiusPx) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radiusPx);
            }
        });
        v.setClipToOutline(true);
    }

    static void focusScale(View v, boolean on, float scale) {
        float t = on ? scale : 1f;
        v.animate().scaleX(t).scaleY(t).setDuration(FOCUS_MS).setInterpolator(EASE).start();
    }

    View pill(String label, View.OnClickListener click) {
        TextView v = text(label, 14, 600, 0xFFFFFFFF);
        v.setGravity(Gravity.CENTER);
        v.setPadding(px(20), 0, px(20), 0);
        v.setFocusable(true);
        v.setClickable(true);
        v.setBackground(glass(22));
        v.setOnClickListener(click);
        v.setOnFocusChangeListener((view, has) -> {
            TextView tv = (TextView) view;
            tv.setBackground(has ? round(accent, 22) : glass(22));
            tv.setTextColor(has ? 0xFF0B0D12 : 0xFFFFFFFF);
            focusScale(view, has, 1.06f);
        });
        return v;
    }
}
