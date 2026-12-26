package com.androiddevicemanager.app.adb

import android.os.SystemClock
import com.androiddevicemanager.app.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import com.androiddevicemanager.app.App
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import kotlin.math.abs

/** Fecha, hora y zona de un equipo. Cada ajuste se envía como una orden independiente; nunca reinicia ni usa root. */
object TimeFix {
    val SERVERS = listOf("time.android.com", "time.cloudflare.com", "pool.ntp.org")

    data class Now(
        /** Diferencia del reloj del equipo con la hora real, en segundos. */
        val offset: Long, val at: Long, val zone: String, val autoTime: Boolean, val autoZone: Boolean, val server: String, val h24: String,
        /** La hora de referencia vino de Internet, no del reloj de este teléfono. */
        val checked: Boolean,
    ) { fun clock() = System.currentTimeMillis() + ref + offset * 1000; var ref: Long = 0 }

    enum class Verdict(val title: String, val good: Boolean?) {
        CONFIRMED("Sincronización confirmada", true), RIGHT("Hora correcta", true), PENDING("Sincronización pendiente", null),
        APPLIED("Configuración aplicada", null), NO_NTP("Sin conexión al servidor de hora", false), DENIED("El equipo no permite cambiarlo", false),
    }
    class Step(val text: String, val ok: Boolean?)
    class Result(val verdict: Verdict, val detail: String, val steps: List<Step>, val now: Now)

    /** Milisegundos que hay que sumar al reloj de este teléfono para tener la hora real. */
    suspend fun reference(): Long? {
        // Todos a la vez: gana el primero que conteste. Van en el ámbito de la app porque una consulta DNS no se puede interrumpir.
        val first = CompletableDeferred<Long?>()
        val all = SERVERS.map { h -> App.scope.async(Dispatchers.IO) { runCatching { sntp(h) }.getOrNull()?.let { first.complete(it) } } }
        App.scope.launch { all.awaitAll(); first.complete(null) }
        return withTimeoutOrNull(4000) { first.await() }
    }

    private fun sntp(host: String): Long = DatagramSocket().use { s ->
        s.soTimeout = 2500
        val b = ByteArray(48); b[0] = 0x1b
        val t0 = System.currentTimeMillis(); val m0 = SystemClock.elapsedRealtime()
        s.send(DatagramPacket(b, 48, InetAddress.getByName(host), 123))
        val r = DatagramPacket(ByteArray(48), 48); s.receive(r)
        val rtt = SystemClock.elapsedRealtime() - m0
        ntpMillis(r.data) + rtt / 2 - (t0 + rtt)
    }

    fun ntpMillis(d: ByteArray): Long {
        val sec = ByteBuffer.wrap(d, 40, 4).int.toLong() and 0xFFFFFFFFL
        val frac = ByteBuffer.wrap(d, 44, 4).int.toLong() and 0xFFFFFFFFL
        require(sec != 0L && (d[1].toInt() and 0xff) in 1..15) { "respuesta NTP no válida" }
        // Era 1 de NTP desde febrero de 2036.
        return ((if (sec < 2208988800L) sec + 4294967296L else sec) - 2208988800L) * 1000 + frac * 1000 / 4294967296L
    }

    private suspend fun get(l: Link, space: String, key: String) = l.sh("settings get $space $key").out.trim().takeIf { it != "null" }.orEmpty()

    suspend fun read(l: Link, ref: Long?): Now {
        val a = System.currentTimeMillis()
        val dev = l.sh("date +%s").out.trim().toLongOrNull() ?: throw java.io.IOException("El equipo no devolvió su hora")
        val b = System.currentTimeMillis()
        val real = (a + b) / 2 + (ref ?: 0)
        return Now(
            Math.floorDiv(dev * 1000 + 500 - real, 1000L).let { if (abs(it) <= 1) 0 else it }, dev * 1000,
            l.prop("persist.sys.timezone"), get(l, "global", "auto_time") != "0", get(l, "global", "auto_time_zone") != "0",
            get(l, "global", "ntp_server"), get(l, "system", "time_12_24"), ref != null,
        ).also { it.ref = ref ?: 0 }
    }

