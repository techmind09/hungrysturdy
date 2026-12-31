package com.hungrysturdy

import android.content.Context
import com.hungrysturdy.BuzzheavierExtractor
import com.hungrysturdy.KMCloudExtractor
import com.hungrysturdy.KMMoviesProvider
import com.hungrysturdy.Multi2Donation
import com.hungrysturdy.SendNowExtractor
import com.hungrysturdy.VikingFileExtractor
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        openSettings = { ctx ->
            Multi2Donation.open(ctx, "KMMovies")
        }

        // Main Provider
        registerMainAPI(KMMoviesProvider())

        // KMMovies Extractors
        registerExtractorAPI(KMCloudExtractor())
        registerExtractorAPI(VikingFileExtractor())
        registerExtractorAPI(BuzzheavierExtractor())
        registerExtractorAPI(SendNowExtractor())
    }
}

