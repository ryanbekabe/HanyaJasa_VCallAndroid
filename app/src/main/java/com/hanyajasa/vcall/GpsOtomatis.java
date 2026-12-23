package com.hanyajasa.vcall;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import java.util.Map;

/**
 * Titik GPS lewat perintah bertoken saat aplikasi ditutup. Push "gps-minta" membuka percakapan peminta, lalu
 * halaman VCall yang membaca GPS dan mengirimnya; jadi selalu terlihat dan tidak perlu izin lokasi latar belakang.
 * Mati secara bawaan; setelan (aktif + token) disalin halaman lewat VCallAndroid.aturGpsOtomatis.
 */
final class GpsOtomatis {
    private static final String PREF = "gps";
    private static final int ID_NOTIF = 0x0A7B;

    private GpsOtomatis() {
    }

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static void atur(Context c, boolean aktif, String token) {
        p(c).edit().putBoolean("aktif", aktif && token != null && token.length() >= 6)
                .putString("token", token == null ? "" : token).apply();
    }

    @SuppressWarnings("deprecation")
    static void terima(Context c, String dari, Map<String, String> d) {
        // halaman yang terlihat, atau yang sedang dalam panggilan, menanganinya sendiri lewat sambungannya
        if (MainActivity.didepan || MainActivity.sedangPanggilan) return;
        SharedPreferences s = p(c);
        String tok = s.getString("token", "");
        if (!s.getBoolean("aktif", false) || tok.isEmpty() || !tok.equals(d.get("gps_token"))) return;
        long sisa;
        try {
            sisa = Long.parseLong(d.get("gps_sampai")) - System.currentTimeMillis();
        } catch (NumberFormatException e) {
            return;
        }
        if (sisa <= 0) return;

        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.AWAL + "@" + dari), c, MainActivity.class)
                .putExtra(AngkatOtomatis.EKSTRA_OTO, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, ID_NOTIF, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = (Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, Dering.KANAL_PANGGILAN) : new Notification.Builder(c))
                .setSmallIcon(R.drawable.notif).setColor(0xFF1D5FD1)
                .setContentTitle("Kirim lokasi ke @" + dari)
                .setContentText("Diminta lewat perintah bertoken. Ketuk bila VCall belum terbuka.")
                .setPriority(Notification.PRIORITY_MAX)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setFullScreenIntent(pi, true);
        if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(sisa);
        Dering.siapkanKanal(c);
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(ID_NOTIF, b.build());
        try {
            c.startActivity(i); // berhasil bila Android mengizinkan; bila tidak, lewat notifikasi di atas
        } catch (Exception ignored) {
        }
    }

    static void tutupNotif(Context c) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(ID_NOTIF);
    }
}
