# Auto Update APK — kanal DEV

Branch tunggal: `portal-laptop-responsive-dev-20261219`. Package tetap
`com.min4batanghari.portal.dev`; gunakan keystore permanen DEV dan secrets
yang sudah ada. Jangan memasang APK stable di kanal ini.

## Uji awal (belum mengaktifkan distribusi)
1. Setelah push, buka Actions > Build Android APK - Portal Guru MIN 4.
2. Unduh artifact Portal-Guru-MIN4-Batang-Hari / Portal-Guru-MIN4-DEV-update.
   Ekstrak ZIP dan pasang APK 14.9.67-DEV di atas APK DEV lama (jangan uninstall).
3. Cek akun, jadwal, notifikasi, menu SKP dan Google Drive. Tekan Cek pembaruan APK:
   jika belum ada release DEV yang lebih tinggi, tampil pesan tidak ada pembaruan.
   Uji juga tanpa internet; aplikasi harus tetap bisa digunakan.
4. Untuk uji end-to-end, naikkan versionCode dan versionName APK DEV (juga
   CURRENT_VERSION MainActivity), lalu build lagi. Jangan memakai versionCode lama.
5. Publikasikan release DEV opsional pada tahap uji HP terbatas saja jika semua
   pengguna bootstrap siap menerima notifikasi update; kanal publik bukan sistem pilot
   per akun. Bandingkan tanda tangan APK dengan APK lama menggunakan apksigner.
6. Cek dialog, persentase, izin instalasi dari sumber ini, batal, instalasi, login
   dan data, serta nomor versi. Uji file rusak/manifest salah dan tanda tangan berbeda:
   update harus ditolak. Jangan mempublikasikan APK rusak ke kanal guru.
7. Setelah lolos, uji opsi wajib (dialog tanpa tombol Nanti; keluar atau pasang).
   Offline atau metadata belum valid tidak mengunci aplikasi.

## Rilis berikutnya
- GitHub Actions > Build Android APK - Portal Guru MIN 4 > Run workflow;
  pilih **branch DEV yang sama**, centang prepare_dev_release, isi notes,
  pilih mandatory hanya bila perlu. Workflow membangun, memvalidasi tanda tangan
  APK dan menyiapkan draft prerelease; tidak mempublikasikan otomatis.
- Alternatif jika workflow dispatch belum terdeteksi: build push menghasilkan
  artifact Portal-Guru-MIN4-DEV-update berisi APK dan metadata.
  Buat draft GitHub Release dengan tag baru portal-min4-dev-VERSIONCODE;
  targetkan commit hasil build, unggah kedua file tanpa mengubah namanya.
- Setelah verifikasi, publish draft sebagai prerelease. Jangan pilih latest/stable.
  APK updater mencari release DEV terpublikasi dengan versionCode tertinggi,
  tidak mengambil release stable. Hanya APK yang lebih baru diproses.
- Jangan menimpa tag/aset versi yang sudah dirilis. Bila ada masalah, buat versi
  koreksi dengan versionCode lebih tinggi. Hapus/draft-kan release yang tidak boleh
  ditawarkan lagi jika dibutuhkan.
- Android tetap membutuhkan persetujuan installer. Tidak ada uninstall atau reset
  data. Izin instalasi dari Portal Guru dapat diminta pertama kali.
- Pemeriksaan otomatis berlangsung saat aplikasi muncul (maksimal satu kali
  setiap 30 menit per proses), bukan saat aplikasi mati. Cek manual tersedia
  setiap saat kecuali proses download/install sedang aktif.

## WebView
GitHub Pages dan kode live HTML lama dibiarkan. Untuk DEV, MainActivity memang
memakai file:///android_asset/index.html, sehingga versi produksi tidak menimpa
HTML DEV, dan bridge SKP Drive mempertahankan origin yang diizinkan. Artifact
memuat index.html terbaru pada saat build. Live-update HTML jarak jauh untuk DEV
belum diaktifkan; memindahkan origin/cache berpotensi mengganggu akun/Drive.
