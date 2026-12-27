# Novedades de Tumbao

<!-- Cada versión empieza con "## X.Y.Z". GitHub usa esta sección como notas de la Release y la app las muestra al avisar. -->

## 0.9.7

- **Arreglado: la app se cerraba al elegir una TV para transmitir.** Google Cast exige hablarle al Chromecast desde el hilo principal de la app y Tumbao lo hacía desde uno de fondo. Ahora todo lo de Cast va por el hilo correcto, y si algo falla al transmitir sale un aviso y sigue sonando en el teléfono (ya no se cierra).
- **Registro de errores:** si la app llega a cerrarse, el error queda guardado en Ajustes → Diagnóstico, con un botón para compartirlo.

## 0.9.6

- **Transmitir a la TV como en Spotify (nuevo):** toca **Transmitir** en el reproductor y Tumbao busca solo las TVs de tu Wi-Fi. Toca la tuya y la música pasa a la TV.
  - **Chromecast, Google TV, Android TV y TVs con Chromecast integrado** (Google Cast): la TV muestra la portada, el título y el artista.
  - **Smart TVs con DLNA** (Samsung, LG, Sony, Hisense…): igual que las apps de películas que mandan videos a la TV.
  - El teléfono sigue mandando: pausa, siguiente, anterior y adelantar se pasan a la TV al instante.
  - El teléfono se calla sólo cuando la TV ya está sonando; si una canción no se puede mandar o la TV se desconecta, sigue sonando en el teléfono.
- La opción de abrir Tumbao en el **navegador de la TV** sigue ahí, para ver la **letra sincronizada** en la pantalla grande.

## 0.9.5

- **Ver en la TV (nuevo):** en el reproductor toca **TV** y escribe la dirección que aparece en el navegador de tu TV (Samsung, LG, Android TV, Fire TV o una compu, en el mismo Wi-Fi). En la pantalla grande sale la portada, el título, la barra de tiempo, lo que sigue y la **letra sincronizada** con karaoke palabra por palabra, traducción y pronunciación.
  - **¿Dónde suena?** En el teléfono (la TV sólo muestra), en la TV o en los dos. El teléfono sólo se calla cuando la TV ya está sonando; si una canción no se puede poner en la TV, sigue sonando en el teléfono.
  - **Control de la TV:** OK pausa, ◀ ▶ cambian de canción (se puede apagar).
  - Se adapta a TVs Full HD, 720p y a pantallas en vertical.

## 0.9.4

- **Canciones que se quedaban cargando, arreglado de raíz:** al cambiar rápido de canción, cada búsqueda cancelada contaba como "NewPipe falló" y, tras 3, la app mandaba todo a yt-dlp (lento en el celular) durante una hora. Ya no cuenta las cancelaciones, y aunque NewPipe falle de verdad, NewPipe y yt-dlp buscan a la vez y gana el primero.
- **Arranque instantáneo de lo ya escuchado:** los enlaces de audio se guardan unas horas, también al cerrar la app.
- **Se preparan las 2 siguientes de la cola**, no sólo la próxima.
- **Mientras carga se ve qué está pasando** ("Buscando en YouTube…", "Probando yt-dlp…" y los segundos) y, si tarda, un botón **Reintentar**.
- NewPipe actualizado a v0.27.2.

## 0.9.3

- **Cambiar rápido de canción ya no se traba:** antes, si tocabas varias canciones seguidas, una podía quedarse cargando para siempre. Ahora cada canción hace una sola búsqueda, las búsquedas abandonadas se cancelan y, si YouTube no contesta, se reintenta sola en vez de quedarse esperando.
- **No pausar por otras apps (nuevo, activado):** la música sigue sonando aunque abras TikTok, Instagram o un video. Las llamadas sí la pausan y al colgar sigue sola. Se puede apagar en Ajustes → Reproducción.

## 0.9.2

- **Video sin pantalla negra:** al poner "Video", el reproductor grande ya muestra el videoclip de una vez, sin tener que minimizar y volver a abrir.
- **Ecualizador arreglado:** las barras ya no se montan encima de los presets; ahora son barras verticales propias, con la línea del 0 dB y pasos de medio decibel.

## 0.9.1

- **Actualizaciones dentro de la app**: al abrir Tumbao revisa GitHub y, si hay versión nueva, te avisa con las novedades.
  - **Descargar e instalar** ahí mismo (con barra de progreso) o **descargar desde GitHub** con el enlace directo del APK.
  - Opción de **omitir esa versión** o que te recuerde después.
  - En Ajustes → Actualizaciones: buscar a mano, apagar el aviso automático y ver todas las versiones.

## 0.9.0

- **Color de la canción**: el acento de toda la app cambia con la portada que suena.
- **Fondo de video** en el reproductor y **brillo** en la línea de la letra.
- **Deslizar el mini reproductor** para cambiar de canción y **búsquedas recientes**.
- **Sin internet**: aviso con botón para escuchar tus descargas.
- Reanudar al conectar audífonos o bocina, pausar con volumen en 0 y pasar a la siguiente si una canción no carga.
- "Ok Google, pon … en Tumbao".

## 0.8.1

- Motor de audio más rápido: NewPipe y yt-dlp compiten y gana el primero; calidad automática; yt-dlp nightly; diagnóstico.

## 0.8.0

- Pachanga: escuchar en el teléfono de cada invitado y Pachanga por internet con código.

## 0.7.5

- **¿Dónde suena?** (en la Pachanga y en el reproductor, como Spotify): Automático, Sólo este teléfono, una bocina o
  audífonos conectados (se detectan solos al conectarlos), o **bocina + teléfono a la vez**, con un ajuste para quitar el eco
  del retraso del Bluetooth. Si la bocina se desconecta, sigue sonando en el teléfono.

## 0.7.4

- **Video como Mochy**: el audio siempre es la canción original; el videoclip oficial se muestra encima y se acomoda
  a la canción con un mapa canción→video (subtítulos del video contra la letra, o comparando las huellas de audio de
  los primeros 90 s). Ya no se cambia la versión de la canción al activar el video.
- Sólo se usan **videoclips oficiales** del mismo artista y título; si no hay, se queda la portada (nada de teasers de 30 s).

## 0.7.0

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

## 0.6.0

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

## 0.5.0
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

## 0.4.0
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
