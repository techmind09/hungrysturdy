package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        GokuHdSettings.init(context)

        openSettings = { ctx ->
            GokuHdSettingsDialog(ctx).show()
        }

        // Main Providers
        registerMainAPI(GokuHDProvider())

        // Extractors
        registerExtractorAPI(GokuHDExtractor())
        registerExtractorAPI(HubCloudExtractor())
        registerExtractorAPI(GDFlixExtractor())
        registerExtractorAPI(RavokExtractor())
        registerExtractorAPI(AbyssPlayerExtractor())
        registerExtractorAPI(FlixCloudExtractor())
    }
}
