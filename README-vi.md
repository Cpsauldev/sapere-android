# <img src="metadata/sapere-icon.png" width="32" height="32" alt=""> Sapere

[English](README.md) |
[Español](README-es.md) |
[čeština](README-cs.md) |
[Deutsch](README-de.md) |
[中文 (简体中文, 中国)](README-zh-CN.md) |
[中文 (繁體, 台灣)](README-zh-TW.md) |
[العربية](README-ar.md) |
**Tiếng Việt** |
[Bahasa Indonesia](README-id.md)

Sapere là ứng dụng Android để viết tay, và để đọc hoặc nghe sách của bạn. Ứng dụng bắt nguồn
từ [Saber](https://github.com/saber-notes/saber) của Adil Hanney và có cùng giấy phép GPL-3.0.
Đây là phiên bản sửa đổi của Saber từ tháng 12 năm 2026, với **phần lõi được viết lại bằng
Rust**, giao diện mới bằng Kotlin và
[nhiều tính năng mà Saber không có](#những-gì-sapere-thêm-vào-saber).

Do [cpsauldev](https://github.com/Cpsauldev) thiết kế và được xây dựng cùng [Claude](https://claude.com/claude-code).

**Tải về từ [Releases](https://github.com/Cpsauldev/sapere-android/releases), [F-Droid](https://fdroid.cpsaul.com/fdroid/repo?fingerprint=D92167769A5DC22F9D9CF223E45D16C6315A7FC4F41E7F6258C3E683BD9750BA) hoặc [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).**
F-Droid và Obtainium cũng mang đến các bản cập nhật. Cần Android 8 trở lên, 64 bit.
Ứng dụng vẫn đang được thử nghiệm: [xem những gì còn lại](#còn-phải-thử).

Trang web: [sapere.cpsaul.com](https://sapere.cpsaul.com) (tiếng Anh và tiếng Tây Ban Nha)

## Phần lõi được viết lại bằng Rust

Saber được viết bằng Dart, với Flutter. Ở Sapere, phần lõi được viết lại bằng Rust và giao diện
bằng Kotlin, với Jetpack Compose và Material 3 Expressive. Phần lõi đảm nhiệm:

- **Ghi chú:** đọc và lưu định dạng của Saber, chỉnh sửa, hoàn tác và làm lại.
- **Nét vẽ:** tạo hình theo lực nhấn của bút và nhận ra đường thẳng, hình tròn, hình chữ nhật,
  hình tam giác và ngôi sao.
- **Mã hóa** các ghi chú được bảo vệ, bằng Argon2id và XChaCha20-Poly1305.
- **Sách:** mở các định dạng không phải EPUB hay PDF và tra từ trong từ điển.
- **Giọng đọc:** chạy ngay trên thiết bị các mô hình AI đọc sách thành tiếng.

Đọc một ghi chú 1,9 MB mất 3 mili giây với phần lõi này và 592 với mã Dart mà nó thay thế. Kết
quả đo trên máy tính, không phải trên máy tính bảng.

## Ảnh chụp màn hình

| Thư viện | Trình soạn thảo | Bìa sổ | Giao diện tối |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Thư viện"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Trình soạn thảo"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Bìa sổ"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Giao diện tối"> |

| Trên máy tính bảng | Ở chế độ mực điện tử |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="Trên máy tính bảng"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="Ở chế độ mực điện tử"> |

## Những gì Sapere thêm vào Saber

### Sách của bạn, cả dưới dạng sách nói

- **Biến các EPUB của bạn thành sách nói**, với giọng đọc AI chạy trên thiết bị, không cần kết
  nối và không cần tài khoản. Câu đang đọc được tô sáng và vẫn đọc tiếp khi tắt màn hình. Có hẹn
  giờ ngủ.
- Chọn từng giọng theo cách nghe, bằng tiếng Tây Ban Nha của Tây Ban Nha hoặc Mỹ Latinh, tiếng
  Anh, Đức và Pháp, và chỉ tải giọng đó (60 đến 230 MB). Trên điện thoại và máy tính bảng, không
  có trên màn hình mực điện tử.
- Thư viện sách với kệ riêng, tách khỏi sổ ghi chú. Mở được EPUB, PDF, MOBI, AZW3, KFX, FB2, CBZ,
  TXT, Markdown, HTML và Word (DOCX). Sách có bảo vệ chống sao chép chỉ mở được trong ứng dụng của
  cửa hàng bán sách.
- Tô sáng, dấu trang và ghi chú, gõ phím hoặc viết tay.
- Từ điển của Wiktionary và FreeDict, dùng ngoại tuyến, để tra và dịch từ.
- Cỡ chữ, phông chữ, giãn dòng, lề và màu trang.

### AI với gói bạn đã có

- Đăng nhập bằng tài khoản ChatGPT của bạn, không cần khóa API hay gói đăng ký khác, hoặc dùng
  khóa API Gemini của riêng bạn.
- Khoanh tròn nội dung trong sổ, hoặc chọn nó trong sách, để được giải thích, dịch hoặc tóm tắt.
  Công thức cũng được chép lại cho gọn.
- Chuyển chữ viết tay thành văn bản.
- Chỉ phần bạn khoanh tròn hoặc chọn mới được gửi đến OpenAI hoặc Google, và chỉ khi bạn yêu cầu.

### Sổ ghi chú

- Trang lật ngang như sách: vuốt, chạm vào mép hoặc dùng nút. Khi xoay ngang, hai trang hiện cùng
  lúc.
- Mẫu để lập kế hoạch: nhật ký chấm, ma trận Eisenhower và một ngày của Franklin. Mỗi trang có thể
  có mẫu riêng.
- Mục lục trong mỗi sổ, để quay lại trang bắt đầu một chủ đề.
- Ghi chú âm thanh, ghi trong khi viết hoặc thêm từ tệp. Mỗi ghi chú nằm ở trang của nó.
- Bìa với nhiều mẫu và màu, hoặc một bức ảnh.
- Các công cụ thu gọn vào một nút có thể kéo đến bất kỳ đâu, và chạm hai lần vào trang để ẩn các
  thanh. Tẩy còn có thể xóa những gì bạn khoanh tròn.
- Khi bạn dùng bút, ngón tay ngừng viết và di chuyển trang.

### Quyền riêng tư và sao lưu

- Ghi chú được bảo vệ bằng mật khẩu và mã hóa trên thiết bị. Mở khóa bằng vân tay hoặc mã PIN.
- Đồng bộ được mã hóa với Drime, bên cạnh Nextcloud, gồm cả sách cùng phần tô sáng, ghi chú và vị
  trí đang đọc.
- Sao lưu tự động các sổ, mỗi ngày một lần, vào Google Drive hoặc nơi khác, có mật khẩu nếu bạn
  muốn.
- Thùng rác: có thể khôi phục những gì đã xóa trong 30 ngày.

### Máy tính bảng, điện thoại và mực điện tử

- Giao diện cho từng kích thước, bằng 28 ngôn ngữ, không có màn hình tải khi mở sổ.
- Chế độ mực điện tử, tự bật trên những máy đọc mà ứng dụng nhận ra.

## Những gì giữ lại từ Saber

Định dạng ghi chú, nên mở được ghi chú của Saber, và những điều làm nên cái hay của nó: bút máy, bút
bi, bút chì, bút dạ quang, hình vẽ và con trỏ laser; viết lên PDF và ảnh; thư mục trong thư mục; bảng
trắng phủ kín màn hình; giao diện tối, cả trên trang; và đồng bộ được mã hóa với Nextcloud. Saber còn
có cho iPhone, Windows, Mac và Linux; Sapere chỉ dành cho Android.

## Máy đọc mực điện tử (thử nghiệm)

Hỗ trợ vẫn là thử nghiệm: được làm theo tài liệu và, với Lenovo, theo firmware của
máy. **Chưa có máy nào được thử trên thiết bị thật.**

Máy cần Android 8 trở lên, 64 bit, và cho phép cài APK. Nhiều mẫu của các hãng này
không đáp ứng.

| Máy đọc | Chế độ mực điện tử | Bút | Làm sạch màn hình |
| --- | --- | --- | --- |
| Lenovo Smart Paper (SP101FU) | Tự động | Hệ thống vẽ, nhanh hơn | Có, lúc tạm dừng hoặc từ menu |
| Onyx Boox | Tự động | Thường, chậm hơn. Bút nhanh nằm trong bản dựng riêng, không phát hành | Của máy đọc |
| Bigme, Boyue, Likebook, Meebook, HyRead, Supernote, Viwoods, inkBook, MobiScribe, Moaan inkPalm, Tolino, PocketBook, Crema, Ridi, Nook (BNRV), Hisense Touch, Sony Digital Paper, iFLYTEK | Tự động, theo hãng hoặc mẫu máy | Thường, chậm hơn | Của máy đọc |
| Máy khác dùng Android | Bật thủ công trong cài đặt của ứng dụng | Thường, chậm hơn | Của máy đọc |
| Kindle, Kobo và reMarkable | Không hỗ trợ: không dùng Android | | |

Chế độ này có giao diện xám sáng, không hoạt ảnh, lật trang ngay lập tức và dùng
menu đen trắng.

## Còn phải thử

Các bài kiểm thử tự động và kiểm tra trên Android giả lập đều đạt. Những việc sau
cần thiết bị và tài khoản thật:

- [ ] Viết bằng bút trên máy tính bảng: độ trễ, lực nhấn và việc tì tay.
- [ ] Cử chỉ của Xiaomi Focus Pen Pro: vuốt để lật trang, bóp để tẩy.
- [ ] Lenovo Smart Paper: bút của hệ thống, làm sạch màn hình và các chế độ nhanh.
- [ ] Máy đọc Onyx Boox, với bút thường và bút nhanh.
- [ ] Các máy đọc khác trong bảng.
- [ ] Mở khóa bằng vân tay.
- [ ] Đồng bộ với máy chủ Nextcloud thật và với Saber trên thiết bị khác.
- [ ] Đồng bộ với một tài khoản Drime thật.
- [ ] Sao lưu tự động vào một tài khoản Google Drive thật.
- [ ] Đăng nhập ChatGPT và nhận câu trả lời.
- [ ] Dùng khóa API Gemini.
- [ ] Chuyển chữ viết tay thật thành văn bản.
- [ ] Đọc sách trên thiết bị thật, nhất là máy mực điện tử, nơi tốc độ lật trang
      chưa được đo, và mở sách Kindle thật.
- [ ] Pin trong một ngày sử dụng.
- [ ] Bản dịch: Claude đã dịch 26 trong 28 ngôn ngữ và hầu hết các bản của tệp này;
      chưa có người bản ngữ nào xem lại.

## Xây dựng

Cần Java 21, Rust với đích `aarch64-linux-android`, Android SDK và NDK
28.2.13676358.

```sh
cd sapere-android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

Với `-Ptrial`, ứng dụng được cài như một ứng dụng khác và không động đến ghi chú
thật. Với `-Ponyx`, có kèm bút Onyx.

- `rust/sapere_core/`: phần lõi.
- `rust/sapere_speech/`: giọng đọc.
- `rust/pokka_core/`: bộ máy của một số giọng đọc, từ [Pokka](https://pypi.org/project/pokka-tts/), được điều chỉnh cho điện thoại.
- `rust/sapere_android/`: phần nối lõi với ứng dụng.
- `sapere-android/`: ứng dụng.

## Ghi công

[Saber](https://github.com/saber-notes/saber) là thành quả của Adil Hanney và những người đóng góp.
[Giấy phép](LICENSE.md).

[Chính sách quyền riêng tư](privacy_policy.md) bằng tiếng Anh.
