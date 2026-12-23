package com.hanyajasa.vcall;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * Berbagi layar: WebView tidak punya getDisplayMedia, jadi layar direkam di sini (MediaProjection) dan
 * diserahkan ke halaman sebagai gambar JPEG (maks. 10 per detik). Halaman mengubahnya menjadi trek video WebRTC.
 * Gambar hanya ada di memori: tidak pernah ditulis ke penyimpanan.
 * Layanan latar depan membuat panggilan (mikrofon) tetap berjalan saat pengguna membuka aplikasi lain.
 */
public class LayarBersama extends Service {

    /** Dipanggil dengan "bingkai", "batal" (gagal mulai) atau "selesai"; bisa dari utas mana pun. */
    interface Pendengar {
        void kejadian(String nama);
    }

    static volatile Pendengar pendengar;

    private static final String TAG = "VCallLayar";
    private static final String KANAL = "berbagi_layar";
    private static final String AKSI_HENTI = "com.hanyajasa.vcall.HENTI_LAYAR";
    private static final int ID_NOTIF = 4102;
    private static final int SISI_TERPANJANG = 1280;
    private static final int JEDA_MS = 100;
    /** Layar diam tidak menghasilkan gambar baru; kirim ulang agar penonton yang baru masuk/tersendat tetap mendapat gambar. */
    private static final int ULANG_MS = 1000;

    // Dipakai di utas utama saja: mencegah layanan dihentikan sebelum sempat memanggil startForeground (membuat aplikasi mogok).
    private static boolean menungguMulai = false;
    private static boolean batalkan = false;

    private static volatile byte[] bingkai;
    private static volatile boolean diambil = true;

    static void mulai(Context c, int hasil, Intent data) {
        Intent i = new Intent(c, LayarBersama.class).putExtra("hasil", hasil).putExtra("data", data);
        batalkan = false;
        menungguMulai = true;
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (RuntimeException e) {
            Log.w(TAG, "layanan tidak bisa dimulai", e);
            menungguMulai = false;
            kabarkan("batal");
        }
    }

    static void hentikan(Context c) {
        if (menungguMulai) batalkan = true;
        else c.stopService(new Intent(c, LayarBersama.class));
    }

    /** Gambar terbaru, atau null bila tidak sedang berbagi. */
    static byte[] ambil() {
        diambil = true;
        return bingkai;
    }

    // tanda penonton di atas layar; utas utama saja, hanya ada selama berbagi
    private static LayarBersama aktif;
    private TandaLayar tanda;

    /** Dipanggil di utas utama; diabaikan bila tidak sedang berbagi. */
    static void tandai(String json) {
        if (aktif == null) return;
        if (aktif.tanda == null) aktif.tanda = new TandaLayar(aktif);
        aktif.tanda.tambah(json);
    }

    private static void kabarkan(String nama) {
        Pendengar p = pendengar;
        if (p != null) p.kejadian(nama);
    }

    private HandlerThread utas;
    private Handler kerja;
    private MediaProjection proyeksi;

    // ---- hanya disentuh di utas "kerja" ----
    private VirtualDisplay tampilan;
    private ImageReader pembaca;
    private Image tertunda;
    private Bitmap kanvas;
    private ByteBuffer penampung;
    private int lebar, tinggi;
    private long kabarTerakhir;
    private boolean berhenti = false;

