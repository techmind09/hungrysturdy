package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(TamilBlastersProvider())
        registerExtractorAPI(ByseExtractor())
        registerExtractorAPI(AbyssPlayerExtractor())
        registerExtractorAPI(UploadGExtractor())
        registerExtractorAPI(SendNowExtractor())
    }
}
