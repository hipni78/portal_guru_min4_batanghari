# Rencana Migrasi Sinkronisasi Multi-User MIN4

Status: tahap audit dan persiapan. Belum diterapkan ke deployment produksi.

## Aturan keselamatan
1. Jangan menghapus, mengosongkan, atau mengganti spreadsheet produksi.
2. Jangan mengubah URL deployment GAS pada aplikasi produksi selama pengujian.
3. Jangan mengganti branch main dengan branch pengembangan sebelum seluruh tes lulus.
4. Buat salinan spreadsheet untuk pengujian; data produksi hanya dibaca saat audit.
5. Setiap migrasi harus memiliki backup, daftar sheet, jumlah baris, dan prosedur pemulihan.

## Temuan pada implementasi awal
- Penyimpanan utama menggunakan satu objek `fullState`.
- Penulisan memakai `LockService`, tetapi payload perangkat masih dapat berisi snapshot lama.
- Klien mengirim POST dengan `mode: no-cors`; klien tidak dapat membaca respons sukses server.
- Antrean klien menandai item sebagai SENT setelah dispatch, bukan setelah server mengonfirmasi penyimpanan.
- Tabel state dan tabel terstruktur ditulis dari snapshot yang sama.
- Identitas yang dikirim klien tidak boleh dianggap sebagai autentikasi/otorisasi.

## Tahapan migrasi yang disarankan
### Tahap 1 — baseline
- Pertahankan `DB_PORTAL_STATE` dan seluruh tabel lama.
- Ekspor backup spreadsheet dan catat jumlah baris setiap sheet.
- Uji endpoint hanya pada salinan spreadsheet.

### Tahap 2 — event ledger
- Tambahkan tabel append-only untuk perubahan, dengan kolom: event_id, actor_id, actor_name, entity_type, entity_id, operation, client_timestamp, server_timestamp, payload_json, status.
- Terapkan idempotensi berdasarkan event_id agar retry tidak membuat duplikasi.
- Jangan menerima actor_id dari klien sebagai bukti identitas; validasi identitas/izin di sisi server sebelum event diterapkan.
- Terapkan validasi tipe data dan whitelist entity/operation.

### Tahap 3 — pembacaan dan penulisan
- Klien mengirim perubahan kecil (patch/event), bukan seluruh fullState.
- Server membaca versi entitas saat ini, memvalidasi versi dasar, menerapkan patch di dalam lock, lalu menulis event dan data.
- Respons JSON harus mengembalikan ok, event_id, server_timestamp, entity_version, dan konflik bila ada.
- Klien hanya mengubah status antrean menjadi ACKNOWLEDGED setelah membaca respons server yang valid.

### Tahap 4 — uji konflik
- Dua perangkat mengubah entitas berbeda: kedua perubahan harus tersimpan.
- Dua perangkat mengubah entitas yang sama dari versi dasar sama: satu diterima, lainnya mendapat konflik yang dapat diselesaikan.
- Retry event yang sama: tidak menambah baris duplikat.
- Simulasi jaringan putus: antrean tetap PENDING sampai server mengonfirmasi.
- Uji pull setelah push dari perangkat lain.

### Tahap 5 — rilis
- Jalankan uji pada salinan database.
- Bandingkan jumlah baris dan checksum data sebelum/sesudah.
- Rilis bertahap hanya setelah persetujuan dan backup terverifikasi.

## Konfigurasi rahasia
Token Fonnte tidak boleh ditulis di source code atau dikirim ke klien. Simpan sebagai Apps Script **Script Property** bernama `FONNTE_TOKEN`. Rotasi token yang pernah terekspos sebelum mengaktifkan notifikasi produksi.

## Catatan
File `Code.gs` pada folder ini adalah baseline pengembangan yang sudah disanitasi dari token tertanam. Ini bukan deployment produksi dan belum mengubah spreadsheet.


## Implementasi awal event ledger (belum produksi)
File Code.gs kini memiliki endpoint uji:
- POST action=event_append: menerima event dengan eventId, entityType, entityId, operation, baseVersion, data, actorId, actorName.
- GET action=event_pull: membaca event setelah timestamp tertentu dengan batas maksimum 500.
- Tabel baru dibuat otomatis bernama TB_SYNC_EVENTS.
- eventId bersifat idempoten; baseVersion diperiksa di bawah ScriptLock; versi entitas bertambah satu saat event diterima.

### Batasan keamanan dan kelengkapan
- Actor ID/nama saat ini hanya klaim dari klien. Status event ditandai ACCEPTED_UNAUTHENTICATED. Ini BUKAN autentikasi dan tidak boleh dipakai sebagai bukti siapa yang benar-benar mengubah data.
- event_pull belum dibatasi peran dan saat ini tidak boleh dipublikasikan untuk penggunaan data nyata.
- Event ledger belum menerapkan perubahan ke tabel utama maupun DB_PORTAL_STATE. Endpoint ini hanya menerima dan mencatat event untuk pengujian konkurensi.
- Belum ada pengujian langsung ke Apps Script dan spreadsheet salinan. Jangan deploy atau hubungkan endpoint ini ke aplikasi pengguna.
- Sebelum produksi, wajib tambahkan autentikasi server-side, otorisasi per entitas, validasi skema per jenis data, pembatasan akses pull, mekanisme retensi/paginasi, dan proses apply event atomik ke data utama.
