# ADB Manager Pro

**Administra tus televisores, TV box, teléfonos y tabletas Android desde tu teléfono, por Wi-Fi o por USB. Con todas las funciones y sin suscripción.**

<p align="center">
  <img src="docs/capturas/inicio.png" width="230" alt="Lista de dispositivos">
  <img src="docs/capturas/equipo.png" width="230" alt="Funciones de un equipo">
  <img src="docs/capturas/hora-despues.png" width="230" alt="Fecha y hora corregidas">
</p>

## Por qué existe

Las apps para administrar equipos Android por ADB suelen limitar el uso o cobrar una suscripción por las funciones que de verdad hacen falta. ADB Manager Pro nace para tener todo eso en una sola app, sin pagar cada mes: administrar los dispositivos de tu red de forma rápida y segura, corregir sus problemas, ponerlos en hora, instalar apps y copiar archivos, por Wi-Fi o por cable.

## Beneficios

- **Todo incluido.** Sin suscripciones, sin funciones bloqueadas, sin límites de uso, sin anuncios y sin cuentas.
- **Sin computadora y sin root.** Basta tu teléfono con Android 10 o posterior.
- **Pensada para la TV.** Android TV, Google TV, Onn, Fire TV y TV box, además de teléfonos y tabletas.
- **Privada.** Tus datos no salen de tu teléfono ni de tu red.
- **Clara y prudente.** Cada pantalla dice sobre qué equipo actúas, y pide confirmación antes de borrar, desinstalar o reiniciar.

## Secciones

### Fecha y hora

<p align="center">
  <img src="docs/capturas/hora-antes.png" width="230" alt="Reloj con seis años de atraso">
  <img src="docs/capturas/hora-despues.png" width="230" alt="Reloj corregido">
</p>

Un reloj atrasado hace fallar apps, tiendas y conexiones seguras. Esta sección compara el reloj del equipo con la hora real, corrige la zona, la hora automática y el servidor, y puede ponerlo en hora al momento desde tu teléfono. También ayuda a comprobar si la hora se conserva al apagarlo. Nunca reinicia el equipo.

### Instalar apps y Aplicaciones

<p align="center">
  <img src="docs/capturas/instalar.png" width="230" alt="Instalar apps">
  <img src="docs/capturas/aplicaciones.png" width="230" alt="Administrar aplicaciones">
</p>

Instala APK, APKS, XAPK y APKM en uno o varios equipos, sin límite de cantidad. Elige archivos del teléfono, usa los que ya tienes en Descargas, envía una app que tengas instalada o descárgala con un enlace o un código de Downloader.

En **Aplicaciones** puedes abrir, detener, desactivar, borrar datos, desinstalar, cambiar permisos y guardar el APK. Las apps del sistema que quites se pueden recuperar.

### Archivos y Compartir por la red

<p align="center">
  <img src="docs/capturas/archivos.png" width="230" alt="Explorador de archivos">
  <img src="docs/capturas/compartir.png" width="230" alt="Compartir con QR y PIN">
</p>

Copia archivos y carpetas entre tu teléfono y el equipo por Wi-Fi, en los dos sentidos. Cada copia se verifica. También puedes mover, renombrar, borrar y crear carpetas.

**Compartir por la red** envía y recibe con LocalSend, o con cualquier navegador mediante un código QR y un PIN.

### Control remoto y Ver pantalla

<p align="center">
  <img src="docs/capturas/control-remoto.png" width="230" alt="Control remoto">
  <img src="docs/capturas/ver-pantalla.png" width="230" alt="Pantalla en vivo">
</p>

Usa el teléfono como mando y como teclado, o mira la pantalla del equipo en vivo y tócala desde tu mano. Útil si se perdió el mando.

### Herramientas, Información y Terminal

<p align="center">
  <img src="docs/capturas/herramientas.png" width="230" alt="Herramientas">
  <img src="docs/capturas/informacion.png" width="230" alt="Información del equipo">
</p>

Suspender, reiniciar, capturar o grabar la pantalla, cambiar tamaño y resolución, liberar caché, ajustar animaciones y DNS privado. **Información** muestra memoria, espacio, sistema y red. **Terminal** ejecuta órdenes ADB y trae las más útiles preparadas.

Todo lo que llega al teléfono queda en `Descargas/ADB Manager Pro`.

## Instalar en el teléfono

