# <img src="metadata/sapere-icon.png" width="32" height="32" alt=""> Sapere

[English](README.md) |
[Español](README-es.md) |
[čeština](README-cs.md) |
**Deutsch** |
[中文 (简体中文, 中国)](README-zh-CN.md) |
[中文 (繁體, 台灣)](README-zh-TW.md) |
[العربية](README-ar.md) |
[Tiếng Việt](README-vi.md) |
[Bahasa Indonesia](README-id.md)

Sapere ist eine App für handschriftliche Notizen auf Android. Sie geht auf
[Saber](https://github.com/saber-notes/saber) von Adil Hanney zurück und hat dieselbe Lizenz, GPL-3.0.
Seit Dezember 2026 ist es eine veränderte Version von Saber.

Der Kern ist in Rust geschrieben, die Oberfläche in Kotlin mit Jetpack Compose
und Material 3 Expressive. Sie liest und speichert Notizen im Format von Saber
und braucht Android 8 oder neuer mit 64 Bit.

Entworfen von [cpsauldev](https://github.com/Cpsauldev) und gebaut mit [Claude](https://claude.com/claude-code).

**Zum Herunterladen unter [Releases](https://github.com/Cpsauldev/sapere-android/releases).** Sie wird noch getestet: [was noch fehlt](#noch-zu-testen).

Für Updates füge sie in [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android) hinzu.

## Screenshots

| Bibliothek | Editor | Einbände | Dunkles Design |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Bibliothek"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Einbände"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Dunkles Design"> |

| Auf einem Tablet | Im E-Ink-Modus |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="Auf einem Tablet"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="Im E-Ink-Modus"> |

## Funktionen

### Lesen und Schreiben

- Seiten werden seitlich umgeblättert, wie in einem Buch: durch Wischen, Tippen
  auf den Rand oder mit Tasten. Beim Zoomen verrutscht die Seite nicht.
- Füller, Kugelschreiber, Bleistift, Textmarker und Formen. Der Radierer kann auch
  entfernen, was du einkreist.
- Die Werkzeuge lassen sich zu einer einzigen Taste einklappen, die du überallhin
  ziehen kannst. Sie öffnet eine schmale Leiste am Rand mit Werkzeugen, Farben,
  Rückgängig und Seiten.
- Zweimal auf die Seite tippen blendet die Leisten aus.
- Wenn du einen Stift benutzt, schreibt der Finger nicht mehr, sondern bewegt die
  Seite.
- Ein Lesehelfer erklärt, übersetzt oder fasst zusammen, was du einkreist, und
  schreibt Formeln ins Reine.
- Handschrift lässt sich in Text umwandeln.
- Beides nutzt dein eigenes ChatGPT-Konto oder deinen eigenen
  Gemini-API-Schlüssel. Das Eingekreiste wird an OpenAI oder an Google gesendet.

### Bücher

- Bücher haben einen eigenen Bereich mit eigenen Regalen, getrennt von den
  Notizbüchern.
- Öffnet EPUB, PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML und Word
  (DOCX). Bücher mit Kopierschutz lassen sich nur in der App ihres Shops öffnen.
- Markierungen, Lesezeichen und Notizen, getippt oder handschriftlich. Der
  Leseassistent arbeitet mit dem ausgewählten Text.
- Wörterbücher von Wiktionary und FreeDict, einmal heruntergeladen und offline
  nutzbar, zum Nachschlagen und Übersetzen von Wörtern.
- Ein EPUB wie ein Hörbuch anhören, mit KI-Stimmen, die offline funktionieren: Der
  Satz wird hervorgehoben, und es geht bei ausgeschaltetem Bildschirm weiter.
  Die Stimme wählt man nach ihrem Klang, auf Spanisch aus Spanien oder Lateinamerika,
  Englisch, Deutsch und Französisch: Hörprobe anhören, Größe sehen (60 bis 230 MB,
  weniger, wenn schon eine andere da ist) und nur diese eine herunterladen. Auf Smartphones und Tablets,
  nicht auf E-Ink.
- Schriftgröße, Schriftart, Zeilenabstand, Ränder und Seitenfarbe.
- Sie werden mit den Notizbüchern über Drime verschlüsselt synchronisiert, samt
  Lesestelle, Markierungen, Lesezeichen und Notizen. Gesichert werden sie noch nicht.

### Ordnen

- Einbände für Notizbücher: mehrere Muster und Farben oder ein Foto.
- Ein Papierkorb: Gelöschtes lässt sich 30 Tage lang wiederherstellen.
- Notizen mit Passwortschutz, auf dem Gerät verschlüsselt. Entsperrt wird per
  Fingerabdruck oder, ohne Sensor, per PIN.
- Eine automatische Sicherung, einmal am Tag, in Google Drive oder an einem
  anderen Ort, auf Wunsch mit Passwort.

### Oberfläche

- Eine Oberfläche für Handys und Tablets.
- Kein Ladebildschirm beim Öffnen eines Notizbuchs.
- Ein E-Ink-Modus, der sich auf erkannten Readern von selbst einschaltet.

## E-Ink-Reader (experimentell)

Die Unterstützung ist experimentell: Sie beruht auf Dokumentation und beim Lenovo
auf der Firmware. **Keiner wurde auf dem Gerät getestet.**

Nötig sind Android 8 oder neuer mit 64 Bit und die Möglichkeit, eine APK zu
installieren. Viele Modelle dieser Marken erfüllen das nicht.

| Reader | E-Ink-Modus | Stift | Bildschirm bereinigen |
| --- | --- | --- | --- |
| Lenovo Smart Paper (SP101FU) | Automatisch | Vom System gezeichnet, schneller | Ja, in Pausen oder über das Menü |
| Onyx Boox | Automatisch | Normal, langsamer. Der schnelle ist in einem eigenen Build, der nicht veröffentlicht wird | Funktion des Readers |
| Bigme, Boyue, Likebook, Meebook, HyRead, Supernote, Viwoods, inkBook, MobiScribe, Moaan inkPalm, Tolino, PocketBook, Crema, Ridi, Nook (BNRV), Hisense Touch, Sony Digital Paper, iFLYTEK | Automatisch, nach Marke oder Modell | Normal, langsamer | Funktion des Readers |
| Andere mit Android | Von Hand, in den Einstellungen der App | Normal, langsamer | Funktion des Readers |
| Kindle, Kobo und reMarkable | Nicht unterstützt: kein Android | | |

Der Modus hat ein helles graues Design ohne Animationen, blättert auf einen Schlag
um und nutzt schwarz-weiße Menüs.

## Noch zu testen

Die automatischen Tests und die Prüfungen in einem emulierten Android sind
bestanden. Auf echten Geräten und mit echten Konten fehlt:

- [ ] Schreiben mit Stift auf einem Tablet: Verzögerung, Druck und Handauflage.
- [ ] Die Gesten des Xiaomi Focus Pen Pro: Streichen zum Umblättern, Drücken zum Radieren.
- [ ] Lenovo Smart Paper: Stift des Systems, Bereinigen und schnelle Modi.
- [ ] Onyx-Boox-Reader mit dem normalen und dem schnellen Stift.
- [ ] Die übrigen Reader der Tabelle.
- [ ] Entsperren per Fingerabdruck.
- [ ] Synchronisieren mit einem echten Nextcloud-Server und mit Saber auf einem
      anderen Gerät.
- [ ] Synchronisieren mit einem echten Drime-Konto.
- [ ] Die automatische Sicherung in einem echten Google-Drive-Konto.
- [ ] Anmelden bei ChatGPT und Antworten erhalten.
- [ ] Einen Gemini-API-Schlüssel verwenden.
- [ ] Echte Handschrift in Text umwandeln.
- [ ] Bücher auf einem echten Gerät lesen, vor allem mit E-Ink, wo das Tempo
      beim Umblättern noch nicht gemessen ist, und echte Kindle-Bücher öffnen.
- [ ] Der Akku über einen ganzen Tag.
- [ ] Die Übersetzungen: 26 der 28 Sprachen und die meisten Fassungen dieser Datei
      hat Claude übersetzt; kein Muttersprachler hat sie geprüft.

## Bauen

Nötig sind Java 21, Rust mit dem Ziel `aarch64-linux-android`, das Android SDK und
dessen NDK 28.2.13676358.

```sh
cd sapere-android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

Mit `-Ptrial` wird sie als eigene App installiert und lässt die echten Notizen in
Ruhe. Mit `-Ponyx` ist der Onyx-Stift dabei.

- `rust/`: der Kern mit Notizformat, Strichen und Verschlüsselung.
- `sapere-android/`: die App.

## Dank

[Saber](https://github.com/saber-notes/saber) ist das Werk von Adil Hanney und den Mitwirkenden.
[Lizenz](LICENSE.md).

[Datenschutzerklärung](privacy_policy.md) auf Englisch.
