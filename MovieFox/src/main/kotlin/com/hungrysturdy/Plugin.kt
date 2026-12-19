package com.hungrysturdy

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import java.util.concurrent.atomic.AtomicBoolean

@CloudstreamPlugin
class MovieFoxPlugin : Plugin() {

    companion object {
        private val lifecycleHooked = AtomicBoolean(false)
        private var foregroundActivity = java.lang.ref.WeakReference<Activity>(null)
    }

    init {
        openSettings = { ctx: Context ->
            showSupportSettings(ctx)
        }
    }

    private fun showSupportSettings(ctx: Context) {
        Handler(Looper.getMainLooper()).post {
            var current: Context? = ctx
            var host: Activity? = null
            repeat(16) {
                if (current is Activity) host = current as? Activity
                val wrapper = current as? android.content.ContextWrapper
                val next = wrapper?.baseContext
                current = if (host != null || next === current) null else next
            }
            val activity = host ?: foregroundActivity.get()
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                runCatching {
                    android.widget.Toast.makeText(ctx, "MovieFox settings require an active Android screen.", android.widget.Toast.LENGTH_SHORT).show()
                }
                return@post
            }
            runCatching { MovieFoxSettingsDialog.show(activity) }.onFailure {
                android.util.Log.e("MovieFox", "Unable to open settings", it)
                runCatching {
                    android.widget.Toast.makeText(activity, "Could not open MovieFox settings.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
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

    private fun readInternalLists(): List<List<*>> {
        val lists = mutableListOf<List<*>>(APIHolder.apis)
        runCatching {
            APIHolder::class.java.declaredFields.forEach { field ->
                runCatching {
                    field.isAccessible = true
                    val candidate = field.get(APIHolder) as? List<*>
                    if (candidate != null && lists.none { it === candidate }) {
                        lists.add(candidate)
                    }
                }
            }
        }
        return lists
    }

    private fun removeFromListCompat(targetList: Any, toDrop: Set<MainAPI>) {
        if (toDrop.isEmpty()) return
        val cls = targetList.javaClass
        val removeAllMethod = cls.methods.firstOrNull {
            it.name == "removeAll" && it.parameterTypes.size == 1 &&
                Collection::class.java.isAssignableFrom(it.parameterTypes[0])
        }
        if (removeAllMethod != null && runCatching { removeAllMethod.invoke(targetList, toDrop) }.isSuccess) {
            return
        }
        val removeOneMethod = cls.methods.firstOrNull {
            it.name == "remove" && it.parameterTypes.size == 1
        }
        if (removeOneMethod != null) {
            toDrop.forEach { item ->
                runCatching { removeOneMethod.invoke(targetList, item) }
            }
        }
    }

    private fun purgeExtraMainApis() {
        runCatching {
            val myLoader = this.javaClass.classLoader
            val allLists = readInternalLists()

            // CloudStream sets sourcePlugin on MovieFoxProvider right after Plugin.load() returns.
            // Reading it directly from the registered MovieFoxProvider matches ALL @CloudstreamPlugin
            // classes bundled inside the same MovieFox.cs3 archive (whether loaded before or after us).
            val movieFoxSourcePlugin = allLists
                .flatMap { it.filterIsInstance<MainAPI>() }
                .firstOrNull { it is MovieFoxProvider }
                ?.sourcePlugin
                ?.takeIf { it.isNotBlank() }
                ?: runCatching {
                    Plugin::class.java.getDeclaredField("__filename")
                        .apply { isAccessible = true }
                        .get(this) as? String
                }.getOrNull()?.takeIf { it.isNotBlank() }

            val shouldRemove: (MainAPI) -> Boolean = { api ->
                if (api is MovieFoxProvider) {
                    false
                } else {
                    val src = api.sourcePlugin
                    (!movieFoxSourcePlugin.isNullOrBlank() && src == movieFoxSourcePlugin) ||
                        isBundledClassLoader(api.javaClass.classLoader, myLoader)
                }
            }

            val removed = mutableSetOf<MainAPI>()
            allLists.forEach { list ->
                val stray = list.filterIsInstance<MainAPI>().filter(shouldRemove)
                if (stray.isNotEmpty()) {
                    removed.addAll(stray)
                    removeFromListCompat(list, stray.toSet())
                }
            }

            runCatching {
                APIHolder::class.java.declaredFields.forEach { field ->
                    if (MutableMap::class.java.isAssignableFrom(field.type)) {
                        field.isAccessible = true
                        @Suppress("UNCHECKED_CAST")
                        val apiMap = field.get(APIHolder) as? MutableMap<Any?, Any?>
                        if (apiMap != null) {
                            synchronized(apiMap) {
                                val keysToDrop = apiMap.entries
                                    .filter { (it.value as? MainAPI)?.let(shouldRemove) == true }
                                    .map { it.key }
                                keysToDrop.forEach { apiMap.remove(it) }
                            }
                        }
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

    private fun installLifecycleGuard(context: Context) {
        val app = context.applicationContext as? Application ?: return
        if (!lifecycleHooked.compareAndSet(false, true)) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                purgeExtraMainApis()
            }
            override fun onActivityStarted(activity: Activity) {
                purgeExtraMainApis()
            }
            override fun onActivityResumed(activity: Activity) {
                foregroundActivity = java.lang.ref.WeakReference(activity)
                purgeExtraMainApis()
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                if (foregroundActivity.get() === activity) foregroundActivity.clear()
            }
        })
    }

    override fun load(context: Context) {
        com.hungrysturdy.support.CommunitySupport.install(context, "MovieFox")
        MovieFoxSettingsDialog.bindContext(context)
        MovieFoxCs3Bridge.bind(context)
        openSettings = { ctx: Context ->
            showSupportSettings(ctx)
        }

        MovieFoxCs3Bridge.extractors().forEach { registerExtractorAPI(it) }

        // One MovieFox MainAPI; supplied providers are resolved inside its server list.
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

        // Immediately and post-load purge any bundled MainAPIs from MovieFox.cs3
        // BEFORE the user even opens the source picker for the first time.
        installLifecycleGuard(context)
        purgeExtraMainApis()
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post { purgeExtraMainApis() }
        mainHandler.postDelayed({ purgeExtraMainApis() }, 100L)
        mainHandler.postDelayed({ purgeExtraMainApis() }, 500L)
        mainHandler.postDelayed({ purgeExtraMainApis() }, 1500L)
        mainHandler.postDelayed({ purgeExtraMainApis() }, 3500L)
    }
}
