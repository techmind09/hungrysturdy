package com.hungrysturdy.support

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.io.File
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Shared source compiled into every extension; no host-app changes or resources required. */
object CommunitySupport {
    const val TELEGRAM_URL = DonationManager.TELEGRAM_URL
    const val UPI_ID = DonationManager.DEFAULT_UPI_ID
    private const val PREFS = "hungrysturdy_community_support"
    private const val KEY_SEEN_STAMP_PREFIX = "hs_install_seen_v3_"
    private val scheduledPlugins = ConcurrentHashMap.newKeySet<String>()
    private var activeDialog = WeakReference<AlertDialog>(null)

    private fun activity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity && !current.isFinishing && !current.isDestroyed) return current
            val next = current.baseContext
            if (next === current) break
            current = next
        }
        (current as? Activity)?.takeIf { !it.isFinishing && !it.isDestroyed }?.let { return it }

        // CloudStream 3 CommonActivity.activity fallback (reliable on Android 14/15/16)
        runCatching {
            val common = Class.forName("com.lagradost.cloudstream3.CommonActivity")
            val instance = runCatching { common.getField("INSTANCE").get(null) }.getOrNull()
            val getter = common.methods.firstOrNull { it.name == "getActivity" && it.parameterTypes.isEmpty() }
            val act = getter?.invoke(instance) as? Activity
            if (act != null && !act.isFinishing && !act.isDestroyed) return act
        }

        // Fallback via ActivityThread
        return runCatching {
            val atClass = Class.forName("android.app.ActivityThread")
            val thread = atClass.getMethod("currentActivityThread").invoke(null)
            val field = atClass.getDeclaredField("mActivities").apply { isAccessible = true }
            val activities = field.get(thread) as? Map<*, *>
            activities?.values?.firstNotNullOfOrNull { record ->
                val rClass = record?.javaClass
                val paused = rClass?.getDeclaredField("paused")?.apply { isAccessible = true }
                    ?.getBoolean(record) ?: true
                if (!paused) {
                    (rClass?.getDeclaredField("activity")?.apply { isAccessible = true }
                        ?.get(record) as? Activity)?.takeIf { !it.isFinishing && !it.isDestroyed }
                } else null
            }
        }.getOrNull()
    }

    /**
     * Shows the welcome & community popup automatically right after plugin install or update.
     * Passing `Plugin.__filename` ties the shown state to the `.cs3` file timestamp so fresh
     * installs and updates reliably display the dialog once, without spamming normal restarts.
     */
    fun install(
        context: Context,
        pluginName: String,
        pluginFilePath: String? = null
    ) {
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            val app = context.applicationContext as? Application ?: return@post
            val slug = pluginName.trim().lowercase(Locale.US).ifBlank { "hungrysturdy" }
            val fileStamp = pluginFilePath
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { File(it).lastModified() }.getOrDefault(0L) }
                ?.takeIf { it > 0L }
                ?: 1L
            val prefKey = "$KEY_SEEN_STAMP_PREFIX$slug"
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastSeenStamp = prefs.getLong(prefKey, -1L)
            if (lastSeenStamp == fileStamp) return@post
            if (!scheduledPlugins.add("$slug:$fileStamp")) return@post

            val shown = AtomicBoolean(false)
            var lifecycleCallback: Application.ActivityLifecycleCallbacks? = null

            fun tryPresent(host: Activity, attempt: Int = 0) {
                if (shown.get()) return
                if (prefs.getLong(prefKey, -1L) == fileStamp) {
                    shown.set(true)
                    lifecycleCallback?.let { runCatching { app.unregisterActivityLifecycleCallbacks(it) } }
                    return
                }
                if (host.isFinishing || host.isDestroyed) return
                val decor = host.window?.decorView ?: return
                decor.postDelayed({
                    if (shown.get() || host.isFinishing || host.isDestroyed) return@postDelayed
                    if (showNow(host, pluginName, null)) {
                        shown.set(true)
                        prefs.edit().putLong(prefKey, fileStamp).apply()
                        lifecycleCallback?.let { runCatching { app.unregisterActivityLifecycleCallbacks(it) } }
                    } else if (attempt < 4) {
                        tryPresent(host, attempt + 1)
                    }
                }, if (attempt == 0) 650L else 850L)
            }

            val cb = object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    if (!shown.get()) tryPresent(activity)
                }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {
                    if (!shown.get()) tryPresent(activity)
                }
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            }
            lifecycleCallback = cb
            app.registerActivityLifecycleCallbacks(cb)

            fun pollActiveActivity(retry: Int) {
                if (shown.get()) return
                val current = activity(context)
                if (current != null && !current.isFinishing && !current.isDestroyed) {
                    tryPresent(current)
                } else if (retry < 8) {
                    mainHandler.postDelayed({ pollActiveActivity(retry + 1) }, 500L)
                }
            }
            pollActiveActivity(0)
        }
    }

    fun show(
        context: Context,
        pluginName: String,
        options: DonationManager.Options = DonationManager.Options(),
        startOnSupport: Boolean = false,
        settings: (() -> Unit)? = null
    ) {
        Handler(Looper.getMainLooper()).post {
            val host = activity(context)
            if (host == null || host.isFinishing || host.isDestroyed) {
                if (settings != null) {
                    settings()
                } else {
                    Toast.makeText(context, "Open support from the plugin settings screen.", Toast.LENGTH_SHORT).show()
                }
            } else {
                showNow(host, pluginName, settings, options, startOnSupport)
            }
        }
    }

    fun paymentUri(): Uri = DonationManager.buildUpiUri()

    private fun showNow(
        host: Activity,
        pluginName: String,
        settings: (() -> Unit)?,
        options: DonationManager.Options = DonationManager.Options(),
        startOnSupport: Boolean = false
    ): Boolean {
        activeDialog.get()?.takeIf { it.isShowing }?.dismiss()
        val dialog = DonationDialogFragment.create(host, pluginName, options, startOnSupport, settings)
        dialog.setOnDismissListener {
            if (activeDialog.get() === dialog) activeDialog.clear()
        }
        return try {
            dialog.show()
            activeDialog = WeakReference(dialog)
            true
        } catch (_: android.view.WindowManager.BadTokenException) {
            false
        } catch (_: Throwable) {
            false
        }
    }
}
