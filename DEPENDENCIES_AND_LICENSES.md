# Dependencias y licencias

| Componente | Versión | Licencia | Uso |
|---|---|---|---|
| Kadb | 2.2.0 | Apache-2.0 | Motor ADB |
| scrcpy-server | 5.2 | Apache-2.0 | Pantalla y mando (binario oficial, sin cambios) |
| ZXing core | 3.5.3 | Apache-2.0 | Código QR |
| AndroidX, Compose, Material 3 | BOM 2025.10.01 | Apache-2.0 | Interfaz |
| Kotlin, kotlinx.coroutines | 2.2.21 | Apache-2.0 | Lenguaje |
| Okio | transitiva | Apache-2.0 | Entrada y salida |
| Bouncy Castle | transitiva | Bouncy Castle (MIT) | Certificados |
| JUnit, org.json | solo pruebas | EPL-1.0, dominio público | No van en el APK |

SHA-256 de `scrcpy-server` 5.2: `24c077cb675b72adfa759e9d46a561585201a999fba172e196de85c71aae7e56`, comprobado contra el `SHA256SUMS` oficial.

## Dependencia GPL excluida

Kadb es Apache-2.0, pero arrastra `com.github.Flyfish233:spake2-java`, que es **GPLv3**. Incluirla habría impuesto la GPL a toda la app. Se excluye en `app/build.gradle.kts` y se sustituye por una implementación propia (`com/flyfish233/crypto/spake2/Spake2.kt`), escrita a partir del algoritmo de BoringSSL (Apache-2.0), sin código de la biblioteca GPL. Conserva el nombre del paquete solo porque Kadb lo busca así.

Al actualizar Kadb hay que revisar que la exclusión siga en pie:

```
./gradlew :app:dependencies --configuration releaseRuntimeClasspath | grep -i spake2
```

No debe mostrar nada.

Esto es un análisis técnico, no asesoría legal.
