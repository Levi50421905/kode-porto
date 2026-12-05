# Design

Hasil desain dari bagian Proyek di website (UI, logo, ikon, poster, dll.).

## Format folder

```
design/<id>/
├── README.md        # Judul, deskripsi singkat, tools, lisensi
├── cover.png        # Gambar pratinjau, dipakai website sebagai thumbnail
├── preview/         # Gambar pratinjau lain (opsional)
└── source/          # File mentah: .fig, .psd, .ai, .svg, .xd, dll.
```

## Contoh entri di `projects.json`

```json
{
  "id": "logo-noter",
  "title": "Logo Noter",
  "category": "design",
  "type": "design",
  "path": "design/logo-noter",
  "description": "Logo dan ikon aplikasi Noter.",
  "techStack": ["Figma"],
  "date": "2026-05-05",
  "cover": "design/logo-noter/cover.png",
  "files": [
    { "name": "Logo (SVG)", "path": "design/logo-noter/source/logo.svg", "format": "svg" },
    { "name": "File Figma", "path": "design/logo-noter/source/logo.fig", "format": "fig" }
  ]
}
```

## Catatan

- File di atas sekitar 50 MB sebaiknya tidak ditaruh di sini. GitHub menolak file di atas 100 MB. Untuk file besar, unggah ke GitHub Releases atau Google Drive dan tulis tautannya di `README.md` proyek.
- Kalau desain boleh dipakai ulang dengan syarat tertentu, tulis lisensinya di `README.md` proyek (misalnya CC BY 4.0).
