package com.androiddevicemanager.app.adb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.androiddevicemanager.app.App
import com.androiddevicemanager.app.Store
import com.flyfishxu.kadb.Kadb
import com.flyfishxu.kadb.exception.AdbAuthException
import com.flyfishxu.kadb.exception.AdbPairAuthException
import com.flyfishxu.kadb.usb.KadbUsb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class Kind(val label: String) {
    FIRE("Fire TV"), GOOGLE_TV("Google TV"), ANDROID_TV("Android TV"), BOX("TV Box Android"),
    TABLET("Tablet"), PHONE("Teléfono"), UNKNOWN("Android")
}

data class Device(
    val id: String, val name: String, val host: String, val port: Int, val usb: Boolean = false,
    val maker: String = "", val model: String = "", val android: String = "", val sdk: Int = 0,
    val abis: String = "", val kind: Kind = Kind.UNKNOWN, val last: Long = 0,
) {
    val where get() = if (usb) "Cable USB" else "$host:$port"
    /** Número de serie, si el equipo tiene uno propio. */
    val serial get() = id.substringBefore('|', "")
    val tv get() = kind in setOf(Kind.FIRE, Kind.GOOGLE_TV, Kind.ANDROID_TV, Kind.BOX)

    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("host", host).put("port", port).put("usb", usb)
        .put("maker", maker).put("model", model).put("android", android).put("sdk", sdk).put("abis", abis).put("kind", kind.name).put("last", last)

    companion object {
        fun of(o: JSONObject) = Device(
            o.getString("id"), o.getString("name"), o.optString("host"), o.optInt("port", 5555), o.optBoolean("usb"),
            o.optString("maker"), o.optString("model"), o.optString("android"), o.optInt("sdk"), o.optString("abis"),
            Kind.entries.find { it.name == o.optString("kind") } ?: Kind.UNKNOWN, o.optLong("last"),
        )
    }
}

/** Dispositivos guardados, conexiones abiertas y búsqueda en la red. Se modifica solo desde el hilo principal. */
object Hub {
    val saved = mutableStateListOf<Device>()
    val links = mutableStateMapOf<String, Link>()
    var usb by mutableStateOf<List<UsbDevice>>(emptyList())
    var found by mutableStateOf<List<Near>>(emptyList())
    var pairing by mutableStateOf<List<Near>>(emptyList())

    private const val USB_OK = "com.androiddevicemanager.app.USB"
    private var asked: CompletableDeferred<Boolean>? = null
    private lateinit var app: Context
    private val usbManager get() = app.getSystemService(UsbManager::class.java)

