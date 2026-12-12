package com.hanyajasa.vcall;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;

/** Notifikasi panggilan masuk yang berdering terus seperti telepon, panggilan tak terjawab, dan pesan. */
final class Dering {
    static final String KANAL_PANGGILAN = "panggilan";
    static final String KANAL_PESAN = "pesan";
    static final String KANAL_TAK_TERJAWAB = "tak_terjawab";
    private static final long[] GETAR = {0, 800, 600, 800, 600, 800, 600};
    private static final int BATAS_DERING_MS = 45000;

    private Dering() {
    }

    static int idPanggilan(String dari) {
        return ("panggil:" + dari).hashCode();
    }

    private static NotificationManager nm(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    static void siapkanKanal(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager n = nm(c);
        NotificationChannel p = new NotificationChannel(KANAL_PANGGILAN, "Panggilan masuk", NotificationManager.IMPORTANCE_HIGH);
        p.setSound(Settings.System.DEFAULT_RINGTONE_URI, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        p.enableVibration(true);
        p.setVibrationPattern(GETAR);
        p.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        p.setBypassDnd(false);
        n.createNotificationChannel(p);
        n.createNotificationChannel(new NotificationChannel(KANAL_PESAN, "Pesan", NotificationManager.IMPORTANCE_HIGH));
        n.createNotificationChannel(new NotificationChannel(KANAL_TAK_TERJAWAB, "Panggilan tak terjawab", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static Notification.Builder pembuat(Context c, String kanal) {
        siapkanKanal(c);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, kanal) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.notif).setColor(0xFF1D5FD1).setShowWhen(true);
        return b;
    }

    private static PendingIntent bukaSitus(Context c, String jalur, int kode) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.AWAL + jalur), c, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, kode, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent layarPanggilan(Context c, String dari, boolean video, String aksi, int kode) {
        Intent i = new Intent(c, PanggilanMasuk.class)
                .putExtra("dari", dari).putExtra("video", video).putExtra("aksi", aksi)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        return PendingIntent.getActivity(c, kode, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @SuppressWarnings("deprecation")
    static void panggilanMasuk(Context c, String dari, boolean video) {
        int id = idPanggilan(dari);
        PendingIntent penuh = layarPanggilan(c, dari, video, "", id);
        Intent tolak = new Intent(c, AksiPanggilan.class).putExtra("dari", dari);
        Notification.Builder b = pembuat(c, KANAL_PANGGILAN)
                .setContentTitle((video ? "Panggilan video" : "Panggilan suara") + " masuk")
                .setContentText("@" + dari + " memanggil Anda")
                .setCategory(Notification.CATEGORY_CALL)
                .setPriority(Notification.PRIORITY_MAX)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(true)
                .setContentIntent(penuh)
                .setFullScreenIntent(penuh, true)
                .addAction(new Notification.Action.Builder(null, "Tolak",
                        PendingIntent.getBroadcast(c, id, tolak, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build())
                .addAction(new Notification.Action.Builder(null, "Angkat", layarPanggilan(c, dari, video, "angkat", id + 1)).build());
        if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(BATAS_DERING_MS);
        else b.setSound(Settings.System.DEFAULT_RINGTONE_URI, AudioManager.STREAM_RING).setVibrate(GETAR);
        Notification n = b.build();
        n.flags |= Notification.FLAG_INSISTENT; // nada dering diulang sampai notifikasi dijawab/dihapus
        nm(c).notify(id, n);
    }

    static boolean sedangBerdering(Context c, String dari) {
        if (Build.VERSION.SDK_INT < 23) return false;
        for (StatusBarNotification s : nm(c).getActiveNotifications()) {
            if (s.getId() == idPanggilan(dari)) return true;
        }
        return PanggilanMasuk.tampilUntuk(dari);
    }

    static void hentikan(Context c, String dari) {
        nm(c).cancel(idPanggilan(dari));
        PanggilanMasuk.tutup(dari);
    }

    static void batal(Context c, String dari, boolean diangkat) {
        boolean tadi = sedangBerdering(c, dari);
        hentikan(c, dari);
        if (diangkat || !tadi) return;
        nm(c).notify(("tak:" + dari).hashCode(), pembuat(c, KANAL_TAK_TERJAWAB)
                .setContentTitle("Panggilan tak terjawab")
                .setContentText("dari @" + dari)
                .setCategory(Notification.CATEGORY_MISSED_CALL)
                .setAutoCancel(true)
                .setContentIntent(bukaSitus(c, "@" + dari, ("tak:" + dari).hashCode()))
                .build());
    }

    static void pesan(Context c, String dari, String cuplik) {
        int id = ("pesan:" + dari).hashCode();
        nm(c).notify(id, pembuat(c, KANAL_PESAN)
                .setContentTitle("Pesan dari @" + dari)
                .setContentText(cuplik == null ? "" : cuplik)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setContentIntent(bukaSitus(c, "@" + dari, id))
                .build());
    }
}
