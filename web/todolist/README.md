# Web Manajemen Tugas

Aplikasi to-do list untuk mencatat, mengelola, dan memantau progres tugas. Setiap tugas punya mata kuliah/subjek, deadline, dan status.

![Tampilan](cover.png)

**Teknologi:** HTML, CSS, JavaScript, Node.js, Express, MongoDB Atlas (Mongoose)

- Demo: [my-todolist-ar.netlify.app](https://my-todolist-ar.netlify.app/)
- Dokumentasi: [levialfrz.netlify.app](https://levialfrz.netlify.app/assets/project/Web/Dokumentasi/todolist.html)

## Isi folder

```
todolist/
├── front-end/   # index.html, style.css, script.js (di-deploy ke Netlify)
└── back-end/    # server.js: REST API Express + MongoDB
```

## API

| Method | Endpoint | Fungsi |
|---|---|---|
| GET | `/tasks` | Ambil semua tugas |
| POST | `/tasks` | Tambah tugas |
| PUT | `/tasks/:id` | Ubah tugas |
| DELETE | `/tasks/:id` | Hapus tugas |

## Cara menjalankan

### Back-end

```bash
cd back-end
npm install
cp .env.example .env   # lalu isi MONGODB_URI
npm start              # jalan di http://localhost:3000
```

### Front-end

1. Di `front-end/script.js`, ubah `API_URL` ke back-end lokal:
   ```js
   const API_URL = 'http://localhost:3000/tasks';
   ```
2. Jalankan front-end di port yang diizinkan CORS (`3000` atau `5000`), misalnya:
   ```bash
   cd front-end
   npx serve -l 5000
   ```
3. Buka `http://localhost:5000`.

Daftar origin yang diizinkan ada di `allowedOrigins` dalam `back-end/server.js`. Tambahkan domain kamu sendiri kalau di-deploy ke tempat lain.