    suspend fun repair(l: Link, zone: String, server: String, on: (Step) -> Unit): Result {
        val steps = ArrayList<Step>()
        fun step(t: String, ok: Boolean?) = Step(t, ok).also { steps += it; on(it) }
        val ref = reference()
        val before = read(l, ref)

        l.sh("settings put global auto_time 1")
        val auto = get(l, "global", "auto_time") == "1"
        step(if (auto) "Hora automática activada" else "El equipo no dejó activar la hora automática", auto)

        l.sh("settings put global ntp_server ${q(server)}")
        val ntp = get(l, "global", "ntp_server") == server
        step(if (ntp) "Servidor de hora: $server" else "El equipo no dejó cambiar el servidor de hora", ntp)

        val zoned = setZone(l, zone)
        step(if (zoned) "Zona horaria: $zone" else "El equipo no aceptó la zona horaria", zoned)

        // Pedir la hora ahora. Android 9 y anteriores no traen esta orden: allí reactivar el ajuste provoca la consulta.
        val r = l.sh("cmd network_time_update_service force_refresh", 40_000)
        val refreshed = forced(r.all)
        when (refreshed) {
            true -> step("El servidor de hora respondió", true)
            false -> step("El servidor de hora no respondió al equipo", false)
            null -> {
                l.sh("settings put global auto_time 0"); l.sh("settings put global auto_time 1")
                step("Se pidió la hora de la forma que admite este Android", null)
            }
        }
        var now = read(l, ref)
        var i = 0
        while (abs(now.offset) > 5 && i++ < (if (refreshed == false) 2 else 8)) { delay(2000); now = read(l, ref) }
        val fine = abs(now.offset) <= 5
        step(if (fine) "El reloj marca la hora correcta" else "El reloj todavía se desvía ${human(now.offset)}", fine)

        val v = judge(auto || ntp || zoned, refreshed, now.offset, before.offset)
        return Result(v, when (v) {
            Verdict.CONFIRMED -> "El servidor respondió y el reloj ya lleva esa hora."
            Verdict.RIGHT -> if (abs(before.offset) > 5) "El reloj se corrigió. Este firmware no deja consultar el servidor directamente, pero la hora coincide con la real."
                else "Este firmware no deja consultar la sincronización, pero el reloj coincide con la hora real."
            Verdict.PENDING -> "Llegó la hora, pero Android todavía no la ha puesto en el reloj. Suele tardar unos minutos; si no cambia, usa «Poner la hora ahora»."
            Verdict.APPLIED -> "Los ajustes quedaron guardados. Este firmware no permite pedir la hora al momento: Android lo hará solo. Si la necesitas ya, usa «Poner la hora ahora»."
            Verdict.NO_NTP -> network(l, server)
            Verdict.DENIED -> "El firmware rechazó los cambios. Ajusta la fecha en el menú del propio equipo."
        }, steps, now)
    }

    fun judge(any: Boolean, refreshed: Boolean?, offset: Long, before: Long): Verdict = when {
        !any && abs(offset) > 5 -> Verdict.DENIED
        refreshed == true && abs(offset) <= 5 -> Verdict.CONFIRMED
        refreshed == true -> Verdict.PENDING
        refreshed == false -> Verdict.NO_NTP
        abs(offset) <= 30 -> Verdict.RIGHT
        else -> Verdict.APPLIED
    }

    /** Lo que contestó `force_refresh`: sí, no, o que ese Android no tiene la orden. */
    fun forced(out: String): Boolean? = when {
        out.trim().endsWith("true") -> true
        out.trim().endsWith("false") -> false
        else -> null
    }

    suspend fun setZone(l: Link, zone: String): Boolean {
        if (l.prop("persist.sys.timezone") == zone) return true
        l.sh("cmd alarm set-timezone ${q(zone)}")
        if (zoneIs(l, zone)) return true
        l.sh("service call alarm 3 s16 ${q(zone)}") // Android 7 y anteriores
        return zoneIs(l, zone)
    }

    private suspend fun zoneIs(l: Link, z: String): Boolean { repeat(3) { if (l.prop("persist.sys.timezone") == z) return true; delay(300) }; return false }

