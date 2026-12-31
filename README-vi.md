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

Sapere là ứng dụng ghi chú viết tay cho Android. Ứng dụng bắt nguồn từ
[Saber](https://github.com/saber-notes/saber) của Adil Hanney và có cùng giấy phép GPL-3.0.
Đây là phiên bản sửa đổi của Saber từ tháng 12 năm 2026.

Phần lõi viết bằng Rust, giao diện viết bằng Kotlin với Jetpack Compose và
Material 3 Expressive. Ghi chú được đọc và lưu theo định dạng của Saber. Cần
Android 8 trở lên, 64 bit.

Do [cpsauldev](https://github.com/Cpsauldev) thiết kế và được xây dựng cùng [Claude](https://claude.com/claude-code).

**Tải về tại [Releases](https://github.com/Cpsauldev/sapere-android/releases).** Ứng dụng vẫn đang được thử nghiệm: [xem những gì còn lại](#còn-phải-thử).

Để nhận bản cập nhật, hãy thêm vào [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).

## Ảnh chụp màn hình

| Thư viện | Trình soạn thảo | Bìa sổ | Giao diện tối |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Thư viện"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Trình soạn thảo"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Bìa sổ"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Giao diện tối"> |

| Trên máy tính bảng | Ở chế độ mực điện tử |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="Trên máy tính bảng"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="Ở chế độ mực điện tử"> |

## Tính năng

### Đọc và viết

- Trang lật ngang như sách: vuốt, chạm vào mép hoặc dùng nút. Thu phóng không làm
  lệch trang.
- Bút máy, bút bi, bút chì, bút dạ quang và hình vẽ. Tẩy còn có thể xóa những gì
  bạn khoanh tròn.
- Các công cụ thu gọn vào một nút mà bạn có thể kéo đến bất kỳ đâu. Nút này mở
  một thanh hẹp ở cạnh bên với công cụ, màu, hoàn tác và trang.
- Chạm hai lần vào trang để ẩn các thanh công cụ.
- Khi bạn dùng bút, ngón tay ngừng viết và di chuyển trang.
- Trợ lý đọc giải thích, dịch hoặc tóm tắt phần bạn khoanh tròn và chép lại công
  thức cho gọn.
- Chữ viết tay có thể chuyển thành văn bản.
- Cả hai dùng tài khoản ChatGPT hoặc khóa API Gemini của riêng bạn. Phần khoanh
  tròn được gửi đến OpenAI hoặc Google.

### Sách

- Sách có mục và kệ riêng, tách khỏi sổ ghi chú.
- Mở được EPUB, PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML và Word
  (DOCX). Sách có bảo vệ chống sao chép chỉ mở được trong ứng dụng của cửa hàng
  bán sách.
- Tô sáng, dấu trang và ghi chú, gõ phím hoặc viết tay. Trợ lý đọc làm việc với
  phần văn bản được chọn.
- Từ điển của Wiktionary và FreeDict, tải về một lần và dùng ngoại tuyến, để tra
  và dịch từ.
- Nghe sách EPUB như sách nói, với giọng đọc AI hoạt động ngoại tuyến: câu đang đọc
  được tô sáng và vẫn đọc tiếp khi tắt màn hình. Chọn giọng theo cách nghe, bằng
  tiếng Tây Ban Nha của Tây Ban Nha hoặc Mỹ Latinh, tiếng Anh, Đức và Pháp: nghe
  thử, xem dung lượng (60 đến 230 MB, ít hơn nếu đã có giọng khác) và chỉ tải giọng
  đó. Trên
  điện thoại và máy tính bảng, không có trên màn hình mực điện tử.
- Cỡ chữ, phông chữ, giãn dòng, lề và màu trang.
- Đồng bộ cùng sổ tay qua Drime, được mã hóa, kèm vị trí đang đọc, phần tô sáng,
  dấu trang và ghi chú. Chưa được sao lưu.

### Sắp xếp

- Bìa sổ: nhiều mẫu và màu, hoặc một bức ảnh.
- Thùng rác: có thể khôi phục những gì đã xóa trong 30 ngày.
- Ghi chú được bảo vệ bằng mật khẩu và mã hóa trên thiết bị. Mở khóa bằng vân tay,
  hoặc bằng mã PIN nếu không có đầu đọc.
- Sao lưu tự động, mỗi ngày một lần, vào Google Drive hoặc nơi khác, có mật khẩu
  nếu bạn muốn.

### Giao diện

- Giao diện cho điện thoại và máy tính bảng.
- Không có màn hình tải khi mở sổ.
- Chế độ mực điện tử, tự bật trên những máy đọc mà ứng dụng nhận ra.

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

- `rust/`: phần lõi, gồm định dạng ghi chú, nét vẽ và mã hóa.
- `sapere-android/`: ứng dụng.

## Ghi công

[Saber](https://github.com/saber-notes/saber) là thành quả của Adil Hanney và những người đóng góp.
[Giấy phép](LICENSE.md).

[Chính sách quyền riêng tư](privacy_policy.md) bằng tiếng Anh.
