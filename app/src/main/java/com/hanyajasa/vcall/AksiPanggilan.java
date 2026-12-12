package com.hanyajasa.vcall;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.webkit.CookieManager;

import org.json.JSONObject;

/** Tombol "Tolak" pada notifikasi: hentikan dering dan kabari pemanggil, tanpa membuka aplikasi. */
public class AksiPanggilan extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String dari = i.getStringExtra("dari");
        if (dari == null || !dari.matches("[a-z][a-z0-9_]{2,19}")) return;
        Dering.hentikan(c, dari);
        tolak(dari, goAsync());
    }

    static void tolak(String dari, PendingResult hasil) {
        String cookie;
        try {
            cookie = CookieManager.getInstance().getCookie(MainActivity.AWAL);
        } catch (Exception e) {
            cookie = null;
        }
        final String kue = cookie;
        new Thread(() -> {
            try {
                Fcm.minta("POST", MainActivity.AWAL + "akun/tolak", new JSONObject().put("nama", dari).toString(), kue);
            } catch (Exception ignored) {
            } finally {
                if (hasil != null) hasil.finish();
            }
        }).start();
    }
}
