package com.androiddevicemanager.app.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.androiddevicemanager.app.App
import com.androiddevicemanager.app.Store
import com.androiddevicemanager.app.Task
import com.androiddevicemanager.app.Tasks
import com.androiddevicemanager.app.adb.Hub
import com.androiddevicemanager.app.adb.Phone
import com.androiddevicemanager.app.freeName
import com.androiddevicemanager.app.safeName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.URL
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

data class Peer(val alias: String, val host: String, val port: Int, val https: Boolean, val print: String, val model: String, val type: String)
class Offer(val from: String, val files: List<Pair<String, Long>>, val text: String?, val answer: CompletableDeferred<Boolean>)

/** LocalSend 2 (enviar y recibir) y una página web con PIN para equipos sin LocalSend. */
object Share {
    private const val PORT = 53317
    private const val GROUP = "224.0.0.167"
    val peers = mutableStateListOf<Peer>()
    val offers = mutableStateListOf<Offer>()
    var on by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var webPort by mutableStateOf(0); private set
    var pin by mutableStateOf(""); private set
    val webFiles = mutableStateListOf<File>()
    var texts = mutableStateListOf<Pair<String, String>>()

    var alias: String
        get() = Store.p.getString("alias", null) ?: Build.MODEL
        set(v) { Store.p.edit().putString("alias", v.trim().take(40).ifBlank { Build.MODEL }).apply(); announce(true) }

    private var server: Http? = null
    private var web: Http? = null
    private var multicast: MulticastSocket? = null
    private var lock: WifiManager.MulticastLock? = null
    private var print = ""

    private class Session(val id: String, val ip: String, val files: Map<String, Triple<String, String, Long>>, val hashes: Map<String, String>) {
        val left = files.keys.toMutableSet(); var task: Task? = null; val done = CompletableDeferred<Unit>(); @Volatile var at = System.currentTimeMillis()
    }
    @Volatile private var session: Session? = null

    // ——— Encendido

    fun start() {
        if (on) return
        on = true; error = null
        App.scope.launch(Dispatchers.IO) {
            try {
                val ctx = tls()
                server = Http(ctx.serverSocketFactory.createServerSocket(PORT), ::handle)
                val wm = App.it.getSystemService(Context.WIFI_SERVICE) as WifiManager
                lock = wm.createMulticastLock("adm").apply { setReferenceCounted(false); acquire() }
                val s = MulticastSocket(PORT).apply { reuseAddress = true; timeToLive = 1 }
                wifi()?.let { s.networkInterface = it; s.joinGroup(InetSocketAddress(GROUP, PORT), it) } ?: @Suppress("DEPRECATION") s.joinGroup(InetAddress.getByName(GROUP))
                multicast = s
                thread(isDaemon = true) { listen(s) }
                repeat(3) { announce(true); Thread.sleep(400) }
            } catch (e: Throwable) {
                stop()
                withContext(Dispatchers.Main) { error = if (e is java.net.BindException) "El puerto de LocalSend está ocupado. Cierra la app LocalSend de este teléfono y vuelve a intentarlo." else "No se pudo activar: ${e.message}" }
            }
        }
    }

    fun stop() {
        on = false; server?.close(); server = null; stopWeb()
        runCatching { multicast?.close() }; multicast = null; runCatching { lock?.release() }
        App.scope.launch { peers.clear() }
    }

    private fun wifi(): NetworkInterface? = Hub.localIp()?.let { NetworkInterface.getByInetAddress(InetAddress.getByName(it)) }

