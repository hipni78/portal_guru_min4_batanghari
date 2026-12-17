# Portal Guru MIN4 — Pengembangan Bel Android Tahap Awal

Versi pengembangan: `14.9.46-BEL-ANDROID-DEV`

## Yang diubah
- Workflow GitHub Actions menggunakan Gradle 8.13 yang sesuai dengan Android Gradle Plugin 8.13.2.
- Jadwal notifikasi native Android diambil dari `getDailyBellTimeline()` pada `index.html`; waktu bel sumber tidak diubah.
- Aplikasi menyimpan jadwal bergulir 7 hari dan memperbaruinya saat aplikasi aktif.
- Jadwal yang tersimpan dipulihkan setelah perangkat dinyalakan ulang.
- Android 13+ meminta izin notifikasi. Android 12+ diarahkan ke akses alarm tepat; jika tidak diberikan, sistem memakai alarm inexact.

## Batasan penting
- Ini tahap pengembangan, belum dinyatakan siap produksi dan belum diuji di perangkat fisik.
- Notifikasi native memakai bunyi alarm bawaan Android; narasi suara/voice TTS belum dijalankan ketika aplikasi tertutup.
- Jadwal hanya memuat peristiwa yang sudah ada pada `getDailyBellTimeline()`. Upacara Senin, Yasinan Bersama, pergantian jam pelajaran dan akhir ISOMA belum ditambahkan karena waktu resminya belum dikonfirmasi di sumber jadwal.
- Jadwal bergulir 7 hari diperbarui ketika aplikasi dibuka/aktif. Jika aplikasi tidak dibuka lebih dari 7 hari, jadwal dapat habis.
- Mode pilihan per guru (hanya saat aplikasi terbuka vs latar belakang) belum dibuat sebagai pengaturan terpisah. Toggle pengingat yang sudah ada tetap dihormati.
- Pengingat salat berbasis jadwal resmi Kemenag belum terintegrasi.

## Cara build yang aman
Gunakan cabang GitHub terpisah `pengembangan-bel-otomatis-v1`. Jangan push ke `main` dan jangan mengganti database. Jalankan workflow manual (`workflow_dispatch`) untuk menguji build.
