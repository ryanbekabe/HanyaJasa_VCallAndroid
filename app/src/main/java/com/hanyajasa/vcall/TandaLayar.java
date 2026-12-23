package com.hanyajasa.vcall;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Tanda dari penonton (titik & coretan) di atas aplikasi apa pun selama layar dibagikan.
 * Jendelanya tembus sentuhan dan hanya ada selama masih ada tanda yang terlihat. Semua metode di utas utama.
 */
final class TandaLayar extends View {

    private static final float SKALA = 10000f; // sama dengan tanda.js
    private static final int PUDAR_MS = 800, MAKS_TANDA = 80, MAKS_ANGKA = 200, MAKS_ANGKA_GARIS = 4000;

    private static final class Tanda {
        boolean titik;
        String kunci;
        int warna;
        long waktu;
        final List<Float> p = new ArrayList<>();

        int umur() {
            return titik ? 3000 : 5000;
        }
    }

    private final WindowManager jendela;
    private final List<Tanda> daftar = new ArrayList<>();
    private final Paint kuas = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DisplayMetrics ukuran = new DisplayMetrics();
    private final int[] letak = new int[2];
    private boolean terpasang = false;

    TandaLayar(Context c) {
        super(c);
        jendela = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        kuas.setStyle(Paint.Style.STROKE);
        kuas.setStrokeCap(Paint.Cap.ROUND);
        kuas.setStrokeJoin(Paint.Join.ROUND);
    }

    static boolean diizinkan(Context c) {
        return Settings.canDrawOverlays(c);
    }

    /** {"j":"t"|"g","id":n,"p":[x,y,…],"dari":"…","warna":"#rrggbb"} — sudah diperiksa tanda.js, diperiksa lagi di sini. */
    void tambah(String json) {
        if (!diizinkan(getContext())) return;
        try {
            JSONObject o = new JSONObject(json);
            JSONArray p = o.getJSONArray("p");
            int n = Math.min(p.length(), MAKS_ANGKA) & ~1;
            if (n < 2) return;
            boolean titik = "t".equals(o.getString("j"));
            String kunci = o.optString("dari") + ":" + o.optLong("id");
            Tanda t = null;
            if (!titik) {
                for (Tanda x : daftar) if (!x.titik && x.kunci.equals(kunci)) t = x;
            }
            if (t == null) {
                t = new Tanda();
                t.titik = titik;
                t.kunci = kunci;
                t.warna = Color.parseColor(o.optString("warna", "#e53935"));
                if (daftar.size() >= MAKS_TANDA) daftar.remove(0);
                daftar.add(t);
            }
            for (int i = 0; i < n && t.p.size() < MAKS_ANGKA_GARIS; i++) {
                t.p.add(Math.max(0f, Math.min(1f, (float) p.getDouble(i) / SKALA)));
            }
            t.waktu = SystemClock.uptimeMillis();
        } catch (JSONException | IllegalArgumentException e) {
            return; // bentuk tidak dikenal: abaikan
        }
        pasang();
        invalidate();
    }

    @SuppressWarnings("deprecation")
    private void pasang() {
        if (terpasang) return;
        getDisplayAsli().getRealMetrics(ukuran);
        WindowManager.LayoutParams a = new WindowManager.LayoutParams(ukuran.widthPixels, ukuran.heightPixels,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        a.gravity = Gravity.TOP | Gravity.LEFT;
        a.alpha = 0.8f; // Android 12+ hanya meneruskan sentuhan ke aplikasi di bawahnya bila paling pekat 0,8
        if (Build.VERSION.SDK_INT >= 28) a.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        if (Build.VERSION.SDK_INT >= 30) a.setFitInsetsTypes(0);
        try {
            jendela.addView(this, a);
            terpasang = true;
        } catch (RuntimeException e) { // izin dicabut di saat bersamaan
            Log.w("VCallTanda", "tanda tidak bisa ditampilkan", e);
            daftar.clear();
        }
    }

    @SuppressWarnings("deprecation")
    private android.view.Display getDisplayAsli() {
        return jendela.getDefaultDisplay();
    }

    void lepas() {
        daftar.clear();
        if (!terpasang) return;
        terpasang = false;
        jendela.removeView(this);
    }

    @Override
    protected void onDraw(Canvas c) {
        long kini = SystemClock.uptimeMillis();
        for (Iterator<Tanda> i = daftar.iterator(); i.hasNext(); ) {
            Tanda t = i.next();
            if (kini - t.waktu >= t.umur() + PUDAR_MS) i.remove();
        }
        if (daftar.isEmpty()) {
            post(() -> {
                if (daftar.isEmpty()) lepas();
            });
            return;
        }
        // posisi relatif terhadap seluruh layar, walau sistem menggeser jendela (poni kamera, bilah status)
        getDisplayAsli().getRealMetrics(ukuran);
        getLocationOnScreen(letak);
        c.translate(-letak[0], -letak[1]);
        float d = ukuran.density;
        for (Tanda t : daftar) {
            long umur = kini - t.waktu;
            int pekat = (int) (255 * Math.max(0f, Math.min(1f, (t.umur() + PUDAR_MS - umur) / (float) PUDAR_MS)));
            Path jalur = new Path();
            float x = t.p.get(0) * ukuran.widthPixels, y = t.p.get(1) * ukuran.heightPixels;
            if (t.titik) {
                jalur.addCircle(x, y, (22 + 8 * (float) Math.abs(Math.sin(umur / 250.0))) * d, Path.Direction.CW);
                jalur.addCircle(x, y, 3 * d, Path.Direction.CW);
            } else {
                jalur.moveTo(x, y);
                for (int i = 2; i + 1 < t.p.size(); i += 2) jalur.lineTo(t.p.get(i) * ukuran.widthPixels, t.p.get(i + 1) * ukuran.heightPixels);
            }
            goreskan(c, jalur, Color.WHITE, 8 * d, pekat); // tepi putih: terbaca di latar apa pun
            goreskan(c, jalur, t.warna, 5 * d, pekat);
        }
        postInvalidateDelayed(50);
    }

    private void goreskan(Canvas c, Path jalur, int warna, float tebal, int pekat) {
        kuas.setColor(warna);
        kuas.setAlpha(pekat);
        kuas.setStrokeWidth(tebal);
        c.drawPath(jalur, kuas);
    }
}
