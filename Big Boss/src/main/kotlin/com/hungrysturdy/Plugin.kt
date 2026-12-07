package com.hungrysturdy

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        DlhdLocalProxy.appContext = context.applicationContext

        // Main Provider
        registerMainAPI(FlixtendedProvider())

        // Settings Dialog Hook (Extensions Gear Icon)
        openSettings = { ctx ->
            val activity = ctx as? AppCompatActivity
            if (activity != null) {
                FlixtendedSettingsDialog().show(
                    activity.supportFragmentManager,
                    "FlixtendedSettingsDialog"
                )
            }
        }

        // Cloud & Direct Extractors
        registerExtractorAPI(MCloudExtractor())
        registerExtractorAPI(VegaDriveExtractor())
        registerExtractorAPI(DotflixExtractor())
        registerExtractorAPI(GDriveExtractor())
        registerExtractorAPI(KMCloudExtractor())
        registerExtractorAPI(SendNowExtractor())
        registerExtractorAPI(VikingFileExtractor())
        registerExtractorAPI(BuzzheavierExtractor())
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

        // Pixeldrain Mirrors
        registerExtractorAPI(PixeldrainExtractor())
        registerExtractorAPI(PixeldrainDevExtractor())
        registerExtractorAPI(KatPixelDrainExtractor())

        // JWP & Streaming Host Extractors
        registerExtractorAPI(FlixCloud())
        registerExtractorAPI(RavokBuzz())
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
    }
}

