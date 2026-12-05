# Kode Porto

<img src="assets/icon1.png" width="120" alt="Logo" />

Tempat berbagi karya dari bagian **Proyek** di [levialfrz.netlify.app](https://levialfrz.netlify.app): kode sumber dan hasil desain yang boleh diunduh dan dipakai publik.

Proyek yang sudah punya repository sendiri (misalnya MySkripsi, F1 Hub, Sonarix, todo-app) tidak disalin ke sini. Repo ini khusus untuk karya yang tidak punya repository sendiri.

## Struktur

```
kode-porto/
├── web/             # Proyek web
│   ├── crud-ci3/    # Web Galeri Foto Pribadi (CodeIgniter 3)
│   └── todolist/    # Web Manajemen Tugas
├── mobile/          # Proyek aplikasi mobile
├── desktop/         # Proyek aplikasi desktop
├── design/          # Hasil desain (UI, logo, poster, dll.)
├── assets/          # Gambar untuk README ini
├── projects.json    # Daftar karya, dibaca oleh website
├── projects.schema.json
└── LICENSE
```

Kategori folder mengikuti kategori di website: `web`, `mobile`, `desktop`, dan `design`. Nama folder proyek sama dengan **id proyek di website**, jadi alamat folder bisa ditebak dari id-nya: `<kategori>/<id>`.

## Daftar karya

| Karya | Kategori | Folder | Demo |
|---|---|---|---|
| Web Galeri Foto Pribadi (CRUD CodeIgniter 3) | Web | [`web/crud-ci3`](web/crud-ci3) | - |
| Web Manajemen Tugas | Web | [`web/todolist`](web/todolist) | [my-todolist-ar.netlify.app](https://my-todolist-ar.netlify.app/) |

## Dipakai oleh website

Website mengambil daftar karya dari `projects.json` lewat alamat mentah GitHub:

```
https://raw.githubusercontent.com/Levi50421905/kode-porto/main/projects.json
```

Contoh mengambil datanya:

```js
const BASE = 'https://raw.githubusercontent.com/Levi50421905/kode-porto/main';
const { projects } = await fetch(`${BASE}/projects.json`).then(r => r.json());

for (const p of projects) {
  const folder = `https://github.com/Levi50421905/kode-porto/tree/main/${p.path}`;
  // p.files berisi file yang bisa diunduh langsung: `${BASE}/${file.path}`
}
```

## Menambah karya baru

1. Buat folder `<kategori>/<id>/`. Pakai id yang sama dengan di website, huruf kecil dan tanda hubung (contoh: `design/logo-noter`).
2. Isi folder dengan kode atau file desain, plus `README.md` singkat (lihat [`design/README.md`](design/README.md) untuk contoh desain).
3. Tambahkan entri ke `projects.json` sesuai `projects.schema.json`.
4. Tambahkan baris di tabel **Daftar karya** di atas.

## Mengunduh

Seluruh repo:

```bash
git clone https://github.com/Levi50421905/kode-porto.git
```

Satu folder saja, misalnya `web/todolist`:

```bash
git clone --filter=blob:none --sparse https://github.com/Levi50421905/kode-porto.git
cd kode-porto
git sparse-checkout set web/todolist
```

Atau buka foldernya lewat [download-directory.github.io](https://download-directory.github.io/) dan tempel alamat folder GitHub-nya.

## Lisensi

Kode di repo ini memakai lisensi [MIT](LICENSE). Pustaka pihak ketiga di dalamnya (CodeIgniter, Bootstrap, jQuery, Font Awesome) tetap memakai lisensinya masing-masing.

## Kontak

- Website: [levialfrz.netlify.app](https://levialfrz.netlify.app)
- GitHub: [@Levi50421905](https://github.com/Levi50421905)
- Instagram: [@levialfrz_](https://instagram.com/levialfrz_)
- Email: levialfarezzi.dev@gmail.com
