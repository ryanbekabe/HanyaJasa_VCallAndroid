package com.hanyajasa.vcall;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.webkit.CookieManager;

import org.json.JSONObject;

import java.util.Map;

/**
 * Angkat-otomatis jarak jauh saat aplikasi ditutup, dan penghentian dering bila pemanggil menutup.
 * Setelan (aktif + token) disalin halaman VCall lewat VCallAndroid.aturAngkatOtomatis; jadwal dan token
 * pengirim ikut dalam push "panggilan" dari server, lalu dicocokkan di HP ini.
 */
final class AngkatOtomatis {
    private static final String PREF = "angkat";
    static final String EKSTRA_OTO = "angkat_oto";
    private static final int ID_NOTIF = 0x0A7A;

    private AngkatOtomatis() {
    }

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static void atur(Context c, boolean aktif, String token) {
        p(c).edit().putBoolean("aktif", aktif && token != null && token.length() >= 6)
                .putString("token", token == null ? "" : token).apply();
    }

    private static long angka(String s) {
        try {
            return s == null ? 0 : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** true bila push panggilan membawa jadwal dengan token yang cocok dan waktunya sedang berlaku. */
    static boolean berlaku(Context c, Map<String, String> d) {
        SharedPreferences s = p(c);
        String tok = s.getString("token", "");
        if (!s.getBoolean("aktif", false) || tok.isEmpty() || !tok.equals(d.get("angkat_token"))) return false;
        long kini = System.currentTimeMillis(), mulai = angka(d.get("angkat_mulai")), sampai = angka(d.get("angkat_sampai"));
        return sampai > mulai && kini >= mulai - 60000 && kini <= sampai; // toleransi 1 menit, sama dengan halaman
    }

    /** Buka percakapan dan angkat. Bila Android menahan pembukaan dari latar, notifikasi layar penuh membukanya. */
    @SuppressWarnings("deprecation")
    static void angkat(Context c, String dari, boolean video) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.AWAL + "@" + dari + "?angkat=1"), c, MainActivity.class)
                .putExtra(EKSTRA_OTO, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, ID_NOTIF, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = (Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, Dering.KANAL_PANGGILAN) : new Notification.Builder(c))
                .setSmallIcon(R.drawable.notif).setColor(0xFF1D5FD1)
                .setContentTitle((video ? "Panggilan video" : "Panggilan suara") + " diangkat otomatis")
                .setContentText("dari @" + dari + " (sesuai jadwal angkat-otomatis)")
                .setCategory(Notification.CATEGORY_CALL)
                .setPriority(Notification.PRIORITY_MAX)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true);
        if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(30000);
        Dering.siapkanKanal(c);
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(ID_NOTIF, b.build());
        try {
            c.startActivity(i); // berhasil bila Android mengizinkan (mis. layar menyala & izin tampil di atas aplikasi lain)
        } catch (Exception ignored) {
        }
    }

    static void tutupNotif(Context c) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(ID_NOTIF);
    }

    // ---- urutan push: abaikan "panggilan" yang tiba setelah "panggilan-batal" ----
    static void catatBatal(Context c, String dari, String waktu) {
        long w = angka(waktu);
        if (w > 0) p(c).edit().putLong("batal:" + dari, w).apply();
    }

    static boolean sudahDibatalkan(Context c, String dari, String waktu) {
        long w = angka(waktu);
        return w > 0 && p(c).getLong("batal:" + dari, 0) >= w;
    }

    /**
     * Selama berdering, tanyakan server apakah pemanggil masih memanggil (tiap 3 detik, maks. 45 detik).
     * Cadangan bila push "panggilan-batal" terlambat atau hilang.
     */
    static void pantauBatal(Context c, String dari) {
        Context a = c.getApplicationContext();
        new Thread(() -> {
            String kue;
            try {
                kue = CookieManager.getInstance().getCookie(MainActivity.AWAL);
            } catch (Exception e) {
                kue = null;
            }
            if (kue == null) return;
            long batas = System.currentTimeMillis() + 45000;
            while (System.currentTimeMillis() < batas) {
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    return;
                }
                if (!Dering.sedangBerdering(a, dari)) return; // sudah diangkat/ditolak/dibatalkan
                try {
                    JSONObject j = new JSONObject(Fcm.minta("GET", MainActivity.AWAL + "panggilan/status?dari=" + dari, null, kue));
                    if (!j.optBoolean("aktif", true)) {
                        Dering.batal(a, dari, false);
                        return;
                    }
                } catch (Exception e) {
                    if (String.valueOf(e.getMessage()).contains("HTTP 4")) return; // sesi tidak sah: berhenti
                }
            }
        }).start();
    }
}
