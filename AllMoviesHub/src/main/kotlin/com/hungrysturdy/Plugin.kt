package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(Mp4moviezProvider(context))
        registerExtractorAPI(XCloudExtractor())
        registerExtractorAPI(XCloudSbsExtractor())
        registerExtractorAPI(FilePressExtractor())
        registerExtractorAPI(GDFlixExtractor())
        
    }
}
