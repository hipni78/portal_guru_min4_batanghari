# Bel Khusus — Portal Guru MIN4 DEV (14.9.82, tahap uji konfigurasi)

Status: kode disiapkan, jangan menerbitkan APK sebagai update otomatis sampai konfigurasi Firebase dan pengujian perangkat selesai.

## Project
- Firebase project: `portal-guru-min4-dev` (Spark, tanpa Analytics/Gemini).
- Android app: `com.min4batanghari.portal.dev`.
- Konfigurasi klien **google-services.json** terpasang di `android-webview-app/app/google-services.json`, sesuai registrasi Android DEV. Ini bukan private key; jangan menambahkan credential server/service account.
- Gradle dan receiver sudah disiapkan; jika file config belum ada, build dapat dibuat tetapi FCM tidak aktif.

## Apps Script (deployment yang sama)
- Cocokkan Code.gs di repository dengan file yang benar-benar terpasang sebelum deployment; tambahkan hanya perubahan Bel Khusus dan jangan menimpa perbaikan lokal lain.
- FCM HTTP v1 menggunakan `ScriptApp.getOAuthToken()` dari pemilik deployment, tanpa menyimpan private key.
- Verifikasi akun eksekusi Apps Script punya hak FCM send di proyek ini dan API Firebase Cloud Messaging aktif. Periksa scope OAuth yang sedang digunakan dalam manifest Apps Script; pertahankan semua scope lama dan tambahkan `https://www.googleapis.com/auth/firebase.messaging` sebelum otorisasi ulang dan deployment baru. Jangan mengganti manifest lama dengan contoh minimal.
- **Jangan set** Script Property `PORTAL_BEL_FCM_ENABLED=true` sampai aplikasi dikonfigurasi, deployment diotorisasi, dan scope diperiksa. Default nonaktif.
- Setelah pengujian lokal berhasil dan atas persetujuan Wakakur, mode tes FCM dapat diaktifkan dengan property tersebut. Pertahankan `PORTAL_BEL_FCM_BROADCAST_ENABLED` kosong/false: server hanya menerima tujuan `self`. Pengiriman guru/tendik/semua membutuhkan property kedua dan persetujuan setelah pengujian.
- Hanya sesi server GR-08 / wakakur dengan akun aktif dan sudah mengganti sandi dapat melihat/mengirim riwayat/status. Device register menggunakan sesi sah, bukti instalasi, dan token FCM. Token dan bukti tidak dikembalikan pada riwayat.
- FCM acceptance bukan konfirmasi pemutaran audio; receipt adalah konfirmasi perangkat menerima data. Pesan lama melewati TTL 5 menit tidak diputar. Tidak ada broadcast topik publik.
- Saat sesi habis atau akun dicabut, perangkat tidak dipilih oleh server; logout membersihkan ikatan lokal.

## Pengujian sebelum rilis
1. Build APK signed DEV dengan konfigurasi yang tepat; instal di satu HP uji tanpa uninstall versi sebelumnya.
2. Login GR-08, cek status perangkat terdaftar. Test suara lokal, lalu **Tes ke HP saya** (jangan pilih semua).
3. Uji saat layar aktif, terkunci dan aplikasi di latar belakang. Verifikasi penerimaan dan narasi persis; cek izin dan volume. Android force-stop, offline atau pembatasan sistem dapat mencegah penerimaan.
4. Uji dengan akun biasa: menu pengiriman tidak tampil, server menolak request send walaupun UI dimanipulasi.
5. Uji akun tendik dan guru, logout/expired session, pengiriman duplikat serta TTL. Pastikan jadwal bel reguler v14.9.80 tetap.
6. Rilis opsional hanya atas persetujuan setelah lulus uji. Jangan mengubah branch master.

Tahap ini: kirim sekarang, tes ke perangkat sendiri, nada dan narasi editable, target guru/tendik/semua, riwayat serta receipt best-effort. Bel khusus **tidak** otomatis membatalkan bel reguler. Penjadwalan pengiriman masa depan dan pembatalan jadwal tersisa dipisahkan untuk uji lanjutan.