    /** Certificado propio en el almacén seguro del teléfono; su huella identifica a este equipo. */
    private fun tls(): SSLContext {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias("share")) KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").run {
            initialize(KeyGenParameterSpec.Builder("share", KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY or KeyProperties.PURPOSE_DECRYPT or KeyProperties.PURPOSE_ENCRYPT)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE, KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1).setRandomizedEncryptionRequired(false)
                .setCertificateSubject(javax.security.auth.x500.X500Principal("CN=Android Device Manager")).build())
            generateKeyPair()
        }
        print = hex(MessageDigest.getInstance("SHA-256").digest(ks.getCertificate("share").encoded))
        val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, null) }
        return SSLContext.getInstance("TLS").apply { init(km.keyManagers, null, null) }
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun info(announce: Boolean? = null) = JSONObject().put("alias", alias).put("version", "2.0").put("deviceModel", Build.MANUFACTURER.replaceFirstChar { it.uppercase() })
        .put("deviceType", "mobile").put("fingerprint", print).put("port", PORT).put("protocol", "https").put("download", false).apply { if (announce != null) put("announce", announce) }

    private fun announce(ask: Boolean) { App.scope.launch(Dispatchers.IO) { runCatching {
        val b = info(ask).toString().toByteArray(); multicast?.send(DatagramPacket(b, b.size, InetAddress.getByName(GROUP), PORT))
    } } }

    private fun listen(s: MulticastSocket) {
        val b = ByteArray(8192)
        while (!s.isClosed) runCatching {
            val p = DatagramPacket(b, b.size); s.receive(p)
            val o = JSONObject(String(p.data, 0, p.length))
            val peer = peer(o, p.address.hostAddress!!) ?: return@runCatching
            if (o.optBoolean("announce", o.optBoolean("announcement"))) App.scope.launch(Dispatchers.IO) {
                runCatching { call(peer, "/register", info().toString()).second }.onFailure { announce(false) }
            }
        }
    }

    private fun peer(o: JSONObject, ip: String): Peer? {
        if (o.optString("fingerprint") == print) return null
        val p = Peer(o.optString("alias", "Equipo").take(60), ip, o.optInt("port", PORT), o.optString("protocol", "https") == "https", o.optString("fingerprint"), o.optString("deviceModel").takeIf { it != "null" }.orEmpty(), o.optString("deviceType", "desktop"))
        App.scope.launch { peers.removeAll { it.host == p.host }; peers.add(p) }
        return p
    }

    /** Busca por multidifusión y, para redes que la bloquean, pregunta a cada dirección. */
    suspend fun search() {
        announce(true)
        val own = Hub.localIp() ?: return
        val gate = Semaphore(40)
        coroutineScope { (1..254).map { "${own.substringBeforeLast('.')}.$it" }.filter { it != own }.map { h -> async(Dispatchers.IO) { gate.withPermit { runCatching { probe(h) } } } }.awaitAll() }
    }

    suspend fun probe(host: String, port: Int = PORT): Peer? = withContext(Dispatchers.IO) {
        for (https in listOf(true, false)) {
            val r = runCatching { call(Peer("", host, port, https, "", "", ""), "/register", info().toString(), connect = 900) }
            r.getOrNull()?.takeIf { it.first == 200 }?.let { return@withContext peer(JSONObject(it.second).put("port", port).put("protocol", if (https) "https" else "http"), host) }
            if (r.exceptionOrNull() is java.net.SocketTimeoutException || r.exceptionOrNull() is java.net.ConnectException) return@withContext null
        }
        null
    }

    // ——— Enviar

    private fun connect(p: Peer, path: String, wait: Int = 4000): HttpURLConnection {
        val c = URL("${if (p.https) "https" else "http"}://${p.host}:${p.port}/api/localsend/v2$path").openConnection() as HttpURLConnection
        c.connectTimeout = wait; c.readTimeout = 180_000; c.requestMethod = "POST"; c.doOutput = true
        if (c is HttpsURLConnection) {
            // Los certificados de LocalSend son propios: lo que vale es que coincida la huella anunciada.
            val tm = object : X509TrustManager {
                override fun checkClientTrusted(a: Array<X509Certificate>, t: String) = Unit
                override fun checkServerTrusted(a: Array<X509Certificate>, t: String) {
                    val f = hex(MessageDigest.getInstance("SHA-256").digest(a[0].encoded))
                    if (p.print.length == 64 && !p.print.equals(f, true)) throw java.security.cert.CertificateException("La identidad del equipo no coincide")
                }
                override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            }
            c.sslSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }.socketFactory
            c.setHostnameVerifier { _, _ -> true }
        }
        return c
    }

    private fun call(p: Peer, path: String, body: String, connect: Int = 4000): Pair<Int, String> {
        val c = connect(p, path, connect)
        try {
            val b = body.toByteArray(); c.setRequestProperty("Content-Type", "application/json"); c.setFixedLengthStreamingMode(b.size)
            c.outputStream.use { it.write(b) }
            val code = c.responseCode
            return code to (if (code < 400) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
        } finally { c.disconnect() }
    }

    fun send(p: Peer, files: List<File>, text: String? = null, code: String = "") =
        Tasks.run(if (text != null) "Enviar texto" else if (files.size == 1) files[0].name else "${files.size} archivos", p.alias, "ls-${p.host}") {
            val list = if (text != null) mapOf("t" to App.temp("texto.txt").apply { writeText(text) }) else files.flatMap { f -> if (f.isDirectory) f.walk().filter { it.isFile }.toList() else listOf(f) }.mapIndexed { i, f -> "f$i" to f }.toMap()
            if (list.isEmpty()) throw IOException("No hay archivos para enviar")
            total = list.values.sumOf { it.length() }
            note = "Esperando a que ${p.alias} acepte"
            val meta = JSONObject()
            list.forEach { (id, f) -> meta.put(id, JSONObject().put("id", id).put("fileName", f.name).put("size", f.length()).put("fileType", if (text != null) "text/plain" else mime(f)).apply { if (text != null) put("preview", text) }) }
            val (st, body) = withContext(Dispatchers.IO) { call(p, "/prepare-upload" + if (code.isNotBlank()) "?pin=$code" else "", JSONObject().put("info", info()).put("files", meta).toString()) }
            when (st) { 200 -> Unit; 204 -> return@run "Entregado"; 401 -> throw IOException("${p.alias} pide un PIN. Escríbelo antes de enviar."); 403 -> throw IOException("${p.alias} rechazó el envío"); 409 -> throw IOException("${p.alias} está ocupado con otro envío"); 429 -> throw IOException("Demasiados intentos. Espera un momento."); else -> throw IOException("${p.alias} respondió con el error $st") }
            val o = JSONObject(body); val sid = o.getString("sessionId"); val tokens = o.getJSONObject("files"); var n = 0
            try {
                for ((id, f) in list) {
                    if (!tokens.has(id)) continue
                    note = "${++n} de ${tokens.length()}: ${f.name}"
                    withContext(Dispatchers.IO) {
                        val c = connect(p, "/upload?sessionId=$sid&fileId=$id&token=${tokens.getString(id)}")
                        try {
                            c.setRequestProperty("Content-Type", "application/octet-stream"); c.setFixedLengthStreamingMode(f.length())
                            c.outputStream.use { out -> f.inputStream().use { i -> val b = ByteArray(65536); while (true) { ensureActive(); val r = i.read(b); if (r < 0) break; out.write(b, 0, r); add(r.toLong()) } } }
                            if (c.responseCode !in 200..299) throw IOException("${p.alias} no pudo guardar ${f.name}")
                        } finally { c.disconnect() }
                    }
                }
            } catch (e: Throwable) { thread { runCatching { call(p, "/cancel?sessionId=$sid", "") } }; throw e }
            "Entregado"
        }

    fun mime(f: File) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: if (f.extension.equals("apk", true)) "application/vnd.android.package-archive" else "application/octet-stream"

    // ——— Recibir

    private fun handle(r: Request, w: Response) {
        when (r.path.substringAfter("/api/localsend/").substringAfter('/')) {
            "info" -> w.send(200, info().toString())
            "register" -> { peer(JSONObject(r.text()), r.from); w.send(200, info().toString()) }
            "prepare-upload" -> prepare(r, w)
            "upload" -> upload(r, w)
            "cancel" -> { session?.takeIf { it.id == r.query["sessionId"] && it.ip == r.from }?.let { it.task?.cancel(); session = null }; w.send(200) }
            else -> w.send(404)
        }
    }

    private fun prepare(r: Request, w: Response) {
        if (session?.let { System.currentTimeMillis() - it.at < 120_000 } == true || offers.isNotEmpty()) return w.send(409, "{\"message\":\"Ocupado\"}")
        val o = JSONObject(r.text(8_000_000)); val fs = o.getJSONObject("files"); val who = o.getJSONObject("info").optString("alias", "Equipo").take(60)
        val list = fs.keys().asSequence().map { fs.getJSONObject(it) }.toList()
        if (list.isEmpty()) return w.send(400)
        val text = list.singleOrNull()?.takeIf { it.optString("fileType").startsWith("text") && it.optString("preview").let { p -> p.isNotBlank() && p != "null" } }?.getString("preview")
        val offer = Offer(who, list.map { safeName(it.getString("fileName")) to it.optLong("size") }, text, CompletableDeferred())
        val yes = runBlocking {
            withContext(Dispatchers.Main) { offers.add(offer) }
            val a = withTimeoutOrNull(60_000) { offer.answer.await() } == true
            withContext(Dispatchers.Main) { offers.remove(offer); if (a && text != null) texts.add(0, who to text) }
            a
        }
        if (!yes) return w.send(403, "{\"message\":\"Rechazado\"}")
        if (text != null) return w.send(204)
        val s = Session(UUID.randomUUID().toString(), r.from, list.associate { it.getString("id") to Triple(safeName(it.getString("fileName")), UUID.randomUUID().toString(), it.optLong("size")) },
            list.mapNotNull { f -> f.optString("sha256").takeIf { it.length == 64 }?.let { f.getString("id") to it } }.toMap())
        session = s
        App.scope.launch {
            s.task = Tasks.run(if (list.size == 1) s.files.values.first().first else "${list.size} archivos", "De $who", "rx") {
                total = s.files.values.sumOf { it.third }; note = "Recibiendo"
                while (withTimeoutOrNull(5000) { s.done.await() } == null) if (System.currentTimeMillis() - s.at > 120_000) { session = null; throw IOException("$who dejó de enviar") }
                "Guardado en Descargas, Android Device Manager, Recibidos"
            }
        }
        w.send(200, JSONObject().put("sessionId", s.id).put("files", JSONObject().apply { s.files.forEach { (k, v) -> put(k, v.second) } }).toString())
    }

    private fun upload(r: Request, w: Response) {
        val s = session?.takeIf { it.id == r.query["sessionId"] && it.ip == r.from } ?: return w.send(403)
        val id = r.query["fileId"]; val f = s.files[id]?.takeIf { it.second == r.query["token"] } ?: return w.send(403)
        val sha = MessageDigest.getInstance("SHA-256")
        val saved = store(f.first, "Recibidos", r.body, f.third) { b, n -> sha.update(b, 0, n); s.at = System.currentTimeMillis(); s.task?.add(n.toLong()); session === s }
        val want = s.hashes[id]
        if (want != null && !want.equals(hex(sha.digest()), true)) { saved.delete(); return w.send(422) }
        Phone.scan(saved); w.send(200)
        synchronized(s) { s.left.remove(id); if (s.left.isEmpty()) { session = null; s.done.complete(Unit) } }
    }

    private fun store(name: String, sub: String, body: java.io.InputStream, size: Long, on: (ByteArray, Int) -> Boolean): File {
        val dir = Store.folder(sub); val part = File(dir, ".${UUID.randomUUID()}.parte")
        try {
            part.outputStream().use { o -> val b = ByteArray(65536); while (true) { val n = body.read(b); if (n < 0) break; o.write(b, 0, n); if (!on(b, n)) throw IOException("cancelado") } }
            if (size >= 0 && part.length() != size) throw IOException("incompleto")
            return synchronized(this) { File(dir, freeName(name) { File(dir, it).exists() }).also { if (!part.renameTo(it)) throw IOException("no se pudo guardar") } }
        } finally { part.delete() }
    }

    // ——— Página web con PIN

    fun startWeb() {
        if (web != null) return
        pin = "%04d".format(java.security.SecureRandom().nextInt(10000)); fails = 0
        val key = UUID.randomUUID().toString()
        web = Http(runCatching { ServerSocket(8080) }.getOrElse { ServerSocket(0) }) { r, w -> page(r, w, key) }
        webPort = web!!.port
    }
    fun stopWeb() { web?.close(); web = null; webPort = 0; pin = "" }
    fun webAddress() = "http://${Hub.localIp()}:$webPort"
    @Volatile private var fails = 0

    private fun page(r: Request, w: Response, key: String) {
        val html = "text/html; charset=utf-8"
        if (r.path == "/entrar" && r.method == "POST") {
            // Con diez fallos se cierra: un PIN de cuatro cifras no aguanta intentos ilimitados.
            if (fails >= 10) return w.send(429, "Demasiados intentos. Vuelve a abrir la página desde el teléfono.", html)
            val ok = r.text(200).substringAfter("pin=").take(4) == pin
            if (!ok) { fails++; return w.send(401, login("Ese PIN no es correcto"), html) }
            return w.send(303, "", html, mapOf("Location" to "/", "Set-Cookie" to "k=$key; HttpOnly; SameSite=Strict"))
        }
        if (r.headers["cookie"]?.split(';')?.any { it.trim() == "k=$key" } != true) return w.send(if (r.path == "/") 200 else 401, login(""), html)
        when {
            r.path == "/" -> w.send(200, index(), html)
            r.path == "/bajar" -> {
                val f = r.query["n"]?.toIntOrNull()?.let { webFiles.getOrNull(it) }?.takeIf { it.isFile } ?: return w.send(404)
                w.head(200, mime(f), f.length(), mapOf("Content-Disposition" to "attachment; filename*=UTF-8''" + java.net.URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")))
                f.inputStream().use { w.stream(it) }
            }
            r.path == "/subir" && r.method == "POST" -> {
                val name = safeName(r.query["n"].orEmpty()); val size = r.headers["content-length"]?.toLongOrNull() ?: -1
                val f = store(name, "Recibidos", r.body, size) { _, _ -> web != null }
                Phone.scan(f); w.send(200, "ok", "text/plain")
                App.scope.launch { android.widget.Toast.makeText(App.it, "Recibido: ${f.name}", android.widget.Toast.LENGTH_LONG).show() }
            }
            else -> w.send(404)
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
    private const val CSS = "<!doctype html><html lang=es><meta charset=utf-8><meta name=viewport content='width=device-width'><title>Android Device Manager</title><style>body{font:17px system-ui,sans-serif;max-width:640px;margin:40px auto;padding:0 20px;background:#f3f5f8;color:#14181f}a,button,input{font:inherit}h1{font-size:24px}h2{font-size:18px;margin-top:32px}.f{display:flex;justify-content:space-between;gap:16px;background:#fff;padding:16px;border-radius:14px;margin:8px 0;color:inherit;text-decoration:none;overflow-wrap:anywhere}.f:focus,button:focus,input:focus{outline:3px solid #1d4ed8}button{background:#1d4ed8;color:#fff;border:0;border-radius:12px;padding:14px 22px}input{padding:13px;border:1px solid #98a2b3;border-radius:12px;max-width:100%;box-sizing:border-box}@media(prefers-color-scheme:dark){body{background:#0f1217;color:#e8ebf0}.f{background:#1a1f27}}</style>"
    private fun login(e: String) = "$CSS<h1>Escribe el PIN</h1><p>Lo muestra el teléfono que comparte los archivos.</p><p style='color:#c0352b'>$e</p><form method=post action=/entrar><input name=pin inputmode=numeric maxlength=4 autofocus autocomplete=off aria-label=PIN> <button>Entrar</button></form>"
    private fun index() = CSS + "<h1>${esc(alias)}</h1><h2>Descargar</h2>" +
        (webFiles.mapIndexed { i, f -> "<a class=f href='/bajar?n=$i'><span>${esc(f.name)}</span><span>${size(f.length())}</span></a>" }.joinToString("").ifBlank { "<p>El teléfono no ha elegido archivos.</p>" }) +
        "<h2>Enviar al teléfono</h2><input type=file id=a multiple aria-label=Archivos> <button id=b>Enviar</button><p id=s role=status></p><script>b.onclick=async()=>{let n=0;for(const f of a.files){s.textContent='Enviando '+f.name;const r=await fetch('/subir?n='+encodeURIComponent(f.name),{method:'POST',body:f});if(!r.ok){s.textContent='No se pudo enviar '+f.name;return}n++}s.textContent=n?'Listo. Archivos enviados: '+n:'Elige algún archivo'}</script>"
}

fun size(b: Long): String = when {
    b < 1000 -> "$b B"
    b < 1_000_000 -> "${b / 1000} KB"
    b < 1_000_000_000 -> "%.1f MB".format(b / 1e6)
    else -> "%.2f GB".format(b / 1e9)
}
