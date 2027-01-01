package com.hungrysturdy

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class SflixProvider : MainAPI() {

    override var mainUrl = "https://moviebox.ph"
    override var name = "Sflix"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AsianDrama,
        TvType.Live
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private class M3u8Integration {
        fun isM3u8Url(url: String): Boolean =
            url.contains(".m3u8", ignoreCase = true) || url.contains("/hls/", ignoreCase = true)

        fun processUrlIfM3u8(url: String, headers: Map<String, String>): String = url
    }

    private val m3u8Integration by lazy { M3u8Integration() }
    private val secureRandom by lazy { SecureRandom() }

    private val detailPathCache = ConcurrentHashMap<String, String>()
    private val videoListCache = ConcurrentHashMap<String, Pair<Long, List<StreamCandidate>>>()

    private val detailsCache = object : LinkedHashMap<String, JsonElement>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JsonElement>?): Boolean =
            size > 128
    }

    private val apiHosts = listOf(
        "https://api3.aoneroom.com",
        "https://api4sg.aoneroom.com",
        "https://api6.aoneroom.com",
        "https://api7.aoneroom.com",
        "https://api5.aoneroom.com",
        "https://api4.aoneroom.com",
        "https://netfilm.world",
        "https://apig.inmoviebox.com",
        "https://api.inmoviebox.com"
    )

    @Volatile
    private var lastWorkingHost: String? = null

    private val mbPlayGate = Semaphore(1)

    @Volatile
    private var mbPlayLastAt: Long = 0L

    private val mbRefererBase = "https://movieboxonline.net/"

    private val movieboxAppUa by lazy {
        "com.community.md.moviebox/2050304 (Linux; U; Android 15; en_IN; X6851; Build/AP3A.240905.015.A2; Cronet/131.0.6778.39)"
    }

    private val deviceId by lazy {
        val saved = prefs?.getString("moviebox_device_id", null)
        if (!saved.isNullOrBlank()) {
            saved
        } else {
            val bytes = ByteArray(16).also { secureRandom.nextBytes(it) }
            bytes.joinToString("") { "%02x".format(it) }.also { generated ->
                prefs?.edit()?.putString("moviebox_device_id", generated)?.apply()
            }
        }
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    override val mainPage = mainPageOf(
        // OTT Platforms
        "0|All|OTT|Netflix|Hottest" to "OTT - Netflix",
        "0|All|OTT|Amazon Prime|Hottest" to "OTT - Amazon Prime Video",
        "0|All|OTT|JioHotstar|Hottest" to "OTT - JioHotstar",
        "0|All|OTT|Disney+|Hottest" to "OTT - Disney+",
        "0|All|OTT|Zee5|Hottest" to "OTT - Zee5",
        "0|All|OTT|SonyLIV|Hottest" to "OTT - SonyLIV",
        "0|All|OTT|Apple TV+|Hottest" to "OTT - Apple TV+",
        "0|All|OTT|Max|Hottest" to "OTT - Max",
        "0|All|OTT|Hulu|Hottest" to "OTT - Hulu",
        "0|All|OTT|Paramount+|Hottest" to "OTT - Paramount+",
        "0|All|OTT|Peacock|Hottest" to "OTT - Peacock",
        "0|All|OTT|Crunchyroll|Hottest" to "OTT - Crunchyroll",
        "0|All|OTT|MX Player|Hottest" to "OTT - MX Player",
        "0|All|OTT|Aha|Hottest" to "OTT - Aha",
        "0|All|OTT|Hoichoi|Hottest" to "OTT - Hoichoi",
        "0|All|OTT|SunNXT|Hottest" to "OTT - SunNXT",
        "0|All|OTT|Binge|Hottest" to "OTT - Binge",
        "0|All|OTT|DeeptoPlay|Hottest" to "OTT - DeeptoPlay",

        // Live & Upcoming
        "0|All|Live|All|Live" to "Live TV & Streams",
        "0|Hindi Dub|Live|India|Live" to "Live Hindi Channels",
        "1|All|Upcoming|All|Upcoming" to "Upcoming Movies",
        "2|All|Upcoming|All|Upcoming" to "Upcoming Series",

        // Hindi & Regional Dubs
        "1|Hindi Dub|All|All|Hottest" to "Hindi Dubbed Movies",
        "2|Hindi Dub|All|All|Hottest" to "Hindi Dubbed Series",
        "1|Tamil Dub|All|All|Hottest" to "Tamil Dubbed",
        "2|Tamil Dub|All|All|Hottest" to "Tamil Dubbed Series",
        "1|Telugu Dub|All|All|Hottest" to "Telugu Dubbed",
        "2|Telugu Dub|All|All|Hottest" to "Telugu Dubbed Series",
        "1|Malayalam Dub|All|All|Hottest" to "Malayalam Dubbed",
        "1|Kannada Dub|All|All|Hottest" to "Kannada Dubbed",
        "1|Bengali Dub|All|All|Hottest" to "Bengali Dubbed",

        // Industries & Regions
        "1|All|Bollywood|India|Hottest" to "Bollywood Movies",
        "1|All|All|India|Latest" to "Latest Indian Movies",
        "2|All|All|India|Hottest" to "Indian Web Series",
        "1|All|All|United States|Hottest" to "Hollywood Movies",
        "2|All|All|United States|Hottest" to "Western TV Series",
        "1|All|All|All|ForYou" to "Popular Movies (For You)",
        "2|All|All|All|ForYou" to "Popular Series (For You)",
        "1|All|All|All|Latest" to "New Releases Movies",
        "2|All|All|All|Latest" to "New Releases Series",
        "1|All|All|All|TopRated" to "Top Rated Movies",
        "2|All|All|All|TopRated" to "Top Rated Series",

        // Anime & Asian Dramas
        "2|All|Animation|Japan|Hottest" to "Anime Series",
        "1|All|Animation|All|Hottest" to "Animation Movies",
        "2|All|All|Korea|Hottest" to "Korean Drama",
        "2|All|All|China|Hottest" to "Chinese Drama",
        "2|All|All|Turkey|Hottest" to "Turkish Drama",
        "2|All|All|Thailand|Hottest" to "Thai Drama",

        // Genres
        "0|All|Action|All|Hottest" to "Genre - Action",
        "0|All|Adventure|All|Hottest" to "Genre - Adventure",
        "0|All|Comedy|All|Hottest" to "Genre - Comedy",
        "0|All|Horror Comedy|All|Hottest" to "Genre - Horror Comedy",
        "0|All|Drama|All|Hottest" to "Genre - Drama",
        "0|All|Horror|All|Hottest" to "Genre - Horror",
        "0|All|Thriller|All|Hottest" to "Genre - Thriller",
        "0|All|Sci-Fi|All|Hottest" to "Genre - Sci-Fi",
        "0|All|Fantasy|All|Hottest" to "Genre - Fantasy",
        "0|All|Romance|All|Hottest" to "Genre - Romance",
        "0|All|Mystery|All|Hottest" to "Genre - Mystery",
        "0|All|Crime|All|Hottest" to "Genre - Crime",
        "0|All|Documentary|All|Hottest" to "Genre - Documentary",
        "0|All|Family|All|Hottest" to "Genre - Family",
        "0|All|Kids|All|Hottest" to "Genre - Kids",
        "0|All|War & Politics|All|Hottest" to "Genre - War & Politics",
        "0|All|History|All|Hottest" to "Genre - History",
        "0|All|Biography|All|Hottest" to "Genre - Biography",
        "0|All|Music|All|Hottest" to "Genre - Music",
        "0|All|Sport|All|Hottest" to "Genre - Sport"
    )

    private val blockedKeywords = listOf(
        "mma", "ufc", "wrestling", "boxing", "kickboxing", "muay thai", "rizin", "nfc",
        "highlights", "esports", "e-sports", "gaming", "gameplay", "pubg", "free fire",
        "dota", "league of legends", "valorant", "fifa", "fc 24", "roblox", "minecraft",
        "dj mix", "mixtape", "mashup", "remix", "song", "lyrics", "audio porn",
        "massage", "therapist"
    )

    data class StreamCandidate(
        val videoUrl: String,
        val videoTitle: String,
        val headers: Map<String, String>,
        val quality: Int,
        val isDash: Boolean = false,
        val isM3u8: Boolean = false,
        val subtitleTracks: List<SubtitleTrackData> = emptyList()
    )

    data class SubtitleTrackData(
        val lang: String,
        val url: String
    )

    data class CinemetaEpisode(
        val name: String?,
        val overview: String?,
        val thumbnail: String?
    )

    data class CinemetaMeta(
        val poster: String?,
        val background: String?,
        val description: String?,
        val year: Int?,
        val genres: List<String>,
        val episodes: Map<Pair<Int, Int>, CinemetaEpisode>
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val parts = request.data.split("|")
        val channelId = parts.getOrElse(0) { "0" }
        val classify = parts.getOrElse(1) { "All" }
        val genre = parts.getOrElse(2) { "All" }
        val country = parts.getOrElse(3) { "All" }
        val sort = parts.getOrElse(4) { "Hottest" }

        val isOtt = genre.equals("OTT", true)
        val isLive = sort.equals("Live", true) || genre.equals("Live", true)
        val isUpcoming = sort.equals("Upcoming", true) || genre.equals("Upcoming", true)

        val (urlPath, bodyData) = when {
            isOtt -> {
                val keyword = when (country.lowercase()) {
                    "amazon prime" -> "Prime Video"
                    "jiohotstar" -> "Hotstar"
                    "apple tv+" -> "Apple TV"
                    else -> country
                }
                "/wefeed-mobile-bff/subject-api/search/v2" to
                    """{"page":$page,"perPage":20,"keyword":"${escapeJson(keyword)}"}"""
            }

            isLive -> {
                "/wefeed-mobile-bff/subject-api/list" to JsonObject(
                    mapOf(
                        "page" to JsonPrimitive(page),
                        "perPage" to JsonPrimitive(20),
                        "keyword" to JsonPrimitive(""),
                        "sort" to JsonPrimitive("Latest"),
                        "channelId" to JsonPrimitive("0"),
                        "classify" to JsonPrimitive(classify),
                        "genre" to JsonPrimitive("All"),
                        "year" to JsonPrimitive("All"),
                        "country" to JsonPrimitive(country)
                    )
                ).toString()
            }

            isUpcoming -> {
                "/wefeed-mobile-bff/subject-api/list" to JsonObject(
                    mapOf(
                        "page" to JsonPrimitive(page),
                        "perPage" to JsonPrimitive(20),
                        "keyword" to JsonPrimitive(""),
                        "sort" to JsonPrimitive("Latest"),
                        "channelId" to JsonPrimitive(channelId),
                        "classify" to JsonPrimitive(classify),
                        "genre" to JsonPrimitive("All"),
                        "year" to JsonPrimitive("2027"),
                        "country" to JsonPrimitive("All")
                    )
                ).toString()
            }

            else -> {
                "/wefeed-mobile-bff/subject-api/list" to JsonObject(
                    mapOf(
                        "page" to JsonPrimitive(page),
                        "perPage" to JsonPrimitive(20),
                        "keyword" to JsonPrimitive(""),
                        "sort" to JsonPrimitive(sort),
                        "channelId" to JsonPrimitive(channelId),
                        "classify" to JsonPrimitive(classify),
                        "genre" to JsonPrimitive(genre),
                        "year" to JsonPrimitive("All"),
                        "country" to JsonPrimitive(country)
                    )
                ).toString()
            }
        }

        val root = safeGetJsonWithHeaders(
            urlPath = urlPath,
            isPost = true,
            bodyData = bodyData
        )?.first?.getObj()

        val dataObj = root?.get("data")?.getObj() ?: root
        val forceType = if (isLive) TvType.Live else null
        val (items, hasNext) = dataObj?.let { parseSubjectListPage(it, forceType) }
            ?: (emptyList<SearchResponse>() to false)

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        if (query.isBlank()) return emptyList()
        val bodyData = """{"page":1,"perPage":20,"keyword":"${escapeJson(query)}"}"""
        val root = safeGetJsonWithHeaders(
            urlPath = "/wefeed-mobile-bff/subject-api/search/v2",
            isPost = true,
            bodyData = bodyData
        )?.first?.getObj()
        val dataObj = root?.get("data")?.getObj() ?: root
        return dataObj?.let { parseSubjectListPage(it).first }.orEmpty()
    }

    override suspend fun load(url: String): LoadResponse? {
        val id = extractSubjectId(url) ?: return null
        val fallbackDp = if (url.contains("|")) url.substringAfter("|").substringBefore("|") else ""
        val param = if (id.all(Char::isDigit)) "subjectId" else "detailPath"

        val jsonRes = getCachedDetails(id) ?: safeGetJsonWithHeaders(
            urlPath = "/wefeed-mobile-bff/subject-api/get?$param=$id",
            isDetails = true
        )?.first?.also { putCachedDetails(id, it) }

        val data = jsonRes?.getObj()?.get("data")?.getObj() ?: return null
        val subject = data["subject"]?.getObj() ?: data
        val mainSubjectId = subject["subjectId"]?.getStr() ?: data["subjectId"]?.getStr() ?: id
        val subjectType = subject["subjectType"]?.getInt() ?: data["subjectType"]?.getInt() ?: 1
        val isLive = url.contains("|live", true) || subject["isLive"]?.getStr() == "true" || subjectType == 3
        val isSeries = !isLive && subjectType != 1

        var detailPath = subject["detailPath"]?.getStr()
            ?: subject["detailUrl"]?.getStr()?.substringAfterLast("/")?.substringBefore("?")
            ?: data["detailPath"]?.getStr()
            ?: data["detailUrl"]?.getStr()?.substringAfterLast("/")?.substringBefore("?")
            ?: fallbackDp
        if (detailPath.isNotBlank()) detailPathCache[mainSubjectId] = detailPath

        val title = subject["title"]?.getStr() ?: return null
        val rawYear = subject["releaseDate"]?.getStr()?.take(4)?.toIntOrNull()
            ?: subject["year"]?.getInt()
        val cinemeta = if (!isLive) fetchCinemetaMeta(title, isSeries, rawYear) else null

        val allIds = mutableListOf<Pair<String, String>>()
        val mainLang = subject["lanName"]?.getStr() ?: "Original"
        allIds += mainSubjectId to (if (detailPath.isNotBlank()) "$mainLang^$detailPath" else mainLang)

        fun addDubsFrom(dubsArr: JsonArray?) {
            if (dubsArr == null) return
            for (el in dubsArr) {
                val obj = el.getObj() ?: continue
                val sid = obj["subjectId"]?.getStr() ?: continue
                val lang = obj["lanName"]?.getStr() ?: "Unknown"
                val dubDp = obj["detailPath"]?.getStr()
                    ?: obj["detailUrl"]?.getStr()?.substringAfterLast("/")?.substringBefore("?")
                    ?: ""
                if (dubDp.isNotBlank()) detailPathCache[sid] = dubDp
                val idx = allIds.indexOfFirst { it.first == sid }
                if (idx >= 0) {
                    if (dubDp.isNotBlank() && !allIds[idx].second.contains("^")) {
                        allIds[idx] = sid to "${allIds[idx].second}^$dubDp"
                    }
                } else {
                    allIds += sid to (if (dubDp.isNotBlank()) "$lang^$dubDp" else lang)
                }
            }
        }

        addDubsFrom(subject["dubs"]?.getArr() ?: data["dubs"]?.getArr())
        val idsString = allIds.joinToString("~~") { "${it.first}:${it.second}" }

        val description = subject["description"]?.getStr()?.takeIf { it.isNotBlank() }
            ?: data["description"]?.getStr()?.takeIf { it.isNotBlank() }
            ?: subject["brief"]?.getStr()?.takeIf { it.isNotBlank() }
            ?: cinemeta?.description

        val tags = subject["genre"]?.getStr()
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
            ?: cinemeta?.genres.orEmpty()

        val year = rawYear ?: cinemeta?.year
        val poster = normalizePosterUrl(
            subject["cover"]?.getObj()?.get("url")?.getStr()?.takeIf { it.isNotBlank() }
                ?: data["cover"]?.getObj()?.get("url")?.getStr()?.takeIf { it.isNotBlank() }
                ?: cinemeta?.poster
        )
        val background = normalizePosterUrl(
            cinemeta?.background
                ?: data["stills"]?.getArr()?.firstOrNull()?.getObj()?.get("url")?.getStr()
                ?: poster
        )

        val loadUrl = if (detailPath.isNotBlank()) {
            "$mainUrl/movies/$mainSubjectId?$detailPath"
        } else {
            "$mainUrl/movies/$mainSubjectId"
        }

        return when {
            isLive -> newMovieLoadResponse(title, "0|0|$idsString?$detailPath", TvType.Live, loadUrl) {
                this.posterUrl = poster
                this.backgroundPosterUrl = background
                this.year = year
                this.plot = description
                this.tags = listOf("Live") + tags
            }

            isSeries -> {
                val seasonsMap = linkedMapOf<Int, LinkedHashSet<Int>>()
                var seasons = data["resource"]?.getObj()?.get("seasons")?.getArr()
                    ?: data["seasons"]?.getArr()

                if (seasons.isNullOrEmpty() && allIds.size > 1) {
                    for ((sid, _) in allIds.drop(1)) {
                        val fbData = safeGetJsonWithHeaders(
                            "/wefeed-mobile-bff/subject-api/season-info/v2?subjectId=$sid",
                            forceNoToken = true
                        )?.first?.getObj()?.get("data")?.getObj()
                        val fbSeasons = fbData?.get("resource")?.getObj()?.get("seasons")?.getArr()
                            ?: fbData?.get("seasons")?.getArr()
                        if (!fbSeasons.isNullOrEmpty()) {
                            seasons = fbSeasons
                            break
                        }
                    }
                }

                seasons?.forEach { sEl ->
                    val sObj = sEl.getObj() ?: return@forEach
                    val seNum = sObj["se"]?.getInt() ?: 0
                    if (seNum > 0) {
                        val allEpRaw = sObj["allEp"]?.getStr().orEmpty()
                        val maxEp = if (allEpRaw.isNotBlank()) {
                            allEpRaw.split(",").count { it.isNotBlank() }
                        } else {
                            sObj["maxEp"]?.getInt() ?: 0
                        }
                        if (maxEp > 0) {
                            val set = seasonsMap.getOrPut(seNum) { linkedSetOf() }
                            for (i in 1..maxEp) set.add(i)
                        }
                    }
                }

                val episodes = buildList {
                    for ((seNum, epSet) in seasonsMap.toSortedMap()) {
                        for (epNum in epSet.sorted()) {
                            val cEp = cinemeta?.episodes?.get(seNum to epNum)
                            val epData = "$seNum?$epNum?$idsString?$detailPath"
                            add(
                                newEpisode(epData) {
                                    this.name = cEp?.name?.takeIf { it.isNotBlank() }
                                        ?: "Season $seNum - Episode $epNum"
                                    this.season = seNum
                                    this.episode = epNum
                                    this.posterUrl = normalizePosterUrl(cEp?.thumbnail) ?: poster
                                    this.description = cEp?.overview ?: description
                                }
                            )
                        }
                    }
                }

                if (episodes.isNotEmpty()) {
                    newTvSeriesLoadResponse(title, loadUrl, TvType.TvSeries, episodes) {
                        this.posterUrl = poster
                        this.backgroundPosterUrl = background
                        this.year = year
                        this.plot = description
                        this.tags = tags
                    }
                } else {
                    newMovieLoadResponse(title, "0|0|$idsString?$detailPath", TvType.Movie, loadUrl) {
                        this.posterUrl = poster
                        this.backgroundPosterUrl = background
                        this.year = year
                        this.plot = description
                        this.tags = tags
                    }
                }
            }

            else -> {
                val tvType = if (tags.any { it.equals("Anime", true) }) TvType.Anime else TvType.Movie
                newMovieLoadResponse(title, "0|0|$idsString?$detailPath", tvType, loadUrl) {
                    this.posterUrl = poster
                    this.backgroundPosterUrl = background
                    this.year = year
                    this.plot = description
                    this.tags = tags
                }
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val parts = data.split("?")
        val se = parts.getOrElse(0) { "0" }
        val ep = parts.getOrElse(1) { "0" }
        val idsString = parts.getOrElse(2) { "" }
        val detailPath = parts.getOrElse(3) { "" }

        val sid = idsString.substringBefore("~~")
            .substringBefore(":")
            .ifBlank { extractSubjectId(data) ?: return false }

        val preferredAudio = prefs?.getString(PREF_AUDIO_KEY, PREF_AUDIO_DEFAULT) ?: PREF_AUDIO_DEFAULT
        val enableDash = prefs?.getBoolean(PREF_ENABLE_DASH_KEY, PREF_ENABLE_DASH_DEFAULT)
            ?: PREF_ENABLE_DASH_DEFAULT

        val cacheKey = "$sid|$se|$ep|$preferredAudio|$enableDash"
        val now = System.currentTimeMillis()
        val cached = videoListCache[cacheKey]
        val candidates = if (cached != null && now - cached.first < 120_000L) {
            cached.second
        } else {
            val fetched = fetchVideosForSubject(sid, preferredAudio, se, ep, detailPath)
            val sorted = sortCandidates(fetched)
            if (sorted.isNotEmpty()) videoListCache[cacheKey] = now to sorted
            sorted
        }

        if (candidates.isEmpty()) return false
        emitCandidates(candidates, subtitleCallback, callback)
        return true
    }

    private suspend fun fetchVideosForSubject(
        sid: String,
        lang: String,
        se: String,
        ep: String,
        detailPath: String
    ): List<StreamCandidate> = coroutineScope {
        val captionCache = ConcurrentHashMap<String, List<SubtitleTrackData>>()
        val enableDash = prefs?.getBoolean(PREF_ENABLE_DASH_KEY, PREF_ENABLE_DASH_DEFAULT)
            ?: PREF_ENABLE_DASH_DEFAULT

        val mobileDeferred = async {
            withMbPlayPermit {
                fetchMobilePlayInfoVideos(sid, lang, se, ep, enableDash, captionCache)
            }
        }
        val detectorDeferred = async {
            fetchDetectorFallbackVideos(sid, lang, enableDash)
        }

        val combined = mutableListOf<StreamCandidate>()
        combined += mobileDeferred.await()
        combined += detectorDeferred.await()
        combined.distinctBy { "${it.videoUrl}|${it.quality}|${it.videoTitle}" }
    }

    private suspend fun <T> withMbPlayPermit(block: suspend () -> T): T =
        mbPlayGate.withPermit {
            val now = System.currentTimeMillis()
            val elapsed = now - mbPlayLastAt
            if (elapsed < 350L) delay(350L - elapsed)
            mbPlayLastAt = System.currentTimeMillis()
            block()
        }

    private suspend fun emitCandidates(
        candidates: List<StreamCandidate>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val seenSubs = LinkedHashSet<String>()
        for (candidate in candidates) {
            for (sub in candidate.subtitleTracks) {
                if (seenSubs.add(sub.url)) {
                    subtitleCallback(newSubtitleFile(sub.lang, sub.url))
                }
            }

            val hasTokenHeader = candidate.headers.keys.any { k ->
                k.equals("X-MB-Token", true) || k.endsWith("-Token", true)
            }
            val finalUrl = if (!hasTokenHeader) {
                m3u8Integration.processUrlIfM3u8(candidate.videoUrl, candidate.headers)
            } else {
                candidate.videoUrl
            }

            val linkType = when {
                candidate.isDash -> ExtractorLinkType.DASH
                candidate.isM3u8 || m3u8Integration.isM3u8Url(candidate.videoUrl) -> ExtractorLinkType.M3U8
                else -> ExtractorLinkType.VIDEO
            }

            val link = newExtractorLink(
                source = name,
                name = candidate.videoTitle,
                url = finalUrl,
                type = linkType
            ) {
                this.quality = candidate.quality
                this.headers = candidate.headers
                this.referer = candidate.headers["Referer"] ?: mbRefererBase
            }
            callback(link)
        }
    }

    private fun sortCandidates(candidates: List<StreamCandidate>): List<StreamCandidate> {
        val preferredQuality = prefs?.getString(PREF_QUALITY_KEY, PREF_QUALITY_DEFAULT)
            ?.filter { it.isDigit() }
            ?.toIntOrNull()
            ?: 1080
        val preferredAudio = prefs?.getString(PREF_AUDIO_KEY, PREF_AUDIO_DEFAULT).orEmpty()
        val excludedAudio = prefs?.getString(PREF_AUDIO_EXCLUDE_KEY, "").orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return candidates
            .filterNot { cand ->
                excludedAudio.any { ex -> cand.videoTitle.contains(ex, ignoreCase = true) }
            }
            .sortedWith(
                compareByDescending<StreamCandidate> { cand ->
                    if (preferredAudio.isNotBlank() && cand.videoTitle.contains(preferredAudio, ignoreCase = true)) 1 else 0
                }
                    .thenBy { cand -> kotlin.math.abs(cand.quality - preferredQuality) }
                    .thenByDescending { cand -> cand.quality }
            )
    }

    private fun getCachedDetails(id: String): JsonElement? = synchronized(detailsCache) { detailsCache[id] }
    private fun putCachedDetails(id: String, el: JsonElement) {
        synchronized(detailsCache) { detailsCache[id] = el }
    }

    private fun getOrderedCandidateHosts(): List<String> {
        val customHost = prefs?.getString(PREF_HOST_KEY, PREF_HOST_DEFAULT)?.trim()
        return buildList {
            if (!customHost.isNullOrBlank()) add(customHost)
            lastWorkingHost?.let { add(it) }
            addAll(apiHosts)
        }.distinct()
    }

    private fun normalizePosterUrl(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        return rawUrl.substringBefore("?x-oss-process=")
    }

    private fun extractRealStreamUrl(rawUrl: String, signCookie: String?): String {
        if (signCookie.isNullOrBlank()) return rawUrl

        if (signCookie.contains("urlprefix=")) {
            runCatching {
                val b64 = signCookie.substringAfter("urlprefix=")
                    .substringBefore(";")
                    .substringBefore(":sign=")
                    .replace('-', '+')
                    .replace('_', '/')
                val padded = b64 + "=".repeat((4 - b64.length % 4) % 4)
                val decoded = String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8).trim()
                if (decoded.startsWith("http")) return "${decoded.trimEnd('/')}/index.mpd"
            }
        }

        if (signCookie.contains("CloudFront-Policy=")) {
            runCatching {
                val raw = signCookie.split(";")
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("CloudFront-Policy=") }
                    ?.substringAfter("=")
                    ?.trim()
                    ?.trim('"')
                    ?: return@runCatching
                val std = raw
                    .replace('-', '+')
                    .replace('~', '/')
                    .replace('_', '=')
                    .filterNot { it.isWhitespace() }
                    .trimEnd('=')
                if (std.isEmpty() || std.length % 4 == 1) return@runCatching
                val padded = std + "=".repeat((4 - std.length % 4) % 4)
                val jsonStr = String(Base64.decode(padded, Base64.DEFAULT), Charsets.UTF_8)
                val resource = json.parseToJsonElement(jsonStr)
                    .getObj()
                    ?.get("Statement")
                    ?.getArr()
                    ?.firstOrNull()
                    ?.getObj()
                    ?.get("Resource")
                    ?.getStr()
                if (resource != null && resource.startsWith("http")) {
                    val base = resource.substringBeforeLast("*").trimEnd('/')
                    return if (base.endsWith(".mpd", true)) base else "$base/index.mpd"
                }
            }
        }
        return rawUrl
    }

    private fun parseSubjectListPage(
        data: JsonObject,
        forceType: TvType? = null
    ): Pair<List<SearchResponse>, Boolean> {
        val items = data["items"]?.getArr()
            ?: data["list"]?.getArr()
            ?: data["subjects"]?.getArr()
            ?: return emptyList<SearchResponse>() to false

        val results = buildList {
            for (el in items) {
                val subject = el.getObj()?.get("subject")?.getObj() ?: el.getObj() ?: continue
                if (!isAllowedSubject(subject)) continue
                val id = subject["subjectId"]?.getStr() ?: subject["id"]?.getStr() ?: continue
                val title = subject["title"]?.getStr() ?: continue
                val poster = normalizePosterUrl(
                    subject["cover"]?.getObj()?.get("url")?.getStr() ?: subject["cover"]?.getStr()
                )
                val subjectType = subject["subjectType"]?.getInt() ?: 1
                val dp = subject["detailPath"]?.getStr().orEmpty()

                when {
                    forceType == TvType.Live || subjectType == 3 ->
                        add(newMovieSearchResponse(title, "$id|$dp|live", TvType.Live) { posterUrl = poster })

                    subjectType == 2 ->
                        add(newTvSeriesSearchResponse(title, "$id|$dp") { posterUrl = poster })

                    else ->
                        add(newMovieSearchResponse(title, "$id|$dp") { posterUrl = poster })
                }
            }
        }
        val hasMore = data["pager"]?.getObj()?.get("hasMore")?.getStr() == "true" ||
            data["hasMore"]?.getStr() == "true"
        return results to hasMore
    }

    private fun isAllowedSubject(subject: JsonObject): Boolean {
        val title = subject["title"]?.getStr()?.lowercase().orEmpty()
        return blockedKeywords.none { title.contains(it) }
    }

    private fun parseCaptionTracks(dataObj: JsonObject): List<SubtitleTrackData> {
        val arr = dataObj["captions"]?.getArr() ?: dataObj["subtitles"]?.getArr() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.getObj() ?: return@mapNotNull null
            val url = obj["url"]?.getStr() ?: return@mapNotNull null
            val lang = obj["lanName"]?.getStr() ?: obj["lang"]?.getStr() ?: "Unknown"
            SubtitleTrackData(lang, url)
        }
    }

    private fun formatLangSuffix(lang: String): String =
        if (lang.isBlank() || lang.equals("All", true)) "" else " · $lang"

    private fun extractSubjectId(urlOrData: String): String? {
        Regex("""[?&]id=(\d+)""").find(urlOrData)?.groupValues?.get(1)?.let { return it }
        if (urlOrData.contains("|")) {
            val first = urlOrData.substringBefore("|").trim()
            if (first.isNotEmpty()) return first
        }
        return Regex("""/movies/[^/?#]+""").find(urlOrData)?.value?.substringAfterLast("/")
            ?: urlOrData.takeIf { it.all(Char::isDigit) }
    }

    private fun encodeUrl(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun escapeJson(value: String): String = buildString {
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }

    private fun safeGetJsonWithHeaders(
        urlPath: String,
        isPost: Boolean = false,
        bodyData: String? = null,
        isDetails: Boolean = false,
        overrideHost: String? = null,
        overrideReferer: String? = null,
        forceNoToken: Boolean = false
    ): Pair<JsonElement?, Headers>? {
        val hosts = if (overrideHost != null) listOf(overrideHost) else getOrderedCandidateHosts()
        val mediaType = "application/json; charset=utf-8".toMediaType()
        for (host in hosts) {
            runCatching {
                val reqBuilder = Request.Builder()
                    .url("${host.trimEnd('/')}$urlPath")
                    .headers(getApiHeaders(isDetails = isDetails, forceNoToken = forceNoToken))
                    .apply { if (overrideReferer != null) header("Referer", overrideReferer) }

                if (isPost) {
                    reqBuilder.post((bodyData ?: "{}").toRequestBody(mediaType))
                } else {
                    reqBuilder.get()
                }

                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful || raw.isBlank()) return@runCatching null
                    val trimmed = raw.trimStart()
                    if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return@runCatching null
                    lastWorkingHost = host
                    return json.parseToJsonElement(trimmed) to resp.headers
                }
            }
        }
        return null
    }

    private fun getApiHeaders(
        isDetails: Boolean = false,
        isPlayback: Boolean = false,
        forceNoToken: Boolean = false
    ): Headers = Headers.Builder().apply {
        add("User-Agent", movieboxAppUa)
        add("Accept", "application/json")
        add("X-Client-Info", """{"package_name":"com.community.md.moviebox","version_code":$CLIENT_VERSION_CODE}""")
        add("X-Device-Id", deviceId)
        if (!forceNoToken && !bearerToken.isNullOrBlank()) add("Authorization", "Bearer $bearerToken")
        if (isPlayback) add("X-Playback-Version", PLAYBACK_VERSION_CODE.toString())
        if (isDetails) add("Referer", mbRefererBase)
    }.build()

    private fun fetchCinemetaMeta(title: String, isSeries: Boolean, year: Int?): CinemetaMeta? =
        runCatching {
            val type = if (isSeries) "series" else "movie"
            val clean = title.replace(Regex("\\s*[\\(\\[][^)\\]]*[\\)\\]]"), "").trim()
            val searchUrl = "https://v3-cinemeta.strem.io/catalog/$type/top/search=${encodeUrl(clean)}.json"
            val searchBody = httpClient.newCall(Request.Builder().url(searchUrl).build()).execute().use {
                if (!it.isSuccessful) return null
                it.body?.string().orEmpty()
            }
            val metas = json.parseToJsonElement(searchBody).getObj()?.get("metas")?.getArr() ?: return null
            val best = metas.firstOrNull { el ->
                val mYear = el.getObj()?.get("releaseInfo")?.getStr()?.take(4)?.toIntOrNull()
                year == null || mYear == null || kotlin.math.abs(mYear - year) <= 1
            }?.getObj() ?: metas.firstOrNull()?.getObj() ?: return null
            val imdbId = best["id"]?.getStr() ?: return null

            val metaUrl = "https://v3-cinemeta.strem.io/meta/$type/$imdbId.json"
            val metaBody = httpClient.newCall(Request.Builder().url(metaUrl).build()).execute().use {
                if (!it.isSuccessful) return null
                it.body?.string().orEmpty()
            }
            val meta = json.parseToJsonElement(metaBody).getObj()?.get("meta")?.getObj() ?: return null
            val epMap = buildMap<Pair<Int, Int>, CinemetaEpisode> {
                meta["videos"]?.getArr()?.forEach { vEl ->
                    val v = vEl.getObj() ?: return@forEach
                    val s = v["season"]?.getInt() ?: return@forEach
                    val e = v["episode"]?.getInt() ?: return@forEach
                    put(
                        s to e,
                        CinemetaEpisode(
                            name = v["name"]?.getStr() ?: v["title"]?.getStr(),
                            overview = v["overview"]?.getStr() ?: v["description"]?.getStr(),
                            thumbnail = v["thumbnail"]?.getStr()
                        )
                    )
                }
            }
            CinemetaMeta(
                poster = meta["poster"]?.getStr(),
                background = meta["background"]?.getStr(),
                description = meta["description"]?.getStr(),
                year = meta["releaseInfo"]?.getStr()?.take(4)?.toIntOrNull(),
                genres = meta["genres"]?.getArr()?.mapNotNull { it.getStr() }.orEmpty(),
                episodes = epMap
            )
        }.getOrNull()

    private fun fetchMobilePlayInfoVideos(
        sid: String,
        lang: String,
        se: String,
        ep: String,
        enableDash: Boolean,
        captionCache: ConcurrentHashMap<String, List<SubtitleTrackData>>
    ): List<StreamCandidate> {
        val dataObj = safeGetJsonWithHeaders(
            "/wefeed-mobile-bff/subject-api/play-info/v2?subjectId=$sid&se=$se&ep=$ep"
        )?.first?.getObj()?.get("data")?.getObj() ?: return emptyList()

        val internalSubs = parseCaptionTracks(dataObj)
        val langSuffix = formatLangSuffix(lang)
        val streams = dataObj["streams"]?.getArr() ?: return emptyList()
        val videos = mutableListOf<StreamCandidate>()

        for (streamEl in streams) {
            val obj = streamEl.getObj() ?: continue
            val rawUrl = obj["url"]?.getStr() ?: continue
            val cleanCookie = obj["signCookie"]?.getStr()?.trim()?.trimEnd(';')
            val resolvedUrl = extractRealStreamUrl(rawUrl, cleanCookie)
            if (resolvedUrl.isBlank() || resolvedUrl.startsWith("magnet:") ||
                resolvedUrl.contains("b164fbfb43477929") || resolvedUrl.contains("macdn.aoneroom.com/other/")
            ) continue

            val isDash = resolvedUrl.endsWith(".mpd", true) || resolvedUrl.contains("/dash/")
            if (isDash && !enableDash) continue
            val isM3u8 = m3u8Integration.isM3u8Url(resolvedUrl)

            val headers = buildMap {
                put("User-Agent", movieboxAppUa)
                if (!cleanCookie.isNullOrBlank()) put("Cookie", cleanCookie)
            }
            val streamId = obj["id"]?.getStr().orEmpty()
            val resId = obj["resourceId"]?.getStr() ?: dataObj["resourceId"]?.getStr()
            val extSubs = if (streamId.isNotBlank()) {
                captionCache.computeIfAbsent("$streamId|${resId.orEmpty()}") { emptyList() }
            } else {
                emptyList()
            }
            val distinctSubs = (internalSubs + parseCaptionTracks(obj) + extSubs).distinctBy { it.url }
            val resolutions = (obj["resolutions"]?.getStr() ?: "Auto").split(",")

            for (r in resolutions) {
                val cleanRes = r.trim()
                val fmt = if (isDash) "DASH" else if (isM3u8) "HLS" else "MP4"
                val q = cleanRes.filter(Char::isDigit).toIntOrNull() ?: Qualities.Unknown.value
                videos += StreamCandidate(
                    videoUrl = resolvedUrl,
                    videoTitle = "$name $cleanRes ($fmt$langSuffix)",
                    headers = headers,
                    quality = q,
                    isDash = isDash,
                    isM3u8 = isM3u8,
                    subtitleTracks = distinctSubs
                )
            }
        }
        return videos
    }

    private fun fetchDetectorFallbackVideos(
        sid: String,
        lang: String,
        enableDash: Boolean
    ): List<StreamCandidate> {
        val dataObj = safeGetJsonWithHeaders(
            "/wefeed-mobile-bff/subject-api/get?subjectId=$sid",
            forceNoToken = true
        )?.first?.getObj()?.get("data")?.getObj() ?: return emptyList()
        val detectors = dataObj["resourceDetectors"]?.getArr() ?: return emptyList()
        val langSuffix = formatLangSuffix(lang)
        val headers = mapOf("User-Agent" to movieboxAppUa)
        val videos = mutableListOf<StreamCandidate>()

        for (dEl in detectors) {
            val detector = dEl.getObj() ?: continue
            val detectorSubs = parseCaptionTracks(detector)
            val resList = detector["resolutionList"]?.getArr() ?: continue
            for (vEl in resList) {
                val obj = vEl.getObj() ?: continue
                val link = obj["resourceLink"]?.getStr() ?: continue
                if (link.startsWith("magnet:") || link.contains("b164fbfb43477929") ||
                    link.contains("macdn.aoneroom.com/other/")
                ) continue
                val isDash = link.contains("/dash/") || link.endsWith(".mpd", true)
                if (isDash && !enableDash) continue
                val resLabel = obj["resolution"]?.getStr() ?: "Auto"
                val fmt = if (isDash) "DASH" else "MP4"
                val q = resLabel.filter(Char::isDigit).toIntOrNull() ?: Qualities.Unknown.value
                val distinctSubs = (detectorSubs + parseCaptionTracks(obj)).distinctBy { it.url }
                videos += StreamCandidate(
                    videoUrl = link,
                    videoTitle = "$name $resLabel ($fmt$langSuffix)",
                    headers = headers,
                    quality = q,
                    isDash = isDash,
                    isM3u8 = m3u8Integration.isM3u8Url(link),
                    subtitleTracks = distinctSubs
                )
            }
        }
        return videos
    }

    private fun JsonElement?.getObj(): JsonObject? = this as? JsonObject ?: runCatching { this?.jsonObject }.getOrNull()
    private fun JsonElement?.getArr(): JsonArray? = this as? JsonArray ?: runCatching { this?.jsonArray }.getOrNull()
    private fun JsonElement?.getStr(): String? = (this as? JsonPrimitive)?.contentOrNull
        ?: runCatching { this?.jsonPrimitive?.contentOrNull }.getOrNull()
    private fun JsonElement?.getInt(): Int? = (this as? JsonPrimitive)?.intOrNull
        ?: runCatching { this?.jsonPrimitive?.intOrNull }.getOrNull()

    companion object {
        private const val CLIENT_VERSION_CODE = 0x2fb3f2e
        private const val PLAYBACK_VERSION_CODE = 0x2fb3f24

        private const val PREF_AUDIO_DEFAULT = "Hindi"
        private const val PREF_AUDIO_EXCLUDE_KEY = "pref_audio_exclude"
        private const val PREF_AUDIO_KEY = "preferred_audio"
        private const val PREF_ENABLE_DASH_DEFAULT = true
        private const val PREF_ENABLE_DASH_KEY = "pref_enable_dash"
        private const val PREF_HOST_DEFAULT = "https://api3.aoneroom.com"
        private const val PREF_HOST_KEY = "api_host"
        private const val PREF_QUALITY_DEFAULT = "1080"
        private const val PREF_QUALITY_KEY = "preferred_quality"

        @Volatile
        private var bearerToken: String? = null

        @Volatile
        private var prefs: SharedPreferences? = null

        fun initPrefs(context: Context, prefName: String = "moviebox_prefs") {
            prefs = context.applicationContext.getSharedPreferences(prefName, Context.MODE_PRIVATE)
        }
    }
}