    private final MediaProjection.Callback pemantau = new MediaProjection.Callback() {
        @Override
        public void onStop() { // dihentikan dari bilah status, atau layar dikunci (Android 15+)
            stopSelf();
        }

        @Override
        public void onCapturedContentResize(int w, int h) { // Android 14+: layar diputar atau ukuran aplikasi yang dibagikan berubah
            ubahUkuran(w, h);
        }
    };

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent i, int bendera, int idMulai) {
        if (i == null || AKSI_HENTI.equals(i.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            keDepan();
            menungguMulai = false;
            if (batalkan || proyeksi != null) {
                if (batalkan) stopSelf();
                return START_NOT_STICKY;
            }
            mulaiRekam(i);
            aktif = this;
        } catch (RuntimeException e) {
            Log.w(TAG, "berbagi layar gagal", e);
            menungguMulai = false;
            stopSelf(); // onDestroy mengabarkan "selesai"
        }
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private void keDepan() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel(KANAL, "Berbagi layar", NotificationManager.IMPORTANCE_LOW));
        }
        int bendera = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        // tanpa alamat (data) supaya halaman panggilan tidak dimuat ulang
        PendingIntent buka = PendingIntent.getActivity(this, ID_NOTIF, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), bendera);
        PendingIntent henti = PendingIntent.getService(this, ID_NOTIF, new Intent(this, LayarBersama.class).setAction(AKSI_HENTI), bendera);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, KANAL) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(R.drawable.notif).setColor(0xFF1D5FD1).setOngoing(true)
                .setContentTitle("Layar Anda sedang dibagikan")
                .setContentText("Lawan bicara melihat isi layar ini.")
                .setContentIntent(buka)
                .addAction(new Notification.Action.Builder(null, "Berhenti berbagi", henti).build())
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            int jenis = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            if (Build.VERSION.SDK_INT >= 30 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                jenis |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            }
            startForeground(ID_NOTIF, n, jenis);
        } else {
            startForeground(ID_NOTIF, n);
        }
    }

    @SuppressWarnings("deprecation")
    private void mulaiRekam(Intent i) {
        Intent data = i.getParcelableExtra("data");
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        proyeksi = data == null ? null : mpm.getMediaProjection(i.getIntExtra("hasil", Activity.RESULT_CANCELED), data);
        if (proyeksi == null) throw new IllegalStateException("izin rekam layar tidak berlaku");
        utas = new HandlerThread("vcall-layar");
        utas.start();
        kerja = new Handler(utas.getLooper());
        bingkai = null;
        diambil = true;
        proyeksi.registerCallback(pemantau, kerja); // wajib sebelum createVirtualDisplay (Android 14+)
        // di utas "kerja" juga, supaya onCapturedContentResize pertama tidak mendahului pengisian "tampilan"
        kerja.post(() -> {
            try {
                DisplayMetrics m = ukuranLayar();
                hitungUkuran(m.widthPixels, m.heightPixels);
                pembaca = buatPembaca();
                tampilan = proyeksi.createVirtualDisplay("vcall-layar", lebar, tinggi, m.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, pembaca.getSurface(), null, kerja);
                detak();
            } catch (RuntimeException e) {
                Log.w(TAG, "rekaman layar gagal dimulai", e);
                stopSelf();
            }
        });
    }

    @SuppressWarnings("deprecation")
    private DisplayMetrics ukuranLayar() {
        DisplayMetrics m = new DisplayMetrics();
        ((DisplayManager) getSystemService(Context.DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m);
        return m;
    }

    private void hitungUkuran(int w, int h) {
        float skala = Math.min(1f, SISI_TERPANJANG / (float) Math.max(w, h));
        lebar = Math.max(2, Math.round(w * skala) & ~1); // genap: syarat umum penyandi video
        tinggi = Math.max(2, Math.round(h * skala) & ~1);
    }

    private ImageReader buatPembaca() {
        // 3 gambar: satu ditahan sebagai "tertunda", sisanya agar sistem selalu punya tempat menulis
        ImageReader r = ImageReader.newInstance(lebar, tinggi, PixelFormat.RGBA_8888, 3);
        r.setOnImageAvailableListener(x -> {
            if (berhenti || x != pembaca) return;
            Image baru = x.acquireLatestImage();
            if (baru == null) return;
            if (tertunda != null) tertunda.close();
            tertunda = baru;
        }, kerja);
        return r;
    }

    @Override
    public void onConfigurationChanged(Configuration k) {
        super.onConfigurationChanged(k);
        if (Build.VERSION.SDK_INT >= 34 || kerja == null) return; // Android 14+: lewat onCapturedContentResize
        DisplayMetrics m = ukuranLayar();
        kerja.post(() -> ubahUkuran(m.widthPixels, m.heightPixels));
    }

    private void ubahUkuran(int w, int h) {
        if (berhenti || tampilan == null || w <= 0 || h <= 0) return;
        int lebarLama = lebar, tinggiLama = tinggi;
        hitungUkuran(w, h);
        if (lebar == lebarLama && tinggi == tinggiLama) return;
        ImageReader lama = pembaca;
        if (tertunda != null) { tertunda.close(); tertunda = null; }
        pembaca = buatPembaca();
        tampilan.resize(lebar, tinggi, getResources().getDisplayMetrics().densityDpi);
        tampilan.setSurface(pembaca.getSurface());
        lama.close();
    }

    private void detak() {
        if (berhenti) return;
        long kini = SystemClock.elapsedRealtime();
        try {
            // halaman belum mengambil gambar sebelumnya → tunggu, jangan menumpuk
            if (tertunda != null && diambil) {
                Image g = tertunda;
                tertunda = null;
                try {
                    bingkai = keJpeg(g);
                } finally {
                    g.close();
                }
                kabarkanBingkai(kini);
            } else if (bingkai != null && kini - kabarTerakhir >= ULANG_MS) {
                kabarkanBingkai(kini);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "satu gambar dilewati", e);
        }
        kerja.postDelayed(this::detak, JEDA_MS);
    }

    private void kabarkanBingkai(long kini) {
        diambil = false;
        kabarTerakhir = kini;
        kabarkan("bingkai");
    }

    private byte[] keJpeg(Image g) {
        Image.Plane p = g.getPlanes()[0];
        int w = g.getWidth(), h = g.getHeight(), lebarBaris = p.getRowStride() / p.getPixelStride(); // baris bisa berisi bantalan
        if (kanvas == null || kanvas.getWidth() != lebarBaris || kanvas.getHeight() != h) {
            if (kanvas != null) kanvas.recycle();
            kanvas = Bitmap.createBitmap(lebarBaris, h, Bitmap.Config.ARGB_8888);
            penampung = null;
        }
        ByteBuffer isi = p.getBuffer();
        if (isi.remaining() < kanvas.getByteCount()) { // sebagian HP memotong bantalan di baris terakhir
            if (penampung == null) penampung = ByteBuffer.allocateDirect(kanvas.getByteCount());
            penampung.clear();
            penampung.put(isi);
            penampung.rewind();
            penampung.limit(penampung.capacity());
            isi = penampung;
        }
        kanvas.copyPixelsFromBuffer(isi);
        Bitmap pas = lebarBaris == w ? kanvas : Bitmap.createBitmap(kanvas, 0, 0, w, h);
        ByteArrayOutputStream keluar = new ByteArrayOutputStream(96 * 1024);
        pas.compress(Bitmap.CompressFormat.JPEG, 65, keluar);
        if (pas != kanvas) pas.recycle();
        return keluar.toByteArray();
    }

    /** Aplikasi digeser dari daftar aplikasi terakhir: panggilan ikut berakhir, jangan terus merekam. */
    @Override
    public void onTaskRemoved(Intent i) {
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (aktif == this) aktif = null;
        if (tanda != null) tanda.lepas();
        if (kerja != null) {
            kerja.post(() -> {
                berhenti = true;
                if (tampilan != null) tampilan.release();
                if (tertunda != null) { tertunda.close(); tertunda = null; }
                if (pembaca != null) pembaca.close();
                if (kanvas != null) kanvas.recycle();
                bingkai = null;
                utas.quitSafely();
            });
        }
        if (proyeksi != null) {
            proyeksi.unregisterCallback(pemantau);
            proyeksi.stop();
        }
        kabarkan("selesai");
        super.onDestroy();
    }
}
