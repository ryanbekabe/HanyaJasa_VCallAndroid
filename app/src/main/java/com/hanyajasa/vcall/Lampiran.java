package com.hanyajasa.vcall;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Menyimpan lampiran pesan ke folder Download, lalu menawarkan untuk membukanya. */
final class Lampiran {
    private Lampiran() {
    }

    static String namaAman(String n) {
        String s = n == null ? "" : n.replaceAll("[\\x00-\\x1f/\\\\:*?\"<>|]+", "_").trim();
        while (s.startsWith(".")) s = s.substring(1);
        if (s.length() > 120) s = s.substring(s.length() - 120);
        return s.isEmpty() ? "lampiran" : s;
    }

    /** null berarti izin penyimpanan (Android 9 ke bawah) belum ada. */
    static Uri simpan(Activity a, String nama, String mime, byte[] isi) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, nama);
            v.put(MediaStore.Downloads.MIME_TYPE, mime);
            v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/VCall");
            Uri u = a.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) throw new Exception("gagal");
            try (OutputStream o = a.getContentResolver().openOutputStream(u)) {
                o.write(isi);
            }
            return u;
        }
        if (a.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) return null;
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VCall");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("gagal");
        File f = new File(dir, nama);
        String dasar = nama, ekor = "";
        int titik = nama.lastIndexOf('.');
        if (titik > 0) {
            dasar = nama.substring(0, titik);
            ekor = nama.substring(titik);
        }
        for (int i = 1; f.exists(); i++) f = new File(dir, dasar + " (" + i + ")" + ekor);
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(isi);
        }
        android.media.MediaScannerConnection.scanFile(a, new String[]{f.getAbsolutePath()}, new String[]{mime}, null);
        return Uri.fromFile(f);
    }

    static void beriTahu(Activity a, String nama, String mime, Uri u) {
        if (a.isFinishing()) return;
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle("Tersimpan")
                .setMessage("\"" + nama + "\" disimpan di folder Download/VCall.")
                .setNegativeButton("Tutup", null);
        if ("content".equals(u.getScheme())) {
            b.setPositiveButton("Buka", (d, w) -> {
                Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    a.startActivity(i);
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(a, "Tidak ada aplikasi untuk membuka berkas ini.", Toast.LENGTH_LONG).show();
                }
            });
        }
        b.show();
    }
}
