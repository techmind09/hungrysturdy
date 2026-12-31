package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        // Main Provider
        registerMainAPI(India4MoviesProvider())

        // India4Movies / MultiCloud Extractors
        registerExtractorAPI(MultiCloudLinksExtractor())
        registerExtractorAPI(DlInstantExtractor())
        registerExtractorAPI(ReqInstantExtractor())

        // Mirrors used by MultiCloudLinks / India4Movies
        registerExtractorAPI(GDFlixExtractor())
        registerExtractorAPI(HubCloudExtractor())
        registerExtractorAPI(HubCloudCxExtractor())
        registerExtractorAPI(HubCloudInExtractor())
        registerExtractorAPI(HubCdnClubExtractor())
        registerExtractorAPI(HubCloudFooExtractor())
        registerExtractorAPI(MCloudExtractor())
        registerExtractorAPI(VegaDriveExtractor())
        registerExtractorAPI(DotflixExtractor())
        registerExtractorAPI(GDriveExtractor())
        registerExtractorAPI(PixeldrainExtractor())
        registerExtractorAPI(PixeldrainDevExtractor())
    }
}

