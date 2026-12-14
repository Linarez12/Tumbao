# Tumbao

[![Compilar APK](https://github.com/Linarez12/Tumbao/actions/workflows/build.yml/badge.svg)](https://github.com/Linarez12/Tumbao/actions/workflows/build.yml)

**Descargar:** pestaña [Releases](https://github.com/Linarez12/Tumbao/releases) (el `arm64` sirve para casi todos los teléfonos).
**Pachanga desde el navegador:** https://linarez12.github.io/Tumbao/pachanga/?p=CÓDIGO
 🍡🎵

Reproductor de música para Android al estilo de Mochy Music: busca en YouTube Music, reproduce en segundo plano, arma radio automática, muestra letras sincronizadas y descarga para escuchar sin internet. Sin cuentas ni servidor.

## Stack
- **Kotlin + Jetpack Compose**. Diseño inspirado en Mochy: negro puro, letra Inter, barra flotante tipo píldora y reproductor con la carátula a pantalla completa
- **Media3 / ExoPlayer + MediaSession**: reproducción en segundo plano, notificación, controles en pantalla de bloqueo y audífonos
- **NewPipeExtractor**: saca la URL del audio de YouTube. Hace lo mismo que yt-dlp, pero está escrito en Java y corre nativo en Android
- **InnerTube (API interna de YouTube Music)**: búsqueda, sugerencias y radio, igual que Mochy, RiMusic e InnerTune
- **LRCLib**: letras sincronizadas, gratis y sin llave

## Funciones
- Inicio: saludo, géneros rápidos, "Volver a escuchar", "Mezcla para ti" (radio de lo último que oíste), favoritos
- Búsqueda con autocompletado. Al tocar una canción, la radio sigue sola
- Reproductor completo con portada animada, fondo difuminado (Android 12+), aleatorio, repetir y cola editable
- Letras sincronizadas: tocas una línea y salta a esa parte de la canción
- Descargas por pedazos de 1 MB, que luego se reproducen offline
- Biblioteca: Favoritos, Descargas e Historial

## Estructura
```
app/src/main/java/com/osbin/tumbao/
  data/      Song, InnerTube, NewPipeBridge (StreamResolver), Lyrics, Library, MusicRepo
  playback/  PlaybackService (ExoPlayer + MediaSession), PlayerConnection (MediaController)
  ui/        MainActivity, Screens (Inicio/Buscar/Biblioteca), PlayerScreen, Components, Theme
```
Las canciones se encolan como `tumbao://song/<id>`. Al reproducir, un `ResolvingDataSource` revisa si el archivo está descargado y, si no, pide una URL fresca de YouTube. Así las URLs no se vencen mientras la canción espera en la cola.

## Compilar
Necesitas JDK 17 o 21 y el Android SDK 35:
```
./gradlew assembleRelease       # APK en app/build/outputs/apk/release/
./gradlew testDebugUnitTest     # prueba contra YouTube Music, NewPipe y LRCLib en vivo
```
Si YouTube cambia algo y deja de sonar, lo primero es subir la versión de NewPipeExtractor en `app/build.gradle.kts`.

## Licencia

Tumbao es software libre bajo **GPL-3.0** (archivo `LICENSE`). La sincronía de videos y letras
(`app/src/main/java/com/osbin/tumbao/sync/`) está adaptada de
[Mochy Music](https://github.com/realidkroo/Mochy-Music) (GPL-3.0), con su crédito en cada archivo.

## Novedades 0.9.1

- **Actualizaciones dentro de la app** desde GitHub Releases (ver `CHANGELOG.md`, que es de donde salen las notas).

## Novedades 0.9

- **Color de la canción**: el acento de toda la app cambia con la portada que suena.
- **Fondo de video** en el reproductor (el videoclip mudo detrás, como Mochy).
- **Brillo** en la línea de la letra que suena.
- **Deslizar el mini reproductor** a los lados para cambiar de canción.
- **Búsquedas recientes** (con opción de pausarlas o borrarlas).
- **Sin internet**: aviso en Inicio con botón para escuchar tus descargas.
- Comportamiento: seguir sonando al cerrar la app (opcional), reanudar al conectar audífonos o bocina,
  pausar con el volumen en 0, y pasar a la siguiente si una canción no carga (se detiene si fallan 3 seguidas).
- "Ok Google, pon … en Tumbao".
- Revisión con Android Lint: 0 errores.

## Novedades 0.8.1

- **Motor de audio más rápido y aguantador**: en Automático arranca NewPipe y, si en 4 s no contesta (o falla), entra yt-dlp
  y gana el primero. Si NewPipe falla 3 veces seguidas, se usa yt-dlp primero durante una hora.
- **Calidad de audio** como Mochy: Automática (alta con Wi-Fi, ahorro con datos móviles), Alta, Normal (~128 kbps) o Ahorro.
- **yt-dlp nightly** opcional, para los días en que YouTube cambia algo.
- **Diagnóstico de reproducción**: qué motor consiguió cada canción, cuánto tardó y el error exacto; se copia para reportarlo.
- Las URLs se renuevan según su vencimiento real (parámetro `expire`).

## Novedades 0.8

- **Escuchar en el teléfono de cada invitado** (como la Jam de Spotify): botón «Escuchar en mi teléfono»; suena la misma canción
  en el mismo segundo que el anfitrión y se corrige sola. En la app usa el reproductor de Tumbao; en el navegador, el
  reproductor oficial de YouTube.
- **Pachanga por internet**: el anfitrión activa «Por internet» y comparte un código de 6 letras. Los invitados entran
  desde la app (Unirme → código) o desde el navegador (página en `docs/pachanga`, ver su README). Conexión directa
  teléfono a teléfono por WebRTC (PeerJS); no necesita servidor propio.

## Novedades 0.7.5

- **¿Dónde suena?** (en la Pachanga y en el reproductor, como Spotify): Automático, Sólo este teléfono, una bocina o
  audífonos conectados (se detectan solos al conectarlos), o **bocina + teléfono a la vez**, con un ajuste para quitar el eco
  del retraso del Bluetooth. Si la bocina se desconecta, sigue sonando en el teléfono.

## Novedades 0.7.4

- **Video como Mochy**: el audio siempre es la canción original; el videoclip oficial se muestra encima y se acomoda
  a la canción con un mapa canción→video (subtítulos del video contra la letra, o comparando las huellas de audio de
  los primeros 90 s). Ya no se cambia la versión de la canción al activar el video.
- Sólo se usan **videoclips oficiales** del mismo artista y título; si no hay, se queda la portada (nada de teasers de 30 s).

## Novedades 0.7

- **Pachanga estilo Jam de Spotify**:
  - Los invitados pueden pausar, seguir, saltar y regresar (el anfitrión decide).
  - Reordenar y quitar canciones de la cola (lo tuyo siempre lo puedes quitar).
  - Control del volumen compartido (apagado por defecto).
  - **Recomendaciones del grupo**: mezcla lo que le gusta a cada quien y dice "Les gusta a Ana y Luis".
  - **Invitación automática en el mismo Wi-Fi** (mDNS): la app avisa "Osbin armó una Pachanga · Unirme" sin escanear.
  - Hasta 32 personas. Todo funciona igual desde el navegador.
- **Modo video**: botón Canción | Video en el reproductor; el videoclip va sincronizado con el audio y hay pantalla completa de lado. Si la canción es "sólo audio", busca su videoclip y cambia a esa versión (como YouTube Music).
- **Letras**:
  - Botón "Traducir al español" directo en la letra, con idioma a elegir (9 idiomas).
  - **Pronunciación** para coreano, japonés, ruso…
  - **Karaoke** palabra por palabra (tiempos reales si la letra los trae).
- **Fundido entre canciones** (0–12 s).
- **Widget** de pantalla de inicio con portada y controles.
- **Android Auto**: Para ti, Me gusta, Descargas, Recientes, Lo más escuchado, Playlists y búsqueda por voz.
- **No recomendar esta canción** (deja de salir en radio, autoplay y Para ti).

## Novedades 0.6

Ideas tomadas de Metrolist, SimpMusic, Kreate/RiMusic, OuterTune, Spotify y Apple Music (código propio, nada copiado):

- **Artistas y álbumes**: página de artista (foto, seguir, radio, canciones populares, videos, playlists, similares) y página de álbum/playlist de YouTube Music con "Guardar en tu biblioteca".
- **Búsqueda con filtros**: Todo · Canciones · Videos · Álbumes · Artistas · Playlists, con "Mejor resultado".
- **"Ir al artista" y "Compartir"** en el menú de cada canción; tocar el artista en el reproductor abre su página.
- **Artistas que sigues** en la Biblioteca.
- **Caché de audio** (256 MB a 4 GB): lo ya escuchado suena sin gastar datos. Vaciar caché en Ajustes.
- **La cola se guarda**: al abrir la app sigue donde te quedaste.
- **Temporizador para dormir** (con desvanecido o al terminar la canción).
- **Velocidad y tono** (Nightcore / Slowed), **saltar silencios**.
- **Ecualizador** con presets (Reggaetón, Bajos, Voces…), refuerzo de graves y **nivelar volumen**.
- **SponsorBlock**: salta intros habladas y finales sin música de los videos.
- **Aleatorio inteligente**: no repite artista seguido.
- **Letras**: respaldo con la letra de YouTube Music, **traducción al español** opcional y **compartir letra como imagen** (estilo Spotify).
- **Tu Recap** (como Wrapped/Replay pero cuando quieras): minutos, top artistas y canciones, hora favorita, racha y tipo de oyente; se comparte como imagen.
- **Respaldo y restauración** de Me gusta, playlists, historial, artistas y Recap en un archivo JSON.

## Novedades 0.5
- **Descargar playlist** (como Spotify): con el botón ⬇ de la playlist se bajan todas sus canciones, y también las que agregues después. Si lo apagas, Tumbao pregunta si quitar las descargas. Bajan de dos en dos.
- **Tumbi**, la mascota: un mochi con dos corcheas como orejas, que también es el nuevo logo e ícono.
  - Pasea sobre la barra de abajo y baila cuando suena música.
  - A veces recomienda una canción: tócala y suena.
  - Si lo mantienes presionado se duerme.
  - Se apaga en Ajustes → Tumbi (`ui/Mascot.kt`).
- **Recomendaciones** (`data/Recommender.kt`):
  - **Para ti:** mezcla de la radio de tus canciones más escuchadas y recientes, sin repetir lo que acabas de oír.
  - **Porque escuchas X:** según tus 2 artistas más escuchados.
  - **Tendencias en Guatemala**, **Lo más popular** y **Artistas del momento:** salen de YouTube Music Charts (GT).
- **Pachanga** (como el Jam de Spotify, `pachanga/`):
  - El teléfono del anfitrión levanta un servidor web en la red Wi-Fi (NanoHTTPD) y muestra un QR con un código de 4 números.
  - Los invitados entran desde el **navegador**, sin instalar nada (`assets/pachanga/index.html`), o desde **Tumbao** escaneando el QR. Ponen su nombre y foto, o la de su perfil.
  - Pueden buscar y agregar canciones (máximo 5 pendientes por persona, en orden de llegada) y reaccionar con emojis.
  - Se ve quién está en la Pachanga y quién puso cada canción.
  - El anfitrión puede dejar que los invitados salten canciones o sacar a alguien.
  - Todos deben estar en la misma Wi-Fi, o en la zona Wi-Fi (hotspot) del anfitrión.

## Novedades 0.4
- **Perfiles** ("¿Quién escucha?"): cada perfil tiene foto (de la galería), nombre, sus propios Me gusta, playlists, historial y estadísticas (reproducciones, horas, artistas y canciones top). El perfil principal conserva lo de versiones anteriores. Las descargas son del teléfono y las comparten todos.
- **Playlists propias**:
  - crear, renombrar, eliminar y ordenar (subir/bajar);
  - quitar canciones, o agregarlas desde cualquier canción («⋯ → Agregar a una playlist») o con el buscador dentro de la playlist;
  - portada propia elegida de la galería, o mosaico automático de 4 carátulas;
  - «Descargar todas».
- **Importar playlists** (`data/Importer.kt`):
  - desde enlaces públicos de Spotify (página embed, hasta 100 canciones), Apple Music (página pública), Deezer (API pública) y YouTube / YouTube Music (NewPipe);
  - desde CSV (por ejemplo de exportify.net);
  - cada canción se busca en YouTube Music y se elige la mejor coincidencia por título, artista y duración; las que no coinciden se muestran aparte;
  - también funciona con «Compartir → Tumbao» desde la app de Spotify, Apple Music o Deezer.
- **Apariencia**:
  - tema Sistema/Claro/Oscuro, negro puro (AMOLED) y Material You (color del fondo de pantalla, Android 12+);
  - 9 colores de acento;
  - fondo del reproductor (color de la portada, difuminado o liso);
  - redondez de carátulas y tamaño de la letra;
  - pestaña inicial y secciones visibles del Inicio.
- **Arreglo:** en modo oscuro algunos textos salían negros. Ahora todo el texto hereda el color del tema (`LocalContentColor`).

Nota de licencia: Mochy Music es GPL-3. Tumbao no copia su código; las funciones están escritas desde cero con las mismas fuentes de datos públicas.

## Motor de audio (v0.3)
- **Automático** (el que viene puesto): primero prueba NewPipe, que es rápido. Si YouTube lo bloquea, usa **yt-dlp** (`youtubedl-android`, trae Python y QuickJS adentro) con las cookies de tu sesión.
- **Sesión de YouTube**: se inicia en Ajustes → Cuenta de YouTube con un WebView. Las cookies se exportan a `cookies.txt` para yt-dlp y se renuevan cada 20 minutos. Ese módulo y el motor de yt-dlp están adaptados de MultiDownloader (`data/Sesion.kt`, `data/YtDlp.kt`, `ui/LoginActivity.kt`).
- yt-dlp se actualiza solo una vez al día, y también desde Ajustes.
- Mientras suena una canción, la app deja lista la URL de la siguiente para que yt-dlp no haga esperar.
- Se compila un APK por procesador: `arm64-v8a` para la mayoría de teléfonos y `armeabi-v7a` para los viejos.

## Antes: ¿por qué NewPipe y no yt-dlp?
yt-dlp está escrito en Python, así que en Android habría que meter un intérprete de Python completo (con `youtubedl-android`). Eso suma unos 30 MB y hace más lento el arranque. NewPipeExtractor resuelve lo mismo en Java y es lo que usan NewPipe y otras apps parecidas. Si un día NewPipe se rompe, se puede agregar yt-dlp como respaldo dentro de `StreamResolver`.

## Aviso
Proyecto personal y educativo. Bajar contenido de YouTube va contra sus términos de servicio. Úsalo bajo tu responsabilidad.


## Compilar y publicar

- Cada `push` a `main` compila los APK en GitHub Actions (pestaña *Actions* → último run → *Artifacts*).
- Al subir una **versión nueva** (cambia `versionName` en `app/build.gradle.kts` y agrega su sección `## X.Y.Z` en
  `CHANGELOG.md`, que sale como notas de la Release y en el aviso dentro de la app) se publica sola una *Release*
  `vX.Y.Z` con los APK. También se puede con una etiqueta `git tag v0.8.0 && git push origin v0.8.0`.
- **Firma:** para que los APK de GitHub se instalen encima de los que ya tienes, agrega el secreto
  `TUMBAO_KEYSTORE_B64` (Settings → Secrets and variables → Actions) con tu llave en base64
  (`base64 -w0 ~/.android/debug.keystore`). Sin ese secreto se firma con otra llave y hay que desinstalar antes.
