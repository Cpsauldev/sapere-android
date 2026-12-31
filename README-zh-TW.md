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

Sapere 是一款 Android 手寫筆記應用程式。它源自 Adil Hanney 的
[Saber](https://github.com/saber-notes/saber)，採用相同的授權條款 GPL-3.0。自 2026 年 12 月起，它是 Saber 的修改版本。

核心以 Rust 撰寫，介面以 Kotlin 撰寫，採用 Jetpack Compose 與 Material 3
Expressive。筆記的讀取與儲存使用 Saber 的格式。需要 64 位元的 Android 8 或更新版本。

由 [cpsauldev](https://github.com/Cpsauldev) 設計，使用 [Claude](https://claude.com/claude-code) 打造。

**請在 [Releases](https://github.com/Cpsauldev/sapere-android/releases) 下載。**應用程式仍在測試中：[查看尚待測試的項目](#尚待測試)。

如需接收更新，請加入 [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android)。

## 螢幕截圖

| 筆記庫 | 編輯器 | 封面 | 深色主題 |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="筆記庫"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="編輯器"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="封面"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="深色主題"> |

| 在平板上 | 電子墨水模式 |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="在平板上"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="電子墨水模式"> |

## 功能

### 閱讀與書寫

- 像書一樣橫向翻頁：滑動、點一下邊緣或使用按鈕。縮放不會讓頁面錯位。
- 鋼筆、原子筆、鉛筆、螢光筆和形狀。橡皮擦也能擦除圈選的內容。
- 工具可以收成一個按鈕，並可拖到任意位置。點按後會在側邊打開一條窄列，包含工具、顏色、復原和頁面。
- 點兩下頁面可隱藏工具列。
- 使用觸控筆時，手指不再書寫，而是移動頁面。
- 閱讀助理可以解釋、翻譯或摘要圈選的內容，並整理公式。
- 可將手寫內容轉換為文字。
- 兩者都使用你自己的 ChatGPT 帳號或 Gemini API 金鑰。
  圈選的內容會傳送給 OpenAI 或 Google。

### 書籍

- 書籍有獨立的區塊和書架，與筆記本分開。
- 可開啟 EPUB、PDF、MOBI、AZW3、KFX、FB2、CBZ、TXT、Markdown、HTML 和 Word（DOCX）。有防拷保護的書籍只能在其商店的應用程式中開啟。
- 螢光標記、書籤和筆記，可打字或手寫。閱讀助理可處理選取的文字。
- 來自維基詞典和 FreeDict 的字典，下載一次即可離線查字和翻譯單字。
- 像有聲書一樣聆聽 EPUB，使用可離線運作的 AI 語音：朗讀的句子會醒目顯示，關閉螢幕後
  仍會繼續。依音色選擇語音，支援西班牙語（西班牙或拉丁美洲）、英語、德語和法語：先試聽，
  查看下載大小（60 至 230 MB，已有其他語音時更小），只下載所選的那一個。適用於手機和
  平板，不適用於電子墨水螢幕。
- 文字大小、字型、行距、邊界和頁面顏色。
- 可透過 Drime 與筆記本一起加密同步，包括閱讀位置、醒目提示、書籤和筆記。目前不包含在備份中。

### 整理

- 筆記本封面：多種圖樣和顏色，或使用照片。
- 垃圾桶：刪除的內容可在 30 天內還原。
- 以密碼保護的筆記，在裝置上加密。可用指紋解鎖；沒有指紋辨識器時使用 PIN。
- 自動備份：每天一次，儲存到 Google Drive 或其他位置，可選擇用密碼加密。

### 介面

- 適合手機和平板的介面。
- 開啟筆記本時沒有載入畫面。
- 電子墨水模式，在能辨識的閱讀器上自動開啟。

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

- `rust/`：核心，包括筆記格式、筆跡和加密。
- `sapere-android/`：應用程式。

## 致謝

[Saber](https://github.com/saber-notes/saber) 是 Adil Hanney 及其貢獻者的作品。[授權條款](LICENSE.md)。

[隱私權政策](privacy_policy.md)（英文）。
