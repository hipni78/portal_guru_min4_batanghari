# Kandidat integrasi native gerbang bel tunggal V3 — MIN 4 Batang Hari

30 Desember 2026, WIB. Proyek Android **terisolasi TEST ONLY**: `id.min4.bellgatepilot`.
Tidak memiliki akses internet, akun guru, portal aktif, Firebase, cloud atau audio. Tidak ada APK yang dibangun/dikirim pada tahap ini.

## Hasil aktual di lingkungan lokal

- Kompilasi Java kandidat menggunakan compiler OpenJDK 21 dengan source/target 17 (bukan Android SDK).
- 28/28 uji Java lulus: verifikasi tanda tangan ECDSA, state disk yang dipersistenkan, dan platform alarm mock.
- 6/6 uji adapter API-mock lulus: sumber `UnifiedScheduler`, `UnifiedReceiver`, `SqliteStore` dan instrumentation ikut dikompilasi terhadap API Android palsu. Mock SQLite bukan SQLite Android.
- Android SDK, Gradle dan emulator tidak tersedia di lingkungan lokal. **Build Android/alat nyata belum lulus** karena belum dijalankan.

## Batas dan desain

Scope: bel rutin yang bertumpang tindih dalam pilot saja. `LEGACY` dan `V3` adalah dua jalur PendingIntent dummy, bukan pemutar produksi yang disalin. Keduanya memakai grant jadwal dummy bertanda tangan dan receiver yang sama. Native adapter staged handover:
1. reserve epoch baru, pemilik lama masih aktif;
2. simpan identitas pending alarm target, arm semuanya;
3. validasi ulang grant, exact-alarm permission dan jarak aman; commit pemilik baru secara atomik;
4. baru batalkan alarm lama. Callback yang tersisa ditolak berdasarkan epoch/pemilik;
5. klaim account+waktu bersama dipersistenkan sebelum tindakan apa pun. Logout mencabut keadaan sebelum cancel.

Jika arm baru gagal, pemilik lama tetap; bila status commit tidak dapat dibaca, dua set alarm dapat tersisa, tetapi receiver menolak owner/epoch lama dan gagal tertutup jika DB bermasalah. Ini **at most once authorization**, bukan janji suara terdengar atau selalu tepat waktu. Kepemilikan dimiliki perangkat dan akun pilot, bukan lintas semua perangkat. Kebijakan 5 detik margin perpindahan adalah usulan konservatif untuk uji; bukan keputusan rilis.

## Jalankan ulang lokal

`bash test-jvm.sh`
`bash test-adapter-mock.sh`

Fakes di tools/mock-android HANYA untuk uji JVM dan tidak termasuk Android application source set.

## Uji nyata berikutnya (belum dijalankan)

Blueprint workflow `proposed-ci/test-bel-v3-unified-native.yml`: target branch pilot yang sudah ada; tidak ada deployment, hanya build APK uji untuk emulator API 34, bukti log (bukan APK). Persetujuan diperlukan sebelum mengubah GitHub. Instrumentation sendiri menolak perangkat bukan emulator.
Skenario: dua alarm untuk waktu yang sama, sengaja arm ulang callback lama setelah peralihan LEGACY→V3; bukti dua receipt nyata, 0 klaim legacy dan 1 V3. Kemudian rollback V3→LEGACY pada batas waktu berikutnya; 0 klaim V3 dan 1 legacy, total dua klaim SQLite persisten. Syarat log `PASS_ANDROID_UNIFIED_CUTOVER`. Pengujian terpisah dari endurance Doze/hemat baterai yang sebelumnya lulus dry-run.

## Integrasi Portal Guru (belum dilakukan)

Sumber audit sebelumnya: pilot commit 7c76da4eac66bdaa86f17822738bce577644ba29, DEV a2113ef8201a75b0d1d6b4f342d0be6b9b2e53a0, main bd44d64fdeb1c3a3e33edd3b54b6534e7b6b96e4.
Sebelum rilis, adapter produksi harus memberi timestamp kanonik, akun/sesi dan jenis event native terpercaya; ubah NativeBellScheduler dan BellAlarmReceiver agar kedua sumber hanya boleh memutar dari satu klaim sebelum BellAudioService. Jangan menerima boolean verifikasi/pemilik dari client. Pertahankan jalur dan kebijakan bel upacara/yasinan/masuk/pulang, libur dan bel khusus. FCM khusus dan prioritas audio bila bertabrakan masih membutuhkan pengujian terpisah. WebView tidak boleh menjadi pemutar tambahan ketika alarm native tersedia. Uji pada akun pilot dan HP fisik dengan persetujuan terpisah.
