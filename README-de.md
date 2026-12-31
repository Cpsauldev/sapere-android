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

Sapere ist eine App für Android, um von Hand zu schreiben und deine Bücher zu lesen oder
anzuhören. Sie geht auf [Saber](https://github.com/saber-notes/saber) von Adil Hanney
zurück und hat dieselbe Lizenz, GPL-3.0. Seit Dezember 2026 ist sie eine veränderte
Version von Saber, mit **in Rust neu geschriebenem Kern**, einer neuen Oberfläche in Kotlin
und [vielem, was Saber nicht hat](#was-sapere-gegenüber-saber-hinzufügt).

Entworfen von [cpsauldev](https://github.com/Cpsauldev) und gebaut mit [Claude](https://claude.com/claude-code).

**Zum Herunterladen bei [Releases](https://github.com/Cpsauldev/sapere-android/releases), [F-Droid](https://fdroid.cpsaul.com/fdroid/repo?fingerprint=D92167769A5DC22F9D9CF223E45D16C6315A7FC4F41E7F6258C3E683BD9750BA) oder [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).**
F-Droid und Obtainium bringen auch die Updates. Nötig ist Android 8 oder neuer mit 64 Bit.
Sie wird noch getestet: [was noch fehlt](#noch-zu-testen).

Website: [sapere.cpsaul.com](https://sapere.cpsaul.com) (Englisch und Spanisch)

## Ein in Rust neu geschriebener Kern

Saber ist in Dart mit Flutter geschrieben. In Sapere ist der Kern in Rust neu geschrieben
und die Oberfläche in Kotlin mit Jetpack Compose und Material 3 Expressive.
Der Kern übernimmt:

- **Notizen:** liest und speichert das Format von Saber, bearbeitet, macht rückgängig und
  stellt wieder her.
- **Striche:** formt sie nach dem Druck des Stifts und erkennt Linien, Kreise, Rechtecke,
  Dreiecke und Sterne.
- **Verschlüsselung** der geschützten Notizen mit Argon2id und XChaCha20-Poly1305.
- **Bücher:** öffnet die Formate außer EPUB und PDF und schlägt Wörter in den Wörterbüchern
  nach.
- **Stimmen:** führt die KI-Modelle, die Bücher vorlesen, auf dem Gerät selbst aus.

Eine Notiz mit 1,9 MB zu lesen dauert mit diesem Kern 3 Millisekunden und mit dem
Dart-Code, den er ersetzt, 592. Gemessen auf einem Computer, nicht auf einem Tablet.

## Screenshots

| Bibliothek | Editor | Einbände | Dunkles Design |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Bibliothek"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Einbände"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Dunkles Design"> |

| Auf einem Tablet | Im E-Ink-Modus |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="Auf einem Tablet"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="Im E-Ink-Modus"> |

## Was Sapere gegenüber Saber hinzufügt

### Deine Bücher, auch als Hörbücher

- **Mach aus deinen eigenen EPUBs Hörbücher**, mit KI-Stimmen, die auf dem Gerät laufen,
  ohne Verbindung und ohne Konto. Der gelesene Satz wird hervorgehoben, und es geht bei
  ausgeschaltetem Bildschirm weiter. Mit Einschlaftimer.
- Jede Stimme wählst du nach ihrem Klang, auf Spanisch aus Spanien oder Lateinamerika,
  Englisch, Deutsch und Französisch, und lädst nur diese herunter (60 bis 230 MB). Auf
  Smartphones und Tablets, nicht auf E-Ink.
- Eine Bibliothek für Bücher mit eigenen Regalen, getrennt von den Notizbüchern. Öffnet
  EPUB, PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML und Word (DOCX). Bücher mit
  Kopierschutz lassen sich nur in der App ihres Shops öffnen.
- Markierungen, Lesezeichen und Notizen, getippt oder handschriftlich.
- Wörterbücher von Wiktionary und FreeDict, offline nutzbar, zum Nachschlagen und
  Übersetzen von Wörtern.
- Schriftgröße, Schriftart, Zeilenabstand, Ränder und Seitenfarbe.

### KI mit dem Tarif, den du schon hast

- Melde dich mit deinem ChatGPT-Konto an, ohne API-Schlüssel und ohne weiteres Abo, oder
  nutze deinen eigenen Gemini-API-Schlüssel.
- Kreise etwas in einem Notizbuch ein oder wähle es in einem Buch aus, um es erklären,
  übersetzen oder zusammenfassen zu lassen. Auch Formeln werden ins Reine geschrieben.
- Wandle Handschrift in Text um.
- Nur das Eingekreiste oder Ausgewählte wird an OpenAI oder an Google gesendet, und nur,
  wenn du es verlangst.

### Notizbücher

- Seiten werden seitlich umgeblättert, wie in einem Buch: durch Wischen, Tippen auf den Rand
  oder mit Tasten. Im Querformat sind zwei zugleich zu sehen.
- Vorlagen zum Planen: Punkte-Tagebuch, Eisenhower-Matrix und Franklins Tag. Jede Seite kann
  ihre eigene haben.
- Ein Inhaltsverzeichnis in jedem Notizbuch, um zum Anfang eines Themas zurückzukehren.
- Audionotizen, beim Schreiben aufgenommen oder aus einer Datei hinzugefügt. Jede bleibt bei
  ihrer Seite.
- Einbände mit mehreren Mustern und Farben oder mit einem Foto.
- Die Werkzeuge lassen sich zu einer einzigen Taste einklappen, die du überallhin ziehen
  kannst, und zweimal Tippen auf die Seite blendet die Leisten aus. Der Radierer kann auch
  entfernen, was du einkreist.
- Wenn du einen Stift benutzt, schreibt der Finger nicht mehr, sondern bewegt die Seite.

### Datenschutz und Sicherungen

- Notizen mit Passwortschutz, auf dem Gerät verschlüsselt. Entsperrt wird per Fingerabdruck
  oder PIN.
- Verschlüsselte Synchronisierung mit Drime, zusätzlich zu Nextcloud, auch für die Bücher
  samt Markierungen, Notizen und Lesestelle.
- Eine automatische Sicherung der Notizbücher, einmal am Tag, in Google Drive oder an einem
  anderen Ort, auf Wunsch mit Passwort.
- Ein Papierkorb: Gelöschtes lässt sich 30 Tage lang wiederherstellen.

### Tablets, Handys und E-Ink

- Eine Oberfläche für jede Größe, in 28 Sprachen, ohne Ladebildschirm beim Öffnen eines
  Notizbuchs.
- Ein E-Ink-Modus, der sich auf erkannten Readern von selbst einschaltet.

## Was es von Saber behält

Das Format der Notizen, sodass es die von Saber öffnet, und was Saber gut gemacht
hat: Füller, Kugelschreiber, Bleistift, Textmarker, Formen und Laserpointer; Schreiben auf
PDFs und Fotos; Ordner in Ordnern; das Whiteboard, das den Bildschirm füllt; das dunkle
Design, auch auf den Seiten; und die verschlüsselte Synchronisierung mit Nextcloud. Saber gibt
es auch für iPhone, Windows, Mac und Linux, Sapere nur für Android.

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

- `rust/sapere_core/`: der Kern.
- `rust/sapere_speech/`: die Stimmen.
- `rust/pokka_core/`: die Engine einiger Stimmen, aus [Pokka](https://pypi.org/project/pokka-tts/), an Handys angepasst.
- `rust/sapere_android/`: die Verbindung zwischen Kern und App.
- `sapere-android/`: die App.

## Dank

[Saber](https://github.com/saber-notes/saber) ist das Werk von Adil Hanney und den Mitwirkenden.
[Lizenz](LICENSE.md).

[Datenschutzerklärung](privacy_policy.md) auf Englisch.
