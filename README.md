# <img src="metadata/sapere-icon.png" width="32" height="32" alt=""> Sapere

**English** |
[Español](README-es.md) |
[čeština](README-cs.md) |
[Deutsch](README-de.md) |
[中文 (简体中文, 中国)](README-zh-CN.md) |
[中文 (繁體, 台灣)](README-zh-TW.md) |
[العربية](README-ar.md) |
[Tiếng Việt](README-vi.md) |
[Bahasa Indonesia](README-id.md)

Sapere is an app for Android to write notes by hand and read books. It started from
[Saber](https://github.com/saber-notes/saber), by Adil Hanney, and has the same
license, GPL-3.0.
It has been a modified version of Saber since December 2026.

Its core is written in Rust and its interface in Kotlin, with Jetpack Compose
and Material 3 Expressive. It reads and saves notes in the format of Saber, and
needs 64-bit Android 8 or later.

Designed by [cpsauldev](https://github.com/Cpsauldev) and built with [Claude](https://claude.com/claude-code).

**Get it from [Releases](https://github.com/Cpsauldev/sapere-android/releases).** It's still being tested: [see what's missing](#still-to-be-tested).

To get updates, add it to [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).

## Screenshots

| Library | Editor | Covers | Dark theme |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Library"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Covers"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Dark theme"> |

| On a tablet | In the electronic ink mode |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="On a tablet"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="In the electronic ink mode"> |

## Features

### Reading and writing

- Pages turn sideways, like in a book: by swiping, tapping the edges, or with
  buttons. Zooming doesn't misplace the page.
- In landscape, two pages are shown together, like an open book.
- Contents for each notebook: give a title to the page where a topic starts, and
  get back to it from the list.
- Fountain pen, ballpoint pen, pencil, highlighter, and shapes. The eraser can
  also remove what you circle.
- The tools fold into one button, which you can drag anywhere. It opens a narrow
  bar at the side, with the tools, the colors, undoing, and the pages, and the
  same button folds it. They move together.
- The pens share a button in that bar. Pressing it again shows the other pens,
  the colors, and the thickness.
- Tapping the page twice hides the bars.
- When you use a pen, your finger stops writing and moves the page.
- A reading assistant explains, translates, or summarizes what you circle, and
  writes out formulas.
- Audio notes: record while you write, or add an audio file. Each one stays with
  its page, and is saved and synced with the note.
- Handwriting can be converted to text.
- Both use each person's ChatGPT account or their own Gemini API key. What you
  circle is sent to OpenAI or to Google.

### Books

- Books have their own section and shelves, apart from the notebooks.
- Opens EPUB, PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML, and Word
  (DOCX). Books with copy protection only open in the app of their store.
- Highlights, bookmarks, and notes, typed or by hand. The reading assistant works
  on what you select.
- Dictionaries from Wiktionary and FreeDict, which you download once and use
  offline, to look up words and to translate them.
- Listen to an EPUB like an audiobook, with AI voices that work offline: the text
  is highlighted, and it goes on with the screen off. Choose a voice by
  how it sounds, in Spanish from Spain or Latin America, English, German, and
  French: try a sample of each one, see how much it takes (60 to 230 MB, and less if
  you have another), and download only that one. On phones and tablets, not on electronic ink.
- Text size, font, line spacing, margins, and the color of the page.
- Sync them with your notes through Nextcloud or Drime, with the place where you are, highlights,
  bookmarks, and notes, encrypted. They aren't in the automatic backup yet.

### Organizing

- Notebook covers: several designs and colors, or a photo.
- A trash: what you delete can be restored for 30 days.
- Notes protected with a password and encrypted on the device. They unlock with
  a fingerprint or, without a reader, with a PIN.
- An automatic backup, once a day, in Google Drive or anywhere else, with a
  password if you want.

### Interface

- An interface for phones and tablets.
- No loading screen when a notebook opens.
- An electronic ink mode, which turns on by itself on the readers that it
  recognizes.

## Electronic ink readers (experimental)

Support is experimental: it was made from documentation and, for the Lenovo,
from its firmware. **None of them has been tested on the device.**

The reader needs 64-bit Android 8 or later, and has to let you install an APK.
Many models from these brands don't.

| Reader | Electronic ink mode | Pen | Cleaning the screen |
| --- | --- | --- | --- |
| Lenovo Smart Paper (SP101FU) | Automatic | Drawn by the system, faster | Yes, in the pauses or from the menu |
| Onyx Boox | Automatic | Normal, slower. The fast one is in a separate build that isn't released | The reader's own |
| Bigme, Boyue, Likebook, Meebook, HyRead, Supernote, Viwoods, inkBook, MobiScribe, Moaan inkPalm, Tolino, PocketBook, Crema, Ridi, Nook (BNRV), Hisense Touch, Sony Digital Paper, iFLYTEK | Automatic, by brand or model | Normal, slower | The reader's own |
| Others with Android | By hand, in Settings > Appearance > Screen | Normal, slower | The reader's own |
| Kindle, Kobo, and reMarkable | Not supported: they don't use Android | | |

The electronic ink mode has a light gray theme without animations, turns pages
at once, and uses black and white menus.

## Still to be tested

The automated tests pass, and so do the checks on an emulated Android. These
need real devices and accounts:

- [ ] Writing on a tablet with a pen: delay, pressure, and resting the hand.
- [ ] The gestures of the Xiaomi Focus Pen Pro: sliding to turn pages, squeezing to erase.
- [ ] The Lenovo Smart Paper: the system's pen, cleaning the screen, and the fast
      modes.
- [ ] The Onyx Boox readers, with the normal pen and the fast one.
- [ ] The other readers in the table.
- [ ] Unlocking with a fingerprint.
- [ ] Syncing with a real Nextcloud server, and with Saber on another device.
- [ ] Syncing with a real Drime account.
- [ ] The automatic backup in a real Google Drive account.
- [ ] Signing in to ChatGPT and getting answers.
- [ ] Using a Gemini API key.
- [ ] Converting real handwriting to text.
- [ ] Recording audio with a real microphone, and long recordings.
- [ ] Reading books on a real device, above all with electronic ink, where the
      speed of turning pages isn't measured yet.
- [ ] Kindle books (MOBI, AZW3, and KFX) from real stores.
- [ ] Downloading the dictionaries of FreeDict.
- [ ] The battery during a day of use.
- [ ] The translations: Claude translated 26 of the 28 languages and most versions of
      this file, and no native speaker has reviewed them.

## Building

You need Java 21, Rust with the `aarch64-linux-android` target, the Android SDK,
and its NDK 28.2.13676358.

```sh
cd sapere-android
./gradlew :app:testDebugUnitTest   # the tests
./gradlew :app:assembleRelease     # the APK, signed with the test key
```

With `-Ptrial` it installs as another app, without touching the notes of the
real one. With `-Ponyx` it includes the Onyx pen.

- `rust/`: the core, with the format of the notes, the strokes, and encryption.
- `sapere-android/`: the app.

## Credits

[Saber](https://github.com/saber-notes/saber) is the work of Adil Hanney and its
contributors. [License](LICENSE.md).

[Privacy policy](privacy_policy.md) · [Legal notice](legal_notice.md)
