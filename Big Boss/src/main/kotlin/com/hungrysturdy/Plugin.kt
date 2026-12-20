package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class HungrySturdyPlugin : Plugin() {
    override fun load(context: Context) {
        DlhdLocalProxy.appContext = context.applicationContext
        FlixtendedSettingsStore.initialize(context)

        val provider = FlixtendedProvider()
        openSettings = { settingsContext ->
            val open = Runnable {
                try {
                    FlixtendedSettingsDialog(settingsContext, provider).show()
                } catch (_: android.view.WindowManager.BadTokenException) {
                    android.widget.Toast.makeText(settingsContext, "Reopen settings from the active CloudStream window.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) open.run()
            else android.os.Handler(android.os.Looper.getMainLooper()).post(open)
            Unit
        }

        // Main Providers
        registerMainAPI(provider)
        // registerMainAPI(BingrProvider()) // BingrProvider.kt add karne ke baad uncomment karein

        // JWP & Streaming Host Extractors
        registerExtractorAPI(VidPrimeExtractor())
        registerExtractorAPI(NitroxExtractor())
        registerExtractorAPI(NxStreamHubExtractor())
        registerExtractorAPI(VibuxerExtractor())
        registerExtractorAPI(LuluVidExtractor())
        registerExtractorAPI(LuluStreamAltExtractor())
        registerExtractorAPI(LuluVdoExtractor())
        registerExtractorAPI(VidaraExtractor())
        registerExtractorAPI(VidaraAltExtractor())
        registerExtractorAPI(RabbitstreamExtractor())
        registerExtractorAPI(UpCloudExtractor())
        registerExtractorAPI(MegaCloudExtractor())
        registerExtractorAPI(MegaCloudClubExtractor())
        registerExtractorAPI(StreamWishExtractor())
        registerExtractorAPI(FilemoonExtractor())
        registerExtractorAPI(EarnVidsExtractor())
        registerExtractorAPI(EarnVidsProExtractor())
        registerExtractorAPI(UpBoltExtractor())
        registerExtractorAPI(UpBoltTvExtractor())
        registerExtractorAPI(AbyssExtractor())
        registerExtractorAPI(AbyssCdnExtractor())
        registerExtractorAPI(ShortIcuExtractor())
        registerExtractorAPI(LPlayGoExtractor())
        registerExtractorAPI(VidMolyExtractor())
        registerExtractorAPI(SwVidMolyExtractor())
        registerExtractorAPI(VidMolyToExtractor())
        registerExtractorAPI(FlixCloud())
        registerExtractorAPI(RavokBuzz())

        // StreamTape Mirrors
        registerExtractorAPI(StreamTapeExtractor())
        registerExtractorAPI(StreamTapeToExtractor())
        registerExtractorAPI(StreamTapeNetExtractor())
        registerExtractorAPI(StreamTapeXyzExtractor())
        registerExtractorAPI(ShaveTapeExtractor())
        registerExtractorAPI(StrCloudExtractor())
        registerExtractorAPI(StrTapeTechExtractor())
        registerExtractorAPI(StapeFunExtractor())

        // Voe Mirrors
        registerExtractorAPI(VoeExtractor())
        registerExtractorAPI(VoeToExtractor())
        registerExtractorAPI(VoeCoExtractor())

        // Direct & Cloud Hosts
        registerExtractorAPI(GDriveExtractor())
        registerExtractorAPI(PixeldrainExtractor())
        registerExtractorAPI(PixeldrainDevExtractor())
        registerExtractorAPI(KatPixelDrainExtractor())
        registerExtractorAPI(MCloudExtractor())
        registerExtractorAPI(VegaDriveExtractor())
        registerExtractorAPI(DotflixExtractor())
        registerExtractorAPI(KatFastDlServer())
        registerExtractorAPI(KatHBPlayExtractor())
        registerExtractorAPI(KatFuckingFastExtractor())
        registerExtractorAPI(KatGoFlixExtractor())

        // HubCloud Mirrors
        registerExtractorAPI(KatHubCloudExtractor())
        registerExtractorAPI(HubCloudExtractor())
        registerExtractorAPI(HubCloudDrive())
        registerExtractorAPI(HubCloudClub())
        registerExtractorAPI(HubCloudOne())
        registerExtractorAPI(HubCloudMov())
        registerExtractorAPI(HubCloudCxExtractor())
        registerExtractorAPI(HubCloudInExtractor())
        registerExtractorAPI(HubCdnClubExtractor())
        registerExtractorAPI(GpdlHubCloudMov())
        registerExtractorAPI(GamerXYTExtractor())

        // GDFlix Mirrors
        registerExtractorAPI(KatGDFlixExtractor())
        registerExtractorAPI(GDFlixExtractor())
        registerExtractorAPI(GDLink())
        registerExtractorAPI(GDFlixApp())
        registerExtractorAPI(GdFlix1())
        registerExtractorAPI(GdFlix2())
        registerExtractorAPI(GDFlixNet())
        registerExtractorAPI(GDFlixCfd())
        registerExtractorAPI(GDFlixdad())
        registerExtractorAPI(GDFlixNew9())
        registerExtractorAPI(GDFlixNew10())

        // MultiCloud, DLInstant & HowBlogs Mirrors
        registerExtractorAPI(MultiCloudLinksExtractor())
        registerExtractorAPI(SkyMultiCloudExtractor())
        registerExtractorAPI(SkyMultiCloudNew3())
        registerExtractorAPI(DlInstantExtractor())
        registerExtractorAPI(ReqInstantExtractor())
        registerExtractorAPI(SkyDlInstantExtractor())
        registerExtractorAPI(SkyHowBlogsExtractor())

        // KMCloud & File Hosts
        registerExtractorAPI(KMCloudExtractor())
        registerExtractorAPI(SendNowExtractor())
        registerExtractorAPI(VikingFileExtractor())
        registerExtractorAPI(BuzzheavierExtractor())
    }
}
