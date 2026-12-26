# HanyaJasa VCall untuk Android

Aplikasi Android ringan (Java murni; satu pustaka: Firebase Messaging untuk dering saat aplikasi ditutup) untuk **https://vcall.hanyajasa.my.id** — telepon suara gratis lewat internet.

Kenapa perlu aplikasi? Browser (Chrome Android) tidak mengizinkan situs memindah suara panggilan ke **speaker biasa (telinga)**,
sehingga suara selalu keluar dari pengeras. Aplikasi ini membuka situs VCall di WebView dan menambahkan jembatan
`VCallAndroid` yang mengatur `AudioManager`:

| Fitur | Keterangan |
|---|---|
| Speaker biasa / pengeras suara | `setCommunicationDevice` (Android 12+) atau `setSpeakerphoneOn` (Android 7–11); earphone/Bluetooth didahulukan bila tersambung |
| Layar mati saat HP di telinga | sensor jarak, hanya pada mode speaker biasa |
| Tombol volume | mengatur volume panggilan |
| Tautan ruang | `https://vcall.hanyajasa.my.id/r/KODE` dari WhatsApp/QR dibuka langsung di aplikasi |
| Berbagi layar (v1.8.0+) | rekam layar dengan izin sistem setiap kali, tetap berjalan saat membuka aplikasi lain; berhenti lewat notifikasi atau halaman |
| Tombol Kembali saat panggilan (v1.8.0+) | menutup tampilan layar yang diperbesar, lalu bertanya sebelum mengakhiri panggilan |
| Pembaruan situs | fitur web baru langsung sampai tanpa memperbarui APK |

Paket `com.hanyajasa.vcall`, Android 7.0+ (minSdk 24), targetSdk 34. Izin: internet, mikrofon, atur audio, wake lock, layanan latar depan (berbagi layar).

## Jembatan JavaScript (dipakai `app.js` situs)

```js
VCallAndroid.mulaiPanggilan('telinga' | 'nyaring')
VCallAndroid.aturSpeaker('telinga' | 'nyaring')
VCallAndroid.selesaiPanggilan()
VCallAndroid.versi()
VCallAndroid.cekPembaruan()   // v1.2.0+: cek & pasang APK terbaru (diabaikan saat panggilan berjalan)
VCallAndroid.aturAngkatOtomatis(aktif, token)  // v1.7.0+: salin setelan angkat-otomatis untuk saat aplikasi ditutup
VCallAndroid.aturGpsOtomatis(aktif, token)  // v1.10.0+: salin setelan kirim titik GPS untuk saat aplikasi ditutup
VCallAndroid.mulaiLayar() / hentikanLayar() / ambilBingkai()  // v1.8.0+: berbagi layar, lihat di bawah
VCallAndroid.izinTanda() / mintaIzinTanda() / tampilTanda(json)  // v1.9.0+: tanda penonton di atas aplikasi lain
```

## Berbagi layar (v1.8.0+)
WebView tidak punya `getDisplayMedia`, jadi `LayarBersama` (layanan latar depan) merekam layar dengan `MediaProjection`:
- Gambar diperkecil (sisi terpanjang 1280 px), dijadikan JPEG di memori, maks. 10 per detik; layar diam dikirim ulang tiap 1 detik.
- Aplikasi memanggil `window.vcallLayar('bingkai')`, halaman mengambilnya lewat `ambilBingkai()` lalu menggambarnya ke kanvas
  (`captureStream`) → trek WebRTC. Gambar berikutnya baru dibuat setelah yang sebelumnya diambil.
- `'batal'` = izin ditolak; `'selesai'` = dihentikan dari notifikasi, bilah status, atau layar dikunci (Android 15+).
- Rekaman berhenti saat panggilan berakhir, halaman berpindah, atau aplikasi ditutup dari daftar aplikasi terakhir.

## Tanda di layar (v1.9.0+)
`TandaLayar` menggambar titik & coretan penonton di atas aplikasi lain (`TYPE_APPLICATION_OVERLAY`) selama berbagi layar.
Jendelanya tembus sentuhan, hanya ada selama ada tanda yang terlihat, dan butuh izin "Tampil di atas aplikasi lain" yang
diminta lewat tombol di halaman, bukan saat aplikasi dibuka. Bila hanya satu aplikasi yang dibagikan (Android 14+) dan
aplikasi itu tidak memenuhi layar, posisi tanda bisa bergeser.

## Angkat-otomatis & dering berhenti saat aplikasi ditutup (v1.7.0+)
- Push `panggilan` dari server membawa jadwal angkat-otomatis (`angkat_mulai`, `angkat_sampai`, `angkat_token`) bila
  pemanggil sudah mengirim perintah `angkat_…`. Token dicocokkan di HP dengan setelan yang disalin halaman; bila cocok
  dan waktunya berlaku, aplikasi membuka `/@pemanggil?angkat=1` (di atas layar kunci, hanya selama panggilan itu).
  Android 10+ hanya mengizinkan pembukaan otomatis dari notifikasi layar penuh, yaitu saat layar mati/terkunci;
  bila layar sedang menyala di aplikasi lain, notifikasinya cukup diketuk sekali.
- Selama berdering, aplikasi menanyakan `GET /panggilan/status?dari=X` tiap 3 detik; bila pemanggil sudah menutup,
  dering berhenti walau push `panggilan-batal` terlambat. Push yang tiba tidak berurutan diabaikan lewat `waktu`.

