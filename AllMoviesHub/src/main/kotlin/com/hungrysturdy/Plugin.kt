package com.hungrysturdy

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
    registerExtractorAPI(XCloudExtractor())
    registerExtractorAPI(XCloudSbsExtractor())
    registerExtractorAPI(FilePressExtractor())
    registerExtractorAPI(GDFlixExtractor())
    
  }
}
