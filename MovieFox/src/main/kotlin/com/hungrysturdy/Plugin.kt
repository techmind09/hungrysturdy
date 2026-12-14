package com.hungrysturdy

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class MovieFoxPlugin : Plugin() {

    init {
        openSettings = { ctx: Context ->
            MovieFoxSettingsDialog.show(ctx)
        }
    }

    private fun isBundledClassLoader(loader: ClassLoader?, pluginLoader: ClassLoader?): Boolean {
        var cur = loader
        while (cur != null) {
            if (cur == pluginLoader) return true
            cur = cur.parent
        }
        return false
    }

    private fun readInternalLists(): List<MutableList<MainAPI>> {
        val lists = mutableListOf<MutableList<MainAPI>>(APIHolder.apis)
        runCatching {
            APIHolder::class.java.declaredFields.forEach { field ->
                field.isAccessible = true
                @Suppress("UNCHECKED_CAST")
                val candidate = field.get(APIHolder) as? MutableList<MainAPI>
                if (candidate != null && candidate !== APIHolder.apis) {
                    lists.add(candidate)
                }
            }
        }
        return lists
    }

    private fun purgeExtraMainApis(externalSnapshot: Set<MainAPI>) {
        runCatching {
            val myLoader = this.javaClass.classLoader
            val myPluginFile = runCatching {
                Plugin::class.java.getDeclaredField("__filename")
                    .apply { isAccessible = true }
                    .get(this) as? String
            }.getOrNull()

            val shouldRemove: (MainAPI) -> Boolean = { api ->
                api !is MovieFoxProvider && (
                    api !in externalSnapshot ||
                        api.sourcePlugin.isNullOrBlank() ||
                        (!myPluginFile.isNullOrBlank() && api.sourcePlugin == myPluginFile) ||
                        isBundledClassLoader(api.javaClass.classLoader, myLoader)
                    )
            }

            val removed = mutableSetOf<MainAPI>()
            readInternalLists().forEach { list ->
                synchronized(list) {
                    val stray = list.filter(shouldRemove)
                    if (stray.isNotEmpty()) {
                        removed.addAll(stray)
                        list.removeAll(stray.toSet())
                    }
                }
            }

            runCatching {
                val mapField = APIHolder::class.java.declaredFields.firstOrNull {
                    it.name == "apiMap" || MutableMap::class.java.isAssignableFrom(it.type)
                }?.apply { isAccessible = true }
                @Suppress("UNCHECKED_CAST")
                val apiMap = mapField?.get(APIHolder) as? MutableMap<String, MainAPI>
                if (apiMap != null) {
                    synchronized(apiMap) {
                        apiMap.entries.removeAll { shouldRemove(it.value) }
                    }
                }
            }

            val removeMapping = APIHolder::class.java.methods.firstOrNull {
                it.name == "removePluginMapping" && it.parameterTypes.size == 1
            }
            removed.forEach { stray ->
                runCatching { removeMapping?.invoke(APIHolder, stray) }
            }
        }
    }

    override fun load(context: Context) {
        // Jo external plugins (jaise Anime / KDrama) user ne alag se install kiye hain unhe safe rakhein
        val externalSnapshot = HashSet<MainAPI>().apply {
            readInternalLists().forEach { list ->
                synchronized(list) { addAll(list) }
            }
        }

        MovieFoxSettingsDialog.bindContext(context)
        MovieFoxCs3Bridge.bind(context)
        openSettings = { ctx: Context ->
            MovieFoxSettingsDialog.show(ctx)
        }

        MovieFoxCs3Bridge.extractors().forEach { registerExtractorAPI(it) }

        // CloudStream ke main source picker mein SIRF MovieFox register karein
        registerMainAPI(MovieFoxProvider())

        // Base & Google Drive / Gofile / Driveleech Extractors
        registerExtractorAPI(MovieFoxMasterHost())
        registerExtractorAPI(MovieFoxFibwatchExtractor())
        registerExtractorAPI(MovieFoxXpassExtractor())
        registerExtractorAPI(MovieFoxCtgExtractor())
        registerExtractorAPI(BaseJWPExtractor())
        registerExtractorAPI(GDriveExtractor())
        registerExtractorAPI(Gofile())
        registerExtractorAPI(Driveleech())
        registerExtractorAPI(Driveseed())
        registerExtractorAPI(MovieFoxDriveleechNet())
        registerExtractorAPI(MovieFoxDriveleechPro())
        registerExtractorAPI(MovieFoxVideoSeed())
        registerExtractorAPI(MovieFoxHubstreamDad())
        registerExtractorAPI(MovieFoxHubCloudMov())

        // StreamTape & Mirrors
        registerExtractorAPI(StreamTapeExtractor())
        registerExtractorAPI(StreamTapeToExtractor())
        registerExtractorAPI(StreamTapeNetExtractor())
        registerExtractorAPI(StreamTapeXyzExtractor())
        registerExtractorAPI(ShaveTapeExtractor())
        registerExtractorAPI(StrCloudExtractor())
        registerExtractorAPI(StrTapeTechExtractor())
        registerExtractorAPI(StapeFunExtractor())

        // Voe & Mirrors
        registerExtractorAPI(VoeExtractor())
        registerExtractorAPI(VoeToExtractor())
        registerExtractorAPI(VoeCoExtractor())

        // Pixeldrain
        registerExtractorAPI(PixeldrainExtractor())
        registerExtractorAPI(PixeldrainDevExtractor())
        registerExtractorAPI(KatPixelDrainExtractor())

        // JWP / Worker / Embed Extractors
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

        // HubCloud / VCloud / GDFlix / Buzz / HBPlay / GoFlix Extractors
        registerExtractorAPI(KatFastDlServer())
        registerExtractorAPI(KatHubCloudExtractor())
        registerExtractorAPI(VCloud())
        registerExtractorAPI(HubCloudDrive())
        registerExtractorAPI(HubCloudClub())
        registerExtractorAPI(HubCloudOne())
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
        registerExtractorAPI(KatHBPlayExtractor())
        registerExtractorAPI(KatFuckingFastExtractor())
        registerExtractorAPI(KatGoFlixExtractor())

        // CineStream Extractors
        registerExtractorAPI(Videostr())
        registerExtractorAPI(Streameeeeee())
        registerExtractorAPI(Wootly())
        registerExtractorAPI(Linksmod())
        registerExtractorAPI(HdStream4u())
        registerExtractorAPI(Otakuvid())
        registerExtractorAPI(Otakuhg())
        registerExtractorAPI(Minochinos())
        registerExtractorAPI(Hubstream())
        registerExtractorAPI(Hblinks())
        registerExtractorAPI(Hubdrive())
        registerExtractorAPI(Howblogs())
        registerExtractorAPI(FlixCloud())
        registerExtractorAPI(Asianload())
        registerExtractorAPI(Embedload())
        registerExtractorAPI(VibePlayer())
        registerExtractorAPI(Vivibebe())
        registerExtractorAPI(Bibiemb())
        registerExtractorAPI(Playmogo())
        registerExtractorAPI(PpzjYoutube())
        registerExtractorAPI(MegaPlay())
        registerExtractorAPI(Vidwish())
        registerExtractorAPI(Vidtube())
        registerExtractorAPI(Modiplay())
        registerExtractorAPI(Iqsmartgames())

        // Bundled payload DEXs se register hue extra MainAPIs ko turant aur lazy-load par hatayein
        purgeExtraMainApis(externalSnapshot)
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post { purgeExtraMainApis(externalSnapshot) }
        mainHandler.postDelayed({ purgeExtraMainApis(externalSnapshot) }, 1000L)
        mainHandler.postDelayed({ purgeExtraMainApis(externalSnapshot) }, 3000L)
    }
}

