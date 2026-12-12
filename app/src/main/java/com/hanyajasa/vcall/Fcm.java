package com.hanyajasa.vcall;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Firebase Cloud Messaging tanpa google-services.json di repo: konfigurasi publik proyek diambil dari
 * https://vcall.hanyajasa.my.id/konfig/fcm lalu disimpan, sehingga FirebaseApp bisa disiapkan saat aplikasi mati.
 */
final class Fcm {
    private static final String PREF = "fcm";
    private static final String[] KOLOM = {"apiKey", "appId", "projectId", "senderId"};

    private Fcm() {
    }

    static void siapkan(Context c) {
        try {
            if (!FirebaseApp.getApps(c).isEmpty()) return;
            SharedPreferences p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            String api = p.getString("apiKey", null), app = p.getString("appId", null);
            if (api == null || app == null) return;
            FirebaseApp.initializeApp(c, new FirebaseOptions.Builder().setApiKey(api).setApplicationId(app)
                    .setProjectId(p.getString("projectId", null)).setGcmSenderId(p.getString("senderId", null)).build());
        } catch (Exception ignored) {
        }
    }

    /** Ambil konfigurasi (bila belum ada), siapkan Firebase, lalu simpan token HP ini. */
    static void mulai(Context c) {
        Context a = c.getApplicationContext();
        new Thread(() -> {
            try {
                JSONObject k = new JSONObject(minta("GET", MainActivity.AWAL + "konfig/fcm", null, null));
                SharedPreferences.Editor e = a.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit();
                for (String n : KOLOM) e.putString(n, k.getString(n));
                e.apply();
            } catch (Exception ignored) {
                // tanpa jaringan: pakai konfigurasi yang sudah tersimpan
            }
            new Handler(Looper.getMainLooper()).post(() -> {
                siapkan(a);
                try {
                    if (FirebaseApp.getApps(a).isEmpty()) return;
                    FirebaseMessaging.getInstance().getToken().addOnSuccessListener(t -> simpanToken(a, t));
                } catch (Exception ignored) {
                }
            });
        }).start();
    }

    static void simpanToken(Context c, String t) {
        if (t != null) c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString("token", t).apply();
    }

    static String token(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("token", "");
    }

    /** Permintaan HTTPS ke situs VCall; isi JSON bila badan tidak null. */
    static String minta(String metode, String alamat, String badan, String cookie) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(alamat).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(15000);
        h.setRequestMethod(metode);
        h.setRequestProperty("User-Agent", "HanyaJasaVCall/" + BuildConfig.VERSION_NAME);
        if (cookie != null) h.setRequestProperty("Cookie", cookie);
        if (badan != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            h.setRequestProperty("Origin", "https://" + MainActivity.HOST);
            try (OutputStream o = h.getOutputStream()) {
                o.write(badan.getBytes(StandardCharsets.UTF_8));
            }
        }
        try (InputStream in = h.getResponseCode() < 400 ? h.getInputStream() : h.getErrorStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while (in != null && (n = in.read(buf)) > 0 && b.size() < 65536) b.write(buf, 0, n);
            if (h.getResponseCode() >= 400) throw new Exception("HTTP " + h.getResponseCode());
            return b.toString("UTF-8");
        } finally {
            h.disconnect();
        }
    }
}
