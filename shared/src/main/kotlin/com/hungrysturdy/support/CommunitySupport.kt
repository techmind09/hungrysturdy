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
import java.lang.ref.WeakReference

/** Shared source compiled into every extension; no host-app changes or resources required. */
object CommunitySupport {
    const val TELEGRAM_URL = DonationManager.TELEGRAM_URL
    const val UPI_ID = DonationManager.DEFAULT_UPI_ID
    private const val PREFS = "hungrysturdy_community_support"
    private const val INTRO_SEEN = "intro_seen_v1"
    private var installed = false
    private var activeDialog = WeakReference<AlertDialog>(null)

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

    /** One introduction across all installed modules, on the next usable Activity. */
    fun install(context: Context, pluginName: String) {
        Handler(Looper.getMainLooper()).post {
            val app = context.applicationContext as? Application ?: return@post
            if (installed) return@post
            installed = true
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getBoolean(INTRO_SEEN, false)) return@post
            fun introduce(host: Activity) {
                host.window.decorView.post {
                    if (!host.isFinishing && !host.isDestroyed &&
                        !prefs.getBoolean(INTRO_SEEN, false)) {
                        if (showNow(host, pluginName, null)) {
                            prefs.edit().putBoolean(INTRO_SEEN, true).apply()
                        }
                    }
                }
            }
            val current = activity(context)
            if (current != null && !current.isFinishing && !current.isDestroyed) {
                introduce(current)
            } else {
                app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                    override fun onActivityResumed(activity: Activity) {
                        app.unregisterActivityLifecycleCallbacks(this)
                        introduce(activity)
                    }
                    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                    override fun onActivityStarted(activity: Activity) {}
                    override fun onActivityPaused(activity: Activity) {}
                    override fun onActivityStopped(activity: Activity) {}
                    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
                    override fun onActivityDestroyed(activity: Activity) {}
                })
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
        } catch (_: android.view.WindowManager.BadTokenException) {
            false
        }
    }
}
