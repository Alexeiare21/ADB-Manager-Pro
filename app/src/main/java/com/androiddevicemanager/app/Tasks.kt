package com.androiddevicemanager.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.androiddevicemanager.app.adb.explain
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

enum class St { WAITING, RUNNING, DONE, FAILED, CANCELLED }

/** Una operación larga con progreso. Las de un mismo equipo van en fila. */
class Task(val title: String, val where: String, private val lane: String, private val body: suspend Task.() -> String) {
    var state by mutableStateOf(St.WAITING)
    var note by mutableStateOf("")
    var done by mutableLongStateOf(0L)
    var total by mutableLongStateOf(0L)
    var speed by mutableLongStateOf(0L)
    /** Acción que se ofrece al terminar, por ejemplo abrir la app instalada. */
    var after by mutableStateOf<Pair<String, () -> Unit>?>(null)
    private val bytes = AtomicLong()
    private var job: Job? = null

    fun add(n: Long) { bytes.addAndGet(n) }
    val active get() = state == St.WAITING || state == St.RUNNING

    fun start() {
        state = St.WAITING; note = "En espera"; done = 0; speed = 0; bytes.set(0)
        job = App.scope.launch {
            Tasks.changed()
            val meter = launch {
                var last = 0L
                while (isActive) { delay(500); val b = bytes.get(); done = b; speed = (speed + (b - last) * 2) / 2; last = b }
            }
            try {
                Tasks.lane(lane).withLock { state = St.RUNNING; note = ""; note = body() }
                done = bytes.get(); state = St.DONE
            } catch (e: CancellationException) {
                state = St.CANCELLED; note = "Cancelado"
            } catch (e: Throwable) {
                state = St.FAILED; note = explain(e)
            } finally {
                meter.cancel(); speed = 0; Tasks.changed()
            }
        }
    }

    fun cancel() { job?.cancel() }
}

object Tasks {
    val all = mutableStateListOf<Task>()
    private val lanes = HashMap<String, Mutex>()
    fun lane(k: String) = lanes.getOrPut(k) { Mutex() }
    val active get() = all.filter { it.active }

    fun run(title: String, where: String, lane: String, body: suspend Task.() -> String): Task =
        Task(title, where, lane, body).also { all.add(0, it); while (all.size > 60) all.removeAt(all.lastIndex); it.start() }

    /** Mientras haya tareas, un servicio visible evita que Android corte la transferencia. */
    fun changed() {
        val i = Intent(App.it, TaskService::class.java)
        runCatching { if (active.isNotEmpty()) App.it.startForegroundService(i) else App.it.stopService(i) }
    }
}

class TaskService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    override fun onBind(i: Intent?) = null

    override fun onCreate() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("tareas", "Transferencias", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "tareas").setSmallIcon(R.drawable.ic_fg).setContentTitle("Trabajando con tus dispositivos").setContentText("Toca para ver el progreso").setContentIntent(open).setOngoing(true).build())
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "adm:tareas").apply { acquire(3 * 3600_000L) }
        @Suppress("DEPRECATION")
        wifi = getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "adm:tareas").apply { acquire() }
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int { if (Tasks.active.isEmpty()) stopSelf(); return START_NOT_STICKY }
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onDestroy() { runCatching { wake?.release() }; runCatching { wifi?.release() } }
}
