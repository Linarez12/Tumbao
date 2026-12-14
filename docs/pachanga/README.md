# Página de la Pachanga (por internet)

Esta carpeta es la página que usan los invitados **sin la app** cuando la Pachanga es por internet.

1. En GitHub: *Settings → Pages → Branch: main, carpeta `/docs`* → Guardar.
2. La página queda en `https://TU-USUARIO.github.io/Tumbao/pachanga/`.
3. En Tumbao: Pachanga → activar **Por internet** → «Configurar página web» → pega esa dirección.

Los invitados abren `…/pachanga/?p=CÓDIGO` (o el QR que muestra la app). Se conectan directo al teléfono del
anfitrión con WebRTC; el servidor público de PeerJS sólo sirve para que se encuentren.
Si actualizas `app/src/main/assets/pachanga/index.html`, copia también aquí el archivo.
