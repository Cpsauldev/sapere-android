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

Sapere is an app for Android to write by hand, and to read your books or listen to
them. It started from [Saber](https://github.com/saber-notes/saber), by Adil Hanney,
and has the same license, GPL-3.0. It has been a modified version of Saber since
December 2026, with **the core rewritten in Rust**, a new interface in Kotlin, and
[much that Saber doesn't have](#what-sapere-adds-to-saber).

Designed by [cpsauldev](https://github.com/Cpsauldev) and built with [Claude](https://claude.com/claude-code).

**Get it from [Releases](https://github.com/Cpsauldev/sapere-android/releases), [F-Droid](https://fdroid.cpsaul.com/fdroid/repo?fingerprint=D92167769A5DC22F9D9CF223E45D16C6315A7FC4F41E7F6258C3E683BD9750BA), or [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).**
F-Droid and Obtainium also bring the updates. It needs 64-bit Android 8 or later.
It's still being tested: [see what's missing](#still-to-be-tested).

Website: [sapere.cpsaul.com](https://sapere.cpsaul.com)

## A core rewritten in Rust

Saber is written in Dart, with Flutter. In Sapere, the core is written again
in Rust and the interface in Kotlin, with Jetpack Compose and Material 3
Expressive. The core does this:

- **Notes:** reads and saves the format of Saber, and edits, undoes, and redoes.
- **Strokes:** gives them their shape, with the pressure of the pen, and recognizes
  lines, circles, rectangles, triangles, and stars.
- **Encryption** of the protected notes, with Argon2id and XChaCha20-Poly1305.
- **Books:** opens the formats that aren't EPUB or PDF, and looks up words in the
  dictionaries.
- **Voices:** runs the AI models that read books aloud, on the device itself.

Reading a 1.9 MB note takes 3 milliseconds with this core and 592 with the Dart code
that it replaces. It was measured on a computer, not on a tablet.

## Screenshots

| Library | Editor | Covers | Dark theme |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Library"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Covers"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Dark theme"> |

| On a tablet | In the electronic ink mode |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="On a tablet"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="In the electronic ink mode"> |

## What Sapere adds to Saber

### Your books, also as audiobooks

- **Turn your own EPUBs into audiobooks**, with AI voices that work on the device,
  without a connection or an account. The sentence being read is highlighted, and it
  goes on with the screen off. There is a sleep timer.
- Choose each voice by how it sounds, in Spanish from Spain or Latin America, English,
  German, and French, and download only that one (60 to 230 MB). On phones and tablets,
  not on electronic ink.
- A library for books, with its own shelves, apart from the notebooks. It opens EPUB,
  PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML, and Word (DOCX). Books with copy
  protection only open in the app of their store.
- Highlights, bookmarks, and notes, typed or by hand.
- Dictionaries from Wiktionary and FreeDict, which work offline, to look up words and
  translate them.
- Text size, font, line spacing, margins, and the color of the page.

### AI with the plan you already have

- Sign in with your ChatGPT account, without an API key or another subscription, or use
  your own Gemini API key.
- Circle something in a notebook, or select it in a book, to have it explained,
  translated, or summarized. It also writes out formulas.
- Turn the handwriting of a whole page, or only what you circle, into text.
- Only what you circle or select, or the writing on the page that you convert, is sent, to OpenAI or to Google, and only when you ask.

### Notebooks

- Pages turn sideways, like in a book: by swiping, tapping the edges, or with buttons.
  In landscape, two are shown together.
- Templates to plan: dot journal, Eisenhower matrix, and Franklin's day. Each page can
  have its own.
- Contents for each notebook, to get back to the page where a topic starts.
- Audio notes, recorded while you write or added from a file. Each one stays with its page.
- Covers with several designs and colors, or a photo.
- The tools fold into one button, which you can drag anywhere, and tapping the page
  twice hides the bars. The eraser can also remove what you circle.
- When you use a pen, your finger stops writing and moves the page.

### Privacy and backups

- Notes protected with a password and encrypted on the device. They unlock with a
  fingerprint or a PIN.
- Encrypted sync with Drime, as well as with Nextcloud, which includes the books with
  their highlights, notes, and the place where you are.
- An automatic backup of the notebooks, once a day, in the place that you
  choose, with a password if you want.
- A trash: what you delete can be restored for 30 days.

### Tablets, phones, and electronic ink

- An interface for each size, in 28 languages, without a loading screen when a notebook
  opens.
- An electronic ink mode, which turns on by itself on the readers that it recognizes.

## What it keeps from Saber

The format of the notes, so it opens those of Saber, and what made it good:
fountain pen, ballpoint pen, pencil, highlighter, shapes, and laser pointer; writing on
PDFs and photos; folders inside folders; the whiteboard, which fills the screen; the
dark theme, also on the pages; and encrypted sync with Nextcloud. Saber is also for
iPhone, Windows, Mac, and Linux; Sapere is only for Android.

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
- [ ] The automatic backup in a real cloud account.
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

- `rust/sapere_core/`: the core.
- `rust/sapere_speech/`: the voices.
- `rust/pokka_core/`: the engine of some of the voices, from [Pokka](https://pypi.org/project/pokka-tts/), adapted to phones.
- `rust/sapere_android/`: what connects the core with the app.
- `sapere-android/`: the app.

## Credits

[Saber](https://github.com/saber-notes/saber) is the work of Adil Hanney and its
contributors. [License](LICENSE.md).

[Privacy policy](privacy_policy.md) · [Legal notice](legal_notice.md)
