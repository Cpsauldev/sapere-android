# <img src="metadata/sapere-icon.png" width="32" height="32" alt=""> Sapere

[English](README.md) |
[Español](README-es.md) |
[čeština](README-cs.md) |
[Deutsch](README-de.md) |
**中文 (简体中文, 中国)** |
[中文 (繁體, 台灣)](README-zh-TW.md) |
[العربية](README-ar.md) |
[Tiếng Việt](README-vi.md) |
[Bahasa Indonesia](README-id.md)

Sapere 是一款 Android 应用，用来手写笔记，也用来阅读或聆听你自己的图书。它源自 Adil Hanney 的
[Saber](https://github.com/saber-notes/saber)，采用相同的许可证 GPL-3.0。自 2026 年 12 月起，它是
Saber 的修改版本：**核心用 Rust 重写**，界面用 Kotlin 全新编写，并有[许多 Saber 没有的功能](#sapere-为-saber-增加了什么)。

由 [cpsauldev](https://github.com/Cpsauldev) 设计，使用 [Claude](https://claude.com/claude-code) 构建。

**请从 [Releases](https://github.com/Cpsauldev/sapere-android/releases)、[F-Droid](https://fdroid.cpsaul.com/fdroid/repo?fingerprint=D92167769A5DC22F9D9CF223E45D16C6315A7FC4F41E7F6258C3E683BD9750BA) 或 [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android) 获取。**
F-Droid 和 Obtainium 还会提供更新。需要 64 位的 Android 8 或更高版本。应用仍在测试中：[查看尚待测试的内容](#尚待测试)。

网站：[sapere.cpsaul.com](https://sapere.cpsaul.com)（英文和西班牙文）

## 用 Rust 重写的核心

Saber 使用 Dart 和 Flutter 编写。在 Sapere 中，核心用 Rust 重写，界面用 Kotlin 编写，采用 Jetpack Compose
和 Material 3 Expressive。核心负责：

- **笔记**：读取和保存 Saber 的格式，并处理编辑、撤销和重做。
- **笔迹**：根据触控笔的压力生成形状，并识别直线、圆形、矩形、三角形和星形。
- **加密**：使用 Argon2id 和 XChaCha20-Poly1305 加密受保护的笔记。
- **图书**：打开 EPUB 和 PDF 以外的格式，并在词典中查词。
- **语音**：直接在设备上运行朗读图书的 AI 模型。

读取一份 1.9 MB 的笔记，用这个核心需要 3 毫秒，用它所取代的 Dart 代码需要 592 毫秒。数据在电脑上测得，并非平板。

## 截图

| 笔记库 | 编辑器 | 封面 | 深色主题 |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="笔记库"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="编辑器"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="封面"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="深色主题"> |

| 在平板上 | 电子墨水模式 |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="在平板上"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="电子墨水模式"> |

## Sapere 为 Saber 增加了什么

### 你的图书，也能变成有声书

- **把你自己的 EPUB 变成有声书**，AI 语音在设备上运行，无需联网，也无需账号。朗读的句子会高亮显示，关闭屏幕后仍会继续，并有睡眠定时器。
- 按音色选择每个语音，支持西班牙语（西班牙或拉丁美洲）、英语、德语和法语，只下载所选的那一个（60 至 230 MB）。适用于手机和平板，不适用于电子墨水屏。
- 图书有自己的书库和书架，与笔记本分开。可打开 EPUB、PDF、MOBI、AZW3、KFX、FB2、CBZ、TXT、Markdown、HTML 和 Word（DOCX）。有版权保护的图书只能在其商店的应用中打开。
- 高亮、书签和笔记，可打字或手写。
- 来自维基词典和 FreeDict 的词典，可离线查词和翻译单词。
- 文字大小、字体、行距、页边距和页面颜色。

### 使用你已有套餐的 AI

- 用你的 ChatGPT 账号登录，无需 API 密钥，也无需另外订阅；或使用你自己的 Gemini API 密钥。
- 在笔记本中圈选内容，或在图书中选中文字，即可获得解释、翻译或总结。还可以整理公式。
- 将手写内容转换为文字。
- 只有圈选或选中的内容会发送给 OpenAI 或 Google，并且只在你提出请求时发送。

### 笔记本

- 像书一样横向翻页：滑动、点按边缘或使用按钮。横屏时同时显示两页。
- 用于规划的模板：点点日志、艾森豪威尔矩阵和富兰克林的一天。每一页都可以有自己的模板。
- 每个笔记本都有目录，可回到某个主题开始的页面。
- 音频笔记，可边写边录，也可从文件添加。每一条都留在它所在的页面。
- 多种图案和颜色的封面，或使用照片。
- 工具可以收成一个按钮，并可拖到任意位置；双击页面可隐藏工具栏。橡皮擦还可以擦除圈选的内容。
- 使用触控笔时，手指不再书写，而是移动页面。

### 隐私与备份

- 用密码保护的笔记，在设备上加密。可用指纹或 PIN 解锁。
- 除 Nextcloud 外，还可与 Drime 加密同步，包括图书及其高亮、笔记和阅读位置。
- 自动备份笔记本：每天一次，保存到 Google Drive 或其他位置，可选择用密码加密。
- 回收站：删除的内容可在 30 天内恢复。

### 平板、手机与电子墨水

- 适合各种尺寸的界面，支持 28 种语言，打开笔记本时没有加载画面。
- 电子墨水模式，在能识别的阅读器上自动开启。

## 保留自 Saber 的部分

笔记的格式，因此可以打开 Saber 的笔记；还有它的优点：钢笔、圆珠笔、铅笔、荧光笔、形状和激光笔；在 PDF 和照片上书写；文件夹中的文件夹；占满屏幕的白板；同样作用于页面的深色主题；以及与 Nextcloud 的加密同步。Saber 还支持 iPhone、Windows、Mac 和 Linux，Sapere 仅支持 Android。

## 电子墨水阅读器（实验性）

支持仍是实验性的：根据文档编写，联想机型则根据其固件编写。**没有一款在真机上测试过。**

需要 64 位的 Android 8 或更高版本，并且允许安装 APK。这些品牌的许多型号并不满足。

| 阅读器 | 电子墨水模式 | 触控笔 | 清除残影 |
| --- | --- | --- | --- |
| Lenovo Smart Paper (SP101FU) | 自动 | 由系统绘制，更快 | 支持，在停顿时或通过菜单 |
| Onyx Boox | 自动 | 普通，较慢。快速笔在单独的构建中，不发布 | 阅读器自带 |
| Bigme, Boyue, Likebook, Meebook, HyRead, Supernote, Viwoods, inkBook, MobiScribe, Moaan inkPalm, Tolino, PocketBook, Crema, Ridi, Nook (BNRV), Hisense Touch, Sony Digital Paper, iFLYTEK | 自动，按品牌或型号识别 | 普通，较慢 | 阅读器自带 |
| 其他 Android 阅读器 | 在应用设置中手动开启 | 普通，较慢 | 阅读器自带 |
| Kindle、Kobo 和 reMarkable | 不支持：不使用 Android | | |

该模式使用浅灰色主题，没有动画，直接翻页，并使用黑白菜单。

## 尚待测试

自动测试和模拟 Android 上的检查均已通过。以下内容需要真实设备和账号：

- [ ] 在平板上用触控笔书写：延迟、压感和手掌放置。
- [ ] Xiaomi Focus Pen Pro 的手势：滑动翻页，轻捏擦除。
- [ ] Lenovo Smart Paper：系统笔、清除残影和快速模式。
- [ ] Onyx Boox 阅读器，包括普通笔和快速笔。
- [ ] 表中的其他阅读器。
- [ ] 指纹解锁。
- [ ] 与真实的 Nextcloud 服务器同步，以及与另一台设备上的 Saber 同步。
- [ ] 与真实的 Drime 账号同步。
- [ ] 在真实的 Google Drive 账号中自动备份。
- [ ] 登录 ChatGPT 并获得回答。
- [ ] 使用 Gemini API 密钥。
- [ ] 将真实的手写内容转换为文字。
- [ ] 在真实设备上阅读图书，尤其是电子墨水设备（翻页速度尚未测量），以及打开真实的 Kindle 图书。
- [ ] 一整天使用的电池消耗。
- [ ] 翻译：28 种语言中的 26 种以及本文件的大多数版本由 Claude 翻译，未经母语者审阅。

## 构建

需要 Java 21、带有 `aarch64-linux-android` 目标的 Rust、Android SDK 及其 NDK
28.2.13676358。

```sh
cd sapere-android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

使用 `-Ptrial` 会安装为另一个应用，不影响真正的笔记。使用 `-Ponyx` 会包含 Onyx 笔。

- `rust/sapere_core/`：核心。
- `rust/sapere_speech/`：语音。
- `rust/pokka_core/`：部分语音的引擎，来自 [Pokka](https://pypi.org/project/pokka-tts/)，并针对手机做了调整。
- `rust/sapere_android/`：连接核心与应用的部分。
- `sapere-android/`：应用。

## 致谢

[Saber](https://github.com/saber-notes/saber) 是 Adil Hanney 及其贡献者的作品。[许可证](LICENSE.md)。

[隐私政策](privacy_policy.md)（英文）。
