package com.hungrysturdy

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONObject

// Kept separate from the portable settings JSON and the host's saved catalogue URLs.
internal object TmdbAccess {
    class Credentials(val key: String = "", val token: String = "") {
        val configured get() = key.isNotEmpty() || token.isNotEmpty()
        fun valid() = (key.isEmpty() || key.matches(Regex("[a-fA-F0-9]{32}"))) &&
            (token.isEmpty() || token.matches(Regex("""[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+""")))
    }

    private const val PREFS = "flixtended_tmdb_private_v1"
    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows", true)
    private var context: Context? = null
    @Volatile private var cached: Credentials? = null

    @Synchronized fun initialize(ctx: Context) {
        context = ctx.applicationContext
        cached = null
    }

    // CloudStream Desktop ships JNA. Avoid a build-time dependency on Windows for Android.
    private fun protect(bytes: ByteArray, method: String): ByteArray {
        val util = Class.forName("com.sun.jna.platform.win32.Crypt32Util")
        return util.getMethod(method, ByteArray::class.java).invoke(null, bytes) as ByteArray
    }

    private fun location() = File(requireNotNull(System.getenv("LOCALAPPDATA")), "Flixtended/tmdb.dat")

    @Synchronized fun current(): Credentials {
        cached?.let { return it }
        val result = runCatching {
            val raw = if (windows) {
                val file = location()
                if (file.exists()) String(protect(file.readBytes(), "cryptUnprotectData"), Charsets.UTF_8) else null
            } else {
                context?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.getString("auth", null)
            }
            if (raw == null) Credentials() else {
                val obj = JSONObject(raw)
                Credentials(obj.optString("key", ""), obj.optString("token", "")).also { require(it.valid()) }
            }
        }.getOrElse { return Credentials() }
        cached = result
        return result
    }

    @Synchronized fun save(value: Credentials): Boolean = runCatching {
        require(value.valid())
        val raw = JSONObject().put("key", value.key).put("token", value.token).toString()
        if (windows) {
            val file = location()
            if (value.configured) {
                val encrypted = protect(raw.toByteArray(Charsets.UTF_8), "cryptProtectData")
                file.parentFile?.mkdirs()
                val tmp = File.createTempFile("tmdb-", ".tmp", file.parentFile)
                try {
                    tmp.writeBytes(encrypted)
                    Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    tmp.delete()
                }
            } else if (file.exists()) check(file.delete())
        } else {
            val prefs = requireNotNull(context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val edit = prefs.edit()
            if (value.configured) edit.putString("auth", raw) else edit.remove("auth")
            check(edit.commit())
        }
        cached = value
        true
    }.getOrDefault(false)
}
