package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        // Register Main Provider
        registerMainAPI(Mp4MoviezProvider())

        // Register Extractors
        registerExtractorAPI(GofileExtractor())
        registerExtractorAPI(VoeExtractor())
        registerExtractorAPI(MegaUpExtractor())
    }
}