## Titik GPS lewat perintah (v1.10.0+)
Push `gps-minta` (`gps_sampai`, `gps_token`) dicocokkan di HP seperti angkat-otomatis, dengan izin terpisah yang mati
secara bawaan. Bila cocok, aplikasi membuka `/@peminta` dan halamanlah yang membaca GPS lalu mengirim satu titik.
Aplikasi selalu tampil saat itu dan tidak memakai izin lokasi latar belakang. Batas pembukaan otomatis sama dengan di atas.

## Panggilan masuk saat aplikasi ditutup (v1.5.0+)

Server VCall mengirim pesan **Firebase Cloud Messaging** (data, prioritas tinggi) ke HP. `LayananPesan` menampilkannya:

| Pesan | Tampilan |
|---|---|
| `panggilan` | notifikasi kategori panggilan yang **berdering terus** (`FLAG_INSISTENT`, nada dering HP) maks. 45 detik, layar penuh `PanggilanMasuk` (juga di atas layar kunci), tombol Angkat/Tolak |
| `panggilan` + `bel`, `tamu` (v1.11.0+) | bel rumah (QR): kanal notifikasi "Bel rumah" bernada ding-dong (`res/raw/bel.wav`), dengan nama bel & tamu |
| `panggilan-batal` | dering berhenti; "Panggilan tak terjawab" kecuali `diangkat` |
| `pemberitahuan` | notifikasi pesan baru |

Saat aplikasi terlihat (`MainActivity.didepan`), panggilan dibiarkan ditangani halaman web.

- **Tanpa `google-services.json` di repo** (repo publik): konfigurasi publik proyek diambil dari
  `https://vcall.hanyajasa.my.id/konfig/fcm`, disimpan, lalu `FirebaseApp` disiapkan di `Aplikasi.onCreate`.
- Token HP dikirim halaman ke server lewat `VCallAndroid.tokenFcm()` → `POST /push/fcm` setelah masuk ID.
- Kunci akun layanan Firebase hanya ada di VPS (`/etc/hanyajasa-panggil/fcm-akun-layanan.json`, kredensial systemd).
- Izin: notifikasi (Android 13+, diminta saat dibuka) dan layar penuh (Android 14+, sekali ditawarkan lewat pengaturan).

## Membangun APK

Dibangun oleh **GitHub Actions** (`.github/workflows/build.yml`), tanpa Android SDK di VPS:

- Push ke `main` → APK debug di tab **Actions → run → Artifacts**.
- Tag `vX.Y.Z` → APK rilis bertanda tangan dilampirkan ke **Releases** (butuh secret `VCALL_KEYSTORE_BASE64` dan
  `VCALL_KEYSTORE_SANDI`, alias `vcall`). Tag tanpa secret sengaja gagal, supaya kunci tanda tangan tidak pernah berganti.

### Untuk server VCall lain
Situsnya ditentukan saat build; tanpa variabel ini hasilnya aplikasi server utama seperti biasa.

```bash
VCALL_HOST=vcall.hanyajasa.it.com VCALL_ID=com.it.hanyajasa.vcall VCALL_NAMA="VCall IT.COM" \
  VCALL_VERSI=1.10.0 gradle assembleDebug     # Gradle 8.7, JDK 17+, Android SDK 34
```
- `VCALL_ID` wajib ikut diganti (build gagal bila tidak), sehingga APK terpasang berdampingan dan tidak menimpa aplikasi server utama.
- Tautan ruang, cek pembaruan (`/unduh/versi.json`), dan konfigurasi Firebase (`/konfig/fcm`) mengikuti `VCALL_HOST`.
- Dering saat aplikasi ditutup perlu ID baru itu didaftarkan di proyek Firebase server tersebut; `paketAndroid` di
  `server/fcm.go` (repo HanyaJasa_Panggil) juga harus sama.

## Kunci tanda tangan

- Keystore PKCS12 alias `vcall` disimpan di VPS: `/etc/hanyajasa-panggil/kunci-apk/` (root, 600) — **jangan pernah di-commit**, dan cadangkan.
- SHA-256 sertifikat: `2202be8473d3d5e1ed28a4ba92a6d75f0237c0cde9b58ee64a8684e5969b9a9f` (diperiksa workflow & `alat/ambil_apk.sh`).
- Secret GitHub: `VCALL_KEYSTORE_BASE64` ← isi `VCALL_KEYSTORE_BASE64.txt`, `VCALL_KEYSTORE_SANDI` ← isi `VCALL_KEYSTORE_SANDI.txt`.

Setelah rilis terbit, terbitkan ke situs: `sudo bash alat/ambil_apk.sh` di repo HanyaJasa_Panggil.

## Cek pembaruan (v1.2.0+)

Aplikasi membaca `https://vcall.hanyajasa.my.id/unduh/versi.json` (`{"versi","berkas","ukuran","sha256"}`, dibuat
`alat/ambil_apk.sh` di repo HanyaJasa_Panggil setelah sertifikat APK diperiksa) — otomatis paling sering sekali sehari
saat dibuka, atau manual lewat tombol "Cek pembaruan aplikasi" di beranda. Bila ada versi baru, APK diunduh lalu
diperiksa (SHA-256, nama paket, versi lebih baru, sertifikat sama dengan yang terpasang) sebelum diserahkan ke
penginstal Android; pengguna tetap mengonfirmasi pemasangan.
