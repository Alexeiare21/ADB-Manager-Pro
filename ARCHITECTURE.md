# Arquitectura

Kotlin, Jetpack Compose y Material 3. Un módulo (`:app`), dividido en paquetes:

| Paquete | Contenido |
|---|---|
| `adb/` | `Link` (toda orden ADB pasa por aquí), `Hub` (equipos, conexiones, USB, búsqueda), `Nearby` (mDNS), `Files`, `Apps`, `TimeFix`, `Mirror` |
| `net/` | `Fetch` (descargas), `Http` (servidor local), `Share` (LocalSend y página web) |
| `ui/` | Pantallas; `Kit.kt` reúne tema y piezas comunes, `Root.kt` navegación y diálogos |
| raíz | `App`, `Store` (ajustes), `Tasks` (cola de operaciones y servicio en primer plano) |
| `com.flyfish233.crypto.spake2` | SPAKE2 propio para el emparejamiento; ver DEPENDENCIES_AND_LICENSES.md |

`helper/` contiene el lector de nombres e iconos de apps: un `.jar` mínimo que se ejecuta en el equipo con `app_process`, sin instalar nada. Se compila con `helper/compilar.sh`.

## Decisiones

- **Motor: Kadb.** Habla ADB por TCP, TLS con emparejamiento y USB Host sin binario `adb`, sin root.
- **Un módulo, sin Hilt ni Room.** La especificación proponía módulos y ambas bibliotecas. Con una lista de equipos y pocos ajustes, `SharedPreferences` basta; los paquetes ya marcan los límites si algún día hay que separar.
- **Navegación por equipo.** Primero se elige el equipo y luego la función, así siempre está claro sobre cuál se actúa. Su nombre aparece en cada pantalla y en cada confirmación.
- **Operaciones largas en `Tasks`.** Van en fila por equipo, con progreso, cancelar y reintentar, y un servicio visible para que Android no las corte.
- **Pantalla y mando: scrcpy-server.** El binario oficial sin cambios. Si no arranca, el mando usa `input keyevent`.
- **Terminal por órdenes.** Cada orden usa su propio shell; se conserva la carpeta actual, no las variables. Los programas interactivos a pantalla completa (`vi`, `top` sin `-b`) no funcionan.

## Seguridad

- La clave ADB se guarda en el espacio privado de la app y no entra en copias de seguridad. No está en Android Keystore porque el motor necesita leerla para firmar.
- El código de emparejamiento no se guarda.
- Emparejamiento y depuración inalámbrica usan TLS. El puerto 5555 clásico **no va cifrado**: así es ADB; úsalo solo en redes de confianza.
- LocalSend usa HTTPS con un certificado de Android Keystore; se verifica la huella anunciada. Cada recepción pide permiso.
- La página web para navegadores usa HTTP con PIN de un solo uso y se bloquea a los diez fallos.
- Borrar, desinstalar, desactivar, reiniciar y las órdenes peligrosas del terminal piden confirmación.
- La app no tiene servidores propios ni telemetría. Sale a Internet para: consultar la hora (NTP) y descargar lo que pidas.
