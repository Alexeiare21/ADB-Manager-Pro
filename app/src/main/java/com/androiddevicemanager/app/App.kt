package com.androiddevicemanager.app

import android.app.Application
import com.androiddevicemanager.app.adb.Hub
import com.flyfishxu.kadb.cert.KadbCert
import com.flyfishxu.kadb.cert.OkioFilePrivateKeyStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okio.Path.Companion.toOkioPath
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        it = this
        Store.init(this)
        // La clave que autoriza este teléfono en cada equipo vive en el espacio privado de la app.
        KadbCert.configure(store = OkioFilePrivateKeyStore(File(filesDir, "adbkey.pem").toOkioPath()))
        File(cacheDir, "temp").deleteRecursively()
        Hub.start(this)
    }

    companion object {
        lateinit var it: App
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e -> android.util.Log.w("ADM", e) })
        fun temp(name: String) = File(it.cacheDir, "temp/${System.nanoTime()}/$name").apply { parentFile!!.mkdirs() }
    }
}
