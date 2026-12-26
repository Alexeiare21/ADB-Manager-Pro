package com.androiddevicemanager.app.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.androiddevicemanager.app.App
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address

data class Near(val name: String, val host: String, val port: Int)

/** Equipos que anuncian su depuración por la red (mDNS), con el buscador del propio Android. */
class Nearby(c: Context, types: List<String>, private val on: (List<Near>) -> Unit) {
    private val nsd = c.getSystemService(NsdManager::class.java)
    private val seen = LinkedHashMap<String, Near>()

    init { types.forEach(::look) }

    private fun look(type: String) {
        val l = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(i: NsdServiceInfo) { App.scope.launch { resolve(i)?.let { seen[type + i.serviceName] = it; tell() } } }
            override fun onServiceLost(i: NsdServiceInfo) { App.scope.launch { seen.remove(type + i.serviceName); tell() } }
            override fun onStartDiscoveryFailed(t: String, e: Int) { App.scope.launch { delay(15_000); look(type) } }
            override fun onStopDiscoveryFailed(t: String, e: Int) = Unit
            override fun onDiscoveryStarted(t: String) = Unit
            override fun onDiscoveryStopped(t: String) = Unit
        }
        runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    private fun tell() = on(seen.values.distinctBy { it.host to it.port })

    /** Android solo resuelve un servicio a la vez. */
    @Suppress("DEPRECATION")
    private suspend fun resolve(i: NsdServiceInfo): Near? = one.withLock {
        val r = CompletableDeferred<Near?>()
        nsd.resolveService(i, object : NsdManager.ResolveListener {
            override fun onServiceResolved(s: NsdServiceInfo) { r.complete((s.host as? Inet4Address)?.hostAddress?.let { Near(s.serviceName, it, s.port) }) }
            override fun onResolveFailed(s: NsdServiceInfo, e: Int) { r.complete(null) }
        })
        withTimeoutOrNull(8000) { r.await() }
    }

    private companion object { val one = Mutex() }
}