    /** Distingue si falla la red, el DNS o solo el servicio de hora. */
    private suspend fun network(l: Link, server: String): String {
        val ip = l.sh("ping -c 1 -W 3 1.1.1.1", 10_000).ok
        val dns = l.sh("ping -c 1 -W 3 ${q(server)}", 10_000).let { it.ok || it.out.contains("PING") }
        return when {
            !ip && !dns -> "El equipo no tiene salida a Internet. Revisa su Wi-Fi y repite. Mientras tanto puedes usar «Poner la hora ahora»."
            !dns -> "El equipo tiene Internet, pero no resuelve nombres (DNS). Revisa el DNS de su red."
            else -> "El equipo tiene Internet, pero el servidor de hora no contestó: tu red puede bloquear NTP (puerto 123). Prueba otro servidor o usa «Poner la hora ahora»."
        }
    }

    /** Alternativa cuando el equipo no alcanza ningún servidor: le pasa la hora real una vez y deja la automática activada. */
    suspend fun setNow(l: Link): Now {
        val ref = reference()
        val t = System.currentTimeMillis() + (ref ?: 0)
        l.sh("cmd alarm set-time $t")
        var now = read(l, ref)
        if (abs(now.offset) > 5) {
            // Algunos Android solo aceptan la hora a mano con la automática apagada; se vuelve a encender enseguida.
            l.sh("settings put global auto_time 0")
            l.sh("cmd alarm set-time ${System.currentTimeMillis() + (ref ?: 0)}")
            l.sh("settings put global auto_time 1")
            delay(500)
            now = read(l, ref)
        }
        if (abs(now.offset) > 5) throw java.io.IOException("Este equipo no permite poner la hora por ADB. Hazlo en su menú de Fecha y hora.")
        return now
    }

    // Persistencia: se anota la configuración, la persona desenchufa el equipo y después se comprueba sin forzar nada.
    fun note(id: String, n: Now) = Store.json("time-$id", JSONObject().put("zone", n.zone).put("server", n.server).put("at", System.currentTimeMillis()))
    fun noted(id: String) = Store.json("time-$id")
    fun drop(id: String) = Store.json("time-$id", null)

    suspend fun persisted(l: Link, id: String): Result {
        val o = noted(id) ?: error("Nada anotado")
        val now = read(l, reference())
        val up = l.sh("cat /proc/uptime").out.substringBefore('.').trim().toLongOrNull()
        val restarted = up != null && up * 1000 < System.currentTimeMillis() - o.getLong("at")
        val z = now.zone == o.getString("zone"); val s = now.server == o.getString("server"); val t = abs(now.offset) <= 30
        val steps = listOf(
            Step(if (restarted) "El equipo se apagó después de la reparación" else "El equipo no se ha apagado todavía: desenchúfalo y repite", restarted),
            Step(if (z) "Conserva la zona horaria" else "Perdió la zona horaria (ahora ${now.zone.ifBlank { "ninguna" }})", z),
            Step(if (s) "Conserva el servidor de hora" else "Perdió el servidor de hora", s),
            Step(if (t) "Recuperó la hora por sí solo" else "El reloj se desvía ${human(now.offset)}", t),
        )
        val good = restarted && z && s && t
        return Result(if (good) Verdict.CONFIRMED else if (!restarted) Verdict.PENDING else Verdict.APPLIED, when {
            !restarted -> "Desenchufa el equipo un minuto, enciéndelo, vuelve a conectarlo y pulsa otra vez."
            good -> "El equipo mantuvo la configuración y recuperó la hora al encender."
            !t -> "Si siempre arranca con la hora mal y tiene Internet, puede fallar su reloj interno. Eso no se arregla por software."
            else -> "El firmware no conservó todo. Repite la reparación después de encenderlo."
        }, steps, now)
    }

    fun human(s: Long): String {
        val a = abs(s)
        val t = when { a < 60 -> "$a s"; a < 3600 -> "${a / 60} min"; a < 172800 -> "${a / 3600} h ${a % 3600 / 60} min"; a < 86400 * 730L -> "${a / 86400} días"; else -> "${a / 31557600} años" }
        return if (s < 0) "$t de atraso" else "$t de adelanto"
    }
}
