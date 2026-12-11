# CBT ExamBrowser

Aplikasi Android berbasis kiosk browser untuk pelaksanaan ujian berbasis komputer (Computer Based Test/CBT) di lingkungan sekolah. Aplikasi ini berfungsi sebagai klien sisi siswa yang menampilkan halaman ujian dari server sekolah di dalam WebView, sekaligus menerapkan mekanisme penguncian perangkat untuk mencegah kecurangan selama ujian berlangsung.

## Daftar Isi

- [Gambaran Umum](#gambaran-umum)
- [Fitur](#fitur)
- [Arsitektur](#arsitektur)
- [Persyaratan Sistem](#persyaratan-sistem)
- [Instalasi](#instalasi)
- [Konfigurasi](#konfigurasi)
- [Catatan Keamanan](#catatan-keamanan)
- [Status Proyek](#status-proyek)
- [Lisensi](#lisensi)
- [Kontribusi](#kontribusi)

## Gambaran Umum

CBT ExamBrowser dikembangkan untuk institusi pendidikan yang membutuhkan solusi ujian digital dengan kontrol perangkat yang ketat, tanpa bergantung pada sistem komersial berbayar. Aplikasi ini menangani sisi klien (perangkat siswa), sementara logika soal, penilaian, dan manajemen sesi ujian berjalan di server terpisah yang diakses melalui dashboard pengawas.

## Fitur

- **Mode kiosk penuh** menggunakan Android Screen Pinning (`startLockTask`), dengan penonaktifan tombol navigasi (Back, Volume) dan pencegahan overlay/floating window.
- **Deteksi pelanggaran otomatis**, meliputi:
  - Aplikasi dipindahkan ke latar belakang atau diminimalkan
  - Kehilangan fokus layar, termasuk akibat overlay atau aplikasi mengambang
  - Aktivasi mode split-screen atau multi-window
  - Layar dimatikan melalui tombol daya
  - Penutupan paksa aplikasi atau reboot perangkat
- **Penguncian darurat** — perangkat yang terdeteksi melanggar akan otomatis masuk ke layar terkunci, yang hanya dapat dibuka melalui reset dari dashboard pengawas atau PIN darurat lokal.
- **Konfigurasi server melalui pemindaian kode QR** atau input manual.
- **Komunikasi API dengan tanda tangan HMAC-SHA256** untuk memvalidasi keaslian setiap permintaan antara klien dan server.
- **Penyimpanan data lokal terenkripsi** menggunakan `EncryptedSharedPreferences` (AES-256).

## Arsitektur

Aplikasi ini berperan sebagai *shell* kiosk dan lapisan enforcement di sisi klien. Konten ujian ditampilkan melalui WebView yang memuat halaman dari server sekolah. Komunikasi dua arah antara halaman web dan aplikasi native dilakukan melalui JavaScript bridge (`ExamBridge`), yang mengekspos event seperti mulainya sesi ujian, berakhirnya sesi, dan penguncian akibat pelanggaran.

Komponen server/dashboard pengawas tidak termasuk dalam repositori ini.

## Persyaratan Sistem

- Android 8.0 (API 26) ke atas
- Koneksi jaringan (WiFi) ke server ujian
- Kamera (opsional, untuk pemindaian kode QR)

## Instalasi

```bash
git clone https://github.com/rafiikysn/apk-ujian.git
cd apk-ujian
./gradlew assembleDebug
```

APK hasil build akan tersedia di `app/build/outputs/apk/`.

## Konfigurasi

Alamat server dan parameter default dapat diatur melalui variabel build di `build.gradle` atau file environment, bukan ditanam langsung di kode sumber. Lihat bagian [Catatan Keamanan](#catatan-keamanan) untuk detail lebih lanjut.

## Catatan Keamanan

Dokumentasi ini mencantumkan beberapa hal yang perlu diperhatikan sebelum aplikasi digunakan pada lingkungan produksi:

- Build saat ini menggunakan `usesCleartextTraffic="true"` dan contoh alamat server berbasis HTTP. Untuk penggunaan produksi, disarankan menggunakan HTTPS dan menonaktifkan cleartext traffic.
- Kunci HMAC bersama (shared secret) pada build ini bersifat statis dan tertanam di kode sumber. Sebelum distribusi, nilai ini perlu dipindahkan ke mekanisme konfigurasi yang lebih aman (misalnya server-provisioned secret) dan dirotasi secara berkala.
- PIN darurat default sebaiknya diganti pada setiap instalasi dan tidak digunakan dalam bentuk bawaan.
- Deteksi pelanggaran bersifat berbasis heuristik pada sisi klien dan tidak menggantikan kontrol pengawas manusia sepenuhnya.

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
