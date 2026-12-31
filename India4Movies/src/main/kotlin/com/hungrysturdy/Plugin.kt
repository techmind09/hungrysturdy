package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(India4MoviesProvider())
        // MultiCloud / Instant / HDMovieWorld Extractors
        registerExtractorAPI(MultiCloudLinksExtractor())
        registerExtractorAPI(DlInstantExtractor())
        registerExtractorAPI(ReqInstantExtractor())
        // KMMovies Extractors
        registerExtractorAPI(KMCloudExtractor())
        registerExtractorAPI(VikingFileExtractor())
        registerExtractorAPI(BuzzheavierExtractor())
        registerExtractorAPI(SendNowExtractor())
    }
}
