# Web Galeri Foto Pribadi (CRUD CodeIgniter 3)

Aplikasi galeri foto dengan fitur CRUD: upload, tampil, edit, dan hapus foto. Dibuat untuk praktikum Sistem Multimedia di Universitas Gunadarma.

**Teknologi:** PHP 7.4, CodeIgniter 3, MySQL, Bootstrap 4 (template SB Admin 2), jQuery, Apache (XAMPP)

Dokumentasi lengkap: [levialfrz.netlify.app](https://levialfrz.netlify.app/assets/project/Web/Dokumentasi/crud-ci3.html)

## Isi folder

```
crud-ci3/
├── database.sql          # Struktur dan data contoh tabel `images`
└── crud/                 # Aplikasi CodeIgniter 3
    ├── application/
    │   ├── controllers/Image.php    # Logika CRUD (controller utama)
    │   ├── models/Image_model.php
    │   └── views/image/             # Halaman daftar, tambah, edit
    ├── files/            # CSS, JS, dan vendor template SB Admin 2
    ├── uploads/          # Tempat foto yang diunggah
    └── system/           # Inti CodeIgniter 3
```

## Cara menjalankan (XAMPP)

1. Salin folder `crud` ke `htdocs`, misalnya `C:\xampp\htdocs\crud`.
2. Buka phpMyAdmin, buat database `ci3_image_crud`, lalu impor `database.sql`.
3. Sesuaikan `base_url` di `crud/application/config/config.php`:
   ```php
   $config['base_url'] = 'http://localhost/crud/';
   ```
4. Kalau user/password MySQL bukan bawaan XAMPP (`root` tanpa password), ubah di `crud/application/config/database.php`.
5. Buka `http://localhost/crud/` di browser.

Foto yang diunggah dibatasi format `gif`, `jpg`, `jpeg`, `png` dan ukuran maksimal 2 MB.
