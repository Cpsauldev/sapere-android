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

Sapere es una app para tomar notas a mano y leer libros en Android. Parte de
[Saber](https://github.com/saber-notes/saber), de Adil Hanney, y tiene la misma
licencia, GPL-3.0.
Es una versión modificada de Saber desde diciembre de 2026.

Su núcleo está escrito en Rust y su interfaz en Kotlin, con Jetpack Compose y
Material 3 Expressive. Lee y guarda las notas en el formato de Saber, y necesita
Android 8 o posterior de 64 bits.

Diseñada por [cpsauldev](https://github.com/Cpsauldev) y construida con [Claude](https://claude.com/claude-code).

**Las versiones están en [Releases](https://github.com/Cpsauldev/sapere-android/releases).** Aún está en pruebas: [mira lo que falta](#pendiente-de-probar).

Para recibir las actualizaciones, añádela a [**Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Cpsauldev/sapere-android).

## Capturas

| Biblioteca | Editor | Portadas | Tema oscuro |
| --- | --- | --- | --- |
| <img src="sapere-android/screenshots/phone_1_home.png" width="200" alt="Biblioteca"> | <img src="sapere-android/screenshots/phone_2_editor.png" width="200" alt="Editor"> | <img src="sapere-android/screenshots/phone_3_covers.png" width="200" alt="Portadas"> | <img src="sapere-android/screenshots/phone_4_dark.png" width="200" alt="Tema oscuro"> |

| En una tablet | En el modo de tinta electrónica |
| --- | --- |
| <img src="sapere-android/screenshots/tablet.png" width="480" alt="En una tablet"> | <img src="sapere-android/screenshots/eink.png" width="260" alt="En el modo de tinta electrónica"> |

## Funciones

### Leer y escribir

- Las páginas se pasan en horizontal, como en un libro: deslizando, tocando los
  bordes o con los botones. El zoom no descuadra la página.
- En apaisado se ven dos páginas juntas, como un libro abierto.
- Índice en cada cuaderno: pon título a la página donde empieza un tema y vuelve a
  ella desde la lista.
- Pluma, bolígrafo, lápiz, subrayador y formas. El borrador también puede quitar
  lo que rodeas.
- Las herramientas se pliegan en un solo botón, que puedes arrastrar a cualquier
  sitio. Abre una barra lateral estrecha con herramientas, colores, deshacer y
  páginas.
- Dos toques en la página ocultan las barras.
- Al usar un lápiz, el dedo deja de escribir y mueve la página.
- Un asistente de lectura explica, traduce o resume lo que se rodea, y pasa a
  limpio fórmulas.
- Notas de audio: se graba mientras se escribe, o se añade un archivo de audio.
  Cada una queda en su página y se guarda y sincroniza con el cuaderno.
- La escritura a mano se puede convertir en texto.
- Las dos cosas usan la cuenta de ChatGPT de cada persona o su propia clave de
  API de Gemini. Lo rodeado se envía a OpenAI o a Google.

### Libros

- Los libros tienen su propia sección y sus estantes, aparte de los cuadernos.
- Abre EPUB, PDF, MOBI, AZW3, KFX, FB2, CBZ, TXT, Markdown, HTML y Word (DOCX).
  Los libros con protección anticopia solo se abren en la app de su tienda.
- Subrayados, marcadores y notas, escritas con teclado o a mano. El asistente de
  lectura trabaja con lo que se selecciona.
- Diccionarios de Wikcionario y FreeDict, que se descargan una vez y sirven sin
  conexión para buscar palabras y traducirlas.
- Escuchar un EPUB como un audiolibro, con voces de IA que funcionan sin conexión: se
  resalta la frase que suena y sigue con la pantalla apagada. La voz se elige por
  cómo suena, en español de España o de Latinoamérica, inglés, alemán y francés:
  escuchas una muestra, ves lo que ocupa (de 60 a 230 MB, y menos si ya tienes otra)
  y descargas solo esa. En móviles y tablets, no en tinta electrónica.
- Tamaño y tipo de letra, interlineado, márgenes y color de la página.
- Se sincronizan con tus cuadernos por Nextcloud o Drime, cifrados, con el punto por donde vas,
  los subrayados, los marcadores y las notas. Aún no entran en la copia automática.

### Organizar

- Portadas para los cuadernos: varios diseños y colores, o una foto.
- Papelera: lo eliminado se puede recuperar durante 30 días.
- Notas protegidas con contraseña, cifradas en el dispositivo. Se desbloquean
  con huella o, si no hay lector, con un PIN.
- Copia automática, una vez al día, en Google Drive o en otro sitio, con
  contraseña si quieres.

### Interfaz

- Interfaz para móviles y tablets.
- Al abrir un cuaderno no aparece ninguna pantalla de carga.
- Modo de tinta electrónica, que se activa solo en los lectores que reconoce:
  blanco y negro, sin animaciones y con limpieza de la pantalla.
- En el Lenovo Smart Paper (SP101FU), el sistema dibuja el trazo mientras se
  escribe, con funciones internas de Lenovo.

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
- [ ] La copia automática en una cuenta real de Google Drive.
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

- `rust/`: el núcleo, con el formato de las notas, los trazos y el cifrado.
- `sapere-android/`: la app.

## Créditos

[Saber](https://github.com/saber-notes/saber) es obra de Adil Hanney y sus
colaboradores. [Licencia](LICENSE.md).

[Política de privacidad](privacy_policy-es.md) · [Aviso legal](legal_notice-es.md)
