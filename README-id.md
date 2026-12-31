# <img src="metadata/sapere-icon.png" width="32" height="32" alt=""> Sapere

[English](README.md) |
[Español](README-es.md) |
[čeština](README-cs.md) |
[Deutsch](README-de.md) |
[中文 (简体中文, 中国)](README-zh-CN.md) |
[中文 (繁體, 台灣)](README-zh-TW.md) |
[العربية](README-ar.md) |
[Tiếng Việt](README-vi.md) |
**Bahasa Indonesia**

Sapere adalah aplikasi catatan tulisan tangan untuk Android. Aplikasi ini berawal
dari [Saber](https://github.com/saber-notes/saber) karya Adil Hanney dan memiliki lisensi yang sama, GPL-3.0.
Sejak Desember 2026, ini adalah versi Saber yang dimodifikasi.

Intinya ditulis dalam Rust dan antarmukanya dalam Kotlin, dengan Jetpack Compose
dan Material 3 Expressive. Catatan dibaca dan disimpan dalam format Saber.
Memerlukan Android 8 atau lebih baru 64-bit.

Dirancang oleh [cpsauldev](https://github.com/Cpsauldev) dan dibuat dengan [Claude](https://claude.com/claude-code).

**Unduh dari [Releases](https://github.com/Cpsauldev/sapere-android/releases).** Aplikasi ini masih diuji: [lihat yang tersisa](#masih-harus-diuji).

Untuk mendapat pembaruan, tambahkan ke [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).

## Tangkapan layar

| Pustaka | Editor | Sampul | Tema gelap |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Pustaka"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Sampul"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Tema gelap"> |

| Di tablet | Dalam mode tinta elektronik |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="Di tablet"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="Dalam mode tinta elektronik"> |

## Fitur

### Membaca dan menulis

- Halaman dibalik ke samping seperti buku: dengan mengusap, mengetuk tepi, atau
  dengan tombol. Zoom tidak menggeser halaman.
- Pulpen tinta, bolpoin, pensil, stabilo, dan bentuk. Penghapus juga bisa
  menghapus apa yang kamu lingkari.
- Alat-alat dilipat menjadi satu tombol yang bisa diseret ke mana saja. Tombol itu
  membuka bilah sempit di samping berisi alat, warna, urungkan, dan halaman.
- Ketuk halaman dua kali untuk menyembunyikan bilah.
- Saat kamu memakai stylus, jari berhenti menulis dan menggerakkan halaman.
- Asisten membaca menjelaskan, menerjemahkan, atau meringkas apa yang kamu
  lingkari, dan menulis ulang rumus.
- Tulisan tangan bisa diubah menjadi teks.
- Keduanya memakai akun ChatGPT atau kunci API Gemini milikmu sendiri. Bagian
  yang dilingkari dikirim ke OpenAI atau ke Google.

### Buku

- Buku memiliki bagian dan rak sendiri, terpisah dari buku catatan.
- Membuka EPUB, PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML, dan Word
  (DOCX). Buku dengan perlindungan salinan hanya bisa dibuka di aplikasi
  tokonya.
- Sorotan, penanda, dan catatan, diketik atau ditulis tangan. Asisten membaca
  bekerja dengan teks yang dipilih.
- Kamus dari Wiktionary dan FreeDict, diunduh sekali dan dipakai luring, untuk
  mencari dan menerjemahkan kata.
- Mendengarkan EPUB seperti buku audio, dengan suara AI yang bekerja luring: kalimat
  yang dibaca disorot, dan tetap berjalan saat layar mati. Pilih suara dari
  bunyinya, dalam bahasa Spanyol dari Spanyol atau Amerika Latin, Inggris, Jerman,
  dan Prancis: dengarkan contohnya, lihat ukurannya (60 sampai 230 MB, dan lebih
  kecil jika sudah punya yang lain), lalu unduh suara itu saja. Di ponsel dan tablet, tidak di tinta
  elektronik.
- Ukuran teks, fon, jarak baris, margin, dan warna halaman.
- Disinkronkan bersama buku catatan lewat Drime, terenkripsi, dengan posisi baca,
  sorotan, penanda, dan catatan. Belum ikut dicadangkan.

### Mengatur

- Sampul buku catatan: beberapa desain dan warna, atau foto.
- Tempat sampah: yang dihapus bisa dipulihkan selama 30 hari.
- Catatan yang dilindungi kata sandi dan dienkripsi di perangkat. Dibuka dengan sidik
  jari, atau dengan PIN jika tidak ada pemindainya.
- Pencadangan otomatis, sekali sehari, di Google Drive atau tempat lain, dengan
  kata sandi jika diinginkan.

### Antarmuka

- Antarmuka untuk ponsel dan tablet.
- Tidak ada layar pemuatan saat membuka buku catatan.
- Mode tinta elektronik yang menyala sendiri pada pembaca yang dikenali.

## Pembaca tinta elektronik (eksperimental)

Dukungannya eksperimental: dibuat dari dokumentasi dan, untuk Lenovo, dari
firmware-nya. **Belum ada yang diuji di perangkatnya.**

Pembaca memerlukan Android 8 atau lebih baru 64-bit dan harus mengizinkan pemasangan
APK. Banyak model dari merek-merek ini tidak memenuhinya.

| Pembaca | Mode tinta elektronik | Stylus | Membersihkan layar |
| --- | --- | --- | --- |
| Lenovo Smart Paper (SP101FU) | Otomatis | Digambar oleh sistem, lebih cepat | Ya, saat jeda atau dari menu |
| Onyx Boox | Otomatis | Biasa, lebih lambat. Yang cepat ada di build terpisah yang tidak dirilis | Milik pembaca itu sendiri |
| Bigme, Boyue, Likebook, Meebook, HyRead, Supernote, Viwoods, inkBook, MobiScribe, Moaan inkPalm, Tolino, PocketBook, Crema, Ridi, Nook (BNRV), Hisense Touch, Sony Digital Paper, iFLYTEK | Otomatis, menurut merek atau model | Biasa, lebih lambat | Milik pembaca itu sendiri |
| Lainnya dengan Android | Manual, di pengaturan aplikasi | Biasa, lebih lambat | Milik pembaca itu sendiri |
| Kindle, Kobo, dan reMarkable | Tidak didukung: tidak memakai Android | | |

Mode ini memakai tema abu-abu terang tanpa animasi, langsung membalik halaman, dan
memakai menu hitam putih.

## Masih harus diuji

Uji otomatis dan pemeriksaan di Android teremulasi lulus. Berikut ini memerlukan
perangkat dan akun sungguhan:

- [ ] Menulis dengan stylus di tablet: jeda, tekanan, dan menyandarkan tangan.
- [ ] Gestur Xiaomi Focus Pen Pro: geser untuk membalik halaman, tekan untuk menghapus.
- [ ] Lenovo Smart Paper: stylus sistem, pembersihan layar, dan mode cepat.
- [ ] Pembaca Onyx Boox, dengan stylus biasa dan yang cepat.
- [ ] Pembaca lain di tabel.
- [ ] Membuka dengan sidik jari.
- [ ] Sinkronisasi dengan server Nextcloud sungguhan dan dengan Saber di perangkat lain.
- [ ] Sinkronisasi dengan akun Drime sungguhan.
- [ ] Pencadangan otomatis di akun Google Drive sungguhan.
- [ ] Masuk ke ChatGPT dan mendapat jawaban.
- [ ] Memakai kunci API Gemini.
- [ ] Mengubah tulisan tangan sungguhan menjadi teks.
- [ ] Membaca buku di perangkat sungguhan, terutama dengan tinta elektronik,
      yang kecepatan membalik halamannya belum diukur, dan membuka buku Kindle
      asli.
- [ ] Baterai selama sehari pemakaian.
- [ ] Terjemahan: Claude menerjemahkan 26 dari 28 bahasa dan sebagian besar versi
      berkas ini, dan belum ada penutur asli yang memeriksanya.

## Membangun

Kamu memerlukan Java 21, Rust dengan target `aarch64-linux-android`, Android SDK,
dan NDK 28.2.13676358.

```sh
cd sapere-android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

Dengan `-Ptrial`, aplikasi dipasang sebagai aplikasi lain tanpa menyentuh catatan
yang asli. Dengan `-Ponyx`, stylus Onyx disertakan.

- `rust/`: inti, dengan format catatan, goresan, dan enkripsi.
- `sapere-android/`: aplikasinya.

## Kredit

[Saber](https://github.com/saber-notes/saber) adalah karya Adil Hanney dan para kontributornya.
[Lisensi](LICENSE.md).

[Kebijakan privasi](privacy_policy.md) dalam bahasa Inggris.
