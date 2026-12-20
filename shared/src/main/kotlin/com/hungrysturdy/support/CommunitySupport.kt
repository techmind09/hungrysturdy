package com.hungrysturdy.support

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.lang.ref.WeakReference

/** Shared source compiled into every extension; no host-app changes or resources required. */
object CommunitySupport {
    const val TELEGRAM_URL = DonationManager.TELEGRAM_URL
    const val UPI_ID = DonationManager.DEFAULT_UPI_ID
    private const val PREFS = "hungrysturdy_community_support"
    private const val INTERVAL_MS = 12L * 60 * 60 * 1000
    private var installed = false
    private var activeDialog = WeakReference<AlertDialog>(null)
    private var activeActivity = WeakReference<Activity>(null)

    private fun activity(context: Context): Activity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            val next = current.baseContext
            if (next === current) break
            current = next
        }
        return current as? Activity
    }

    /** Track the host Activity. Provider home requests decide when to show the introduction. */
    fun install(context: Context, pluginName: String) {
        Handler(Looper.getMainLooper()).post {
            val app = context.applicationContext as? Application ?: return@post
            if (installed) return@post
            installed = true
            activity(context)?.let { activeActivity = WeakReference(it) }
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) { activeActivity = WeakReference(activity) }
                override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {
                    if (activeActivity.get() === activity) activeActivity.clear()
                }
            })
        }
    }

    /** Show on the first provider open, then at most once per twelve hours. */
    fun onProviderOpened(context: Context, pluginName: String) {
        Handler(Looper.getMainLooper()).post {
            val app = context.applicationContext as? Application ?: return@post
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val key = pluginName.lowercase()
            val firstKey = "first_open_v3_" + key
            val shownKey = "last_shown_v3_" + key
            val now = System.currentTimeMillis()
            val firstUse = prefs.getLong(firstKey, 0L) == 0L
            var firstOpen = prefs.getLong(firstKey, 0L)
            if (firstUse || firstOpen > now) {
                firstOpen = now
                prefs.edit().putLong(firstKey, now).apply()
            }
            val lastShown = prefs.getLong(shownKey, 0L)
            if (!firstUse && (now - firstOpen < INTERVAL_MS ||
                (lastShown > 0L && now - lastShown < INTERVAL_MS))) return@post
            val host = activity(context) ?: activeActivity.get() ?: return@post
            host.window.decorView.post {
                val current = System.currentTimeMillis()
                if (!host.isFinishing && !host.isDestroyed &&
                    (firstUse || current - prefs.getLong(shownKey, 0L) >= INTERVAL_MS)) {
                    if (showNow(host, pluginName, null)) {
                        prefs.edit().putLong(shownKey, current).apply()
                    }
                }
            }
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
                Toast.makeText(context, "Open support from the plugin settings screen.", Toast.LENGTH_SHORT).show()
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
        } catch (_: RuntimeException) {
            false
        }
    }
}
