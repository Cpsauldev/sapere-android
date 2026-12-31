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

Sapere je aplikace pro ručně psané poznámky pro Android. Vychází z aplikace
[Saber](https://github.com/saber-notes/saber) od Adila Hanneyho a má stejnou licenci, GPL-3.0.
Od prosince 2026 jde o upravenou verzi aplikace Saber.

Jádro je napsané v Rustu a rozhraní v Kotlinu, s Jetpack Compose a Material 3
Expressive. Poznámky čte a ukládá ve formátu Saberu a potřebuje 64bitový Android
8 nebo novější.

Navrhl [cpsauldev](https://github.com/Cpsauldev), vytvořeno s pomocí [Claude](https://claude.com/claude-code).

**Ke stažení v [Releases](https://github.com/Cpsauldev/sapere-android/releases).** Aplikace se stále zkouší: [co ještě zbývá](#co-zbývá-vyzkoušet).

Pro aktualizace ji přidej do [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).

## Snímky obrazovky

| Knihovna | Editor | Obálky | Tmavý motiv |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Knihovna"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Obálky"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Tmavý motiv"> |

| Na tabletu | V režimu elektronického inkoustu |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="Na tabletu"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="V režimu elektronického inkoustu"> |

## Funkce

### Čtení a psaní

- Stránky se otáčejí do strany jako v knize: přejetím, klepnutím na okraj nebo
  tlačítky. Přiblížení stránku neposune.
- Plnicí pero, kuličkové pero, tužka, zvýrazňovač a tvary. Guma umí smazat i to,
  co zakroužkuješ.
- Nástroje se složí do jednoho tlačítka, které lze přetáhnout kamkoli. Otevře
  úzký postranní panel s nástroji, barvami, krokem zpět a stránkami.
- Dvojité klepnutí na stránku skryje lišty.
- Když použiješ pero, prst přestane psát a posouvá stránku.
- Pomocník pro čtení vysvětlí, přeloží nebo shrne to, co zakroužkuješ, a přepíše
  vzorce.
- Rukopis lze převést na text.
- Obojí používá tvůj účet ChatGPT nebo tvůj vlastní klíč API Gemini.
  Zakroužkovaná část se posílá do OpenAI nebo do Googlu.

### Knihy

- Knihy mají vlastní sekci a police, oddělené od sešitů.
- Otevírá EPUB, PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML a Word
  (DOCX). Knihy s ochranou proti kopírování lze otevřít jen v aplikaci jejich
  obchodu.
- Zvýraznění, záložky a poznámky, psané na klávesnici nebo rukou. Asistent čtení
  pracuje s vybraným textem.
- Slovníky z Wikislovníku a FreeDict, které se stáhnou jednou a fungují offline,
  k vyhledávání a překladu slov.
- Poslech knihy EPUB jako audioknihy s hlasy umělé inteligence, které fungují
  offline: čtená věta se zvýrazní a čtení pokračuje i s vypnutou obrazovkou.
  Hlas si vyberete podle toho, jak zní, ve španělštině ze Španělska nebo z Latinské
  Ameriky, v angličtině, němčině a francouzštině: poslechnete si ukázku, uvidíte
  velikost (60 až 230 MB, méně, pokud už jiný máte) a stáhnete jen ten. Na telefonech a tabletech, ne na
  elektronickém inkoustu.
- Velikost textu, písmo, řádkování, okraje a barva stránky.
- Synchronizují se s vašimi sešity přes Drime, šifrovaně, i s místem čtení,
  zvýrazněním, záložkami a poznámkami. Zatím se nezálohují.

### Uspořádání

- Obálky sešitů: různé vzory a barvy, nebo fotografie.
- Koš: smazané poznámky lze obnovit po dobu 30 dnů.
- Poznámky chráněné heslem a šifrované v zařízení. Odemykají se otiskem prstu,
  nebo PINem, pokud zařízení nemá čtečku.
- Automatická záloha jednou denně na Disk Google nebo kamkoli jinam, volitelně
  s heslem.

### Rozhraní

- Rozhraní pro telefony a tablety.
- Při otevření sešitu se nezobrazuje načítání.
- Režim elektronického inkoustu, který se na rozpoznaných čtečkách zapne sám.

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

- `rust/`: jádro s formátem poznámek, tahy a šifrováním.
- `sapere-android/`: aplikace.

## Poděkování

[Saber](https://github.com/saber-notes/saber) je dílem Adila Hanneyho a přispěvatelů. [Licence](LICENSE.md).

[Zásady ochrany soukromí](privacy_policy.md) v angličtině.
