package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class FMHYPlayPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(FMHYPlayProvider())
        registerExtractorAPI(FMHYStreamExtractor())
    }
}

