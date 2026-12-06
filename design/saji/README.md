# Saji — Aplikasi Kasir Rumah Makan

Dokumentasi: [levialfrz.netlify.app](https://levialfrz.netlify.app/assets/project/Design/dokumentasi/saji.html) · Demo: [levialfrz.netlify.app/demo/saji](https://levialfrz.netlify.app/demo/saji/)

Desain aplikasi kasir (POS) untuk rumah makan, dibuat untuk tablet landscape. Versi HTML-nya sudah bisa dicoba: pilih menu, ubah jumlah, pilih cara bayar, dan selesaikan pesanan.

![Cover](cover.png)

**Teknologi:** HTML, CSS, JavaScript · **Font:** [Manrope](https://fonts.google.com/specimen/Manrope)

## Isi folder

```
saji/
├── cover.png
├── preview/
│   ├── pesanan.png
│   ├── bayar-berhasil.png
│   └── cari-menu.png
└── source/
    └── index.html   # satu file, tanpa build
```

## Fitur

- Cari menu dan filter per kategori
- Ketuk menu untuk menambah pesanan, ubah jumlah dengan tombol − dan +
- Makan di sini atau bungkus, dengan nomor meja
- Subtotal, pajak, dan total dihitung otomatis
- Pembayaran Tunai, QRIS, atau Debit, lalu layar pembayaran berhasil

## Cara pakai

1. Buka `source/index.html` di browser.
2. Menu, harga, dan tarif pajak ada di bagian **Pengaturan** di dalam `<script>`: `MENU` dan `TAX_RATE`.
3. Harga di template hanya contoh.

Ini prototipe tampilan, belum menyimpan transaksi. Untuk dipakai sungguhan perlu database, cetak struk ke printer kasir, dan laporan penjualan.

## Lisensi

Bebas dipakai dan dimodifikasi ([MIT](../../LICENSE)).
