# Kode Porto

<img src="assets/icon1.png" width="120" alt="Logo" />

Tempat berbagi karya dari bagian **Proyek** di [levialfrz.netlify.app](https://levialfrz.netlify.app): kode sumber dan hasil desain yang boleh diunduh dan dipakai publik.

Repo ini juga jadi **katalog** semua karya yang sudah jadi. Karya tanpa repository sendiri disimpan langsung di sini. Karya yang punya repository sendiri tidak disalin, cukup didaftarkan di `projects.json` dengan tautan ke repository aslinya.

## Struktur

```
kode-porto/
├── web/             # Proyek web
│   ├── absensi-shift/ # Prototipe Absensi Shift (Pengawas Grup)
│   ├── crud-ci3/    # Web Galeri Foto Pribadi (CodeIgniter 3)
│   └── todolist/    # Web Manajemen Tugas
├── mobile/          # Proyek aplikasi mobile
├── desktop/         # Proyek aplikasi desktop
├── design/          # Hasil desain (UI, logo, poster, dll.)
│   ├── arus/        # Template presentasi
│   ├── lentera/     # Template web portofolio
│   ├── netra/       # Template web product specialist oftalmologi
│   └── saji/        # Aplikasi kasir rumah makan
├── assets/          # Logo dan gambar sampul
├── projects.json    # Daftar karya, dibaca oleh website
├── projects.schema.json
└── LICENSE
```

Kategori folder mengikuti kategori di website: `web`, `mobile`, `desktop`, dan `design`. Nama folder proyek sama dengan **id proyek di website**, jadi alamat folder bisa ditebak dari id-nya: `<kategori>/<id>`.

## Daftar karya

### Disimpan di repo ini

| Karya | Kategori | Folder | Demo |
|---|---|---|---|
| Web Galeri Foto Pribadi (CRUD CodeIgniter 3) | Web | [`web/crud-ci3`](web/crud-ci3) | - |
| Web Manajemen Tugas | Web | [`web/todolist`](web/todolist) | [my-todolist-ar.netlify.app](https://my-todolist-ar.netlify.app/) |
| Prototipe Absensi Shift (Pengawas Grup) | Web | [`web/absensi-shift`](web/absensi-shift) | - |
| Arus — Template Presentasi | Desain | [`design/arus`](design/arus) | [Demo](https://levialfrz.netlify.app/demo/arus/) |
| Lentera — Template Portofolio | Desain | [`design/lentera`](design/lentera) | [Demo](https://levialfrz.netlify.app/demo/lentera/) |
| Netra — Template Web Product Specialist Oftalmologi | Desain | [`design/netra`](design/netra) | [Demo](https://levialfrz.netlify.app/demo/netra/) |
| Saji — Aplikasi Kasir Rumah Makan | Desain | [`design/saji`](design/saji) | [Demo](https://levialfrz.netlify.app/demo/saji/) |

### Punya repository sendiri

| Karya | Kategori | Repository | Demo / Unduh |
|---|---|---|---|
| TypeScript Todo App | Web | [todo-app](https://github.com/Levi50421905/todo-app) | [todo-app-ar23.vercel.app](https://todo-app-ar23.vercel.app/) |
| F1 Hub Dashboard | Web | [f1-hub](https://github.com/Levi50421905/f1-hub) | [f1-hub-ar.vercel.app](https://f1-hub-ar.vercel.app) |
| F1 Hub Mobile | Mobile | [F1-Hub-Mobile-APP](https://github.com/Levi50421905/F1-Hub-Mobile-APP) | [APK v2.0.0](https://github.com/Levi50421905/F1-Hub-Mobile-APP/releases/download/v2.0.0/f1-hub-v2.0.0.apk) |
| Sonarix | Desktop | [Music-Player-Sonarix](https://github.com/Levi50421905/Music-Player-Sonarix) | [Rilis v1.2.3](https://github.com/Levi50421905/Music-Player-Sonarix/releases/tag/v1.2.3) |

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
  // Tombol "Kode": folder di repo ini, atau repository sendiri
  const codeLink = p.type === 'repo'
    ? p.repoLink
    : `https://github.com/Levi50421905/kode-porto/tree/main/${p.path}`;

  // Gambar sampul: path di repo ini, atau URL lengkap
  const cover = p.cover && !p.cover.startsWith('http') ? `${BASE}/${p.cover}` : p.cover;

  // p.files berisi file yang bisa diunduh langsung: `${BASE}/${file.path}`
}
```

## Menambah karya baru

**Karya yang disimpan di sini (kode atau desain):**

1. Buat folder `<kategori>/<id>/`. Pakai id yang sama dengan di website, huruf kecil dan tanda hubung (contoh: `design/logo-noter`).
2. Isi folder dengan kode atau file desain, plus `README.md` singkat (lihat [`design/README.md`](design/README.md) untuk contoh desain).
3. Tambahkan entri ke `projects.json` sesuai `projects.schema.json`.
4. Tambahkan baris di tabel **Daftar karya** di atas.

**Karya yang punya repository sendiri:**

1. Tambahkan entri ke `projects.json` dengan `"type": "repo"` dan `repoLink` berisi alamat repository-nya. Tidak perlu membuat folder.
2. Tambahkan baris di tabel **Punya repository sendiri** di atas.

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

Kode yang disimpan di repo ini memakai lisensi [MIT](LICENSE). Pustaka pihak ketiga di dalamnya (CodeIgniter, Bootstrap, jQuery, Font Awesome) tetap memakai lisensinya masing-masing. Proyek yang punya repository sendiri mengikuti lisensi di repository tersebut.

## Kontak

- Website: [levialfrz.netlify.app](https://levialfrz.netlify.app)
- GitHub: [@Levi50421905](https://github.com/Levi50421905)
- Instagram: [@levialfrz_](https://instagram.com/levialfrz_)
- Email: levialfarezzi.dev@gmail.com
