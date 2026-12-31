package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        openSettings = { ctx ->
            Multi2Donation.open(ctx, "India4Movies")
        }

        registerMainAPI(India4MoviesProvider())

        registerExtractorAPI(MultiCloudLinksExtractor())
        registerExtractorAPI(DlInstantExtractor())
        registerExtractorAPI(ReqInstantExtractor())
    }
}

