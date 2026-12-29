package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        // Multi2 has no separate provider preferences. Expose the same polished
        // support card from its gear icon instead of leaving the plugin without
        // a settings action in CloudStream's extensions list.
        openSettings = { ctx ->
            Multi2Donation.open(ctx, "Multi2")
        }

        // Main Providers
        registerMainAPI(FilmSooProvider())
        registerMainAPI(SflixProvider())
        registerMainAPI(HindiDramaProvider())
        registerMainAPI(OlaMoviesProvider())
        registerMainAPI(KMMoviesProvider())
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

        // HubCloud, GDFlix & Drive Extractors
        registerExtractorAPI(HubCloudExtractor())
        registerExtractorAPI(HubCloudCxExtractor())
        registerExtractorAPI(HubCloudInExtractor())
        registerExtractorAPI(HubCdnClubExtractor())
        registerExtractorAPI(HubCloudFooExtractor())
        registerExtractorAPI(GDFlixExtractor())
        registerExtractorAPI(MCloudExtractor())
        registerExtractorAPI(VegaDriveExtractor())
        registerExtractorAPI(DotflixExtractor())
        registerExtractorAPI(GDriveExtractor())
        registerExtractorAPI(PixeldrainExtractor())
        registerExtractorAPI(PixeldrainDevExtractor())

        // Voe Extractors
        registerExtractorAPI(VoeExtractor())
        registerExtractorAPI(VoeToExtractor())
        registerExtractorAPI(VoeCoExtractor())

        // Custom / Anime / Stream Extractors
        registerExtractorAPI(VidPrimeExtractor())
        registerExtractorAPI(NitroxExtractor())
        registerExtractorAPI(NxStreamHubExtractor())
        registerExtractorAPI(VibuxerExtractor())
        registerExtractorAPI(FlixCloud())
        registerExtractorAPI(RavokBuzz())

        // LuluStream Extractors
        registerExtractorAPI(LuluVidExtractor())
        registerExtractorAPI(LuluStreamAltExtractor())
        registerExtractorAPI(LuluVdoExtractor())

        // EarnVids Extractors
        registerExtractorAPI(EarnVidsExtractor())
        registerExtractorAPI(EarnVidsProExtractor())

        // Vidara Extractors
        registerExtractorAPI(VidaraExtractor())
        registerExtractorAPI(VidaraAltExtractor())

        // Rabbitstream, UpCloud & MegaCloud Extractors
        registerExtractorAPI(RabbitstreamExtractor())
        registerExtractorAPI(UpCloudExtractor())
        registerExtractorAPI(MegaCloudExtractor())
        registerExtractorAPI(MegaCloudClubExtractor())

        // StreamWish & Filemoon Extractors
        registerExtractorAPI(StreamWishExtractor())
        registerExtractorAPI(FilemoonExtractor())

        // UpBolt Extractors
        registerExtractorAPI(UpBoltExtractor())
        registerExtractorAPI(UpBoltTvExtractor())

        // Abyss & Short.icu Extractors
        registerExtractorAPI(AbyssExtractor())
        registerExtractorAPI(AbyssCdnExtractor())
        registerExtractorAPI(ShortIcuExtractor())

        // LPlayGo & VidMoly Extractors
        registerExtractorAPI(LPlayGoExtractor())
        registerExtractorAPI(VidMolyExtractor())
        registerExtractorAPI(SwVidMolyExtractor())
        registerExtractorAPI(VidMolyToExtractor())

        // StreamTape Extractors (All Domains)
        registerExtractorAPI(StreamTapeExtractor())
        registerExtractorAPI(StreamTapeToExtractor())
        registerExtractorAPI(StreamTapeNetExtractor())
        registerExtractorAPI(StreamTapeXyzExtractor())
        registerExtractorAPI(ShaveTapeExtractor())
        registerExtractorAPI(StrCloudExtractor())
        registerExtractorAPI(StrTapeTechExtractor())
        registerExtractorAPI(StapeFunExtractor())
    }
}
