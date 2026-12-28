# Firma

Los APK publicados se firman con una clave que **no está en el repositorio ni debe estarlo nunca**. Android solo instala
una actualización si lleva la misma firma, así que perderla obligaría a desinstalar la aplicación.

La versión 0.1.0 se firmó con una clave de desarrollo que quedó en el historial y ya no vale. `lineage` es la prueba,
firmada por las dos claves, de que la nueva sustituye a la antigua: permite actualizar la 0.1.0 sin desinstalarla, e
impide volver a la clave antigua. No contiene ningún secreto. Necesita Android 9, de ahí el `minSdk`.

`scripts/package.sh` compila y firma el APK.
