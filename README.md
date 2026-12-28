# La Biblioteca Interminable

Aplicación Android que reúne en un solo sitio tus juegos de Steam, Epic y GOG, los de otras tiendas y los físicos.

## Qué hace

- Enlaza Steam, Epic y GOG iniciando sesión en su web, y sincroniza una vez al día o cuando se pide.
- Une el mismo juego de varias bibliotecas y resalta los repetidos. Si se equivoca, se pueden unir o separar a mano.
- Permite añadir juegos físicos y de otras tiendas, de uno en uno o pegando una lista.
- Guarda si lo has jugado o completado, tu valoración de 1 a 5 estrellas y tus notas.
- Muestra la nota de Metacritic, el tiempo de juego de Steam, y tiene buscador, filtros y orden.

## Cómo se conecta

| Servicio | Vía | Limitación |
| --- | --- | --- |
| Steam | Web API oficial, con la sesión de la web o con una clave propia | Con la sesión hay que renovar cada día; con la clave, no |
| Epic | API del lanzador, la misma que usan Legendary y Heroic | No es oficial: puede dejar de funcionar |
| GOG | API de GOG Galaxy, documentada por la comunidad | No es oficial: puede dejar de funcionar |
| Metacritic | Fichas de la tienda de Steam | Los juegos que no están en Steam no reciben nota; se puede escribir a mano |

Todo se guarda en el móvil. Las sesiones van cifradas con el almacén de claves de Android y no entran en las copias de
seguridad. No hay servidor propio.

## Desarrollo

Hace falta JDK 21 y el SDK de Android 37.1.

```sh
./gradlew assembleDebug          # APK en app/build/outputs/apk/debug
./gradlew testDebugUnitTest      # pruebas
./gradlew recordRoborazziDebug   # pruebas y capturas en app/build/outputs/roborazzi
```

`app/debug.keystore` es una clave de desarrollo compartida, para que cada APK se instale encima del anterior. Para
publicar en Google Play hay que usar otra que no esté en el repositorio.

El código está en `app/src/main/java/com/mrsantazos/biblioteca`: `data` (base de datos y unión de juegos), `stores` (una
clase por tienda), `sync` (trabajo en segundo plano) y `ui` (pantallas).
