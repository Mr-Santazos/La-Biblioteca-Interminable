# La Biblioteca Interminable

Aplicación Android que reúne en un solo sitio tus juegos digitales de varias tiendas y los físicos.

## Qué hace

- Enlaza tus cuentas y sincroniza una vez al día o cuando se pide.
- Une el mismo juego de varias bibliotecas y resalta los repetidos. Si se equivoca, se pueden unir o separar a mano.
- Permite añadir juegos físicos y de otras tiendas, de uno en uno o pegando una lista.
- Descarga carátula, descripción, género, estudio, fecha, capturas y nota de Metacritic.
- Guarda si lo has jugado o completado, tu valoración de 1 a 5 estrellas y tus notas.
- Tiene buscador, filtros y orden.
- Avisa cuando hay una versión nueva, la descarga y la instala.

## Cómo se conecta

Solo Steam e itch.io tienen una API pública para esto. Las demás conexiones usan los mismos servicios que las webs y
aplicaciones de cada tienda, no son oficiales y pueden dejar de funcionar si la tienda los cambia.

| Tienda | Qué trae | Basado en |
| --- | --- | --- |
| Steam | Juegos y horas | Web API, con la sesión de la web o una clave propia |
| Epic | Juegos | [Legendary](https://github.com/derrod/legendary) |
| GOG | Juegos | [Documentación de la comunidad](https://gogapidocs.readthedocs.io) |
| Ubisoft | Juegos de PC | [Complemento de GOG Galaxy](https://github.com/FriendsOfGalaxy/galaxy-integration-uplay) |
| EA | Juegos comprados en EA | [Maxima](https://github.com/sjp761/maxima) |
| Amazon | Juegos de Amazon y Prime Gaming | [Nile](https://github.com/imLinguin/nile) |
| Battle.net | Juegos de la cuenta | [Playnite](https://github.com/JosefNemec/PlayniteExtensions) |
| Xbox | Juegos abiertos alguna vez y horas | Playnite |
| PlayStation | Compras digitales de PS4 y PS5 y horas | [psn-api](https://github.com/achievements-app/psn-api) |
| Nintendo | Tarjetas virtuales de Switch y Switch 2 | [Complemento de Playnite](https://github.com/XenorPLxx/playnite-library-nintendo) |
| Humble | Juegos con descarga directa, no claves | Playnite |
| itch.io | Juegos comprados | API oficial, con una clave propia |

La información de los juegos sale de la tienda de Steam y, si no están ahí, de Wikipedia.

Todo se guarda en el móvil. Las sesiones van cifradas con el almacén de claves de Android y no entran en las copias de
seguridad. No hay servidor propio.

## Desarrollo

Hace falta JDK 21 y el SDK de Android 37.1.

```sh
./gradlew assembleDebug          # APK en app/build/outputs/apk/debug
./gradlew testDebugUnitTest      # pruebas
./gradlew recordRoborazziDebug   # pruebas y capturas en app/build/outputs/roborazzi
```

### Publicar una versión

1. Cambiar `versionName` en `app/build.gradle.kts`.
2. Firmar el APK con `scripts/package.sh` (ver [signing/README.md](signing/README.md)).
3. Crear en GitHub una versión con la etiqueta `v` y el número, por ejemplo `v0.3.0`, y adjuntar el APK. La primera línea
   de la descripción es la que se ve en el aviso de la aplicación.

El código está en `app/src/main/java/com/mrsantazos/biblioteca`: `data` (base de datos y unión de juegos), `stores` (una
clase por tienda), `info` (carátulas y fichas), `sync` (trabajo en segundo plano), `update` (actualizaciones) y `ui`
(pantallas).
