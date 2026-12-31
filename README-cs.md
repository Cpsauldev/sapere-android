# <img src="metadata/sapere-icon.png" width="32" height="32" alt=""> Sapere

[English](README.md) |
[Español](README-es.md) |
**čeština** |
[Deutsch](README-de.md) |
[中文 (简体中文, 中国)](README-zh-CN.md) |
[中文 (繁體, 台灣)](README-zh-TW.md) |
[العربية](README-ar.md) |
[Tiếng Việt](README-vi.md) |
[Bahasa Indonesia](README-id.md)

Sapere je aplikace pro Android, ve které píšeš rukou a čteš nebo posloucháš své knihy.
Vychází z aplikace [Saber](https://github.com/saber-notes/saber) od Adila Hanneyho a má
stejnou licenci, GPL-3.0. Od prosince 2026 jde o upravenou verzi aplikace Saber s **jádrem
přepsaným do Rustu**, novým rozhraním v Kotlinu a
[mnoha funkcemi, které Saber nemá](#co-sapere-přidává-k-saberu).

Navrhl [cpsauldev](https://github.com/Cpsauldev), vytvořeno s pomocí [Claude](https://claude.com/claude-code).

**Ke stažení v [Releases](https://github.com/Cpsauldev/sapere-android/releases), [F-Droid](https://fdroid.cpsaul.com/fdroid/repo?fingerprint=D92167769A5DC22F9D9CF223E45D16C6315A7FC4F41E7F6258C3E683BD9750BA) nebo [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).**
F-Droid a Obtainium přinášejí i aktualizace. Je potřeba 64bitový Android 8 nebo novější.
Aplikace se stále zkouší: [co ještě zbývá](#co-zbývá-vyzkoušet).

Web: [sapere.cpsaul.com](https://sapere.cpsaul.com) (anglicky a španělsky)

## Jádro přepsané do Rustu

Saber je napsaný v Dartu s Flutterem. V Sapere je jádro napsané znovu v Rustu
a rozhraní v Kotlinu, s Jetpack Compose a Material 3 Expressive. Jádro má na starosti:

- **Poznámky:** čte a ukládá formát Saberu, upravuje a vrací změny zpět i vpřed.
- **Tahy:** tvaruje je podle přítlaku pera a rozpozná čáry, kruhy, obdélníky, trojúhelníky
  a hvězdy.
- **Šifrování** chráněných poznámek pomocí Argon2id a XChaCha20-Poly1305.
- **Knihy:** otevírá formáty jiné než EPUB a PDF a hledá slova ve slovnících.
- **Hlasy:** spouští přímo v zařízení modely umělé inteligence, které knihy předčítají.

Načtení poznámky o velikosti 1,9 MB trvá s tímto jádrem 3 milisekundy a s kódem v Dartu,
který nahrazuje, 592. Měřeno na počítači, ne na tabletu.

## Snímky obrazovky

| Knihovna | Editor | Obálky | Tmavý motiv |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Knihovna"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Obálky"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Tmavý motiv"> |

| Na tabletu | V režimu elektronického inkoustu |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="Na tabletu"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="V režimu elektronického inkoustu"> |

## Co Sapere přidává k Saberu

### Tvoje knihy, i jako audioknihy

- **Udělej ze svých EPUB audioknihy** s hlasy umělé inteligence, které fungují v zařízení,
  bez připojení a bez účtu. Čtená věta se zvýrazní a čtení pokračuje i s vypnutou
  obrazovkou. Nechybí časovač vypnutí.
- Každý hlas vybíráš podle toho, jak zní, ve španělštině ze Španělska nebo z Latinské
  Ameriky, v angličtině, němčině a francouzštině, a stáhneš jen ten (60 až 230 MB). Na
  telefonech a tabletech, ne na elektronickém inkoustu.
- Knihovna pro knihy s vlastními policemi, oddělená od sešitů. Otevírá EPUB, PDF, MOBI,
  AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML a Word (DOCX). Knihy s ochranou proti kopírování
  lze otevřít jen v aplikaci jejich obchodu.
- Zvýraznění, záložky a poznámky, psané na klávesnici nebo rukou.
- Slovníky z Wikislovníku a FreeDict, které fungují offline, k vyhledávání a překladu slov.
- Velikost textu, písmo, řádkování, okraje a barva stránky.

### Umělá inteligence s tarifem, který už máš

- Přihlas se svým účtem ChatGPT, bez klíče API a bez dalšího předplatného, nebo použij
  vlastní klíč API Gemini.
- Zakroužkuj něco v sešitu nebo to vyber v knize a nech si to vysvětlit, přeložit nebo
  shrnout. Přepíše i vzorce.
- Převeď rukopis na text.
- Posílá se jen to, co zakroužkuješ nebo vybereš, do OpenAI nebo do Googlu, a jen když o to
  požádáš.

### Sešity

- Stránky se otáčejí do strany jako v knize: přejetím, klepnutím na okraj nebo tlačítky. Na
  šířku jsou vidět dvě najednou.
- Šablony pro plánování: bodový deník, Eisenhowerova matice a Franklinův den. Každá
  stránka může mít vlastní.
- Obsah v každém sešitu, aby ses vrátil na stránku, kde téma začíná.
- Zvukové poznámky, nahrané při psaní nebo přidané ze souboru. Každá zůstává u své stránky.
- Obálky s různými vzory a barvami, nebo s fotografií.
- Nástroje se složí do jednoho tlačítka, které lze přetáhnout kamkoli, a dvojité klepnutí na
  stránku skryje lišty. Guma umí smazat i to, co zakroužkuješ.
- Když použiješ pero, prst přestane psát a posouvá stránku.

### Soukromí a zálohy

- Poznámky chráněné heslem a šifrované v zařízení. Odemykají se otiskem prstu nebo PINem.
- Šifrovaná synchronizace s Drime, kromě Nextcloudu, a to i knih se zvýrazněním, poznámkami
  a místem čtení.
- Automatická záloha sešitů jednou denně na Disk Google nebo kamkoli jinam, volitelně
  s heslem.
- Koš: smazané poznámky lze obnovit po dobu 30 dnů.

### Tablety, telefony a elektronický inkoust

- Rozhraní pro každou velikost, ve 28 jazycích, bez načítání při otevření sešitu.
- Režim elektronického inkoustu, který se na rozpoznaných čtečkách zapne sám.

## Co zůstává ze Saberu

Formát poznámek, takže otevře poznámky ze Saberu, a to, čím byl dobrý: plnicí
pero, kuličkové pero, tužka, zvýrazňovač, tvary a laserové ukazovátko; psaní do PDF a fotek;
složky ve složkách; tabule, která vyplní obrazovku; tmavý motiv i na stránkách; a šifrovaná
synchronizace s Nextcloudem. Saber je i pro iPhone, Windows, Mac a Linux, Sapere jen pro
Android.

## Čtečky s elektronickým inkoustem (experimentální)

Podpora je experimentální: vznikla podle dokumentace a u Lenova podle firmwaru.
**Žádná čtečka nebyla vyzkoušena přímo na zařízení.**

Je potřeba 64bitový Android 8 nebo novější a možnost nainstalovat APK. Mnoho
modelů těchto značek to nesplňuje.

| Čtečka | Režim elektronického inkoustu | Pero | Čištění obrazovky |
| --- | --- | --- | --- |
| Lenovo Smart Paper (SP101FU) | Automaticky | Kreslí systém, rychlejší | Ano, v pauzách nebo z nabídky |
| Onyx Boox | Automaticky | Běžné, pomalejší. Rychlé je v samostatném sestavení, které se nevydává | Vlastní funkce čtečky |
| Bigme, Boyue, Likebook, Meebook, HyRead, Supernote, Viwoods, inkBook, MobiScribe, Moaan inkPalm, Tolino, PocketBook, Crema, Ridi, Nook (BNRV), Hisense Touch, Sony Digital Paper, iFLYTEK | Automaticky, podle značky nebo modelu | Běžné, pomalejší | Vlastní funkce čtečky |
| Ostatní s Androidem | Ručně v nastavení aplikace | Běžné, pomalejší | Vlastní funkce čtečky |
| Kindle, Kobo a reMarkable | Nepodporováno: nepoužívají Android | | |

Tento režim má světlý šedý motiv bez animací, otáčí stránky najednou a používá
černobílé nabídky.

## Co zbývá vyzkoušet

Automatické testy i kontroly v emulovaném Androidu prošly. Na skutečných
zařízeních a účtech je třeba vyzkoušet:

- [ ] Psaní perem na tabletu: prodlevu, přítlak a opření ruky.
- [ ] Gesta pera Xiaomi Focus Pen Pro: přejetím otočit stránku, stisknutím gumovat.
- [ ] Lenovo Smart Paper: systémové pero, čištění obrazovky a rychlé režimy.
- [ ] Čtečky Onyx Boox s běžným i rychlým perem.
- [ ] Ostatní čtečky z tabulky.
- [ ] Odemykání otiskem prstu.
- [ ] Synchronizaci se skutečným serverem Nextcloud a se Saberem na jiném zařízení.
- [ ] Synchronizaci se skutečným účtem Drime.
- [ ] Automatická záloha ve skutečném účtu Disku Google.
- [ ] Přihlášení k ChatGPT a odpovědi.
- [ ] Použití klíče API Gemini.
- [ ] Převod skutečného rukopisu na text.
- [ ] Čtení knih na skutečném zařízení, hlavně s elektronickým inkoustem, kde
      rychlost otáčení stránek ještě není změřena, a skutečné knihy pro Kindle.
- [ ] Výdrž baterie během celého dne.
- [ ] Překlady: 26 z 28 jazyků a většinu verzí tohoto souboru přeložil Claude a
      žádný rodilý mluvčí je nezkontroloval.

## Sestavení

Potřebuješ Javu 21, Rust s cílem `aarch64-linux-android`, Android SDK a jeho NDK
28.2.13676358.

```sh
cd sapere-android
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

S `-Ptrial` se nainstaluje jako jiná aplikace a skutečných poznámek se nedotkne.
S `-Ponyx` obsahuje pero Onyx.

- `rust/sapere_core/`: jádro.
- `rust/sapere_speech/`: hlasy.
- `rust/pokka_core/`: modul pro některé hlasy, z [Pokka](https://pypi.org/project/pokka-tts/), přizpůsobený telefonům.
- `rust/sapere_android/`: propojení jádra s aplikací.
- `sapere-android/`: aplikace.

## Poděkování

[Saber](https://github.com/saber-notes/saber) je dílem Adila Hanneyho a přispěvatelů. [Licence](LICENSE.md).

[Zásady ochrany soukromí](privacy_policy.md) v angličtině.
