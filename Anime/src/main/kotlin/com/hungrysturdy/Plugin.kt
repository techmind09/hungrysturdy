package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        GokuHdSettings.init(context)
        com.hungrysturdy.support.CommunitySupport.install(context, "Anime")
        openSettings = { ctx ->
            com.hungrysturdy.support.CommunitySupport.show(ctx, "Anime") {
                GokuHdSettingsDialog(ctx).show()
            }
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
