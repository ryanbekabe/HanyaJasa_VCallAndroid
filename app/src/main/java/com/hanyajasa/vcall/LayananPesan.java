package com.hanyajasa.vcall;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/** Pesan FCM dari server VCall: panggilan masuk, panggilan batal/diangkat, dan pesan baru. */
public class LayananPesan extends FirebaseMessagingService {
    @Override
    public void onNewToken(String t) {
        Fcm.simpanToken(this, t); // dikirim ke server oleh halaman saat aplikasi dibuka berikutnya
    }

    @Override
    public void onMessageReceived(RemoteMessage m) {
        Map<String, String> d = m.getData();
        String tipe = d.get("tipe"), dari = d.get("dari");
        if (tipe == null || dari == null || !dari.matches("[a-z][a-z0-9_]{2,19}")) return;
        switch (tipe) {
            case "panggilan": {
                // aplikasi sedang di depan: halaman VCall sudah berdering sendiri
                if (MainActivity.didepan) break;
                // push batal sudah lebih dulu tiba (urutan push tidak dijamin): jangan berdering
                if (AngkatOtomatis.sudahDibatalkan(this, dari, d.get("waktu"))) break;
                boolean video = "true".equals(d.get("video"));
                if (AngkatOtomatis.berlaku(this, d)) {
                    AngkatOtomatis.angkat(this, dari, video);
                    break;
                }
                Dering.panggilanMasuk(this, dari, video, d.get("bel"), d.get("tamu"));
                AngkatOtomatis.pantauBatal(this, dari);
                break;
            }
            case "panggilan-batal":
                AngkatOtomatis.catatBatal(this, dari, d.get("waktu"));
                AngkatOtomatis.tutupNotif(this);
                Dering.batal(this, dari, "true".equals(d.get("diangkat")));
                break;
            case "gps-minta":
                GpsOtomatis.terima(this, dari, d);
                break;
            case "pemberitahuan":
                if (!MainActivity.didepan) Dering.pesan(this, dari, d.get("cuplik"));
                break;
            default:
        }
    }
}
