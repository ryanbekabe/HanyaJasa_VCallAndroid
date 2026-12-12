package com.hanyajasa.vcall;

import android.app.Application;

/** Menyiapkan Firebase sedini mungkin, termasuk saat proses dibangunkan oleh pesan FCM. */
public class Aplikasi extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Fcm.siapkan(this);
    }
}
