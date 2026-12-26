package com.hanyajasa.vcall;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/** Layar panggilan masuk (juga di atas layar kunci). Nada dering dimainkan oleh notifikasinya. */
public class PanggilanMasuk extends Activity {
    private static WeakReference<PanggilanMasuk> aktif = new WeakReference<>(null);
    private String dari;
    private boolean video;
    private String bel, tamu; // terisi bila dari bel rumah (QR)

    static boolean tampilUntuk(String dari) {
        PanggilanMasuk a = aktif.get();
        return a != null && !a.isFinishing() && dari.equals(a.dari);
    }

    static void tutup(String dari) {
        PanggilanMasuk a = aktif.get();
        if (a != null && dari.equals(a.dari)) a.runOnUiThread(a::finish);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle simpanan) {
        super.onCreate(simpanan);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!baca(getIntent())) return;
        susunLayar();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (baca(i)) susunLayar();
    }

    private boolean baca(Intent i) {
        dari = i.getStringExtra("dari");
        video = i.getBooleanExtra("video", false);
        bel = Dering.rapi(i.getStringExtra("bel"));
        tamu = Dering.rapi(i.getStringExtra("tamu"));
        if (dari == null || !dari.matches("[a-z][a-z0-9_]{2,19}")) {
            finish();
            return false;
        }
        aktif = new WeakReference<>(this);
        if ("angkat".equals(i.getStringExtra("aksi"))) {
            angkat();
            return false;
        }
        return true;
    }

    private float dp(float x) {
        return x * getResources().getDisplayMetrics().density;
    }

    private TextView teks(String s, float ukuran, int warna, boolean tebal) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(ukuran);
        t.setTextColor(warna);
        t.setGravity(Gravity.CENTER);
        if (tebal) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout tombol(String label, int warna, View.OnClickListener aksi) {
        LinearLayout k = new LinearLayout(this);
        k.setOrientation(LinearLayout.VERTICAL);
        k.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView bulat = teks(label.equals("Tolak") ? "✕" : "✆", 30, Color.WHITE, true);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(warna);
        bulat.setBackground(g);
        int s = (int) dp(72);
        k.addView(bulat, new LinearLayout.LayoutParams(s, s));
        TextView l = teks(label, 15, Color.WHITE, false);
        l.setPadding(0, (int) dp(10), 0, 0);
        k.addView(l);
        k.setOnClickListener(aksi);
        bulat.setOnClickListener(aksi);
        return k;
    }

    private void susunLayar() {
        LinearLayout akar = new LinearLayout(this);
        akar.setOrientation(LinearLayout.VERTICAL);
        akar.setGravity(Gravity.CENTER_HORIZONTAL);
        akar.setBackgroundColor(0xFF0B2E6B);
        akar.setPadding((int) dp(24), (int) dp(96), (int) dp(24), (int) dp(72));

        akar.addView(teks(getString(R.string.nama_aplikasi), 15, 0xCCFFFFFF, false));
        boolean dariBel = !bel.isEmpty();
        TextView nama = teks(dariBel ? "\uD83D\uDD14 " + bel : "@" + dari, 34, Color.WHITE, true);
        nama.setPadding(0, (int) dp(24), 0, (int) dp(8));
        akar.addView(nama);
        akar.addView(teks(dariBel ? (tamu.isEmpty() ? "Tamu" : tamu) + " menekan bel " + (video ? "video" : "suara") + "…"
                : video ? "Panggilan video masuk…" : "Panggilan suara masuk…", 17, 0xDDFFFFFF, false));

        View pengisi = new View(this);
        akar.addView(pengisi, new LinearLayout.LayoutParams(1, 0, 1f));

        LinearLayout baris = new LinearLayout(this);
        baris.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        baris.addView(tombol("Tolak", 0xFFEA3B3B, v -> tolak()), lp);
        baris.addView(tombol("Angkat", 0xFF25D366, v -> angkat()), new LinearLayout.LayoutParams(lp));
        akar.addView(baris);
        setContentView(akar);
    }

    private void tolak() {
        Dering.hentikan(this, dari);
        AksiPanggilan.tolak(dari, null);
        finish();
    }

    private void angkat() {
        Dering.hentikan(this, dari);
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.AWAL + "@" + dari + "?angkat=1"), this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && km != null && km.isKeyguardLocked()) {
            // minta buka kunci layar dulu, lalu buka percakapan dan angkat
            km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
                @Override
                public void onDismissSucceeded() {
                    startActivity(i);
                    finish();
                }

                @Override
                public void onDismissCancelled() {
                }
            });
            return;
        }
        startActivity(i);
        finish();
    }

    @Override
    protected void onDestroy() {
        if (aktif.get() == this) aktif = new WeakReference<>(null);
        super.onDestroy();
    }
}
