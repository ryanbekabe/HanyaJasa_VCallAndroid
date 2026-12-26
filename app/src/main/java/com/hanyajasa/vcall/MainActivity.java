package com.hanyajasa.vcall;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.List;

/**
 * HanyaJasa VCall: WebView yang membuka situs VCall (VCALL_HOST di build.gradle) dan menambahkan satu hal yang tidak bisa
 * dilakukan browser — memilih keluaran suara panggilan: speaker biasa (telinga) atau pengeras suara.
 * Halaman web memanggil jembatan JavaScript "VCallAndroid".
 */
public class MainActivity extends Activity {

    static final String HOST = BuildConfig.SITUS_HOST;
    static final String AWAL = "https://" + HOST + "/";
    static final int KODE_IZIN_MIK = 7;
    static final int KODE_PILIH_BERKAS = 8;
    static final int KODE_IZIN_SIMPAN = 9;
    static final int KODE_IZIN_NOTIF = 10;
    static final int KODE_LAYAR = 12;
    static final int KODE_IZIN_LOKASI = 11;
    // permintaan lokasi dari halaman yang menunggu izin Android
    private String asalLokasi;
    private GeolocationPermissions.Callback cbLokasi;
    /** true selama aplikasi terlihat: panggilan masuk ditangani halaman, bukan notifikasi. */
    static volatile boolean didepan = false;
    /** true selama panggilan berjalan, juga saat aplikasi di latar: halaman tidak boleh diganti. */
    static volatile boolean sedangPanggilan = false;

    private WebView web;
    private AudioManager audio;
    private PowerManager.WakeLock kunciJarak;
    private final Handler utama = new Handler(Looper.getMainLooper());
    private PermissionRequest permintaanTertunda;
    private ValueCallback<Uri[]> pilihanBerkas;

    private boolean dalamPanggilan = false;
    private boolean modeTelinga = true;
    private boolean berbagiLayar = false;