    fun start(context: Context) {
        app = context
        saved.addAll(Store.devices())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == USB_OK) asked?.complete(i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
                refreshUsb()
            }
        }
        val f = IntentFilter(USB_OK).apply { addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED) }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED) else app.registerReceiver(receiver, f)
        refreshUsb()
        App.scope.launch { watch() }
        Nearby(app, listOf("_adb-tls-connect._tcp", "_adb._tcp")) { found = it }
        Nearby(app, listOf("_adb-tls-pairing._tcp")) { pairing = it }
    }

    fun refreshUsb() { usb = runCatching { KadbUsb.devices(usbManager) }.getOrDefault(emptyList()) }

    /** Marca las conexiones caídas; las de red se recuperan solas cuando el equipo vuelve. */
    private suspend fun watch() {
        while (true) {
            delay(4000)
            for ((id, l) in links.toMap()) {
                if (l.alive) { l.online = true; continue }
                l.online = false
                if (l.usb) { links.remove(id); l.close(); continue }
                App.scope.launch { runCatching { l.sh("echo 1", 6000) }.onSuccess { l.online = true } }
            }
        }
    }

    private fun save() = Store.devices(saved)
    fun rename(d: Device, name: String) = put(d.copy(name = name))
    fun forget(d: Device) { disconnect(d.id); saved.removeAll { it.id == d.id }; save() }
    fun disconnect(id: String) { links.remove(id)?.close() }

    private fun put(d: Device) {
        val i = saved.indexOfFirst { it.id == d.id }
        if (i < 0) saved.add(0, d) else saved[i] = d
        save()
    }

    suspend fun connect(d: Device): Device {
        links[d.id]?.let { if (it.alive) return d }
        if (d.usb) return connectUsb(usb.firstOrNull { it.name() == d.host || usb.size == 1 } ?: throw IOException("Conecta el cable USB y vuelve a intentarlo"))
        var error: Throwable? = null
        for ((host, port) in routes(d, found, saved)) try {
            val (link, base) = open("$host:$port", false) { Kadb.create(host, port, connectTimeout = 7000) }
            // Dos equipos pueden compartir número de serie, y el router puede dar la misma IP a otro: nunca se abre uno por otro.
            if (d.serial.isNotEmpty() && base.id != d.id.substringBefore("@")) {
                link.close(); error = error ?: IOException("En $host ahora responde otro equipo: ${base.name}. Búscalo en la lista de cercanos o añádelo por su IP actual.")
                continue
            }
            return adopt(link, base.copy(host = host, port = port))
        } catch (e: CancellationException) { throw e } catch (e: Throwable) { error = error ?: e }
        throw error ?: IOException("No se encontró ${d.name}")
    }

    /** Dónde buscar un equipo guardado, por orden: su IP con el puerto que anuncie ahora, la última conocida y otras IP con su número de serie. */
    fun routes(d: Device, found: List<Near>, saved: List<Device>): List<Pair<String, Int>> {
        val same = found.filter { it.of(d) }
        val others = same.filter { n -> n.host != d.host && saved.none { it.id != d.id && it.host == n.host } }
        return (same.filter { it.host == d.host }.map { it.host to it.port } + (d.host to d.port) + others.map { it.host to it.port }).distinct()
    }

    suspend fun connect(host: String, port: Int): Device =
        open("$host:$port", false) { Kadb.create(host, port, connectTimeout = 7000) }.let { (link, base) ->
            adopt(link, base.copy(host = host, port = port))
        }

    suspend fun connectUsb(dev: UsbDevice): Device {
        if (!usbManager.hasPermission(dev)) {
            val answer = CompletableDeferred<Boolean>().also { asked = it }
            val i = PendingIntent.getBroadcast(app, 0, Intent(USB_OK).setPackage(app.packageName), PendingIntent.FLAG_MUTABLE)
            usbManager.requestPermission(dev, i)
            if (!answer.await()) throw IOException("Android necesita tu permiso para usar ese equipo por USB")
        }
        val (link, base) = open(dev.deviceName, true) { KadbUsb.create(app, dev) }
        return adopt(link, base.copy(host = dev.name(), port = 0, usb = true))
    }

    private suspend fun open(key: String, usb: Boolean, make: () -> Kadb): Pair<Link, Device> {
        val kadb = make()
        val link = Link(key, kadb, usb)
        try {
            // Hasta que se acepta el aviso en la pantalla del equipo, la conexión queda esperando.
            // Si se cancela, se cierra para soltar la espera; si sale bien, se conserva.
            // Si alguien rechaza el aviso, el equipo no contesta nada: de ahí el límite.
            withTimeoutOrNull(180_000) { using({ Guard(kadb) }) { g -> check(kadb.shell("echo 1").output.contains("1")); g.keep = true } }
                ?: throw IOException("El equipo no autorizó la conexión. Vuelve a intentarlo y acepta el aviso «¿Permitir depuración?» que aparece en su pantalla.")
            return link to describe(link)
        } catch (e: Throwable) {
            link.close(); throw e
        }
    }

    private class Guard(val k: Kadb) : AutoCloseable {
        @Volatile var keep = false
        override fun close() { if (!keep) k.close() }
    }

    private suspend fun describe(l: Link): Device {
        val p = Regex("\\[(.+?)]: \\[(.*?)]").findAll(l.sh("getprop").out).associate { it.groupValues[1] to it.groupValues[2] }
        val features = runCatching { l.sh("pm list features").out }.getOrDefault("")
        val maker = p["ro.product.manufacturer"].orEmpty()
        val traits = p["ro.build.characteristics"].orEmpty()
        val named = runCatching { l.sh("settings get global device_name").out.trim() }.getOrDefault("").takeIf { it.isNotBlank() && it != "null" }
        val model = p["ro.product.model"].orEmpty()
        val kind = kindOf(maker, traits, features)
        val serial = p["ro.serialno"].orEmpty().ifBlank { p["ro.boot.serialno"].orEmpty() }
        return Device(
            serial.takeIf { it.length > 4 && !it.startsWith("0123456789") }?.let { "$it|$model" } ?: l.key, named ?: model.ifBlank { l.key }, "", 0, false, maker, model,
            p["ro.build.version.release"].orEmpty(), p["ro.build.version.sdk"]?.toIntOrNull() ?: 0,
            p["ro.product.cpu.abilist"] ?: p["ro.product.cpu.abi"].orEmpty(), kind, System.currentTimeMillis(),
        )
    }

    fun kindOf(maker: String, traits: String, features: String): Kind = when {
        maker.equals("Amazon", true) && (features.contains("amazon.hardware.fire_tv") || features.contains("leanback") || traits.contains("tv")) -> Kind.FIRE
        features.contains("com.google.android.tv.installed") || features.contains("GOOGLE_TV", true) -> Kind.GOOGLE_TV
        features.contains("android.software.leanback") || traits.split(',').contains("tv") -> Kind.ANDROID_TV
        features.isNotBlank() && !features.contains("android.hardware.touchscreen") -> Kind.BOX
        traits.split(',').contains("tablet") -> Kind.TABLET
        features.contains("android.hardware.telephony") || features.contains("android.hardware.touchscreen") -> Kind.PHONE
        else -> Kind.UNKNOWN
    }

    fun Near.of(d: Device) = d.serial.length > 4 && name.contains(d.serial)

    private fun adopt(link: Link, got: Device): Device {
        // Muchos TV Box baratos salen de fábrica con el mismo número de serie. Si el otro sigue conectado, son dos equipos.
        val twin = links[got.id]?.let { it.alive && it.key != link.key && !it.usb && !link.usb } == true
        val d = saved.firstOrNull { !got.usb && it.id == "${got.id}@${got.host}" }?.let { got.copy(id = it.id) } ?: if (twin) got.copy(id = "${got.id}@${got.host}") else got
        // El nombre que puso la persona manda sobre el del equipo.
        val old = saved.firstOrNull { it.id == d.id }
        val all = d.copy(name = old?.name ?: d.name)
        links.remove(d.id)?.close()
        links[d.id] = link
        if (!d.usb) saved.removeAll { it.id != d.id && !it.usb && it.host == d.host && it.port == d.port }
        put(all)
        return all
    }

    private fun UsbDevice.name() = listOfNotNull(manufacturerName, productName).joinToString(" ").ifBlank { deviceName }

    suspend fun pair(host: String, port: Int, code: String) = withContext(Dispatchers.IO) { Kadb.pair(host, port, code.trim(), "ADB Manager Pro") }

    /** Prueba el puerto indicado en cada dirección de la red local, sin insistir. */
    suspend fun scan(ports: List<Int>, onStep: (Float) -> Unit): List<Pair<String, Int>> = coroutineScope {
        val own = localIp() ?: throw IOException("Conecta este teléfono a la red Wi-Fi")
        val base = own.substringBeforeLast('.')
        val gate = Semaphore(48); var done = 0; val total = 254f * ports.size
        ports.flatMap { p -> (1..254).map { "$base.$it" to p } }.filter { it.first != own }.map { (h, p) ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val open = runCatching { Socket().use { it.connect(InetSocketAddress(h, p), 700) } }.isSuccess
                    withContext(Dispatchers.Main) { onStep(++done / total) }
                    if (open) h to p else null
                }
            }
        }.awaitAll().filterNotNull()
    }

    fun localIp(): String? {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val nets = cm.allNetworks.sortedByDescending { n ->
            val c = cm.getNetworkCapabilities(n)
            when { c == null || c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> 0; c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 3; c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 2; else -> 0 }
        }.filter { cm.getNetworkCapabilities(it)?.let { c -> !c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) } == true }
        // Con la zona Wi-Fi o el anclaje USB encendidos, Android no publica esa red como una más: se busca por interfaz.
        return nets.firstNotNullOfOrNull { cm.getLinkProperties(it)?.ipv4() } ?: runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && Regex("(swlan|wlan|ap|softap|rndis|ncm|eth)\\d.*").matches(it.name) }
                .firstNotNullOfOrNull { n -> n.inetAddresses.toList().firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress }
        }.getOrNull()
    }

    private fun LinkProperties.ipv4() = linkAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }?.address?.hostAddress
}

