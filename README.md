# MuseKu

Aplikasi Android multi akun Muse buatan sendiri, clean-room, bukan aplikasi resmi Meta dan tidak berafiliasi dengan Meta.

## Fitur

- Slot multi akun Muse, sesi login tiap slot terpisah memakai AndroidX WebView multi profile, membuka muse.ai di dalam slot. Login dilakukan pengguna sendiri, tidak ada kredensial yang ditanam.
- Broadcast pesan ke akun terpilih dengan jeda dan status kirim per akun. Slot yang belum dibuka atau belum login dilaporkan gagal.
- Monitor slot: membaca judul halaman, tanda sedang bekerja, dan baris pemakaian yang benar-benar terbaca di halaman. Angka kuota tidak dikarang.
- Muse Talk lokal: ruangan, divisi, mention @nama, polling, approval izin antar slot yang dikelola.
- Stok konten, daftar skill, transfer skill antar slot, ekspor dan impor JSON.
- Statistik aktivitas tim lokal.
- Proxy global dan proxy per slot. Android WebView hanya mengizinkan satu proxy untuk seluruh aplikasi, jadi MuseKu memasang proxy slot yang sedang aktif. Cek IP tersedia. VPN memakai aplikasi VPN terpisah dengan izin sistem Android.
- Cek update dari rilis GitHub repo ini.
- Bahasa Indonesia dan Inggris, avatar inisial berwarna per slot, mode jaga slot tetap hidup saat aplikasi terbuka.

## Cara pakai

1. Pasang APK dari rilis terbaru.
2. Buka slot Akun 1, login akun Muse kamu di halaman muse.ai.
3. Kembali, tambah slot berikutnya, login akun lain.
4. Pakai tab Broadcast, Talk, Stok, dan Setelan.

## Build

APK dibangun GitHub Actions dari workflow `.github/workflows/build.yml`, bukan di mesin lokal. Package `id.dandie.museku`, versi 1.0.0.

## Versi 1.0.1

- Bar atas tidak lagi menembus status bar, bar bawah aman dari navigation bar.
- Logo MuseKu sendiri, ikon semua densitas dan adaptive icon.
- Halaman Akun, Monitor, Sesi, Pengaturan, Talk, Broadcast, Stok.
- Tab hangat, dock ganti slot, reset sesi per slot, tema Kertas/Gelap/Moss.
- Pusat pemberitahuan, diagnostik aman, log unduhan, notifikasi, kunci PIN.
- Template broadcast dan pencarian stok konten/skill.
