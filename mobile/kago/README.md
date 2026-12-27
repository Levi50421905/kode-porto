# Kago

Aplikasi Android untuk mendeteksi dan mengunduh media dari URL apa pun berdasarkan **isi respons**, bukan daftar situs. Format: MP4, WebM, HLS, DASH, MP3, M4A, AAC, OGG, FLAC, dan WAV.

Kago untuk media yang memang boleh diunduh. Media terenkripsi atau ber-DRM ditolak, HTTP 401/403 dilaporkan apa adanya, dan cookie atau Referer dari halaman tidak disalin ke unduhan.

## Struktur

| Bagian | Isi |
|---|---|
| `core/` | Kotlin murni: deteksi format, Range, pemeriksaan enkripsi, kebijakan navigasi, status media |
| `app/DownloadPlanner.kt` | Pilihan resolusi melalui Media3 `DownloadHelper` |
| `app/KagoDownloadService.kt`, `DownloadRepository.kt` | Antrean, unduhan bersamaan, jeda, lanjut, coba ulang, progres |
| `app/Exporter.kt`, `OutputStore.kt`, `HistoryStore.kt` | Setelah unduhan selesai: gabungkan HLS/DASH menjadi MP4, simpan ke Download/Kago (MediaStore) atau folder pilihan (SAF), catat hasilnya |
| `app/BrowserController.kt` | WebView: popup, pengalihan, riwayat, error, layar penuh |
| `app/PageInspector.kt`, `assets/player_probe.js` | Mengamati request, elemen video/audio, MediaSource, Blob, dan sinyal enkripsi |

## Build dari HP

1. Ubah kode lewat aplikasi atau situs GitHub, lalu commit.
2. Buka tab **Actions → Kago**, pilih run terbaru yang berhasil.
3. Unduh artifact `kago-debug-apk` (perlu login GitHub), ekstrak ZIP-nya, lalu pasang `app-debug.apk`.

Kunci debug disimpan di cache Actions. Bila cache itu kedaluwarsa atau berbeda antar-branch, copot versi lama sebelum memasang yang baru; daftar unduhan di dalam aplikasi ikut terhapus.

Build lokal membutuhkan JDK 17+ dan Android SDK 36:

```sh
./gradlew :core:test :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest   # perlu perangkat atau emulator
```

## Kebijakan navigasi browser

- Tautan yang diketuk, navigasi dalam satu situs, dan redirect server berjalan normal.
- Jendela baru ke situs lain, dan pengalihan ke situs lain yang bukan dari tautan, ditahan dan ditawarkan lewat bilah pemberitahuan.
- `window.open` tanpa ketukan pengguna ditolak. Pengalihan otomatis yang berulang cepat dihentikan.

## Batasan saat ini

- Login lewat popup yang perlu berbicara dengan halaman asalnya (`window.opener`) tidak didukung.
- Android 8 dan 9 mengharuskan memilih folder simpan lebih dulu.

- Siaran langsung dan video Blob yang dibuat utuh di memori halaman belum didukung.
- Request yang dibuat service worker halaman tidak tercatat di Browser.
- URL `http://` didukung, tetapi isinya bisa dibaca atau diubah pihak lain di jaringan.
- Penyimpanan akhir berjalan selama proses aplikasi hidup. Bila terhenti, penyimpanan diulang saat aplikasi dibuka lagi.
- Android 15+ membatasi layanan unduhan latar belakang sekitar 6 jam per hari. Antrean dilanjutkan saat aplikasi dibuka lagi.
- Penggabungan HLS/DASH sementara membutuhkan ruang kosong sekitar dua kali ukuran video, di luar data unduhannya.