/** Explica un fallo de conexión con lo que hay que hacer para resolverlo. */
fun explain(e: Throwable): String {
    val chain = generateSequence(e) { it.cause }.take(5).toList()
    val text = chain.joinToString(" ") { it.message.orEmpty() }
    return when {
        chain.any { it is AdbPairAuthException } -> "Este equipo pide emparejarse primero. Usa «Emparejar con código»."
        chain.any { it is AdbAuthException } -> "El equipo no autorizó este teléfono. Acepta el aviso «¿Permitir depuración?» en su pantalla."
        chain.any { it is ConnectException } && text.contains("refused", true) -> "El equipo está en la red, pero ese puerto está cerrado. Activa la depuración ADB en sus opciones de desarrollador y revisa el puerto."
        chain.any { it is NoRouteToHostException || it is SocketTimeoutException || it is UnknownHostException || it is ConnectException } ||
            text.contains("timed out", true) || text.contains("ENETUNREACH") -> "No se encontró el equipo. Comprueba la IP, que esté encendido y que los dos usen la misma red Wi-Fi."
        text.contains("INSTALL_") || text.contains("Failure") -> explainInstall(text)
        text.contains("closed", true) || text.contains("EOF") || text.contains("reset", true) || text.contains("Broken pipe", true) -> "Se cortó la conexión con el equipo. Vuelve a conectarlo."
        text.contains("ENOSPC") || text.contains("No space left") -> "No queda espacio libre."
        text.contains("Permission denied") -> "Android no lo permite sin root."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Algo falló (${e.javaClass.simpleName})"
    }
}

