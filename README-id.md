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

Sapere adalah aplikasi Android untuk menulis dengan tangan, dan untuk membaca atau
mendengarkan bukumu. Aplikasi ini berawal dari [Saber](https://github.com/saber-notes/saber)
karya Adil Hanney dan memiliki lisensi yang sama, GPL-3.0. Sejak Desember 2026, ini adalah
versi Saber yang dimodifikasi, dengan **inti yang ditulis ulang dalam Rust**, antarmuka baru
dalam Kotlin, dan [banyak hal yang tidak ada di Saber](#yang-ditambahkan-sapere-pada-saber).

Dirancang oleh [cpsauldev](https://github.com/Cpsauldev) dan dibuat dengan [Claude](https://claude.com/claude-code).

**Unduh dari [Releases](https://github.com/Cpsauldev/sapere-android/releases), [F-Droid](https://fdroid.cpsaul.com/fdroid/repo?fingerprint=D92167769A5DC22F9D9CF223E45D16C6315A7FC4F41E7F6258C3E683BD9750BA), atau [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).**
F-Droid dan Obtainium juga membawa pembaruannya. Memerlukan Android 8 atau lebih baru 64-bit.
Aplikasi ini masih diuji: [lihat yang tersisa](#masih-harus-diuji).

Situs web: [sapere.cpsaul.com](https://sapere.cpsaul.com) (bahasa Inggris dan Spanyol)

## Inti yang ditulis ulang dalam Rust

Saber ditulis dalam Dart, dengan Flutter. Di Sapere, intinya ditulis ulang dalam Rust dan
antarmukanya dalam Kotlin, dengan Jetpack Compose dan Material 3 Expressive. Inti ini
menangani:

- **Catatan:** membaca dan menyimpan format Saber, menyunting, mengurungkan, dan mengulangi.
- **Goresan:** membentuknya menurut tekanan stylus dan mengenali garis, lingkaran, persegi
  panjang, segitiga, dan bintang.
- **Enkripsi** catatan yang dilindungi, dengan Argon2id dan XChaCha20-Poly1305.
- **Buku:** membuka format selain EPUB dan PDF, dan mencari kata di kamus.
- **Suara:** menjalankan model AI yang membacakan buku, langsung di perangkat.

Membaca catatan 1,9 MB memerlukan 3 milidetik dengan inti ini dan 592 dengan kode Dart yang
digantikannya. Diukur di komputer, bukan di tablet.

## Tangkapan layar

| Pustaka | Editor | Sampul | Tema gelap |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Pustaka"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Sampul"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Tema gelap"> |

| Di tablet | Dalam mode tinta elektronik |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="Di tablet"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="Dalam mode tinta elektronik"> |

## Yang ditambahkan Sapere pada Saber

### Bukumu, juga sebagai buku audio

- **Ubah EPUB milikmu menjadi buku audio**, dengan suara AI yang bekerja di perangkat, tanpa
  koneksi dan tanpa akun. Kalimat yang dibaca disorot, dan tetap berjalan saat layar mati.
  Ada pengatur waktu tidur.
- Pilih setiap suara dari bunyinya, dalam bahasa Spanyol dari Spanyol atau Amerika Latin,
  Inggris, Jerman, dan Prancis, lalu unduh suara itu saja (60 sampai 230 MB). Di ponsel dan
  tablet, tidak di tinta elektronik.
- Pustaka untuk buku dengan rak sendiri, terpisah dari buku catatan. Membuka EPUB, PDF, MOBI,
  AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML, dan Word (DOCX). Buku dengan perlindungan salinan
  hanya bisa dibuka di aplikasi tokonya.
- Sorotan, penanda, dan catatan, diketik atau ditulis tangan.
- Kamus dari Wiktionary dan FreeDict, yang bekerja luring, untuk mencari dan menerjemahkan
  kata.
- Ukuran teks, fon, jarak baris, margin, dan warna halaman.

### AI dengan paket yang sudah kamu miliki

- Masuk dengan akun ChatGPT-mu, tanpa kunci API dan tanpa langganan lain, atau pakai kunci API
  Gemini milikmu sendiri.
- Lingkari sesuatu di buku catatan, atau pilih di buku, untuk dijelaskan, diterjemahkan, atau
  diringkas. Rumus juga ditulis ulang dengan rapi.
- Ubah tulisan tangan menjadi teks.
- Hanya yang kamu lingkari atau pilih yang dikirim, ke OpenAI atau ke Google, dan hanya saat
  kamu memintanya.

### Buku catatan

- Halaman dibalik ke samping seperti buku: dengan mengusap, mengetuk tepi, atau dengan tombol.
  Dalam posisi mendatar, dua halaman tampil bersama.
- Templat untuk membuat rencana: jurnal titik, matriks Eisenhower, dan hari Franklin. Setiap
  halaman bisa memiliki templatnya sendiri.
- Daftar isi di setiap buku catatan, untuk kembali ke halaman tempat sebuah topik dimulai.
- Catatan audio, direkam sambil menulis atau ditambahkan dari berkas. Masing-masing tetap di
  halamannya.
- Sampul dengan beberapa desain dan warna, atau foto.
- Alat-alat dilipat menjadi satu tombol yang bisa diseret ke mana saja, dan mengetuk halaman
  dua kali menyembunyikan bilah. Penghapus juga bisa menghapus apa yang kamu lingkari.
- Saat kamu memakai stylus, jari berhenti menulis dan menggerakkan halaman.

### Privasi dan cadangan

- Catatan yang dilindungi kata sandi dan dienkripsi di perangkat. Dibuka dengan sidik jari atau
  PIN.
- Sinkronisasi terenkripsi dengan Drime, selain Nextcloud, termasuk buku beserta sorotan,
  catatan, dan posisi bacanya.
- Pencadangan otomatis buku catatan, sekali sehari, di Google Drive atau tempat lain, dengan
  kata sandi jika diinginkan.
- Tempat sampah: yang dihapus bisa dipulihkan selama 30 hari.

### Tablet, ponsel, dan tinta elektronik

- Antarmuka untuk setiap ukuran, dalam 28 bahasa, tanpa layar pemuatan saat membuka buku
  catatan.
- Mode tinta elektronik yang menyala sendiri pada pembaca yang dikenali.

## Yang dipertahankan dari Saber

Format catatannya, sehingga catatan Saber bisa dibuka, dan hal-hal yang membuatnya bagus: pulpen
tinta, bolpoin, pensil, stabilo, bentuk, dan penunjuk laser; menulis di atas PDF dan foto; folder
di dalam folder; papan tulis yang memenuhi layar; tema gelap, juga pada halaman; dan sinkronisasi
terenkripsi dengan Nextcloud. Saber juga tersedia untuk iPhone, Windows, Mac, dan Linux; Sapere
hanya untuk Android.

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

- `rust/sapere_core/`: inti.
- `rust/sapere_speech/`: suara.
- `rust/pokka_core/`: mesin untuk sebagian suara, dari [Pokka](https://pypi.org/project/pokka-tts/), disesuaikan untuk ponsel.
- `rust/sapere_android/`: penghubung inti dengan aplikasi.
- `sapere-android/`: aplikasinya.

## Kredit

[Saber](https://github.com/saber-notes/saber) adalah karya Adil Hanney dan para kontributornya.
[Lisensi](LICENSE.md).

[Kebijakan privasi](privacy_policy.md) dalam bahasa Inggris.
