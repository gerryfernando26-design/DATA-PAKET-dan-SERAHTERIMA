# Data Parcel & Serah Terima Parcel (Android APK + Google Sheets Online Sync)

Aplikasi Android siap build via **GitHub Actions** untuk:
1. Mendata paket masuk (input nomor AWB, Scan QR/Barcode, Foto → OCR Angka, pilihan Jenis Data & KET 2 kolom).
2. Membuat **Form Serah Terima Parcel** lengkap dengan Tanda Tangan Digital (**PIC Staging** & **Rider**), ekspor PNG, dan kirim langsung ke **WhatsApp**.
3. Sinkronisasi **online 2 arah** ke Google Spreadsheet Anda (`18W0CdSGQM4DI40NzHPZH6Y6WzLznDb-cN7J5MJRG1dc`) dengan antrean offline otomatis.

---

## Langkah 1 — Aktifkan Backend Google Sheets (`Code.gs`)

1. Buka Google Spreadsheet Anda:
   https://docs.google.com/spreadsheets/d/18W0CdSGQM4DI40NzHPZH6Y6WzLznDb-cN7J5MJRG1dc/edit
2. Klik menu **Ekstensi (Extensions) → Apps Script**.
3. Hapus kode default, lalu salin-tempel seluruh isi file **`Code.gs`** dari folder ini.
4. Klik **Simpan** (Ctrl+S / Cmd+S).
5. Klik **Terapkan (Deploy) → Deployment baru (New deployment)**.
6. Pilih jenis: **Aplikasi Web (Web app)**.
   - **Jalankan sebagai:** Saya (Me)
   - **Yang memiliki akses:** **Siapa saja (Anyone)** *(wajib agar aplikasi Android dapat mengirim data tanpa login)*
7. Klik **Terapkan**, beri izin akses, lalu salin **URL Aplikasi Web** yang berakhiran `/exec`.

Otomatis akan terbentuk 4 sheet rapi ber-header biru muda:
- `DATA_PARCEL` (hasil input bagian atas)
- `SERAH_TERIMA` (ringkasan form serah terima + TTD)
- `SERAH_TERIMA_DETAIL` (1 baris per AWB, siap difilter / pivot table)
- `SETTINGS` (pilihan `JENIS DATA` & `KET` tersinkron antar perangkat)

---

## Langkah 2 — Build File `.apk` via GitHub Actions

1. Ekstrak file ZIP ini di Mac/PC Anda.
2. Buat repository baru di GitHub (mis. `data-parcel-serah-terima`).
3. Upload **seluruh isi folder** ini ke repository tersebut — **pastikan folder tersembunyi `.github/workflows/build-apk.yml` ikut ter-upload**.
   - *Tips macOS Finder:* tekan `Command + Shift + .` (titik) untuk menampilkan folder `.github`.
4. Buka tab **Actions** di GitHub → workflow **Build Android APK** akan berjalan otomatis (atau klik **Run workflow**).
5. Setelah centang hijau ✅, klik run tersebut → bagian **Artifacts** → unduh **`DataParcel-SerahTerima-APK`**.
6. Ekstrak ZIP artifact untuk mendapatkan `app-debug.apk`, lalu instal di HP Android Anda.

---

## Langkah 3 — Hubungkan Aplikasi Android ke Spreadsheet

1. Buka aplikasi **Data Parcel & Serah Terima**.
2. Ketuk **☰ Menu** di pojok kanan atas → tab **SETTING**.
3. Tempel **URL Web App** (`.../exec`) dari Langkah 1 → klik **Simpan URL** → **Tes Koneksi**.
4. Atur 2 pilihan **JENIS DATA** serta daftar **KET** atas & bawah di tab **DATA IN**, lalu simpan.
