# CBT ExamBrowser

Aplikasi Android berbasis kiosk browser untuk pelaksanaan ujian berbasis komputer (Computer Based Test/CBT) di lingkungan sekolah. Aplikasi ini berfungsi sebagai klien sisi siswa yang menampilkan halaman ujian dari server sekolah di dalam WebView, sekaligus menerapkan mekanisme penguncian perangkat untuk mencegah kecurangan selama ujian berlangsung.

## Daftar Isi

- [Gambaran Umum](#gambaran-umum)
- [Fitur](#fitur)
- [Arsitektur](#arsitektur)
- [Persyaratan Sistem](#persyaratan-sistem)
- [Instalasi](#instalasi)
- [Konfigurasi](#konfigurasi)
- [Cara Kerja Penguncian](#cara-kerja-penguncian)
- [Catatan Keamanan](#catatan-keamanan)
- [Status Proyek](#status-proyek)
- [Lisensi](#lisensi)
- [Kontribusi](#kontribusi)

## Gambaran Umum

CBT ExamBrowser dikembangkan untuk institusi pendidikan yang membutuhkan solusi ujian digital dengan kontrol perangkat yang ketat, tanpa bergantung pada sistem komersial berbayar. Aplikasi ini menangani sisi klien (perangkat siswa), sementara logika soal, penilaian, dan manajemen sesi ujian berjalan di server terpisah yang diakses melalui dashboard pengawas.

## Fitur

- **Mode kiosk** menggunakan Android Screen Pinning (`startLockTask`), dengan penonaktifan tombol Back dan Volume serta penyembunyian status/navigation bar. Overlay/floating window disembunyikan pada Android 12+ (`setHideOverlayWindows`).
- **Deteksi pelanggaran otomatis**, meliputi:
  - Aplikasi dipindahkan ke latar belakang atau diminimalkan (tenggang 0,7 detik)
  - Kehilangan fokus layar, termasuk akibat overlay atau aplikasi mengambang (tenggang 2,5 detik, dibatalkan bila fokus kembali)
  - Aktivasi mode split-screen atau multi-window
  - Layar dimatikan melalui tombol daya
  - Penutupan paksa aplikasi atau reboot perangkat (dikunci saat aplikasi dibuka kembali)
- **Penguncian darurat** — perangkat yang terdeteksi melanggar langsung masuk ke layar terkunci. Kunci dibuka lewat tombol **Buka Kunci** di dashboard pengawas (status sesi dibaca dari server) atau PIN pengawas yang dimasukkan di perangkat dan dicek ke server.
- **Konfigurasi server melalui pemindaian kode QR** atau input manual (tanpa PIN di perangkat).
- **Komunikasi API dengan tanda tangan HMAC-SHA256** untuk memvalidasi keaslian setiap permintaan antara klien dan server.
- **Penyimpanan data lokal terenkripsi** menggunakan `EncryptedSharedPreferences` (AES-256): alamat server, device ID, status sesi, dan token sesi perangkat. Tidak ada PIN yang disimpan di perangkat.
- **Layar dilindungi** (`FLAG_SECURE`): screenshot dan rekaman layar diblokir selama aplikasi aktif.

## Arsitektur

Aplikasi ini berperan sebagai *shell* kiosk dan lapisan enforcement di sisi klien. Konten ujian ditampilkan melalui WebView yang memuat halaman dari server sekolah. Komunikasi dua arah antara halaman web dan aplikasi native dilakukan melalui JavaScript bridge (`ExamBridge`):

| Method bridge | Dipanggil web saat | Efek di perangkat |
| --- | --- | --- |
| `getSignedHeaders(method, path)` | Setiap request API | Menyisipkan header `x-app-signature`, `x-app-timestamp`, `x-device-id` |
| `onExamStarted(sessionId, sessionToken, lockOnScreenOff)` | Ujian berhasil dimulai | Menyimpan sesi + token perangkat, menandai sesi aktif, mengaktifkan screen pinning |
| `onExamFinished(sessionId)` | Ujian selesai | Menghapus sesi lokal, melepas screen pinning |
| `onSessionLocked(sessionId, reason)` | Server mengunci sesi | Membuka layar terkunci |

Jumlah dan tipe argumen di sisi Kotlin **harus sama persis** dengan pemanggil JS. Bila berbeda, WebView melempar error `Method not found` dan ujian tidak akan terbuka meskipun server sudah membuat sesi. Method bridge juga harus dipanggil dengan `this` = objek bridge (pakai `bridgeInvoke` di `web/src/lib/api.ts`); kalau method-nya diambil dulu lalu dipanggil terpisah, WebView menolak dengan *"Java bridge method can't be invoked on a non-injected object"*.

Catatan implementasi penting:

- Token sesi perangkat (`x-session-token`) wajib dikirim pada heartbeat dan cek status. Tanpa token ini server membalas 403, sehingga pelanggaran tidak tercatat di dashboard dan sesi tidak ikut terkunci di server.
- Tombol **Buka Kunci** di dashboard merotasi token sesi dan mengosongkan `device_id`. Karena itu aplikasi mengecek status lewat `GET /api/student/exams` (cookie siswa), bukan `GET /api/student/sessions/{id}/status`.


Komponen server/dashboard pengawas tidak termasuk dalam repositori ini.

## Persyaratan Sistem

- Android 8.0 (API 26) ke atas
- Koneksi jaringan (WiFi) ke server ujian
- Kamera (opsional, untuk pemindaian kode QR)
- Server CBT di jaringan yang sama, dengan `CBT_APP_SECRET` yang cocok (lihat [Instalasi](#instalasi))

## Instalasi

1. Siapkan `local.properties` di root proyek (file ini **tidak** ikut ke-commit):

   ```properties
   sdk.dir=C:/Users/<user>/AppData/Local/Android/Sdk
   EXAM_SHARED_SECRET=<sama dengan CBT_APP_SECRET di server>
   ```

   Nilai `EXAM_SHARED_SECRET` harus **identik** dengan secret server. Ambil dari sisi server:

   - env `CBT_APP_SECRET` bila server dijalankan dengan variabel itu, atau
   - `server/data/.secrets.json` → `appSharedSecret`, atau
   - jalankan server sekali, buka file tersebut, lalu salin nilainya.

   Bila keduanya berbeda, setiap request APK ditolak server dengan pesan **"Signature aplikasi Android ExamBrowser tidak valid."**

2. Build:

   ```bash
   ./gradlew assembleDebug
   ```

   APK hasil build ada di `app/build/outputs/apk/debug/app-debug.apk`.

3. Pasang di HP siswa, lalu set alamat server lewat tombol **Server / QR** (atau scan QR dari dashboard guru).

## Konfigurasi

Nilai bawaan ada di `app/build.gradle.kts`:

| Bagian | Arti |
| --- | --- |
| `buildConfigField("String", "DEFAULT_SERVER_URL", …)` | Alamat server yang dipakai saat aplikasi pertama kali dibuka. Ganti ke IP statis server sekolah. |
| `EXAM_SHARED_SECRET` (dibaca dari `local.properties`) | Kunci HMAC. Sama dengan `CBT_APP_SECRET` server. Tidak ditulis di source code. |

Yang diatur di HP (bukan di build), lewat tombol **Server / QR** — hanya bisa dibuka saat tidak ada ujian aktif:

- **Alamat server** (http/https) atau hasil scan QR.
Tidak ada PIN yang disimpan di HP. PIN pengawas berasal dari **form ujian di dashboard** (`exitPin`, dibuat acak 6 angka saat ujian dibuat, bisa diganti kapan saja) dan diverifikasi ke server lewat `POST /api/student/sessions/:id/verify-pin`. Tombol PIN di APK hanya mengirim tebakan ke server — tidak ada nilai pembanding di perangkat.

## Cara Kerja Penguncian

1. Saat web memanggil `onExamStarted`, aplikasi menandai sesi aktif (`examActive`) dan masuk screen pinning.
2. Selama `examActive`:
   - tombol Home/Recents menimbulkan kehilangan fokus atau `onStop` → pelanggaran `APP_BACKGROUND`;
   - layar dimatikan → `SCREEN_OFF`;
   - split-screen → `SPLIT_SCREEN`;

   semuanya mengirim heartbeat pelanggaran ke server **dan** mengunci perangkat secara lokal (tetap terkunci walau offline).
3. Tombol **X** di kanan atas selama ujian meminta PIN pengawas; PIN dikirim ke server untuk diperiksa (10 percobaan / 5 menit per sesi). PIN salah → tetap di halaman ujian. Tanpa koneksi ke server, PIN tidak bisa dipakai — pakai tombol **Buka Kunci** di dashboard.
4. Aplikasi ditutup paksa atau HP di-reboot saat ujian berjalan: saat dibuka kembali langsung masuk layar terkunci.
5. Membuka kunci: guru menekan **Buka Kunci** di dashboard (aplikasi mengecek `GET /api/student/exams`), atau pengawas memasukkan PIN pengawas di HP (diverifikasi ke server).

## Catatan Keamanan

Bagian ini menjelaskan batas kemampuan aplikasi secara jujur, supaya sekolah tidak menganggapnya lebih kuat dari kenyataannya.

- **Screen pinning bersifat best-effort.** `startLockTask()` tanpa hak *device owner* menampilkan konfirmasi pinning ke pengguna, dan siswa masih bisa melepasnya dengan menekan lama Back + Recents. APK ini belum mendaftarkan `DeviceAdminReceiver`, jadi belum bisa dijadikan device owner. Penjagaan utama tetap deteksi pelanggaran + pengawasan guru, bukan kunci perangkat yang mustahil dilepas.
- **Kunci setelah keluar bergantung pada `examActive`.** Status sesi aktif hanya di-set oleh bridge `onExamStarted`. Kalau bridge gagal (mis. APK dan bundle web beda versi), seluruh mekanisme kunci tidak aktif. Setiap kali bundle web berubah, build ulang APK-nya.
- **Kunci lokal bisa direset siswa.** Menghapus data aplikasi (Settings → Apps → CBT ExamBrowser → Clear data) menghilangkan `examActive` dan PIN lokal. Sesi di server tetap ada dan tampil sebagai sesi berjalan; guru perlu menutup/mengunci sesi itu dari dashboard.
- **Deteksi pelanggaran berbasis klien dan heuristik.** Root, force-stop, atau aplikasi pihak ketiga bisa mengakali deteksi ini. Aplikasi ini bukan pengganti pengawasan manusia; nilainya adalah membuat kecurangan jadi repot dan tercatat di server.
- **Kunci HMAC bukan rahasia sejati.** `EXAM_SHARED_SECRET` tidak lagi ditanam di source code (diambil dari `local.properties` saat build), tetapi tetap ikut masuk ke dalam APK dan bisa diambil dari file APK. Anggap ini penghalang administratif, bukan rahasia kriptografis. Ganti nilainya di server dan APK bersamaan bila bocor.
- **PIN pengawas hidup di server, bukan di APK.** Nilainya `exams.exit_pin` (6 angka acak per ujian) dan bisa diganti dari dashboard kapan saja, jadi tidak ada PIN statis yang bisa dihafal siswa dari aplikasi. Batas tebakannya 10 percobaan / 5 menit per sesi. Yang tetap tidak bisa dicegah: siswa yang **melihat langsung** pengawas mengetik PIN-nya — untuk itu ganti PIN setelah ujian atau buka kunci lewat dashboard saja (audit di monitor).
- **Lalu lintas HTTP masih diizinkan** (`usesCleartextTraffic="true"` + `network_security_config` yang mengizinkan cleartext) karena server sekolah umumnya berjalan di LAN tanpa TLS. Bila nanti dipasang di belakang HTTPS (mis. Cloudflare Tunnel), cleartext bisa dimatikan dan alamat server diarahkan ke `https://`.
- **Server tetap pemegang keputusan.** Aplikasi hanya klien; penilaian, batas waktu, dan status sesi ditentukan server.

Laporan kerentanan keamanan dapat disampaikan melalui tab Issues atau jalur kontak yang disediakan pengelola repositori.

## Status Proyek

Build yang tersedia saat ini adalah build debug untuk keperluan pengembangan dan pengujian internal, belum ditujukan untuk distribusi produksi tanpa penyesuaian lebih lanjut sebagaimana disebutkan pada bagian Catatan Keamanan.

## Lisensi

Proyek ini dirilis di bawah [Apache License 2.0](LICENSE). Lisensi ini memperbolehkan penggunaan, modifikasi, dan distribusi ulang, termasuk untuk keperluan komersial dan closed-source, selama ketentuan lisensi dipatuhi (pencantuman atribusi dan salinan lisensi).

## Kontribusi

Proyek ini dikembangkan dengan tujuan membantu institusi pendidikan yang membutuhkan solusi CBT yang dapat diakses secara terbuka. Kontribusi dalam bentuk perbaikan bug, penambahan fitur, atau peningkatan keamanan sangat disambut baik.

Pengguna yang melakukan modifikasi, khususnya yang bersifat perbaikan umum dan bukan spesifik terhadap kebutuhan institusi tertentu, dianjurkan untuk mengirimkan kontribusi tersebut kembali ke repositori ini melalui Pull Request, sehingga manfaatnya dapat dirasakan oleh pengguna lain.

Tata cara kontribusi:

1. Fork repositori ini.
2. Buat branch baru (`git checkout -b fitur/nama-fitur`).
3. Lakukan perubahan dan commit dengan deskripsi yang jelas.
4. Push branch dan ajukan Pull Request.
5. Sertakan penjelasan mengenai perubahan yang dilakukan beserta alasannya.

Pertanyaan, laporan bug, atau usulan fitur dapat disampaikan melalui tab Issues.