    @Override
    protected void onCreate(Bundle simpanan) {
        super.onCreate(simpanan);
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            kunciJarak = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "vcall:jarak");
        }
        // Tombol volume mengatur volume panggilan, bukan volume media
        setVolumeControlStream(AudioManager.STREAM_VOICE_CALL);

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(true);
        s.setUserAgentString(s.getUserAgentString() + " HanyaJasaVCall/" + BuildConfig.VERSION_NAME);
        web.addJavascriptInterface(new Jembatan(), "VCallAndroid");

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                utama.post(() -> tanganiIzin(r));
            }

            // halaman hendak ditinggalkan saat panggilan berjalan (tautan, notifikasi, muat ulang)
            @Override
            public boolean onJsBeforeUnload(WebView v, String alamat, String pesan, android.webkit.JsResult r) {
                tanyaAkhiri(r::confirm, r::cancel);
                return true;
            }

            // navigator.geolocation (tombol "Lokasi" di pesan): hanya untuk situs VCall sendiri
            @Override
            public void onGeolocationPermissionsShowPrompt(String asal, GeolocationPermissions.Callback cb) {
                Uri u = Uri.parse(asal);
                if (!"https".equals(u.getScheme()) || !HOST.equals(u.getHost())) { cb.invoke(asal, false, false); return; }
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    cb.invoke(asal, true, false);
                    return;
                }
                asalLokasi = asal; cbLokasi = cb;
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, KODE_IZIN_LOKASI);
            }

            // <input type="file"> untuk lampiran pesan
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pilihanBerkas != null) pilihanBerkas.onReceiveValue(null);
                pilihanBerkas = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(Intent.createChooser(i, "Pilih lampiran"), KODE_PILIH_BERKAS);
                } catch (ActivityNotFoundException e) {
                    pilihanBerkas = null;
                    return false;
                }
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("https".equals(u.getScheme()) && HOST.equals(u.getHost())) return false;
                bukaLuar(u); // WhatsApp, hanyajasa.com, dll. dibuka di aplikasi lain
                return true;
            }

            // halaman panggilan ditinggalkan/dimuat ulang: rekaman layar tidak boleh tertinggal
            @Override
            public void onPageStarted(WebView v, String alamat, android.graphics.Bitmap ikon) {
                hentikanLayar();
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) v.loadUrl("file:///android_asset/offline.html#" + AWAL);
            }
        });

        if (Build.VERSION.SDK_INT >= 31) {
            // Chromium bisa memindah suara ke pengeras saat WebRTC mulai; kembalikan ke pilihan pengguna.
            audio.addOnCommunicationDeviceChangedListener(getMainExecutor(), d -> {
                if (dalamPanggilan) utama.postDelayed(this::terapkanSpeaker, 150);
            });
        }

        LayarBersama.pendengar = pendengarLayar;
        tampilDiAtasKunci(getIntent());
        web.loadUrl(alamatDari(getIntent()));
        Pembaruan.cekOtomatis(this); // paling sering sekali sehari, diam bila sudah terbaru
        Dering.siapkanKanal(this);
        Fcm.mulai(this);
        mintaIzinNotifikasi();
    }

    /** Android 13+: izin notifikasi; Android 14+: izin layar penuh agar panggilan tampil di atas layar kunci. */
    private void mintaIzinNotifikasi() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, KODE_IZIN_NOTIF);
            return;
        }
        if (Build.VERSION.SDK_INT >= 34) {
            android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
            android.content.SharedPreferences p = getSharedPreferences("fcm", MODE_PRIVATE);
            if (nm != null && !nm.canUseFullScreenIntent() && !p.getBoolean("sudah_tanya_layar_penuh", false)) {
                p.edit().putBoolean("sudah_tanya_layar_penuh", true).apply();
                new android.app.AlertDialog.Builder(this)
                        .setTitle("Tampilkan panggilan di layar penuh")
                        .setMessage("Agar panggilan masuk tampil di layar penuh walau HP terkunci (seperti telepon biasa), izinkan VCall menampilkan notifikasi layar penuh.")
                        .setPositiveButton("Buka pengaturan", (d, w) -> {
                            try {
                                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                        Uri.parse("package:" + getPackageName())));
                            } catch (ActivityNotFoundException ignored) {
                            }
                        })
                        .setNegativeButton("Nanti", null)
                        .show();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        didepan = true;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        tampilDiAtasKunci(i);
        if (i != null && i.getData() != null) web.loadUrl(alamatDari(i));
    }

    /** Angkat-otomatis: tampil di atas layar kunci & nyalakan layar hanya selama panggilan itu. */
    private boolean diAtasKunci = false;

    @SuppressWarnings("deprecation")
    private void tampilDiAtasKunci(Intent i) {
        if (i == null || !i.getBooleanExtra(AngkatOtomatis.EKSTRA_OTO, false)) return;
        i.removeExtra(AngkatOtomatis.EKSTRA_OTO);
        AngkatOtomatis.tutupNotif(this);
        GpsOtomatis.tutupNotif(this);
        diAtasKunci = true;
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        // panggilan tidak jadi tersambung: jangan biarkan aplikasi tetap terbuka di atas layar kunci
        utama.postDelayed(() -> { if (!dalamPanggilan) lepasDariAtasKunci(); }, 60000);
    }

    @SuppressWarnings("deprecation")
    private void lepasDariAtasKunci() {
        if (!diAtasKunci) return;
        diAtasKunci = false;
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(false);
            setTurnScreenOn(false);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
    }

    private String alamatDari(Intent i) {
        Uri u = i == null ? null : i.getData();
        if (u != null && "https".equals(u.getScheme()) && HOST.equals(u.getHost())) return u.toString();
        return AWAL;
    }

    private void bukaLuar(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (ActivityNotFoundException ignored) {
        }
    }

    @Override
    protected void onActivityResult(int kode, int hasil, Intent data) {
        super.onActivityResult(kode, hasil, data);
        if (kode == KODE_LAYAR) {
            if (hasil == RESULT_OK && data != null && dalamPanggilan) {
                berbagiLayar = true;
                aturKunciJarak();
                LayarBersama.mulai(this, hasil, data);
            } else {
                pendengarLayar.kejadian("batal");
            }
            return;
        }
        if (kode != KODE_PILIH_BERKAS || pilihanBerkas == null) return;
        Uri[] dipilih = null;
        if (hasil == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                dipilih = new Uri[data.getClipData().getItemCount()];
                for (int i = 0; i < dipilih.length; i++) dipilih[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data.getData() != null) {
                dipilih = new Uri[]{data.getData()};
            }
        }
        pilihanBerkas.onReceiveValue(dipilih);
        pilihanBerkas = null;
    }

    // ---- izin mikrofon & kamera ----

    private void tanganiIzin(PermissionRequest r) {
        Uri asal = r.getOrigin();
        java.util.ArrayList<String> sumber = new java.util.ArrayList<>();
        java.util.ArrayList<String> izinAndroid = new java.util.ArrayList<>();
        for (String x : r.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x)) {
                sumber.add(x);
                izinAndroid.add(Manifest.permission.RECORD_AUDIO);
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x)) {
                sumber.add(x);
                izinAndroid.add(Manifest.permission.CAMERA);
            }
        }
        if (asal == null || !HOST.equals(asal.getHost()) || sumber.isEmpty()) {
            r.deny();
            return;
        }
        java.util.ArrayList<String> kurang = new java.util.ArrayList<>();
        for (String i : izinAndroid) {
            if (checkSelfPermission(i) != PackageManager.PERMISSION_GRANTED) kurang.add(i);
        }
        if (kurang.isEmpty()) {
            r.grant(sumber.toArray(new String[0]));
        } else {
            if (permintaanTertunda != null) permintaanTertunda.deny();
            permintaanTertunda = r;
            requestPermissions(kurang.toArray(new String[0]), KODE_IZIN_MIK);
        }
    }

    @Override
    public void onRequestPermissionsResult(int kode, String[] izin, int[] hasil) {
        super.onRequestPermissionsResult(kode, izin, hasil);
        if (kode == KODE_IZIN_LOKASI) {
            boolean boleh = false;
            for (int h : hasil) if (h == PackageManager.PERMISSION_GRANTED) boleh = true;
            if (cbLokasi != null) cbLokasi.invoke(asalLokasi, boleh, false);
            cbLokasi = null; asalLokasi = null;
            return;
        }
        if (kode == KODE_IZIN_NOTIF) {
            mintaIzinNotifikasi(); // lanjut ke izin layar penuh (Android 14+)
            return;
        }
        if (kode == KODE_IZIN_SIMPAN) {
            boolean ok = hasil.length > 0 && hasil[0] == PackageManager.PERMISSION_GRANTED;
            android.widget.Toast.makeText(this, ok ? "Izin diberikan. Ketuk Simpan sekali lagi." : "Izin penyimpanan ditolak.",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        if (kode != KODE_IZIN_MIK || permintaanTertunda == null) return;
        PermissionRequest r = permintaanTertunda;
        permintaanTertunda = null;
        // berikan hanya sumber yang izinnya kini dimiliki (mis. kamera ditolak → tetap bisa suara)
        java.util.ArrayList<String> boleh = new java.util.ArrayList<>();
        for (String x : r.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x)
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) boleh.add(x);
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x)
                    && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) boleh.add(x);
        }
        if (boleh.size() == r.getResources().length) r.grant(boleh.toArray(new String[0]));
        else r.deny();
    }

    // ---- berbagi layar ----

    private final LayarBersama.Pendengar pendengarLayar = nama -> utama.post(() -> kabarkanLayar(nama));

    /** Meneruskan kejadian ("bingkai", "batal", "selesai") ke layar.js. */
    private void kabarkanLayar(String nama) {
        if (isDestroyed()) return;
        if (!"bingkai".equals(nama)) {
            berbagiLayar = false;
            aturKunciJarak();
        }
        web.evaluateJavascript("window.vcallLayar&&window.vcallLayar('" + nama + "')", null);
    }

    private void mintaLayar() {
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (!dalamPanggilan || berbagiLayar || m == null) {
            kabarkanLayar("batal");
            return;
        }
        try {
            startActivityForResult(m.createScreenCaptureIntent(), KODE_LAYAR);
        } catch (ActivityNotFoundException e) {
            kabarkanLayar("batal");
        }
    }

    private void bukaIzinTanda() {
        Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()));
        try {
            startActivity(i);
            android.widget.Toast.makeText(this, "Aktifkan \"Tampil di atas aplikasi lain\" untuk VCall, lalu kembali.", android.widget.Toast.LENGTH_LONG).show();
        } catch (ActivityNotFoundException e) {
            android.widget.Toast.makeText(this, "HP ini tidak menyediakan pengaturan tersebut.", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void hentikanLayar() {
        if (berbagiLayar) LayarBersama.hentikan(this);
    }

    // ---- pengaturan keluaran suara ----

    private static final int[] PERANGKAT_TELINGA = Build.VERSION.SDK_INT >= 31 ? new int[]{
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE} : new int[0];

    @SuppressWarnings("deprecation")
    private void terapkanSpeaker() {
        if (!dalamPanggilan) return;
        if (audio.getMode() != AudioManager.MODE_IN_COMMUNICATION) audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
        if (Build.VERSION.SDK_INT >= 31) {
            AudioDeviceInfo pilih = null;
            List<AudioDeviceInfo> ada = audio.getAvailableCommunicationDevices();
            if (modeTelinga) {
                // headset/earphone yang tersambung didahulukan, lalu speaker telinga
                for (int jenis : PERANGKAT_TELINGA) {
                    for (AudioDeviceInfo d : ada) if (pilih == null && d.getType() == jenis) pilih = d;
                }
            } else {
                for (AudioDeviceInfo d : ada) if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) pilih = d;
            }
            AudioDeviceInfo kini = audio.getCommunicationDevice();
            if (pilih != null && (kini == null || kini.getId() != pilih.getId())) audio.setCommunicationDevice(pilih);
        } else {
            if (audio.isSpeakerphoneOn() == modeTelinga) audio.setSpeakerphoneOn(!modeTelinga);
        }
        aturKunciJarak();
    }

    /** Layar mati saat HP di telinga (hanya mode speaker biasa), seperti telepon biasa. */
    private void aturKunciJarak() {
        if (kunciJarak == null) return;
        boolean perlu = dalamPanggilan && modeTelinga && !berbagiLayar; // berbagi layar: layar harus tetap menyala
        if (perlu && !kunciJarak.isHeld()) kunciJarak.acquire(4 * 60 * 60 * 1000L);
        if (!perlu && kunciJarak.isHeld()) kunciJarak.release();
    }

    @SuppressWarnings("deprecation")
    private void selesai() {
        lepasDariAtasKunci();
        hentikanLayar();
        if (!dalamPanggilan) return;
        dalamPanggilan = sedangPanggilan = false;
        if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice();
        else audio.setSpeakerphoneOn(false);
        audio.setMode(AudioManager.MODE_NORMAL);
        aturKunciJarak();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** Diterapkan ulang beberapa kali karena WebRTC Chromium mengatur audio sendiri saat panggilan mulai. */
    private void terapkanBertahap() {
        terapkanSpeaker();
        for (long jeda : new long[]{300, 1000, 2500, 5000}) utama.postDelayed(this::terapkanSpeaker, jeda);
    }

    private class Jembatan {
        @JavascriptInterface
        public boolean aturSpeaker(String mode) {
            utama.post(() -> {
                modeTelinga = !"nyaring".equals(mode);
                terapkanBertahap();
            });
            return true;
        }

        @JavascriptInterface
        public void mulaiPanggilan(String mode) {
            utama.post(() -> {
                dalamPanggilan = sedangPanggilan = true;
                modeTelinga = !"nyaring".equals(mode);
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                terapkanBertahap();
            });
        }

        @JavascriptInterface
        public void selesaiPanggilan() {
            utama.post(MainActivity.this::selesai);
        }

        /** Meminta izin merekam layar; hasilnya dikabarkan lewat window.vcallLayar(). */
        @JavascriptInterface
        public void mulaiLayar() {
            utama.post(MainActivity.this::mintaLayar);
        }

        @JavascriptInterface
        public void hentikanLayar() {
            utama.post(MainActivity.this::hentikanLayar);
        }

        /** Gambar layar terbaru (JPEG base64), atau "" bila tidak sedang berbagi. */
        @JavascriptInterface
        public String ambilBingkai() {
            byte[] b = LayarBersama.ambil();
            return b == null ? "" : android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
        }

        /** v1.9.0+: tanda dari penonton bisa digambar di atas aplikasi lain? */
        @JavascriptInterface
        public boolean izinTanda() {
            return TandaLayar.diizinkan(MainActivity.this);
        }

        @JavascriptInterface
        public void mintaIzinTanda() {
            utama.post(MainActivity.this::bukaIzinTanda);
        }

        @JavascriptInterface
        public void tampilTanda(String json) {
            utama.post(() -> LayarBersama.tandai(json));
        }

        @JavascriptInterface
        public void cekPembaruan() {
            utama.post(() -> {
                // jangan ganggu panggilan yang sedang berjalan
                if (!dalamPanggilan && !isFinishing()) Pembaruan.cek(MainActivity.this, true);
            });
        }

        /** Menyimpan lampiran pesan ke folder Download. Mengembalikan pesan untuk ditampilkan, atau "" bila diam. */
        @JavascriptInterface
        public String simpanBerkas(String nama, String mime, String base64) {
            try {
                byte[] isi = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
                if (isi.length > 10 * 1024 * 1024) return "Berkas terlalu besar.";
                String aman = Lampiran.namaAman(nama);
                Uri hasil = Lampiran.simpan(MainActivity.this, aman, mime, isi);
                if (hasil == null) {
                    utama.post(() -> requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, KODE_IZIN_SIMPAN));
                    return "";
                }
                utama.post(() -> Lampiran.beriTahu(MainActivity.this, aman, mime, hasil));
                return "";
            } catch (Exception e) {
                return "Gagal menyimpan berkas.";
            }
        }

        /** Token FCM HP ini ("" bila belum siap); halaman mengirimnya ke server setelah masuk ID. */
        @JavascriptInterface
        public String tokenFcm() {
            return Fcm.token(MainActivity.this);
        }

        /** Setelan angkat-otomatis dari halaman (Pengaturan ID), dipakai saat aplikasi ditutup. */
        @JavascriptInterface
        public void aturAngkatOtomatis(boolean aktif, String token) {
            AngkatOtomatis.atur(MainActivity.this, aktif, token);
        }

        /** Setelan kirim titik GPS lewat perintah (Pengaturan ID), dipakai saat aplikasi ditutup. */
        @JavascriptInterface
        public void aturGpsOtomatis(boolean aktif, String token) {
            GpsOtomatis.atur(MainActivity.this, aktif, token);
        }

        @JavascriptInterface
        public String versi() {
            return BuildConfig.VERSION_NAME;
        }
    }

    private void tanyaAkhiri(Runnable akhiri, Runnable tetap) {
        if (isFinishing() || isDestroyed()) {
            akhiri.run();
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Akhiri panggilan?")
                .setMessage("Panggilan masih berjalan. Untuk membuka aplikasi lain tanpa memutusnya, tekan tombol Home.")
                .setPositiveButton("Akhiri", (d, w) -> akhiri.run())
                .setNegativeButton("Tetap di panggilan", (d, w) -> tetap.run())
                .setOnCancelListener(d -> tetap.run())
                .show();
    }

    @Override
    public void onBackPressed() {
        if (dalamPanggilan) {
            // tampilan layar yang diperbesar ditutup dulu; selebihnya tanya sebelum memutus
            web.evaluateJavascript("!!(window.vcallKembali&&window.vcallKembali())", h -> {
                if (!"true".equals(h) && dalamPanggilan) {
                    tanyaAkhiri(() -> web.evaluateJavascript("window.vcallAkhiri&&window.vcallAkhiri()", null), () -> { });
                }
            });
            return;
        }
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    // ID pribadi disimpan sebagai cookie: tulis ke disk segera agar tidak hilang bila aplikasi dimatikan sistem
    @Override
    protected void onPause() {
        super.onPause();
        didepan = false;
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onDestroy() {
        selesai();
        if (LayarBersama.pendengar == pendengarLayar) LayarBersama.pendengar = null;
        web.destroy();
        super.onDestroy();
    }
}