1. Descarga el APK desde [Releases](https://github.com/Alexeiare21/ADB-Manager-Pro/releases) en tu teléfono y ábrelo.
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

## Compilar

Requiere JDK 21 y Android SDK 36 (`sdk.dir` en `local.properties`).

```
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

La clave de firma no está en el repositorio. Para firmar con la tuya, crea `firma/adm.p12` y `firma/firma.properties` con `clave=` y `alias=`; git ignora esa carpeta. Sin ellos se compila con la clave de depuración. Guarda la clave: solo con ella una versión nueva se instala encima de la anterior.

Más detalle: [ARCHITECTURE.md](ARCHITECTURE.md), [REPOSITORY_AUDIT.md](REPOSITORY_AUDIT.md), [DEPENDENCIES_AND_LICENSES.md](DEPENDENCIES_AND_LICENSES.md), [PRUEBAS.md](PRUEBAS.md).

## Seguridad

- Cada equipo debe autorizar tu teléfono en su propia pantalla. Administra solo equipos tuyos o con permiso.
- La depuración inalámbrica con código va cifrada. El puerto 5555 clásico no: así funciona ADB. Úsalo solo en tu red de confianza.
- Android o el fabricante pueden rechazar una app o bloquear una función. ADB Manager Pro no salta esas protecciones.

## Créditos e inspiración

ADB Manager Pro nació de usar otras apps y toparnos con sus límites: funciones reservadas a una suscripción o repartidas entre varias herramientas. Quisimos una sola aplicación, sin ataduras ni suscripciones. Pero la idea no salió de la nada, y queremos reconocer a quienes abrieron el camino.

**Apps que nos inspiraron**

- **ADB Ox** y **Pocket ADB**: administrar equipos Android desde el teléfono. Fueron el punto de partida.
- [**ADB AppControl** y **ADB TV**](https://adbappcontrol.com/en/tv), de Cyber.Cat: administrar apps sin root, también en televisores.
- [**Downloader**](https://www.aftvnews.com/downloader), de Elias Saba (AFTVnews): instalar en la TV con un código corto.
- [**LocalSend**](https://github.com/localsend/localsend), de Tien Do Nam y colaboradores: compartir archivos por la red local. Hablamos su [protocolo público](https://github.com/localsend/protocol).

**Proyectos que forman parte de la app**

- [**Kadb**](https://github.com/flyfishxu/Kadb), de flyfishxu: el motor ADB. Apache-2.0.
- [**scrcpy**](https://github.com/Genymobile/scrcpy), de Romain Vimont y Genymobile: la pantalla en vivo y el control. Usamos su servidor oficial sin cambios. Apache-2.0.
- [**ZXing**](https://github.com/zxing/zxing), de sus autores: los códigos QR. Apache-2.0.
- AndroidX, Jetpack Compose, Kotlin, Okio, BoringSSL y Bouncy Castle. Detalle en [Dependencias y licencias](https://github.com/Alexeiare21/ADB-Manager-Pro/blob/main/DEPENDENCIES_AND_LICENSES.md).

**Proyectos abiertos que consultamos como referencia**, sin incorporar su código

[LADB](https://github.com/tytydraco/LADB) (tytydraco), [ADB Explorer](https://github.com/Alex4SSB/ADB-Explorer) (Alex4SSB), [ADB Controller](https://github.com/imkamaran/AdbController) (imkamaran), [FastADB](https://github.com/byemaxx/FastADB) (byemaxx), [ADBKit](https://github.com/Drenzzz/ADBKit) (Drenzzz), [ReviveLink](https://github.com/bayazidzaman/ReviveLink) (bayazidzaman) y [Shizuku](https://github.com/RikkaApps/Shizuku) (RikkaApps). La lista completa está en la [auditoría de repositorios](https://github.com/Alexeiare21/ADB-Manager-Pro/blob/main/REPOSITORY_AUDIT.md).

ADB Manager Pro es un proyecto independiente: ninguno de estos autores lo respalda ni está afiliado a él. Los nombres y marcas pertenecen a sus dueños. Si eres autor de alguna de estas apps y quieres corregir o completar tu mención, abre un [issue](https://github.com/Alexeiare21/ADB-Manager-Pro/issues).

## Estado

Versión 1.0.1. Las capturas son reales, tomadas entre dos emuladores. **El cable USB y los equipos físicos aún están sin comprobar**; el detalle está en [PRUEBAS.md](PRUEBAS.md). Si algo falla en tu equipo, abre un *issue* con el modelo y una captura.

---

<p align="center">Desarrollado con ❤️ desde Cuba</p>
