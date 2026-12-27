<p align="center">
  <img src="docs/assets/banner.jpg" alt="Tumbao: tu música, con tumbao" width="100%">
</p>

<p align="center">
  <a href="https://github.com/Linarez12/Tumbao/releases/latest"><img src="https://img.shields.io/github/v/release/Linarez12/Tumbao?style=for-the-badge&color=FF5C8A&label=versi%C3%B3n" alt="Versión"></a>
  <a href="https://github.com/Linarez12/Tumbao/releases"><img src="https://img.shields.io/github/downloads/Linarez12/Tumbao/total?style=for-the-badge&color=FFB38A&label=descargas" alt="Descargas"></a>
  <img src="https://img.shields.io/badge/Android-7%2B-5BE3B0?style=for-the-badge&logo=android&logoColor=white" alt="Android 7+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licencia-GPL--3.0-A98BFF?style=for-the-badge" alt="GPL-3.0"></a>
</p>

<p align="center">
  <b>App de música gratis y de código abierto para Android.</b><br>
  YouTube Music sin publicidad en la app, letras que se cantan solas, videoclips y la Pachanga para poner música entre amigos.
</p>

<p align="center">
  <a href="https://github.com/Linarez12/Tumbao/releases/latest"><b>⬇️ Descargar APK</b></a> ·
  <a href="https://linarez12.github.io/Tumbao/"><b>🌐 Página web</b></a> ·
  <a href="https://linarez12.github.io/Tumbao/pachanga/"><b>🎉 Entrar a una Pachanga</b></a> ·
  <a href="CHANGELOG.md"><b>🆕 Novedades</b></a> ·
  <a href="https://ko-fi.com/linares12"><b>☕ Apoyar</b></a>
</p>

<p align="center">
  <img src="docs/assets/screens/home.jpg" width="19%" alt="Inicio">
  <img src="docs/assets/screens/video.jpg" width="19%" alt="Modo video">
  <img src="docs/assets/screens/letra.jpg" width="19%" alt="Letras">
  <img src="docs/assets/screens/pachanga-qr.jpg" width="19%" alt="Pachanga">
  <img src="docs/assets/screens/biblioteca.jpg" width="19%" alt="Biblioteca">
</p>

## ✨ Qué trae

| | |
|---|---|
| 🎤 **Letras** | Sincronizadas con karaoke y brillo, traducción con un toque y pronunciación línea por línea. Compártelas como imagen. |
| 🎬 **Canción o video** | El videoclip oficial sincronizado con la canción original (el audio no cambia). Al minimizar sigue en pequeño. |
| 🎉 **Pachanga** | Como la Jam de Spotify: tus amigos escanean un QR y agregan canciones, desde la app o el navegador. Funciona en el mismo Wi-Fi o por internet con un código de 6 letras, y puede sonar en el teléfono de cada uno. |
| 📺 **Transmitir a la TV** | Como en Spotify: encuentra solo tu Chromecast, Google TV o Smart TV (DLNA) en el Wi-Fi y manda la música. También puedes abrir Tumbao en el navegador de la TV para ver la letra sincronizada. |
| 📥 **Importar playlists** | Desde Spotify, Apple Music, Deezer, YouTube Music o un CSV. |
| 🌈 **Personalización** | Claro, oscuro, negro puro, Material You, color de la canción, fondo de video, perfiles con foto. |
| 🎛️ **Sonido** | Ecualizador con presets, graves, nivelar volumen, velocidad y tono, saltar silencios, transición suave y SponsorBlock. |
| 📊 **Recap** | Tus artistas, canciones y hora favorita cuando quieras. |
| 🚗 **En todos lados** | Descargas sin internet, widget, Android Auto, temporizador para dormir y "Ok Google, pon… en Tumbao". |
| 🔔 **Se actualiza sola** | La app avisa cuando sale una versión nueva y la instala encima sin perder nada. |
| 💗 **Tumbi** | Un mochi con orejas de corchea que pasea por la app y te recomienda canciones (se puede apagar). |

## 📲 Instalar

1. Baja **`Tumbao-X.Y.Z-arm64.apk`** de la [última Release](https://github.com/Linarez12/Tumbao/releases/latest). El `armv7` es sólo para teléfonos viejitos.
2. Ábrelo y, si Android lo pide, permite instalar apps desde tu navegador.
3. Listo. Las siguientes versiones te las avisa la misma app.

## 🛠️ Hecho con

Kotlin · Jetpack Compose (Material 3) · Media3 / ExoPlayer · [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) · [yt-dlp](https://github.com/yt-dlp/yt-dlp) · YouTube Music (InnerTube) · [LRCLib](https://lrclib.net) · NanoHTTPD + PeerJS (Pachanga)

<details>
<summary><b>Compilar y publicar</b></summary>

Necesitas JDK 17 o 21 y el Android SDK 35:

```bash
./gradlew assembleRelease       # APK en app/build/outputs/apk/release/
./gradlew testDebugUnitTest     # pruebas
```

- Cada `push` a `main` compila los APK en GitHub Actions.
- Para publicar una versión: cambia `versionName` en `app/build.gradle.kts` y agrega su sección `## X.Y.Z` en `CHANGELOG.md`. El workflow crea la Release `vX.Y.Z` con los APK, y esas notas también salen en el aviso dentro de la app.
- **Firma:** el secreto `TUMBAO_KEYSTORE_B64` (Settings → Secrets and variables → Actions) guarda la llave en base64 para que cada versión se instale encima de la anterior. La llave nunca se sube al repo.
- La página web vive en `docs/` (GitHub Pages) y la Pachanga web en `docs/pachanga/`.
- Si YouTube cambia algo y deja de sonar, lo primero es subir la versión de NewPipeExtractor en `app/build.gradle.kts`.

</details>

## ☕ Apoya a Tumbao

Tumbao es y seguirá siendo gratis. Si te sirve y quieres darme una mano para seguir mejorándola, invítame un cafecito. ¡Cada uno cuenta! 💗

<p align="center">
  <a href="https://ko-fi.com/linares12"><img src="https://img.shields.io/badge/Inv%C3%ADtame_un_caf%C3%A9-Ko--fi-FF5C8A?style=for-the-badge&logo=ko-fi&logoColor=white" alt="Invítame un café en Ko-fi" height="42"></a>
</p>

## 📜 Licencia y créditos

Tumbao es software libre bajo **[GPL-3.0](LICENSE)**. La sincronía de videos y letras (`app/src/main/java/com/osbin/tumbao/sync/`) está adaptada de [Mochy Music](https://github.com/realidkroo/Mochy-Music) (GPL-3.0), con su crédito en cada archivo. Gracias también a NewPipe, yt-dlp y LRCLib.

Tumbao no está afiliado a YouTube, Google, Spotify ni Apple.

<p align="center"><sub>Hecho con cariño en Guatemala 🇬🇹 por Osbin</sub></p>
