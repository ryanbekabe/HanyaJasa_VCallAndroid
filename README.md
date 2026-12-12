# HanyaJasa VCall untuk Android

Aplikasi Android ringan (Java murni, tanpa pustaka) untuk **https://vcall.hanyajasa.my.id** — telepon suara gratis lewat internet.

Kenapa perlu aplikasi? Browser (Chrome Android) tidak mengizinkan situs memindah suara panggilan ke **speaker biasa (telinga)**,
sehingga suara selalu keluar dari pengeras. Aplikasi ini membuka situs VCall di WebView dan menambahkan jembatan
`VCallAndroid` yang mengatur `AudioManager`:

| Fitur | Keterangan |
|---|---|
| Speaker biasa / pengeras suara | `setCommunicationDevice` (Android 12+) atau `setSpeakerphoneOn` (Android 7–11); earphone/Bluetooth didahulukan bila tersambung |
| Layar mati saat HP di telinga | sensor jarak, hanya pada mode speaker biasa |
| Tombol volume | mengatur volume panggilan |
| Tautan ruang | `https://vcall.hanyajasa.my.id/r/KODE` dari WhatsApp/QR dibuka langsung di aplikasi |
| Pembaruan situs | fitur web baru langsung sampai tanpa memperbarui APK |

Paket `com.hanyajasa.vcall`, Android 7.0+ (minSdk 24), targetSdk 34. Izin: internet, mikrofon, atur audio, wake lock.

## Jembatan JavaScript (dipakai `app.js` situs)

```js
VCallAndroid.mulaiPanggilan('telinga' | 'nyaring')
VCallAndroid.aturSpeaker('telinga' | 'nyaring')
VCallAndroid.selesaiPanggilan()
VCallAndroid.versi()
VCallAndroid.cekPembaruan()   // v1.2.0+: cek & pasang APK terbaru (diabaikan saat panggilan berjalan)
```

## Membangun APK

Dibangun oleh **GitHub Actions** (`.github/workflows/build.yml`), tanpa Android SDK di VPS:

- Push ke `main` → APK debug di tab **Actions → run → Artifacts**.
- Tag `vX.Y.Z` → APK rilis bertanda tangan dilampirkan ke **Releases** (butuh secret `VCALL_KEYSTORE_BASE64` dan
  `VCALL_KEYSTORE_SANDI`, alias `vcall`). Tag tanpa secret sengaja gagal, supaya kunci tanda tangan tidak pernah berganti.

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
