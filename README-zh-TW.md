# <img src="metadata/sapere-icon.png" width="32" height="32" alt=""> Sapere

[English](README.md) |
[Español](README-es.md) |
[čeština](README-cs.md) |
[Deutsch](README-de.md) |
[中文 (简体中文, 中国)](README-zh-CN.md) |
**中文 (繁體, 台灣)** |
[العربية](README-ar.md) |
[Tiếng Việt](README-vi.md) |
[Bahasa Indonesia](README-id.md)

Sapere 是一款 Android 應用程式，用來手寫筆記，也用來閱讀或聆聽你自己的書籍。它源自 Adil Hanney 的
[Saber](https://github.com/saber-notes/saber)，採用相同的授權條款 GPL-3.0。自 2026 年 12 月起，它是
Saber 的修改版本：**核心以 Rust 重寫**，介面以 Kotlin 全新撰寫，並有[許多 Saber 沒有的功能](#sapere-為-saber-增加了什麼)。

由 [cpsauldev](https://github.com/Cpsauldev) 設計，使用 [Claude](https://claude.com/claude-code) 打造。

**請從 [Releases](https://github.com/Cpsauldev/sapere-android/releases)、[F-Droid](https://fdroid.cpsaul.com/fdroid/repo?fingerprint=D92167769A5DC22F9D9CF223E45D16C6315A7FC4F41E7F6258C3E683BD9750BA) 或 [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android) 取得。**
F-Droid 和 Obtainium 也會提供更新。需要 64 位元的 Android 8 或更新版本。應用程式仍在測試中：[查看尚待測試的項目](#尚待測試)。

網站：[sapere.cpsaul.com](https://sapere.cpsaul.com)（英文和西班牙文）

## 以 Rust 重寫的核心

Saber 使用 Dart 和 Flutter 撰寫。在 Sapere 中，核心以 Rust 重寫，介面以 Kotlin 撰寫，採用 Jetpack Compose
與 Material 3 Expressive。核心負責：

- **筆記**：讀取與儲存 Saber 的格式，並處理編輯、復原和重做。
- **筆跡**：依觸控筆的壓力產生形狀，並辨識直線、圓形、矩形、三角形和星形。
- **加密**：使用 Argon2id 和 XChaCha20-Poly1305 加密受保護的筆記。
- **書籍**：開啟 EPUB 和 PDF 以外的格式，並在字典中查字。
- **語音**：直接在裝置上執行朗讀書籍的 AI 模型。

讀取一份 1.9 MB 的筆記，用這個核心需要 3 毫秒，用它所取代的 Dart 程式碼需要 592 毫秒。數據在電腦上測得，並非平板。

## 螢幕截圖

| 筆記庫 | 編輯器 | 封面 | 深色主題 |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="筆記庫"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="編輯器"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="封面"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="深色主題"> |

| 在平板上 | 電子墨水模式 |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="在平板上"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="電子墨水模式"> |

## Sapere 為 Saber 增加了什麼

### 你的書籍，也能變成有聲書

- **把你自己的 EPUB 變成有聲書**，AI 語音在裝置上執行，不需連線，也不需帳號。朗讀的句子會醒目顯示，關閉螢幕後仍會繼續，並有睡眠定時器。
- 依音色選擇每個語音，支援西班牙語（西班牙或拉丁美洲）、英語、德語和法語，只下載所選的那一個（60 至 230 MB）。適用於手機和平板，不適用於電子墨水螢幕。
- 書籍有自己的書庫和書架，與筆記本分開。可開啟 EPUB、PDF、MOBI、AZW3、KFX、FB2、CBZ、TXT、Markdown、HTML 和 Word（DOCX）。有防拷保護的書籍只能在其商店的應用程式中開啟。
- 螢光標記、書籤和筆記，可打字或手寫。
- 來自維基詞典和 FreeDict 的字典，可離線查字和翻譯單字。
- 文字大小、字型、行距、邊界和頁面顏色。

### 使用你既有方案的 AI

- 用你的 ChatGPT 帳號登入，不需 API 金鑰，也不需另外訂閱；或使用你自己的 Gemini API 金鑰。
- 在筆記本中圈選內容，或在書籍中選取文字，即可獲得解釋、翻譯或摘要。也可以整理公式。
- 將手寫內容轉換為文字。
- 只有圈選或選取的內容會傳送給 OpenAI 或 Google，而且只在你提出要求時傳送。

### 筆記本

- 像書一樣橫向翻頁：滑動、點一下邊緣或使用按鈕。橫向時同時顯示兩頁。
- 用於規劃的範本：點點日誌、艾森豪矩陣和富蘭克林的一天。每一頁都可以有自己的範本。
- 每本筆記本都有目錄，可回到某個主題開始的頁面。
- 音訊筆記，可邊寫邊錄，也可從檔案加入。每一則都留在它所在的頁面。
- 多種圖樣和顏色的封面，或使用照片。
- 工具可以收成一個按鈕，並可拖到任意位置；點兩下頁面可隱藏工具列。橡皮擦也能擦除圈選的內容。
- 使用觸控筆時，手指不再書寫，而是移動頁面。

### 隱私與備份

- 以密碼保護的筆記，在裝置上加密。可用指紋或 PIN 解鎖。
- 除了 Nextcloud，也可與 Drime 加密同步，包括書籍及其螢光標記、筆記和閱讀位置。
- 自動備份筆記本：每天一次，儲存到 Google Drive 或其他位置，可選擇用密碼加密。
- 回收桶：刪除的內容可在 30 天內還原。

### 平板、手機與電子墨水

- 適合各種尺寸的介面，支援 28 種語言，開啟筆記本時沒有載入畫面。
- 電子墨水模式，在能辨識的閱讀器上自動開啟。

## 保留自 Saber 的部分

筆記的格式，因此可以開啟 Saber 的筆記；還有它的優點：鋼筆、原子筆、鉛筆、螢光筆、形狀和雷射筆；在 PDF 和照片上書寫；資料夾中的資料夾；占滿螢幕的白板；同樣作用於頁面的深色主題；以及與 Nextcloud 的加密同步。Saber 也支援 iPhone、Windows、Mac 和 Linux，Sapere 僅支援 Android。

## 電子墨水閱讀器（實驗性）

支援仍屬實驗性質：根據文件撰寫，聯想機型則根據其韌體撰寫。**沒有一款在實機上測試過。**

需要 64 位元的 Android 8 或更新版本，並且允許安裝 APK。這些品牌的許多型號並不符合。

| 閱讀器 | 電子墨水模式 | 觸控筆 | 清除殘影 |
| --- | --- | --- | --- |
| Lenovo Smart Paper (SP101FU) | 自動 | 由系統繪製，較快 | 支援，在停頓時或透過選單 |
| Onyx Boox | 自動 | 一般，較慢。快速筆在另外的組建中，不發布 | 閱讀器內建 |
| Bigme, Boyue, Likebook, Meebook, HyRead, Supernote, Viwoods, inkBook, MobiScribe, Moaan inkPalm, Tolino, PocketBook, Crema, Ridi, Nook (BNRV), Hisense Touch, Sony Digital Paper, iFLYTEK | 自動，依品牌或型號辨識 | 一般，較慢 | 閱讀器內建 |
| 其他 Android 閱讀器 | 在應用程式設定中手動開啟 | 一般，較慢 | 閱讀器內建 |
| Kindle、Kobo 和 reMarkable | 不支援：不使用 Android | | |

此模式使用淺灰色主題，沒有動畫，直接翻頁，並使用黑白選單。

## 尚待測試

自動測試和模擬 Android 上的檢查均已通過。以下項目需要真實裝置和帳號：

- [ ] 在平板上用觸控筆書寫：延遲、壓感和手掌放置。
- [ ] Xiaomi Focus Pen Pro 的手勢：滑動翻頁，輕捏擦除。
- [ ] Lenovo Smart Paper：系統筆、清除殘影和快速模式。
- [ ] Onyx Boox 閱讀器，包括一般筆和快速筆。
- [ ] 表中的其他閱讀器。
- [ ] 指紋解鎖。
- [ ] 與真實的 Nextcloud 伺服器同步，以及與另一部裝置上的 Saber 同步。
- [ ] 與真實的 Drime 帳號同步。
- [ ] 在真實的 Google Drive 帳號中自動備份。
- [ ] 登入 ChatGPT 並取得回答。
- [ ] 使用 Gemini API 金鑰。
- [ ] 將真實的手寫內容轉換為文字。
- [ ] 在真實裝置上閱讀書籍，尤其是電子墨水裝置（翻頁速度尚未測量），以及開啟真實的 Kindle 書籍。
- [ ] 一整天使用的電池消耗。
- [ ] 翻譯：28 種語言中的 26 種以及本檔案的大多數版本由 Claude 翻譯，未經母語者審閱。

## 建置

需要 Java 21、具有 `aarch64-linux-android` 目標的 Rust、Android SDK 及其 NDK
28.2.13676358。

```sh
cd sapere-android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

使用 `-Ptrial` 會安裝為另一個應用程式，不影響真正的筆記。使用 `-Ponyx` 會包含 Onyx
筆。

- `rust/sapere_core/`：核心。
- `rust/sapere_speech/`：語音。
- `rust/pokka_core/`：部分語音的引擎，來自 [Pokka](https://pypi.org/project/pokka-tts/)，並針對手機做了調整。
- `rust/sapere_android/`：連接核心與應用程式的部分。
- `sapere-android/`：應用程式。

## 致謝

[Saber](https://github.com/saber-notes/saber) 是 Adil Hanney 及其貢獻者的作品。[授權條款](LICENSE.md)。

[隱私權政策](privacy_policy.md)（英文）。
