
package com.hungrysturdy

import android.content.Context
import android.util.Base64
import android.util.Log
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uSearchPage(
    val ok: Boolean? = false,
    val items: List<P4uSearchItem> = emptyList(),
    val found: Int? = 0,
    val page: Int? = 1,
    val pages: Int? = 1
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uSearchItem(
    val id: Int? = null,
    val title: String? = null,
    val imdb_id: String? = null,
    val year: String? = null,
    val overview: String? = null,
    val poster_url: String? = null,
    val backdrop: String? = null,
    val media_type: String? = null,
    val watch: String? = null,
    val quality: String? = null,
    val age_rating: String? = null,
    val langs: List<String>? = null,
    val genre_names: List<String>? = null,
    val runtime_minutes: Int? = null,
    val series_badge: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uPlayPayload(
    val ok: Boolean? = false,
    val item: P4uPlayItem? = null,
    val streams: List<P4uPlayStream> = emptyList()
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uPlayItem(
    val viewkey: String? = null,
    val title: String? = null,
    val overview: String? = null,
    val release_date: String? = null,
    val runtime_minutes: Int? = null,
    val poster_url: String? = null,
    val cover_url: String? = null,
    val tags: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val cast: List<P4uPerson>? = null,
    val directors: List<P4uPerson>? = null,
    val trailer_key: String? = null,
    val languages: List<P4uAudioLang>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uPerson(
    val name: String? = null,
    val character: String? = null,
    val profile: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uPlayStream(
    val id: Long? = null,
    val label: String? = null,
    val m3u8_url: String? = null,
    val m3u8_path: String? = null,
    val domain_name: String? = null,
    val languages: List<P4uAudioLang>? = null,
    val qualities: List<P4uStreamQuality>? = null,
    val print_name: String? = null,
    val has_imax: Boolean? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uAudioLang(
    val code: String? = null,
    val name: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uStreamQuality(
    val slug: String? = null,
    val label: String? = null,
    val height: Int? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uSeriesPayload(
    val key: String? = null,
    val imdb_id: String? = null,
    val title: String? = null,
    val overview: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val seasons: Map<String, P4uSeasonInfo> = emptyMap()
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uSeasonInfo(
    val number: Int? = null,
    val name: String? = null,
    val year: Int? = null,
    val completed: Boolean? = null,
    val poster: String? = null,
    val episodes: Map<String, P4uEpisodeInfo> = emptyMap()
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uEpisodeInfo(
    val number: Int? = null,
    val title: String? = null,
    val runtime: Int? = null,
    val overview: String? = null,
    val still: String? = null,
    val hls: String? = null,
    val m3u8_url: String? = null,
    val watch: String? = null,
    val viewkey: String? = null,
    val url: String? = null,
    val languages: List<P4uAudioLang>? = null,
    val qualities: List<P4uStreamQuality>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class AwZephyrixVideo(
    @JsonProperty("videoSource") val videoSource: String? = null,
    @JsonProperty("securedLink") val securedLink: String? = null
)

class MovieFoxProvider : MainAPI() {

    companion object {
        private const val PREFS_LANG_NAME = "moviefox_lang_filter_v1"
        private const val KEY_LANG_FILTER = "mf_selected_lang_filter"

        val SUPPORTED_LANGUAGE_FILTERS = listOf(
            "ALL", "HI", "EN",
            "SOUTH", "TA", "TE", "ML", "KN", "PA", "BN", "MR",
            "ASIAN", "KO", "JA", "ZH",
            "ES", "FR", "TR", "OTHER"
        )

        @Volatile
        private var cachedLangFilter: String? = null

        private val subtitleSessionCache = ConcurrentHashMap<String, CopyOnWriteArrayList<SubtitleFile>>()

        fun getPreferredLanguage(ctx: Context?): String {
            cachedLangFilter?.let { return it }
            val c = ctx ?: MovieFoxSettingsDialog.currentContext() ?: CloudStreamApp.context ?: return "ALL"
            val raw = runCatching {
                c.getSharedPreferences(PREFS_LANG_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_LANG_FILTER, "ALL")
            }.getOrNull()?.uppercase(Locale.getDefault()) ?: "ALL"
            val valid = if (raw in SUPPORTED_LANGUAGE_FILTERS) raw else "ALL"
            cachedLangFilter = valid
            return valid
        }

        fun setPreferredLanguage(ctx: Context?, langCode: String) {
            val upper = langCode.trim().uppercase(Locale.getDefault())
            val valid = if (upper in SUPPORTED_LANGUAGE_FILTERS) upper else "ALL"
            cachedLangFilter = valid
            val c = ctx ?: MovieFoxSettingsDialog.currentContext() ?: CloudStreamApp.context ?: return
            runCatching {
                c.getSharedPreferences(PREFS_LANG_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LANG_FILTER, valid)
                    .apply()
            }
        }

        fun clearSubtitleCache() {
            subtitleSessionCache.clear()
        }
    }

    override var mainUrl = "https://moviefox.pro"
    override var name = "MovieFox"
    override var lang = "hi"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val instantLinkLoading = true

    /** Host UI can call this to preserve the original URL while opening MX/VLC. */
    fun openPreferredPlayer(context: Context, url: String, headers: Map<String, String> = emptyMap()) {
        MovieFoxPlayerRouter.launch(context, MovieFoxSettingsDialog.getPreferredPlayer(context), url, headers)
    }

    private fun isBundledPluginClassLoader(loader: ClassLoader?, selfLoader: ClassLoader?): Boolean {
        var cur = loader
        while (cur != null) {
            if (cur == selfLoader) return true
            cur = cur.parent
        }
        return false
    }

    private fun removeMainApisCompat(targetList: Any, toDrop: Set<MainAPI>) {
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

    private fun purgeExtraBundledMainApis() {
        runCatching {
            val selfLoader = this.javaClass.classLoader
            val selfPlugin = this.sourcePlugin
            val shouldRemove: (MainAPI) -> Boolean = { api ->
                api !== this && api !is MovieFoxProvider && (
                    isBundledPluginClassLoader(api.javaClass.classLoader, selfLoader) ||
                        (!selfPlugin.isNullOrBlank() && api.sourcePlugin == selfPlugin)
                    )
            }

            val lists = mutableListOf<List<*>>(APIHolder.apis)
            APIHolder::class.java.declaredFields.forEach { field ->
                runCatching {
                    field.isAccessible = true
                    val candidate = field.get(APIHolder) as? List<*>
                    if (candidate != null && lists.none { it === candidate }) {
                        lists.add(candidate)
                    }
                }
            }

            val removed = mutableSetOf<MainAPI>()
            lists.forEach { list ->
                val stray = list.filterIsInstance<MainAPI>().filter(shouldRemove)
                if (stray.isNotEmpty()) {
                    removed.addAll(stray)
                    removeMainApisCompat(list, stray.toSet())
                }
            }

            APIHolder::class.java.declaredFields.forEach { field ->
                runCatching {
                    if (MutableMap::class.java.isAssignableFrom(field.type)) {
                        field.isAccessible = true
                        @Suppress("UNCHECKED_CAST")
                        val map = field.get(APIHolder) as? MutableMap<Any?, Any?>
                        if (map != null) {
                            synchronized(map) {
                                val keysToDrop = map.entries
                                    .filter { (it.value as? MainAPI)?.let(shouldRemove) == true }
                                    .map { it.key }
                                keysToDrop.forEach { map.remove(it) }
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

    init {
        runCatching {
            val dispatcher = app.baseClient.dispatcher
            if (dispatcher.maxRequestsPerHost < 60) dispatcher.maxRequestsPerHost = 60
            if (dispatcher.maxRequests < 240) dispatcher.maxRequests = 240
        }
        purgeExtraBundledMainApis()
        runCatching {
            val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
            mainHandler.post { purgeExtraBundledMainApis() }
            mainHandler.postDelayed({ purgeExtraBundledMainApis() }, 600L)
            mainHandler.postDelayed({ purgeExtraBundledMainApis() }, 2000L)
        }
    }

    private val logTag = "MovieFoxProvider"
    private val effectiveUa: String
        get() = MovieFoxSettingsDialog.CF_BYPASS_UA

    private val tmdbApiKey = "b030404650f279792a8d3287232358e3"
    private val tmdbBaseUrl = "https://api.themoviedb.org/3"

    // CineStream endpoints
    private val csMultiDecryptApi = "https://enc-dec.app/api"
    private val csVideasyApi = "https://api.speedracelight.com"
    private val csHexaApi = "https://theemoviedb.hexa.su"
    private val csVidzeeApi = "https://player.vidzee.wtf"
    private val csVidfastApi = "https://vidfast.vc"
    private val csCinejoyApi = "https://api.shegu.st"
    private val csCinejoyBaseApi = "https://cinejoy.to"
    private val csKisskhApi = "https://kisskh.nl"

    // Website rows imported from providers.json. They are opt-in catalog
    // entries; when enabled, use the same bounded generic resolver as the
    // native mirror sites instead of creating another plugin.
    private val jsonGenericServerKeys = setOf(
        "json_topmovies", "json_uhdmovies", "json_hdhub4u", "json_katmovieshd",
        "json_nfmirror", "json_rivestream", "json_kisskh", "json_filmyfly",
        "json_kmmovies", "json_desiremovies", "json_allmovieshub", "json_dramafull",
        "json_yomovies", "json_filmyclub", "json_zeefliz", "json_vegamovies",
        "json_joya9tv", "json_cinemaluxe", "json_srmovies", "json_movies4u2",
        "json_tokyoinsider", "json_watchulz", "json_kissanime", "json_theanimeworld",
        "json_moviebox", "json_xdmovies", "json_hianime", "json_lux", "json_movieshub",
        "json_moviezwap", "json_tamilmv", "json_tamilblasters", "json_filmyzilla",
        "filmseli", "hdmoviestime", "kdhindidubbed", "kdramasmaza", "yodesitv", "desiserials",
        "sonyliv", "hotstarmirror"
    )
    private val csAnimesaltApi = "https://animesalt.cx"
    private val csToonstreamApi = "https://toonstream.us"
    private val csWyzieSubsApi = "https://sub.wyzie.io"
    private val csUrlsJsonUrl = "https://raw.githubusercontent.com/SaurabhKaperwan/Utils/refs/heads/main/urls.json"

    private val cfMutexMap = ConcurrentHashMap<String, Mutex>()
    private val cfKillerMap = ConcurrentHashMap<String, CloudflareKiller>()
    private val cfServerKeys = setOf(
        "hindmoviez", "skymovies", "mlsbd", "zinkmovies", "zeefliz4k", "cinevood",
        "hdhub4u", "4khdhub", "vegamovies", "bollyflix", "themoviesflix", "prmovies",
        "moviesdrive", "movies4u", "uhdmovies", "moviesmod", "dramaverse", "katdrama",
        "filmseli", "hdmoviestime", "kdhindidubbed", "kdramasmaza", "yodesitv", "desiserials",
        "sonyliv", "hotstarmirror",
        "animeworld", "toonstream", "animesalt", "hindidrama", "sflix", "play4u"
    )

    // The smali providers use user-facing names that differ from the bundled
    // StreamPlay/StreamHubOne registry keys. Keep the bridge keys internal so
    // the UI can expose the exact provider names without duplicating payloads.
    private val smaliBridgeKeys = mapOf(
        "multimovies" to "cs3_multimovies",
        "allmovieland" to "cs3_allmovieland",
        "netflixmirror" to "cs3_netmirror_pro",
        "netmirror" to "cs3_netmirror",
        "movy" to "cs3_movy",
        "primevideo" to "cs3_primevideo",
        "dudefilms" to "cs3_dudefilms",
        "disneyplus" to "cs3_disney_studio",
        "kmmovies" to "cs3_kmmovies",
        "movieshunt" to "cs3_movieshunt",
        "cinevood" to "cs3_cinevood",
        "cinevood2" to "cinevoodmirror",
        "animedubhindi" to "cs3_animedubhindi",
        "castle" to "castletv",
        "moviebox" to "movieboxnative"
    )

    // Server 1: Prmovies Mirrors
    private val prmoviesMirrors = listOf(
        "https://prmovies.press",
        "https://prmovies.style",
        "https://prmovies.mba"
    )
    @Volatile
    private var activePrmoviesBase = "https://prmovies.press"

    // Server 2: DramaVerse
    private val dramaVerseBase = "https://mydverse.com"
    private val xcloudReferer = "https://xcloud.tattoo/"
    private val xcloudStreamReferer = "https://stream.xcloud1.lol/"

    // Server 3: HindiDrama
    private val hindiDramaBase = "https://hindidrama.net"

    // Server 4: KatDrama
    private val katDramaBase = "https://katdrama.org"

    // Server 5: Sflix
    private val sflixDomains = listOf(
        "https://sflix.film",
        "https://h5-api.aoneroom.com"
    )
    private val sflixPlayerUrl = "https://mzfi.me"
    private val sflixSecretB64 = "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw=="
    private val sflixCookies =
        "sflix_i18n_lang=en; _ga=GA1.1.622965780.1794742147; " +
            "sflix_token=%22eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1aWQiOjE5NjY4NTU1NTcyNzgwNjIyNzYsImF0cCI6MywiZXh0IjoiMTc5NDc0MjE0NyIsImV4cCI6MTgwMjUxODE0NywiaWF0IjoxNzk0NzQxODQ3fQ.8aOIckQOSKyISQdl85SAJvuMlhXfWodHmcPOIvlg0pM%22"

    // Server 6: Play4u
    @Volatile
    private var activePlay4uBase = "https://play4u.org"
    private val p4uSealPrefix = "pa!~"
    private val p4uDefaultSealKey = "pa4u-stream-seal-v1"
    private val p4uSealKeyRegex = Regex("""window\.__PA_SEAL_KEY__\s*=\s*"([^"]*)"""")
    private val p4uUa =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36"

    // Server 7: AnimeWorldIndia
    @Volatile
    private var activeAnimeWorldBase = "https://watchanimeworld.top"
    private val awBrowserUa =
        "Mozilla/5.0 (Linux; Android 13; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    // Server 8: TheMoviesFlix
    private val tmfFallbackDomains = listOf(
        "https://themoviesflix.talk",
        "https://moviesflixpro.co.in",
        "https://moviesflixhd.buzz",
        "https://themoviesflix.eat",
        "https://themoviesflix.xin"
    )
    @Volatile
    private var activeTmfBase = "https://themoviesflix.talk"
    private val tmfDesktopUa =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private val tmfDriveCache = ConcurrentHashMap<String, Pair<Long, TmfDriveData?>>()
    private val tmfDriveMutex = Mutex()
    private val tmfPackRegex = Regex("""(?i)\b(zip|rar|7z|batch)\b""")
    private val tmfFilePressIdRegex = Regex("""/file/([a-f0-9]{16,40})""")

    // Server 9: VegaMovies
    private val vegaFallbackDomains = listOf(
        "https://vegamovies26.co.in",
        "https://vegamoviespro.me",
        "https://1vegamovie.com.in",
        "https://vegamoviez.cv",
        "https://vegamovis.co",
        "https://vegamoviea.in",
        "https://vegamovies13.shop",
        "https://vegamoviies.trade",
        "https://vegamovies11.in"
    )
    @Volatile
    private var activeVegaBase = "https://vegamovies26.co.in"

    // Server 10: BollyFlix
    private val bollyFlixFallbackDomains = listOf(
        "https://bollyflix3.asia",
        "https://bollymasala.biz",
        "https://new1.bollyflix.tours",
        "https://bollyflix.frl"
    )
    @Volatile
    private var activeBollyFlixBase = "https://bollyflix3.asia"

    private val firebaseDomainsCache = ConcurrentHashMap<String, String>()
    private val csDynamicUrlsCache = ConcurrentHashMap<String, String>()
    @Volatile
    private var lastFirebaseFetchMs = 0L
    @Volatile
    private var lastCsUrlsFetchMs = 0L
    private val firebaseMutex = Mutex()
    private val csUrlsMutex = Mutex()

    private val random = SecureRandom()
    private val sflixDeviceId: String by lazy {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        bytes.joinToString("") { String.format("%02x", it) }
    }

    private val titleStopWords = setOf(
        "the", "a", "an", "of", "in", "on", "at", "to", "for", "and", "or", "is", "are", "with", "by"
    )

    private val fastLowBufferKeys = setOf(
        "castle", "play4u", "moviebox", "4khdhub", "hdhub4u", "vegamovies", "movies4u", "moviesdrive",
        "multimovies", "movy", "netflixmirror", "netmirror", "primevideo", "dudefilms"
    )

    // Anime-only CS3 backends are deliberately not probed for normal movies or
    // western/Indian series.  Running them for every title was the main source
    // of the user's `links=0` noise and 25-second timeout wall.
    private val animeOnlyServerKeys = setOf(
        "anivortex", "animeworld", "animesalt", "toonstream", "animedubhindi",
        "cs3_hianime", "cs3_animetosho", "cs3_reanime", "cs3_animex", "cs3_kickass",
        "cs3_animepahe", "cs3_anichi", "cs3_anikage", "cs3_anilight", "cs3_anikoto",
        "cs3_tokyoinsider", "cs3_anizone", "cs3_miruro", "cs3_anisuge", "cs3_aniwaves",
        "cs3_enma", "cs3_animo", "cs3_anidap", "cs3_anidao", "cs3_anichan", "cs3_kyren",
        "cs3_anipm", "cs3_anistream", "cs3_justanime", "cs3_just4anime", "cs3_animekizz", "cs3_onetouchtv",
        "cs3_animevilla", "cs3_animedubhindi", "cs3_animeworld", "cs3_animesalt",
        "cs3_wyziesubs", "cs3_stremiosubs"
    )

    private fun isAnimeOnlyServer(key: String): Boolean = key.lowercase(Locale.US) in animeOnlyServerKeys

    // Cross-row deduplication caches so NO duplicate poster or duplicate title repeats across home categories
    private val homeSessionSeenIds = ConcurrentHashMap.newKeySet<String>()
    private val homeSessionSeenPosters = ConcurrentHashMap.newKeySet<String>()
    private val homeSessionSeenTitles = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var homeSessionResetMs = 0L

    private data class LiveTvChannel(
        val name: String,
        val logo: String,
        val streamUrl: String,
        val group: String
    )

    private val cachedLiveChannels = CopyOnWriteArrayList<LiveTvChannel>()
    @Volatile
    private var lastLiveTvFetchMs = 0L
    private val liveTvMutex = Mutex()

    private val fallbackIndianLiveChannels = listOf(
        LiveTvChannel("DD National", "https://upload.wikimedia.org/wikipedia/en/thumb/5/59/Doordarshan_Logo.svg/320px-Doordarshan_Logo.svg.png", "https://d3eyhgoylams0m.cloudfront.net/v1/master/93ce20f0f52760bf38be911ff4c91ed02aa2fd92/ed7bd2c7-8d10-4051-b397-2f6b90f99acb/0abb9104-68c0-4a8e-a178-845f39f31d21/0/index.m3u8", "Indian Entertainment"),
        LiveTvChannel("DD News", "https://upload.wikimedia.org/wikipedia/commons/thumb/3/3c/DD_News_logo.svg/320px-DD_News_logo.svg.png", "https://d3eyhgoylams0m.cloudfront.net/v1/master/93ce20f0f52760bf38be911ff4c91ed02aa2fd92/ed7bd2c7-8d10-4051-b397-2f6b90f99acb/5234822b-1e91-4510-a041-b983861a5b9c/0/index.m3u8", "Indian News"),
        LiveTvChannel("Aaj Tak Live", "https://upload.wikimedia.org/wikipedia/commons/thumb/2/28/Aaj_tak_logo.png/320px-Aaj_tak_logo.png", "https://aajtaklive-amd.akamaized.net/hls/live/2014416/aajtak/aajtaklive/live_720p/chunks.m3u8", "Indian News"),
        LiveTvChannel("ABP News Live", "https://upload.wikimedia.org/wikipedia/commons/thumb/4/48/ABP_News_logo.svg/320px-ABP_News_logo.svg.png", "https://abplivetv.akamaized.net/hls/live/2043010/hindi/master.m3u8", "Indian News"),
        LiveTvChannel("NDTV India", "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c5/NDTV_logo.svg/320px-NDTV_logo.svg.png", "https://ndtvindiaelemarchana.akamaized.net/hls/live/2003679/ndtvindia/master.m3u8", "Indian News"),
        LiveTvChannel("India TV", "https://upload.wikimedia.org/wikipedia/commons/thumb/3/30/India_TV_logo.svg/320px-India_TV_logo.svg.png", "https://pl-indiatvnews.akamaized.net/out/v1/db79179b608641ceaa5a4d0dd0dca8da/index.m3u8", "Indian News"),
        LiveTvChannel("9XM Music", "https://upload.wikimedia.org/wikipedia/en/thumb/0/08/9XM_logo.svg/320px-9XM_logo.svg.png", "https://d2q8p4pe5spbak.cloudfront.net/bpk-tv/9XM/9XM.isml/index.m3u8", "Indian Music"),
        LiveTvChannel("B4U Movies", "https://upload.wikimedia.org/wikipedia/en/thumb/5/5d/B4U_Movies_logo.png/320px-B4U_Movies_logo.png", "https://cdnb4u.wiseplayout.com/B4U_Movies/master.m3u8", "Indian Movies"),
        LiveTvChannel("B4U Music", "https://upload.wikimedia.org/wikipedia/en/thumb/6/63/B4U_Music_logo.png/320px-B4U_Music_logo.png", "https://cdnb4u.wiseplayout.com/B4U_Music/master.m3u8", "Indian Music")
    )

    private suspend fun fetchIndianLiveTvChannels(): List<LiveTvChannel> {
        val now = System.currentTimeMillis()
        if (cachedLiveChannels.isNotEmpty() && now - lastLiveTvFetchMs < 30 * 60 * 1000L) {
            return cachedLiveChannels.toList()
        }
        return liveTvMutex.withLock {
            if (cachedLiveChannels.isNotEmpty() && System.currentTimeMillis() - lastLiveTvFetchMs < 30 * 60 * 1000L) {
                return@withLock cachedLiveChannels.toList()
            }
            val parsed = mutableListOf<LiveTvChannel>()
            val seenNames = HashSet<String>()
            val seenLogos = HashSet<String>()
            val seenUrls = HashSet<String>()

            val rawM3u = safeGetText(
                "https://iptv-org.github.io/iptv/countries/in.m3u",
                timeoutSec = currentTimeoutSec(12L),
                retries = 1,
                sourceTag = "LiveTV"
            ).orEmpty()

            if (rawM3u.contains("#EXTINF")) {
                val lines = rawM3u.lines()
                var pendingName = ""
                var pendingLogo = ""
                var pendingGroup = "Indian Live TV"
                for (rawLine in lines) {
                    val line = rawLine.trim()
                    if (line.isBlank()) continue
                    if (line.startsWith("#EXTINF")) {
                        pendingLogo = Regex("""tvg-logo="([^"]+)"""").find(line)?.groupValues?.get(1)?.trim().orEmpty()
                        pendingGroup = Regex("""group-title="([^"]+)"""").find(line)?.groupValues?.get(1)?.trim().orEmpty().ifBlank { "Indian Live TV" }
                        pendingName = line.substringAfterLast(",").replace(Regex("""\s*\(\d+p\)\s*"""), "").replace(Regex("""\s*\[.*?\]\s*"""), "").trim()
                    } else if (!line.startsWith("#") && line.startsWith("http")) {
                        val normName = normalizeTitleKey(pendingName)
                        val lowLogo = pendingLogo.lowercase(Locale.US)
                        val okLogo = pendingLogo.startsWith("https://") && !lowLogo.endsWith(".svg")
                        val okStream = line.contains(".m3u8", true) || line.contains("live", true)
                        if (pendingName.isNotBlank() && okLogo && okStream &&
                            seenNames.add(normName) && seenLogos.add(lowLogo) && seenUrls.add(line)
                        ) {
                            parsed.add(LiveTvChannel(pendingName, pendingLogo, line, pendingGroup))
                        }
                        pendingName = ""
                        pendingLogo = ""
                    }
                }
            }

            // Priority sort: Entertainment / Movies / Sports / Music / News first
            val priorityKeywords = listOf(
                "aaj tak", "abp", "ndtv", "india tv", "zee", "sony", "star", "colors", "dd ",
                "b4u", "9xm", "mastiii", "sun", "shemaroo", "dangal", "goldmines", "republic", "news18", "sports"
            )
            val sorted = parsed.sortedByDescending { ch ->
                val low = "${ch.name} ${ch.group}".lowercase(Locale.US)
                var score = 0
                if (priorityKeywords.any { low.contains(it) }) score += 10
                if (low.contains("entertainment") || low.contains("movies") || low.contains("music") || low.contains("sports")) score += 5
                if (low.contains("news")) score += 3
                score
            }

            val finalChannels = sorted.ifEmpty { fallbackIndianLiveChannels }
            cachedLiveChannels.clear()
            cachedLiveChannels.addAll(finalChannels)
            lastLiveTvFetchMs = System.currentTimeMillis()
            finalChannels
        }
    }

    private suspend fun fetchIndianLiveTvHomeItems(page: Int): List<SearchResponse> {
        val all = fetchIndianLiveTvChannels()
        val pageSize = 24
        val fromIdx = (page - 1) * pageSize
        if (fromIdx >= all.size) return emptyList()
        val slice = all.subList(fromIdx, minOf(fromIdx + pageSize, all.size))
        return slice.map { ch ->
            val payload = JSONObject()
                .put("n", ch.name)
                .put("l", ch.logo)
                .put("u", ch.streamUrl)
                .put("g", ch.group)
                .toString()
            val encoded = Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)
            newMovieSearchResponse(ch.name, "$mainUrl/live/ch?d=$encoded", TvType.Live) {
                this.posterUrl = ch.logo
            }
        }
    }

    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AsianDrama,
        TvType.Live
    )

    override val mainPage
        get() = mainPageOf(*MovieFoxSettingsDialog.getHomeSections(ctxOrNull())
            .map { (path, title) -> "$mainUrl$path" to title }
            .toTypedArray())

    private val ignoredLinkTexts = setOf(
        "where to watch", "more info", "watch now", "view all",
        "play", "play now", "trailer", "all options", "go home", "search"
    )

    private fun ctxOrNull(): Context? =
        MovieFoxSettingsDialog.currentContext() ?: CloudStreamApp.context

    // =========================================================================
    // Settings-Synced Helpers: Poster Quality/Provider, Link Style, Subtitles
    // =========================================================================
    private fun currentTmdbPosterBase(): String {
        val qual = ctxOrNull()?.let { MovieFoxSettingsDialog.getPosterQuality(it) } ?: "High (w780)"
        val sizeSlug = when {
            qual.contains("w342", true) || qual.startsWith("Low", true) -> "w342"
            qual.contains("w500", true) || qual.startsWith("Medium", true) -> "w500"
            qual.contains("Original", true) -> "original"
            else -> "w780"
        }
        return "https://image.tmdb.org/t/p/$sizeSlug"
    }

    private fun currentTmdbBackdropBase(): String {
        val qual = ctxOrNull()?.let { MovieFoxSettingsDialog.getPosterQuality(it) } ?: "High (w780)"
        val sizeSlug = when {
            qual.contains("w342", true) || qual.startsWith("Low", true) -> "w780"
            qual.contains("Original", true) -> "original"
            else -> "w1280"
        }
        return "https://image.tmdb.org/t/p/$sizeSlug"
    }

    private fun resolveRatedPosterUrl(
        tmdbId: String?,
        imdbId: String?,
        isTv: Boolean,
        tmdbFallback: String?,
        isAnime: Boolean = false
    ): String? {
        val ctx = ctxOrNull()
        val style = ctx?.let { MovieFoxSettingsDialog.getPosterStyle(it) } ?: "Ratings bar"
        if (style == "Original") return tmdbFallback
        if (isAnime && ctx?.let { !MovieFoxSettingsDialog.isStyleAnimePosters(it) } == true) return tmdbFallback

        val type = if (isTv) "series" else "movie"
        val cleanTmdb = tmdbId?.trim()?.takeIf { it.toIntOrNull() != null }
        val cleanImdb = imdbId?.trim()?.takeIf { it.startsWith("tt") }
        val provider = ctx?.let { MovieFoxSettingsDialog.getPosterProvider(it) }.orEmpty()
        val topKey = ctx?.let { MovieFoxSettingsDialog.getTopPostersKey(it) }.orEmpty()
        val rpdbKey = ctx?.let { MovieFoxSettingsDialog.getRpdbKey(it) }.orEmpty()
        val omdbKey = ctx?.let { MovieFoxSettingsDialog.getOmdbKey(it) }.orEmpty()
        val customTmpl = ctx?.let { MovieFoxSettingsDialog.getCustomPosterTemplate(it) }.orEmpty()

        // 1. Custom URL template if configured
        if (style == "Custom" && customTmpl.startsWith("http")) {
            val resolved = customTmpl
                .replace("{type}", type)
                .replace("{tmdb_id}", cleanTmdb.orEmpty())
                .replace("{imdb_id}", cleanImdb.orEmpty())
            if (!resolved.contains("{")) return resolved
        }

        // 2. Explicit user API keys take priority when configured
        if (provider.equals("TOP Posters", true) && topKey.isNotBlank()) {
            if (cleanImdb != null) return "https://api.top-posters.com/$topKey/imdb/poster/$cleanImdb.jpg"
            if (cleanTmdb != null) return "https://api.top-posters.com/$topKey/tmdb/poster/$type-$cleanTmdb.jpg"
        }
        if (provider.equals("RPDB", true) && rpdbKey.isNotBlank()) {
            if (cleanImdb != null) return "https://api.ratingposterdb.com/$rpdbKey/imdb/poster-default/$cleanImdb.jpg?fallback=true"
            if (cleanTmdb != null) return "https://api.ratingposterdb.com/$rpdbKey/tmdb/poster-default/$type-$cleanTmdb.jpg?fallback=true"
        }
        if (provider.equals("OMDb", true) && omdbKey.isNotBlank() && cleanImdb != null) {
            return "https://img.omdbapi.com/?apikey=$omdbKey&i=$cleanImdb"
        }

        // 3. Free out-of-the-box rating posters (OpenPosterDB & RPDB free tier with ?fallback=true)
        return when (style) {
            "Rating boxes", "Critics" -> {
                val k = rpdbKey.ifBlank { "t0-free-rpdb" }
                when {
                    cleanImdb != null -> "https://api.ratingposterdb.com/$k/imdb/poster-default/$cleanImdb.jpg?fallback=true"
                    cleanTmdb != null -> "https://api.ratingposterdb.com/$k/tmdb/poster-default/$type-$cleanTmdb.jpg?fallback=true"
                    else -> tmdbFallback
                }
            }
            "Ratings bar", "Year, genre and score", "Age rating", "Custom" -> {
                when {
                    cleanImdb != null -> "https://openposterdb.com/t0-free-rpdb/imdb/poster-default/$cleanImdb.jpg?fallback=true"
                    cleanTmdb != null -> "https://openposterdb.com/t0-free-rpdb/tmdb/poster-default/$type-$cleanTmdb.jpg?fallback=true"
                    else -> tmdbFallback
                }
            }
            else -> tmdbFallback
        }
    }

    private fun resolvePosterAndBanner(
        tmdbId: String?, isTv: Boolean, tmdbPosterPath: String?, tmdbBackdropPath: String?, imdbId: String?
    ): Pair<String?, String?> {
        val provider = ctxOrNull()?.let { MovieFoxSettingsDialog.getPosterProvider(it) } ?: "TOP Posters"
        val cleanImdb = imdbId?.trim().orEmpty()
        val tmdbPoster = tmdbPosterPath?.takeIf { it.startsWith("/") }?.let { "${currentTmdbPosterBase()}$it" }
        val tmdbBackdrop = tmdbBackdropPath?.takeIf { it.startsWith("/") }?.let { "${currentTmdbBackdropBase()}$it" }

        val ctx = ctxOrNull()
        val idType = if (isTv) "series" else "movie"
        val cleanTmdb = tmdbId?.trim()?.takeIf { it.toIntOrNull() != null }
        val topKey = ctx?.let { MovieFoxSettingsDialog.getTopPostersKey(it) }.orEmpty()

        val ratedPoster = resolveRatedPosterUrl(tmdbId, imdbId, isTv, tmdbPoster)
        val banner = when {
            provider.equals("TOP Posters", true) && topKey.isNotBlank() && cleanTmdb != null ->
                "https://api.top-posters.com/$topKey/tmdb/banner/$idType-$cleanTmdb.jpg"
            (provider.equals("Cinemeta", true) || provider.equals("Stremio", true)) && cleanImdb.startsWith("tt") ->
                tmdbBackdrop ?: "https://images.metahub.space/background/medium/$cleanImdb/img"
            else -> tmdbBackdrop ?: cleanImdb.takeIf { it.startsWith("tt") }?.let {
                "https://images.metahub.space/background/medium/$it/img"
            }
        }
        val finalPoster = if ((provider.equals("Cinemeta", true) || provider.equals("Stremio", true)) && cleanImdb.startsWith("tt") &&
            (ctx?.let { MovieFoxSettingsDialog.getPosterStyle(it) } ?: "Ratings bar") == "Original"
        ) {
            "https://images.metahub.space/poster/medium/$cleanImdb/img"
        } else {
            ratedPoster ?: tmdbPoster
        }
        return (finalPoster to banner)
    }

    private fun serverEmojiFor(source: String): String {
        val low = source.lowercase(Locale.US)
        return when {
            low.contains("4k") || low.contains("uhd") -> "💎"
            low.contains("hdhub") || low.contains("vega") || low.contains("bolly") -> "🚀"
            low.contains("castle") || low.contains("moviebox") || low.contains("showbox") -> "🍿"
            low.contains("frame") || low.contains("vid") || low.contains("hexa") -> "⚡"
            low.contains("anime") || low.contains("toon") -> "⛩️"
            low.contains("drama") || low.contains("kisskh") -> "🎭"
            low.contains("netflix") || low.contains("prime") || low.contains("disney") || low.contains("hotstar") -> "🌟"
            low.contains("live") -> "📡"
            else -> "🎬"
        }
    }

    private fun formatLinkLabel(
        source: String,
        rawName: String,
        qualityVal: Int,
        linkType: ExtractorLinkType,
        langFilter: String,
        style: String,
        actualAudioLabels: List<String> = emptyList(),
        actualAudioTrackCount: Int = 0,
        titleOrigLang: String = "",
        titleMatchAudio: Boolean = true
    ): String {
        val ctx = ctxOrNull()
        val preset = ctx?.let { MovieFoxSettingsDialog.getLinkPreset(it) } ?: "Detailed"
        val showEmoji = (ctx?.let { MovieFoxSettingsDialog.isTagServerEmoji(it) } ?: true) && preset != "Phone"
        val showVideoTech = ctx?.let { MovieFoxSettingsDialog.isTagVideoTech(it) } ?: true
        val showAudioTech = ctx?.let { MovieFoxSettingsDialog.isTagAudioTech(it) } ?: true
        val showLangs = ctx?.let { MovieFoxSettingsDialog.isTagLanguages(it) } ?: true
        val showEdition = ctx?.let { MovieFoxSettingsDialog.isTagEdition(it) } ?: false
        val showService = ctx?.let { MovieFoxSettingsDialog.isTagService(it) } ?: true
        val showSize = ctx?.let { MovieFoxSettingsDialog.isTagFileSize(it) } ?: true

        val qTag = when {
            qualityVal >= 2160 -> "4K"
            qualityVal >= 1440 -> "1440p"
            qualityVal >= 1080 -> "1080p"
            qualityVal >= 720 -> "720p"
            qualityVal >= 480 -> "480p"
            else -> "HD"
        }
        val qLabel = if (showEmoji) when {
            qualityVal >= 2160 -> "💎 4K UHD"
            qualityVal >= 1440 -> "💎 1440p"
            qualityVal >= 1080 -> "🔥 1080p"
            qualityVal >= 720 -> "⚡ 720p"
            qualityVal >= 480 -> "📺 480p"
            else -> "🎬 HD"
        } else qTag

        val typeTag = when (linkType) {
            ExtractorLinkType.M3U8 -> "HLS"
            ExtractorLinkType.DASH -> "DASH"
            else -> "Direct"
        }
        val typeLabel = if (showEmoji) when (linkType) {
            ExtractorLinkType.M3U8 -> "📡 HLS"
            ExtractorLinkType.DASH -> "⚡ DASH"
            else -> "🎞️ Direct"
        } else typeTag

        val combinedRaw = "$source $rawName"
        val sizeMatch = Regex("""(?i)\b(\d+(?:\.\d+)?\s*(?:GB|MB))\b""").find(combinedRaw)?.groupValues?.get(1)?.uppercase(Locale.US)

        val videoTechList = buildList {
            if (combinedRaw.contains("REMUX", true)) add("BluRay REMUX")
            else if (combinedRaw.contains("BluRay", true) || combinedRaw.contains("BDRip", true)) add("BluRay")
            else if (combinedRaw.contains("WEB-DL", true) || combinedRaw.contains("WEBDL", true)) add("WEB-DL")
            else if (combinedRaw.contains("WEBRip", true)) add("WEBRip")
            if (combinedRaw.contains("IMAX", true)) add("IMAX")
            if (Regex("""(?i)\b(Dolby[\s.]?Vision|DoVi|DV)\b""").containsMatchIn(combinedRaw)) add("Dolby Vision")
            if (combinedRaw.contains("HDR10+", true)) add("HDR10+") else if (combinedRaw.contains("HDR", true)) add("HDR")
            if (combinedRaw.contains("10bit", true) || combinedRaw.contains("10-bit", true)) add("10-Bit")
        }.joinToString(" • ").takeIf { showVideoTech && it.isNotBlank() }

        val audioTechList = buildList {
            if (combinedRaw.contains("Atmos", true)) add("Atmos")
            if (combinedRaw.contains("TrueHD", true)) add("TrueHD")
            if (Regex("""(?i)\b(DDP|DD\+|EAC3)\b""").containsMatchIn(combinedRaw)) add("DD+ 5.1")
            else if (Regex("""(?i)\b(AC3|DD5\.1)\b""").containsMatchIn(combinedRaw)) add("DD 5.1")
            if (combinedRaw.contains("DTS", true)) add("DTS")
        }.joinToString(" • ").takeIf { showAudioTech && it.isNotBlank() }

        val editionTag = when {
            !showEdition -> null
            combinedRaw.contains("Extended", true) -> "Extended"
            combinedRaw.contains("Director", true) -> "Director's Cut"
            combinedRaw.contains("Remastered", true) -> "Remastered"
            combinedRaw.contains("REPACK", true) -> "REPACK"
            else -> null
        }

        val serviceTag = when {
            !showService -> null
            Regex("""(?i)\b(NF|Netflix)\b""").containsMatchIn(combinedRaw) -> "Netflix"
            Regex("""(?i)\b(AMZN|Prime[\s.]?Video)\b""").containsMatchIn(combinedRaw) -> "Prime Video"
            Regex("""(?i)\b(DSNP|Disney\+|Hotstar)\b""").containsMatchIn(combinedRaw) -> "Disney+ / Hotstar"
            Regex("""(?i)\b(ATVP|Apple[\s.]?TV)\b""").containsMatchIn(combinedRaw) -> "Apple TV+"
            else -> null
        }

        // Clean messy dot-separated release filenames & remove duplicate resolution tags
        val rawDetail = rawName
            .removePrefix(source)
            .trim()
            .removePrefix("[")
            .removeSuffix("]")
            .replace(Regex("""(?i)\b(2160p|1440p|1080p|720p|480p|360p)\b"""), "")
            .replace(Regex("""(?i)\.(mkv|mp4|avi)$"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', '-', '•', '|', '[', ']')
        val isMessyFilename = rawDetail.count { it == '.' } >= 3 || rawDetail.length > 42
        val cleanDetail = if (isMessyFilename) {
            listOfNotNull(videoTechList, sizeMatch?.let { if (showEmoji) "💾 $it" else it }).joinToString(" • ").ifBlank { typeTag }
        } else {
            rawDetail.ifBlank { typeTag }
        }

        // All Audio + Title-Match Audio resolution
        val detectedCodes = (audioLanguageCodes(combinedRaw) + actualAudioLabels.flatMap(::audioLanguageCodes))
            .distinct()
            .toMutableList()
        val titleCode = normalizeAudioLanguage(titleOrigLang)
        val isDualHint = combinedRaw.contains("dual", true)
        val isMultiHint = combinedRaw.contains("multi", true) || actualAudioTrackCount > 1

        if (titleMatchAudio && titleCode != null) {
            if (detectedCodes.isEmpty()) {
                detectedCodes.add(titleCode)
            } else if ((isDualHint || isMultiHint) && titleCode !in detectedCodes) {
                detectedCodes.add(titleCode)
            }
        }
        val namedAudio = detectedCodes.mapNotNull(::audioLanguageDisplayName).joinToString(" / ")
        val audioDisplay = when {
            !showLangs -> null
            namedAudio.isNotBlank() && isMultiHint && detectedCodes.size == 1 -> "$namedAudio + Multi"
            namedAudio.isNotBlank() && isDualHint && detectedCodes.size >= 2 -> "$namedAudio (Dual)"
            namedAudio.isNotBlank() -> namedAudio
            isMultiHint -> "Multi Audio"
            isDualHint -> "Dual Audio"
            else -> null
        }

        val sizePart = if (showSize && !sizeMatch.isNullOrBlank()) (if (showEmoji) "💾 $sizeMatch" else sizeMatch) else null
        val audioPart = audioDisplay?.let { if (showEmoji) "🎧 $it" else it }
        val displaySource = when {
            Regex("(?i)\\bfsl\\s*2\\b").containsMatchIn(combinedRaw) -> "FSL 2"
            Regex("(?i)\\bfsl\\b").containsMatchIn(combinedRaw) -> "FSL"
            combinedRaw.contains("gdflix", true) -> "GDFlix"
            combinedRaw.contains("gdrive", true) || combinedRaw.contains("google drive", true) -> "Google Drive"
            else -> source
        }
        val srvHead = if (showEmoji) "${serverEmojiFor(displaySource)} $displaySource" else displaySource

        val rawFormatted = if (preset == "Original" || style == "Standard") {
            listOfNotNull(displaySource, audioDisplay, qTag, typeTag).joinToString(" • ")
        } else if (preset == "TV") {
            listOfNotNull(srvHead, qLabel, videoTechList, audioTechList, audioPart, sizePart).joinToString(" • ")
        } else when (style) {
            "Neon Emoji" -> {
                val l1 = listOfNotNull(srvHead, audioPart, qLabel, sizePart).joinToString("  •  ")
                val l2 = listOfNotNull(typeLabel, videoTechList, audioTechList, audioPart, serviceTag, editionTag).joinToString("  •  ")
                if (l2.isNotBlank()) "$l1\n$l2" else l1
            }
            "Cinema Card" -> {
                val l1 = listOfNotNull(srvHead, qLabel, videoTechList ?: typeLabel).joinToString("  |  ")
                val l2 = listOfNotNull(sizePart, audioTechList, audioPart, serviceTag, editionTag).joinToString("  •  ")
                if (l2.isNotBlank()) "$l1\n$l2" else l1
            }
            "Compact Emoji" -> listOfNotNull(srvHead, typeLabel, sizePart, audioPart).joinToString(" • ")
            "Classic" -> "$source  ${listOfNotNull(audioDisplay, qTag, videoTechList, audioTechList, serviceTag, editionTag, if (showSize) sizeMatch?.let { "[$it]" } else null).joinToString(" ")}"
            "Emoji" -> listOfNotNull(
                srvHead,
                listOfNotNull(videoTechList, audioTechList, serviceTag, editionTag).joinToString(" | ").takeIf { it.isNotBlank() },
                listOfNotNull(audioPart, sizePart).joinToString(" | ").takeIf { it.isNotBlank() }
            ).joinToString("\n")
            "Multi-Line" -> "$srvHead ⟫ ${videoTechList ?: cleanDetail}\n${listOfNotNull(typeLabel, audioTechList, sizePart, audioPart).joinToString(" • ")}"
            "Boxed" -> listOfNotNull("[$srvHead]", "[$typeLabel]", sizePart?.let { "[$it]" }, audioPart?.let { "[$it]" }).joinToString(" ")
            "Sleek" -> listOfNotNull(srvHead, audioDisplay, qTag, typeTag, sizePart).joinToString(" • ")
            else -> listOfNotNull(srvHead, videoTechList ?: cleanDetail, sizePart, audioPart).joinToString(" • ")
        }

        // CloudStream automatically appends the resolution (e.g. " 4K", " 1080p", " 720p") at the end of link.name.
        // Strip any trailing duplicate quality token so we never see "4K 4K" or "720p 720p".
        return rawFormatted
            .replace(Regex("""(?i)\s*[•|/-]?\s*\b(2160p|1440p|1080p|720p|480p|360p|4K|UHD)\b\s*$"""), "")
            .trim()
            .ifBlank { srvHead }
    }

    private fun isSdhSubtitle(sub: SubtitleFile): Boolean {
        val text = "${sub.lang} ${sub.url}".lowercase(Locale.getDefault())
        return Regex("""\b(sdh|hearing[\s._-]*impaired|closed[\s._-]*caption)\b""").containsMatchIn(text) ||
            text.contains("[hi]") ||
            text.contains("(hi)") ||
            text.contains(".hi.")
    }

    private fun activeLanguageFilter(): String {
        val ctx = ctxOrNull()
        if (ctx != null && MovieFoxSettingsDialog.isHindiOnly(ctx)) return "HI"
        return getPreferredLanguage(ctx)
    }

    private fun tmdbLangCodesForFilter(langCode: String): List<String> = when (langCode.uppercase(Locale.US)) {
        "HI" -> listOf("hi")
        "EN" -> listOf("en")
        "TA" -> listOf("ta")
        "TE" -> listOf("te")
        "ML" -> listOf("ml")
        "KN" -> listOf("kn")
        "PA" -> listOf("pa")
        "BN" -> listOf("bn")
        "MR" -> listOf("mr")
        "SOUTH" -> listOf("te", "ta", "ml", "kn")
        "KO" -> listOf("ko")
        "JA" -> listOf("ja")
        "ZH" -> listOf("zh")
        "ASIAN" -> listOf("ko", "ja", "zh")
        "ES" -> listOf("es")
        "FR" -> listOf("fr")
        "TR" -> listOf("tr")
        "OTHER" -> listOf("de", "it", "ar", "ru", "th", "id", "pt")
        else -> emptyList()
    }

    private fun applyLanguageQueryParam(url: String, langCode: String): String {
        if (langCode == "ALL") return url
        if (url.contains("lang=", true) || url.contains("region=", true)) return url
        val codes = tmdbLangCodesForFilter(langCode)
        if (codes.isEmpty()) return url
        val sep = if (url.contains("?")) "&" else "?"
        return "${url}${sep}lang=${codes.joinToString(",")}"
    }

    private fun matchesLanguageFilter(text: String, langFilter: String): Boolean {
        if (langFilter == "ALL" || langFilter == "OTHER") return true
        val low = text.lowercase(Locale.getDefault())
        if (low.contains("multi") || low.contains("dual") || low.contains("all audio")) return true
        val codes = audioLanguageCodes(text)
        if (codes.isNotEmpty()) {
            return if (langFilter == "SOUTH") codes.any { it in setOf("TA", "TE", "ML", "KN") }
                else if (langFilter == "ASIAN") codes.any { it in setOf("KO", "JA", "ZH", "TH", "VI", "ID", "TL") }
                else langFilter in codes
        }

        val hasHindi = Regex("""\b(hindi|hin|hi|bollywood|hindidubbed)\b""").containsMatchIn(low)
        val hasEnglish = Regex("""\b(english|eng|en|hollywood)\b""").containsMatchIn(low)
        val hasTamil = Regex("""\b(tamil|tam|kollywood)\b""").containsMatchIn(low)
        val hasTelugu = Regex("""\b(telugu|tel|tollywood)\b""").containsMatchIn(low)
        val hasMalayalam = Regex("""\b(malayalam|mal|mollywood)\b""").containsMatchIn(low)
        val hasKannada = Regex("""\b(kannada|kan|sandalwood)\b""").containsMatchIn(low)
        val hasPunjabi = Regex("""\b(punjabi|pun|pollywood)\b""").containsMatchIn(low)
        val hasBengali = Regex("""\b(bengali|ben|bangla)\b""").containsMatchIn(low)
        val hasMarathi = Regex("""\b(marathi|mar)\b""").containsMatchIn(low)
        val hasKorean = Regex("""\b(korean|kor|kdrama)\b""").containsMatchIn(low)
        val hasJapanese = Regex("""\b(japanese|jpn|anime|jdrama)\b""").containsMatchIn(low)
        val hasChinese = Regex("""\b(chinese|chi|mandarin|cdrama)\b""").containsMatchIn(low)
        val hasSpanish = Regex("""\b(spanish|esp|latino)\b""").containsMatchIn(low)
        val hasFrench = Regex("""\b(french|fre|vf|vostfr)\b""").containsMatchIn(low)
        val hasTurkish = Regex("""\b(turkish|tur|dizi)\b""").containsMatchIn(low)

        val anyExplicitTag = hasHindi || hasEnglish || hasTamil || hasTelugu || hasMalayalam ||
            hasKannada || hasPunjabi || hasBengali || hasMarathi || hasKorean || hasJapanese ||
            hasChinese || hasSpanish || hasFrench || hasTurkish
        if (!anyExplicitTag) return true

        return when (langFilter) {
            "HI" -> hasHindi
            "EN" -> hasEnglish
            "TA" -> hasTamil
            "TE" -> hasTelugu
            "ML" -> hasMalayalam
            "KN" -> hasKannada
            "PA" -> hasPunjabi
            "BN" -> hasBengali
            "MR" -> hasMarathi
            "SOUTH" -> hasTamil || hasTelugu || hasMalayalam || hasKannada
            "KO" -> hasKorean
            "JA" -> hasJapanese
            "ZH" -> hasChinese
            "ASIAN" -> hasKorean || hasJapanese || hasChinese
            "ES" -> hasSpanish
            "FR" -> hasFrench
            "TR" -> hasTurkish
            else -> true
        }
    }

    private fun mutexFor(url: String): Mutex {
        val host = runCatching { URI(url).host ?: mainUrl }.getOrDefault(mainUrl)
        return cfMutexMap.getOrPut(host) { Mutex() }
    }

    private fun killerFor(url: String): CloudflareKiller {
        val host = runCatching { URI(url).host ?: mainUrl }.getOrDefault(mainUrl)
        return cfKillerMap.getOrPut(host) { CloudflareKiller() }
    }

    private fun logError(source: String, url: String, err: Throwable?, extra: String = "") {
        if (err is CancellationException) return
        Log.e(logTag, "[$source] $extra | $url -> ${err?.message.orEmpty()}", err)
        MovieFoxSettingsDialog.logSiteError(source, url, err, extra)
    }

    private fun isExtOn(key: String): Boolean =
        ctxOrNull()?.let { MovieFoxSettingsDialog.isExtractorEnabled(it, key) } ?: true

    private fun currentTimeoutSec(defaultSec: Long = 25L): Long {
        val ctx = ctxOrNull() ?: return defaultSec
        return MovieFoxSettingsDialog.getTimeoutSeconds(ctx).toLong().coerceIn(10L, 120L)
    }

    private fun serverTimeoutCap(key: String, timeoutSec: Long): Long {
        val requested = timeoutSec * 1000L
        // A provider may need one search request plus a detail/redirect request.
        // Keep the user's setting as the normal budget, but never cut a provider
        // off before its first bounded retry can finish.
        return requested.coerceIn(45_000L, 180_000L)
    }

    private fun directHeaders(url: String, extra: Map<String, String> = emptyMap()): Map<String, String> {
        val ctx = ctxOrNull()
        val allowWebViewCookie = ctx?.let { MovieFoxSettingsDialog.isUseWebViewCf(it) } ?: true
        val savedCookie = if (allowWebViewCookie) MovieFoxSettingsDialog.getCookieForDomain(ctx, url) else null
        val out = mutableMapOf<String, String>()
        out["User-Agent"] = effectiveUa
        out["Accept"] = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        out["Accept-Language"] = "en-US,en;q=0.9"
        if (!savedCookie.isNullOrBlank()) out["Cookie"] = savedCookie
        out.putAll(extra)
        return out
    }

    private suspend fun safeGetText(
        url: String, extraHeaders: Map<String, String> = emptyMap(), timeoutSec: Long = currentTimeoutSec(25L),
        retries: Int = 2, sourceTag: String = "HTTP", useCloudflareBypass: Boolean = false
    ): String? {
        val current = MovieFoxSettingsDialog.automaticRequestUrl(sourceTag, url)
        val currentHeaders = if (MovieFoxMirrorPolicy.origin(current) != MovieFoxMirrorPolicy.origin(url))
            MovieFoxMirrorPolicy.mirrorHeaders(extraHeaders, url, current) else extraHeaders
        var failureCode = 0
        val managed = MovieFoxSettingsDialog.canRecoverWebsite(sourceTag, current)
        val requestSec = timeoutSec.coerceIn(10L, 120L)
        // Automatic mirror recovery used to hard-stop every managed site at 6s.
        // That made healthy but slower hosts look dead, especially on mobile data.
        // Keep it bounded, but allow the normal request timeout and retry budget.
        val managedBudgetMs = (requestSec * 1000L * (retries.coerceAtLeast(1) + 1L) + 1_500L)
            .coerceAtMost(300_000L)
        val body = if (managed) withTimeoutOrNull(managedBudgetMs) {
            fetchTextOnce(current, currentHeaders, requestSec, retries.coerceAtLeast(1), sourceTag, useCloudflareBypass) { failureCode = it }
        } else fetchTextOnce(current, currentHeaders, requestSec, retries, sourceTag, useCloudflareBypass) { failureCode = it }
        if (managed && body == null && failureCode == 0) failureCode = -2
        if (body != null || !MovieFoxMirrorPolicy.retryable(failureCode, current)) return body
        val alternate = MovieFoxSettingsDialog.recoverWebsiteRequest(sourceTag, current) ?: return null
        return fetchTextOnce(alternate, MovieFoxMirrorPolicy.mirrorHeaders(currentHeaders, current, alternate),
            timeoutSec, 1, sourceTag, useCloudflareBypass)
    }

    private suspend fun fetchTextOnce(
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
        timeoutSec: Long = currentTimeoutSec(25L),
        retries: Int = 1,
        sourceTag: String = "HTTP",
        useCloudflareBypass: Boolean = false,
        failure: (Int) -> Unit = {}
    ): String? {
        val headers = directHeaders(url, extraHeaders)
        // `retries` means additional attempts. The old condition returned after
        // the first HTTP error when retries=1, so most providers never retried.
        val maxAttempts = retries.coerceIn(0, 3) + 1
        for (attempt in 0 until maxAttempts) {
            val start = System.currentTimeMillis()
            try {
                val requestBudgetMs = (timeoutSec.coerceIn(10L, 120L) * 1000L + 1_500L)
                val res = withTimeoutOrNull(requestBudgetMs) {
                    var response = app.get(url, headers = headers, timeout = timeoutSec.coerceIn(10L, 120L))
                    // Retry a challenge response through CloudflareKiller. This is
                    // response-driven, so ordinary API requests never use the killer.
                    val cfMarkedSource = sourceTag.lowercase() in cfServerKeys || sourceTag.equals("master", true)
                    val allowCfBypass = (useCloudflareBypass || (cfMarkedSource && response.code in listOf(403, 503))) &&
                        (ctxOrNull()?.let { MovieFoxSettingsDialog.isUseWebViewCf(it) } ?: true)
                    if (allowCfBypass) {
                        response = mutexFor(url).withLock {
                            app.get(url, headers = headers, interceptor = killerFor(url), timeout = timeoutSec.coerceIn(10L, 120L))
                        }
                    }
                    response
                }
                if (res == null) {
                    MovieFoxSettingsDialog.logTimeout(sourceTag, url, timeoutSec, "attempt=${attempt + 1}")
                    failure(-2)
                    if (attempt < maxAttempts - 1) { delay(250L * (attempt + 1)); continue }
                    return null
                }
                val ms = System.currentTimeMillis() - start
                if (res.code in 200..299) {
                    val body = res.text
                    if (MovieFoxMirrorPolicy.challenge(body)) { failure(403); return null }
                    MovieFoxSettingsDialog.reportServerStatus(sourceTag, "RESPONSE OK", true, res.code, ms, url)
                    return body
                }
                val retryableCode = res.code == 408 || res.code == 425 || res.code == 429 || res.code >= 500
                if (!retryableCode || attempt >= maxAttempts - 1) {
                    val statusTag = if (res.code in listOf(403, 503)) "CF ${res.code}" else "HTTP ${res.code}"
                    MovieFoxSettingsDialog.reportServerStatus(sourceTag, statusTag, false, res.code, ms, url)
                    failure(res.code)
                    return null
                }
                delay(250L * (attempt + 1))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cls = e.javaClass.simpleName
                val isDnsError = cls.contains("UnknownHost", true)
                val isTimeout = e.message?.contains("timeout", true) == true ||
                    cls.contains("Timeout", true) || cls.contains("InterruptedIO", true)
                val isTransientNetwork = cls.contains("ConnectException", true) ||
                    cls.contains("SocketException", true) || cls.contains("Connection", true) ||
                    cls.contains("EOF", true) || isTimeout
                if (!isDnsError && isTransientNetwork && attempt < maxAttempts - 1) {
                    delay(250L * (attempt + 1))
                    continue
                }
                if (isTimeout) MovieFoxSettingsDialog.logTimeout(sourceTag, url, timeoutSec, "attempt=${attempt + 1}")
                else logError(sourceTag, url, e, "attempt=${attempt + 1}")
                failure(if (isTimeout) -2 else -1)
                return null
            }
        }
        return null
    }

    private suspend fun getFirebaseDomain(key: String): String? {
        val now = System.currentTimeMillis()
        if (firebaseDomainsCache.isEmpty() || now - lastFirebaseFetchMs > 5 * 60 * 1000L) {
            firebaseMutex.withLock {
                val curNow = System.currentTimeMillis()
                if (firebaseDomainsCache.isEmpty() || curNow - lastFirebaseFetchMs > 5 * 60 * 1000L) {
                    withTimeoutOrNull(12_000L) {
                        runCatching {
                            val raw = app.get("https://cloudstreampluginhelper-default-rtdb.firebaseio.com/.json", timeout = 12L).text
                            val obj = JSONObject(raw)
                            obj.keys().forEach { k ->
                                val v = obj.optString(k, "").trim().trim('"', '\'').trim().trimEnd('/')
                                if (v.isNotBlank()) firebaseDomainsCache[k] = v
                            }
                            lastFirebaseFetchMs = System.currentTimeMillis()
                        }.onFailure {
                            MovieFoxSettingsDialog.logParsing("Firebase", "rtdb", "DOMAIN_JSON", it)
                        }
                    }
                }
            }
        }
        return firebaseDomainsCache[key] ?: firebaseDomainsCache["${key}_url"] ?: firebaseDomainsCache["${key}_domain"]
    }

    private suspend fun getCsDynamicUrl(key: String, fallback: String): String {
        val now = System.currentTimeMillis()
        if (csDynamicUrlsCache.isEmpty() || now - lastCsUrlsFetchMs > 10 * 60 * 1000L) {
            csUrlsMutex.withLock {
                val curNow = System.currentTimeMillis()
                if (csDynamicUrlsCache.isEmpty() || curNow - lastCsUrlsFetchMs > 10 * 60 * 1000L) {
                    withTimeoutOrNull(12_000L) {
                        runCatching {
                            val raw = app.get(csUrlsJsonUrl, timeout = 12L).text
                            val obj = JSONObject(raw)
                            obj.keys().forEach { k ->
                                val v = obj.optString(k, "").trim().trimEnd('/')
                                if (v.isNotBlank()) csDynamicUrlsCache[k] = v
                            }
                            lastCsUrlsFetchMs = System.currentTimeMillis()
                        }.onFailure {
                            MovieFoxSettingsDialog.logParsing("CineStream", csUrlsJsonUrl, "URLS_JSON", it)
                        }
                    }
                }
            }
        }
        return csDynamicUrlsCache[key]?.takeIf { it.isNotBlank() } ?: fallback
    }

    private fun isJunkCandidateUrl(url: String): Boolean {
        val low = url.lowercase()
        return low.contains("backhoemoya") ||
            low.contains("/cx/") ||
            low.contains("exoclick") ||
            low.contains("popads") ||
            low.contains("propeller") ||
            low.contains("ardance.org") ||
            low.contains("fifa2026") ||
            low.contains("adsboosters") ||
            low.contains("googlevideo.com") ||
            low.contains("youtube.com") ||
            low.contains("youtu.be") ||
            low.contains("gravatar.com") ||
            low.contains("/assets/img/") ||
            low.contains("/images/") ||
            low.contains(".svg") ||
            low.contains(".ico") ||
            low.contains(".woff")
    }

    private fun JSONObject.safeStr(key: String, fallback: String = ""): String {
        if (!has(key) || isNull(key)) return fallback
        val v = optString(key, "").trim()
        return if (v.isBlank() || v.equals("null", ignoreCase = true)) fallback else v
    }

    private fun safeEncode(raw: String?): String {
        val src = raw.orEmpty()
        return runCatching { URLEncoder.encode(src, "UTF-8") }.getOrDefault(src)
    }

    private fun slugify(raw: String?): String? {
        return raw?.filter { it.isWhitespace() || it.isLetterOrDigit() }
            ?.trim()
            ?.replace("\\s+".toRegex(), "-")
            ?.lowercase()
    }

    private fun encodeLoadData(
        url: String,
        title: String,
        tmdbId: String?,
        imdbId: String?,
        isTv: Boolean,
        season: Int = 1,
        episode: Int = 1,
        origLang: String = ""
    ): String {
        return JSONObject().apply {
            put("url", url)
            put("title", title)
            if (!tmdbId.isNullOrBlank()) put("tmdbId", tmdbId)
            if (!imdbId.isNullOrBlank()) put("imdbId", imdbId)
            if (origLang.isNotBlank()) put("origLang", origLang)
            put("isTv", isTv)
            put("season", season)
            put("episode", episode)
        }.toString()
    }

    private fun todayIsoDate(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun cleanDisplayTitle(raw: String): String {
        return raw
            .substringBefore("· MovieFox")
            .substringBefore("— MovieFox")
            .substringBefore("| MovieFox")
            .substringBefore("- MovieFox")
            .replace(Regex("""\s*[·|—-]\s*MovieFox\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\(\d{4}\)\s*$"""), "")
            .trim()
    }

    private data class TmdbCardCandidate(
        val idKey: String,
        val posterPath: String,
        val normTitle: String,
        val popularity: Double,
        val response: SearchResponse
    )

    /** Convert TMDB credits into Cloudstream's clickable actor chips. */
    private fun parseTmdbActors(detail: JSONObject?): List<Actor> {
        val cast = detail?.optJSONObject("credits")?.optJSONArray("cast") ?: return emptyList()
        val result = ArrayList<Actor>(minOf(cast.length(), 18))
        for (i in 0 until cast.length().coerceAtMost(18)) {
            val item = cast.optJSONObject(i) ?: continue
            val name = item.safeStr("name").trim()
            if (name.isBlank()) continue
            val image = item.safeStr("profile_path").takeIf { it.startsWith("/") }
                ?.let { "https://image.tmdb.org/t/p/w185$it" }
            // Cloudstream opens an actor chip as a provider search.  MovieFox's
            // search handles a TMDB person result below and returns that person's
            // combined movie/series credits, so the chip is genuinely useful.
            result += Actor(name = name, image = image)
        }
        return result.distinctBy { it.name.lowercase(Locale.US) }
    }

    /** Official trailer URL for the detail-page Trailer action; never exposed as a raw source row. */
    private fun officialTrailerUrl(detail: JSONObject?): String? {
        val videos = detail?.optJSONObject("videos")?.optJSONArray("results") ?: return null
        val candidates = (0 until videos.length()).mapNotNull { videos.optJSONObject(it) }
            .filter { it.safeStr("site").equals("YouTube", true) }
            .mapNotNull { video ->
                val id = movieFoxYoutubeVideoId(video.safeStr("key")) ?: return@mapNotNull null
                val type = video.safeStr("type")
                val rank = when {
                    type.equals("Trailer", true) && video.optBoolean("official", false) -> 4
                    type.equals("Trailer", true) -> 3
                    type.equals("Teaser", true) -> 2
                    else -> 0
                }
                if (rank == 0) null else rank to id
            }
            .sortedByDescending { it.first }
            .distinctBy { it.second }
        return candidates.firstOrNull()?.second?.let { "https://www.youtube.com/watch?v=$it" }
    }

    private fun tmdbScore(detail: JSONObject?): Score? {
        val value = detail?.optDouble("vote_average", 0.0)?.takeIf { it > 0.0 } ?: return null
        return Score.from10(String.format(Locale.US, "%.1f", value))
    }

    private fun parseTmdbCandidate(
        item: JSONObject,
        defaultIsTv: Boolean,
        requestUrlLower: String,
        posterBase: String
    ): TmdbCardCandidate? {
        val id = item.optInt("id", 0)
        if (id <= 0) return null
        val mType = item.safeStr("media_type")
        if (mType == "person") return null
        val itemIsTv = when (mType) {
            "tv" -> true
            "movie" -> false
            else -> defaultIsTv
        }
        val title = cleanDisplayTitle(item.safeStr("title").ifBlank { item.safeStr("name") })
        if (title.isBlank()) return null
        val pPath = item.safeStr("poster_path")
        // Enforce valid premium poster artwork — never show blank or broken thumbnails!
        if (pPath.isBlank() || !pPath.startsWith("/") || pPath.length < 8) return null
        val genreIds = mutableSetOf<Int>()
        item.optJSONArray("genre_ids")?.let { arr ->
            for (g in 0 until arr.length()) genreIds.add(arr.optInt(g, -1))
        }
        val origLang = item.safeStr("original_language").lowercase(Locale.US)
        val isAnime = requestUrlLower.contains("/anime") || (16 in genreIds && origLang == "ja")
        val isDrama = requestUrlLower.contains("/drama/") || requestUrlLower.contains("/dramas/") || (itemIsTv && origLang in setOf("ko", "zh") && 16 !in genreIds)

        val poster = homePosterUrl(id, itemIsTv, pPath, posterBase, isAnime)
        val popularity = item.optDouble("popularity", 0.0)

        val detailUrl = when {
            isAnime -> "$mainUrl/anime/anime-$id"
            isDrama -> "$mainUrl/dramas/drama-$id"
            itemIsTv -> "$mainUrl/tv/series-$id"
            else -> "$mainUrl/movie/movie-$id"
        }
        val tvType = when {
            isAnime -> TvType.Anime
            isDrama -> TvType.AsianDrama
            itemIsTv -> TvType.TvSeries
            else -> TvType.Movie
        }
        val ctx = ctxOrNull()
        val isHomeRow = requestUrlLower.isNotBlank()
        val hideTitle = isHomeRow && (ctx?.let { MovieFoxSettingsDialog.isHidePosterTitles(it) } == true)
        val displayCardName = if (hideTitle) " " else title
        val finalPoster = if (isAnime && ctx?.let { !MovieFoxSettingsDialog.isStyleAnimePosters(it) } == true) {
            "$posterBase$pPath"
        } else poster
        val resp = if (tvType != TvType.Movie) {
            newTvSeriesSearchResponse(displayCardName, detailUrl, tvType) { this.posterUrl = finalPoster }
        } else {
            newMovieSearchResponse(displayCardName, detailUrl, TvType.Movie) { this.posterUrl = finalPoster }
        }
        val mediaKey = "${if (itemIsTv) "tv" else "mv"}_$id"
        val normTitle = normalizeTitleKey(title)
        return TmdbCardCandidate(mediaKey, pPath.lowercase(Locale.US), normTitle, popularity, resp)
    }

    private fun homePosterUrl(id: Int, isTv: Boolean, tmdbPath: String, tmdbBase: String, isAnime: Boolean = false): String {
        val fallback = "$tmdbBase$tmdbPath"
        return resolveRatedPosterUrl(id.toString(), null, isTv, fallback, isAnime) ?: fallback
    }

    private fun parseTmdbSearchItem(
        item: JSONObject,
        defaultIsTv: Boolean,
        requestUrlLower: String,
        posterBase: String
    ): Pair<Double, SearchResponse>? =
        parseTmdbCandidate(item, defaultIsTv, requestUrlLower, posterBase)?.let { it.popularity to it.response }

    private fun filterAndClaimUniqueHomeCards(
        candidates: List<TmdbCardCandidate>,
        dedupeAcrossRows: Boolean,
        maxCount: Int = 20
    ): List<SearchResponse> {
        val localIds = HashSet<String>()
        val localPosters = HashSet<String>()
        val localTitles = HashSet<String>()
        val out = mutableListOf<SearchResponse>()

        for (c in candidates) {
            if (!localIds.add(c.idKey) || !localPosters.add(c.posterPath) || (c.normTitle.isNotBlank() && !localTitles.add(c.normTitle))) {
                continue
            }
            if (dedupeAcrossRows) {
                if (c.idKey in homeSessionSeenIds || c.posterPath in homeSessionSeenPosters || (c.normTitle.isNotBlank() && c.normTitle in homeSessionSeenTitles)) {
                    continue
                }
                homeSessionSeenIds.add(c.idKey)
                homeSessionSeenPosters.add(c.posterPath)
                if (c.normTitle.isNotBlank()) homeSessionSeenTitles.add(c.normTitle)
            }
            out.add(c.response)
            if (out.size >= maxCount) break
        }
        return out
    }

    private suspend fun fetchTmdbMultiLangCandidates(
        languages: List<String>,
        page: Int,
        isTv: Boolean,
        requestUrl: String,
        extraParams: String = ""
    ): List<TmdbCardCandidate> = supervisorScope {
        val mediaEndpoint = if (isTv) "tv" else "movie"
        val low = requestUrl.lowercase()
        val posterBase = currentTmdbPosterBase()
        val today = todayIsoDate()
        val releaseFilter = if (isTv) "&first_air_date.lte=$today" else "&primary_release_date.lte=$today"

        val allItems = languages.take(5).map { langCode ->
            async(Dispatchers.IO) {
                val endpoint = "$tmdbBaseUrl/discover/$mediaEndpoint?api_key=$tmdbApiKey" +
                    "&with_original_language=$langCode$releaseFilter&vote_count.gte=8&sort_by=popularity.desc&page=$page$extraParams"
                val raw = safeGetText(endpoint, timeoutSec = currentTimeoutSec(25L), sourceTag = "TMDB").orEmpty()
                val results = runCatching { JSONObject(raw).optJSONArray("results") }.onFailure {
                    if (raw.isNotBlank()) MovieFoxSettingsDialog.logParsing("TMDB", endpoint, "HOME_JSON", it)
                }.getOrNull() ?: return@async emptyList<TmdbCardCandidate>()

                val list = mutableListOf<TmdbCardCandidate>()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    parseTmdbCandidate(item, isTv, low, posterBase)?.let { list.add(it) }
                }
                list
            }
        }.awaitAll().flatten()

        allItems.sortedByDescending { it.popularity }
    }

    private suspend fun fetchTmdbSinglePageCandidates(
        endpoint: String,
        isTv: Boolean,
        requestUrlLower: String,
        posterBase: String
    ): List<TmdbCardCandidate> {
        val raw = safeGetText(endpoint, timeoutSec = currentTimeoutSec(25L), sourceTag = "TMDB").orEmpty()
        val results = runCatching { JSONObject(raw).optJSONArray("results") }.onFailure {
            if (raw.isNotBlank()) MovieFoxSettingsDialog.logParsing("TMDB", endpoint, "HOME_JSON", it)
        }.getOrNull() ?: return emptyList()

        val out = mutableListOf<TmdbCardCandidate>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            parseTmdbCandidate(item, isTv, requestUrlLower, posterBase)?.let { out.add(it) }
        }
        return out
    }

    private suspend fun fetchTmdbFallbackHomeItems(requestUrl: String, page: Int, langFilter: String = "ALL"): List<SearchResponse> {
        val low = requestUrl.lowercase()

        // 0. Indian Live TV Channels Row
        if (low.contains("/live/indian")) {
            return fetchIndianLiveTvHomeItems(page)
        }

        val isTv = low.contains("/series/") || low.contains("/tv") || low.contains("/ott/") ||
            low.contains("/anime") || low.contains("/drama/") || low.contains("/dramas/")
        val posterBase = currentTmdbPosterBase()
        val today = todayIsoDate()
        val movieRelFilter = "&primary_release_date.lte=$today&vote_count.gte=15"
        val tvRelFilter = "&first_air_date.lte=$today&vote_count.gte=10"
        val dedupeAcrossRows = (page == 1)

        // 1. Dedicated Multi-Language South Indian Cinema Row
        if (low.contains("/south/cinema") || low.contains("lang=ta,te,ml,kn")) {
            val p1 = fetchTmdbMultiLangCandidates(listOf("te", "ta", "ml", "kn"), page, false, requestUrl, "&without_genres=16")
            var unique = filterAndClaimUniqueHomeCards(p1, dedupeAcrossRows, 20)
            if (unique.size < 12 && page == 1) {
                val p2 = fetchTmdbMultiLangCandidates(listOf("te", "ta", "ml", "kn"), 2, false, requestUrl, "&without_genres=16")
                unique = unique + filterAndClaimUniqueHomeCards(p2, true, 20 - unique.size)
            }
            return unique
        }

        // 4. Dedicated Indian OTT & Serials Rows (ZEE5, SonyLIV & Sony SAB, JioHotstar & Star, Other Indian OTT)
        if (low.contains("/ott/zee5") || low.contains("/ott/sonyliv") || low.contains("/ott/hotstar") || low.contains("/ott/indian_other")) {
            val netIds = when {
                low.contains("/ott/zee5") -> "2590|1112"               // ZEE5 + Zee TV
                low.contains("/ott/sonyliv") -> "2646|165|1019"        // SonyLIV + SET India + Sony SAB
                low.contains("/ott/hotstar") -> "3919|189|447|2739"    // JioHotstar + StarPlus + Colors + Disney+
                else -> "3385|2964|2890|4286|1536"                     // MX Player + JioCinema + Hoichoi + Aha + Sun TV
            }
            val primaryEndpoint = "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_networks=$netIds&without_genres=16&sort_by=popularity.desc&page=$page"
            val p1 = fetchTmdbSinglePageCandidates(primaryEndpoint, true, low, posterBase)
            var unique = filterAndClaimUniqueHomeCards(p1, dedupeAcrossRows, 20)
            if (unique.size < 12 && page == 1) {
                val p2 = fetchTmdbSinglePageCandidates(
                    "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_networks=$netIds&without_genres=16&sort_by=popularity.desc&page=2",
                    true, low, posterBase
                )
                unique = unique + filterAndClaimUniqueHomeCards(p2, true, 20 - unique.size)
            }
            if (unique.size < 8 && page == 1) {
                val fallbackIn = fetchTmdbSinglePageCandidates(
                    "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_origin_country=IN&without_genres=16&sort_by=popularity.desc&page=${(netIds.hashCode().and(3)) + 1}",
                    true, low, posterBase
                )
                unique = unique + filterAndClaimUniqueHomeCards(fallbackIn, true, 20 - unique.size)
            }
            return unique
        }

        // 5. Apply Multi-Language Global Filters (SOUTH / ASIAN / OTHER) on generic rows
        val isFixedRegionRow = low.contains("/bollywood/") || low.contains("/south/") || low.contains("/hollywood/") ||
            low.contains("/anime") || low.contains("/drama/") || low.contains("/dramas/") ||
            low.contains("lang=") || low.contains("region=in")

        val filterCodes = tmdbLangCodesForFilter(langFilter)
        if (!isFixedRegionRow && filterCodes.size > 1) {
            val extra = when {
                low.contains("/genre/action") -> "&with_genres=28,80&without_genres=16,27,10749,878"
                low.contains("/genre/scifi") -> "&with_genres=878,14&without_genres=16,27"
                low.contains("/genre/horror") -> "&with_genres=27,9648&without_genres=16,35,10749"
                low.contains("/genre/romance") -> "&with_genres=10749&without_genres=16,27,28"
                else -> "&without_genres=16"
            }
            val p1 = fetchTmdbMultiLangCandidates(filterCodes, page, isTv, requestUrl, extra)
            var unique = filterAndClaimUniqueHomeCards(p1, dedupeAcrossRows, 20)
            if (unique.size < 12 && page == 1) {
                val p2 = fetchTmdbMultiLangCandidates(filterCodes, 2, isTv, requestUrl, extra)
                unique = unique + filterAndClaimUniqueHomeCards(p2, true, 20 - unique.size)
            }
            return unique
        }

        val singleLangParam = if (!isFixedRegionRow && filterCodes.size == 1) {
            "&with_original_language=${filterCodes.first()}"
        } else ""

        fun buildEndpoint(targetPage: Int): String = when {
            low.contains("/cinema/spotlight") || low.contains("list=now_playing") ->
                "$tmdbBaseUrl/movie/now_playing?api_key=$tmdbApiKey&page=$targetPage${if (langFilter == "HI") "&region=IN" else ""}"
            low.endsWith("/tv") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey$singleLangParam$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.endsWith("/anime") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_genres=16&with_original_language=ja$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.endsWith("/dramas") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_original_language=ko|zh|tr$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.endsWith("/genres") || low.endsWith("/universes") || low.endsWith("/studios") ->
                "$tmdbBaseUrl/trending/all/week?api_key=$tmdbApiKey&page=$targetPage"
            low.contains("/genre/superhero") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey&with_genres=28,878,12$singleLangParam$movieRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/genre/mind-bending") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey&with_genres=9648,53,878$singleLangParam$movieRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/bollywood/hits") || low.contains("region=in") || low.contains("lang=hi") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey&with_original_language=hi&primary_release_date.lte=$today&vote_count.gte=12&sort_by=popularity.desc&page=$targetPage"
            low.contains("/hollywood/picks") || low.contains("lang=en") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey&with_original_language=en&without_genres=16,27,10749$movieRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/series/top") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey$singleLangParam&without_genres=16&without_original_language=ko,zh$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/ott/netflix") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_networks=213$singleLangParam&without_genres=16$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/ott/prime") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_networks=1024$singleLangParam&without_genres=16$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/anime") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_genres=16&with_original_language=ja$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/drama/korean") || low.contains("/dramas/korean") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_original_language=ko&without_genres=16$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/drama/chinese") || low.contains("/dramas/chinese") ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey&with_original_language=zh&without_genres=16$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/genre/action") || low.contains("genre=action") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey&with_genres=28,80&without_genres=16,27,10749,878$singleLangParam$movieRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/genre/scifi") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey&with_genres=878,14&without_genres=16,27$singleLangParam$movieRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/genre/horror") || low.contains("genre=horror") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey&with_genres=27,9648&without_genres=16,35,10749$singleLangParam$movieRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/genre/romance") || low.contains("genre=romance") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey&with_genres=10749&without_genres=16,27,28$singleLangParam$movieRelFilter&sort_by=popularity.desc&page=$targetPage"
            low.contains("/upcoming/soon") || low.contains("list=upcoming") ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey$singleLangParam&primary_release_date.gte=$today&sort_by=popularity.desc&page=$targetPage"
            low.contains("/trending") ->
                "$tmdbBaseUrl/trending/all/week?api_key=$tmdbApiKey&page=$targetPage"
            isTv ->
                "$tmdbBaseUrl/discover/tv?api_key=$tmdbApiKey$singleLangParam$tvRelFilter&sort_by=popularity.desc&page=$targetPage"
            else ->
                "$tmdbBaseUrl/discover/movie?api_key=$tmdbApiKey$singleLangParam$movieRelFilter&sort_by=popularity.desc&page=$targetPage"
        }

        val p1 = fetchTmdbSinglePageCandidates(buildEndpoint(page), isTv, low, posterBase)
        var unique = filterAndClaimUniqueHomeCards(p1, dedupeAcrossRows, 20)
        if (unique.size < 14 && page == 1) {
            val p2 = fetchTmdbSinglePageCandidates(buildEndpoint(2), isTv, low, posterBase)
            unique = unique + filterAndClaimUniqueHomeCards(p2, true, 20 - unique.size)
        }
        return unique
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page == 1) com.lagradost.cloudstream3.CloudStreamApp.context?.let {
            com.hungrysturdy.support.CommunitySupport.onProviderOpened(it, "MovieFox")
        }
        val ctx = ctxOrNull()
        val langFilter = activeLanguageFilter()

        // Reset cross-row dedup session cleanly on first enabled category refresh or after 90s
        if (page == 1) {
            val firstPath = MovieFoxSettingsDialog.getHomeSections(ctx).firstOrNull()?.first.orEmpty()
            val now = System.currentTimeMillis()
            if ((firstPath.isNotBlank() && request.data.endsWith(firstPath)) || now - homeSessionResetMs > 90_000L) {
                homeSessionSeenIds.clear()
                homeSessionSeenPosters.clear()
                homeSessionSeenTitles.clear()
                homeSessionResetMs = now
            }
        }

        // Direct TMDB Catalog Engine: Zero Duplicate Posters + Zero Duplicate Categories/Genres!
        var items = fetchTmdbFallbackHomeItems(request.data, page, langFilter)

        if (ctx != null && MovieFoxSettingsDialog.isShuffleHomeCategories(ctx)) {
            items = items.shuffled()
        }

        val home = if (items.isNotEmpty()) listOf(HomePageList(request.name, items)) else emptyList()
        return newHomePageResponse(home, hasNext = items.isNotEmpty())
    }

    private fun toSearchResult(element: Element): SearchResponse? {
        val href = element.attr("href").trim()
        if (href.isBlank()) return null

        val rawText = element.text().trim()
        if (rawText.lowercase() in ignoredLinkTexts) return null

        val article = element.closest("article")
        val img = element.selectFirst("img") ?: article?.selectFirst("img")
        val isSpecialCard = href.contains("/universe") || href.contains("/channel/")
        if (img == null && !isSpecialCard) return null

        val ariaTitle = element.attr("aria-label")
            .replace(Regex("^Number \\d+:\\s*"), "")
            .substringBefore(" (20")
            .substringBefore(" (19")
            .trim()

        val imgAlt = img?.attr("alt")?.trim().orEmpty()
        val headingTitle = article?.selectFirst("h3, h4")?.text()?.trim().orEmpty()
        val title = cleanDisplayTitle(ariaTitle.ifEmpty { imgAlt }.ifEmpty { headingTitle }.ifEmpty { rawText })
        if (title.isBlank() || title.lowercase() in ignoredLinkTexts) return null

        val poster: String? = img?.let {
            it.attr("src").ifEmpty { it.attr("data-src") }.ifEmpty { it.attr("srcset").substringBefore(" ") }
        }?.takeIf { it.startsWith("http") }

        val fixedUrl = if (href.startsWith("http")) href else "$mainUrl/${href.trimStart('/')}"
        val cfType = article?.attr("data-cf-type").orEmpty()

        val type = when {
            fixedUrl.contains("/anime/") -> TvType.Anime
            fixedUrl.contains("/dramas/") || fixedUrl.contains("/channel/") -> TvType.AsianDrama
            cfType.equals("tv", true) ||
                fixedUrl.contains("/tv/") ||
                fixedUrl.contains("/series/") ||
                fixedUrl.contains("/universe") -> TvType.TvSeries
            else -> TvType.Movie
        }

        return if (type != TvType.Movie) {
            newTvSeriesSearchResponse(title, fixedUrl, type) { this.posterUrl = poster }
        } else {
            newMovieSearchResponse(title, fixedUrl, type) { this.posterUrl = poster }
        }
    }

    private suspend fun fetchPersonFilmography(personId: Int, posterBase: String): List<SearchResponse> {
        if (personId <= 0) return emptyList()
        val endpoint = "$tmdbBaseUrl/person/$personId/combined_credits?api_key=$tmdbApiKey&language=en-US"
        val raw = safeGetText(endpoint, timeoutSec = currentTimeoutSec(15L), retries = 1, sourceTag = "TMDB_PERSON")
            .orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val all = ArrayList<TmdbCardCandidate>()
        val seen = HashSet<String>()
        fun addCredits(arrayName: String) {
            val arr = json.optJSONArray(arrayName) ?: return
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optInt("id", 0)
                if (id <= 0 || !seen.add("${item.safeStr("media_type")}:$id")) continue
                parseTmdbCandidate(item, false, "", posterBase)?.let { all += it }
            }
        }
        addCredits("cast")
        addCredits("crew")
        return all.sortedWith(compareByDescending<TmdbCardCandidate> { it.popularity }
            .thenBy { it.response.name.lowercase(Locale.US) })
            .map { it.response }
            .distinctBy { it.url }
            .take(40)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchStart = System.currentTimeMillis()
        val langFilter = activeLanguageFilter()
        val preferredCodes = tmdbLangCodesForFilter(langFilter).toSet()
        val timeoutSec = currentTimeoutSec(25L)
        val encoded = safeEncode(query)
        val posterBase = currentTmdbPosterBase()

        // TMDB Multi-Search with strict poster & title deduplication + 19-language boost
        val tmdbUrl = "$tmdbBaseUrl/search/multi?api_key=$tmdbApiKey&query=$encoded&page=1"
        val tmdbRaw = safeGetText(tmdbUrl, timeoutSec = timeoutSec, sourceTag = "TMDB").orEmpty()
        val results = runCatching { JSONObject(tmdbRaw).optJSONArray("results") }.onFailure {
            if (tmdbRaw.isNotBlank()) MovieFoxSettingsDialog.logParsing("TMDB", tmdbUrl, "SEARCH_JSON", it)
        }.getOrNull()

        if (results != null && results.length() > 0) {
            val scored = mutableListOf<Triple<Int, Double, TmdbCardCandidate>>()
            val personMatches = mutableListOf<JSONObject>()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                if (item.safeStr("media_type").equals("person", true)) {
                    personMatches += item
                    continue
                }
                val origLang = item.safeStr("original_language").lowercase(Locale.US)
                val cand = parseTmdbCandidate(item, false, "", posterBase) ?: continue
                val langBoost = if (preferredCodes.isNotEmpty() && origLang in preferredCodes) 2 else 0
                scored.add(Triple(langBoost, cand.popularity, cand))
            }
            // Actor chips in the detail page search by name.  A direct TMDB
            // person match opens that person's combined movie/series credits.
            val exactPerson = personMatches.firstOrNull { person ->
                normalizeTitleKey(person.safeStr("name")) == normalizeTitleKey(query)
            }
            if (exactPerson != null) {
                val filmography = fetchPersonFilmography(exactPerson.optInt("id", 0), posterBase)
                if (filmography.isNotEmpty()) {
                    MovieFoxSettingsDialog.logSearch("TMDB_PERSON", query, filmography.size, System.currentTimeMillis() - searchStart)
                    return filmography
                }
            }
            if (scored.isNotEmpty()) {
                val ranked = scored
                    .sortedWith(compareByDescending<Triple<Int, Double, TmdbCardCandidate>> { it.first }.thenByDescending { it.second })
                    .map { it.third }
                val finalList = filterAndClaimUniqueHomeCards(ranked, dedupeAcrossRows = false, maxCount = 30)
                MovieFoxSettingsDialog.logSearch("TMDB", query, finalList.size, System.currentTimeMillis() - searchStart)
                return finalList
            }
        }

        // Secondary fallback to moviefox.pro search
        val searchUrl = applyLanguageQueryParam("$mainUrl/search?q=$encoded", langFilter)
        val html = safeGetText(searchUrl, timeoutSec = timeoutSec, sourceTag = "moviefox").orEmpty()
        if (html.isNotBlank()) {
            val document = Jsoup.parse(html, mainUrl)
            val elements = document.select(
                "article[data-cf] a[aria-label][href], a[href*=/universes/], a[href*=/universe/], a[href*=/channel/]"
            ).ifEmpty {
                document.select("a[href*=/movie/], a[href*=/tv/], a[href*=/dramas/], a[href*=/anime/], a[href*=/series/]")
            }
            val parsed = elements.mapNotNull { toSearchResult(it) }
                .distinctBy { it.url }
                .distinctBy { it.posterUrl ?: it.url }
            if (parsed.isNotEmpty()) {
                MovieFoxSettingsDialog.logSearch("moviefox", query, parsed.size, System.currentTimeMillis() - searchStart)
                return parsed
            }
        }
        return emptyList()
    }

    private fun extractSeriesId(url: String): String? {
        return Regex("-(?:movie|tv|dramas|anime|series)-(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)
            ?: Regex("/(?:movie|tv|dramas|anime|series)/(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)
            ?: Regex("[?&]id=(\\d+)").find(url)?.groupValues?.get(1)
            ?: Regex("-(\\d+)(?:\\?|$)").find(url)?.groupValues?.get(1)
    }

    private fun extractUnescapedFlightText(rawHtml: String): String {
        val sb = StringBuilder()
        Regex("""self\.__next_f\.push\(\[\d+,"((?:\\.|[^"\\])*)"\]\)""").findAll(rawHtml).forEach { m ->
            val unescaped = runCatching { JSONObject("{\"v\":\"${m.groupValues[1]}\"}").getString("v") }
                .getOrDefault(m.groupValues[1])
            sb.append(unescaped).append('\n')
        }
        return if (sb.isNotEmpty()) sb.toString() else rawHtml
    }

    override suspend fun load(url: String): LoadResponse {
        // 1. Live TV Channel handler
        if (url.contains("/live/ch?d=")) {
            val b64 = url.substringAfter("d=").substringBefore("&")
            val json = runCatching {
                JSONObject(String(Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8))
            }.getOrNull() ?: JSONObject()
            val chName = json.safeStr("n", "Indian Live TV")
            val chLogo = json.safeStr("l")
            val chStream = json.safeStr("u")
            val chGroup = json.safeStr("g", "Indian Live TV")
            val liveData = JSONObject()
                .put("isLive", true)
                .put("title", chName)
                .put("streamUrl", chStream)
                .put("url", url)
                .toString()
            return newMovieLoadResponse(chName, url, TvType.Live, liveData) {
                this.posterUrl = chLogo.takeIf { it.startsWith("http") }
                this.backgroundPosterUrl = chLogo.takeIf { it.startsWith("http") }
                this.plot = "📡 Live Indian Broadcast • Category: $chGroup"
                this.tags = listOf(chGroup, "Live TV", "India")
            }
        }

        val timeoutSec = currentTimeoutSec(25L)
        val type = when {
            url.contains("/anime/") -> TvType.Anime
            url.contains("/dramas/") || url.contains("/channel/") -> TvType.AsianDrama
            url.contains("/trailer/tv-") || url.contains("/tv/") || url.contains("/series/") || url.contains("/universe") -> TvType.TvSeries
            else -> TvType.Movie
        }
        val isTv = type != TvType.Movie

        // Extract TMDB ID directly from URL first; only hit moviefox.pro if ID is missing
        var tmdbId = extractSeriesId(url)
        var htmlTitle = ""
        var htmlImdb = ""
        var htmlPosterPath: String? = null
        var htmlBackdropPath: String? = null
        var htmlPlot = ""

        if (tmdbId.isNullOrBlank()) {
            val responseText = safeGetText(url, timeoutSec = timeoutSec, sourceTag = "moviefox").orEmpty()
            if (responseText.isNotBlank()) {
                val document = Jsoup.parse(responseText, mainUrl)
                val flightText = extractUnescapedFlightText(responseText)
                htmlTitle = cleanDisplayTitle(
                    document.selectFirst("h1")?.text()?.trim().orEmpty()
                        .ifEmpty { Regex("\"title\":\"([^\"]+)\"").find(flightText)?.groupValues?.get(1).orEmpty() }
                        .ifEmpty { document.select("title").text().trim() }
                )
                tmdbId = Regex("\"tmdbId\":(\\d+)").find(flightText)?.groupValues?.get(1) ?: extractSeriesId(url)
                htmlImdb = Regex("\"imdbId\":\"(tt\\d+)\"").find(flightText)?.groupValues?.get(1)
                    ?: Regex("tt\\d{6,10}").find(responseText)?.value.orEmpty()
                htmlPosterPath = Regex("\"posterPath\":\"(/[^\"\\\\]+)\"").find(flightText)?.groupValues?.get(1)
                htmlBackdropPath = Regex("\"backdropPath\":\"(/[^\"\\\\]+)\"").find(flightText)?.groupValues?.get(1)
                htmlPlot = Regex("\"overview\":\"((?:\\\\.|[^\"\\\\])*)\"")
                    .find(flightText)?.groupValues?.get(1)
                    ?.let { raw -> runCatching { JSONObject("{\"v\":\"$raw\"}").getString("v") }.getOrDefault(raw) }
                    ?.trim().orEmpty()
            }
        }

        // Always fetch rich TMDB details whenever we have a TMDB ID (guarantees matched poster, banner, plot, year, genres & episodes!)
        val tmdbObj: JSONObject? = if (!tmdbId.isNullOrBlank()) {
            val tmdbPath = if (isTv) "tv/$tmdbId" else "movie/$tmdbId"
            val tmdbEndpoint = "$tmdbBaseUrl/$tmdbPath?api_key=$tmdbApiKey&append_to_response=external_ids,recommendations,videos,credits"
            val tmdbJsonStr = safeGetText(tmdbEndpoint, timeoutSec = timeoutSec, sourceTag = "TMDB").orEmpty()
            runCatching { JSONObject(tmdbJsonStr) }.onFailure {
                if (tmdbJsonStr.isNotBlank()) MovieFoxSettingsDialog.logParsing("TMDB", tmdbEndpoint, "LOAD_JSON", it)
            }.getOrNull()
        } else null

        val fallbackTitle = cleanDisplayTitle(
            htmlTitle.ifBlank { url.substringAfterLast("/").substringBefore("?").replace("-", " ") }
        ).ifBlank { "Title" }

        val title = cleanDisplayTitle(
            tmdbObj?.safeStr("title")?.ifBlank { tmdbObj.safeStr("name") }.orEmpty().ifBlank { fallbackTitle }
        )
        val imdbId = tmdbObj?.optJSONObject("external_ids")?.safeStr("imdb_id").orEmpty()
            .ifBlank { tmdbObj?.safeStr("imdb_id").orEmpty() }
            .ifBlank { htmlImdb }

        val posterPath = tmdbObj?.safeStr("poster_path")?.takeIf { it.startsWith("/") } ?: htmlPosterPath
        val backdropPath = tmdbObj?.safeStr("backdrop_path")?.takeIf { it.startsWith("/") } ?: htmlBackdropPath
        val (poster, banner) = resolvePosterAndBanner(tmdbId, isTv, posterPath, backdropPath, imdbId)

        val plot = tmdbObj?.safeStr("overview").orEmpty().ifBlank { htmlPlot }
        val dateStr = tmdbObj?.safeStr("release_date").orEmpty().ifBlank { tmdbObj?.safeStr("first_air_date").orEmpty() }
        val releaseYear = dateStr.take(4).toIntOrNull()
        val runtimeMin = tmdbObj?.optInt("runtime", 0)?.takeIf { it > 0 }
            ?: tmdbObj?.optJSONArray("episode_run_time")?.optInt(0, 0)?.takeIf { it > 0 }

        val trailerUrl = officialTrailerUrl(tmdbObj)
        val originalScore = tmdbScore(tmdbObj)
        val castActors = parseTmdbActors(tmdbObj)

        val genreList = mutableListOf<String>()
        tmdbObj?.optJSONArray("genres")?.let { gArr ->
            for (i in 0 until gArr.length()) {
                val gName = gArr.optJSONObject(i)?.safeStr("name").orEmpty()
                if (gName.isNotBlank()) genreList.add(gName)
            }
        }

        val posterBase = currentTmdbPosterBase()
        val recs = mutableListOf<SearchResponse>()
        tmdbObj?.optJSONObject("recommendations")?.optJSONArray("results")?.let { rArr ->
            for (i in 0 until rArr.length().coerceAtMost(12)) {
                val rObj = rArr.optJSONObject(i) ?: continue
                parseTmdbSearchItem(rObj, isTv, url.lowercase(), posterBase)?.second?.let { recs.add(it) }
            }
        }

        val origLang = tmdbObj?.safeStr("original_language").orEmpty().lowercase(Locale.US)

        if (!isTv) {
            return newMovieLoadResponse(title, url, TvType.Movie, encodeLoadData(url, title, tmdbId, imdbId, false, origLang = origLang)) {
                trailerUrl?.let { addTrailer(it) }
                this.posterUrl = poster
                this.backgroundPosterUrl = banner ?: poster
                this.plot = plot
                this.year = releaseYear
                this.score = originalScore
                castActors.takeIf { it.isNotEmpty() }?.let { addActors(it) }
                if (genreList.isNotEmpty()) this.tags = genreList
                if (runtimeMin != null) this.duration = runtimeMin
                if (recs.isNotEmpty()) this.recommendations = recs
            }
        }

        val episodes = mutableListOf<Episode>()
        val seasonsArr = tmdbObj?.optJSONArray("seasons")
        val cleanBaseUrl = url.substringBefore("?")
        if (seasonsArr != null && !tmdbId.isNullOrBlank()) {
            val validSeasons = mutableListOf<Pair<Int, Int>>()
            for (i in 0 until seasonsArr.length()) {
                val sObj = seasonsArr.optJSONObject(i) ?: continue
                val sNum = sObj.optInt("season_number", 0)
                val epCount = sObj.optInt("episode_count", 0)
                if (sNum > 0 && epCount > 0) validSeasons.add(sNum to epCount)
            }
            val detailedSeasons = supervisorScope {
                validSeasons.take(5).map { (sNum, _) ->
                    async(Dispatchers.IO) {
                        val sRaw = safeGetText(
                            "$tmdbBaseUrl/tv/$tmdbId/season/$sNum?api_key=$tmdbApiKey",
                            timeoutSec = currentTimeoutSec(15L),
                            sourceTag = "TMDB"
                        ).orEmpty()
                        sNum to runCatching { JSONObject(sRaw).optJSONArray("episodes") }.getOrNull()
                    }
                }.awaitAll().toMap()
            }
            for ((sNum, epCount) in validSeasons) {
                val epArr = detailedSeasons[sNum]
                if (epArr != null && epArr.length() > 0) {
                    for (j in 0 until epArr.length()) {
                        val epObj = epArr.optJSONObject(j) ?: continue
                        val eNum = epObj.optInt("episode_number", j + 1)
                        val eTitle = epObj.safeStr("name").ifBlank { "Episode $eNum" }
                        val ePlot = epObj.safeStr("overview")
                        val stillPath = epObj.safeStr("still_path")
                        val stillUrl = if (stillPath.startsWith("/")) "$posterBase$stillPath" else poster
                        val epData = encodeLoadData("$cleanBaseUrl?season=$sNum&episode=$eNum", title, tmdbId, imdbId, true, sNum, eNum, origLang)
                        episodes.add(newEpisode(epData) {
                            this.name = eTitle
                            this.season = sNum
                            this.episode = eNum
                            this.posterUrl = stillUrl
                            this.description = ePlot
                        })
                    }
                } else {
                    for (eNum in 1..epCount) {
                        val epData = encodeLoadData("$cleanBaseUrl?season=$sNum&episode=$eNum", title, tmdbId, imdbId, true, sNum, eNum, origLang)
                        episodes.add(newEpisode(epData) {
                            this.name = "Episode $eNum"
                            this.season = sNum
                            this.episode = eNum
                            this.posterUrl = poster
                        })
                    }
                }
            }
        }
        if (episodes.isEmpty()) {
            for (s in 1..2) {
                for (e in 1..12) {
                    val epData = encodeLoadData("$cleanBaseUrl?season=$s&episode=$e", title, tmdbId, imdbId, true, s, e, origLang)
                    episodes.add(newEpisode(epData) {
                        this.name = "Episode $e"
                        this.season = s
                        this.episode = e
                        this.posterUrl = poster
                    })
                }
            }
        }

        return newTvSeriesLoadResponse(title, url, type, episodes) {
            trailerUrl?.let { addTrailer(it) }
            this.posterUrl = poster
            this.backgroundPosterUrl = banner ?: poster
            this.plot = plot
            this.year = releaseYear
            this.score = originalScore
            castActors.takeIf { it.isNotEmpty() }?.let { addActors(it) }
            if (genreList.isNotEmpty()) this.tags = genreList
            if (runtimeMin != null) this.duration = runtimeMin
            if (recs.isNotEmpty()) this.recommendations = recs
        }
    }

    private data class LinkContext(
        val pageTitle: String,
        val searchQueryTitle: String,
        val isTv: Boolean,
        val season: Int,
        val episode: Int,
        val imdbId: String,
        val candidateIds: List<String>,
        val watchUrl: String,
        val baseHeaders: Map<String, String>,
        val reqTimeoutSec: Long,
        val downloadOnly: Boolean,
        val langFilter: String,
        val origLang: String,
        val showAllAudio: Boolean,
        val titleMatchAudio: Boolean,
        val hideCam: Boolean,
        val maxFileSizeGb: Int,
        val linkStyle: String,
        val skipSdhSubs: Boolean,
        val allow4k: Boolean,
        val allow1080: Boolean,
        val allow720: Boolean,
        val allow480: Boolean,
        val seenUrls: MutableSet<String>
    )

    private fun cleanSearchTitle(raw: String): String {
        return raw
            .replace(Regex("""\s*\((?:19|20)\d{2}\)\s*"""), " ")
            .replace(Regex("""\s*\[[^\]]*\]\s*"""), " ")
            .replace(Regex("""(?i)\b(?:hindi\s*dubbed|dual\s*audio|multi\s*audio|full\s*movie|watch\s*online|web-?dl|bluray|hdrip)\b"""), " ")
            .replace(":", " ")
            .replace("–", " ")
            .replace("—", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun searchTitleVariants(lc: LinkContext): List<String> {
        val out = linkedSetOf<String>()
        val primary = lc.searchQueryTitle.trim()
        if (primary.isNotBlank()) out.add(primary)
        if (lc.pageTitle.contains(":")) {
            val afterColon = cleanSearchTitle(lc.pageTitle.substringAfter(":"))
            if (afterColon.length >= 4) out.add(afterColon)
            val beforeColon = cleanSearchTitle(lc.pageTitle.substringBefore(":"))
            if (beforeColon.length >= 4 && afterColon.length < 4) out.add(beforeColon)
        }
        return out.toList()
    }

    private fun normalizeTitleKey(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.lowercase()
            .replace(Regex("""\b(19|20)\d{2}\b"""), " ")
            .replace(Regex("""(?i)\b(?:season|part|chapter|vol|volume|s|ep|episode)\s*\d+\b"""), " ")
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()
    }

    private fun titleMatchesCandidate(candidateTitle: String?, targetTitle: String): Boolean {
        val cNorm = normalizeTitleKey(candidateTitle)
        val tNorm = normalizeTitleKey(targetTitle)
        if (tNorm.isBlank()) return true
        if (cNorm.isBlank()) return false
        if (cNorm == tNorm || cNorm.contains(tNorm) || tNorm.contains(cNorm)) return true
        if (targetTitle.contains(":")) {
            val subNorm = normalizeTitleKey(targetTitle.substringAfter(":"))
            if (subNorm.length >= 5 && (cNorm.contains(subNorm) || subNorm.contains(cNorm))) return true
        }
        val tWords = tNorm.split(" ").filter { it.length >= 2 && it !in titleStopWords }.distinct()
        val cWords = cNorm.split(" ").filter { it.length >= 2 && it !in titleStopWords }.toSet()
        if (tWords.isEmpty()) return cNorm.isNotBlank()
        val required = if (tWords.size <= 2) tWords.size else minOf(3, (tWords.size + 1) / 2)
        return tWords.count { it in cWords } >= required
    }

    private fun normalizeUrl(rawUrl: String, baseHost: String): String {
        val trimmed = rawUrl.replace("\\/", "/").replace("&amp;", "&").trim()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> "${baseHost.trimEnd('/')}/${trimmed.trimStart('/')}"
        }
    }

    private fun isQualityAllowed(lc: LinkContext, qualityValue: Int, label: String): Boolean {
        if (!lc.allow4k && !lc.allow1080 && !lc.allow720 && !lc.allow480) return true
        val hasTag = Regex("""\b(2160|1440|1080|720|480|360|4k|uhd|fhd|hd)\b""", RegexOption.IGNORE_CASE).containsMatchIn(label)
        if (!hasTag) return true
        return when {
            qualityValue >= Qualities.P1440.value -> lc.allow4k
            qualityValue >= Qualities.P1080.value -> lc.allow1080
            qualityValue >= Qualities.P720.value -> lc.allow720
            else -> lc.allow480
        }
    }

    private fun subServerKeyForHost(hostLower: String): String? = when {
        hostLower.contains("gdflix") -> "gdflix"
        hostLower.contains("gdlink") -> "gdlink"
        hostLower.contains("fastdl") || hostLower.contains("hubcdn") -> "fastdl"
        hostLower.contains("vcloud") -> "vcloud"
        hostLower.contains("hubcloud") || hostLower.contains("mcloud") || hostLower.contains("vicloud") || hostLower.contains("hubstream") -> "hubcloud"
        hostLower.contains("gamerxyt") || hostLower.contains("hubdrive") -> "gamerxyt"
        hostLower.contains("pixeldrain") -> "pixeldrain"
        hostLower.contains("xcloud") -> "xcloud"
        hostLower.contains("drive.google.com") || hostLower.contains("googleusercontent") -> "gdrive"
        hostLower.contains("filebee") || hostLower.contains("filepress") || hostLower.contains("fpgo") -> "filepress"
        hostLower.contains("vegadrive") || hostLower.contains("skydrop") -> "vegadrive"
        hostLower.contains("gofile") -> "gofile"
        hostLower.contains("streamtape") || hostLower.contains("stape.") || hostLower.contains("strtape") || hostLower.contains("shavetape") -> "streamtape"
        hostLower.contains("voe.") -> "voe"
        hostLower.contains("linksmod") || hostLower.contains("howblogs") -> "link_wrappers"
        hostLower.contains("vikingfile") || hostLower.contains("buzzheavier") || hostLower.startsWith("transfer.") -> "file_hosts"
        hostLower.contains("fuckingfast") || hostLower.contains("hbplay.pages.dev") || hostLower.contains("goflix.sbs") -> "buzz_hb_go"
        hostLower.contains("nxstreamhub") || hostLower.contains("itsnitrox") || hostLower.contains("vibuxer") || hostLower.contains("vidprime") -> "basejwp"
        hostLower.contains("luluvid") || hostLower.contains("lulustream") || hostLower.contains("luluvdo") ||
            hostLower.contains("vidara") || hostLower.contains("rabbitstream") || hostLower.contains("upcloud") ||
            hostLower.contains("megacloud") || hostLower.contains("streamwish") || hostLower.contains("filemoon") ||
            hostLower.contains("earnvids") || hostLower.contains("dingtezuni") || hostLower.contains("upbolt") ||
            hostLower.contains("abyss") || hostLower.contains("short.icu") || hostLower.contains("lplaygo") || hostLower.contains("vidmoly") -> "jwp_embeds"
        else -> null
    }

    private fun isUrlAllowedBySubServer(url: String): Boolean {
        val h = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        val key = subServerKeyForHost(h) ?: return true
        return isExtOn(key)
    }

    private fun pickCustomExtractor(url: String): ExtractorApi? {
        val h = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        if (h.isBlank() || !isUrlAllowedBySubServer(url)) return null
        return when {
            MovieFoxMaster.family(url, "linksmod", "hubdrive", "howblogs", "fastdl", "fastdlserver", "mcloud", "vicloud") -> MovieFoxMasterHost()
            MovieFoxMaster.family(url, "gofile") -> Gofile()
            MovieFoxMaster.family(url, "fibwatch") -> MovieFoxFibwatchExtractor()
            MovieFoxMaster.family(url, "xpass") -> MovieFoxXpassExtractor()
            MovieFoxMaster.family(url, "ctgmovies") -> MovieFoxCtgExtractor()
            h == "video-seed.xyz" && isExtOn("uhd_drive") -> MovieFoxVideoSeed()
            h.startsWith("driveleech.") && isExtOn("uhd_drive") -> Driveleech()
            h.startsWith("driveseed.") && isExtOn("uhd_drive") -> Driveseed()
            h == "hubstream.dad" && isExtOn("hubcloud") -> MovieFoxHubstreamDad()
            h == "hubstream.art" && isExtOn("hubcloud") -> Hubstream()
            h.contains("pixeldrain.dev") -> PixeldrainDevExtractor()
            h.contains("pixeldrain") -> PixeldrainExtractor()
            h.contains("vcloud") -> VCloud()
            h.contains("hubcloud") -> KatHubCloudExtractor()
            h.contains("gamerxyt") -> GamerXYTExtractor()
            h.contains("gdflix") -> KatGDFlixExtractor()
            h.contains("gdlink") -> GDLink()
            h.contains("fastdlserver") -> KatFastDlServer()
            h.contains("fuckingfast") -> KatFuckingFastExtractor()
            h.contains("hbplay.pages.dev") -> KatHBPlayExtractor()
            h.contains("goflix.sbs") -> KatGoFlixExtractor()
            h.contains("voe.") -> VoeExtractor()
            (h.contains("streamtape") || h.contains("stape.") || h.contains("strtape") || h.contains("shavetape")) -> StreamTapeExtractor()
            h.contains("nxstreamhub") -> NxStreamHubExtractor()
            h.contains("itsnitrox") -> NitroxExtractor()
            h.contains("vibuxer") -> VibuxerExtractor()
            h.contains("vidprime") -> VidPrimeExtractor()
            (h.contains("luluvid") || h.contains("lulustream") || h.contains("luluvdo")) -> LuluVidExtractor()
            h.contains("vidara") -> VidaraExtractor()
            h.contains("rabbitstream") -> RabbitstreamExtractor()
            h.contains("upcloud") -> UpCloudExtractor()
            h.contains("megacloud") -> MegaCloudExtractor()
            h.contains("streamwish") -> StreamWishExtractor()
            h.contains("filemoon") -> FilemoonExtractor()
            (h.contains("earnvids") || h.contains("dingtezuni")) -> EarnVidsExtractor()
            h.contains("upbolt") -> UpBoltExtractor()
            (h.contains("abyss") || h.contains("short.icu")) -> AbyssExtractor()
            h.contains("lplaygo") -> LPlayGoExtractor()
            h.contains("vidmoly") -> VidMolyExtractor()
            else -> null
        }
    }

    // Built-in GDFlix recovery fallback when KatGDFlixExtractor fails on new GDFlix domains/HTML!
    private suspend fun resolveGdflixDirectFallback(
        sourceTag: String,
        gdUrl: String,
        referer: String,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit,
        qualityHint: Int
    ) {
        if (!isExtOn("gdflix")) return
        val html = safeGetText(
            gdUrl,
            mapOf("Referer" to referer),
            timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
            retries = 1,
            sourceTag = "gdflix",
            useCloudflareBypass = true
        ).orEmpty()
        if (html.isBlank()) return
        val origin = runCatching { URI(gdUrl).let { "${it.scheme}://${it.host}" } }.getOrDefault(gdUrl)

        // Check JS redirect inside GDFlix
        Regex("""window\.location\.replace\(\s*["']([^"']+)["']\s*\)""").find(html)?.groupValues?.get(1)?.let { next ->
            val nextUrl = normalizeUrl(next, origin)
            if (nextUrl != gdUrl && nextUrl.startsWith("http")) {
                val subHtml = safeGetText(nextUrl, mapOf("Referer" to gdUrl), timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "gdflix").orEmpty()
                if (subHtml.isNotBlank()) extractGdflixPageLinks(sourceTag, subHtml, nextUrl, lc, emitSub, emitLink, qualityHint)
                return
            }
        }
        extractGdflixPageLinks(sourceTag, html, gdUrl, lc, emitSub, emitLink, qualityHint)
    }

    private suspend fun extractGdflixPageLinks(
        sourceTag: String,
        html: String,
        pageUrl: String,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit,
        qualityHint: Int
    ) {
        val origin = runCatching { URI(pageUrl).let { "${it.scheme}://${it.host}" } }.getOrDefault(pageUrl)
        val doc = Jsoup.parse(html, pageUrl)

        // Direct Google / R2 / Pixeldrain / Instant links
        doc.select("a[href]").forEach { a ->
            val txt = a.text().trim()
            val href = normalizeUrl(a.attr("href").trim(), origin)
            if (!href.startsWith("http") || href == pageUrl || txt.contains("Zip", true)) return@forEach
            when {
                href.contains("googleusercontent.com", true) || href.contains("r2.dev", true) ||
                    href.contains(".m3u8", true) || href.contains(".mp4", true) ||
                    href.contains(".mkv", true) || href.contains(".webm", true) -> {
                    if (lc.seenUrls.add(href)) {
                        val directType = when {
                            href.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                            href.contains(".mpd", true) -> ExtractorLinkType.DASH
                            else -> ExtractorLinkType.VIDEO
                        }
                        emitLink(
                            newExtractorLink(sourceTag, "$sourceTag [GDFlix Direct]", href, directType) {
                                this.referer = "$origin/"
                                this.quality = qualityHint
                                this.headers = mapOf("User-Agent" to effectiveUa, "Referer" to "$origin/")
                            }
                        )
                    }
                }
                href.contains("pixeldrain", true) && isExtOn("pixeldrain") -> {
                    val pId = href.substringBefore("?").substringAfterLast("/")
                    if (pId.length >= 6) {
                        val pDirect = "https://pixeldrain.com/api/file/$pId"
                        if (lc.seenUrls.add(pDirect)) {
                            emitLink(
                                newExtractorLink(sourceTag, "$sourceTag [GDFlix Pixeldrain]", pDirect, ExtractorLinkType.VIDEO) {
                                    this.referer = "https://pixeldrain.com/"
                                    this.quality = qualityHint
                                    this.headers = mapOf("User-Agent" to effectiveUa)
                                }
                            )
                        }
                    }
                }
                (href.contains("/zfile/", true) || href.contains("/wfile/", true) || txt.contains("Instant", true) || txt.contains("Cloud", true)) && !href.contains("gdflix", true) -> {
                    dispatchEmbedOrDirect(sourceTag, "GDFlix Mirror", href, pageUrl, lc, emitSub, emitLink, qualityHint)
                }
            }
        }
    }

    private suspend fun dispatchEmbedOrDirect(
        sourceTag: String,
        serverLabel: String,
        targetUrl: String,
        referer: String,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit,
        qualityHint: Int = Qualities.P1080.value,
        extraHeaders: Map<String, String> = emptyMap(),
        audioTracks: List<Any> = emptyList()
    ) {
        if (!targetUrl.startsWith("http") || isJunkCandidateUrl(targetUrl) || !isUrlAllowedBySubServer(targetUrl)) return

        if (targetUrl.contains("xcloud", true) || targetUrl.contains(".workers.dev/hls/", true) || targetUrl.contains(".workers.dev/m3u8/", true)) {
            if (isExtOn("xcloud")) {
                extractXCloudForMovieFox(sourceTag, targetUrl, lc, emitSub, emitLink)
            }
            return
        }

        if (MovieFoxMaster.media(targetUrl)) {
            if (!lc.seenUrls.add(targetUrl)) return
            val linkType = when {
                targetUrl.contains(".mpd", true) -> ExtractorLinkType.DASH
                targetUrl.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                else -> ExtractorLinkType.VIDEO
            }
            val hdrs = mutableMapOf("User-Agent" to effectiveUa, "Referer" to referer)
            hdrs.putAll(extraHeaders)
            val alreadyHasLang = serverLabel.split(Regex("[^A-Za-z]+")).any { normalizeAudioLanguage(it) != null }
            val hlsAudioTag = if (!alreadyHasLang && linkType == ExtractorLinkType.M3U8) {
                audioLanguageText(detectHlsAudioLanguages(targetUrl, hdrs)).takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
            } else ""
            emitLink(
                newExtractorLink(
                    source = sourceTag,
                    name = "$sourceTag [$serverLabel$hlsAudioTag]",
                    url = targetUrl,
                    type = linkType
                ) {
                    this.referer = referer
                    this.quality = qualityHint
                    this.headers = hdrs
                    @Suppress("UNCHECKED_CAST")
                    if (audioTracks.isNotEmpty()) this.audioTracks = audioTracks as List<Nothing>
                }
            )
            return
        }

        val wrappedCb: (ExtractorLink) -> Unit = { ex ->
            if (!isJunkCandidateUrl(ex.url) && lc.seenUrls.add(ex.url)) {
                val hostLabel = ex.name.ifBlank { serverLabel }
                val wrapped =
                    // Keep separate audio tracks and subtype-specific playback data.
                    if (ex.audioTracks.isNotEmpty() || audioTracks.isEmpty()) ex else ExtractorLink(
                        source = sourceTag,
                        name = "$sourceTag [$hostLabel]",
                        url = ex.url,
                        referer = ex.referer.ifBlank { referer },
                        quality = if (ex.quality > 0) ex.quality else qualityHint,
                        headers = ex.headers,
                        extractorData = ex.extractorData,
                        type = ex.type
                    )
                if (wrapped.audioTracks.isEmpty() && audioTracks.isNotEmpty()) {
                    @Suppress("UNCHECKED_CAST")
                    wrapped.audioTracks = audioTracks as List<Nothing>
                }
                emitLink(wrapped)
            }
        }

        val extCapMs = (lc.reqTimeoutSec * 1000L).coerceAtLeast(25_000L)
        val custom = pickCustomExtractor(targetUrl)
        var any = false
        if (custom != null) {
            withTimeoutOrNull(extCapMs) {
                runCatching {
                    custom.getUrl(targetUrl, referer, emitSub) { ex ->
                        any = true
                        wrappedCb(ex)
                    }
                }.onFailure {
                    MovieFoxSettingsDialog.logParsing(sourceTag, targetUrl, "EXTRACTOR", it)
                }
            }
        }
        if (!any) {
            any = MovieFoxCs3Bridge.resolve(targetUrl, referer, emitSub, wrappedCb)
        }
        if (!any && targetUrl.contains("gdflix", true) && isExtOn("gdflix")) {
            withTimeoutOrNull(12_000L) {
                resolveGdflixDirectFallback(sourceTag, targetUrl, referer, lc, emitSub, emitLink, qualityHint)
            }
            return
        }
        if (!any) {
            withTimeoutOrNull(extCapMs) {
                runCatching {
                    loadExtractor(targetUrl, referer, emitSub, wrappedCb)
                }
            }
        }
    }

    // =========================================================================
    // CUSTOM & PERMANENT MANIFEST STREAM FETCHER (MovieFox 1-4 Fast Mode)
    // =========================================================================
    private suspend fun fetchFromNuvioManifest(
        srv: MovieFoxSettingsDialog.ServerItem,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.imdbId.isBlank()) return
        val base = srv.probeUrl.substringBefore("/manifest.json").trimEnd('/')
        if (!base.startsWith("http")) return
        val streamUrl = if (lc.isTv) {
            "$base/stream/series/${lc.imdbId}:${lc.season}:${lc.episode}.json"
        } else {
            "$base/stream/movie/${lc.imdbId}.json"
        }
        val raw = safeGetText(
            streamUrl,
            timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L),
            retries = 1,
            sourceTag = srv.key
        ).orEmpty()
        if (raw.isBlank()) return

        val streamsArr = runCatching { JSONObject(raw).optJSONArray("streams") }.onFailure {
            MovieFoxSettingsDialog.logParsing(srv.name, streamUrl, "MANIFEST_STREAM", it)
        }.getOrNull() ?: return

        for (i in 0 until streamsArr.length()) {
            val s = streamsArr.optJSONObject(i) ?: continue
            val mediaUrl = s.optString("url", "").trim()
            if (!mediaUrl.startsWith("http") || mediaUrl.contains("github.com", true)) continue

            val sTitle = s.optString("description").ifBlank { s.optString("title") }.ifBlank { s.optString("name", "Stream") }
            val hints = s.optJSONObject("behaviorHints")
            val proxyReq = hints?.optJSONObject("proxyHeaders")?.optJSONObject("request")
            val stdHdrs = hints?.optJSONObject("headers")

            val hdrs = mutableMapOf<String, String>()
            stdHdrs?.keys()?.forEach { hdrs[it] = stdHdrs.optString(it) }
            proxyReq?.keys()?.forEach { hdrs[it] = proxyReq.optString(it) }
            val ref = proxyReq?.optString("Referer").orEmpty()
                .ifBlank { stdHdrs?.optString("Referer").orEmpty() }
                .ifBlank { stdHdrs?.optString("referer").orEmpty() }
            val origin = proxyReq?.optString("Origin").orEmpty()
                .ifBlank { stdHdrs?.optString("Origin").orEmpty() }
                .ifBlank { stdHdrs?.optString("origin").orEmpty() }
            val ua = proxyReq?.optString("User-Agent").orEmpty()
                .ifBlank { stdHdrs?.optString("User-Agent").orEmpty() }
                .ifBlank { effectiveUa }

            hdrs["User-Agent"] = ua
            if (ref.isNotBlank()) hdrs["Referer"] = ref
            if (origin.isNotBlank()) hdrs["Origin"] = origin

            val qVal = getQualityFromName(sTitle).takeIf { it > 0 } ?: Qualities.P1080.value
            val lType = when {
                mediaUrl.contains(".m3u8", true) || sTitle.contains("hls", true) -> ExtractorLinkType.M3U8
                mediaUrl.contains(".mpd", true) -> ExtractorLinkType.DASH
                else -> ExtractorLinkType.VIDEO
            }
            if (!MovieFoxMaster.media(mediaUrl) &&
                (pickCustomExtractor(mediaUrl) != null || isIntermediateWrapperHost(mediaUrl) ||
                    MovieFoxMaster.family(mediaUrl, "vikingfile", "buzzheavier", "transfer"))) {
                resolveIntermediateHostPage(srv.name, sTitle, mediaUrl, ref, lc, emitSub, emitLink)
            } else if (lc.seenUrls.add(mediaUrl)) {
                emitLink(
                    newExtractorLink(
                        source = srv.name,
                        name = "${srv.name} [$sTitle]",
                        url = mediaUrl,
                        type = lType
                    ) {
                        this.referer = ref
                        this.quality = qVal
                        this.headers = hdrs
                    }
                )
            }
            s.optJSONArray("subtitles")?.let { subArr ->
                for (j in 0 until subArr.length()) {
                    val sub = subArr.optJSONObject(j) ?: continue
                    val su = sub.optString("url", "")
                    val sl = sub.optString("lang", "Sub")
                    if (su.startsWith("http")) emitSub(newSubtitleFile("${srv.name} • $sl", su))
                }
            }
        }
    }

    // =========================================================================
    // SERVER 1: PRMOVIES
    // =========================================================================
    private suspend fun fetchFromPrmovies(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        val q = safeEncode(searchTitleVariants(lc).firstOrNull() ?: lc.searchQueryTitle)
        val fbDom = getFirebaseDomain("prmovies")?.removeSuffix("/")
        val domains = MovieFoxSettingsDialog.getAllCandidateDomains(ctxOrNull(), "prmovies", listOfNotNull(activePrmoviesBase) + prmoviesMirrors + listOfNotNull(fbDom)).take(5)

        val winner = withTimeoutOrNull(10_000L) {
            supervisorScope {
                val jobs = domains.take(4).map { dom ->
                    async(Dispatchers.IO) {
                        val html = safeGetText(
                            "$dom/?s=$q",
                            mapOf("Referer" to "$dom/"),
                            timeoutSec = lc.reqTimeoutSec.coerceAtMost(8L),
                            retries = 1,
                            sourceTag = "prmovies",
                            useCloudflareBypass = true
                        ).orEmpty()
                        if (html.contains("ml-item")) dom to html else null
                    }
                }
                var foundPair: Pair<String, String>? = null
                val pending = jobs.toMutableList()
                while (pending.isNotEmpty()) {
                    val completed = kotlinx.coroutines.selects.select<Pair<Deferred<Pair<String, String>?>, Pair<String, String>?>> {
                        pending.forEach { job -> job.onAwait { res -> job to res } }
                    }
                    pending.remove(completed.first)
                    if (completed.second != null) {
                        foundPair = completed.second
                        pending.forEach { it.cancel() }
                        break
                    }
                }
                foundPair
            }
        } ?: return

        val (dom, searchHtml) = winner
        activePrmoviesBase = dom
        MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "prmovies", dom)

        val searchDoc = Jsoup.parse(searchHtml, dom)
        val matchedPages = searchDoc.select(".ml-item a.ml-mask[href]")
            .filter { a ->
                val t = (a.attr("oldtitle").ifBlank { a.attr("title") }.ifBlank { a.text() }).trim()
                titleMatchesCandidate(t, lc.pageTitle)
            }
            .map { normalizeUrl(it.attr("href"), dom) }
            .distinct()
            .take(2)
        MovieFoxSettingsDialog.logSearch("prmovies", lc.searchQueryTitle, matchedPages.size, System.currentTimeMillis() - sStart, dom)
        if (matchedPages.isEmpty()) return

        for (matchedPageUrl in matchedPages) {
            val detailHtml = safeGetText(
                matchedPageUrl,
                mapOf("Referer" to "$dom/"),
                timeoutSec = lc.reqTimeoutSec,
                retries = 1,
                sourceTag = "prmovies",
                useCloudflareBypass = true
            ).orEmpty()
            if (detailHtml.isBlank()) continue
            val doc = Jsoup.parse(detailHtml, matchedPageUrl)

            var targetHtml = detailHtml
            var targetUrl = matchedPageUrl

            if (lc.isTv && matchedPageUrl.contains("/series/", true)) {
                val epAnchor = doc.select("#seasons .tvseason .les-content a[href]").firstOrNull { a ->
                    val epNum = Regex("""(?i)\bepisode\s*[-:]?\s*(\d+)""").find(a.text())?.groupValues?.get(1)?.toIntOrNull()
                    epNum == lc.episode
                }
                val epHref = epAnchor?.attr("href")?.let { normalizeUrl(it, dom) }
                if (!epHref.isNullOrBlank()) {
                    val epHtml = safeGetText(
                        epHref,
                        mapOf("Referer" to matchedPageUrl),
                        timeoutSec = lc.reqTimeoutSec,
                        retries = 1,
                        sourceTag = "prmovies",
                        useCloudflareBypass = true
                    ).orEmpty()
                    if (epHtml.isNotBlank()) {
                        targetHtml = epHtml
                        targetUrl = epHref
                    }
                }
            }

            val targetDoc = Jsoup.parse(targetHtml, targetUrl)
            val tabLabels = mutableMapOf<String, String>()
            for (li in targetDoc.select(".player_nav .idTabs li")) {
                val anchor = li.selectFirst("a[href^=#]") ?: continue
                val tabId = anchor.attr("href").removePrefix("#")
                val label = li.selectFirst(".les-content")?.text()?.trim()
                if (tabId.isNotBlank() && !label.isNullOrBlank()) tabLabels[tabId] = label
            }

            for (iframe in targetDoc.select("#player2 iframe[src], #content-embed iframe[src], div.movieplay iframe[src]").take(4)) {
                val src = iframe.attr("src").trim()
                if (src.isBlank()) continue
                val cleanEmbed = normalizeUrl(src, dom)
                val tabId = iframe.parents().firstOrNull { it.id().startsWith("tab") }?.id()
                val label = tabLabels[tabId] ?: "Speedostream"

                when {
                    cleanEmbed.contains("speedostream", true) -> {
                        val host = runCatching { URI(cleanEmbed).host }.getOrNull() ?: "speedostream1.com"
                        val rText = safeGetText(cleanEmbed, mapOf("Referer" to "https://$host/"), timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "prmovies").orEmpty()
                        if (rText.isNotBlank() && !rText.contains("Embeds disabled", true)) {
                            val streamUrl = Regex("""(?:file|src)\s*[:=]\s*["']([^"']+\.(?:m3u8|mp4)(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE).find(rText)?.groupValues?.get(1)
                                ?: Regex("""sources\s*:\s*\[\s*\{?\s*file\s*:\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(rText)?.groupValues?.get(1)
                            if (!streamUrl.isNullOrBlank()) {
                                dispatchEmbedOrDirect("Prmovies", label, streamUrl.replace("\\/", "/"), "https://$host/", lc, emitSub, emitLink)
                            }
                        }
                    }
                    else -> dispatchEmbedOrDirect("Prmovies", label, cleanEmbed, targetUrl, lc, emitSub, emitLink)
                }
            }
        }
    }

    // =========================================================================
    // SERVER 2: DRAMAVERSE
    // =========================================================================
    private fun isDramaVerseHlsUrl(url: String): Boolean {
        val lower = url.lowercase().substringBefore("#").substringBefore("?")
        return lower.contains(".workers.dev/hls/") || lower.contains(".workers.dev/m3u8/") || lower.endsWith(".m3u8")
    }

    private fun extractXCloudConfigValue(html: String, key: String): String? {
        val escapedKey = Regex.escape(key)
        val patterns = listOf(
            Regex("""["']?$escapedKey["']?\s*:\s*["']((?:\\.|[^"'\\])+)["']""", RegexOption.IGNORE_CASE),
            Regex("""(?:var|let|const)\s+$escapedKey\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""$escapedKey\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (pattern in patterns) {
            val value = pattern.find(html)?.groupValues?.getOrNull(1)
                ?.replace("\\/", "/")
                ?.replace("\\u0026", "&")
                ?.replace("\\u003d", "=")
                ?.replace("&amp;", "&")
                ?.trim()
            if (!value.isNullOrBlank() && value != "null" && value != "undefined") return value
        }
        return null
    }

    private suspend fun extractXCloudForMovieFox(
        sourceTag: String,
        url: String,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (isDramaVerseHlsUrl(url)) {
            if (lc.seenUrls.add(url)) {
                emitLink(
                    newExtractorLink(sourceTag, "$sourceTag [XCloud Direct HLS]", url, ExtractorLinkType.M3U8) {
                        this.referer = xcloudStreamReferer
                        this.quality = Qualities.P1080.value
                        this.headers = mapOf("User-Agent" to effectiveUa, "Referer" to xcloudStreamReferer, "Origin" to "https://stream.xcloud1.lol")
                    }
                )
            }
            return
        }

        val cleanPath = url.substringBefore("?").substringBefore("#").trimEnd('/')
        val mediaId = cleanPath.substringAfterLast("/").removePrefix("stream_").trim()
        val streamPages = linkedSetOf<String>()
        if (mediaId.length >= 6) streamPages.add("https://stream.xcloud1.lol/$mediaId")
        streamPages.add(url)
        if (mediaId.length >= 6) streamPages.add("https://xcloud.tattoo/stream_$mediaId")

        for (pageUrl in streamPages) {
            val rawHtml = safeGetText(pageUrl, mapOf("Referer" to xcloudReferer), timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "dramaverse").orEmpty()
            if (rawHtml.isBlank()) continue
            val html = rawHtml.replace("\\/", "/").replace("&amp;", "&").replace("\\u0026", "&").replace("\\u003d", "=")

            Regex(""""lang"\s*:\s*"([^"]+)"[^}]*?"tgid"\s*:\s*(\d+)""", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
                emitSub(newSubtitleFile(m.groupValues[1], "https://sub.xcloud.icu/${m.groupValues[2]}"))
            }

            val workerDomains = Regex("""https?://[a-zA-Z0-9.-]+\.workers\.dev""", RegexOption.IGNORE_CASE)
                .findAll(html).map { it.value.trimEnd('/') }.distinct().toList()

            val hlsLinks = linkedSetOf<String>()
            listOf("hlsUrl", "photosHlsUrl", "HLS_URL", "PHOTOS_HLS_URL").forEach { key ->
                val rawVal = extractXCloudConfigValue(html, key) ?: return@forEach
                if (rawVal.startsWith("http")) hlsLinks.add(rawVal)
                else if (rawVal.startsWith("/hls/") || rawVal.startsWith("/m3u8/")) {
                    if (workerDomains.isNotEmpty()) workerDomains.forEach { hlsLinks.add("$it$rawVal") }
                    else hlsLinks.add(normalizeUrl(rawVal, pageUrl))
                }
            }

            Regex("""https?://[a-zA-Z0-9.-]+\.workers\.dev/(?:hls|m3u8)/[^\s"'<>\\]+""", RegexOption.IGNORE_CASE)
                .findAll(html).forEach { hlsLinks.add(it.value.trimEnd(',', ';', ')', ']', '}')) }

            for (hlsUrl in hlsLinks) {
                if (isDramaVerseHlsUrl(hlsUrl) && lc.seenUrls.add(hlsUrl)) {
                    emitLink(
                        newExtractorLink(sourceTag, "$sourceTag [XCloud HLS]", hlsUrl, ExtractorLinkType.M3U8) {
                            this.referer = pageUrl
                            this.quality = Qualities.P1080.value
                            this.headers = mapOf("User-Agent" to effectiveUa, "Referer" to pageUrl)
                        }
                    )
                }
            }
        }
    }

    private suspend fun fetchFromDramaVerse(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        val q = safeEncode(lc.searchQueryTitle)
        val searchHtml = safeGetText(
            "$dramaVerseBase/?s=$q",
            mapOf("Referer" to "$dramaVerseBase/"),
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "dramaverse",
            useCloudflareBypass = true
        ).orEmpty()
        if (searchHtml.isBlank()) return

        val searchDoc = Jsoup.parse(searchHtml, dramaVerseBase)
        val matchedUrl = searchDoc.select("li.post-item, article.item-list, a.post-thumb").firstNotNullOfOrNull { el ->
            val a = if (el.tagName() == "a") el else el.selectFirst("h2.post-title a, h3.post-title a, a.post-thumb")
            val href = a?.attr("href")?.trim().orEmpty()
            val title = a?.text()?.trim().orEmpty().ifEmpty { a?.attr("aria-label")?.substringBefore("|")?.trim().orEmpty() }
            if (href.isNotEmpty() && titleMatchesCandidate(title, lc.pageTitle)) normalizeUrl(href, dramaVerseBase) else null
        }
        MovieFoxSettingsDialog.logSearch("dramaverse", lc.searchQueryTitle, if (matchedUrl != null) 1 else 0, System.currentTimeMillis() - sStart)
        if (matchedUrl == null) return

        val detailHtml = safeGetText(
            matchedUrl,
            mapOf("Referer" to "$dramaVerseBase/"),
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "dramaverse",
            useCloudflareBypass = true
        ).orEmpty()
        if (detailHtml.isBlank()) return
        val doc = Jsoup.parse(detailHtml, matchedUrl)

        val btnSlides = doc.select(
            "a.btn-slide, .entry-content a[href*='sohojgyan'], .entry-content a[href*='blogspot'], " +
                ".entry-content a[href*='xcloud'], .entry-content a[href*='pixeldrain'], " +
                ".entry-content a[href*='drive.google.com'], .entry-content a[href*='gdflix'], " +
                ".entry-content a[href*='hubcloud'], .entry-content a[href*='.m3u8'], " +
                ".entry-content a[href*='.mp4'], .entry-content a[href*='.mkv'], .entry-content a[href*='.webm']"
        )

        val targetEp = if (lc.isTv) lc.episode else 1
        for (slide in btnSlides) {
            val slideUrl = normalizeUrl(slide.attr("href"), matchedUrl)
            if (!slideUrl.startsWith("http")) continue
            val slideTitle = slide.selectFirst(".btn-title")?.text()?.trim().orEmpty().ifEmpty { slide.text().trim() }
            val epNum = Regex("""(?i)(?:episode|ep|e)\s*0*(\d+)""").find(slideTitle)?.groupValues?.get(1)?.toIntOrNull()
            if (!lc.isTv || epNum == null || epNum == targetEp) {
                dispatchEmbedOrDirect("DramaVerse", slideTitle.ifBlank { "Server" }, slideUrl, matchedUrl, lc, emitSub, emitLink)
            }
        }
    }

    // =========================================================================
    // SERVER 3: HINDIDRAMA
    // =========================================================================
    private suspend fun fetchFromHindiDrama(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        val q = safeEncode(lc.searchQueryTitle)
        val domains = MovieFoxSettingsDialog.getAllCandidateDomains(
            ctxOrNull(), "hindidrama",
            listOf("https://kdhindidubbed.cfd", "https://kdramasmaza.net", "https://www.desiserial.su", "https://yodesitv.org.in")
        ).take(6)
        var activeBase = hindiDramaBase
        var matchedUrl: String? = null
        for (domain in domains) {
            val html = safeGetText(
                "$domain/search.php?q=$q",
                mapOf("Referer" to "$domain/"),
                timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L), retries = 1, sourceTag = "hindidrama",
                useCloudflareBypass = true
            ).orEmpty()
            if (html.isBlank()) continue
            val searchDoc = Jsoup.parse(html, domain)
            val hit = searchDoc.select(".grid .card a, .ac a.it, a.card[href], article a[href]").firstOrNull { anchor ->
                val t = anchor.selectFirst("h3, .t, .card h3")?.text()?.trim().orEmpty()
                    .ifEmpty { anchor.attr("title").trim() }.ifEmpty { anchor.text().trim() }
                titleMatchesCandidate(t, lc.pageTitle)
            }?.attr("href")?.let { normalizeUrl(it, domain) }
            if (hit != null) {
                activeBase = domain
                matchedUrl = hit
                MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "hindidrama", domain)
                break
            }
        }
        MovieFoxSettingsDialog.logSearch("hindidrama", lc.searchQueryTitle, if (matchedUrl != null) 1 else 0, System.currentTimeMillis() - sStart)
        if (matchedUrl == null) return

        val detailHtml = safeGetText(matchedUrl, mapOf("Referer" to "$activeBase/"), timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "hindidrama", useCloudflareBypass = true).orEmpty()
        if (detailHtml.isBlank()) return
        val detailDoc = Jsoup.parse(detailHtml, matchedUrl)

        var watchPageUrl = matchedUrl
        if (lc.isTv) {
            val epLink = detailDoc.select(".eplist ul li a, a[href*='/hindi-dubbed/watch-'], a[href*='/hindi-dubbed-online/watch-']").firstOrNull { a ->
                val epNum = Regex("""(?:Episode|Ep|E|e)\s*(\d+)""").find(a.text())?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex("""-e(\d+)""").find(a.attr("href"))?.groupValues?.get(1)?.toIntOrNull()
                epNum == lc.episode
            }?.attr("href")
            if (!epLink.isNullOrBlank()) {
                watchPageUrl = normalizeUrl(epLink, activeBase)
            }
        }

        val pageHtml = if (watchPageUrl == matchedUrl) detailHtml else {
            safeGetText(watchPageUrl, mapOf("Referer" to matchedUrl), timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "hindidrama", useCloudflareBypass = true).orEmpty()
        }
        if (pageHtml.isBlank()) return
        val doc = Jsoup.parse(pageHtml, watchPageUrl)

        val internalEmbedSrc = doc.selectFirst("#player iframe, iframe[src*='/embed/']")?.attr("src")?.trim()
            ?: Regex("""["']((?:https?:\\?/\\?/[^"'\s<>]+)?\\?/embed\\?/[^"'\s<>]+)["']""")
                .find(pageHtml)?.groupValues?.get(1)?.replace("\\/", "/")

        val playerPageUrl = if (!internalEmbedSrc.isNullOrEmpty()) normalizeUrl(internalEmbedSrc, activeBase) else watchPageUrl
        val playerHtml = if (!internalEmbedSrc.isNullOrEmpty()) {
            safeGetText(playerPageUrl, mapOf("Referer" to watchPageUrl), timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "hindidrama", useCloudflareBypass = true).orEmpty()
        } else {
            pageHtml
        }
        if (playerHtml.isBlank()) return

        val playerDoc = Jsoup.parse(playerHtml, playerPageUrl)
        val serverList = linkedMapOf<String, String>()

        playerDoc.select(".srv, [data-src], [data-url], [data-embed], [data-link], [data-video]").forEach { el ->
            val sName = el.text().trim().ifEmpty { "Server" }
            val rawUrl = listOf("data-src", "data-url", "data-embed", "data-link", "data-video")
                .firstNotNullOfOrNull { attr -> el.attr(attr).trim().takeIf { it.isNotEmpty() } }
                ?: Regex("""['"]((?:https?:)?//[^'"]+|/[^'"]+)['"]""").find(el.attr("onclick"))?.groupValues?.get(1)

            if (!rawUrl.isNullOrEmpty() && (rawUrl.startsWith("http") || rawUrl.startsWith("//") || rawUrl.startsWith("/"))) {
                val fullUrl = normalizeUrl(rawUrl, activeBase)
                if (!fullUrl.contains("/hindi-dubbed/watch-")) {
                    serverList[fullUrl] = sName
                }
            }
        }

        playerDoc.select("iframe").forEach { el ->
            val src = el.attr("data-src").ifEmpty { el.attr("src") }.trim()
            if (src.isNotEmpty() && !src.startsWith("about:")) {
                serverList.putIfAbsent(normalizeUrl(src, activeBase), "Embed")
            }
        }

        // HindiDrama's current player writes its real providers to a JS object
        // instead of data-src attributes. Read those URLs so the player keeps
        // working after the site's front-end migration.
        Regex("""(?s)(?:var\s+)?sources\s*=\s*\{(.*?)\}""").find(playerHtml)?.groupValues?.getOrNull(1)?.let { body ->
            Regex("""["']?\d+["']?\s*:\s*["'](https?://[^"']+)["']""").findAll(body).forEach { match ->
                serverList.putIfAbsent(match.groupValues[1].replace("\\/", "/"), "Player")
            }
        }

        for ((rawEmbedUrl, label) in serverList) {
            val normalizedEmbed = rawEmbedUrl
                .replace("streamtape.to", "streamtape.com", true)
                .replace("streamtape.net", "streamtape.com", true)
                .replace("shavetape.cash", "streamtape.com", true)
                .replace("streamtape.com/v/", "streamtape.com/e/", true)
            dispatchEmbedOrDirect("HindiDrama", label, normalizedEmbed, playerPageUrl, lc, emitSub, emitLink)
        }
    }

    // =========================================================================
    // SERVER 4: KATDRAMA
    // =========================================================================
    private fun isKatSupportedHost(href: String): Boolean {
        val lower = href.lowercase()
        return lower.contains("hubcloud") ||
            lower.contains("gamerxyt") ||
            lower.contains("gdflix") ||
            lower.contains("filebee") ||
            lower.contains("goflix") ||
            lower.contains("pixeldrain") ||
            lower.contains("hbplay.pages.dev") ||
            lower.contains("fuckingfast.net") ||
            lower.contains("drive.google.com") ||
            lower.substringBefore("?").substringBefore("#")
                .matches(Regex(".*\\.(m3u8|mp4|mkv|webm)$"))
    }

    private suspend fun fetchFromKatDrama(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        val q = safeEncode(lc.searchQueryTitle)
        val searchHtml = safeGetText(
            "$katDramaBase/?s=$q",
            mapOf("Referer" to "$katDramaBase/"),
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "katdrama",
            useCloudflareBypass = true
        ).orEmpty()
        if (searchHtml.isBlank()) return

        val searchDoc = Jsoup.parse(searchHtml, katDramaBase)
        val matchedUrl = searchDoc.select("article.latest-card h3.latest-title a, article.post h3 a, article.post h2 a")
            .firstOrNull { titleMatchesCandidate(it.text(), lc.pageTitle) }
            ?.attr("href")?.let { normalizeUrl(it, katDramaBase) }
        MovieFoxSettingsDialog.logSearch("katdrama", lc.searchQueryTitle, if (matchedUrl != null) 1 else 0, System.currentTimeMillis() - sStart)
        if (matchedUrl == null) return

        val pageHtml = safeGetText(
            matchedUrl,
            mapOf("Referer" to "$katDramaBase/"),
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "katdrama",
            useCloudflareBypass = true
        ).orEmpty()
        if (pageHtml.isBlank()) return

        val doc = Jsoup.parse(pageHtml, matchedUrl)
        val mainArticle = doc.selectFirst("article.post, article, main, div.site-main, div.entry-content") ?: doc
        val targetEp = if (lc.isTv) lc.episode else 1
        val epRegex = Regex("""(?i)\b(?:episode|ep|e)\s*0*(\d+)\b""")
        val qualRegex = Regex("""(?i)\b(480p|720p|1080p|2160p)\b""")

        var currentEp = 1
        var currentQuality = "1080p"

        for (el in mainArticle.select("*")) {
            val ownText = el.ownText().trim()
            if (ownText.isNotEmpty() && ownText.length < 120 && el.tagName() != "a" && el.tagName() != "button") {
                epRegex.find(ownText)?.groupValues?.get(1)?.toIntOrNull()?.let { if (it in 1..500) currentEp = it }
                qualRegex.find(ownText)?.groupValues?.get(1)?.let { currentQuality = it }
            }
            if (el.tagName() == "a" || el.tagName() == "button" || el.hasAttr("data-href") || el.hasAttr("data-url")) {
                val raw = el.attr("href").ifEmpty { el.attr("data-href") }.ifEmpty { el.attr("data-url") }.replace("&amp;", "&").trim()
                val href = if (raw.isNotEmpty()) normalizeUrl(raw, matchedUrl) else ""
                if (href.startsWith("http") && isKatSupportedHost(href)) {
                    val linkText = el.text().trim()
                    val epFromLink = epRegex.find(linkText)?.groupValues?.get(1)?.toIntOrNull() ?: currentEp
                    val qualFromLink = qualRegex.find(linkText)?.groupValues?.get(1) ?: currentQuality
                    if (!lc.isTv || epFromLink == targetEp) {
                        dispatchEmbedOrDirect("KatDrama", qualFromLink, href, matchedUrl, lc, emitSub, emitLink, getQualityFromName(qualFromLink))
                    }
                }
            }
        }
    }

    // =========================================================================
    // SERVER 5: SFLIX (Play + Download endpoints, Top 3 Subject Matches)
    // =========================================================================
    private fun md5Hex(input: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(input).joinToString("") { String.format("%02x", it) }

    private fun generateSflixSignature(url: String, timestamp: Long): String {
        val canonical = runCatching {
            val parsed = URI(url)
            val path = parsed.path ?: ""
            val rawQuery = parsed.rawQuery
            val query = if (!rawQuery.isNullOrBlank()) {
                rawQuery.split("&").mapNotNull {
                    val p = it.split("=")
                    if (p.isEmpty()) null else p[0] to (p.getOrNull(1) ?: "")
                }.sortedBy { it.first }.joinToString("&") { "${it.first}=${it.second}" }
            } else ""
            val canonicalUrl = if (query.isNotEmpty()) "$path?$query" else path
            "GET\napplication/json\napplication/json\n\n$timestamp\n\n$canonicalUrl"
        }.getOrDefault("GET\napplication/json\napplication/json\n\n$timestamp\n\n")

        val secretBytes = Base64.decode(String(Base64.decode(sflixSecretB64, Base64.DEFAULT)), Base64.DEFAULT)
        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(secretBytes, "HmacMD5"))
        val signature = Base64.encodeToString(mac.doFinal(canonical.toByteArray()), Base64.NO_WRAP)
        return "$timestamp|2|$signature"
    }

    private suspend fun loadSflixCaptions(
        streamId: String,
        subjectId: String,
        emitSub: (SubtitleFile) -> Unit
    ) {
        runCatching {
            val subLink = "https://api6.aoneroom.com/wefeed-mobile-bff/subject-api/get-stream-captions?subjectId=$subjectId&streamId=$streamId"
            val ts = System.currentTimeMillis()
            val subHeaders = mapOf(
                "user-agent" to "com.community.mbox.in/50020130 (Linux; U; Android 14; en_IN; Pixel 8; Build/UD1A.230803.041; Cronet/145.0.7582.0)",
                "accept" to "application/json",
                "content-type" to "application/json",
                "x-client-token" to "$ts,${md5Hex(ts.toString().reversed().toByteArray())}",
                "x-tr-signature" to generateSflixSignature(subLink, ts),
                "x-client-info" to "{\"package_name\":\"com.community.mbox.in\",\"os\":\"android\",\"device_id\":\"$sflixDeviceId\"}",
                "x-client-status" to "0"
            )
            val body = safeGetText(subLink, subHeaders, timeoutSec = currentTimeoutSec(25L), retries = 1, sourceTag = "sflix").orEmpty()
            val captions = JSONObject(body).optJSONObject("data")?.optJSONArray("extCaptions") ?: return
            val seen = HashSet<String>()
            for (i in 0 until captions.length()) {
                val cap = captions.optJSONObject(i) ?: continue
                val capUrl = cap.safeStr("url")
                if (capUrl.isBlank() || !seen.add(capUrl)) continue
                val langLabel = cap.safeStr("lanName").ifBlank { cap.safeStr("language", "English") }
                emitSub(newSubtitleFile("Sflix • $langLabel", capUrl))
            }
        }
    }

    private suspend fun emitSflixArray(
        arr: JSONArray?,
        kind: String,
        subjectId: String,
        playData: JSONObject?,
        subjectLangCodes: List<String>,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ): Boolean {
        if (arr == null) return false
        var foundAny = false
        val parentAudioTracks = aoneroomAudioTracks(sflixPlayerUrl, playData ?: JSONObject())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            if (item.optBoolean("vipLocked", false)) continue
            val streamUrl = item.safeStr("url")
            if (streamUrl.isBlank() || !lc.seenUrls.add(streamUrl)) continue

            val signCookie = item.safeStr("signCookie")
            val signHeaderKey = item.safeStr("signHeaderKey", "X-MB-Token")
            val resolutions = item.safeStr("resolutions")
            val streamId = item.safeStr("id", subjectId)
            val maxRes = resolutions.split(",").mapNotNull { it.trim().toIntOrNull() }.maxOrNull()
                ?: item.optInt("resolution", 720).takeIf { it > 0 } ?: 720
            val codec = item.safeStr("codecName").ifBlank {
                item.safeStr("codec").ifBlank { item.safeStr("videoCodec") }
            }.trim()
            val codecTag = codec.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()

            val linkType = when {
                kind == "DASH" || streamUrl.contains(".mpd", true) -> ExtractorLinkType.DASH
                kind == "HLS" || streamUrl.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                else -> ExtractorLinkType.VIDEO
            }

            val streamHeaders = mutableMapOf(
                "Origin" to sflixPlayerUrl,
                "Referer" to "$sflixPlayerUrl/",
                "User-Agent" to effectiveUa,
                "Accept" to "*/*"
            )
            if (signCookie.isNotBlank()) {
                streamHeaders[signHeaderKey] = signCookie
                streamHeaders["Cookie"] = signCookie
            }

            val itemAudioTracks = aoneroomAudioTracks(sflixPlayerUrl, item, playData ?: JSONObject())
            val bundle = if (itemAudioTracks.files.isNotEmpty()) itemAudioTracks else parentAudioTracks
            val hlsLangs = if (bundle.labels.isEmpty() && subjectLangCodes.isEmpty() && linkType == ExtractorLinkType.M3U8) {
                detectHlsAudioLanguages(streamUrl, streamHeaders)
            } else emptyList()
            val mergedLangs = (bundle.labels + subjectLangCodes + hlsLangs).distinct()
            val audioTag = audioLanguageText(mergedLangs).takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()

            foundAny = true
            emitLink(
                newExtractorLink(
                    source = "Sflix",
                    name = "Sflix [$kind ${maxRes}p$codecTag$audioTag]",
                    url = streamUrl,
                    type = linkType
                ) {
                    this.referer = "$sflixPlayerUrl/"
                    this.headers = streamHeaders
                    this.quality = maxRes
                    @Suppress("UNCHECKED_CAST")
                    this.audioTracks = bundle.files as List<Nothing>
                }
            )
            loadSflixCaptions(streamId, subjectId, emitSub)
        }
        return foundAny
    }

    private suspend fun fetchFromSflix(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        val savedHost = ctxOrNull()?.let { MovieFoxSettingsDialog.getSflixHost(it) }
        val activeHost = if (!savedHost.isNullOrBlank() && savedHost in sflixDomains) savedHost else sflixDomains.first()
        val sHeaders = mapOf(
            "Referer" to "$activeHost/",
            "User-Agent" to effectiveUa,
            "Cookie" to sflixCookies
        )

        data class SflixSubjectMatch(
            val subjectId: String,
            val detailPath: String,
            val title: String,
            val langCodes: List<String>,
            val score: Int
        )

        val searchQueries = linkedSetOf<String>().apply {
            add(lc.searchQueryTitle)
            val extraDub = when (lc.langFilter) {
                "TA" -> "${lc.searchQueryTitle} Tamil"
                "TE" -> "${lc.searchQueryTitle} Telugu"
                "ML" -> "${lc.searchQueryTitle} Malayalam"
                "KN" -> "${lc.searchQueryTitle} Kannada"
                else -> "${lc.searchQueryTitle} Hindi"
            }
            if (extraDub.isNotBlank() && !lc.searchQueryTitle.contains("hindi", true)) {
                add(extraDub)
            }
        }.toList()

        val matchedMap = LinkedHashMap<String, SflixSubjectMatch>()
        supervisorScope {
            searchQueries.map { qText ->
                async(Dispatchers.IO) {
                    val searchUrl = "$activeHost/search-result?keyword=${safeEncode(qText)}"
                    val searchHtml = safeGetText(searchUrl, sHeaders, timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "sflix").orEmpty()
                    if (searchHtml.isBlank()) return@async emptyList<SflixSubjectMatch>()
                    val doc = Jsoup.parse(searchHtml, activeHost)
                    val out = mutableListOf<SflixSubjectMatch>()
                    val nuxtRaw = doc.selectFirst("script#__NUXT_DATA__")?.data().orEmpty()
                    if (nuxtRaw.isNotEmpty()) {
                        runCatching {
                            val arr = JSONArray(nuxtRaw)
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                if (!obj.has("title") || !obj.has("detailPath")) continue
                                val title = arr.optString(obj.optInt("title", -1)).trim()
                                val path = arr.optString(obj.optInt("detailPath", -1)).trim()
                                val sid = obj.optInt("subjectId", -1).takeIf { it >= 0 }?.let { arr.optString(it) }.orEmpty()
                                val lanName = obj.optInt("lanName", -1).takeIf { it >= 0 }?.let { arr.optString(it) }.orEmpty()
                                if (title.isNotEmpty() && path.isNotEmpty() && sid.isNotEmpty() && titleMatchesCandidate(title, lc.pageTitle)) {
                                    val langSignal = "$title $lanName"
                                    val lCodes = langSignal.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage).distinct()
                                    val exactBonus = if (normalizeTitleKey(title) == normalizeTitleKey(lc.pageTitle)) 4 else 0
                                    val dubBonus = if (lCodes.isNotEmpty()) 3 else 0
                                    out.add(SflixSubjectMatch(sid, path, title, lCodes, exactBonus + dubBonus))
                                }
                            }
                        }.onFailure { MovieFoxSettingsDialog.logParsing("sflix", searchUrl, "NUXT_DATA", it) }
                    }
                    out
                }
            }.awaitAll().flatten().forEach { match ->
                matchedMap.putIfAbsent(match.subjectId, match)
            }
        }

        val uniqueMatches = matchedMap.values.sortedByDescending { it.score }.take(4)
        MovieFoxSettingsDialog.logSearch("sflix", lc.searchQueryTitle, uniqueMatches.size, System.currentTimeMillis() - sStart)

        val se = if (lc.isTv) lc.season else 0
        val ep = if (lc.isTv) lc.episode else 0
        val emittedLinks = CopyOnWriteArrayList<ExtractorLink>()
        val trackedEmit: (ExtractorLink) -> Unit = { link ->
            emittedLinks.add(link)
            emitLink(link)
        }

        if (uniqueMatches.isNotEmpty()) {
            supervisorScope {
                uniqueMatches.map { match ->
                    async(Dispatchers.IO) {
                        val (subjectId, detailPath, _, subjectLangCodes, _) = match
                        for (domain in (listOf(activeHost) + sflixDomains).distinct()) {
                            var anyOnDomain = false
                            val preferH264 = ctxOrNull()?.let { MovieFoxSettingsDialog.isPreferH264(it) } ?: true
                            val codecQuery = if (preferH264) {
                                "&supportCodecs%5Bhevc%5D=0&supportCodecs%5Bh264%5D=1"
                            } else {
                                "&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
                            }
                            val baseQuery = "subjectId=$subjectId&se=$se&ep=$ep&detailPath=$detailPath" +
                                "&streamSignType=1$codecQuery"
                            val detailType = if (lc.isTv) "/tv/detail" else "/movie/detail"
                            val referer = "$sflixPlayerUrl/spa/videoPlayPage/movies/$detailPath?id=$subjectId&type=$detailType&lang=en"
                            val webHeaders = mapOf(
                                "User-Agent" to effectiveUa,
                                "Referer" to referer,
                                "Origin" to sflixPlayerUrl,
                                "Accept" to "application/json",
                                "Cookie" to sflixCookies,
                                "x-client-info" to "{\"timezone\":\"Asia/Calcutta\"}",
                                "x-request-lang" to "en",
                                "x-vip-restrict" to "0",
                                "x-no-high-risk-restrict" to "0"
                            )

                            val playText = safeGetText("$domain/wefeed-h5api-bff/subject/play?$baseQuery", webHeaders, timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "sflix").orEmpty()
                            val playData = runCatching { JSONObject(playText).optJSONObject("data") }.getOrNull()
                            if (playData != null) {
                                if (emitSflixArray(playData.optJSONArray("dash"), "DASH", subjectId, playData, subjectLangCodes, lc, emitSub, trackedEmit)) anyOnDomain = true
                                if (emitSflixArray(playData.optJSONArray("hls"), "HLS", subjectId, playData, subjectLangCodes, lc, emitSub, trackedEmit)) anyOnDomain = true
                                if (emitSflixArray(playData.optJSONArray("streams"), "MP4", subjectId, playData, subjectLangCodes, lc, emitSub, trackedEmit)) anyOnDomain = true
                            }

                            if (!anyOnDomain) {
                                val dlText = safeGetText("$domain/wefeed-h5api-bff/subject/download?$baseQuery", webHeaders, timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "sflix").orEmpty()
                                val dlData = runCatching { JSONObject(dlText).optJSONObject("data") }.getOrNull()
                                if (dlData != null && emitSflixArray(dlData.optJSONArray("downloads"), "DL", subjectId, dlData, subjectLangCodes, lc, emitSub, trackedEmit)) {
                                    anyOnDomain = true
                                }
                            }
                            if (anyOnDomain) break
                        }
                    }
                }.awaitAll()
            }
        }

        // Also query Aoneroom BFF (which exposes `dubs` and multi-language subjects) if Sflix HTML search missed dubbed versions
        val detectedLangs = emittedLinks.flatMap { link ->
            link.name.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage)
        }.distinct()
        if (emittedLinks.isEmpty() || detectedLangs.size < 2) {
            fetchFromAoneroomApp("sflix", "sflix", "Sflix", sflixPlayerUrl, lc, emitSub, emitLink)
        }
    }

    // =========================================================================
    // SERVER 6: PLAY4U (__PA_PLAY__ + __PA_DATA__ + raw pa!~ / m3u8 fallback)
    // =========================================================================
    private fun p4uUnseal(value: String?, key: String = p4uDefaultSealKey): String {
        if (value.isNullOrBlank()) return ""
        if (!value.startsWith(p4uSealPrefix)) return value
        var b64 = value.substring(p4uSealPrefix.length).replace("-", "+").replace("_", "/")
        when (b64.length % 4) {
            1 -> return ""
            2 -> b64 += "=="
            3 -> b64 += "="
        }
        return runCatching {
            val raw = Base64.decode(b64, Base64.NO_WRAP)
            val kb = key.toByteArray(Charsets.UTF_8)
            val out = StringBuilder(raw.size)
            for (i in raw.indices) {
                out.append(((raw[i].toInt() and 0xFF) xor (kb[i % kb.size].toInt() and 0xFF)).toChar())
            }
            val text = out.toString().trim()
            if (text.isEmpty() || text.any { it.code < 9 }) "" else text
        }.getOrDefault("")
    }

    private fun p4uExtractVar(html: String, varName: String): String? {
        val markers = listOf("window.$varName = ", "window.$varName=", "$varName = ", "$varName=")
        val at = markers.map { html.indexOf(it) }.firstOrNull { it >= 0 } ?: return null
        var start = html.indexOf('=', at) + 1
        while (start < html.length && html[start].isWhitespace()) start++
        if (start >= html.length || html[start] != '{') return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            when (c) {
                '\\' -> escaped = true
                '"' -> inString = !inString
                '{', '[' -> if (!inString) depth++
                '}', ']' -> if (!inString) {
                    depth--
                    if (depth == 0) return html.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private suspend fun fetchFromPlay4u(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        val queries = searchTitleVariants(lc)
        if (queries.isEmpty()) return
        val sStart = System.currentTimeMillis()
        getFirebaseDomain("play4u")?.takeIf { it.contains("play4u", true) }?.let { activePlay4uBase = it }

        val p4uHeaders = mapOf(
            "User-Agent" to p4uUa,
            "Accept" to "text/html,application/json;q=0.9,*/*;q=0.8",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to "$activePlay4uBase/"
        )

        val searchQueries = linkedSetOf<String>().apply {
            addAll(queries.take(2))
            if (!lc.searchQueryTitle.contains("hindi", true)) {
                add("${lc.searchQueryTitle} Hindi")
            }
        }.toList()

        val matchedItems = LinkedHashMap<String, P4uSearchItem>()
        for (qText in searchQueries) {
            val searchUrl = "$activePlay4uBase/api/search.php?q=${safeEncode(qText)}&page=1&per_page=15"
            val searchJson = safeGetText(searchUrl, p4uHeaders, timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "play4u").orEmpty()
            if (searchJson.isBlank()) continue
            val pageObj = runCatching { parseJson<P4uSearchPage>(searchJson) }.onFailure {
                MovieFoxSettingsDialog.logParsing("play4u", searchUrl, "SEARCH_JSON", it)
            }.getOrNull() ?: continue
            val validItems = pageObj.items.filter { !it.watch.isNullOrBlank() && titleMatchesCandidate(it.title, lc.pageTitle) }
            validItems.filter { item ->
                val mt = item.media_type.orEmpty().lowercase()
                if (lc.isTv) (mt.contains("tv") || mt.contains("series") || item.watch.orEmpty().contains("/series/"))
                else (mt.contains("movie") || item.watch.orEmpty().contains("/watch/"))
            }.forEach { item ->
                matchedItems.putIfAbsent(item.watch.orEmpty(), item)
            }
        }
        val selectedMatches = matchedItems.values.take(3)
        MovieFoxSettingsDialog.logSearch("play4u", lc.searchQueryTitle, selectedMatches.size, System.currentTimeMillis() - sStart)
        if (selectedMatches.isEmpty()) return

        val streamHeaders = mapOf("Referer" to "$activePlay4uBase/", "Origin" to activePlay4uBase)
        supervisorScope {
            selectedMatches.map { matched ->
                async(Dispatchers.IO) {
                    val watchPath = matched.watch.orEmpty()
                    var pageUrl = normalizeUrl(watchPath, activePlay4uBase)
                    var pageHtml = safeGetText(pageUrl, p4uHeaders, timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L), retries = 1, sourceTag = "play4u").orEmpty()
                    if (pageHtml.isBlank()) return@async

                    val itemLangCodes = (matched.langs.orEmpty() + matched.title.orEmpty().split(Regex("[^A-Za-z]+")))
                        .mapNotNull(::normalizeAudioLanguage)
                        .distinct()
                    var sealKey = p4uSealKeyRegex.find(pageHtml)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: p4uDefaultSealKey

                    if (lc.isTv && !watchPath.contains("/watch/")) {
                        val series = p4uExtractVar(pageHtml, "__PA_SERIES__")?.let {
                            runCatching { parseJson<P4uSeriesPayload>(it) }.getOrNull()
                        }
                        val targetSeason = series?.seasons?.values?.firstOrNull { (it.number ?: 0) == lc.season }
                            ?: series?.seasons?.entries?.firstOrNull { it.key.filter { c -> c.isDigit() }.toIntOrNull() == lc.season }?.value
                            ?: return@async
                        val epInfo = targetSeason.episodes?.values?.firstOrNull { it.number == lc.episode }
                            ?: targetSeason.episodes?.entries?.firstOrNull { it.key.filter { c -> c.isDigit() }.toIntOrNull() == lc.episode }?.value

                        val rawEpStream = listOfNotNull(epInfo?.hls, epInfo?.m3u8_url, epInfo?.url)
                            .map { p4uUnseal(it, sealKey).trim() }
                            .firstOrNull { it.isNotBlank() && (it.contains(".m3u8", true) || it.contains(".mp4", true) || it.startsWith("/")) }

                        if (!rawEpStream.isNullOrBlank()) {
                            val streamUrl = normalizeUrl(rawEpStream, activePlay4uBase)
                            if (streamUrl.startsWith("http") && streamUrl.trimEnd('/') != activePlay4uBase.trimEnd('/')) {
                                val topQ = epInfo?.qualities.orEmpty().mapNotNull {
                                    it.height ?: it.slug?.removeSuffix("p")?.toIntOrNull()
                                }.maxOrNull() ?: Qualities.P1080.value
                                val epCodes = epInfo?.languages.orEmpty().flatMap { listOfNotNull(it.name, it.code) }.mapNotNull(::normalizeAudioLanguage)
                                val merged = (epCodes + itemLangCodes).distinct()
                                val audioLabel = audioLanguageText(merged).ifBlank {
                                    epInfo?.languages.orEmpty().mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }.joinToString(" / ").ifBlank { "HLS" }
                                }
                                dispatchEmbedOrDirect("Play4u", audioLabel, streamUrl, "$activePlay4uBase/", lc, emitSub, emitLink, topQ, streamHeaders)
                                return@async
                            }
                        }

                        val epWatchTarget = epInfo?.watch?.takeIf { it.isNotBlank() }
                            ?: epInfo?.viewkey?.takeIf { it.isNotBlank() }?.let { "/watch/$it" }
                            ?: Jsoup.parse(pageHtml, pageUrl).select("a[href*=/watch/]").firstOrNull { a ->
                                val txt = "${a.text()} ${a.attr("href")}"
                                Regex("""(?i)(?:s0*${lc.season}\s*e0*${lc.episode}|episode\s*0*${lc.episode}\b|ep\s*0*${lc.episode}\b)""").containsMatchIn(txt)
                            }?.attr("href")
                        if (epWatchTarget.isNullOrBlank()) return@async
                        val epWatchUrl = normalizeUrl(epWatchTarget, activePlay4uBase)
                        val epHtml = safeGetText(epWatchUrl, p4uHeaders + ("Referer" to pageUrl), timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L), retries = 1, sourceTag = "play4u").orEmpty()
                        if (epHtml.isBlank()) return@async
                        pageUrl = epWatchUrl
                        pageHtml = epHtml
                        sealKey = p4uSealKeyRegex.find(pageHtml)?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: sealKey
                    }

                    val playJson = p4uExtractVar(pageHtml, "__PA_PLAY__") ?: p4uExtractVar(pageHtml, "__PA_DATA__")
                    val play = playJson?.let { runCatching { parseJson<P4uPlayPayload>(it) }.getOrNull() }
                    val playItemCodes = play?.item?.languages.orEmpty().flatMap { listOfNotNull(it.name, it.code) }.mapNotNull(::normalizeAudioLanguage)
                    var emitted = false
                    if (play != null && play.streams.isNotEmpty()) {
                        for (stream in play.streams) {
                            val unsealed = p4uUnseal(stream.m3u8_url, sealKey)
                            val link = if (unsealed.isNotBlank()) {
                                normalizeUrl(unsealed, activePlay4uBase)
                            } else {
                                val host = stream.domain_name?.takeIf { it.isNotBlank() }
                                val path = stream.m3u8_path?.takeIf { it.startsWith("/") }
                                if (host != null && path != null) "https://$host$path" else null
                            } ?: continue

                            val topQ = stream.qualities.orEmpty().mapNotNull {
                                it.height ?: it.slug?.removeSuffix("p")?.toIntOrNull()
                            }.maxOrNull() ?: Qualities.P1080.value
                            val streamCodes = stream.languages.orEmpty().flatMap { listOfNotNull(it.name, it.code) }.mapNotNull(::normalizeAudioLanguage)
                            val mergedCodes = (streamCodes + playItemCodes + itemLangCodes).distinct()
                            val audio = audioLanguageText(mergedCodes).ifBlank {
                                stream.languages.orEmpty().mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }.joinToString(" / ")
                            }
                            val label = buildString {
                                append(stream.label?.takeIf { it.isNotBlank() } ?: "Play4u")
                                if (audio.isNotBlank()) append(" • $audio")
                            }
                            emitted = true
                            dispatchEmbedOrDirect("Play4u", label, link, "$activePlay4uBase/", lc, emitSub, emitLink, topQ, streamHeaders)
                        }
                    }

                    val fallbackAudio = audioLanguageText((playItemCodes + itemLangCodes).distinct())
                        .takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()

                    if (!emitted) {
                        Regex("""["'](pa!~[A-Za-z0-9+/_=-]+)["']""").findAll(pageHtml).forEach { m ->
                            val unsealed = p4uUnseal(m.groupValues[1], sealKey).trim()
                            if (unsealed.isNotBlank()) {
                                val full = normalizeUrl(unsealed, activePlay4uBase)
                                if (full.startsWith("http") && (full.contains(".m3u8") || full.contains(".mp4"))) {
                                    emitted = true
                                    dispatchEmbedOrDirect("Play4u", "HLS$fallbackAudio", full, "$activePlay4uBase/", lc, emitSub, emitLink, Qualities.P1080.value, streamHeaders)
                                }
                            }
                        }
                    }
                    if (!emitted) {
                        Regex("""https?://[^"'\s<>\\]+\.m3u8[^"'\s<>\\]*""").findAll(pageHtml).take(4).forEach { m ->
                            val clean = m.value.replace("\\/", "/")
                            emitted = true
                            dispatchEmbedOrDirect("Play4u", "Stream$fallbackAudio", clean, "$activePlay4uBase/", lc, emitSub, emitLink, Qualities.P1080.value, streamHeaders)
                        }
                    }
                    if (!emitted) {
                        Jsoup.parse(pageHtml, pageUrl).select("iframe[src], iframe[data-src]").take(3).forEach { ifr ->
                            val src = ifr.attr("data-src").ifBlank { ifr.attr("src") }.trim()
                            if (src.startsWith("http")) {
                                dispatchEmbedOrDirect("Play4u", "Embed$fallbackAudio", src, pageUrl, lc, emitSub, emitLink)
                            }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    // =========================================================================
    // SERVER 7: ANIMEWORLDINDIA
    // =========================================================================
    private suspend fun fetchFromAnimeWorld(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        getFirebaseDomain("animeworldindia")?.takeIf { it.contains("animeworld", true) }?.let { activeAnimeWorldBase = it }

        val awHeaders = mapOf(
            "User-Agent" to awBrowserUa,
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Referer" to "$activeAnimeWorldBase/"
        )
        val searchHtml = safeGetText(
            "$activeAnimeWorldBase/page/1/?s=${safeEncode(lc.searchQueryTitle)}",
            awHeaders,
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "animeworld",
            useCloudflareBypass = true
        ).orEmpty()
        if (searchHtml.isBlank()) return

        val searchDoc = Jsoup.parse(searchHtml, activeAnimeWorldBase)
        val matchedUrl = searchDoc.select("li.post, article.post").firstNotNullOfOrNull { el ->
            val link = el.selectFirst("a[href*=/series/], a[href*=/movies/]")?.attr("href")?.trim().orEmpty()
            val title = el.selectFirst("h2, h3")?.text()?.trim().orEmpty()
            if (link.isNotEmpty() && !link.endsWith("/series/") && !link.endsWith("/movies/") && titleMatchesCandidate(title, lc.pageTitle)) {
                normalizeUrl(link, activeAnimeWorldBase)
            } else null
        }
        MovieFoxSettingsDialog.logSearch("animeworld", lc.searchQueryTitle, if (matchedUrl != null) 1 else 0, System.currentTimeMillis() - sStart)
        if (matchedUrl == null) return

        val detailHtml = safeGetText(
            matchedUrl,
            awHeaders,
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "animeworld",
            useCloudflareBypass = true
        ).orEmpty()
        if (detailHtml.isBlank()) return
        val detailDoc = Jsoup.parse(detailHtml, matchedUrl)

        var watchPageUrl = matchedUrl
        if (lc.isTv && !matchedUrl.contains("/movies/")) {
            val epLinks = detailDoc.select("a[href*=/episode/]")
                .map { normalizeUrl(it.attr("href"), activeAnimeWorldBase) }
                .distinct()

            val matchedEp = epLinks.firstOrNull { href ->
                val m = Regex("""(\d+)x(\d+)""").find(href)
                val sNum = m?.groupValues?.get(1)?.toIntOrNull()
                val eNum = m?.groupValues?.get(2)?.toIntOrNull()
                eNum == lc.episode && (sNum == null || sNum == lc.season)
            }

            if (matchedEp != null) {
                watchPageUrl = matchedEp
            } else {
                val postId = detailDoc.select("[data-post]").firstOrNull()?.attr("data-post").orEmpty()
                if (postId.isNotBlank()) {
                    val ajaxUrl = "$activeAnimeWorldBase/wp-admin/admin-ajax.php?action=action_select_season&season=${lc.season}&post=$postId"
                    val ajaxHtml = safeGetText(
                        ajaxUrl,
                        awHeaders + ("X-Requested-With" to "XMLHttpRequest"),
                        timeoutSec = lc.reqTimeoutSec,
                        retries = 1,
                        sourceTag = "animeworld"
                    ).orEmpty()
                    val ajaxEpLinks = Jsoup.parse(ajaxHtml, activeAnimeWorldBase)
                        .select("a[href*=/episode/]")
                        .map { normalizeUrl(it.attr("href"), activeAnimeWorldBase) }
                        .distinct()
                    ajaxEpLinks.firstOrNull { href ->
                        val m = Regex("""(\d+)x(\d+)""").find(href)
                        val eNum = m?.groupValues?.get(2)?.toIntOrNull()
                        eNum == lc.episode || ajaxEpLinks.size == 1
                    }?.let { watchPageUrl = it }
                }
            }
        }

        val pageHtml = if (watchPageUrl == matchedUrl) {
            detailHtml
        } else {
            safeGetText(
                watchPageUrl,
                awHeaders,
                timeoutSec = lc.reqTimeoutSec,
                retries = 1,
                sourceTag = "animeworld",
                useCloudflareBypass = true
            ).orEmpty()
        }
        if (pageHtml.isBlank()) return

        val pageDoc = Jsoup.parse(pageHtml, watchPageUrl)
        val iframes = pageDoc.select("iframe").mapNotNull { el ->
            val src = el.attr("data-src").ifBlank { el.attr("src") }.trim()
            if (src.isNotBlank()) normalizeUrl(src, activeAnimeWorldBase) else null
        }.distinct()

        for (iframe in iframes) {
            if (iframe.contains("zephyrix", true) || iframe.contains("zephyrflick", true)) {
                val videoId = Regex("/video/([a-f0-9]+)").find(iframe)?.groupValues?.get(1) ?: continue
                val playerBase = Regex("(https?://[^/]+)").find(iframe)?.groupValues?.get(1) ?: continue
                val endpoint = "$playerBase/player/index.php?data=$videoId&do=getVideo"

                val postRes = try {
                    app.post(
                        endpoint,
                        data = mapOf("hash" to videoId, "r" to "$activeAnimeWorldBase/"),
                        headers = mapOf(
                            "X-Requested-With" to "XMLHttpRequest",
                            "Origin" to playerBase,
                            "Referer" to "$playerBase/video/$videoId",
                            "Accept" to "application/json, text/javascript, */*; q=0.01",
                            "User-Agent" to awBrowserUa
                        ),
                        timeout = lc.reqTimeoutSec
                    )
                } catch (e: Exception) {
                    val isTimeout = e.message?.contains("timeout", true) == true ||
                        e.javaClass.simpleName.contains("Timeout", true) ||
                        e.javaClass.simpleName.contains("InterruptedIO", true)
                    if (isTimeout) {
                        MovieFoxSettingsDialog.logTimeout("animeworld", endpoint, lc.reqTimeoutSec, "GET_VIDEO")
                    } else {
                        logError("animeworld", endpoint, e, "GET_VIDEO")
                    }
                    continue
                }

                val vid = runCatching { parseJson<AwZephyrixVideo>(postRes.text) }.onFailure {
                    MovieFoxSettingsDialog.logParsing("animeworld", iframe, "ZEPHYRIX_JSON", it)
                }.getOrNull() ?: continue

                val rawStream = vid.videoSource ?: vid.securedLink ?: continue
                val streamUrl = normalizeUrl(rawStream, playerBase)
                if (streamUrl.startsWith("http")) {
                    dispatchEmbedOrDirect(
                        "AnimeWorld",
                        "Multi-Audio HLS",
                        streamUrl,
                        "$playerBase/",
                        lc,
                        emitSub,
                        emitLink,
                        Qualities.P1080.value,
                        mapOf("User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                    )
                }
            }
        }
    }

    // =========================================================================
    // SERVER 8: THEMOVIESFLIX (themoviesflix.eat + Fallback Group Parser)
    // =========================================================================
    private data class TmfStreamItem(
        val name: String,
        val url: String,
        val type: ExtractorLinkType,
        val headers: Map<String, String> = emptyMap()
    )

    private data class TmfDriveData(
        val title: String,
        val quality: Int?,
        val info: String,
        val links: List<String>,
        val episodes: Map<Int, List<String>>
    )

    private fun tmfHeaders(referer: String? = null): Map<String, String> {
        val h = LinkedHashMap<String, String>()
        h["User-Agent"] = tmfDesktopUa
        h["Accept"] = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8"
        h["Accept-Language"] = "en-US,en;q=0.9"
        h["Upgrade-Insecure-Requests"] = "1"
        referer?.let { h["Referer"] = it }
        return h
    }

    private suspend fun tmfCandidateDomains(): List<String> {
        val fb = getFirebaseDomain("themoviesflix")?.removeSuffix("/")
        return MovieFoxSettingsDialog.getAllCandidateDomains(
            ctxOrNull(), "themoviesflix", listOfNotNull(activeTmfBase) + tmfFallbackDomains + listOfNotNull(fb)
        ).take(5)
    }

    private fun tmfQualityOf(text: String): Int? =
        Regex("""(\d{3,4})[pP]\b""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: if (text.contains("2160", true) || text.contains("4K", true) || text.contains("UHD", true)) 2160 else null

    private fun tmfInfoOf(title: String): String =
        Regex("""[\[{(]([^\]})]+)[\]})]""").findAll(title)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() && !it.equals("links", true) && !it.matches(Regex("""\d{4}""")) }
            .joinToString(" · ")

    private fun tmfParseDriveDoc(doc: Document): TmfDriveData? {
        val title = doc.selectFirst("h1")?.text()?.trim()
            ?: doc.title().substringBefore(" – ").substringBefore(" - ").trim()
        if (title.contains("zip", true)) return null

        val junk = listOf(
            "nexdrive", "mobilejsr", "vglist", "w.org", "wordpress", "gmpg",
            "googleapis", "googletagmanager", "font-awesome", "schema", "category/",
            "t.me/+", "telegram"
        )
        fun isJunk(href: String) = junk.any { href.contains(it, true) }

        var encodedHtml: String? = null
        for (script in doc.select("script")) {
            val data = script.data()
            if (!data.contains("encoded")) continue
            val blob = Regex("""const\s+encoded\s*=\s*["]([A-Za-z0-9+/=]+)["]""").find(data)?.groupValues?.get(1) ?: continue
            val decoded = runCatching { base64Decode(blob) }.getOrNull()
            if (decoded != null && decoded.contains("<")) {
                encodedHtml = decoded
                break
            }
        }

        val root = if (encodedHtml != null) {
            Jsoup.parse(encodedHtml).body()
        } else {
            doc.selectFirst("article") ?: doc.selectFirst("div.entry-content")
                ?: return TmfDriveData(title, tmfQualityOf(title), tmfInfoOf(title), emptyList(), emptyMap())
        }

        val links = root.select("a[href]").mapNotNull { a ->
            val href = a.attr("href").trim()
            if (href.startsWith("http") && !isJunk(href)) href else null
        }.distinct()

        val episodes = mutableMapOf<Int, MutableList<String>>()
        for (h4 in root.select("h4")) {
            val text = h4.text().trim()
            if (!text.contains("Episode", true)) continue
            val epNum = Regex("""Episodes?\s*:?\s*0*(\d+)""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val epLinks = mutableListOf<String>()
            var sibling = h4.nextElementSibling()
            var attempts = 0
            while (sibling != null && attempts < 3) {
                for (a in sibling.select("a[href]")) {
                    val href = a.attr("href").trim()
                    if (href.startsWith("http") && !isJunk(href)) epLinks.add(href)
                }
                if (epLinks.isNotEmpty()) break
                sibling = sibling.nextElementSibling()
                attempts++
            }
            if (epLinks.isNotEmpty()) {
                episodes.getOrPut(epNum) { mutableListOf() }.addAll(epLinks.distinct())
            }
        }

        return TmfDriveData(title, tmfQualityOf(title), tmfInfoOf(title), links, episodes)
    }

    private suspend fun tmfFetchDriveOnce(rawUrl: String, referer: String, timeoutSec: Long = currentTimeoutSec(25L)): Document? {
        val jar = mutableMapOf<String, String>()
        var current = rawUrl
        val seen = mutableSetOf<String>()
        repeat(10) {
            if (!seen.add(current)) return null
            val res = runCatching {
                app.get(current, headers = tmfHeaders(referer), cookies = jar, allowRedirects = false, timeout = timeoutSec)
            }.getOrNull() ?: return null
            jar.putAll(res.cookies)
            val loc = res.headers["location"]?.trim().orEmpty()
            if (loc.isEmpty()) {
                val ok = res.code == 200
                val body = if (ok) runCatching { res.text }.getOrNull().orEmpty() else ""
                runCatching { res.okhttpResponse.close() }
                if (!ok || body.contains("challenge-platform") || body.contains("Just a moment", true)) return null
                return Jsoup.parse(body, current)
            }
            runCatching { res.okhttpResponse.close() }
            current = when {
                loc.startsWith("http") -> loc
                loc.startsWith("/") -> {
                    val u = URI(current)
                    "${u.scheme}://${u.host}$loc"
                }
                else -> "${current.trimEnd('/')}/$loc"
            }
        }
        return null
    }

    private suspend fun tmfFetchDrivePage(url: String, referer: String, timeoutSec: Long = currentTimeoutSec(25L)): TmfDriveData? {
        val key = url.replace("nexdrive.beer", "mobilejsr.best").replace("nexdrive.fit", "mobilejsr.best")
        tmfDriveCache[key]?.let { (ts, cached) ->
            if (System.currentTimeMillis() - ts < 5 * 60 * 1000L) return cached
        }
        return tmfDriveMutex.withLock {
            tmfDriveCache[key]?.let { (ts, cached) ->
                if (System.currentTimeMillis() - ts < 5 * 60 * 1000L) return cached
            }
            val mirror = if (key.contains("mobilejsr.best")) key.replace("mobilejsr.best", "nexdrive.beer") else key
            val parsed = withTimeoutOrNull((timeoutSec * 1000L).coerceAtLeast(25_000L)) {
                supervisorScope {
                    val j1 = async(Dispatchers.IO) { tmfFetchDriveOnce(key, referer, timeoutSec) }
                    val j2 = async(Dispatchers.IO) { tmfFetchDriveOnce(mirror, referer, timeoutSec) }
                    val doc = j1.await() ?: j2.await()
                    j1.cancel()
                    j2.cancel()
                    doc?.let { tmfParseDriveDoc(it) }
                }
            }
            tmfDriveCache[key] = System.currentTimeMillis() to parsed
            parsed
        }
    }

    private suspend fun tmfRedirectOf(url: String, referer: String?, timeoutSec: Long = currentTimeoutSec(25L)): String? {
        var current = url
        repeat(6) {
            val res = runCatching {
                app.get(current, headers = tmfHeaders(referer), allowRedirects = false, timeout = timeoutSec)
            }.getOrNull() ?: return null
            val loc = res.headers["location"]?.trim().orEmpty()
            runCatching { res.okhttpResponse.close() }
            if (loc.isEmpty()) return current
            current = when {
                loc.startsWith("http") -> loc
                loc.startsWith("/") -> {
                    val u = URI(current)
                    "${u.scheme}://${u.host}$loc"
                }
                else -> return null
            }
        }
        return current
    }

    private suspend fun tmfResolveFastDl(url: String, timeoutSec: Long = currentTimeoutSec(25L)): List<TmfStreamItem> {
        val text = safeGetText(url, tmfHeaders(), timeoutSec = timeoutSec, retries = 1, sourceTag = "themoviesflix").orEmpty()
        if (text.isBlank() || text.contains("File is Deleted") || text.contains("Something went wrong")) return emptyList()
        val reurl = Regex("""var\s+reurl\s*=\s*"([^"]+)"""").find(text)?.groupValues?.get(1)
            ?: Regex("""'(https://fastdl\.[^']*dl\.php\?link=[^']+)'""").find(text)?.groupValues?.get(1)
            ?: Regex("""'(https://hubcdn\.[^']*dl\.php\?link=[^']+)'""").find(text)?.groupValues?.get(1)
            ?: return emptyList()
        val carrier = Regex("""[?&]r=([A-Za-z0-9+/=_-]+)""").find(reurl)?.groupValues?.get(1)?.let { wrapped ->
            val padded = if (wrapped.length % 4 > 0) wrapped + "=".repeat(4 - wrapped.length % 4) else wrapped
            runCatching { base64Decode(padded) }.getOrNull()
        } ?: reurl
        val googleUrl = Regex("""link=(https?://[^&"']+)""").find(carrier)?.groupValues?.get(1) ?: return emptyList()
        val direct = URLDecoder.decode(googleUrl, "UTF-8")
        if (!direct.startsWith("http")) return emptyList()
        val u = runCatching { URI(url) }.getOrNull()
        val ref = if (u != null && u.host != null) "${u.scheme}://${u.host}/" else ""
        return listOf(TmfStreamItem("G-Direct", direct, ExtractorLinkType.VIDEO, if (ref.isNotBlank()) mapOf("Referer" to ref) else emptyMap()))
    }

    private suspend fun tmfResolveVegaDrive(url: String, timeoutSec: Long = currentTimeoutSec(25L)): List<TmfStreamItem> {
        val html = safeGetText(url, tmfHeaders(), timeoutSec = timeoutSec, retries = 1, sourceTag = "themoviesflix").orEmpty()
        if (html.isBlank()) return emptyList()
        val doc = Jsoup.parse(html, url)
        val token = url.substringAfter("/s/").substringBefore("?").trimEnd('/')
        val vegaBase = doc.select("a[href]").map { it.attr("href") }
            .firstOrNull { it.contains("/d/") || it.contains("/go/") }
            ?.let { runCatching { URI(it).let { u -> "${u.scheme}://${u.host}" } }.getOrNull() }
            ?: "https://one.vegadrive.me"

        val out = mutableListOf<TmfStreamItem>()
        val drop = tmfRedirectOf("$vegaBase/go/$token/skydrop", "$vegaBase/", timeoutSec)
        if (drop != null && drop.contains("googleusercontent") && !drop.substringAfterLast("/").contains(".zip", true)) {
            out.add(TmfStreamItem("V-Drive Vegadrop (10Gbps)", drop, ExtractorLinkType.VIDEO))
        }
        val pixel = tmfRedirectOf("$vegaBase/go/$token/pixeldrain", "$vegaBase/", timeoutSec)
        val pHost = pixel?.let { runCatching { URI(it).host?.lowercase() }.getOrNull() }.orEmpty()
        if (pixel != null && pHost.contains("pixeldrain")) {
            val id = pixel.substringBefore("?").substringBefore("#").substringAfterLast("/")
            if (id.isNotBlank()) out.add(TmfStreamItem("V-Drive Pixeldrain", "https://pixeldrain.com/api/file/$id", ExtractorLinkType.VIDEO))
        }
        return out.distinctBy { it.url }
    }

    private suspend fun tmfResolveFilePress(url: String, timeoutSec: Long = currentTimeoutSec(25L)): List<TmfStreamItem> =
        withTimeoutOrNull((timeoutSec * 1000L).coerceAtLeast(25_000L)) {
            val id = tmfFilePressIdRegex.find(url)?.groupValues?.get(1) ?: return@withTimeoutOrNull emptyList()
            val apiBase = "https://filebee.xyz/api"
            val infoText = safeGetText("$apiBase/file/get/$id", tmfHeaders("https://filebee.xyz/"), timeoutSec = timeoutSec, retries = 1, sourceTag = "themoviesflix").orEmpty()
            val info = runCatching { JSONObject(infoText).optJSONObject("data") }.getOrNull() ?: return@withTimeoutOrNull emptyList()
            val fileName = info.optString("name")
            if (Regex("""(?i)\.(zip|rar|7z)\s*$""").containsMatchIn(fileName.trim())) return@withTimeoutOrNull emptyList()

            suspend fun postStep(endpoint: String, taskOrId: String, method: String): String? {
                val body = JSONObject().put("captchaValue", "").put("id", taskOrId).put("method", method).toString()
                val res = runCatching {
                    app.post(
                        "$apiBase/$endpoint/",
                        headers = tmfHeaders("https://filebee.xyz/") + mapOf(
                            "Content-Type" to "application/json",
                            "Accept" to "application/json",
                            "Origin" to "https://filebee.xyz"
                        ),
                        json = body,
                        timeout = timeoutSec
                    )
                }.getOrNull() ?: return null
                val parsed = runCatching { JSONObject(res.text) }.getOrNull() ?: return null
                if (!parsed.optBoolean("status")) return null
                return when (val d = parsed.opt("data")) {
                    is String -> d.takeIf { it.isNotBlank() }
                    is JSONArray -> (0 until d.length()).firstNotNullOfOrNull { i -> d.optString(i).takeIf { it.startsWith("http") } }
                    else -> null
                }
            }

            val out = mutableListOf<TmfStreamItem>()
            val telegram = postStep("file/downlaod", id, "telegramDownload")
            if (telegram != null && telegram.startsWith("http")) {
                out.add(TmfStreamItem("FilePress Telegram", telegram, ExtractorLinkType.VIDEO))
            }
            out
        } ?: emptyList()

    private suspend fun fetchFromTheMoviesFlix(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        var dom = activeTmfBase
        var matchedUrl: String? = null
        for (cand in tmfCandidateDomains()) {
            var responded = false
            for (qText in searchTitleVariants(lc)) {
                val h = safeGetText(
                    "$cand/?s=${safeEncode(qText)}",
                    tmfHeaders(),
                    timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
                    retries = 1,
                    sourceTag = "themoviesflix",
                    useCloudflareBypass = true
                ).orEmpty()
                if (h.isBlank()) continue
                responded = true
                if (!h.contains("featured-thumbnail", true) && !h.contains("latestpost", true)) continue
                val searchDoc = Jsoup.parse(h, cand)
                matchedUrl = searchDoc.select("article.latestpost a[id=featured-thumbnail], article.latestpost h2 a").firstNotNullOfOrNull { a ->
                    val href = a.attr("href").trim()
                    val tRaw = a.attr("title").ifBlank { a.selectFirst("img")?.attr("alt").orEmpty() }.ifBlank { a.text() }
                    if (href.isNotEmpty() && titleMatchesCandidate(tRaw, lc.pageTitle)) normalizeUrl(href, cand) else null
                }
                if (matchedUrl != null) {
                    dom = cand
                    activeTmfBase = cand
                    MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "themoviesflix", cand)
                    break
                }
            }
            if (matchedUrl != null || responded) break
        }
        MovieFoxSettingsDialog.logSearch("themoviesflix", lc.searchQueryTitle, if (matchedUrl != null) 1 else 0, System.currentTimeMillis() - sStart, dom)
        if (matchedUrl == null) return

        val detailHtml = safeGetText(
            matchedUrl,
            tmfHeaders(dom),
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "themoviesflix",
            useCloudflareBypass = true
        ).orEmpty()
        if (detailHtml.isBlank()) return

        val doc = Jsoup.parse(detailHtml, matchedUrl)
        val entry = doc.selectFirst("div.entry-content") ?: return

        data class TmfGroup(val label: String, val redirectUrl: String)
        var groups = entry.select("div.mfx-download-group").flatMap { div ->
            val label = div.selectFirst("h3")?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            if (tmfPackRegex.containsMatchIn(label)) return@flatMap emptyList()
            div.select("a[href]").mapNotNull { a ->
                val txt = a.text().trim()
                val href = a.attr("href").trim()
                if (!href.startsWith("http") || txt.contains("Batch", true) || txt.contains("Zip", true) || tmfPackRegex.containsMatchIn(txt)) null
                else TmfGroup(label, href)
            }
        }.distinctBy { it.redirectUrl }

        if (groups.isEmpty()) {
            groups = entry.select("a[href]").mapNotNull { a ->
                val href = a.attr("href").trim()
                val txt = a.text().trim()
                val heading = a.parent()?.previousElementSibling()?.text().orEmpty()
                val label = "$heading $txt".trim()
                val isDriveOrHost = href.contains("nexdrive", true) || href.contains("mobilejsr", true) ||
                    href.contains("vglist", true) || href.contains("fastdl", true) ||
                    href.contains("hubcloud", true) || href.contains("gdflix", true) ||
                    href.contains("vegadrive", true) || href.contains("filebee", true)
                if (!href.startsWith("http") || !isDriveOrHost || txt.contains("Batch", true) || txt.contains("Zip", true) || tmfPackRegex.containsMatchIn(label)) {
                    null
                } else {
                    TmfGroup(label, href)
                }
            }.distinctBy { it.redirectUrl }
        }

        if (groups.isEmpty()) return

        val selectedGroups = if (lc.isTv) {
            val bySeason = groups.filter { g ->
                val sNum = Regex("""Season\s*(\d+)""", RegexOption.IGNORE_CASE).find(g.label)?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex("""\bS(\d+)\b""", RegexOption.IGNORE_CASE).find(g.label)?.groupValues?.get(1)?.toIntOrNull()
                sNum == lc.season
            }
            bySeason.ifEmpty { groups }.take(2)
        } else {
            groups.take(2)
        }

        for (grp in selectedGroups) {
            val drive = tmfFetchDrivePage(grp.redirectUrl, matchedUrl, lc.reqTimeoutSec) ?: continue
            val hrefs = if (lc.isTv) drive.episodes[lc.episode].orEmpty() else drive.links
            if (hrefs.isEmpty()) continue
            val qHint = drive.quality ?: Qualities.P1080.value
            val suffix = if (drive.info.isBlank()) "" else " · ${drive.info}"

            for (href in hrefs.distinct().take(4)) {
                val resolvedItems = when {
                    href.contains("fastdl.", true) || href.contains("hubcdn.", true) -> tmfResolveFastDl(href, lc.reqTimeoutSec)
                    href.contains("vegadrive.", true) || href.contains("m-drive.", true) -> tmfResolveVegaDrive(href, lc.reqTimeoutSec)
                    href.contains("filebee.", true) || href.contains("filepress.", true) || href.contains("fpgo.", true) -> tmfResolveFilePress(href, lc.reqTimeoutSec)
                    else -> emptyList()
                }
                if (resolvedItems.isNotEmpty()) {
                    for (s in resolvedItems) {
                        dispatchEmbedOrDirect("TheMoviesFlix", "${s.name}$suffix", s.url, "", lc, emitSub, emitLink, qHint, s.headers)
                    }
                } else {
                    dispatchEmbedOrDirect("TheMoviesFlix", "Mirror$suffix", href, "https://mobilejsr.best/", lc, emitSub, emitLink, qHint)
                }
            }
        }
    }

    // =========================================================================
    // SERVER 9: VEGAMOVIES (Parallel Domain Race -> V-Cloud FSL + Pixeldrain)
    // =========================================================================
    private suspend fun fetchFromVegaMovies(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank() && lc.imdbId.isBlank()) return
        val fbDom = getFirebaseDomain("vegamovies")?.removeSuffix("/")
        val csDom = getCsDynamicUrl("vegamovies", "").removeSuffix("/").takeIf { it.startsWith("http") }
        val candidates = MovieFoxSettingsDialog.getAllCandidateDomains(ctxOrNull(), "vegamovies", listOfNotNull(activeVegaBase) + vegaFallbackDomains + listOfNotNull(fbDom, csDom)).take(8)

        val searchWinner = supervisorScope {
            val jobs = candidates.map { dom ->
                async(Dispatchers.IO) {
                    val sStart = System.currentTimeMillis()
                    val found = linkedSetOf<String>()
                    val tsQuery = lc.imdbId.ifBlank { lc.searchQueryTitle }
                    val tsJson = safeGetText(
                        "$dom/search.php?q=${safeEncode(tsQuery)}&page=1",
                        mapOf("Referer" to "$dom/"),
                        timeoutSec = lc.reqTimeoutSec.coerceAtMost(8L),
                        retries = 1,
                        sourceTag = "vegamovies",
                        useCloudflareBypass = true
                    ).orEmpty()
                    if (tsJson.startsWith("{")) {
                        runCatching {
                            val hits = JSONObject(tsJson).optJSONArray("hits")
                            if (hits != null) {
                                for (i in 0 until hits.length()) {
                                    val docObj = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                                    val perm = docObj.optString("permalink", "").trim()
                                    val postTitle = docObj.optString("post_title", "").replace("Download ", "", true).trim()
                                    val hitImdb = docObj.optString("imdb_id", "").trim()
                                    if (perm.isNotBlank() && ((lc.imdbId.isNotBlank() && hitImdb == lc.imdbId) || titleMatchesCandidate(postTitle, lc.pageTitle))) {
                                        found.add(normalizeUrl(perm, dom))
                                    }
                                }
                            }
                        }
                    }
                    if (found.isEmpty()) {
                        for (qText in searchTitleVariants(lc)) {
                            val tsTitleJson = safeGetText(
                                "$dom/search.php?q=${safeEncode(qText)}&page=1",
                                mapOf("Referer" to "$dom/"),
                                timeoutSec = lc.reqTimeoutSec.coerceAtMost(8L),
                                retries = 1,
                                sourceTag = "vegamovies",
                                useCloudflareBypass = true
                            ).orEmpty()
                            if (tsTitleJson.startsWith("{")) {
                                runCatching {
                                    val hits = JSONObject(tsTitleJson).optJSONArray("hits")
                                    if (hits != null) {
                                        for (i in 0 until hits.length()) {
                                            val docObj = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                                            val perm = docObj.optString("permalink", "").trim()
                                            val postTitle = docObj.optString("post_title", "").replace("Download ", "", true).trim()
                                            if (perm.isNotBlank() && titleMatchesCandidate(postTitle, lc.pageTitle)) {
                                                found.add(normalizeUrl(perm, dom))
                                            }
                                        }
                                    }
                                }
                            }
                            if (found.isEmpty()) {
                                val wpHtml = safeGetText(
                                    "$dom/?s=${safeEncode(qText)}",
                                    mapOf("Referer" to "$dom/"),
                                    timeoutSec = lc.reqTimeoutSec.coerceAtMost(8L),
                                    retries = 1,
                                    sourceTag = "vegamovies",
                                    useCloudflareBypass = true
                                ).orEmpty()
                                if (wpHtml.isNotBlank()) {
                                    Jsoup.parse(wpHtml, dom).select("article h2 a, article h3 a, .blog-items a[href]").firstOrNull { a ->
                                        val t = a.attr("title").ifBlank { a.text() }.replace("Download ", "", true)
                                        a.attr("href").isNotBlank() && titleMatchesCandidate(t, lc.pageTitle)
                                    }?.attr("href")?.let { found.add(normalizeUrl(it, dom)) }
                                }
                            }
                            if (found.isNotEmpty()) break
                        }
                    }
                    MovieFoxSettingsDialog.logSearch("vegamovies", lc.searchQueryTitle, found.size, System.currentTimeMillis() - sStart, dom)
                    if (found.isNotEmpty()) dom to found.first() else null
                }
            }
            var winner: Pair<String, String>? = null
            val pending = jobs.toMutableList()
            while (pending.isNotEmpty()) {
                val completed = kotlinx.coroutines.selects.select<Pair<Deferred<Pair<String, String>?>, Pair<String, String>?>> {
                    pending.forEach { job ->
                        job.onAwait { result -> job to result }
                    }
                }
                pending.remove(completed.first)
                if (completed.second != null) {
                    winner = completed.second
                    pending.forEach { it.cancel() }
                    break
                }
            }
            winner
        } ?: return

        val (dom, matchedUrl) = searchWinner
        activeVegaBase = dom
        MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "vegamovies", dom)

        val detailHtml = safeGetText(
            matchedUrl,
            mapOf("Referer" to "$dom/"),
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "vegamovies",
            useCloudflareBypass = true
        ).orEmpty()
        if (detailHtml.isBlank()) return

        val document = Jsoup.parse(detailHtml, matchedUrl)
        val vcloudTargets = linkedSetOf<String>()

        if (lc.isTv) {
            val hTags = document.select("main > h3:matches((?i)(4K|[0-9]*0p)), main > h5:matches((?i)(4K|[0-9]*0p)), h3:matches((?i)(4K|[0-9]*0p)), h4:matches((?i)(4K|[0-9]*0p))")
                .filter { !it.text().contains("Zip", true) }

            for (tag in hTags) {
                val realSeason = Regex("""(?:Season\s*|S)0*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(tag.text())?.groupValues?.get(1)?.toIntOrNull() ?: 0
                if (realSeason != 0 && realSeason != lc.season) continue

                val pTag = tag.nextElementSibling()
                val aTags = if (pTag != null && pTag.tagName() == "p") pTag.select("a") else tag.select("a")
                val unilink = aTags.firstOrNull {
                    it.text().contains("V-Cloud", true) ||
                        it.text().contains("Episode", true) ||
                        it.text().contains("Download", true)
                } ?: aTags.firstOrNull { it.text().contains("G-Direct", true) }

                val eUrl = unilink?.attr("href")?.trim().orEmpty()
                if (eUrl.isBlank()) continue

                val epPageHtml = safeGetText(
                    normalizeUrl(eUrl, dom),
                    mapOf("Referer" to matchedUrl),
                    timeoutSec = lc.reqTimeoutSec,
                    retries = 1,
                    sourceTag = "vegamovies",
                    useCloudflareBypass = true
                ).orEmpty()
                if (epPageHtml.isBlank()) continue

                val epDoc = Jsoup.parse(epPageHtml, eUrl)
                val epVcloudList = epDoc.select("p > a, a[href]").mapNotNull { a ->
                    val href = a.attr("href").trim()
                    if (href.contains("vcloud", true) || href.contains("hubcloud", true)) href else null
                }.distinct()

                val targetIdx = (lc.episode - 1).coerceAtLeast(0)
                epVcloudList.getOrNull(targetIdx)?.let { vcloudTargets.add(it) }
            }
        } else {
            val buttons = document.select("a:has(button.dwd-button)")
            for (btn in buttons.take(5)) {
                val link = normalizeUrl(btn.attr("href"), dom)
                if (!link.startsWith("http")) continue
                val interHtml = safeGetText(
                    link,
                    mapOf("Referer" to matchedUrl),
                    timeoutSec = lc.reqTimeoutSec,
                    retries = 1,
                    sourceTag = "vegamovies",
                    useCloudflareBypass = true
                ).orEmpty()
                if (interHtml.isBlank()) continue

                val interDoc = Jsoup.parse(interHtml, link)
                val vcloudHref = interDoc.select("a:contains(V-Cloud), a[href*=vcloud], a[href*=hubcloud]")
                    .firstOrNull()?.attr("href")?.trim().orEmpty()
                if (vcloudHref.startsWith("http")) {
                    vcloudTargets.add(vcloudHref)
                }
            }
        }

        for (vLink in vcloudTargets.take(5)) {
            dispatchEmbedOrDirect("VegaMovies", "V-Cloud", vLink, matchedUrl, lc, emitSub, emitLink)
        }
    }

    // =========================================================================
    // SERVER 10: BOLLYFLIX (new1.bollyflix.tours + Season Filter First)
    // =========================================================================
    private suspend fun bypassBollyFlixSidexfee(id: String, timeoutSec: Long): String {
        val raw = safeGetText("https://web.sidexfee.com/?id=$id", timeoutSec = timeoutSec, retries = 1, sourceTag = "bollyflix").orEmpty()
        val encoded = Regex("""link":"([^"]+)""").find(raw)?.groupValues?.get(1)?.replace("\\/", "/").orEmpty()
        if (encoded.isBlank()) return ""
        return runCatching {
            String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8).trim()
        }.getOrDefault("")
    }

    private suspend fun fetchFromBollyFlix(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank() && lc.imdbId.isBlank()) return
        val csDom = getCsDynamicUrl("bollyflix", "").removeSuffix("/").takeIf { it.startsWith("http") }
        val fbDom = getFirebaseDomain("bollyflix")?.removeSuffix("/")
        val candidates = MovieFoxSettingsDialog.getAllCandidateDomains(ctxOrNull(), "bollyflix", listOfNotNull(activeBollyFlixBase) + bollyFlixFallbackDomains + listOfNotNull(csDom, fbDom)).take(5)

        for (dom in candidates) {
            val sStart = System.currentTimeMillis()
            val queryStr = lc.imdbId.ifBlank { lc.searchQueryTitle }
            val searchHtml = safeGetText(
                "$dom/search/${safeEncode(queryStr)}/page/1/",
                mapOf("Referer" to "$dom/"),
                timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L),
                retries = 1,
                sourceTag = "bollyflix",
                useCloudflareBypass = true
            ).orEmpty()

            var searchDoc = if (searchHtml.isNotBlank()) Jsoup.parse(searchHtml, dom) else null
            var articles = searchDoc?.select("div.post-cards > article, article").orEmpty()

            if (articles.isEmpty() && lc.imdbId.isNotBlank() && lc.searchQueryTitle.isNotBlank()) {
                val titleHtml = safeGetText(
                    "$dom/search/${safeEncode(lc.searchQueryTitle)}/page/1/",
                    mapOf("Referer" to "$dom/"),
                    timeoutSec = lc.reqTimeoutSec.coerceAtMost(8L),
                    retries = 1,
                    sourceTag = "bollyflix",
                    useCloudflareBypass = true
                ).orEmpty()
                if (titleHtml.isNotBlank()) {
                    searchDoc = Jsoup.parse(titleHtml, dom)
                    articles = searchDoc.select("div.post-cards > article, article")
                }
            }

            val matchedUrl = articles.firstNotNullOfOrNull { art ->
                val a = art.selectFirst("a[href]") ?: return@firstNotNullOfOrNull null
                val href = a.attr("href").trim()
                val t = a.attr("title").replace("Download ", "", true).trim().ifBlank { art.text().trim() }
                if (href.startsWith("http") && ((lc.imdbId.isNotBlank() && queryStr == lc.imdbId) || titleMatchesCandidate(t, lc.pageTitle))) {
                    href
                } else null
            }
            MovieFoxSettingsDialog.logSearch("bollyflix", lc.searchQueryTitle, if (matchedUrl != null) 1 else 0, System.currentTimeMillis() - sStart, dom)
            if (matchedUrl == null) continue
            activeBollyFlixBase = dom
            MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "bollyflix", dom)

            val detailHtml = safeGetText(
                matchedUrl,
                mapOf("Referer" to "$dom/"),
                timeoutSec = lc.reqTimeoutSec,
                retries = 1,
                sourceTag = "bollyflix",
                useCloudflareBypass = true
            ).orEmpty()
            if (detailHtml.isBlank()) continue

            val document = Jsoup.parse(detailHtml, matchedUrl)
            val resolvedTargets = linkedSetOf<String>()

            val stepTimeout = lc.reqTimeoutSec.coerceAtMost(9L)
            if (lc.isTv) {
                val allButtons = document.select("a.maxbutton-download-links, a.dl, a.btnn")
                val matchingButtons = allButtons.filter { btn ->
                    val heading = btn.parent()?.previousElementSibling()?.text().orEmpty()
                        .ifBlank { btn.previousElementSibling()?.text().orEmpty() }
                    val combined = "$heading ${btn.text()}"
                    if (combined.contains("Zip", true) || combined.contains("Batch", true)) return@filter false
                    val realSeason = Regex("""(?:Season\s*|S)0*(\d+)""", RegexOption.IGNORE_CASE)
                        .find(combined)?.groupValues?.get(1)?.toIntOrNull()
                    realSeason == null || realSeason == lc.season
                }.ifEmpty { allButtons }.take(3)

                val epTargets = supervisorScope {
                    matchingButtons.map { btn ->
                        async(Dispatchers.IO) {
                            withTimeoutOrNull(10_000L) {
                                var link = btn.attr("href").trim()
                                if (link.isBlank()) return@withTimeoutOrNull null
                                if (!link.contains("fastdlserver", true) && link.contains("?id=")) {
                                    val id = link.substringAfterLast("id=").substringBefore("&")
                                    val bypassed = bypassBollyFlixSidexfee(id, stepTimeout)
                                    if (bypassed.startsWith("http")) link = bypassed
                                }
                                if (!link.startsWith("http")) return@withTimeoutOrNull null

                                val seasonHtml = safeGetText(link, mapOf("Referer" to matchedUrl), timeoutSec = stepTimeout, retries = 1, sourceTag = "bollyflix").orEmpty()
                                if (seasonHtml.isBlank()) return@withTimeoutOrNull null
                                val seasonDoc = Jsoup.parse(seasonHtml, link)
                                val epTag = "Episode ${lc.episode.toString().padStart(2, '0')}"
                                val epLinks = seasonDoc.select("h3 > a, article h3 a, h4 > a, p > a")
                                    .filter { !it.text().contains("Zip", true) && it.attr("href").startsWith("http") }

                                val exactEp = epLinks.firstOrNull {
                                    it.text().contains(epTag, true) ||
                                        Regex("""(?i)\b(?:episode|ep)\s*0*${lc.episode}\b""").containsMatchIn(it.text())
                                }?.attr("href")
                                exactEp ?: epLinks.getOrNull((lc.episode - 1).coerceAtLeast(0))?.attr("href")
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                resolvedTargets.addAll(epTargets)
            } else {
                val links = document.select("a.dl, a.maxbutton-download-links, a.btnn").take(4)
                val dlTargets = supervisorScope {
                    links.map { el ->
                        async(Dispatchers.IO) {
                            withTimeoutOrNull(8_000L) {
                                var decodeUrl = el.attr("href").trim()
                                if (decodeUrl.isBlank()) return@withTimeoutOrNull null
                                if (!decodeUrl.contains("fastdlserver", true) && decodeUrl.contains("?id=")) {
                                    val id = decodeUrl.substringAfterLast("id=").substringBefore("&")
                                    val bypassed = bypassBollyFlixSidexfee(id, stepTimeout)
                                    if (bypassed.startsWith("http")) decodeUrl = bypassed
                                }
                                decodeUrl.takeIf { it.startsWith("http") }
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                resolvedTargets.addAll(dlTargets)
            }

            supervisorScope {
                resolvedTargets.take(4).map { target ->
                    async(Dispatchers.IO) {
                        withTimeoutOrNull(10_000L) {
                            resolveIntermediateHostPage("BollyFlix", "GDFlix", target, matchedUrl, lc, emitSub, emitLink)
                        }
                    }
                }.awaitAll()
            }
            break
        }
    }

    // =========================================================================
    // CINESTREAM SERVERS (High Timeout, Deduplicated)
    // =========================================================================
    private suspend fun fetchFromCsVideasy(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val tmdb = lc.candidateIds.firstOrNull()?.toIntOrNull() ?: return
        if (lc.searchQueryTitle.isBlank()) return
        val hdrs = mapOf("Accept" to "*/*", "User-Agent" to effectiveUa, "Origin" to "https://player.videasy.net", "Referer" to "https://player.videasy.net/")
        val seedJson = safeGetText("$csVideasyApi/seed?mediaId=$tmdb", hdrs, timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "videasy").orEmpty()
        val seed = runCatching { JSONObject(seedJson).optString("seed") }.getOrNull().orEmpty()
        if (seed.isBlank()) return

        val encTitle = safeEncode(safeEncode(lc.searchQueryTitle))
        val servers = listOf("myflixerzupcloud", "m4uhd", "hdmovie", "cdn", "superflix", "lamovie", "hindi")
        supervisorScope {
            servers.map { srv ->
                async(Dispatchers.IO) {
                    val apiUrl = if (!lc.isTv) {
                        "$csVideasyApi/$srv/sources-with-title?title=$encTitle&mediaType=movie&tmdbId=$tmdb&imdbId=${lc.imdbId}&enc=2&seed=$seed"
                    } else {
                        "$csVideasyApi/$srv/sources-with-title?title=$encTitle&mediaType=tv&tmdbId=$tmdb&episodeId=${lc.episode}&seasonId=${lc.season}&imdbId=${lc.imdbId}&enc=2&seed=$seed"
                    }
                    val encData = safeGetText(apiUrl, hdrs, timeoutSec = lc.reqTimeoutSec.coerceAtMost(8L), retries = 1, sourceTag = "videasy").orEmpty()
                    if (encData.isBlank()) return@async
                    val decRes = runCatching {
                        app.post("$csMultiDecryptApi/dec-videasy", json = mapOf("text" to encData, "id" to tmdb, "seed" to seed), timeout = lc.reqTimeoutSec.coerceAtMost(8L))
                    }.getOrNull() ?: return@async
                    if (!decRes.isSuccessful) return@async
                    val resultObj = runCatching { JSONObject(decRes.text).optJSONObject("result") }.getOrNull() ?: return@async
                    val sources = resultObj.optJSONArray("sources") ?: return@async
                    for (i in 0 until sources.length()) {
                        val obj = sources.optJSONObject(i) ?: continue
                        val qLabel = obj.optString("quality", "1080p")
                        val srcUrl = obj.optString("url", "")
                        if (srcUrl.startsWith("http")) {
                            val rawLang = listOf(
                                obj.optString("lang"),
                                obj.optString("language"),
                                obj.optString("languageName"),
                                obj.optString("label"),
                                obj.optString("title"),
                                if (srv.equals("hindi", true)) "Hindi" else ""
                            ).filter { it.isNotBlank() }.joinToString(" ")
                            val langCodes = rawLang.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage).distinct()
                            val langSuffix = audioLanguageText(langCodes).takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                            val srvName = srv.replaceFirstChar { it.uppercase() }
                            dispatchEmbedOrDirect("Videasy", "$srvName $qLabel$langSuffix", srcUrl, "https://player.videasy.net/", lc, emitSub, emitLink, getQualityFromName(qLabel), hdrs)
                        }
                    }
                    resultObj.optJSONArray("subtitles")?.let { subs ->
                        for (i in 0 until subs.length()) {
                            val s = subs.optJSONObject(i) ?: continue
                            val sUrl = s.optString("url", "")
                            if (sUrl.startsWith("http")) emitSub(newSubtitleFile("Videasy • ${s.optString("language", "Sub")}", sUrl))
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun fetchFromCsVidzee(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val tmdb = lc.candidateIds.firstOrNull()?.toIntOrNull() ?: return
        val secretBytes = Base64.decode("QTdrUDl4TTJRdjhMcjROejFIdDZZYzNCdzVKZjBEc1U=", Base64.DEFAULT)
        val secretKey = String(secretBytes, Charsets.UTF_8).padEnd(32, '\u0000').toByteArray(Charsets.UTF_8)

        supervisorScope {
            (0..9).map { sr ->
                async(Dispatchers.IO) {
                    val apiUrl = if (!lc.isTv) "$csVidzeeApi/api/server?id=$tmdb&sr=$sr" else "$csVidzeeApi/api/server?id=$tmdb&sr=$sr&ss=${lc.season}&ep=${lc.episode}"
                    val raw = safeGetText(apiUrl, mapOf("Referer" to "$csVidzeeApi/", "User-Agent" to effectiveUa), timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "vidzee").orEmpty()
                    if (raw.isBlank()) return@async
                    val json = runCatching { JSONObject(raw) }.getOrNull() ?: return@async
                    val urlNodes = mutableListOf<JSONObject>()
                    json.optJSONArray("url")?.let { arr ->
                        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { urlNodes.add(it) }
                    }
                    json.optJSONArray("sources")?.let { arr ->
                        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { urlNodes.add(it) }
                    }
                    val directStr = json.optString("url", "").trim()
                    if (directStr.startsWith("http")) {
                        dispatchEmbedOrDirect("VidZee", "Srv $sr", directStr, "$csVidzeeApi/", lc, emitSub, emitLink)
                    }
                    for (obj in urlNodes) {
                        val encLink = obj.optString("link").ifBlank { obj.optString("url") }.trim()
                        if (encLink.isBlank()) continue
                        val decUrl = if (encLink.startsWith("http")) {
                            encLink
                        } else {
                            runCatching {
                                val decoded = Base64.decode(encLink, Base64.DEFAULT)
                                val str = String(decoded, Charsets.UTF_8)
                                val parts = str.split(":", limit = 2)
                                val iv = Base64.decode(parts[0], Base64.DEFAULT)
                                val ct = Base64.decode(parts[1], Base64.DEFAULT)
                                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secretKey, "AES"), IvParameterSpec(iv))
                                String(cipher.doFinal(ct), Charsets.UTF_8)
                            }.getOrNull().orEmpty()
                        }
                        if (decUrl.startsWith("http")) {
                            val rawLang = listOf(
                                obj.optString("lang"),
                                obj.optString("language"),
                                obj.optString("languageName"),
                                obj.optString("label"),
                                obj.optString("dub"),
                                obj.optString("name")
                            ).filter { it.isNotBlank() }.joinToString(" ")
                            val langCodes = rawLang.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage).distinct()
                            val cleanLang = audioLanguageText(langCodes).ifBlank {
                                obj.optString("lang").ifBlank { obj.optString("language") }.trim()
                            }
                            val srvLabel = obj.optString("name", "Srv $sr").trim()
                            val label = if (cleanLang.isNotBlank() && !srvLabel.contains(cleanLang, true)) {
                                "$srvLabel • $cleanLang"
                            } else srvLabel
                            dispatchEmbedOrDirect("VidZee", label, decUrl, "$csVidzeeApi/", lc, emitSub, emitLink)
                        }
                    }
                    json.optJSONArray("tracks")?.let { subs ->
                        for (i in 0 until subs.length()) {
                            val s = subs.optJSONObject(i) ?: continue
                            val sUrl = s.optString("url", "")
                            if (sUrl.startsWith("http")) emitSub(newSubtitleFile("VidZee • ${s.optString("lang", "Sub")}", sUrl))
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun fetchFromCsHexa(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val tmdb = lc.candidateIds.firstOrNull()?.toIntOrNull() ?: return
        val challengeHeaders = mapOf("User-Agent" to effectiveUa, "Origin" to "https://hexa.su", "Referer" to "https://hexa.su/")
        val challengeBase = "https://cap.hexa.su/15d2cf0395"
        val token = try {
            suspend fun postJson(url: String, body: String): JSONObject {
                val response = app.post(url, requestBody = body.toRequestBody("application/json".toMediaTypeOrNull()),
                    headers = challengeHeaders, timeout = lc.reqTimeoutSec.coerceAtMost(10L))
                if (!response.isSuccessful) throw IllegalStateException("Hexa endpoint HTTP ${response.code}")
                return JSONObject(response.text)
            }
            val challenge = postJson("$challengeBase/challenge", "{}")
            val solved = postJson("$csMultiDecryptApi/enc-hexa", JSONObject().put("challenge_data", challenge).toString())
            val solution = solved.optJSONObject("result") ?: return
            postJson("$challengeBase/redeem", solution.toString()).optString("token")
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) {
            MovieFoxSettingsDialog.logParsing("Hexa", challengeBase, "TOKEN_PROTOCOL", e)
            return
        }
        if (token.isBlank()) return

        val keyBytes = ByteArray(32).also { random.nextBytes(it) }
        val keyHex = keyBytes.joinToString("") { "%02x".format(it) }
        val mediaPath = if (!lc.isTv) "movie/$tmdb" else "tv/$tmdb/season/${lc.season}/episode/${lc.episode}"
        val encUrl = "$csHexaApi/api/tmdb/$mediaPath/images"
        val encData = safeGetText(
            encUrl,
            mapOf(
                "User-Agent" to effectiveUa,
                "Accept" to "text/plain",
                "X-Api-Key" to keyHex,
                "X-Fingerprint-Lite" to "e9136c41504646444",
                "Referer" to "https://hexa.su/",
                "X-Cap-Token" to token
            ),
            timeoutSec = lc.reqTimeoutSec,
            retries = 1,
            sourceTag = "hexa"
        ).orEmpty()
        if (encData.isBlank()) return

        val decRes = runCatching {
            app.post("$csMultiDecryptApi/dec-hexa", json = mapOf("text" to encData, "key" to keyHex), headers = mapOf("Content-Type" to "application/json"), timeout = lc.reqTimeoutSec)
        }.getOrNull() ?: return
        if (!decRes.isSuccessful) return
        val sources = runCatching { JSONObject(decRes.text).optJSONObject("result")?.optJSONArray("sources") }.getOrNull() ?: return
        for (i in 0 until sources.length()) {
            val src = sources.optJSONObject(i) ?: continue
            val m3u8 = src.optString("url", "")
            if (m3u8.startsWith("http")) {
                dispatchEmbedOrDirect("Hexa", src.optString("server", "Server").replaceFirstChar { it.uppercase() }, m3u8, "https://hexa.su/", lc, emitSub, emitLink)
            }
        }
    }

    private suspend fun fetchFromCsVidfastAndVidcore(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val tmdb = lc.candidateIds.firstOrNull()?.toIntOrNull() ?: return
        val hdrs = mapOf("User-Agent" to effectiveUa, "Referer" to "$csVidfastApi/", "X-Requested-With" to "XMLHttpRequest")
        val pageUrl = if (!lc.isTv) "$csVidfastApi/movie/$tmdb/" else "$csVidfastApi/tv/$tmdb/${lc.season}/${lc.episode}/"
        val html = safeGetText(pageUrl, hdrs, timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "vidfast").orEmpty()
        val encToken = Regex("""\\"(?:en|token)\\":\\"(.*?)\\"""").find(html)?.groupValues?.get(1).orEmpty()
        if (encToken.isBlank()) return

        val decInfoRaw = safeGetText("$csMultiDecryptApi/enc-vidfast?text=${safeEncode(encToken)}", hdrs, timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "vidfast").orEmpty()
        val resObj = runCatching { JSONObject(decInfoRaw).optJSONObject("result") }.getOrNull() ?: return
        val serversUrl = resObj.optString("servers", "")
        val streamBase = resObj.optString("stream", "")
        val csrf = resObj.optString("token", "")
        if (serversUrl.isBlank() || streamBase.isBlank()) return

        val postHdrs = hdrs + mapOf("X-CSRF-Token" to csrf)
        val srvEnc = runCatching { app.post(serversUrl, headers = postHdrs, timeout = lc.reqTimeoutSec).text }.getOrNull().orEmpty()
        val srvDec = runCatching { app.post("$csMultiDecryptApi/dec-vidfast", json = mapOf("text" to srvEnc), timeout = lc.reqTimeoutSec).text }.getOrNull().orEmpty()
        val srvArr = runCatching { JSONObject(srvDec).optJSONArray("result") }.getOrNull() ?: return

        for (i in 0 until srvArr.length().coerceAtMost(4)) {
            val sObj = srvArr.optJSONObject(i) ?: continue
            val hash = sObj.optString("data", "")
            val sName = sObj.optString("name", "Server")
            if (hash.isBlank()) continue
            val stEnc = runCatching { app.post("$streamBase/$hash", headers = postHdrs, timeout = lc.reqTimeoutSec).text }.getOrNull().orEmpty()
            if (stEnc.isBlank()) continue
            val stDec = runCatching { app.post("$csMultiDecryptApi/dec-vidfast", json = mapOf("text" to stEnc), timeout = lc.reqTimeoutSec).text }.getOrNull().orEmpty()
            val stRes = runCatching { JSONObject(stDec).optJSONObject("result") }.getOrNull() ?: continue
            val fUrl = stRes.optString("url", "")
            if (fUrl.startsWith("http")) {
                dispatchEmbedOrDirect("Vidfast", "$sName ${stRes.optString("description", "")}".trim(), fUrl, "$csVidfastApi/", lc, emitSub, emitLink, if (stRes.optBoolean("4kAvailable", false)) Qualities.P2160.value else Qualities.P1080.value)
            }
            stRes.optJSONArray("tracks")?.let { tracks ->
                for (t in 0 until tracks.length()) {
                    val tr = tracks.optJSONObject(t) ?: continue
                    val file = tr.optString("file", "")
                    if (file.startsWith("http")) emitSub(newSubtitleFile("Vidfast • ${tr.optString("label", "Sub")}", file))
                }
            }
        }
    }

    private suspend fun fetchFromCsCinejoy(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        if (lc.searchQueryTitle.isBlank()) return
        val tmdb = lc.candidateIds.firstOrNull()?.toIntOrNull() ?: return
        val hdrs = mapOf("Accept" to "*/*", "Origin" to csCinejoyBaseApi, "Referer" to "$csCinejoyBaseApi/", "User-Agent" to effectiveUa)
        val srvRaw = safeGetText("$csCinejoyApi/servers", hdrs, timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "cinejoy").orEmpty()
        val srvArr = runCatching { JSONObject(srvRaw).optJSONArray("servers") }.getOrNull() ?: return
        val type = if (lc.isTv) "series" else "movie"

        for (i in 0 until srvArr.length().coerceAtMost(4)) {
            val srv = srvArr.optJSONObject(i)?.optString("name", "").orEmpty()
            if (srv.isBlank()) continue
            val targetUrl = buildString {
                append("$csCinejoyApi/?title=${safeEncode(lc.searchQueryTitle)}&type=$type&imdb=${lc.imdbId}&tmdb=$tmdb&server=$srv")
                if (lc.isTv) append("&season=${lc.season}&episode=${lc.episode}")
            }
            val encRaw = safeGetText("$csMultiDecryptApi/enc-cinejoy?url=${safeEncode(targetUrl)}", timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "cinejoy").orEmpty()
            val encResult = runCatching { JSONObject(encRaw).optJSONObject("result") }.getOrNull() ?: continue
            val dataB64 = encResult.optString("data", "")
            val stateObj = encResult.optJSONObject("state") ?: continue
            if (dataB64.isBlank()) continue

            val pad = when (dataB64.length % 4) { 2 -> "=="; 3 -> "="; else -> "" }
            val bytes = runCatching { Base64.decode(dataB64 + pad, Base64.URL_SAFE or Base64.NO_WRAP) }.getOrNull() ?: continue
            val postRes = runCatching {
                app.post("$csCinejoyApi/g", requestBody = bytes.toRequestBody("application/octet-stream".toMediaTypeOrNull()), headers = hdrs, timeout = lc.reqTimeoutSec)
            }.getOrNull() ?: continue
            val respBytes = runCatching { postRes.okhttpResponse.body.bytes() }.getOrNull() ?: continue
            val b64Out = Base64.encodeToString(respBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

            val decRaw = runCatching {
                app.post("$csMultiDecryptApi/dec-cinejoy", json = mapOf("text" to b64Out, "state" to JSONObject(stateObj.toString())), timeout = lc.reqTimeoutSec).text
            }.getOrNull().orEmpty()
            val streams = runCatching {
                JSONObject(decRaw).optJSONObject("result")?.optJSONObject("data")?.optJSONArray("stream")
            }.getOrNull() ?: continue

            for (sIdx in 0 until streams.length()) {
                val st = streams.optJSONObject(sIdx) ?: continue
                val pl = st.optString("playlist", "")
                if (pl.startsWith("http")) {
                    dispatchEmbedOrDirect("Cinejoy", srv.replaceFirstChar { it.uppercase() }, pl, "$csCinejoyBaseApi/", lc, emitSub, emitLink)
                }
                st.optJSONObject("qualities")?.let { qMap ->
                    qMap.keys().forEach { qKey ->
                        val qUrl = qMap.optJSONObject(qKey)?.optString("url", "").orEmpty()
                        if (qUrl.startsWith("http")) {
                            dispatchEmbedOrDirect("Cinejoy", "${srv.replaceFirstChar { it.uppercase() }} ($qKey)", qUrl, "$csCinejoyBaseApi/", lc, emitSub, emitLink, getQualityFromName(qKey))
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // SHARED AONEROOM / MOVIEBOX / CASTLE MULTI-AUDIO STREAM RESOLVER
    // =========================================================================
    private data class AudioTrackBundle(
        val files: List<Any> = emptyList(),
        val labels: List<String> = emptyList()
    )

    /**
     * CloudStream's AudioFile carries the URL and request headers, while the
     * visible language name comes from the media link/manifest.  Keep a short
     * canonical tag list on the source label as well, so providers that return
     * external audio URLs still show `HI / EN / TA / TE` in the source picker.
     */
    private fun normalizeAudioLanguage(raw: String): String? {
        val value = raw.trim().lowercase(Locale.US)
        if (value.isBlank()) return null
        return when {
            value.matches(Regex(".*(hindi|^hi(?:[-_].*)?$|\\bhi\\b).*")) -> "HI"
            value.matches(Regex(".*(english|^en(?:[-_].*)?$|\\ben\\b).*")) -> "EN"
            value.matches(Regex(".*(tamil|^ta(?:[-_].*)?$|\\bta\\b).*")) -> "TA"
            value.matches(Regex(".*(telugu|^te(?:[-_].*)?$|\\bte\\b).*")) -> "TE"
            value.matches(Regex(".*(malayalam|^ml(?:[-_].*)?$|\\bml\\b).*")) -> "ML"
            value.matches(Regex(".*(kannada|^kn(?:[-_].*)?$|\\bkn\\b).*")) -> "KN"
            value.matches(Regex(".*(bengali|bangla|^bn(?:[-_].*)?$|\\bbn\\b).*")) -> "BN"
            value.matches(Regex(".*(marathi|^mr(?:[-_].*)?$|\\bmr\\b).*")) -> "MR"
            value.matches(Regex(".*(punjabi|^pa(?:[-_].*)?$|\\bpa\\b).*")) -> "PA"
            value.matches(Regex(".*(gujarati|^gu(?:[-_].*)?$|\\bgu\\b).*")) -> "GU"
            value.matches(Regex(".*(tagalog|filipino|^tl(?:[-_].*)?$|\\btl\\b).*")) -> "TL"
            value.matches(Regex(".*(indonesian|bahasa|^id(?:[-_].*)?$|\\bid\\b).*")) -> "ID"
            value.matches(Regex(".*(thai|^th(?:[-_].*)?$|\\bth\\b).*")) -> "TH"
            value.matches(Regex(".*(vietnamese|^vi(?:[-_].*)?$|\\bvi\\b).*")) -> "VI"
            value.matches(Regex(".*(japanese|^ja(?:[-_].*)?$|\\bja\\b).*")) -> "JA"
            value.matches(Regex(".*(korean|^ko(?:[-_].*)?$|\\bko\\b).*")) -> "KO"
            value.matches(Regex(".*(chinese|mandarin|^zh(?:[-_].*)?$|\\bzh\\b).*")) -> "ZH"
            value.matches(Regex(".*(spanish|^es(?:[-_].*)?$|\\bes\\b).*")) -> "ES"
            value.matches(Regex(".*(french|^fr(?:[-_].*)?$|\\bfr\\b).*")) -> "FR"
            value.matches(Regex(".*(german|^de(?:[-_].*)?$|\\bde\\b).*")) -> "DE"
            value.matches(Regex(".*(arabic|^ar(?:[-_].*)?$|\\bar\\b).*")) -> "AR"
            value.matches(Regex(".*(russian|^ru(?:[-_].*)?$|\\bru\\b).*")) -> "RU"
            value.matches(Regex(".*(turkish|^tr(?:[-_].*)?$|\\btr\\b).*")) -> "TR"
            value.matches(Regex(".*(portuguese|^pt(?:[-_].*)?$|\\bpt\\b).*")) -> "PT"
            value.matches(Regex(".*(italian|^it(?:[-_].*)?$|\\bit\\b).*")) -> "IT"
            value.matches(Regex(".*(polish|^pl(?:[-_].*)?$|\\bpl\\b).*")) -> "PL"
            else -> null
        }
    }

    private fun audioLanguageCodes(raw: String): List<String> {
        val aliases = mapOf(
            "hin" to "HI", "eng" to "EN", "tam" to "TA", "tel" to "TE",
            "mal" to "ML", "kan" to "KN", "ben" to "BN", "mar" to "MR",
            "pan" to "PA", "guj" to "GU", "kor" to "KO", "jpn" to "JA",
            "chi" to "ZH", "zho" to "ZH", "spa" to "ES", "fra" to "FR",
            "fre" to "FR", "deu" to "DE", "ger" to "DE", "ara" to "AR",
            "rus" to "RU", "tur" to "TR", "por" to "PT", "ita" to "IT",
            "pol" to "PL", "tgl" to "TL", "tha" to "TH", "vie" to "VI", "ind" to "ID"
        )
        return raw.lowercase(Locale.US).split(Regex("[^a-z]+"))
            .mapNotNull { token -> aliases[token] ?: normalizeAudioLanguage(token) }.distinct()
    }

    private fun audioLanguageText(labels: List<String>): String = labels
        .flatMap(::audioLanguageCodes)
        .distinct()
        .mapNotNull(::audioLanguageDisplayName)
        .joinToString(" / ")

    /** Keep raw stream tokens out of the source picker; show names only when the source identifies them. */
    private fun audioLanguageDisplayName(code: String): String? = when (code) {
        "HI" -> "Hindi"
        "EN" -> "English"
        "TA" -> "Tamil"
        "TE" -> "Telugu"
        "ML" -> "Malayalam"
        "KN" -> "Kannada"
        "BN" -> "Bengali"
        "MR" -> "Marathi"
        "PA" -> "Punjabi"
        "GU" -> "Gujarati"
        "TL" -> "Filipino"
        "ID" -> "Indonesian"
        "TH" -> "Thai"
        "VI" -> "Vietnamese"
        "JA" -> "Japanese"
        "KO" -> "Korean"
        "ZH" -> "Chinese"
        "ES" -> "Spanish"
        "FR" -> "French"
        "DE" -> "German"
        "AR" -> "Arabic"
        "RU" -> "Russian"
        "TR" -> "Turkish"
        "PT" -> "Portuguese"
        "IT" -> "Italian"
        "PL" -> "Polish"
        else -> null
    }

    /**
     * Castle/MovieBox sometimes returns alternate dubs as separate audio URLs
     * instead of putting them in the HLS/DASH manifest. Keep those URLs as
     * Cloudstream audio tracks so the player can expose Hindi/English/Tamil/
     * Telugu (and any future language returned by the API).
     */
    private suspend fun aoneroomAudioTracks(referer: String, vararg objects: JSONObject): AudioTrackBundle {
        val urls = linkedMapOf<String, String>()
        val trackHeaders = linkedMapOf<String, Map<String, String>>()
        val labels = linkedSetOf<String>()
        val arrayKeys = listOf(
            "audioTracks", "audio_tracks", "audioStreams", "audio_streams",
            "audios", "audio", "tracks", "alternateAudio", "alternate_audio",
            "audioLanguages", "audio_languages", "languageTracks", "language_tracks",
            "dubbedAudio", "dubbed_audio", "languages", "dubs", "dubbing",
            "multiAudio", "multi_audio", "audioOptions", "audio_options"
        )
        val urlKeys = listOf("url", "audioUrl", "audio_url", "playUrl", "play_url", "src", "file", "streamUrl", "stream_url")
        val labelKeys = listOf(
            "label", "language", "languageName", "audioLanguage", "audio_language",
            "lanName", "lan", "dubLanguage", "dub_language", "audioLang", "audio_lang",
            "lang", "name", "code", "locale", "displayName", "abbreviate"
        )

        fun add(url: String?, label: String?) {
            val clean = url?.trim().orEmpty()
            if (!clean.startsWith("http", true) || isJunkCandidateUrl(clean)) return
            val cleanLabel = label?.trim().orEmpty()
            normalizeAudioLanguage(cleanLabel)?.let { labels.add(it) }
            urls.putIfAbsent(clean, cleanLabel)
        }

        fun readValue(value: Any?, labelHint: String = "") {
            when (value) {
                is JSONArray -> for (i in 0 until value.length()) readValue(value.opt(i), labelHint)
                is JSONObject -> {
                    val kind = value.optString("type").ifBlank { value.optString("trackType") }.lowercase(Locale.US)
                    if (kind in setOf("video", "subtitle", "subtitles", "text", "caption")) return
                    val label = labelKeys.asSequence().map { value.optString(it) }.firstOrNull { it.isNotBlank() } ?: labelHint
                    normalizeAudioLanguage(label)?.let { labels.add(it) }
                    val url = urlKeys.asSequence().map { value.optString(it) }.firstOrNull { it.startsWith("http", true) }
                    if (url != null) {
                        add(url, label)
                        trackHeaders[url.trim()] = apiHeaders(value.optJSONObject("headers"))
                    }
                    // APIs differ: some wrap the actual audio URL one or two
                    // levels below the language object. Walk nested audio
                    // arrays/objects instead of silently dropping those tracks.
                    for (key in arrayKeys) {
                        val nested = value.opt(key)
                        if (nested != null && nested != JSONObject.NULL) readValue(nested, label)
                    }
                }
                is String -> {
                    if (value.startsWith("http", true)) add(value, labelHint)
                    else normalizeAudioLanguage(value)?.let { labels.add(it) }
                }
            }
        }

        for (obj in objects) {
            for (key in labelKeys) normalizeAudioLanguage(obj.optString(key)).let { if (it != null) labels.add(it) }
            for (key in arrayKeys) {
                val value = obj.opt(key)
                if (value != null && value != JSONObject.NULL) readValue(value)
            }
            for (key in urlKeys) {
                val value = obj.optString(key)
                // Only top-level audio-named fields are alternate tracks.
                // A generic `streamUrl` is normally the video URL and must not
                // be attached as an audio track.
                if (key.startsWith("audio", true)) add(value, "")
            }
        }

        val files = urls.map { (url, label) ->
            com.lagradost.cloudstream3.newAudioFile(url) {
                this.headers = buildMap {
                    put("User-Agent", effectiveUa)
                    put("Referer", "${referer.trimEnd('/')}/")
                    // Some player builds use this diagnostic header when the
                    // API does not provide an in-band HLS/DASH language tag.
                    if (label.isNotBlank()) put("X-Audio-Language", label)
                    putAll(trackHeaders[url].orEmpty())
                }
            }
        }
        return AudioTrackBundle(files = files, labels = labels.toList())
    }

    private val hlsAudioLangCache = ConcurrentHashMap<String, List<String>>()

    private suspend fun detectHlsAudioLanguages(m3u8Url: String, headers: Map<String, String>): List<String> {
        if (ctxOrNull()?.let { !MovieFoxSettingsDialog.isAutoHlsAudio(it) } == true) return emptyList()
        if (!m3u8Url.contains(".m3u8", true)) return emptyList()
        hlsAudioLangCache[m3u8Url]?.let { return it }
        val resolved = withTimeoutOrNull(2_200L) {
            runCatching {
                val res = app.get(m3u8Url, headers = headers, timeout = 3L)
                if (res.code !in 200..299) return@runCatching emptyList()
                val text = res.text.take(24_000)
                if (!text.contains("TYPE=AUDIO", true)) return@runCatching emptyList()
                val found = linkedSetOf<String>()
                for (line in text.lineSequence()) {
                    if (!line.startsWith("#EXT-X-MEDIA", true) || !line.contains("TYPE=AUDIO", true)) continue
                    val nameAttr = Regex("NAME=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1).orEmpty()
                    val langAttr = Regex("LANGUAGE=\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1).orEmpty()
                    normalizeAudioLanguage(nameAttr)?.let { found.add(it) }
                    normalizeAudioLanguage(langAttr)?.let { found.add(it) }
                }
                found.toList()
            }.getOrDefault(emptyList())
        }.orEmpty()
        hlsAudioLangCache[m3u8Url] = resolved
        return resolved
    }

    private suspend fun fetchFromAoneroomApp(
        appName: String,
        sourceKey: String,
        sourceDisplay: String,
        refererOrigin: String,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        if (lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        val host = "h5-api.aoneroom.com"
        val base = "https://$host"
        val pkgRes = runCatching {
            app.get("$base/wefeed-h5api-bff/app/get-latest-app-pkgs?app_name=$appName", timeout = lc.reqTimeoutSec.coerceAtMost(10L))
        }.getOrNull()
        var token = runCatching { JSONObject(pkgRes?.headers?.get("x-user").orEmpty()).optString("token", "") }.getOrNull().orEmpty()
        if (token.isBlank() && appName != "moviebox") {
            val fbRes = runCatching {
                app.get("$base/wefeed-h5api-bff/app/get-latest-app-pkgs?app_name=moviebox", timeout = lc.reqTimeoutSec.coerceAtMost(10L))
            }.getOrNull()
            token = runCatching { JSONObject(fbRes?.headers?.get("x-user").orEmpty()).optString("token", "") }.getOrNull().orEmpty()
        }
        if (token.isBlank()) return

        val hdrs = mapOf(
            "X-Client-Info" to "{\"timezone\":\"Asia/Kolkata\"}",
            "Accept-Language" to "en-IN,hi;q=0.9,en;q=0.8",
            "Accept" to "application/json",
            "Referer" to "$refererOrigin/",
            "Host" to host,
            "Authorization" to "Bearer $token",
            "User-Agent" to effectiveUa,
            "x-vip-restrict" to "0",
            "x-no-high-risk-restrict" to "0"
        )
        val wantType = if (lc.isTv) 2 else 1
        val searchRaw = runCatching {
            app.post(
                "$base/wefeed-h5api-bff/subject/search",
                headers = hdrs,
                json = mapOf("keyword" to lc.searchQueryTitle, "page" to 1, "perPage" to 15, "subjectType" to wantType),
                timeout = lc.reqTimeoutSec.coerceAtMost(12L)
            ).text
        }.getOrNull().orEmpty()
        val rootSearch = runCatching { JSONObject(searchRaw) }.getOrNull() ?: return
        val dataSearch = rootSearch.optJSONObject("data")?.optJSONObject("data") ?: rootSearch.optJSONObject("data") ?: return
        val items = dataSearch.optJSONArray("items") ?: return
        MovieFoxSettingsDialog.logSearch(sourceKey, lc.searchQueryTitle, items.length(), System.currentTimeMillis() - sStart)

        // Collect all matching items across default search + Hindi/regional dubbed search
        val rawItems = mutableListOf<JSONObject>()
        for (i in 0 until items.length().coerceAtMost(20)) {
            items.optJSONObject(i)?.let { rawItems.add(it) }
        }
        val extraDubQuery = when (lc.langFilter) {
            "TA" -> "${lc.searchQueryTitle} Tamil"
            "TE" -> "${lc.searchQueryTitle} Telugu"
            "ML" -> "${lc.searchQueryTitle} Malayalam"
            "KN" -> "${lc.searchQueryTitle} Kannada"
            else -> "${lc.searchQueryTitle} Hindi"
        }
        if (extraDubQuery.isNotBlank() && !lc.searchQueryTitle.contains("hindi", true)) {
            val dubRaw = runCatching {
                app.post(
                    "$base/wefeed-h5api-bff/subject/search",
                    headers = hdrs,
                    json = mapOf("keyword" to extraDubQuery, "page" to 1, "perPage" to 10, "subjectType" to wantType),
                    timeout = lc.reqTimeoutSec.coerceAtMost(8L)
                ).text
            }.getOrNull().orEmpty()
            val dubItems = runCatching {
                val r = JSONObject(dubRaw)
                (r.optJSONObject("data")?.optJSONObject("data") ?: r.optJSONObject("data"))?.optJSONArray("items")
            }.getOrNull()
            if (dubItems != null) {
                for (i in 0 until dubItems.length().coerceAtMost(10)) {
                    dubItems.optJSONObject(i)?.let { rawItems.add(it) }
                }
            }
        }

        val candidates = mutableListOf<Pair<Int, JSONObject>>()
        val seenSids = HashSet<String>()
        for (item in rawItems) {
            val sid = item.optString("subjectId", "").ifBlank { item.optString("id", "") }.trim()
            if (sid.isBlank() || !seenSids.add(sid)) continue
            val t = item.optString("title", "").ifBlank { item.optString("name", "") }
            if (!titleMatchesCandidate(t, lc.pageTitle)) continue
            val sType = item.optInt("subjectType", wantType)
            val exactBonus = if (normalizeTitleKey(t) == normalizeTitleKey(lc.pageTitle)) 4 else 0
            val typeBonus = if (sType == wantType) 2 else 0
            val dubBonus = if (Regex("""(?i)\b(hindi|english|tamil|telugu|dual|multi)\b""").containsMatchIn("$t ${item.optString("lanName")}")) 3 else 0
            candidates.add((exactBonus + typeBonus + dubBonus) to item)
        }
        val ranked = candidates.sortedByDescending { it.first }.map { it.second }.take(4)
        if (ranked.isEmpty()) return

        val se = if (lc.isTv) lc.season else 0
        val ep = if (lc.isTv) lc.episode else 0
        val detailType = if (lc.isTv) "/tv/detail" else "/movie/detail"

        supervisorScope {
            ranked.map { item ->
                async(Dispatchers.IO) {
                    val sid = item.optString("subjectId", "").ifBlank { item.optString("id", "") }.trim()
                    if (sid.isBlank()) return@async

                    var detailPath = item.optString("detailPath", "").trim()
                    if (detailPath.isBlank()) {
                        val detailRaw = safeGetText(
                            "https://h5.aoneroom.com/wefeed-h5-bff/web/post/list/subject?id=$sid",
                            hdrs, timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = sourceKey
                        ).orEmpty()
                        detailPath = runCatching {
                            JSONObject(detailRaw).optJSONObject("data")?.optJSONArray("items")?.optJSONObject(0)
                                ?.optJSONObject("subject")?.optString("detailPath", "")
                        }.getOrNull().orEmpty()
                    }
                    if (detailPath.isBlank()) detailPath = slugify(lc.searchQueryTitle).orEmpty()

                    val preferH264 = ctxOrNull()?.let { MovieFoxSettingsDialog.isPreferH264(it) } ?: true
                    val codecQuery = if (preferH264) {
                        "&supportCodecs%5Bhevc%5D=0&supportCodecs%5Bh264%5D=1"
                    } else {
                        "&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
                    }
                    val params = "subjectId=$sid&se=$se&ep=$ep&detailPath=$detailPath" +
                        "&streamSignType=1$codecQuery"
                    val reqHdrs = hdrs + mapOf(
                        "Referer" to "$refererOrigin/spa/videoPlayPage/movies/$detailPath?id=$sid&type=$detailType&lang=en",
                        "Origin" to refererOrigin,
                        "Cookie" to sflixCookies
                    )

                    val itemTitleAndLang = "${item.optString("title")} ${item.optString("lanName")} ${item.optString("language")} ${item.optString("dubLanguage")}"
                    val itemLangCodes = itemTitleAndLang.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage).distinct()

                    var gotStream = false
                    val playRaw = safeGetText("$base/wefeed-h5api-bff/subject/play?$params", reqHdrs, timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = sourceKey).orEmpty()
                    val playRoot = runCatching { JSONObject(playRaw) }.getOrNull()
                    val playData = playRoot?.optJSONObject("data")?.optJSONObject("data") ?: playRoot?.optJSONObject("data")
                    val sharedAudioTracks = aoneroomAudioTracks(refererOrigin, playData ?: JSONObject(), item)
                    suspend fun handleArr(arr: JSONArray?, kindLabel: String) {
                        if (arr == null) return
                        for (idx in 0 until arr.length()) {
                            val sObj = arr.optJSONObject(idx) ?: continue
                            if (sObj.optBoolean("vipLocked", false)) continue
                            val u = sObj.optString("url", "").trim()
                            if (!u.startsWith("http")) continue
                            gotStream = true
                            val q = sObj.optString("resolutions", "")
                                .split(",").mapNotNull { it.trim().toIntOrNull() }.maxOrNull()
                                ?: sObj.optInt("resolution", 720).takeIf { it > 0 } ?: 720
                            val codec = sObj.safeStr("codecName").ifBlank {
                                sObj.safeStr("codec").ifBlank { sObj.safeStr("videoCodec") }
                            }.trim()
                            val codecTag = codec.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                            val signCookie = sObj.safeStr("signCookie")
                            val signKey = sObj.safeStr("signHeaderKey", "X-MB-Token")
                            val extraH = mutableMapOf("Origin" to refererOrigin, "Referer" to "$refererOrigin/")
                            if (signCookie.isNotBlank()) {
                                extraH[signKey] = signCookie
                                extraH["Cookie"] = signCookie
                            }
                            val audioTracks = aoneroomAudioTracks(refererOrigin, sObj, playData ?: JSONObject(), item)
                            val bundle = if (audioTracks.files.isNotEmpty()) audioTracks else sharedAudioTracks
                            val hlsLangs = if (bundle.labels.isEmpty() && itemLangCodes.isEmpty()) {
                                detectHlsAudioLanguages(u, extraH + mapOf("User-Agent" to effectiveUa))
                            } else emptyList()
                            val mergedLangs = (bundle.labels + itemLangCodes + hlsLangs).distinct()
                            val audioLabel = audioLanguageText(mergedLangs).takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                            dispatchEmbedOrDirect(
                                sourceDisplay, "$kindLabel ${q}p$codecTag$audioLabel", u, "$refererOrigin/", lc,
                                emitSub, emitLink, q, extraH,
                                audioTracks = bundle.files
                            )
                        }
                    }

                    handleArr(playData?.optJSONArray("hls"), "HLS")
                    handleArr(playData?.optJSONArray("dash"), "DASH")
                    handleArr(playData?.optJSONArray("streams"), "MP4")

                    if (!gotStream) {
                        val dlRaw = safeGetText("$base/wefeed-h5api-bff/subject/download?$params", reqHdrs, timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = sourceKey).orEmpty()
                        val dlRoot = runCatching { JSONObject(dlRaw) }.getOrNull()
                        val dlData = dlRoot?.optJSONObject("data")?.optJSONObject("data") ?: dlRoot?.optJSONObject("data")
                        handleArr(dlData?.optJSONArray("downloads"), "DL")
                    }
                }
            }.awaitAll()
        }
    }

    // Gemini source integrations. MovieFox remains the single catalog/provider.
    private fun jsonObjects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it) }

    private fun movieFoxLooksLikeHevcOrMatroska(signal: String): Boolean {
        val low = signal.lowercase(Locale.US)
        // Some Android MediaCodec builds fail during init even for AVC inside an
        // MKV container (the reported 4001 error). Defer MKV links together with
        // explicit HEVC/H.265 markers so an AVC/MP4 candidate can win first.
        // If no safer candidate exists, the bounded fallback below still keeps
        // the link available for MX/VLC or devices with a working MKV decoder.
        return Regex("(?i)(?:\\bhevc\\b|\\bh\\.?265\\b|\\bh265\\b|\\bx265\\b|\\bhvc1\\b|\\bvideo/x-matroska\\b|\\.mkv(?:[?#]|$))").containsMatchIn(low)
    }

    /** Adds a safe default UA without dropping referer, extractorData, or paired audio tracks. */
    private fun movieFoxPreparePlaybackLink(link: ExtractorLink, displayName: String): ExtractorLink {
        val headers = link.headers.toMutableMap()
        if (headers.keys.none { it.equals("User-Agent", true) }) headers["User-Agent"] = effectiveUa
        if (displayName == link.name && headers == link.headers) return link
        return ExtractorLink(
            source = link.source,
            name = displayName,
            url = link.url,
            referer = link.referer,
            quality = link.quality,
            headers = headers,
            extractorData = link.extractorData,
            type = link.type
        ).also { prepared ->
            prepared.audioTracks = link.audioTracks
        }
    }

    private fun apiHeaders(obj: JSONObject?): Map<String, String> = obj?.let {
        it.keys().asSequence().filter { key -> !it.isNull(key) }.associateWith { key -> it.optString(key) }
    }.orEmpty()

    private suspend fun emitApiVideo(source: String, label: String, url: String, format: String, quality: String,
        headers: Map<String, String>, lc: LinkContext, emitLink: (ExtractorLink) -> Unit,
        audioTracks: List<Any> = emptyList()) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        if (url.contains("/preview/", true) || url.contains("b164fbfb4347792950bdfbfb563d39d9")) return
        if (ctxOrNull()?.let { MovieFoxSettingsDialog.isPreferH264(it) } == true &&
            movieFoxLooksLikeHevcOrMatroska("$source $label $format $quality $url")) {
            MovieFoxSettingsDialog.logInfo(source, url, "CODEC_FILTER: HEVC/H.265 link skipped; AVC/H.264 preferred")
            return
        }
        if (!lc.seenUrls.add(url)) return
        val type = when {
            format.contains("dash", true) || format.contains("mpd", true) || url.contains(".mpd", true) -> ExtractorLinkType.DASH
            format.contains("hls", true) || format.contains("m3u8", true) || url.contains(".m3u8", true) -> ExtractorLinkType.M3U8
            else -> ExtractorLinkType.VIDEO
        }
        val resolution = Regex("(?:2160|1440|1080|720|480|360|240)").findAll(quality).mapNotNull { it.value.toIntOrNull() }.maxOrNull()
            ?: if (quality.contains("4k", true)) 2160 else Qualities.Unknown.value
        emitLink(newExtractorLink(source, "$source ${label.trim()}".trim(), url, type = type) {
            this.quality = resolution
            this.headers = headers
            this.referer = headers.entries.firstOrNull { it.key.equals("referer", true) }?.value.orEmpty()
            @Suppress("UNCHECKED_CAST")
            if (audioTracks.isNotEmpty()) this.audioTracks = audioTracks as List<Nothing>
        })
    }

    // Additional sources from the supplied master-list protocols.
    private suspend fun masterDocument(url: String, lc: LinkContext, ref: String = ""): Document? {
        val html = safeGetText(url, mapOf("Referer" to ref), timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
            retries = 1, sourceTag = "Master", useCloudflareBypass = true).orEmpty()
        return html.takeIf { it.isNotBlank() }?.let { Jsoup.parse(it, url) }
    }
    private val masterUrlsMutex = kotlinx.coroutines.sync.Mutex()
    private var masterUrls = JSONObject()
    private var masterUrlsCheckedAt = 0L
    private suspend fun masterBase(key: String): String {
        val fallback = MovieFoxSettingsDialog.BASE_SERVERS.firstOrNull { it.key == key }?.probeUrl.orEmpty()
        return MovieFoxSettingsDialog.getEffectiveDomainByKey(ctxOrNull(), key, fallback).trimEnd('/')
    }
    private fun masterEpisodeMatches(text: String, lc: LinkContext, requireEpisode: Boolean = true): Boolean {
        if (!lc.isTv) return true
        val season = Regex("""(?i)\b(?:season\s*|s)0*(\d+)\b|\bs0*(\d+)e\d+""").find(text)
            ?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()
        val episode = Regex("""(?i)(?:\bs\d+e|\bepisode\s*[-:#]?\s*|\bep\s*[-:#]?\s*|\be)0*(\d+)\b""")
            .find(text)?.groupValues?.get(1)?.toIntOrNull()
        return (season == null || season == lc.season) && (episode == lc.episode || (!requireEpisode && episode == null))
    }
    private suspend fun fetchFromMasterSite(key: String, lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val source = mapOf("hindmoviez" to "HindMoviez", "skymovies" to "SkyMovies", "mlsbd" to "Mlsbd",
            "zinkmovies" to "ZinkMovies", "zeefliz4k" to "ZeeFliz4k")[key] ?: return
        val base = masterBase(key)
        if (!MovieFoxMaster.http(base)) return
        val query = safeEncode(lc.searchQueryTitle)
        val searchUrl = if (key == "skymovies") "$base/search.php?search=$query&cat=All" else "$base/?s=$query"
        val search = masterDocument(searchUrl, lc, "$base/") ?: return
        val cards = search.select("h2.entry-title a, h3.entry-title a, div.L a, div.result-item div.title a, article h2 a, article h3 a, .post-title a")
        val hits = cards.filter { titleMatchesCandidate(it.text(), lc.pageTitle) && masterEpisodeMatches(it.text(), lc, false) }
            .mapNotNull { MovieFoxMaster.absolute(searchUrl, it.attr("href")) }.distinct().take(3)
        for (post in hits) {
            val doc = masterDocument(post, lc, searchUrl) ?: continue
            when (key) {
                "hindmoviez" -> {
                    for (button in doc.select("a.maxbutton[href]").take(12)) {
                        val context = button.parent()?.parent()?.previousElementSibling()?.text().orEmpty() + " " + button.text()
                        if (!masterEpisodeMatches(context, lc, false)) continue
                        if (lc.isTv && !Regex("""(?i)\b(?:season\s*|s)0*${lc.season}\b""").containsMatchIn(context)) continue
                        val bridgeUrl = MovieFoxMaster.absolute(post, button.attr("href")) ?: continue
                        val bridge = masterDocument(bridgeUrl, lc, post) ?: continue
                        val links = if (lc.isTv) bridge.select("h3 > a[href]").filter { masterEpisodeMatches(it.text(), lc) }
                            else bridge.select("a.get-link-btn[href]")
                        for (item in links.take(6)) {
                            val raw = MovieFoxMaster.absolute(bridgeUrl, item.attr("href")) ?: continue
                            val id = MovieFoxMaster.query(raw, "id") ?: continue
                            val origin = URI(raw).let { "${it.scheme}://${it.host}" }
                            val signed = MovieFoxMaster.hindmoviezsignHShare(id, origin)
                            val page = masterDocument(signed, lc, bridgeUrl) ?: continue
                            val filename = page.select("div.container p:contains(Name:)").text()
                            val download = page.selectFirst("a.btn-info[href]")?.attr("href")?.let { MovieFoxMaster.absolute(signed, it) } ?: continue
                            val finalDoc = masterDocument(download, lc, signed) ?: continue
                            for (a in finalDoc.select("a.button[href]")) {
                                val target = MovieFoxMaster.absolute(download, a.attr("href")) ?: continue
                                if (MovieFoxMaster.family(target, "hubcloud", "gdflix", "gofile", "hubdrive"))
                                    dispatchEmbedOrDirect(source, a.text().ifBlank { "Direct" }, target, download, lc, emitSub, emitLink)
                                else emitApiVideo(source, a.text().ifBlank { "Direct" }, target, "video", filename, mapOf("Referer" to download), lc, emitLink)
                            }
                        }
                    }
                }
                "mlsbd" -> {
                    if (doc.selectFirst(".post-section-title.download") == null) continue
                    for (a in doc.select(".post-content p > a[href]").take(8)) {
                        val pageUrl = MovieFoxMaster.absolute(post, a.attr("href")) ?: continue
                        val page = masterDocument(pageUrl, lc, post) ?: continue
                        for (leaf in page.select("li > a[href]")) {
                            val label = leaf.text()
                            if (Regex("(?i)\\b(zip|batch)\\b").containsMatchIn(label) || !masterEpisodeMatches(label, lc)) continue
                            val target = MovieFoxMaster.absolute(pageUrl, leaf.attr("href")) ?: continue
                            resolveGeminiLink(source, label, target, pageUrl, lc.copy(isTv = false), emitSub, emitLink)
                        }
                    }
                }
                "skymovies" -> {
                    val selectedPost = masterEpisodeMatches(doc.title(), lc)
                    for (a in doc.select("div.Bolly > a[href]")) {
                        if (Regex("(?i)\\b(zip|batch)\\b").containsMatchIn(a.text())) continue
                        if (!selectedPost && !masterEpisodeMatches(a.text(), lc)) continue
                        val target = MovieFoxMaster.absolute(post, a.attr("href")) ?: continue
                        resolveGeminiLink(source, a.text(), target, post, lc.copy(isTv = false), emitSub, emitLink)
                    }
                }
                else -> {
                    val links = geminiDownloadLinks(doc, post, lc)
                    for ((label, target) in links.take(10)) resolveMasterDownload(source, target, post,
                        if (masterEpisodeMatches(label, lc)) lc.copy(isTv = false) else lc, emitSub, emitLink)
                }
            }
        }
    }
    private suspend fun resolveMasterDownload(source: String, url: String, referer: String, lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit, depth: Int = 0, visited: MutableSet<String> = mutableSetOf()) {
        if (depth > 5 || !visited.add(url) || !MovieFoxMaster.http(url)) return
        if (MovieFoxMaster.family(url, "zee4k") && URI(url).path.startsWith("/drive/")) {
            val target = "https://hubcloud.dad/drive/" + URI(url).rawPath.substringAfter("/drive/") + (URI(url).rawQuery?.let { "?$it" } ?: "")
            dispatchEmbedOrDirect(source, "HubCloud", target, referer, lc, emitSub, emitLink); return
        }
        if (isDirectOrExtractorHost(url)) { dispatchEmbedOrDirect(source, "Mirror", url, referer, lc, emitSub, emitLink); return }
        val doc = masterDocument(url, lc, referer) ?: return
        val html = doc.html()
        val randomId = Regex("""generateDownloadLink\(['"]([^'"]+)""").find(html)?.groupValues?.get(1)
        val endpoint = Regex("""https?://[^"'\s<>]+ajax_generate_token\.php""").find(html)?.value
        val downloadBase = Regex("""https?://[^"'\s<>]+/dl/""").find(html)?.value
        if (randomId != null && endpoint != null && downloadBase != null) {
            val response = app.post(endpoint, data = mapOf("random_id" to randomId), headers = mapOf("X-Requested-With" to "XMLHttpRequest"), referer = url, timeout = 10L).text
            val token = runCatching { JSONObject(response).optString("token") }.getOrNull().orEmpty()
            if (token.isNotBlank()) resolveMasterDownload(source, downloadBase + safeEncode(token), url, lc, emitSub, emitLink, depth + 1, visited)
        }
        for ((label, target) in geminiDownloadLinks(doc, url, lc).take(10)) {
            resolveMasterDownload(source, target, url, if (masterEpisodeMatches(label, lc)) lc.copy(isTv = false) else lc,
                emitSub, emitLink, depth + 1, visited)
        }
    }
    private suspend fun fetchFromFibwatch(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val base = masterBase("fibwatch")
        if (!MovieFoxMaster.http(base)) return
        val searchUrl = "$base/search?keyword=${safeEncode(lc.searchQueryTitle)}&page_id=1"
        val search = masterDocument(searchUrl, lc, "$base/") ?: return
        val card = search.select("div.video-thumb").firstOrNull {
            titleMatchesCandidate(it.selectFirst("p.hptag")?.text().orEmpty().ifBlank { it.selectFirst("img")?.attr("alt").orEmpty() }, lc.pageTitle)
        } ?: return
        var page = card.selectFirst("a[href]")?.attr("href")?.let { MovieFoxMaster.absolute(searchUrl, it) } ?: return
        var doc = masterDocument(page, lc, searchUrl) ?: return
        var id = doc.selectFirst("input#video-id")?.attr("value")?.takeIf { it.isNotBlank() } ?: return
        if (lc.isTv) {
            val raw = safeGetText("$base/ajax/episodes.php?video_id=${safeEncode(id)}", mapOf("Referer" to "$base/"), timeoutSec = 10L, retries = 1, sourceTag = "fibwatch").orEmpty()
            val episodes = runCatching { JSONObject(raw).optJSONArray("episodes") }.getOrNull() ?: return
            val episode = jsonObjects(episodes).firstOrNull { masterEpisodeMatches(it.optString("title"), lc) } ?: return
            page = MovieFoxMaster.absolute(base, episode.optString("url")) ?: return
            doc = masterDocument(page, lc, "$base/") ?: return
            id = doc.selectFirst("input#video-id")?.attr("value")?.takeIf { it.isNotBlank() } ?: return
        }
        val raw = safeGetText("$base/ajax/resolution_switcher.php?video_id=${safeEncode(id)}", mapOf("Referer" to "$base/"), timeoutSec = 10L, retries = 1, sourceTag = "fibwatch").orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val candidates = (jsonObjects(json.optJSONArray("current")) + jsonObjects(json.optJSONArray("popup"))).distinctBy { it.optString("url") }
        for (item in candidates.take(10)) {
            val target = MovieFoxMaster.absolute(base, item.optString("url")) ?: continue
            MovieFoxFibwatchExtractor().getUrl(target, page, emitSub) { link -> if (lc.seenUrls.add(link.url)) emitLink(link) }
        }
    }
    private suspend fun fetchFromMasterEncrypted(key: String, lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val id = lc.candidateIds.firstOrNull { it.toIntOrNull() != null } ?: return
        val base = masterBase(key)
        if (!MovieFoxMaster.http(base)) return
        val origin = if (key == "peachify") "https://peachify.top" else base
        val headers = mapOf("User-Agent" to effectiveUa, "Referer" to "$origin/", "Origin" to origin)
        val type = if (lc.isTv) "tv" else "movie"
        if (key == "vidrock") {
            val path = if (lc.isTv) "${id}_${lc.season}_${lc.episode}" else id
            val raw = safeGetText("$base/api/$type/$path/", headers, timeoutSec = 10L, retries = 1, sourceTag = key).orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
            for (server in json.keys()) {
                val encrypted = json.optJSONObject(server)?.optString("url") ?: continue
                val url = MovieFoxMaster.decryptVidrockUrl(encrypted)?.takeIf(MovieFoxMaster::http) ?: continue
                emitApiVideo("Vidrock", server, url, "", "", headers, lc, emitLink)
            }
        } else {
            for (server in listOf("multi", "hr", "holly", "air", "moviebox")) {
                val path = if (lc.isTv) "$id/${lc.season}/${lc.episode}" else id
                val raw = safeGetText("$base/$server/$type/$path", headers, timeoutSec = 8L, retries = 1, sourceTag = key).orEmpty()
                val encrypted = runCatching { JSONObject(raw).optString("data") }.getOrNull() ?: continue
                val clear = MovieFoxMaster.peachifyDecrypt(encrypted) ?: continue
                val payload = runCatching { JSONObject(clear) }.getOrNull() ?: continue
                for (item in jsonObjects(payload.optJSONArray("sources"))) {
                    val url = item.optString("url").takeIf(MovieFoxMaster::http) ?: continue
                    val custom = item.optJSONObject("headers")
                    val requestHeaders = headers.toMutableMap()
                    custom?.keys()?.forEach { requestHeaders[it] = custom.optString(it) }
                    // Keep proxy URLs intact; their query may carry signed URLs and headers.
                    emitApiVideo("Peachify", payload.optString("providerName", server) + " " + item.optString("dub"), url,
                        item.optString("type"), item.optString("quality"), requestHeaders, lc, emitLink)
                }
            }
        }
    }

    private suspend fun fetchFromAniVortex(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        try {
            val timeout = lc.reqTimeoutSec.coerceAtMost(10L)
            val matchedTitles = LinkedHashMap<String, JSONObject>()
            for (query in searchTitleVariants(lc).take(2)) {
                val found = MovieFoxAniApi.get("/api/v1/search", mapOf("q" to query, "include_adult" to "false", "limit" to "30"), timeout)
                jsonObjects(found.optJSONArray("items")).filter {
                    val contentType = it.optString("content_type").lowercase()
                    val series = contentType !in setOf("movie", "anime_movie")
                    series == lc.isTv && titleMatchesCandidate(it.optString("title"), lc.pageTitle)
                }.forEach { item ->
                    val itemId = item.optString("id").trim()
                    if (itemId.isNotBlank()) matchedTitles.putIfAbsent(itemId, item)
                }
                if (matchedTitles.size >= 2) break
            }
            val selectedTitles = matchedTitles.values.take(2)
            if (selectedTitles.isEmpty()) return
            for (title in selectedTitles) {
            val id = title.optString("id").takeIf { it.isNotBlank() } ?: continue
            val params = mutableMapOf("include_adult" to "false")
            if (lc.isTv) {
                val watch = MovieFoxAniApi.get("/api/v1/titles/${safeEncode(id)}/watch", params, timeout)
                val season = jsonObjects(watch.optJSONArray("seasons")).firstOrNull { it.optInt("season_number") == lc.season } ?: continue
                val episodes = MovieFoxAniApi.get("/api/v1/seasons/${safeEncode(season.getString("id"))}/episodes", params, timeout)
                val ep = jsonObjects(episodes.optJSONArray("episodes")).firstOrNull {
                    it.optInt("episode_number") == lc.episode && it.optInt("season_number", lc.season) == lc.season
                } ?: continue
                params["episode_id"] = ep.getString("id")
            }
            val response = MovieFoxAniApi.get("/api/v1/titles/${safeEncode(id)}/playback", params, timeout)
            val server = response.optJSONObject("server") ?: continue
            val serverName = server.optString("name").ifBlank { server.optString("key", "Default") }
            for (language in jsonObjects(server.optJSONArray("languages"))) {
                val rawLangName = language.optString("name").ifBlank { language.optString("code") }
                val normalizedLang = normalizeAudioLanguage(rawLangName)?.let(::audioLanguageDisplayName) ?: rawLangName
                val label = "$serverName $normalizedLang".trim()
                val qualities = jsonObjects(language.optJSONObject("playback")?.optJSONArray("qualities"))
                val downloads = jsonObjects(language.optJSONArray("download_options"))
                // The supplied provider treats playback.qualities as HLS, even for
                // signed URLs without a filename extension. Download options are files.
                val streams = (if (lc.downloadOnly) emptyList() else qualities.map { it to "hls" }) + downloads.map { it to "video" }
                for ((stream, defaultFormat) in streams) {
                    val urls = linkedSetOf(stream.optString("url"))
                    stream.optJSONArray("fallback_urls")?.let { a -> for (i in 0 until a.length()) urls.add(a.optString(i)) }
                    for (url in urls) emitApiVideo("AniVortex", label, url,
                        stream.optString("type").ifBlank { stream.optString("format") }.ifBlank { defaultFormat }, stream.optString("quality"),
                        apiHeaders(stream.optJSONObject("headers")), lc, emitLink)
                }
            }
            for (sub in jsonObjects(server.optJSONArray("subtitles"))) {
                val url = sub.optString("url")
                if (url.startsWith("https://") || url.startsWith("http://"))
                    emitSub(newSubtitleFile(sub.optString("label").ifBlank { sub.optString("language", "Unknown") }, url))
            }
            }
        } catch (e: CancellationException) { throw e
        } catch (e: Exception) { MovieFoxSettingsDialog.logSiteError("anivortex", "https://api.anivortex.in", e, "SIGNED_API") }
    }

    private suspend fun fetchFromMovieBoxMobile(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val timeout = lc.reqTimeoutSec.coerceAtMost(8L)
        val wantType = if (lc.isTv) 2 else 1
        val queries = linkedSetOf<String>().apply {
            addAll(searchTitleVariants(lc).take(2))
            val extraDubQuery = when (lc.langFilter) {
                "TA" -> "${lc.searchQueryTitle} Tamil"
                "TE" -> "${lc.searchQueryTitle} Telugu"
                "ML" -> "${lc.searchQueryTitle} Malayalam"
                "KN" -> "${lc.searchQueryTitle} Kannada"
                else -> "${lc.searchQueryTitle} Hindi"
            }
            if (extraDubQuery.isNotBlank() && !lc.searchQueryTitle.contains("hindi", true)) {
                add(extraDubQuery)
            }
        }.toList()

        val allCandidates = mutableListOf<JSONObject>()
        supervisorScope {
            queries.map { query ->
                async(Dispatchers.IO) {
                    runCatching {
                        val data = MovieFoxMovieBoxApi.call("/wefeed-mobile-bff/subject-api/search/v2", body = JSONObject()
                            .put("page", 1).put("perPage", 20).put("keyword", query).put("restrictKid", 1), timeout = timeout)
                        val results = jsonObjects(data.optJSONArray("results"))
                        jsonObjects(data.optJSONArray("subjects")) + results.flatMap { jsonObjects(it.optJSONArray("subjects")) } + results
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().let { allCandidates.addAll(it) }
        }

        val rankedSubjects = mutableListOf<Pair<Int, JSONObject>>()
        val seenSubjectIds = HashSet<String>()
        fun addSubjectCandidate(obj: JSONObject, bonus: Int = 0) {
            val sid = obj.optString("subjectId").ifBlank { obj.optString("id") }.trim()
            if (sid.isBlank() || !seenSubjectIds.add(sid)) return
            val sType = obj.optInt("subjectType", wantType)
            if (sType != wantType) return
            val t = obj.optString("title").ifBlank { obj.optString("name") }
            if (t.isNotBlank() && !titleMatchesCandidate(t, lc.pageTitle) && bonus == 0) return
            val exactBonus = if (normalizeTitleKey(t) == normalizeTitleKey(lc.pageTitle)) 4 else 0
            val dubBonus = if (Regex("""(?i)\b(hindi|english|tamil|telugu|dual|multi)\b""").containsMatchIn("$t ${obj.optString("lanName")} ${obj.optString("language")}")) 3 else 0
            rankedSubjects.add((exactBonus + dubBonus + bonus) to obj)
        }

        for (cand in allCandidates) {
            addSubjectCandidate(cand)
            jsonObjects(cand.optJSONArray("dubs")).forEach { dubObj -> addSubjectCandidate(dubObj, bonus = 5) }
            jsonObjects(cand.optJSONArray("subjectList")).forEach { subObj -> addSubjectCandidate(subObj, bonus = 4) }
        }

        val selectedSubjects = rankedSubjects.sortedByDescending { it.first }.map { it.second }.take(4)
        if (selectedSubjects.isEmpty()) return

        supervisorScope {
            selectedSubjects.map { subject ->
                async(Dispatchers.IO) {
                    val id = subject.optString("subjectId").ifBlank { subject.optString("id") }.trim()
                    if (id.isBlank()) return@async
                    val subjLangSignal = "${subject.optString("title")} ${subject.optString("lanName")} ${subject.optString("language")} ${subject.optString("dubLanguage")}"
                    val subjLangCodes = subjLangSignal.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage).distinct()

                    val params = mapOf("subjectId" to id, "se" to (if (lc.isTv) lc.season else 0).toString(), "ep" to (if (lc.isTv) lc.episode else 0).toString())
                    val emittedStreams = mutableListOf<JSONObject>()
                    for (endpoint in listOf("play-info/v2", "play-info")) {
                        try {
                            val data = MovieFoxMovieBoxApi.call("/wefeed-mobile-bff/subject-api/$endpoint", params, timeout = timeout, alt = endpoint.endsWith("/v2"))
                            val sharedAudio = aoneroomAudioTracks(sflixPlayerUrl, data, subject)
                            for (stream in jsonObjects(data.optJSONArray("streams"))) {
                                val headers = apiHeaders(stream.optJSONObject("headers")).toMutableMap()
                                val signedCookie = stream.optString("signCookie")
                                if (signedCookie.isNotBlank()) headers["Cookie"] = signedCookie
                                val url = movieFoxMovieBoxPolicyUrl(signedCookie) ?: stream.optString("url")
                                if (lc.downloadOnly && (url.contains(".mpd", true) || url.contains(".m3u8", true) || stream.optString("format").uppercase() in setOf("DASH", "HLS"))) continue
                                val before = lc.seenUrls.size
                                val streamAudio = aoneroomAudioTracks(sflixPlayerUrl, stream, data, subject)
                                val bundle = if (streamAudio.files.isNotEmpty()) streamAudio else sharedAudio
                                val hlsLangs = if (bundle.labels.isEmpty() && subjLangCodes.isEmpty()) {
                                    detectHlsAudioLanguages(url, headers + mapOf("User-Agent" to effectiveUa, "Referer" to "$sflixPlayerUrl/"))
                                } else emptyList()
                                val mergedLangs = (bundle.labels + subjLangCodes + hlsLangs).distinct()
                                val streamAudioTag = audioLanguageText(mergedLangs).takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                                emitApiVideo("MovieBox", stream.optString("codecName") + streamAudioTag, url, stream.optString("format"),
                                    stream.optString("resolutions").ifBlank { stream.optString("resolution") }, headers, lc, emitLink, bundle.files)
                                if (lc.seenUrls.size > before) emittedStreams.add(stream)
                            }
                        } catch (e: CancellationException) { throw e
                        } catch (e: Exception) { MovieFoxSettingsDialog.logSiteError("moviebox", endpoint, e, "MOBILE_PLAY_INFO") }
                        if (emittedStreams.isNotEmpty()) break
                    }
                    if (emittedStreams.isEmpty()) {
                        for (endpoint in listOf("resource/v2", "resource")) {
                            try {
                                val data = MovieFoxMovieBoxApi.call("/wefeed-mobile-bff/subject-api/$endpoint",
                                    mapOf("subjectId" to id, "page" to "1", "perPage" to "20", "resolution" to "1080", "all" to "0", "pagerMode" to "0"),
                                    timeout = timeout, alt = endpoint.endsWith("/v2"))
                                var count = 0
                                for (resource in jsonObjects(data.optJSONArray("list"))) {
                                    if (lc.isTv && (resource.optInt("se", -1) != lc.season || resource.optInt("ep", -1) != lc.episode)) continue
                                    var url = resource.optString("downloadUrl")
                                    if (url.isBlank()) {
                                        val sourceUrl = resource.optString("resourceLink").ifBlank { resource.optString("sourceUrl") }
                                        if (!sourceUrl.startsWith("https://") && !sourceUrl.startsWith("http://")) continue
                                        val sniff = MovieFoxMovieBoxApi.call("/wefeed-mobile-bff/sniff/config", mapOf("linkUrl" to sourceUrl, "subjectId" to id), timeout = timeout)
                                        url = sniff.optString("downloadUrl").ifBlank { sniff.optJSONObject("resource")?.optString("downloadUrl").orEmpty() }
                                    }
                                    val before = lc.seenUrls.size
                                    val resAudio = aoneroomAudioTracks(sflixPlayerUrl, resource, data, subject)
                                    val mergedLangs = (resAudio.labels + subjLangCodes).distinct()
                                    val resAudioTag = audioLanguageText(mergedLangs).takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                                    emitApiVideo("MovieBox", "Download ${resource.optString("codecName")}$resAudioTag", url, "video",
                                        resource.optString("resolution", "1080"), apiHeaders(resource.optJSONObject("headers")), lc, emitLink, resAudio.files)
                                    if (lc.seenUrls.size > before) count++
                                    if (count >= 3) break
                                }
                                if (count > 0) break
                            } catch (e: CancellationException) { throw e
                            } catch (e: Exception) { MovieFoxSettingsDialog.logSiteError("moviebox", endpoint, e, "MOBILE_RESOURCE") }
                        }
                    }
                    for (stream in emittedStreams.take(2)) {
                        val streamId = stream.optString("id").ifBlank { stream.optString("streamId") }
                        if (streamId.isBlank()) continue
                        try {
                            val captions = MovieFoxMovieBoxApi.call("/wefeed-mobile-bff/subject-api/get-stream-captions", mapOf("subjectId" to id, "streamId" to streamId), timeout = timeout)
                            for (sub in jsonObjects(captions.optJSONArray("extCaptions"))) {
                                val url = sub.optString("url")
                                if (url.startsWith("https://") || url.startsWith("http://")) emitSub(newSubtitleFile(
                                    sub.optString("lanName").ifBlank { sub.optString("language", "Unknown") }, url))
                            }
                        } catch (e: CancellationException) { throw e
                        } catch (e: Exception) { MovieFoxSettingsDialog.logSiteError("moviebox", "captions", e, "MOBILE_SUBTITLES") }
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun fetchFromCineVood(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) =
        fetchFromGenericMirrorSite("cinevood", "CineVood", listOf("/?s={q}"), lc, emitSub, emitLink)

    // Select the requested episode before resolving download links. Unlabelled wrapper
    // pages may be inspected, but unlabelled direct TV files must not be emitted.
    private fun geminiDownloadLinks(doc: Document, base: String, lc: LinkContext): List<Pair<String, String>> {
        val out = linkedMapOf<String, String>()
        var heading = ""
        val seasonPattern = Regex("""(?i)\b(?:season\s*|s)0*(\d+)\b""")
        val episodePattern = Regex("""(?i)(?:\bs\d+\s*e|\bepisode[\s-]*|\bep[\s-]*|\be)0*(\d+)\b""")
        for (node in doc.select("h2, h3, h4, h5, h6, a[href]")) {
            if (node.tagName() != "a") { heading = node.text(); continue }
            val container = node.parents().firstOrNull {
                it.hasClass("episode-item") || it.hasClass("download-item") || it.hasClass("mfx-download-group") ||
                    it.hasClass("download-links-div") || it.hasClass("downloads-btns-div") ||
                    (it.text().length < 500 && episodePattern.findAll(it.text()).map { match -> match.groupValues[1] }.distinct().count() == 1)
            }
            val seasonContainer = node.parents().firstOrNull { it.hasClass("season-item") }
            val context = listOfNotNull(container?.text(), node.text(), heading).joinToString(" ")
            if (Regex("(?i)\\b(zip|batch|pack)\\b").containsMatchIn(context)) continue
            val url = normalizeUrl(node.attr("href"), base)
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue
            if (!isDirectOrExtractorHost(url) && !isIntermediateWrapperHost(url)) continue
            if (lc.isTv) {
                val seasonHeading = seasonContainer?.selectFirst("h2, h3, h4, .season-title, .season-header")?.text().orEmpty()
                val season = seasonPattern.find("$seasonHeading $context")?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex("""(?i)\bs0*(\d+)\s*e\d+""").find(context)?.groupValues?.get(1)?.toIntOrNull()
                val episodeNumbers = episodePattern.findAll(context).mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().toList()
                if (episodeNumbers.size > 1) continue
                val episode = episodeNumbers.singleOrNull()
                if (season != null && season != lc.season) continue
                if (episode != null && episode != lc.episode) continue
                if (episode == null && isDirectOrExtractorHost(url)) continue
            }
            out[url] = context.trim().take(160)
        }
        return out.map { (url, label) -> label to url }
    }

    private suspend fun resolveGeminiLink(source: String, label: String, url: String, referer: String, lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit, depth: Int = 0, visited: MutableSet<String> = mutableSetOf()) {
        if (depth > 6 || !visited.add(url)) return
        val fileHost = runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        if (fileHost.endsWith(".r2.dev") || fileHost.endsWith(".r2.cloudflarestorage.com") || fileHost.endsWith(".googleusercontent.com")) {
            emitApiVideo(source, label, url, "video", label, mapOf("Referer" to referer), lc, emitLink); return
        }
        if (isDirectOrExtractorHost(url)) {
            dispatchEmbedOrDirect(source, label, url, referer, lc, emitSub, emitLink); return
        }
        if (source == "UHDMovies") {
            val final = movieFoxUnwrapUhd(url, lc.reqTimeoutSec.coerceAtMost(8L))
            if (final != url) { resolveGeminiLink(source, label, final, url, lc, emitSub, emitLink, depth + 1, visited); return }
        }
        val html = safeGetText(url, mapOf("Referer" to referer), timeoutSec = lc.reqTimeoutSec.coerceAtMost(8L), retries = 1, sourceTag = source, useCloudflareBypass = true).orEmpty()
        if (html.isBlank()) return
        MovieFoxMaster.redirectPayload(html)?.let { payload ->
            val handshake = payload.handshake?.let { safeGetText(it, timeoutSec = 8L, retries = 1, sourceTag = source) }
            val target = payload.target ?: handshake?.let { Jsoup.parse(it).body().text().trim().takeIf(MovieFoxMaster::http) }
            if (target != null) { resolveGeminiLink(source, label, target, url, lc, emitSub, emitLink, depth + 1, visited); return }
        }
        val encoded = Regex("""const\s+encoded\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)
        val decoded = encoded?.let { runCatching { String(Base64.decode(it.replace("\\", ""), Base64.DEFAULT), Charsets.UTF_8) }.getOrNull() }
        val doc = Jsoup.parse(decoded ?: html, url)
        val direct = Regex("""var\s+reurl\s*=\s*["'][^"']*?[?&]link=(https?://[^"']+)""").find(html)?.groupValues?.get(1)
        if (direct != null) {
            emitApiVideo(source, label, direct, "video", label, mapOf("Referer" to url), lc, emitLink); return
        }
        val doubleEncoded = Regex("""atob\(atob\(['"]([^'"]+)['"]\)\)""").find(html)?.groupValues?.get(1)
        if (doubleEncoded != null) {
            val next = runCatching { String(Base64.decode(String(Base64.decode(doubleEncoded, Base64.DEFAULT), Charsets.UTF_8), Base64.DEFAULT), Charsets.UTF_8) }.getOrNull()
            if (next != null) {
                val origin = URI(url).let { "${it.scheme}://${it.host}" }
                val target = next.replace(Regex("""https?://(?:www\.)?vcloud\.beer"""), origin)
                if (target.startsWith("http://") || target.startsWith("https://")) {
                    resolveGeminiLink(source, label, target, url, lc, emitSub, emitLink, depth + 1, visited); return
                }
            }
        }
        val links = geminiDownloadLinks(doc, url, lc)
        if (links.isEmpty()) {
            // Do not let the legacy parser fall back to an arbitrary episode.
            if (!lc.isTv) resolveIntermediateHostPage(source, label, url, referer, lc, emitSub, emitLink)
        } else {
            for ((childLabel, child) in links.take(8)) {
                val selectedEpisode = lc.isTv && Regex("""(?i)(?:\bs\d+\s*e|\bepisode[\s-]*|\bep[\s-]*|\be)0*${lc.episode}\b""").containsMatchIn(childLabel)
                resolveGeminiLink(source, childLabel.ifBlank { label }, child, url,
                    if (selectedEpisode) lc.copy(isTv = false) else lc, emitSub, emitLink, depth + 1, visited)
            }
        }
    }

    private suspend fun fetchFromCsMoviebox(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val emittedLinks = CopyOnWriteArrayList<ExtractorLink>()
        val tracked: (ExtractorLink) -> Unit = { link ->
            emittedLinks.add(link)
            emitLink(link)
        }
        // Reserve time for the existing web fallback if mobile login or playback fails.
        withTimeoutOrNull((lc.reqTimeoutSec * 650L).coerceAtLeast(6_000L)) {
            try { fetchFromMovieBoxMobile(lc, emitSub, tracked)
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { MovieFoxSettingsDialog.logSiteError("moviebox", "mobile-api", e, "FALLBACK_TO_WEB") }
        }
        val detectedLangs = emittedLinks.flatMap { link ->
            link.name.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage)
        }.distinct()
        if (emittedLinks.isEmpty() || detectedLangs.size < 2) {
            fetchFromAoneroomApp("moviebox", "moviebox", "MovieBox", sflixPlayerUrl, lc, emitSub, emitLink)
        }
    }

    // Castle's current provider is not the Aoneroom/MovieBox API.  It uses a
    // signed AES-CBC envelope at api.fstcy.com; keeping this flow separate
    // prevents Castle links from inheriting Sflix cookies/codecs and fixes the
    // wrong-audio/empty-stream behaviour seen with the legacy fallback.
    private val castleBase = "https://api.fstcy.com"
    private val castlePackage = "com.external.castle"
    private val castleChannel = "IndiaA"
    private val castleApkSignKey = "ED0955EB04E67A1D9F3305B95454FED485261475"
    private val castlePepper = "T!BgJB"
    private val castleUserAgent = "okhttp/4.9.3"
    @Volatile private var castleSecurityKeyCache = ""

    private fun castleDecryptEnvelope(blobB64: String, keyB64: String): String? = runCatching {
        val keyBytes = Base64.decode(keyB64, Base64.DEFAULT)
        val material = keyBytes + castlePepper.toByteArray(Charsets.UTF_8)
        if (material.size < 16) return@runCatching null
        val aesKey = material.copyOf(16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(aesKey))
        String(cipher.doFinal(Base64.decode(blobB64.trim(), Base64.DEFAULT)), Charsets.UTF_8)
    }.getOrNull()

    private fun castleUnwrap(raw: String, keyB64: String): JSONObject? {
        val blob = runCatching { JSONObject(raw).optString("data", raw) }.getOrDefault(raw).trim()
        val plain = castleDecryptEnvelope(blob, keyB64) ?: return null
        val obj = runCatching { JSONObject(plain) }.getOrNull() ?: return null
        return obj.optJSONObject("data") ?: obj
    }

    private suspend fun castleSecurityKey(lc: LinkContext): String? {
        castleSecurityKeyCache.takeIf { it.isNotBlank() }?.let { return it }
        val url = "$castleBase/v0.1/system/getSecurityKey/1?channel=$castleChannel&clientType=1&lang=en-US"
        val raw = safeGetText(
            url,
            mapOf("User-Agent" to castleUserAgent, "Accept" to "application/json", "Referer" to "$castleBase/"),
            timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 0, sourceTag = "castle"
        ).orEmpty()
        val key = runCatching { JSONObject(raw).optString("data", "") }.getOrNull().orEmpty().trim()
        if (key.isNotBlank()) castleSecurityKeyCache = key
        return key.takeIf { it.isNotBlank() }
    }

    private suspend fun castleGet(lc: LinkContext, url: String): JSONObject? {
        val key = castleSecurityKey(lc) ?: return null
        val raw = safeGetText(
            url,
            mapOf("User-Agent" to castleUserAgent, "Accept" to "application/json", "Referer" to "$castleBase/"),
            timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L), retries = 0, sourceTag = "castle"
        ).orEmpty()
        return castleUnwrap(raw, key)
    }

    private suspend fun castlePost(lc: LinkContext, url: String, body: Map<String, Any?>): JSONObject? {
        val key = castleSecurityKey(lc) ?: return null
        val response = runCatching {
            app.post(
                url,
                json = body,
                headers = mapOf(
                    "User-Agent" to castleUserAgent,
                    "Accept" to "application/json",
                    "Content-Type" to "application/json; charset=utf-8",
                    "Referer" to "$castleBase/"
                ),
                timeout = lc.reqTimeoutSec.coerceAtMost(12L)
            )
        }.getOrNull() ?: return null
        return castleUnwrap(response.text, key)
    }

    private suspend fun fetchFromCastle(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        if (lc.searchQueryTitle.isBlank()) return
        val searchUrl = "$castleBase/film-api/v1.1.0/movie/searchByKeyword" +
            "?channel=$castleChannel&clientType=1&keyword=${safeEncode(lc.searchQueryTitle)}" +
            "&lang=en-US&mode=1&packageName=$castlePackage&page=1&size=30"
        val search = castleGet(lc, searchUrl) ?: return
        val rows = search.optJSONArray("rows") ?: return
        val scoredRows = mutableListOf<Pair<Int, JSONObject>>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val title = row.optString("title", "")
            if (!titleMatchesCandidate(title, lc.pageTitle)) continue
            val score = when {
                normalizeTitleKey(title) == normalizeTitleKey(lc.pageTitle) -> 100
                title.startsWith(lc.pageTitle, true) || lc.pageTitle.startsWith(title, true) -> 80
                else -> 50
            }
            val dubBonus = if (Regex("""(?i)\b(hindi|english|tamil|telugu|dual|multi)\b""").containsMatchIn(title)) 10 else 0
            scoredRows.add((score + dubBonus) to row)
        }
        val matches = scoredRows.sortedByDescending { it.first }.map { it.second }.take(2)
        if (matches.isEmpty()) return

        fun detailUrl(id: String) = "$castleBase/film-api/v1.9.9/movie?channel=$castleChannel&clientType=1&lang=en-US&movieId=$id&packageName=$castlePackage"
        val videoUrl = "$castleBase/film-api/v2.0.1/movie/getVideo2?clientType=1&packageName=$castlePackage&channel=$castleChannel&lang=en-US"
        val subtitlesSent = AtomicBoolean(false)
        val preferH264 = ctxOrNull()?.let { MovieFoxSettingsDialog.isPreferH264(it) } ?: true
        val resolutions = if (preferH264) listOf(2, 3, 1) else listOf(3, 2, 1)
        val qualityNames = mapOf(3 to "1080p", 2 to "720p", 1 to "480p")

        for ((matchIdx, match) in matches.withIndex()) {
            var castleId = match.optString("id", "").ifBlank { match.optString("redirectId", "") }
            if (castleId.isBlank()) continue
            val matchTitle = match.optString("title", "")
            val matchTitleLangs = matchTitle.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage).distinct()

            var detail = castleGet(lc, detailUrl(castleId)) ?: continue
            if (lc.isTv) {
                val seasons = detail.optJSONArray("seasons")
                for (i in 0 until (seasons?.length() ?: 0)) {
                    val season = seasons?.optJSONObject(i) ?: continue
                    if (season.optInt("number", -1) == lc.season) {
                        season.optString("movieId", "").takeIf { it.isNotBlank() }?.let {
                            castleId = it
                            detail = castleGet(lc, detailUrl(it)) ?: detail
                        }
                        break
                    }
                }
            }
            val episodes = detail.optJSONArray("episodes") ?: continue
            val episode = if (lc.isTv) {
                (0 until episodes.length()).mapNotNull { episodes.optJSONObject(it) }
                    .firstOrNull { it.optInt("number", -1) == lc.episode }
            } else episodes.optJSONObject(0)
            val episodeId = episode?.optString("id", "").orEmpty()
            if (episodeId.isBlank()) continue

            // Collect ALL audio tracks regardless of existIndividualVideo so Hindi, English, Tamil, Telugu, etc. are never dropped!
            val tracks = mutableListOf<Pair<String, String>>()
            val seenTrackKeys = HashSet<String>()
            fun collectTracksFromArray(arr: JSONArray?) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val t = arr.optJSONObject(i) ?: continue
                    val lid = t.optString("languageId", "").ifBlank { t.optString("id", "") }.trim()
                    val lname = t.optString("languageName", "")
                        .ifBlank { t.optString("lanName", "") }
                        .ifBlank { t.optString("name", "") }
                        .ifBlank { t.optString("abbreviate", "") }
                        .trim()
                    val dedupKey = "${lid.lowercase(Locale.US)}|${lname.lowercase(Locale.US)}"
                    if ((lid.isNotBlank() || lname.isNotBlank()) && seenTrackKeys.add(dedupKey)) {
                        tracks += lid to lname
                    }
                }
            }
            collectTracksFromArray(episode?.optJSONArray("tracks"))
            collectTracksFromArray(detail.optJSONArray("tracks"))
            collectTracksFromArray(detail.optJSONArray("languages"))
            if (tracks.isEmpty()) {
                val fallbackLabel = audioLanguageText(matchTitleLangs)
                tracks += "" to fallbackLabel
            }

            // Query all (resolution, language) combinations in parallel so every audio language resolves fast
            data class CastleStreamResp(
                val resolution: Int,
                val languageName: String,
                val streamUrl: String,
                val data: JSONObject
            )

            val responses = supervisorScope {
                resolutions.flatMap { resCode ->
                    tracks.map { (languageId, languageName) ->
                        async(Dispatchers.IO) {
                            val body = mutableMapOf<String, Any?>(
                                "mode" to "1", "appMarket" to "GuanWang", "clientType" to "1", "woolUser" to "false",
                                "apkSignKey" to castleApkSignKey, "androidVersion" to "13", "movieId" to castleId,
                                "episodeId" to episodeId, "isNewUser" to "true", "resolution" to resCode.toString(),
                                "packageName" to castlePackage
                            )
                            if (languageId.isNotBlank()) body["languageId"] = languageId
                            val data = castlePost(lc, videoUrl, body) ?: return@async null
                            val stream = data.optString("videoUrl", "").ifBlank { data.optString("url", "") }.trim()
                            if (!stream.startsWith("http")) return@async null
                            CastleStreamResp(resCode, languageName, stream, data)
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            // Group by (resolution, streamUrl):
            // - Distinct streamUrls per language become separate links (e.g. Castle [1080p • Hindi], Castle [1080p • English])
            // - Shared multi-audio HLS streamUrls merge all language labels (e.g. Castle [1080p • Hindi / English / Tamil])
            val grouped = linkedMapOf<Pair<Int, String>, MutableList<CastleStreamResp>>()
            for (r in responses) {
                grouped.getOrPut(r.resolution to r.streamUrl) { mutableListOf() }.add(r)
            }

            val castleHeaders = mapOf("User-Agent" to castleUserAgent, "Referer" to "$castleBase/")
            for ((keyPair, group) in grouped) {
                val (resCode, stream) = keyPair
                val primary = group.first()
                if (subtitlesSent.compareAndSet(false, true)) {
                    val subs = primary.data.optJSONArray("subtitles")
                    for (i in 0 until (subs?.length() ?: 0)) {
                        val sub = subs?.optJSONObject(i) ?: continue
                        val subUrl = sub.optString("url", "")
                        if (subUrl.startsWith("http")) emitSub(newSubtitleFile("Castle • ${sub.optString("abbreviate", "Sub")}", subUrl))
                    }
                }
                val audioTracks = aoneroomAudioTracks("$castleBase/", primary.data, detail)
                val groupLangCodes = group.flatMap { item ->
                    item.languageName.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage)
                }
                val hlsLangs = if (groupLangCodes.isEmpty() && audioTracks.labels.isEmpty() && matchTitleLangs.isEmpty()) {
                    detectHlsAudioLanguages(stream, castleHeaders)
                } else emptyList()
                val allLangCodes = (groupLangCodes + audioTracks.labels + matchTitleLangs + hlsLangs).distinct()
                val formattedLangs = audioLanguageText(allLangCodes)
                    .ifBlank { group.mapNotNull { it.languageName.takeIf { n -> n.isNotBlank() } }.distinct().joinToString(" / ") }
                val langLabel = formattedLangs.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                val qStr = qualityNames[resCode] ?: "${resCode}p"
                val qVal = qStr.removeSuffix("p").toIntOrNull() ?: 720
                dispatchEmbedOrDirect(
                    "Castle", "$qStr$langLabel", stream,
                    "$castleBase/", lc, emitSub, emitLink, qVal,
                    castleHeaders, audioTracks.files
                )
            }

            // If the primary match already had multiple audio tracks or emitted multi-audio links, no need to probe secondary match
            if (matchIdx == 0 && (tracks.size > 1 || responses.isNotEmpty())) break
        }
    }

    // =========================================================================
    // FLIXTENDED / FLIXQUEST SCRAPER API V2
    // =========================================================================
    /**
     * Optional integration for the FliXtended client contract.  The upstream
     * repository documents the scraper backend as a separately deployed
     * FlixQuest API and does not ship a universal live hostname. MovieFox reads
     * a user-supplied instance from Settings and never rotates an unknown URL.
     */
    private fun flixtendedEndpoint(api: String, path: String): String {
        val root = api.trimEnd('/')
        return if (root.endsWith("/api/v2", true)) "$root$path" else "$root/api/v2$path"
    }

    private suspend fun fetchFromFlixtended(
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        val ctx = ctxOrNull() ?: return
        val api = MovieFoxSettingsDialog.getFlixtendedApiUrl(ctx)
        if (api.isBlank() || lc.candidateIds.firstOrNull()?.toIntOrNull() == null) return

        val providerRaw = safeGetText(
            flixtendedEndpoint(api, "/providers"),
            mapOf("Accept" to "application/json"),
            timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
            retries = 0,
            sourceTag = "flixtended"
        ).orEmpty()
        val providerRoot = runCatching { JSONObject(providerRaw) }.getOrNull() ?: return
        if (providerRoot.has("success") && !providerRoot.optBoolean("success", false)) return
        val providerArray = providerRoot.optJSONArray("providers") ?: return
        val providers = (0 until providerArray.length()).mapNotNull { index ->
            val obj = providerArray.optJSONObject(index) ?: return@mapNotNull null
            if (obj.has("enabled") && !obj.optBoolean("enabled", false)) return@mapNotNull null
            val id = obj.optString("id", "").trim()
            if (id.isBlank()) return@mapNotNull null
            val label = obj.optString("alias", "").ifBlank {
                obj.optString("name", "").ifBlank { id }
            }.trim()
            id to label
        }.distinctBy { it.first.lowercase(Locale.US) }.take(24)
        if (providers.isEmpty()) return

        val tmdbId = lc.candidateIds.first { it.toIntOrNull() != null }
        supervisorScope {
            providers.map { (providerId, providerLabel) ->
                async(Dispatchers.IO) {
                    val query = buildString {
                        append("tmdbId=").append(safeEncode(tmdbId))
                        append("&provider=").append(safeEncode(providerId))
                        if (lc.isTv) {
                            append("&season=").append(lc.season)
                            append("&episode=").append(lc.episode)
                        }
                    }
                    val path = if (lc.isTv) "/stream-tv?$query" else "/stream-movie?$query"
                    val raw = safeGetText(
                        flixtendedEndpoint(api, path),
                        mapOf("Accept" to "application/json"),
                        timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L),
                        retries = 0,
                        sourceTag = "flixtended"
                    ).orEmpty()
                    val root = runCatching { JSONObject(raw) }.getOrNull() ?: return@async
                    if (root.has("success") && !root.optBoolean("success", false)) return@async
                    val links = root.optJSONArray("links") ?: return@async
                    for (i in 0 until links.length()) {
                        val link = links.optJSONObject(i) ?: continue
                        val url = link.optString("url", "").trim()
                        if (!url.startsWith("http", true)) continue
                        val qualityText = link.optString("quality", "unknown").trim()
                        val quality = getQualityFromName(qualityText).takeIf { it > 0 }
                            ?: Qualities.Unknown.value
                        val format = when {
                            link.optBoolean("isDASH", false) || link.optBoolean("isDash", false) || url.contains(".mpd", true) -> "DASH"
                            link.optBoolean("isM3U8", false) || link.optBoolean("isHLS", false) || url.contains(".m3u8", true) -> "HLS"
                            else -> "MP4"
                        }
                        val headers = apiHeaders(link.optJSONObject("headers")).toMutableMap().apply {
                            putIfAbsent("Referer", "$api/")
                        }
                        val server = link.optString("server", "").ifBlank { providerLabel }
                        val audioTracks = aoneroomAudioTracks(api, link)
                        val audioTag = audioLanguageText(audioTracks.labels).takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty()
                        val rawSubtitles = link.optJSONArray("subtitles")
                        if (rawSubtitles != null) {
                            for (s in 0 until rawSubtitles.length()) {
                                val sub = rawSubtitles.optJSONObject(s) ?: continue
                                val file = sub.optString("file", "").trim()
                                if (file.startsWith("http", true)) {
                                    val lang = sub.optString("label", "").ifBlank { sub.optString("language", "Sub") }
                                    emitSub(newSubtitleFile("FliXtended • $providerLabel • $lang", file))
                                }
                            }
                        }
                        dispatchEmbedOrDirect(
                            "FliXtended • $providerLabel",
                            "$server $format ${qualityText.ifBlank { "stream" }}$audioTag",
                            url,
                            "$api/",
                            lc,
                            emitSub,
                            emitLink,
                            quality,
                            headers,
                            audioTracks.files
                        )
                    }
                }
            }.awaitAll()
        }
    }

    // =========================================================================
    // INTERMEDIATE ARCHIVE / EPISODE WRAPPER RESOLVER
    // (Unlocks MoviesDrive mdrive.today, MoviesMod modpro.blog, 4KHDHub gadgetsweb/hblinks, etc.)
    // =========================================================================
    private fun isDirectOrExtractorHost(url: String): Boolean {
        val low = url.lowercase()
        return MovieFoxMaster.media(url) || MovieFoxMaster.family(url,
            "mcloud", "vicloud", "fastdl", "linksmod", "howblogs", "hubdrive", "vikingfile", "transfer", "buzzheavier", "fibwatch", "xpass", "ctgmovies") || low.contains("video-seed.xyz") || low.contains("driveleech.") || low.contains("driveseed.") ||
            low.contains("hubstream.") || low.contains("googleusercontent.com") || low.contains(".r2.dev/") || low.contains(".r2.cloudflarestorage.com/") ||
            low.contains(".m3u8") || low.contains(".mp4") || low.contains(".mpd") ||
            low.contains("hubcloud") || low.contains("vcloud") || low.contains("gamerxyt") ||
            low.contains("gdflix") || low.contains("gdlink") || low.contains("fastdlserver") ||
            low.contains("pixeldrain") || low.contains("gofile") || low.contains("drive.google.com") ||
            low.contains("streamtape") || low.contains("voe.") || low.contains("filemoon") ||
            low.contains("streamwish") || low.contains("luluvid") || low.contains("vidmoly") ||
            low.contains("fuckingfast") || low.contains("hbplay.pages.dev") || low.contains("goflix.sbs")
    }

    private fun isIntermediateWrapperHost(url: String): Boolean {
        val low = url.lowercase()
        return MovieFoxMaster.family(url, "thenaukriadda", "zinkmovies", "zeefliz4k", "zee4k", "hindmovie", "hindmoviez") ||
            low.contains("/file-dl/") || low.contains("/drive/") || low.contains("cinevood.") || low.contains("1cinevood.") || low.contains("justpaste.it/") || low.contains("href.li/") ||
            low.contains("mdrive.") || low.contains("modpro.") || low.contains("modrefer.") ||
            low.contains("modlist.") || low.contains("gadgetsweb.") || low.contains("hblinks.") ||
            low.contains("hubdrive.") || low.contains("driveseed.") || low.contains("driveleech.") ||
            low.contains("leechpro.") || low.contains("nexdrive.") || low.contains("mobilejsr.") ||
            low.contains("vglist.") || low.contains("hubcdn.") || low.contains("fastdl.") ||
            low.contains("filebee.") || low.contains("filepress.") || low.contains("techyboy") ||
            low.contains("hdstream") || low.contains("vplink") || low.contains("unblockedgames.") ||
            low.contains("homelinks.") || low.contains("cryptoinsights.") || low.contains("bloggingvector.") ||
            low.contains("moviesmod.") || low.contains("moviesmods.") || low.contains("4khdhub.") || low.contains("movies4u.") || low.contains("movis4u.") || low.contains("bollymasala.") || low.contains("hdvideos.") ||
            low.contains("uhdmovies.") || low.contains("/zfile/") || low.contains("/wfile/") ||
            low.contains("/file/") || low.contains("/archives/") || low.contains("/go/")
    }

    private suspend fun resolveIntermediateHostPage(
        sourceTag: String,
        label: String,
        targetUrl: String,
        referer: String,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit,
        depth: Int = 0
    ) {
        if (!targetUrl.startsWith("http") || isJunkCandidateUrl(targetUrl)) return

        if (isDirectOrExtractorHost(targetUrl)) {
            dispatchEmbedOrDirect(sourceTag, label, targetUrl, referer, lc, emitSub, emitLink)
            return
        }

        if (targetUrl.contains("fastdl.", true) || targetUrl.contains("hubcdn.", true)) {
            val fastItems = tmfResolveFastDl(targetUrl, lc.reqTimeoutSec.coerceAtMost(10L))
            if (fastItems.isNotEmpty()) {
                fastItems.forEach { s ->
                    dispatchEmbedOrDirect(sourceTag, s.name, s.url, referer, lc, emitSub, emitLink, Qualities.P1080.value, s.headers)
                }
                return
            }
        }
        if (targetUrl.contains("filebee.", true) || targetUrl.contains("filepress.", true)) {
            val fpItems = tmfResolveFilePress(targetUrl, lc.reqTimeoutSec.coerceAtMost(10L))
            if (fpItems.isNotEmpty()) {
                fpItems.forEach { s ->
                    dispatchEmbedOrDirect(sourceTag, s.name, s.url, referer, lc, emitSub, emitLink, Qualities.P1080.value, s.headers)
                }
                return
            }
        }

        if (depth >= 3 || !isIntermediateWrapperHost(targetUrl)) {
            dispatchEmbedOrDirect(sourceTag, label, targetUrl, referer, lc, emitSub, emitLink)
            return
        }

        val html = safeGetText(
            targetUrl,
            mapOf("Referer" to referer),
            timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
            retries = 1,
            sourceTag = sourceTag.lowercase(),
            useCloudflareBypass = true
        ).orEmpty()
        if (html.isBlank()) return

        MovieFoxMaster.redirectPayload(html)?.let { payload ->
            val body = payload.handshake?.let { safeGetText(it, timeoutSec = 8L, retries = 1, sourceTag = sourceTag) }
            val target = payload.target ?: body?.let { Jsoup.parse(it).body().text().trim().takeIf(MovieFoxMaster::http) }
            if (target != null && target != targetUrl) {
                resolveIntermediateHostPage(sourceTag, label, target, targetUrl, lc, emitSub, emitLink, depth + 1); return
            }
        }
        val baseOrigin = runCatching { URI(targetUrl).let { "${it.scheme}://${it.host}" } }.getOrDefault(targetUrl)

        // 1. Follow JS / Meta redirects (DriveSeed, DriveLeech, GadgetsWeb, ModRefer!)
        val jsRedirect = Regex("""window\.location\.replace\(\s*["']([^"']+)["']\s*\)""").find(html)?.groupValues?.get(1)
            ?: Regex("""window\.location(?:\.href)?\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)
            ?: Regex("""<meta[^>]+http-equiv=["']refresh["'][^>]+url=([^"'\s>]+)""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        if (!jsRedirect.isNullOrBlank()) {
            val nextAbs = normalizeUrl(jsRedirect, baseOrigin)
            if (nextAbs.startsWith("http") && nextAbs != targetUrl) {
                resolveIntermediateHostPage(sourceTag, label, nextAbs, targetUrl, lc, emitSub, emitLink, depth + 1)
                return
            }
        }

        // 2. Direct video / googleusercontent / hubcloud / gdflix URLs embedded in scripts
        Regex("""https?://[^"'\s<>\\]+(?:googleusercontent\.com|r2\.dev|workers\.dev/(?:hls|m3u8)/|\.(?:m3u8|mp4|mkv|webm)(?:\?[^"'\s<>\\]*)?)[^"'\s<>\\]*""", RegexOption.IGNORE_CASE).findAll(html).take(6).forEach { m ->
            val u = m.value.replace("\\/", "/")
            if (!u.contains(".zip", true)) {
                dispatchEmbedOrDirect(sourceTag, label, u, targetUrl, lc, emitSub, emitLink)
            }
        }

        val doc = Jsoup.parse(html, targetUrl)
        val innerLinks = linkedSetOf<String>()

        if (lc.isTv) {
            val epRegex = Regex("""(?i)\b(?:episode|ep)\s*[:#-]?\s*0*${lc.episode}\b""")
            val anyEpRegex = Regex("""(?i)\b(?:episode|ep)\s*[:#-]?\s*0*(\d+)\b""")
            val headers = doc.select("h2, h3, h4, h5, strong, p, div.episode-item, a[href]")
            for (h in headers) {
                val txt = h.text().trim()
                if (txt.length > 110 || !epRegex.containsMatchIn(txt)) continue
                if (h.tagName() == "a") {
                    val u = normalizeUrl(h.attr("href"), baseOrigin)
                    if (u.startsWith("http") && u != targetUrl && (isDirectOrExtractorHost(u) || isIntermediateWrapperHost(u))) {
                        innerLinks.add(u)
                    }
                    continue
                }
                h.select("a[href]").forEach { a ->
                    val u = normalizeUrl(a.attr("href"), baseOrigin)
                    if (u.startsWith("http") && u != targetUrl && (isDirectOrExtractorHost(u) || isIntermediateWrapperHost(u))) innerLinks.add(u)
                }
                var sib = h.nextElementSibling()
                var steps = 0
                while (sib != null && steps < 4) {
                    val sibTxt = sib.text().trim()
                    val m = anyEpRegex.find(sibTxt)
                    if (m != null && m.groupValues[1].toIntOrNull() != lc.episode) break
                    sib.select("a[href]").forEach { a ->
                        val u = normalizeUrl(a.attr("href"), baseOrigin)
                        if (u.startsWith("http") && u != targetUrl && (isDirectOrExtractorHost(u) || isIntermediateWrapperHost(u))) innerLinks.add(u)
                    }
                    sib = sib.nextElementSibling()
                    steps++
                }
            }
        }

        if (innerLinks.isEmpty()) {
            doc.select("a[href]").forEach { a ->
                val txt = a.text().trim()
                val rawHref = a.attr("href").trim()
                if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:")) return@forEach
                val u = normalizeUrl(rawHref, baseOrigin)
                if (!u.startsWith("http") || txt.contains("Zip", true) || txt.contains("Batch", true) || u == targetUrl) return@forEach
                val isDriveSeedBtn = u.contains("/zfile/", true) || u.contains("/wfile/", true) ||
                    txt.contains("Instant", true) || txt.contains("Cloud", true) || txt.contains("Resume", true) ||
                    txt.contains("Direct", true) || txt.contains("Fast", true)
                if (isDirectOrExtractorHost(u) || isDriveSeedBtn || (depth <= 1 && isIntermediateWrapperHost(u))) {
                    innerLinks.add(u)
                }
            }
        }

        val directFirst = innerLinks.filter { isDirectOrExtractorHost(it) }
        val nextWrappers = innerLinks.filterNot { isDirectOrExtractorHost(it) }
        val toFollow = (directFirst.take(4) + if (directFirst.isEmpty()) nextWrappers.take(3) else emptyList()).distinct()

        supervisorScope {
            toFollow.map { nextUrl ->
                async(Dispatchers.IO) {
                    withTimeoutOrNull(10_000L) {
                        resolveIntermediateHostPage(sourceTag, label, nextUrl, targetUrl, lc, emitSub, emitLink, depth + 1)
                    }
                }
            }.awaitAll()
        }
    }

    // =========================================================================
    // DEDICATED WORKING SERVERS WITH CLONE & MOVED DOMAIN FAILOVER
    // =========================================================================
    private suspend fun fetchFromHdhub4u(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        if (lc.imdbId.isBlank() && lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        val csDom = getCsDynamicUrl("hdhub4u", "").substringBefore("?").removeSuffix("/").takeIf { it.startsWith("http") }
        val fbDom = getFirebaseDomain("hdhub4u")?.removeSuffix("/")
        val domains = MovieFoxSettingsDialog.getAllCandidateDomains(
            ctxOrNull(), "hdhub4u", listOfNotNull(csDom, fbDom)
        ).take(4)
        val primaryDom = domains.firstOrNull() ?: "https://new17.hdhub4u.cl"

        val pingoraQuery = lc.imdbId.ifBlank { lc.searchQueryTitle }
        val searchJson = safeGetText(
            "https://search.pingora.fyi/collections/post/documents/search?q=${safeEncode(pingoraQuery)}&query_by=post_title,category,stars,director,imdb_id&limit=5",
            mapOf("Referer" to "$primaryDom/"),
            timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L),
            retries = 1,
            sourceTag = "hdhub4u"
        ).orEmpty()
        val hits = runCatching { JSONObject(searchJson).optJSONArray("hits") }.getOrNull()
        val matchedPages = linkedSetOf<String>()
        if (hits != null) {
            for (i in 0 until hits.length().coerceAtMost(4)) {
                val dObj = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                val postTitle = dObj.optString("post_title", "")
                val hitImdb = dObj.optString("imdb_id", "")
                val rawPerm = dObj.optString("permalink", "").trim()
                if (rawPerm.isBlank()) continue
                if ((lc.imdbId.isNotBlank() && hitImdb == lc.imdbId) || titleMatchesCandidate(postTitle, lc.pageTitle)) {
                    val pathOnly = if (rawPerm.startsWith("http")) runCatching { URI(rawPerm).path }.getOrNull().orEmpty() else "/${rawPerm.removePrefix("/")}"
                    matchedPages.add(if (rawPerm.startsWith("http")) rawPerm else "$primaryDom$pathOnly")
                }
            }
        }

        var workingDom = primaryDom
        if (matchedPages.isEmpty()) {
            for (qText in searchTitleVariants(lc)) {
                val q = safeEncode(qText)
                for (dom in domains) {
                    val sHtml = safeGetText(
                        "$dom/?s=$q",
                        mapOf("Referer" to "$dom/"),
                        timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
                        retries = 1,
                        sourceTag = "hdhub4u",
                        useCloudflareBypass = true
                    ).orEmpty()
                    if (sHtml.isBlank()) continue
                    val sDoc = Jsoup.parse(sHtml, dom)
                    val found = sDoc.select("ul.recent-movies li a[href], article a[href], figure a[href]")
                        .firstOrNull { el ->
                            val t = el.attr("title").ifBlank { el.selectFirst("img")?.attr("alt").orEmpty() }.ifBlank { el.text() }
                            el.attr("href").isNotBlank() && titleMatchesCandidate(t, lc.pageTitle)
                        }?.attr("href")?.let { normalizeUrl(it, dom) }
                    if (!found.isNullOrBlank()) {
                        workingDom = dom
                        MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "hdhub4u", dom)
                        matchedPages.add(found)
                        break
                    }
                }
                if (matchedPages.isNotEmpty()) break
            }
        }
        MovieFoxSettingsDialog.logSearch("hdhub4u", lc.searchQueryTitle, matchedPages.size, System.currentTimeMillis() - sStart, workingDom)
        if (matchedPages.isEmpty()) return

        for (rawPage in matchedPages.take(2)) {
            val pagePath = runCatching { URI(rawPage).path }.getOrNull().orEmpty()
            var detailHtml = ""
            var finalPageUrl = rawPage
            val tryUrls = (listOf(rawPage) + domains.map { "$it$pagePath" }).distinct().take(4)
            for (candUrl in tryUrls) {
                val html = safeGetText(
                    candUrl,
                    mapOf("Referer" to "$workingDom/"),
                    timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L),
                    retries = 1,
                    sourceTag = "hdhub4u",
                    useCloudflareBypass = true
                ).orEmpty()
                if (html.isNotBlank() && (html.contains("hubcloud", true) || html.contains("gdflix", true) || html.contains("data-wpel-link", true) || html.contains("hblinks", true))) {
                    detailHtml = html
                    finalPageUrl = candUrl
                    runCatching { URI(candUrl).let { "${it.scheme}://${it.host}" } }.getOrNull()?.let {
                        MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "hdhub4u", it)
                    }
                    break
                }
            }
            if (detailHtml.isBlank()) continue
            val parsed = Jsoup.parse(detailHtml, finalPageUrl)
            val extLinks = parsed.select("div.mod a[data-wpel-link=external], main a[href], div.page-body a[href]")
                .map { it.attr("href").trim() }
                .filter { href ->
                    href.startsWith("http") && (isDirectOrExtractorHost(href) || isIntermediateWrapperHost(href))
                }.distinct().take(5)
            supervisorScope {
                extLinks.map { href ->
                    async(Dispatchers.IO) {
                        withTimeoutOrNull(12_000L) {
                            resolveIntermediateHostPage("HDHub4u", "Mirror", href, finalPageUrl, lc, emitSub, emitLink)
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private suspend fun fetchFromGenericMirrorSite(
        key: String,
        displayTag: String,
        searchPaths: List<String>,
        lc: LinkContext,
        emitSub: (SubtitleFile) -> Unit,
        emitLink: (ExtractorLink) -> Unit
    ) {
        val queries = searchTitleVariants(lc)
        if (queries.isEmpty()) return
        val sStart = System.currentTimeMillis()
        val geminiSite = key in setOf("4khdhub", "uhdmovies", "cinevood", "movies4u")
        // 4KHDHub is a fixed-main-url provider. Never inject a stale Gemini or
        // discovered mirror into its candidate list.
        val synced = if (geminiSite && !key.equals("4khdhub", true)) MovieFoxMirrorDomains.get(key) else null
        val csDom = getCsDynamicUrl(key, "").substringBefore("?").removeSuffix("/").takeIf { it.startsWith("http") }
        val fbDom = getFirebaseDomain(key)?.removeSuffix("/")
        val known = MovieFoxSettingsDialog.getAllCandidateDomains(ctxOrNull(), key, listOfNotNull(csDom, fbDom))
        val domains = (known.take(1) + listOfNotNull(synced) + known.drop(1)).distinct().take(6)

        for (dom in domains) {
            var matchHref: String? = null
            var domainResponded = false
            for (qText in queries) {
                val q = safeEncode(qText)
                if (key == "cinevood" && URI(dom).host == "cinevood.net") {
                    for (page in 1..2) {
                        val raw = safeGetText("$dom/search.php?q=$q&page=$page", mapOf("Referer" to "$dom/search.html?q=$q"),
                            timeoutSec = lc.reqTimeoutSec.coerceAtMost(8L), retries = 1, sourceTag = key, useCloudflareBypass = true)
                        val json = raw?.let { runCatching { JSONObject(it) }.getOrNull() }
                        val hit = jsonObjects(json?.optJSONArray("hits")).mapNotNull { it.optJSONObject("document") }.firstOrNull {
                            val categories = it.optJSONArray("category")?.toString().orEmpty()
                            it.optString("post_type") == "post" && !Regex("(?i)18\\+ Adult|XXX|Trailer").containsMatchIn(categories) &&
                                titleMatchesCandidate(it.optString("post_title"), lc.pageTitle)
                        }
                        if (hit != null) { matchHref = normalizeUrl(hit.optString("permalink"), dom); break }
                    }
                    if (!matchHref.isNullOrBlank()) break
                }
                for (pathFmt in searchPaths) {
                    val sUrl = "$dom${pathFmt.replace("{q}", q)}"
                    val sHtml = safeGetText(
                        sUrl,
                        mapOf("Referer" to "$dom/"),
                        timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
                        retries = 1,
                        sourceTag = key,
                        useCloudflareBypass = true
                    ).orEmpty()
                    if (sHtml.isBlank()) continue
                    domainResponded = true
                    val sDoc = Jsoup.parse(sHtml, dom)
                    val cards = sDoc.select(
                        "div.card-grid a[href], a.card[href], article h3 a, article h2 a, article > a, " +
                            "div > article > a, a[rel=bookmark], div.latest-movies a[href], div.post-cards a[href], " +
                            "figure a[href], h2.entry-title a, h3.entry-title a, h2 a[href], h3 a[href], " +
                            ".entry-title a[href], .post-title a[href], .td-module-title a[href], " +
                            ".listing-item a[href], a[href*='/episode/'], a[href*='video-episode'], " +
                            "a.pdf-vtitle[href], article.pdf-vcard[data-href]"
                    )
                    matchHref = cards.firstOrNull { el ->
                        val t = el.attr("title").ifBlank { el.selectFirst("img")?.attr("alt").orEmpty() }.ifBlank { el.text() }
                        val href = el.attr("href").ifBlank { el.attr("data-href") }
                        href.isNotBlank() && titleMatchesCandidate(t, lc.pageTitle) &&
                            (!lc.isTv || !t.contains("Season", true) || Regex("""(?i)(?:Season|S)\s*0*${lc.season}\b""").containsMatchIn(t))
                    }?.let { it.attr("href").ifBlank { it.attr("data-href") } }?.let { normalizeUrl(it, dom) }
                        ?: (if (geminiSite) null else cards.firstOrNull { el ->
                            val t = el.attr("title").ifBlank { el.selectFirst("img")?.attr("alt").orEmpty() }.ifBlank { el.text() }
                            el.attr("href").ifBlank { el.attr("data-href") }.isNotBlank() && titleMatchesCandidate(t, lc.pageTitle)
                        })?.let { it.attr("href").ifBlank { it.attr("data-href") } }?.let { normalizeUrl(it, dom) }
                    if (!matchHref.isNullOrBlank()) break
                }
                if (!matchHref.isNullOrBlank()) break
            }
            if (matchHref.isNullOrBlank()) {
                if (domainResponded && key !in setOf("cinevood", "desiserials", "yodesitv")) return // Site is live, just doesn't have this title; don't hammer dead fallback mirrors!
                continue
            }
            MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), key, dom)
            MovieFoxSettingsDialog.logSearch(key, lc.searchQueryTitle, 1, System.currentTimeMillis() - sStart, dom)

            val pHtml = safeGetText(
                matchHref,
                mapOf("Referer" to "$dom/"),
                timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L),
                retries = 1,
                sourceTag = key,
                useCloudflareBypass = true
            ).orEmpty()
            // Search pages and detail pages can be served by different edges.
            // If the detail request fails, continue with the next mirror instead
            // of abandoning the whole provider after a successful search hit.
            if (pHtml.isBlank()) continue
            val pDoc = Jsoup.parse(pHtml, matchHref)

            if (geminiSite) {
                val links = geminiDownloadLinks(pDoc, matchHref, lc)
                if (links.isEmpty()) continue
                for ((label, href) in links.take(8)) {
                    withTimeoutOrNull(12_000L) {
                        val selectedEpisode = lc.isTv && Regex("""(?i)(?:\bs\d+\s*e|\bepisode[\s-]*|\bep[\s-]*|\be)0*${lc.episode}\b""").containsMatchIn(label)
                        try { resolveGeminiLink(displayTag, label, href, matchHref, if (selectedEpisode) lc.copy(isTv = false) else lc, emitSub, emitLink)
                        } catch (e: CancellationException) { throw e
                        } catch (e: Exception) { MovieFoxSettingsDialog.logSiteError(key, href, e, "RESOLVE") }
                    }
                }
                return
            }

            // Collect direct hosts, archive wrappers, iframes and inline media.
            // Several of the newer sites do not expose a normal download anchor:
            // they put the player in an external iframe or a data-* attribute.
            // The old `a[href]`-only parser therefore returned a successful search
            // page but zero playback links.
            val candidateLinks = pDoc.select(
                "a[href], iframe[src], iframe[data-src], video[src], video source[src], " +
                    "source[src], [data-src], [data-url], [data-embed], [data-video]"
            ).mapNotNull { el ->
                val txt = el.text().trim()
                if (txt.contains("Zip", true) || txt.contains("Batch", true)) return@mapNotNull null
                val rawHref = listOf("href", "data-src", "src", "data-url", "data-embed", "data-video")
                    .firstNotNullOfOrNull { attr -> el.attr(attr).trim().takeIf { it.isNotBlank() } }
                    ?: return@mapNotNull null
                val href = normalizeUrl(rawHref, matchHref)
                if (!href.startsWith("http") || href == matchHref || isJunkCandidateUrl(href)) return@mapNotNull null
                val isFrameOrMedia = el.tagName().equals("iframe", true) ||
                    el.tagName().equals("video", true) || el.tagName().equals("source", true)
                val sameOrigin = runCatching {
                    URI(href).host.equals(URI(dom).host, true)
                }.getOrDefault(true)
                val likelyPlayerAnchor = Regex("(?i)(watch|play|stream|player|embed|episode|server|online)").containsMatchIn("$txt $href")
                val accepted = isDirectOrExtractorHost(href) || isIntermediateWrapperHost(href) ||
                    href.contains(".m3u8", true) || href.contains(".mp4", true) || href.contains(".mpd", true) ||
                    (isFrameOrMedia && !sameOrigin) || (!sameOrigin && likelyPlayerAnchor)
                if (accepted) txt to href else null
            }.distinctBy { it.second }

            // Some players publish a direct HLS/DASH URL only inside a script.
            // Emit those before trying wrapper extractors so playback can start
            // even when the page has no visible server button.
            val inlineMedia = Regex(
                """https?://[^"'\s<>\\]+(?:\.m3u8|\.mp4|\.mpd)(?:\?[^"'\s<>\\]*)?""",
                RegexOption.IGNORE_CASE
            ).findAll(pHtml).map { it.value.replace("\\/", "/") }.distinct().take(6).toList()
            if (inlineMedia.isNotEmpty()) {
                inlineMedia.forEach { media ->
                    dispatchEmbedOrDirect(displayTag, "Direct", media, matchHref, lc, emitSub, emitLink)
                }
                return
            }

            val seasonFiltered = if (lc.isTv) {
                candidateLinks.filter { (txt, _) ->
                    val m = Regex("""(?i)(?:Season|S)\s*0*(\d+)""").find(txt)
                    m == null || m.groupValues[1].toIntOrNull() == lc.season
                }.ifEmpty { candidateLinks }
            } else candidateLinks

            val directOnes = seasonFiltered.filter { isDirectOrExtractorHost(it.second) }.take(4)
            val wrapperOnes = seasonFiltered.filterNot { isDirectOrExtractorHost(it.second) }.take(3)
            val finalBatch = (directOnes + wrapperOnes).distinctBy { it.second }.take(5)
            if (finalBatch.isEmpty()) continue

            supervisorScope {
                finalBatch.map { (txt, href) ->
                    async(Dispatchers.IO) {
                        withTimeoutOrNull(12_000L) {
                            resolveIntermediateHostPage(displayTag, txt.ifBlank { "Mirror" }.take(24), href, matchHref, lc, emitSub, emitLink)
                        }
                    }
                }.awaitAll()
            }
            // Keep trying a second mirror when this page had no usable link.
            // A successful resolver task will emit links and the outer provider
            // timeout will stop remaining work naturally.
            return
        }
    }

    private suspend fun fetchFrom4kHdHub(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) =
        fetchFromGenericMirrorSite("4khdhub", "4KHDHub", listOf("/?s={q}"), lc, emitSub, emitLink)

    private suspend fun fetchFromMovies4u(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) =
        fetchFromGenericMirrorSite("movies4u", "Movies4u", listOf("/?s={q}"), lc, emitSub, emitLink)

    private suspend fun fetchFromUhdMovies(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) =
        fetchFromGenericMirrorSite("uhdmovies", "UHDMovies", listOf("/search/{q}", "/?s={q}"), lc, emitSub, emitLink)

    private suspend fun fetchFromMoviesMod(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) =
        fetchFromGenericMirrorSite("moviesmod", "MoviesMod", listOf("/search/{q}", "/?s={q}"), lc, emitSub, emitLink)

    private suspend fun fetchFromMoviesDrive(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        if (lc.imdbId.isBlank() && lc.searchQueryTitle.isBlank()) return
        val sStart = System.currentTimeMillis()
        val csDom = getCsDynamicUrl("moviesdrive", "").removeSuffix("/").takeIf { it.startsWith("http") }
        val fbDom = getFirebaseDomain("moviesdrive")?.removeSuffix("/")
        val domains = MovieFoxSettingsDialog.getAllCandidateDomains(ctxOrNull(), "moviesdrive", listOfNotNull(csDom, fbDom)).take(4)

        for (dom in domains) {
            val q = lc.imdbId.ifBlank { lc.searchQueryTitle }
            val mdJson = safeGetText(
                "$dom/search.php?q=${safeEncode(q)}",
                mapOf("Referer" to "$dom/"),
                timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
                retries = 1,
                sourceTag = "moviesdrive",
                useCloudflareBypass = true
            ).orEmpty()
            val hits = runCatching { JSONObject(mdJson).optJSONArray("hits") }.getOrNull()
            val matchedUrls = linkedSetOf<String>()
            if (hits != null) {
                for (i in 0 until hits.length().coerceAtMost(4)) {
                    val dObj = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                    val hitImdb = dObj.optString("imdb_id")
                    val postTitle = dObj.optString("post_title")
                    if ((lc.imdbId.isNotBlank() && hitImdb == lc.imdbId) || titleMatchesCandidate(postTitle, lc.pageTitle)) {
                        val perm = dObj.optString("permalink", "").trim()
                        if (perm.isNotBlank()) matchedUrls.add(normalizeUrl(perm, dom))
                    }
                }
            }
            if (matchedUrls.isEmpty()) {
                if (hits != null) return // Live domain, just 0 matches
                continue
            }
            MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "moviesdrive", dom)
            MovieFoxSettingsDialog.logSearch("moviesdrive", lc.searchQueryTitle, matchedUrls.size, System.currentTimeMillis() - sStart, dom)

            for (itemUrl in matchedUrls.take(2)) {
                val html = safeGetText(
                    itemUrl,
                    mapOf("Referer" to "$dom/"),
                    timeoutSec = lc.reqTimeoutSec.coerceAtMost(12L),
                    retries = 1,
                    sourceTag = "moviesdrive",
                    useCloudflareBypass = true
                ).orEmpty()
                if (html.isBlank()) continue
                val doc = Jsoup.parse(html, itemUrl)
                val allTargets = doc.select("a[href]")
                    .filter { a -> !a.text().contains("Zip", true) && !a.text().contains("Batch", true) }
                    .map { a -> a.text().trim() to a.attr("href").trim() }
                    .filter { (_, href) ->
                        href.startsWith("http") && (isDirectOrExtractorHost(href) || isIntermediateWrapperHost(href))
                    }
                    .distinctBy { it.second }

                val filteredTargets = if (lc.isTv) {
                    allTargets.filter { (txt, _) ->
                        val m = Regex("""(?i)(?:Season|S)\s*0*(\d+)""").find(txt)
                        m == null || m.groupValues[1].toIntOrNull() == lc.season
                    }.ifEmpty { allTargets }
                } else allTargets

                supervisorScope {
                    filteredTargets.take(4).map { (txt, href) ->
                        async(Dispatchers.IO) {
                            withTimeoutOrNull(12_000L) {
                                resolveIntermediateHostPage("MoviesDrive", txt.ifBlank { "Drive" }.take(24), href, itemUrl, lc, emitSub, emitLink)
                            }
                        }
                    }.awaitAll()
                }
            }
            return
        }
    }

    private suspend fun fetchFromKisskh(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        if (lc.searchQueryTitle.isBlank()) return
        val domains = MovieFoxSettingsDialog.getAllCandidateDomains(ctxOrNull(), "kisskh", listOf(csKisskhApi)).take(2)
        for (dom in domains) {
            val khRaw = safeGetText(
                "$dom/api/DramaList/Search?q=${safeEncode(lc.searchQueryTitle)}&type=${if (lc.isTv) 1 else 2}",
                mapOf("Referer" to "$dom/"),
                timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
                retries = 1,
                sourceTag = "kisskh"
            ).orEmpty()
            val khArr = runCatching { JSONArray(khRaw) }.getOrNull() ?: continue
            MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "kisskh", dom)
            if (khArr.length() == 0) return // Server is alive, just doesn't have this title!
            for (i in 0 until khArr.length().coerceAtMost(3)) {
                val obj = khArr.optJSONObject(i) ?: continue
                if (!titleMatchesCandidate(obj.optString("title", ""), lc.pageTitle)) continue
                val dramaId = obj.optInt("id", 0)
                if (dramaId <= 0) continue
                val detailRaw = safeGetText("$dom/api/DramaList/Drama/$dramaId?isq=false", mapOf("Referer" to "$dom/"), timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "kisskh").orEmpty()
                val eps = runCatching { JSONObject(detailRaw).optJSONArray("episodes") }.getOrNull() ?: continue
                var targetEpId = 0
                for (e in 0 until eps.length()) {
                    val epObj = eps.optJSONObject(e) ?: continue
                    if (!lc.isTv || epObj.optInt("number", 1) == lc.episode) {
                        targetEpId = epObj.optInt("id", 0)
                        break
                    }
                }
                if (targetEpId > 0) {
                    val vidKeyRaw = safeGetText("$csMultiDecryptApi/enc-kisskh?text=$targetEpId&type=vid", timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "kisskh").orEmpty()
                    val vidKey = runCatching { JSONObject(vidKeyRaw).optString("result", "") }.getOrNull().orEmpty()
                    if (vidKey.isNotBlank()) {
                        val srcRaw = safeGetText("$dom/api/DramaList/Episode/$targetEpId.png?err=false&ts=&time=&kkey=$vidKey", mapOf("Referer" to "$dom/"), timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "kisskh").orEmpty()
                        val srcObj = runCatching { JSONObject(srcRaw) }.getOrNull()
                        listOfNotNull(srcObj?.optString("Video"), srcObj?.optString("ThirdParty")).filter { it.startsWith("http") }.forEach { vUrl ->
                            dispatchEmbedOrDirect("KissKH", "Asian", vUrl, "$dom/", lc, emitSub, emitLink)
                        }
                    }
                }
                return
            }
            return
        }
    }

    private suspend fun fetchFromAnimeSalt(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val slug = slugify(lc.searchQueryTitle).orEmpty()
        if (slug.isBlank()) return
        val dynDom = getCsDynamicUrl("animesalt", csAnimesaltApi)
        val domains = MovieFoxSettingsDialog.getAllCandidateDomains(ctxOrNull(), "animesalt", listOf(dynDom)).take(2)
        for (saltApi in domains) {
            val saltUrl = if (!lc.isTv) "$saltApi/movies/$slug/" else "$saltApi/episode/$slug-${lc.season}x${lc.episode}/"
            val saltHtml = safeGetText(saltUrl, mapOf("Referer" to "$saltApi/"), timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "animesalt").orEmpty()
            if (saltHtml.isBlank()) continue
            MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "animesalt", saltApi)
            Regex("""src="(https://as-cdn\d+\.top/video/([a-f0-9]+))\"""").find(saltHtml)?.let { m ->
                val pUrl = m.groupValues[1]
                val hash = m.groupValues[2]
                val cdn = pUrl.substringBefore("/video/")
                val postRes = runCatching {
                    app.post(
                        "$cdn/player/index.php?data=$hash&do=getVideo",
                        data = mapOf("hash" to hash, "r" to "$saltApi/"),
                        headers = mapOf("Referer" to "$saltApi/", "Origin" to cdn, "X-Requested-With" to "XMLHttpRequest"),
                        timeout = lc.reqTimeoutSec.coerceAtMost(10L)
                    ).text
                }.getOrNull().orEmpty()
                val vObj = runCatching { JSONObject(postRes) }.getOrNull()
                val m3u8 = vObj?.optString("videoSource")?.takeIf { it.isNotBlank() } ?: vObj?.optString("securedLink").orEmpty()
                if (m3u8.startsWith("http")) {
                    dispatchEmbedOrDirect("AnimeSalt", "Multi", m3u8, "$saltApi/", lc, emitSub, emitLink)
                    return
                }
            }
            return
        }
    }

    private suspend fun fetchFromToonStream(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val slug = slugify(lc.searchQueryTitle).orEmpty()
        if (slug.isBlank()) return
        val dynDom = getCsDynamicUrl("toonstream", csToonstreamApi)
        val domains = MovieFoxSettingsDialog.getAllCandidateDomains(ctxOrNull(), "toonstream", listOf(dynDom)).take(3)
        for (toonApi in domains) {
            val toonUrl = if (!lc.isTv) "$toonApi/movies/$slug/" else "$toonApi/episode/$slug-${lc.season}x${lc.episode}/"
            val toonHtml = safeGetText(toonUrl, mapOf("Referer" to toonApi), timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "toonstream", useCloudflareBypass = true).orEmpty()
            if (toonHtml.isBlank()) continue
            MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "toonstream", toonApi)
            val tDoc = Jsoup.parse(toonHtml, toonUrl)
            tDoc.select("div.video > iframe").map { it.attr("data-src").ifBlank { it.attr("src") } }.filter { it.isNotBlank() }.take(2).forEach { iUrl ->
                val subHtml = safeGetText(normalizeUrl(iUrl, toonApi), timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L), retries = 1, sourceTag = "toonstream").orEmpty()
                Jsoup.parse(subHtml).select("div.Video > iframe").map { it.attr("src") }.filter { it.startsWith("http") }.forEach { emb ->
                    dispatchEmbedOrDirect("ToonStream", "Toon", emb, "$toonApi/", lc, emitSub, emitLink)
                }
            }
            return
        }
    }

    // =========================================================================
    // SHOWBOX ULTRA & VIDSRC PRO (Fast Multi-Mirror Direct Resolvers)
    // =========================================================================
    private suspend fun fetchFromShowbox(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val tmdb = lc.candidateIds.firstOrNull()?.toIntOrNull()
        if (tmdb == null && lc.imdbId.isBlank()) return
        val sStart = System.currentTimeMillis()
        val idParam = lc.imdbId.ifBlank { tmdb.toString() }
        val mediaType = if (lc.isTv) "tv" else "movie"
        val apiEndpoints = listOfNotNull(
            if (lc.isTv) "https://febapi.nuvioapp.space/api/media/tv/$idParam/season/${lc.season}/episode/${lc.episode}"
            else "https://febapi.nuvioapp.space/api/media/movie/$idParam",
            if (tmdb != null && lc.isTv) "https://febapi.nuvioapp.space/api/media/tv/$tmdb/season/${lc.season}/episode/${lc.episode}"
            else if (tmdb != null) "https://febapi.nuvioapp.space/api/media/movie/$tmdb" else null
        ).distinct()

        for (epUrl in apiEndpoints) {
            val debridTok = ctxOrNull()?.let { MovieFoxSettingsDialog.getDebridToken(it) }.orEmpty()
            val showboxHdrs = buildMap {
                put("Accept", "application/json")
                put("Referer", "https://www.showbox.media/")
                if (debridTok.isNotBlank()) {
                    put("Cookie", if (debridTok.contains("=")) debridTok else "ui=$debridTok")
                }
            }
            val raw = safeGetText(
                epUrl,
                showboxHdrs,
                timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
                retries = 1,
                sourceTag = "showbox"
            ).orEmpty()
            if (raw.isBlank() || !raw.trimStart().startsWith("{")) continue
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            val foundAny = AtomicBoolean(false)

            val versions = root.optJSONArray("versions") ?: root.optJSONObject("data")?.optJSONArray("versions")
            if (versions != null) {
                for (i in 0 until versions.length().coerceAtMost(12)) {
                    val vObj = versions.optJSONObject(i) ?: continue
                    val vName = vObj.optString("name", "ShowBox").take(36)
                    val vLangRaw = listOf(
                        vName,
                        vObj.optString("lang"),
                        vObj.optString("language"),
                        vObj.optString("audio"),
                        vObj.optString("dub")
                    ).filter { it.isNotBlank() }.joinToString(" ")
                    val vLangCodes = vLangRaw.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage).distinct()
                    val vLangSuffix = audioLanguageText(vLangCodes)
                        .takeIf { it.isNotBlank() && !vName.contains(it, true) }
                        ?.let { " • $it" }.orEmpty()
                    val linksObj = vObj.optJSONObject("links")
                    linksObj?.keys()?.forEach { qKey ->
                        val streamUrl = linksObj.optString(qKey, "").trim()
                        if (streamUrl.startsWith("http")) {
                            foundAny.set(true)
                            val qVal = getQualityFromName(qKey).takeIf { it > 0 } ?: Qualities.P1080.value
                            dispatchEmbedOrDirect("ShowBox", "$vName $qKey$vLangSuffix", streamUrl, "https://www.showbox.media/", lc, emitSub, emitLink, qVal)
                        }
                    }
                    val directUrl = vObj.optString("url", "").trim()
                    if (directUrl.startsWith("http")) {
                        foundAny.set(true)
                        val qVal = getQualityFromName(vName).takeIf { it > 0 } ?: Qualities.P1080.value
                        dispatchEmbedOrDirect("ShowBox", "$vName$vLangSuffix", directUrl, "https://www.showbox.media/", lc, emitSub, emitLink, qVal)
                    }
                }
            }

            val streamsArr = root.optJSONArray("streams") ?: root.optJSONArray("sources")
            if (streamsArr != null) {
                for (i in 0 until streamsArr.length().coerceAtMost(12)) {
                    val sObj = streamsArr.optJSONObject(i) ?: continue
                    val u = sObj.optString("url", "").trim()
                    if (u.startsWith("http")) {
                        foundAny.set(true)
                        val lbl = sObj.optString("quality").ifBlank { sObj.optString("title", "HD") }
                        val sLangRaw = listOf(
                            lbl,
                            sObj.optString("lang"),
                            sObj.optString("language"),
                            sObj.optString("audio")
                        ).filter { it.isNotBlank() }.joinToString(" ")
                        val sLangCodes = sLangRaw.split(Regex("[^A-Za-z]+")).mapNotNull(::normalizeAudioLanguage).distinct()
                        val sLangSuffix = audioLanguageText(sLangCodes)
                            .takeIf { it.isNotBlank() && !lbl.contains(it, true) }
                            ?.let { " • $it" }.orEmpty()
                        val qVal = getQualityFromName(lbl).takeIf { it > 0 } ?: Qualities.P1080.value
                        dispatchEmbedOrDirect("ShowBox", "$lbl$sLangSuffix", u, "https://www.showbox.media/", lc, emitSub, emitLink, qVal)
                    }
                }
            }
            if (foundAny.get()) {
                MovieFoxSettingsDialog.logSearch("showbox", lc.searchQueryTitle, 1, System.currentTimeMillis() - sStart)
                return
            }
        }
    }

    private suspend fun fetchFromVidsrc(lc: LinkContext, emitSub: (SubtitleFile) -> Unit, emitLink: (ExtractorLink) -> Unit) {
        val idParam = lc.candidateIds.firstOrNull()?.takeIf { it.isNotBlank() } ?: lc.imdbId.takeIf { it.isNotBlank() } ?: return
        val domains = MovieFoxSettingsDialog.getAllCandidateDomains(
            ctxOrNull(), "vidsrc", listOf("https://vidsrc.cc", "https://vidsrc.xyz", "https://vidsrc.me")
        ).take(3)

        for (dom in domains) {
            val embedUrl = when {
                dom.contains("vidsrc.cc") -> if (lc.isTv) "$dom/v2/embed/tv/$idParam/${lc.season}/${lc.episode}" else "$dom/v2/embed/movie/$idParam"
                else -> if (lc.isTv) "$dom/embed/tv/$idParam/${lc.season}-${lc.episode}" else "$dom/embed/movie/$idParam"
            }
            val html = safeGetText(
                embedUrl,
                mapOf("Referer" to "$dom/", "User-Agent" to effectiveUa),
                timeoutSec = lc.reqTimeoutSec.coerceAtMost(10L),
                retries = 1,
                sourceTag = "vidsrc"
            ).orEmpty()
            if (html.isBlank()) continue
            MovieFoxSettingsDialog.updateActiveDomain(ctxOrNull(), "vidsrc", dom)

            var found = false
            // 1. Direct m3u8 / mp4 sources in embed HTML
            Regex("""https?://[^"'\s<>\\]+\.(?:m3u8|mp4)[^"'\s<>\\]*""").findAll(html).take(4).forEach { m ->
                val clean = m.value.replace("\\/", "/")
                if (!isJunkCandidateUrl(clean)) {
                    found = true
                    dispatchEmbedOrDirect("VidSrc", "Direct HLS", clean, "$dom/", lc, emitSub, emitLink, Qualities.P1080.value)
                }
            }

            // 2. Nested iframe player resolution
            val doc = Jsoup.parse(html, embedUrl)
            val nestedIframes = doc.select("iframe[src], iframe[data-src]").mapNotNull { el ->
                val s = el.attr("data-src").ifBlank { el.attr("src") }.trim()
                if (s.isNotBlank() && !s.startsWith("about:")) normalizeUrl(s, dom) else null
            }.distinct().take(3)

            for (iUrl in nestedIframes) {
                val iHtml = safeGetText(iUrl, mapOf("Referer" to embedUrl), timeoutSec = lc.reqTimeoutSec.coerceAtMost(9L), retries = 1, sourceTag = "vidsrc").orEmpty()
                Regex("""https?://[^"'\s<>\\]+\.(?:m3u8|mp4)[^"'\s<>\\]*""").findAll(iHtml).take(3).forEach { m ->
                    val clean = m.value.replace("\\/", "/")
                    if (!isJunkCandidateUrl(clean)) {
                        found = true
                        dispatchEmbedOrDirect("VidSrc", "Mirror HLS", clean, iUrl, lc, emitSub, emitLink, Qualities.P1080.value)
                    }
                }
                if (!found) {
                    dispatchEmbedOrDirect("VidSrc", "Embed", iUrl, embedUrl, lc, emitSub, emitLink)
                }
            }
            if (found) return
        }
    }

    private suspend fun fetchFromCsSubtitles(lc: LinkContext, emitSub: (SubtitleFile) -> Unit) {
        if (lc.imdbId.isBlank()) return
        val wyzieKey = ctxOrNull()?.let { MovieFoxSettingsDialog.getWyzieApiKey(it) }.orEmpty()
        val keyPart = if (wyzieKey.isNotBlank()) "&key=${safeEncode(wyzieKey)}" else ""
        val subUrl = if (lc.isTv) {
            "$csWyzieSubsApi/search?id=${lc.imdbId}&season=${lc.season}&episode=${lc.episode}&source=all$keyPart"
        } else {
            "$csWyzieSubsApi/search?id=${lc.imdbId}&source=all$keyPart"
        }
        val raw = safeGetText(subUrl, timeoutSec = lc.reqTimeoutSec, retries = 1, sourceTag = "subtitles").orEmpty()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        for (i in 0 until arr.length().coerceAtMost(25)) {
            val item = arr.optJSONObject(i) ?: continue
            val u = item.optString("url", "")
            val lang = item.optString("display").ifBlank { item.optString("language", "Sub") }
            if (u.startsWith("http")) emitSub(newSubtitleFile("WYZIE • $lang", u))
        }
    }

    private fun isCamOrTsRip(text: String): Boolean =
        Regex("""(?i)\b(hdcam|camrip|cam|hdts|telesync|telecine|tsrip|predvd|dvdscr|screener|wp|workprint)\b""").containsMatchIn(text)

    private fun exceedsMaxFileSizeGb(text: String, maxGb: Int): Boolean {
        if (maxGb <= 0) return false
        val m = Regex("""(?i)\b(\d+(?:\.\d+)?)\s*(GB|MB)\b""").find(text) ?: return false
        val num = m.groupValues[1].toDoubleOrNull() ?: return false
        val gb = if (m.groupValues[2].equals("MB", true)) num / 1024.0 else num
        return gb > maxGb.toDouble()
    }

    // =========================================================================
    // LOAD LINKS: All Working Servers + Auto-Mirror + Link Formatting
    // =========================================================================
    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val loadStartMs = System.currentTimeMillis()
        return try {
            if (data.isBlank()) return false
            val ctx = ctxOrNull()
            MovieFoxSettingsDialog.bindContext(ctx)
            val langFilter = activeLanguageFilter()
            val linkStyle = ctx?.let { MovieFoxSettingsDialog.getLinkAppearanceStyle(it) } ?: "Neon Emoji"
            val skipSdhSubs = ctx?.let { MovieFoxSettingsDialog.isSkipSdhSubs(it) } ?: false
            val useSubCache = ctx?.let { MovieFoxSettingsDialog.isSubSessionCache(it) } ?: true
            val lowBufferMode = ctx?.let { MovieFoxSettingsDialog.isLowBufferMode(it) } ?: true
            val showAllAudio = ctx?.let { MovieFoxSettingsDialog.isShowAllAudio(it) } ?: true
            val titleMatchAudio = ctx?.let { MovieFoxSettingsDialog.isTitleMatchAudio(it) } ?: true
            val hideCam = ctx?.let { MovieFoxSettingsDialog.isHideCam(it) } ?: false
            val maxFileSizeGb = ctx?.let { MovieFoxSettingsDialog.getMaxFileSizeGb(it) } ?: 0
            val reqTimeoutSec = currentTimeoutSec(25L)

            var rawPageUrl = data
            var pageTitle = ""
            var tmdbId: String? = null
            var imdbId = ""
            var origLang = ""
            var isTv = false
            var season = 1
            var episode = 1

            if (data.trimStart().startsWith("{")) {
                val parsedObj = runCatching { JSONObject(data) }.onFailure {
                    MovieFoxSettingsDialog.logParsing("loadLinks", data.take(80), "DATA_JSON", it)
                }.getOrNull()
                if (parsedObj != null) {
                    // Instant Indian Live TV playback
                    if (parsedObj.optBoolean("isLive", false)) {
                        val liveUrl = parsedObj.safeStr("streamUrl")
                        val liveTitle = parsedObj.safeStr("title", "Indian Live TV")
                        if (liveUrl.startsWith("http")) {
                            callback(
                                newExtractorLink(
                                    source = "Indian Live TV",
                                    name = "$liveTitle [LIVE HLS]",
                                    url = liveUrl,
                                    type = ExtractorLinkType.M3U8
                                ) {
                                    this.referer = ""
                                    this.quality = Qualities.P720.value
                                    this.headers = mapOf("User-Agent" to effectiveUa)
                                }
                            )
                            MovieFoxSettingsDialog.logLoadLink("LiveTV", liveTitle, 1, System.currentTimeMillis() - loadStartMs)
                            return true
                        }
                        return false
                    }

                    rawPageUrl = parsedObj.safeStr("url", data)
                    pageTitle = cleanDisplayTitle(parsedObj.safeStr("title"))
                    tmdbId = parsedObj.safeStr("tmdbId").takeIf { it.isNotBlank() }
                    imdbId = parsedObj.safeStr("imdbId")
                    origLang = parsedObj.safeStr("origLang").lowercase(Locale.US)
                    isTv = parsedObj.optBoolean("isTv", false)
                    season = parsedObj.optInt("season", 1).coerceAtLeast(1)
                    episode = parsedObj.optInt("episode", 1).coerceAtLeast(1)
                }
            }

            val cleanPageUrl = rawPageUrl.substringBefore("?")
            val urlId = extractSeriesId(cleanPageUrl)
            val candidateIds = listOfNotNull(tmdbId, urlId).distinct()
            val watchUrl = if (candidateIds.isNotEmpty()) {
                if (isTv) "$mainUrl/watch/tv-${candidateIds.first()}?s=$season&e=$episode"
                else "$mainUrl/watch/movie-${candidateIds.first()}"
            } else {
                cleanPageUrl
            }

            val lc = LinkContext(
                pageTitle = pageTitle,
                searchQueryTitle = cleanSearchTitle(pageTitle).ifBlank { pageTitle },
                isTv = isTv,
                season = season,
                episode = episode,
                imdbId = imdbId,
                candidateIds = candidateIds,
                watchUrl = watchUrl,
                baseHeaders = directHeaders(mainUrl, mapOf("Referer" to watchUrl)),
                reqTimeoutSec = reqTimeoutSec,
                downloadOnly = ctx?.let { MovieFoxSettingsDialog.isDownloadOnly(it) } ?: false,
                langFilter = langFilter,
                origLang = origLang,
                showAllAudio = showAllAudio,
                titleMatchAudio = titleMatchAudio,
                hideCam = hideCam,
                maxFileSizeGb = maxFileSizeGb,
                linkStyle = linkStyle,
                skipSdhSubs = skipSdhSubs,
                allow4k = ctx?.let { MovieFoxSettingsDialog.isQuality4kEnabled(it) } ?: true,
                allow1080 = ctx?.let { MovieFoxSettingsDialog.isQuality1080Enabled(it) } ?: true,
                allow720 = ctx?.let { MovieFoxSettingsDialog.isQuality720Enabled(it) } ?: true,
                allow480 = ctx?.let { MovieFoxSettingsDialog.isQuality480Enabled(it) } ?: true,
                seenUrls = ConcurrentHashMap.newKeySet()
            )

            val importedMetadataLock = kotlinx.coroutines.sync.Mutex()
            var importedMetadata: JSONObject? = null
            var enrichedRequest: MovieFoxCs3Bridge.Request? = null
            suspend fun importedRequest(): MovieFoxCs3Bridge.Request {
                importedMetadataLock.lock()
                try {
                    if (importedMetadata == null) {
                        val id = candidateIds.firstOrNull { it.toIntOrNull() != null }
                        val raw = if (id == null) null else safeGetText(
                            "$tmdbBaseUrl/${if (isTv) "tv" else "movie"}/$id?api_key=$tmdbApiKey&append_to_response=external_ids",
                            timeoutSec = 8L, retries = 0, sourceTag = "TMDB")
                        importedMetadata = runCatching { JSONObject(raw.orEmpty()) }.getOrElse { JSONObject() }
                    }
                    if (enrichedRequest == null) enrichedRequest = MovieFoxCs3Bridge.enrich(
                        MovieFoxCs3Bridge.Request.from(importedMetadata!!, pageTitle, candidateIds.firstOrNull()?.toIntOrNull(),
                            imdbId, isTv, season, episode, rawPageUrl.contains("/anime", true)))
                    return enrichedRequest!!
                } finally { importedMetadataLock.unlock() }
            }

            val emitLock = Any()
            val subLock = Any()
            val seenSubUrls = ConcurrentHashMap.newKeySet<String>()
            val foundFlag = AtomicBoolean(false)
            val totalEmitted = AtomicInteger(0)
            val firstLinkElapsedMs = AtomicLong(-1L)
            val timedOutProviders = AtomicInteger(0)
            val serverHitsMap = ConcurrentHashMap<String, Int>()
            // Keep codec-risky links separate. With Prefer H.264 enabled they
            // must not reach the host ExoPlayer: that is exactly where the
            // reported MediaCodec 4001 occurs. Users who deliberately want
            // HEVC/MKV can turn Prefer H.264 off and use MX/VLC.
            val deferredHevc = CopyOnWriteArrayList<ExtractorLink>()

            val subCacheKey = "${imdbId.ifBlank { normalizeTitleKey(pageTitle) }}_${if (isTv) "${season}x$episode" else "movie"}"
            if (useSubCache) {
                subtitleSessionCache[subCacheKey]?.forEach { cachedSub ->
                    if ((!lc.skipSdhSubs || !isSdhSubtitle(cachedSub)) && seenSubUrls.add(cachedSub.url)) {
                        synchronized(subLock) { subtitleCallback(cachedSub) }
                    }
                }
            }

            val emitSub: (SubtitleFile) -> Unit = { sub ->
                if (sub.url.startsWith("http") && (!lc.skipSdhSubs || !isSdhSubtitle(sub)) && seenSubUrls.add(sub.url)) {
                    if (useSubCache) {
                        val bucket = subtitleSessionCache.getOrPut(subCacheKey) { CopyOnWriteArrayList() }
                        if (bucket.none { it.url == sub.url }) bucket.add(sub)
                    }
                    synchronized(subLock) { subtitleCallback(sub) }
                }
            }

            val emitLink: (ExtractorLink) -> Unit = { link ->
                if (!isJunkCandidateUrl(link.url) && link.url.startsWith("http")) {
                    val codecFiltered = ctx?.let { MovieFoxSettingsDialog.isPreferH264(it) } == true &&
                        movieFoxLooksLikeHevcOrMatroska("${link.name} ${link.source} ${link.extractorData.orEmpty()} ${link.url}")
                    if (codecFiltered) {
                        deferredHevc.add(link)
                        MovieFoxSettingsDialog.logInfo(link.source, link.url,
                            "CODEC_FILTER: HEVC/H.265 link deferred; AVC/H.264 preferred")
                    }
                    if (!codecFiltered) {
                        val isStream = link.type == ExtractorLinkType.M3U8 || link.type == ExtractorLinkType.DASH
                        val allowedMode = !(lc.downloadOnly && isStream)
                        val allowedQual = isQualityAllowed(lc, link.quality, link.name)
                        val trackLabels = link.audioTracks.flatMap { track ->
                            track.headers.orEmpty().entries
                                .filter { it.key.equals("X-Audio-Language", true) || it.key.equals("Audio-Language", true) || it.key.equals("Content-Language", true) }
                                .map { it.value }
                        }
                        val allowedLang = lc.showAllAudio || matchesLanguageFilter(
                            "${link.name} ${link.source} ${trackLabels.joinToString(" ")}", lc.langFilter
                        )
                        val allowedCam = !(lc.hideCam && isCamOrTsRip("${link.name} ${link.url}"))
                        val allowedSize = !exceedsMaxFileSizeGb(link.name, lc.maxFileSizeGb)
                        if (allowedMode && (allowedQual || isStream) && allowedLang && allowedCam && allowedSize) {
                            val formattedName = formatLinkLabel(
                                source = link.source,
                                rawName = link.name,
                                qualityVal = link.quality,
                                linkType = link.type,
                                langFilter = lc.langFilter,
                                style = lc.linkStyle,
                                actualAudioLabels = trackLabels,
                                actualAudioTrackCount = link.audioTracks.size,
                                titleOrigLang = lc.origLang,
                                titleMatchAudio = lc.titleMatchAudio
                            )
                            val styledLink = movieFoxPreparePlaybackLink(link, formattedName)
                            synchronized(emitLock) {
                                firstLinkElapsedMs.compareAndSet(-1L, (System.currentTimeMillis() - loadStartMs).coerceAtLeast(1L))
                                foundFlag.set(true)
                                totalEmitted.incrementAndGet()
                                callback(styledLink)
                            }
                        }
                    }
                }
            }

            val rawOrderedKeys = (ctx?.let { MovieFoxSettingsDialog.getOrderedEnabledKeys(it) }
                ?: MovieFoxSettingsDialog.SERVERS.map { it.key }).distinct()

            val animeRequestHint = rawPageUrl.contains("/anime", true) ||
                pageTitle.contains("anime", true) || pageTitle.contains("one piece", true) ||
                pageTitle.contains("naruto", true) || pageTitle.contains("dragon ball", true)

            val orderedKeys = if (lowBufferMode) {
                val fastFirst = rawOrderedKeys.filter { it.lowercase() in fastLowBufferKeys }
                val others = rawOrderedKeys.filterNot { it.lowercase() in fastLowBufferKeys }
                fastFirst + others
            } else {
                rawOrderedKeys
            }

            val nuvioByKey = MovieFoxSettingsDialog.getNuvioManifestServers(ctx).associateBy { it.key.lowercase() }

            val concurrency = (ctx?.let { MovieFoxSettingsDialog.getConcurrency(it) } ?: 24).coerceIn(6, 50)
            val sem = Semaphore(concurrency)
            val recordedRecent = AtomicBoolean(false)
            fun flushRecentSearch() {
                if (!recordedRecent.compareAndSet(false, true)) return
                val totalMs = System.currentTimeMillis() - loadStartMs
                val topServers = serverHitsMap.entries
                    .sortedByDescending { it.value }
                    .take(4)
                    .joinToString(", ") { "${it.key} (${it.value})" }
                MovieFoxSettingsDialog.recordRecentLinkSearch(
                    ctx = ctx,
                    title = lc.pageTitle.ifBlank { cleanPageUrl },
                    totalLinks = totalEmitted.get(),
                    firstLinkMs = firstLinkElapsedMs.get(),
                    totalMs = totalMs,
                    providersAsked = orderedKeys.size,
                    timedOutCount = timedOutProviders.get(),
                    topServers = topServers
                )
            }

            try {
            supervisorScope {
                val tasks = mutableListOf<Deferred<Unit>>()
                if (lc.imdbId.isNotBlank()) {
                    tasks.add(async(Dispatchers.IO) {
                        withTimeoutOrNull(12_000L) { fetchFromCsSubtitles(lc, emitSub) }
                        Unit
                    })
                }
                orderedKeys.forEach { key ->
                    if (MovieFoxSettingsDialog.isProviderTemporarilyPaused(ctx, key)) return@forEach
                    tasks.add(async(Dispatchers.IO) {
                        sem.withPermit {
                            val srvStart = System.currentTimeMillis()
                            val srvCount = AtomicInteger(0)
                            val srvFirstMs = AtomicLong(-1L)
                            val srvRecorded = AtomicBoolean(false)
                            var srvCompleted: Boolean? = null
                            val trackedEmitLink: (ExtractorLink) -> Unit = { ex ->
                                srvCount.incrementAndGet()
                                srvFirstMs.compareAndSet(-1L, (System.currentTimeMillis() - srvStart).coerceAtLeast(1L))
                                serverHitsMap[key] = srvCount.get()
                                emitLink(ex)
                            }
                            val lowKey = key.lowercase()
                            val serverCapMs = serverTimeoutCap(lowKey, reqTimeoutSec)
                            try {
                                srvCompleted = withTimeoutOrNull(serverCapMs) {
                                when (lowKey) {
                                    "hdhub4u" -> fetchFromHdhub4u(lc, emitSub, trackedEmitLink)
                                    "4khdhub" -> fetchFrom4kHdHub(lc, emitSub, trackedEmitLink)
                                    "castle" -> fetchFromCastle(lc, emitSub, trackedEmitLink)
                                    "moviesdrive" -> fetchFromMoviesDrive(lc, emitSub, trackedEmitLink)
                                    "movies4u" -> fetchFromMovies4u(lc, emitSub, trackedEmitLink)
                                    "uhdmovies" -> fetchFromUhdMovies(lc, emitSub, trackedEmitLink)
                                    "moviesmod" -> fetchFromMoviesMod(lc, emitSub, trackedEmitLink)
                                    "sflix" -> fetchFromSflix(lc, emitSub, trackedEmitLink)
                                    "play4u" -> fetchFromPlay4u(lc, emitSub, trackedEmitLink)
                                    "prmovies" -> fetchFromPrmovies(lc, emitSub, trackedEmitLink)
                                    "hindidrama" -> fetchFromHindiDrama(lc, emitSub, trackedEmitLink)
                                    "themoviesflix" -> fetchFromTheMoviesFlix(lc, emitSub, trackedEmitLink)
                                    "dramaverse" -> fetchFromDramaVerse(lc, emitSub, trackedEmitLink)
                                    "katdrama" -> fetchFromKatDrama(lc, emitSub, trackedEmitLink)
                                    "kisskh" -> fetchFromKisskh(lc, emitSub, trackedEmitLink)
                                    "animeworld" -> fetchFromAnimeWorld(lc, emitSub, trackedEmitLink)
                                    "animesalt" -> fetchFromAnimeSalt(lc, emitSub, trackedEmitLink)
                                    "toonstream" -> fetchFromToonStream(lc, emitSub, trackedEmitLink)
                                    "vegamovies" -> fetchFromVegaMovies(lc, emitSub, trackedEmitLink)
                                    "bollyflix" -> fetchFromBollyFlix(lc, emitSub, trackedEmitLink)
                                    "videasy" -> fetchFromCsVideasy(lc, emitSub, trackedEmitLink)
                                    "vidzee" -> fetchFromCsVidzee(lc, emitSub, trackedEmitLink)
                                    "hexa" -> fetchFromCsHexa(lc, emitSub, trackedEmitLink)
                                    "vidfast" -> fetchFromCsVidfastAndVidcore(lc, emitSub, trackedEmitLink)
                                    "cinejoy" -> fetchFromCsCinejoy(lc, emitSub, trackedEmitLink)
                                    "flixtended" -> fetchFromFlixtended(lc, emitSub, trackedEmitLink)
                                    "showbox" -> fetchFromShowbox(lc, emitSub, trackedEmitLink)
                                    "vidsrc" -> fetchFromVidsrc(lc, emitSub, trackedEmitLink)
                                    "hindmoviez", "skymovies", "mlsbd", "zinkmovies", "zeefliz4k" -> fetchFromMasterSite(lowKey, lc, emitSub, trackedEmitLink)
                                    "fibwatch" -> fetchFromFibwatch(lc, emitSub, trackedEmitLink)
                                    "vidrock", "peachify" -> fetchFromMasterEncrypted(lowKey, lc, emitSub, trackedEmitLink)
                                    "anivortex" -> fetchFromAniVortex(lc, emitSub, trackedEmitLink)
                                    "cinevood" -> fetchFromCineVood(lc, emitSub, trackedEmitLink)
                                    "moviebox" -> fetchFromCsMoviebox(lc, emitSub, trackedEmitLink)
                                    in jsonGenericServerKeys -> fetchFromGenericMirrorSite(
                                        lowKey,
                                        lowKey.removePrefix("json_").replace('_', ' ').replaceFirstChar { it.uppercase() },
                                        when (lowKey) {
                                            "desiserials", "yodesitv", "kdhindidubbed", "kdramasmaza" ->
                                                listOf("/search.php?s={q}", "/?s={q}", "/search/{q}", "/search?q={q}", "/?search={q}")
                                            "sonyliv" ->
                                                listOf("/search?q={q}", "/search?query={q}", "/?q={q}")
                                            "hotstarmirror" ->
                                                listOf("/in/search?q={q}", "/in/search?query={q}", "/search?q={q}", "/?q={q}")
                                            else ->
                                                listOf("/?s={q}", "/search/{q}", "/search?q={q}", "/search.php?q={q}")
                                        },
                                        lc,
                                        emitSub,
                                        trackedEmitLink
                                    )
                                    else -> nuvioByKey[lowKey]?.let { fetchFromNuvioManifest(it, lc, emitSub, trackedEmitLink) }
                                }
                                // Native requests and bundled fallback share one deadline.
                                // Previously the fallback ran AFTER the server cap and
                                // could add another 25–50 seconds to an expired request.
                                // Use a standalone provider DEX when this row has
                                // one; otherwise use its internal registry alias.
                                val bridgeCandidates = listOfNotNull(
                                    lowKey,
                                    smaliBridgeKeys[lowKey],
                                    "cs3_$lowKey"
                                ).distinct()
                                val bridgeKey = bridgeCandidates.firstOrNull { MovieFoxCs3Bridge.hasProvider(it) }
                                if (srvCount.get() == 0 && bridgeKey != null) {
                                    MovieFoxCs3Bridge.load(bridgeKey, importedRequest(), emitSub, trackedEmitLink)
                                }
                                true
                            }
                            } finally {
                                if (srvRecorded.compareAndSet(false, true)) {
                                    val srvMs = System.currentTimeMillis() - srvStart
                                    val timedOut = (srvCompleted == null && srvCount.get() == 0 && srvMs >= serverCapMs - 500L)
                                    if (timedOut) {
                                        timedOutProviders.incrementAndGet()
                                        MovieFoxSettingsDialog.logTimeout(key, lc.pageTitle, serverCapMs / 1000L, "SERVER_CAP")
                                    } else {
                                        MovieFoxSettingsDialog.logLoadLink(key, lc.pageTitle, srvCount.get(), srvMs)
                                    }
                                    if (srvCount.get() > 0) {
                                        serverHitsMap[key] = srvCount.get()
                                    }
                                    MovieFoxSettingsDialog.recordProviderRun(
                                        ctx = ctx,
                                        key = key,
                                        linksFound = srvCount.get(),
                                        latencyMs = srvMs,
                                        firstLinkMs = srvFirstMs.get(),
                                        timedOut = timedOut
                                    )
                                }
                            }
                        }
                        Unit
                    })
                }
                tasks.awaitAll()
            }
            } finally {
                flushRecentSearch()
            }

            // Only expose codec-risky links when the user explicitly disables
            // Prefer H.264. This prevents ExoPlayer from selecting a link that
            // will deterministically fail with decoder-init 4001.
            val allowCodecFallback = ctx?.let { !MovieFoxSettingsDialog.isPreferH264(it) } ?: false
            if (allowCodecFallback && totalEmitted.get() == 0 && deferredHevc.isNotEmpty()) {
                deferredHevc.distinctBy { it.url }.take(8).forEach { link ->
                    val formattedName = formatLinkLabel(
                        source = link.source,
                        rawName = link.name,
                        qualityVal = link.quality,
                        linkType = link.type,
                        langFilter = lc.langFilter,
                        style = lc.linkStyle,
                        titleOrigLang = lc.origLang,
                        titleMatchAudio = lc.titleMatchAudio
                    )
                    val styledLink = movieFoxPreparePlaybackLink(link, formattedName)
                    synchronized(emitLock) {
                        foundFlag.set(true)
                        totalEmitted.incrementAndGet()
                        callback(styledLink)
                    }
                }
            }

            val totalMs = System.currentTimeMillis() - loadStartMs
            flushRecentSearch()
            MovieFoxSettingsDialog.logLoadLink(
                "MovieFox",
                lc.pageTitle.ifBlank { cleanPageUrl },
                totalEmitted.get(),
                totalMs,
                "servers=${orderedKeys.size}, lang=$langFilter, style=$linkStyle, allAudio=$showAllAudio"
            )
            foundFlag.get()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("loadLinks", data.take(120), e, "Fatal loadLinks error")
            false
        }
    }
}
