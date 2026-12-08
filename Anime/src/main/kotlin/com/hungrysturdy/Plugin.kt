package com.hungrysturdy

import android.content.Context
import android.content.ContextWrapper
import androidx.fragment.app.FragmentActivity
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        GokuHdSettings.init(context)

        openSettings = { ctx ->
            val activity = findFragmentActivity(ctx)
            if (activity != null && !activity.isFinishing) {
                GokuHdSettingsDialog().show(activity.supportFragmentManager, "GokuHdSettingsDialog")
            }
        }

        // Main Providers
        registerMainAPI(GokuHDProvider())

        // Extractors
        registerExtractorAPI(GokuHDExtractor())
        registerExtractorAPI(RavokExtractor())
        registerExtractorAPI(AbyssPlayerExtractor())
        registerExtractorAPI(FlixCloudExtractor())
    }

    private fun findFragmentActivity(context: Context?): FragmentActivity? {
        var current = context
        while (current is ContextWrapper) {
            if (current is FragmentActivity) return current
            current = current.baseContext
        }
        return current as? FragmentActivity
    }
}
