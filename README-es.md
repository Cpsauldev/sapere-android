# <img src="metadata/sapere-icon.png" width="32" height="32" alt=""> Sapere

[English](README.md) |
**Español** |
[čeština](README-cs.md) |
[Deutsch](README-de.md) |
[中文 (简体中文, 中国)](README-zh-CN.md) |
[中文 (繁體, 台灣)](README-zh-TW.md) |
[العربية](README-ar.md) |
[Tiếng Việt](README-vi.md) |
[Bahasa Indonesia](README-id.md)

Sapere es una app de Android para escribir a mano, y para leer o escuchar tus libros.
Parte de [Saber](https://github.com/saber-notes/saber), de Adil Hanney, y tiene la misma
licencia, GPL-3.0. Es una versión modificada de Saber desde diciembre de 2026, con **el
núcleo reescrito en Rust**, una interfaz nueva en Kotlin y
[muchas funciones que Saber no tiene](#lo-que-sapere-añade-a-saber).

Diseñada por [cpsauldev](https://github.com/Cpsauldev) y construida con [Claude](https://claude.com/claude-code).

**Descárgala en [Releases](https://github.com/Cpsauldev/sapere-android/releases), [F-Droid](https://fdroid.cpsaul.com/fdroid/repo?fingerprint=D92167769A5DC22F9D9CF223E45D16C6315A7FC4F41E7F6258C3E683BD9750BA) u [Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).**
F-Droid y Obtainium también traen las actualizaciones. Necesita Android 8 o posterior de
64 bits. Aún está en pruebas: [mira lo que falta](#pendiente-de-probar).

Web: [sapere.cpsaul.com](https://sapere.cpsaul.com/?es)

## Un núcleo reescrito en Rust

Saber está escrita en Dart, con Flutter. En Sapere, el núcleo está escrito de nuevo
en Rust y la interfaz en Kotlin, con Jetpack Compose y Material 3
Expressive. El núcleo se encarga de:

- **Las notas:** lee y guarda el formato de Saber, y edita, deshace y rehace.
- **Los trazos:** les da forma según la presión del lápiz y reconoce líneas, círculos,
  rectángulos, triángulos y estrellas.
- **El cifrado** de las notas protegidas, con Argon2id y XChaCha20-Poly1305.
- **Los libros:** abre los formatos que no son EPUB ni PDF y busca palabras en los
  diccionarios.
- **Las voces:** ejecuta en el propio dispositivo los modelos de IA que leen los libros en
  voz alta.

Leer una nota de 1,9 MB tarda 3 milisegundos con este núcleo y 592 con el código en Dart
al que sustituye. Está medido en un ordenador, no en una tablet.

## Capturas

| Biblioteca | Editor | Portadas | Tema oscuro |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Biblioteca"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Portadas"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Tema oscuro"> |

| En una tablet | En el modo de tinta electrónica |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="En una tablet"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="En el modo de tinta electrónica"> |

## Lo que Sapere añade a Saber

### Tus libros, también como audiolibros

- **Convierte tus propios EPUB en audiolibros**, con voces de IA que funcionan en el
  dispositivo, sin conexión y sin cuenta. Se resalta la frase que suena y sigue con la
  pantalla apagada. Tiene temporizador para dormir.
- Cada voz se elige por cómo suena, en español de España o de Latinoamérica, inglés,
  alemán y francés, y se descarga solo esa (de 60 a 230 MB). En móviles y tablets, no en
  tinta electrónica.
- Una biblioteca para los libros, con sus estantes, aparte de los cuadernos. Abre EPUB,
  PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML y Word (DOCX). Los libros con
  protección anticopia solo se abren en la app de su tienda.
- Subrayados, marcadores y notas, escritas con teclado o a mano.
- Diccionarios de Wikcionario y FreeDict, que sirven sin conexión, para buscar palabras y
  traducirlas.
- Tamaño y tipo de letra, interlineado, márgenes y color de la página.

### IA con el plan que ya tienes

- Inicia sesión con tu cuenta de ChatGPT, sin clave de API ni otra suscripción, o usa tu
  propia clave de API de Gemini.
- Rodea algo en un cuaderno, o selecciónalo en un libro, para que te lo explique, traduzca
  o resuma. También pasa a limpio fórmulas.
- Cambia por texto la escritura de una página entera, o solo lo que rodeas.
- Solo se envía lo que rodeas o seleccionas, o lo escrito en la página que conviertes, a OpenAI o a Google, y solo cuando lo pides.

### Cuadernos

- Las páginas se pasan en horizontal, como en un libro: deslizando, tocando los bordes o
  con los botones. En apaisado se ven dos juntas.
- Plantillas para planificar: diario por puntos, matriz de Eisenhower y día de Franklin.
  Cada página puede tener la suya.
- Índice en cada cuaderno, para volver a la página donde empieza un tema.
- Notas de audio, grabadas mientras escribes o añadidas desde un archivo. Cada una queda en
  su página.
- Portadas con varios diseños y colores, o con una foto.
- Las herramientas se pliegan en un solo botón, que puedes arrastrar a cualquier sitio, y
  dos toques en la página ocultan las barras. El borrador también puede quitar lo que
  rodeas.
- Al usar un lápiz, el dedo deja de escribir y mueve la página.

### Privacidad y copias

- Notas protegidas con contraseña, cifradas en el dispositivo. Se desbloquean con huella o
  con un PIN.
- Sincronización cifrada con Drime, además de Nextcloud, que incluye los libros con sus
  subrayados, sus notas y el punto por donde vas.
- Copia automática de los cuadernos, una vez al día, donde tú elijas, con
  contraseña si quieres.
- Papelera: lo eliminado se puede recuperar durante 30 días.

### Tablets, móviles y tinta electrónica

- Una interfaz para cada tamaño, en 28 idiomas, sin pantalla de carga al abrir un cuaderno.
- Modo de tinta electrónica, que se activa solo en los lectores que reconoce.

## Lo que conserva de Saber

El formato de las notas, así que abre las de Saber, y lo que la hacía buena:
pluma, bolígrafo, lápiz, subrayador, formas y puntero láser; escribir sobre PDF y fotos;
carpetas dentro de carpetas; la pizarra, que ocupa toda la pantalla; el tema oscuro, también
en las páginas; y la sincronización cifrada con Nextcloud. Saber también es para iPhone,
Windows, Mac y Linux; Sapere es solo para Android.

## Lectores de tinta electrónica (experimental)

La compatibilidad es experimental: está hecha a partir de documentación y, en el
Lenovo, de su firmware. **Ninguno se ha probado en el aparato.**

Hace falta Android 8 o posterior de 64 bits y que el lector deje instalar un APK.
Muchos modelos de estas marcas no lo cumplen.

| Lector | Modo de tinta electrónica | Lápiz | Limpieza de la pantalla |
| --- | --- | --- | --- |
| Lenovo Smart Paper (SP101FU) | Automático | Lo dibuja el sistema, más rápido | Sí, en las pausas o desde el menú |
| Onyx Boox | Automático | Normal, más lento. El rápido va en una compilación aparte, que no se publica | La del propio lector |
| Bigme, Boyue, Likebook, Meebook, HyRead, Supernote, Viwoods, inkBook, MobiScribe, Moaan inkPalm, Tolino, PocketBook, Crema, Ridi, Nook (BNRV), Hisense Touch, Sony Digital Paper, iFLYTEK | Automático, por la marca o el modelo | Normal, más lento | La del propio lector |
| Otros con Android | A mano, en Ajustes > Apariencia > Tipo de pantalla | Normal, más lento | La del propio lector |
| Kindle, Kobo y reMarkable | No son compatibles: no usan Android | | |

El modo de tinta electrónica pone el tema claro y gris, quita las animaciones,
pasa la página de golpe y usa menús en blanco y negro.

## Pendiente de probar

Las pruebas automáticas y las de un Android simulado pasan. Falta probar en
aparatos y cuentas reales:

- [ ] Escribir en una tableta con lápiz: retraso, presión y apoyo de la mano.
- [ ] Los gestos del Xiaomi Focus Pen Pro: deslizar para pasar página y apretar para borrar.
- [ ] El Lenovo Smart Paper: el lápiz del sistema, la limpieza de la pantalla y
      los modos rápidos.
- [ ] Los lectores Onyx Boox, con el lápiz normal y con el rápido.
- [ ] El resto de los lectores de la tabla.
- [ ] Desbloquear con la huella.
- [ ] Sincronizar con un servidor Nextcloud real, y con Saber en otro aparato.
- [ ] Sincronizar con una cuenta real de Drime.
- [ ] La copia automática en una cuenta real de una nube.
- [ ] Iniciar sesión en ChatGPT y recibir respuestas.
- [ ] Usar una clave de API de Gemini.
- [ ] Convertir en texto escritura real en español.
- [ ] Leer libros en un aparato real, sobre todo de tinta electrónica, donde no
      se ha medido la velocidad al pasar página, y abrir libros reales de
      Kindle.
- [ ] La batería durante un día de uso.
- [ ] Las traducciones: 26 de los 28 idiomas y casi todas las versiones de este
      archivo las tradujo Claude, y no las ha revisado ningún hablante nativo.

## Compilar

Hacen falta Java 21, Rust con el destino `aarch64-linux-android`, el SDK de
Android y su NDK 28.2.13676358.

```sh
cd sapere-android
./gradlew :app:testDebugUnitTest   # las pruebas
./gradlew :app:assembleRelease     # el APK, firmado con la clave de prueba
```

Con `-Ptrial` se instala como otra app, sin tocar las notas de la real. Con
`-Ponyx` incluye el lápiz de Onyx.

- `rust/sapere_core/`: el núcleo.
- `rust/sapere_speech/`: las voces.
- `rust/pokka_core/`: el motor de algunas de las voces, de [Pokka](https://pypi.org/project/pokka-tts/), adaptado a móviles.
- `rust/sapere_android/`: lo que une el núcleo con la app.
- `sapere-android/`: la app.

## Créditos

[Saber](https://github.com/saber-notes/saber) es obra de Adil Hanney y sus
colaboradores. [Licencia](LICENSE.md).

[Política de privacidad](privacy_policy-es.md) · [Aviso legal](legal_notice-es.md)
