# Android Device Manager

App para administrar equipos Android por ADB desde un teléfono Android, por Wi-Fi o por cable USB (OTG). Sin suscripciones, sin límites, sin anuncios, sin root y sin cuentas.

## Instalar en el teléfono

1. Copia `AndroidDeviceManager-1.0.0.apk` al teléfono y ábrelo.
2. Acepta «Instalar apps desconocidas» para la app desde la que lo abres.
3. En Samsung, si no deja: Ajustes > Seguridad y privacidad > Bloqueador automático, desactívalo mientras instalas.

Necesita Android 10 o posterior en el teléfono. Los equipos controlados pueden ser más antiguos.

## Conectar un equipo

| Equipo | Cómo |
|---|---|
| Android TV, Onn, Fire TV, TV Box | Activa la depuración ADB en sus opciones de desarrollador. En la app: Añadir, IP y puerto 5555. Acepta el aviso en la pantalla del televisor. |
| Android 11 o posterior | Depuración inalámbrica > Vincular con código. En la app: Emparejar con código. La IP y el puerto suelen aparecer solos. |
| Por cable | Une los dos con un cable de datos u OTG y acepta los avisos en ambas pantallas. |

Marca «Permitir siempre» en el aviso del televisor. Si sale dos veces, acepta las dos. Tras corregir un reloj muy atrasado, Android puede volver a pedirlo una vez.

Los pasos por tipo de equipo están dentro de la app, en «Cómo activar la depuración ADB».

## Qué hace

- **Fecha y hora**: compara el reloj del equipo con la hora real, corrige zona, hora automática y servidor NTP, pone la hora al momento, y comprueba si se conserva tras apagar. Nunca reinicia ni usa root.
- **Instalar apps**: uno o varios APK, APKS, XAPK (con OBB) o APKM, a uno o varios equipos; también las apps que ya tienes en el teléfono.
- **Descargar app**: por código de Downloader (aftv.news) o enlace directo.
- **Aplicaciones**: abrir, detener, borrar datos, desactivar, desinstalar, recuperar las de sistema, permisos, guardar el APK, copiar a otro equipo.
- **Archivos**: explorador del teléfono y del equipo; copiar, mover, renombrar, borrar y crear carpetas. Cada copia se verifica (MD5, o tamaño si el equipo no trae `md5sum`).
- **Control remoto** y **Ver pantalla**: imagen en vivo, toques, teclado y mando.
- **Herramientas**: energía, captura, grabación, densidad, resolución, caché, animaciones, DNS privado, pasar de USB a Wi-Fi, registro del sistema.
- **Información** y **Terminal**.
- **Compartir por la red**: envía y recibe con LocalSend, o con cualquier navegador mediante QR y PIN.

Todo lo que llega al teléfono queda en `Descargas/Android Device Manager`.

## Compilar

Requiere JDK 21 y Android SDK 36 (`sdk.dir` en `local.properties`).

```
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

La clave de firma no está en el repositorio. Para firmar con la tuya, crea `firma/adm.p12` y `firma/firma.properties` con `clave=` y `alias=`; git ignora esa carpeta. Sin ellos se compila con la clave de depuración. Guarda la clave: solo con ella una versión nueva se instala encima de la anterior.

Más detalle: [ARCHITECTURE.md](ARCHITECTURE.md), [REPOSITORY_AUDIT.md](REPOSITORY_AUDIT.md), [DEPENDENCIES_AND_LICENSES.md](DEPENDENCIES_AND_LICENSES.md), [PRUEBAS.md](PRUEBAS.md).
