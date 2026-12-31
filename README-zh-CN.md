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

Sapere 是一款 Android 手写笔记应用。它源自 Adil Hanney 的
[Saber](https://github.com/saber-notes/saber)，采用相同的许可证 GPL-3.0。自 2026 年 12 月起，它是 Saber 的修改版本。

核心用 Rust 编写，界面用 Kotlin 编写，采用 Jetpack Compose 和 Material 3
Expressive。笔记的读取和保存使用 Saber 的格式。需要 64 位的 Android 8 或更高版本。

由 [cpsauldev](https://github.com/Cpsauldev) 设计，使用 [Claude](https://claude.com/claude-code) 构建。

**请在 [Releases](https://github.com/Cpsauldev/sapere-android/releases) 下载。**应用仍在测试中：[查看尚待测试的内容](#尚待测试)。

如需接收更新，请添加到 [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android)。

## 截图

| 笔记库 | 编辑器 | 封面 | 深色主题 |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="笔记库"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="编辑器"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="封面"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="深色主题"> |

| 在平板上 | 电子墨水模式 |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="在平板上"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="电子墨水模式"> |

## 功能

### 阅读与书写

- 像书一样横向翻页：滑动、点按边缘或使用按钮。缩放不会让页面错位。
- 钢笔、圆珠笔、铅笔、荧光笔和形状。橡皮擦还可以擦除圈选的内容。
- 工具可以收成一个按钮，并可拖到任意位置。点按后会在侧边打开一条窄栏，包含工具、颜色、撤销和页面。
- 双击页面可隐藏工具栏。
- 使用触控笔时，手指不再书写，而是移动页面。
- 阅读助手可以解释、翻译或总结圈选的内容，并整理公式。
- 可将手写内容转换为文字。
- 两者都使用你自己的 ChatGPT 账号或 Gemini API 密钥。
  圈选的内容会发送给 OpenAI 或 Google。

### 图书

- 图书有单独的版块和书架，与笔记本分开。
- 可打开 EPUB、PDF、MOBI、AZW3、KFX、FB2、CBZ、TXT、Markdown、HTML 和 Word（DOCX）。有版权保护的图书只能在其商店的应用中打开。
- 高亮、书签和笔记，可打字或手写。阅读助手可处理选中的文字。
- 来自维基词典和 FreeDict 的词典，下载一次即可离线查词和翻译单词。
- 像有声书一样聆听 EPUB，使用可离线工作的 AI 语音：朗读的句子会高亮显示，关闭屏幕后
  仍会继续。按音色选择语音，支持西班牙语（西班牙或拉丁美洲）、英语、德语和法语：先试听，
  查看下载大小（60 至 230 MB，已有其他语音时更小），只下载所选的那一个。适用于手机和
  平板，不适用于电子墨水屏。
- 文字大小、字体、行距、页边距和页面颜色。
- 可通过 Drime 与笔记本一起加密同步，包括阅读位置、高亮、书签和笔记。暂不包含在备份中。

### 整理

- 笔记本封面：多种图案和颜色，或使用照片。
- 回收站：删除的内容可在 30 天内恢复。
- 用密码保护的笔记，在设备上加密。可用指纹解锁；没有指纹识别器时使用 PIN。
- 自动备份：每天一次，保存到 Google Drive 或其他位置，可选择用密码加密。

### 界面

- 适合手机和平板的界面。
- 打开笔记本时没有加载画面。
- 电子墨水模式，在能识别的阅读器上自动开启。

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

- `rust/`：核心，包括笔记格式、笔迹和加密。
- `sapere-android/`：应用。

## 致谢

[Saber](https://github.com/saber-notes/saber) 是 Adil Hanney 及其贡献者的作品。[许可证](LICENSE.md)。

[隐私政策](privacy_policy.md)（英文）。
