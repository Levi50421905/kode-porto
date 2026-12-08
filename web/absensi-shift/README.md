# Prototipe Absensi Shift (Pengawas Grup)

Kerangka fitur aplikasi absensi untuk pengawas satu grup shift (contoh: Grup D, 20 karyawan). Dipakai untuk menunjukkan cara kerja aplikasi ke klien sebelum dibuat versi sebenarnya: web untuk PC kantor dan PWA untuk HP.

![Tampilan](cover.png)

**Teknologi:** HTML, CSS, JavaScript (satu file, tanpa build) · [SheetJS](https://sheetjs.com/) untuk unduh Excel

## Isi folder

```
absensi-shift/
├── index.html     # seluruh prototipe (tampilan + logika + data contoh)
├── cover.png
└── netlify.toml   # konfigurasi deploy statis
```

## Fitur

- **Hari Ini**: tabel semua karyawan, ringkasan hadir/terlambat/pulang duluan, dan daftar siapa yang terlambat & pulang duluan (berapa menit).
- Ketuk **nama karyawan** → pilih:
  - **Absen**: MASUK/PULANG sekarang (di HP) atau ketik jam masuk/pulang (di PC, termasuk koreksi hari sebelumnya).
  - **Izin / Sakit / Cuti** (juga dinas luar dan izin ½ hari), dengan sisa cuti tahunan.
  - **Produksi & Kesalahan**: nama barang/kesalahan diketik bebas, jumlah hanya angka.
- **Karyawan**: tambah, ubah, keluarkan (riwayatnya tetap ada di rekap).
- **Kalender** shift grup; tiap tanggal bisa disesuaikan dengan kalender perusahaan.
- **Rekap** bulanan & tahunan, bisa diurutkan per kolom, dan **unduh Excel** (sheet Rekap, Harian, Absen, Produksi, Kesalahan).
- **Riwayat** semua catatan yang dibuat pengawas.

Aturan yang dipakai:

| Shift | Jam |
|---|---|
| Shift 1 (Pagi) | 08.00–16.10 |
| Shift 2 (Siang) | 16.00–00.10 (pulang esok hari) |
| Shift 3 (Malam) | 00.00–08.10 |

Terlambat dihitung sejak menit pertama setelah jam masuk. Pulang sebelum jam selesai dihitung pulang duluan.

## Cara pakai

1. Buka `index.html` di browser (atau versi yang sudah di-deploy).
2. Kotak kuning di atas adalah **alat demo**, tidak ada di aplikasi asli:
   - **Jam simulasi** untuk lompat ke skenario tertentu (datang terlambat, pulang duluan, shift lewat tengah malam, rekap akhir bulan).
   - **Lihat seperti HP** untuk melihat tampilan layar HP.
   - **Ulang data** untuk kembali ke data awal.
3. Tekan **LOGIN** (tanpa sandi), lalu coba alurnya.

Ini prototipe tanpa database: semua data hanya ada di halaman dan kembali ke awal saat halaman dimuat ulang. Data karyawan, produksi, dan kesalahan hanya contoh. Versi sebenarnya akan memakai database (Supabase) agar data di PC dan HP sama.

## Deploy

Folder ini situs statis, tidak perlu build.

**Netlify:** *Add new site → Import an existing project* → pilih repo `kode-porto` → isi **Base directory** `web/absensi-shift` → biarkan *Build command* kosong → Deploy. Pengaturan publish sudah ada di `netlify.toml`.

**Vercel:** *Add New → Project* → pilih repo `kode-porto` → **Root Directory** `web/absensi-shift` → Framework *Other* → Deploy.

## Lisensi

Bebas dipakai dan dimodifikasi ([MIT](../../LICENSE)).
