package com.androiddevicemanager.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import com.androiddevicemanager.app.adb.Device
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Ajustes y dispositivos guardados, solo en este teléfono. */
object Store {
    lateinit var p: SharedPreferences
    fun init(c: Context) { p = c.getSharedPreferences("adm", Context.MODE_PRIVATE) }

    fun devices(): List<Device> = runCatching {
        val a = JSONArray(p.getString("devices", "[]"))
        (0 until a.length()).map { Device.of(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun devices(l: List<Device>) = p.edit().putString("devices", JSONArray(l.map { it.json() }).toString()).apply()

    fun list(key: String): List<String> = runCatching {
        val a = JSONArray(p.getString(key, "[]")); (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    fun list(key: String, v: List<String>) = p.edit().putString(key, JSONArray(v).toString()).apply()
    fun json(key: String): JSONObject? = p.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
    fun json(key: String, v: JSONObject?) = p.edit().apply { if (v == null) remove(key) else putString(key, v.toString()) }.apply()

    /** Carpeta visible en «Mis archivos» donde queda todo lo que se trae al teléfono. */
    fun folder(sub: String): File {
        val down = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS); val home = File(down, "ADB Manager Pro")
        // La versión 1.0.0 usaba el nombre anterior de la app: se conserva lo que ya hubiera.
        if (!home.exists()) File(down, "Android Device Manager").renameTo(home)
        return File(home, sub).apply { mkdirs() }
    }
}

/** `nombre.ext`, `nombre (1).ext`… hasta encontrar uno libre. */
inline fun freeName(name: String, taken: (String) -> Boolean): String {
    if (!taken(name)) return name
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    var i = 1
    while (taken("${name.substring(0, dot)} ($i)${name.substring(dot)}")) i++
    return "${name.substring(0, dot)} ($i)${name.substring(dot)}"
}

/** Quita rutas y caracteres que no admite el almacenamiento: nunca se escribe fuera de la carpeta elegida. */
fun safeName(s: String) = s.replace('\\', '/').substringAfterLast('/').replace(Regex("[\\x00-\\x1f:*?\"<>|]"), "_").trim().trimStart('.').take(180).ifBlank { "archivo" }
