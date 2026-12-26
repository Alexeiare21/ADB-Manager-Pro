# Pruebas

La 1.0.1 cambia el nombre de la app y corrige un fallo: con dos equipos del mismo número de serie, tocar uno podía abrir el otro. Se reprodujo y se comprobó el arreglo en los emuladores, junto con Fecha y hora y el traslado de la carpeta de descargas. El resto de la tabla se probó en la 1.0.0.

Hechas el 26 de diciembre de 2026 con dos emuladores: un teléfono con Android 13 (donde corre la app) y un Android TV con Android 12 de tipo producción (`user`, sin root, con autorización obligatoria). La conexión ADB entre ambos es real, por red. No se usó ningún equipo físico.

## Probado y correcto

| Función | Resultado |
|---|---|
| Conexión por IP | La TV muestra el aviso de autorización, la app espera y conecta al aceptar. Con una llave ya guardada entra sin preguntar |
| Emparejamiento con código | Aceptado por el servidor de emparejamiento de Android 13. El SPAKE2 propio coincide además 200 de 200 veces con otra implementación |
| Conexión cifrada (TLS) | Conecta tras emparejar y ejecuta órdenes |
| Fecha y hora | TV con 6 años de atraso y zona de Tokio: zona y ajustes corregidos; «Poner la hora ahora» la dejó a 0 s de diferencia, sin root ni reinicio |
| Copia de archivos | 3 MB de ida y vuelta idénticos; carpeta de 5 MB idéntica; nombres con ñ y espacios |
| Apps | 98 leídas con nombre e icono; instalar, desactivar, activar, borrar datos y desinstalar |
| Instalación | APK desde Descargas, APKS dividido (dos partes) y APK desde un enlace |
| Control remoto y pantalla en vivo | Vídeo recibido, toque sobre la imagen y botones |
| Captura y grabación | Captura recibida; grabación de 15 s guardada como MP4 |
| LocalSend, recibir | Archivo idéntico; pide permiso, rechaza un código falso y neutraliza una ruta maliciosa |
| Página web con PIN | Rechaza el PIN malo, acepta el bueno, recibe un archivo idéntico |
| Diseño | Teléfono, pantalla ancha y tema oscuro |

21 pruebas unitarias y 7 instrumentadas, sin fallos. Las instrumentadas se ejecutaron con la compilación de depuración, antes de los últimos cambios de interfaz; las comprobaciones por pantalla, con la versión optimizada.

## Sin probar

- **USB OTG**: el emulador no tiene USB. Está programado, no comprobado.
- Equipos reales: Galaxy S23+, Onn TV, Fire TV y TV box.
- Códigos de Downloader (aftv.news) y la hora por Internet (NTP): la red de pruebas los bloquea.
- Que la hora se conserve tras desenchufar el equipo. La app trae su propia comprobación.
- Emparejar con QR, buscar equipos en una red Wi-Fi real, enviar por LocalSend, y la zona Wi-Fi del teléfono.
- Reiniciar, apagar, recuperación, bootloader, cambiar densidad o resolución y DNS privado.

## Repetir las pruebas

```
./gradlew :app:testReleaseUnitTest
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb shell am instrument -w -e equipo IP:5555 com.androiddevicemanager.app.test/androidx.test.runner.AndroidJUnitRunner
```

La prueba `hora` descuadra el reloj del equipo a propósito y luego lo corrige: úsala solo en un equipo de pruebas.
