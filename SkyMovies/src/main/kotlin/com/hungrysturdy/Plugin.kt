package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        // Main Provider
        registerMainAPI(SkymoviesHD())

        // Shared / SkyMovies Extractors
        registerExtractorAPI(KatFastDlServer())
        registerExtractorAPI(KatHubCloudExtractor())
        registerExtractorAPI(HubCloudDrive())
        registerExtractorAPI(HubCloudClub())
        registerExtractorAPI(HubCloudOne())
        registerExtractorAPI(HubCloudMov())
        registerExtractorAPI(GpdlHubCloudMov())
        registerExtractorAPI(GamerXYTExtractor())
        registerExtractorAPI(KatGDFlixExtractor())
        registerExtractorAPI(GDLink())
        registerExtractorAPI(GDFlixApp())
        registerExtractorAPI(GdFlix1())
        registerExtractorAPI(GdFlix2())
        registerExtractorAPI(GDFlixNet())
        registerExtractorAPI(GDFlixCfd())
        registerExtractorAPI(GDFlixdad())
        registerExtractorAPI(GDFlixNew9())
        registerExtractorAPI(GDFlixNew10())
        registerExtractorAPI(KatPixelDrainExtractor())
        registerExtractorAPI(KatHBPlayExtractor())
        registerExtractorAPI(KatFuckingFastExtractor())
        registerExtractorAPI(KatGoFlixExtractor())
        registerExtractorAPI(Filemoon())

        // SkymoviesHD Extractors
        registerExtractorAPI(SkyMultiCloudExtractor())
        registerExtractorAPI(SkyMultiCloudNew3())
        registerExtractorAPI(SkyDlInstantExtractor())
        registerExtractorAPI(SkyHowBlogsExtractor())
    }
}