fun explainInstall(t: String): String {
    val why = when {
        "UPDATE_INCOMPATIBLE" in t || "SIGNATURES" in t -> "Ya está instalada con otra firma. Desinstala la que tiene y vuelve a intentarlo."
        "VERSION_DOWNGRADE" in t -> "El equipo ya tiene una versión más nueva. Desinstálala si quieres poner esta."
        "INSUFFICIENT_STORAGE" in t || "No space" in t -> "No queda espacio en el equipo. Libera espacio y vuelve a intentarlo."
        "NO_MATCHING_ABIS" in t -> "Esta app es para otro tipo de procesador. Busca la versión compatible con el equipo."
        "OLDER_SDK" in t -> "Esta app necesita una versión de Android más nueva que la del equipo."
        "DEPRECATED_SDK" in t -> "Esta app es demasiado antigua para el Android de ese equipo."
        "MISSING_SPLIT" in t -> "Falta parte de la app: es un paquete dividido. Usa el archivo APKS, XAPK o APKM completo."
        "NO_CERTIFICATES" in t || "NOT_APK" in t || "INVALID_APK" in t || "PARSE_FAILED" in t -> "El archivo está dañado o no es una app de Android válida."
        "USER_RESTRICTED" in t -> "El equipo bloquea instalar por ADB. Actívalo en sus opciones de desarrollador."
        "VERIFICATION" in t -> "Play Protect o el verificador del equipo bloqueó la app."
        "ABORTED" in t -> "El equipo canceló la instalación."
        else -> "El equipo rechazó la instalación."
    }
    val code = Regex("INSTALL_[A-Z_]+").find(t)?.value
    return if (code != null) "$why ($code)" else "$why ${t.removePrefix("Failure").trim().take(200)}"
}
