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
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class SflixProvider : MainAPI() {

    override var mainUrl = "https://moviebox.ph"
    override var name = "Sflix Native"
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

    @Volatile
    private var h5ApiToken: String? = null

    @Volatile
    private var h5ApiTokenAt: Long = 0L

    private val mbPlayGate = Semaphore(1)

    @Volatile
    private var mbPlayLastAt: Long = 0L

    private val signingKeyDefault = "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw=="
    private val signingKeyAlt = "WHFuMm5uTzQxL0w5Mm8xaXVYaFNMSFRiWHZZNFo1Wlo2Mm04bVNMQQ=="
    private val clientBuildCertSha256 = "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410"
    private val clientBuildSalt = "oneroom"
    private val tvBffHost = "https://tv.aoneroom.com"
    private val h5ApiHost = "https://h5-api.aoneroom.com"
    private val mbRefererBase = "https://movieboxonline.net/"
    private val webUa =
        "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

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
        val channelType = parts.getOrElse(0) { "0" }
        val audio = parts.getOrElse(1) { "All" }
        val genre = parts.getOrElse(2) { "All" }
        val country = parts.getOrElse(3) { "All" }
        val sort = parts.getOrElse(4) { "Hottest" }

        val path = when {
            sort.equals("Live", true) || genre.equals("Live", true) ->
                "/wefeed-mobile-bff/live-api/list?page=$page&perPage=24&audio=${encodeUrl(audio)}&country=${encodeUrl(country)}"

            sort.equals("Upcoming", true) || genre.equals("Upcoming", true) ->
                "/wefeed-mobile-bff/subject-api/upcoming?page=$page&perPage=24&channelType=$channelType&audio=${encodeUrl(audio)}"

            genre.equals("OTT", true) ->
                "/wefeed-mobile-bff/subject-api/ott-list?page=$page&perPage=24&platform=${encodeUrl(country)}&audio=${encodeUrl(audio)}"

            else ->
                "/wefeed-mobile-bff/subject-api/list" +
                    "?page=$page&perPage=24&channelType=$channelType" +
                    "&audio=${encodeUrl(audio)}&genre=${encodeUrl(genre)}" +
                    "&country=${encodeUrl(country)}&sort=${encodeUrl(sort)}"
        }

        val root = safeGetJsonWithHeaders(path)?.first?.getObj()
        val dataObj = root?.get("data")?.getObj() ?: root
        val forceType = when {
            sort.equals("Live", true) || genre.equals("Live", true) -> TvType.Live
            else -> null
        }
        val (items, hasNext) = dataObj?.let { parseSubjectListPage(it, forceType) }
            ?: (emptyList<SearchResponse>() to false)

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val path = "/wefeed-mobile-bff/subject-api/search?keyword=${encodeUrl(query)}&page=1&perPage=24"
        val root = safeGetJsonWithHeaders(path)?.first?.getObj()
        val dataObj = root?.get("data")?.getObj() ?: root
        return dataObj?.let { parseSubjectListPage(it).first }.orEmpty()
    }

    override suspend fun load(url: String): LoadResponse? {
        val sid = extractSubjectId(url) ?: return null
        val cached = getCachedDetails(sid)?.getObj()
        val detailRoot = cached ?: safeGetJsonWithHeaders(
            "/wefeed-mobile-bff/subject-api/get?subjectId=$sid",
            isDetails = true
        )?.first?.getObj()?.also { putCachedDetails(sid, it) }

        val dataObj = detailRoot?.get("data")?.getObj() ?: detailRoot ?: return null
        val subject = dataObj["subject"]?.getObj() ?: dataObj

        val title = subject["title"]?.getStr() ?: return null
        val subjectType = subject["subjectType"]?.getInt() ?: 1
        val isLive = url.contains("|live", true) || subject["isLive"]?.getStr() == "true" || subjectType == 3
        val isSeries = !isLive && subjectType == 2
        val year = subject["releaseDate"]?.getStr()?.take(4)?.toIntOrNull()
        val cinemeta = if (!isLive) fetchCinemetaMeta(title, isSeries, year) else null

        val poster = subject["cover"]?.getObj()?.get("url")?.getStr()
            ?: subject["cover"]?.getStr()
            ?: cinemeta?.poster
        val background = cinemeta?.background ?: poster
        val plot = subject["description"]?.getStr() ?: cinemeta?.description
        val tags = buildList {
            if (isLive) add("Live")
            addAll(cinemeta?.genres.orEmpty())
        }

        val detailPath = subject["detailPath"]?.getStr()
            ?: dataObj["detailPath"]?.getStr()
        if (!detailPath.isNullOrBlank()) {
            detailPathCache[sid] = detailPath
        }

        val typeCode = when {
            isLive -> "3"
            isSeries -> "2"
            else -> "1"
        }
        val payload = "$sid|${detailPath.orEmpty()}|$typeCode"

        return when {
            isLive -> newMovieLoadResponse(title, payload, TvType.Live, payload) {
                this.posterUrl = poster
                this.backgroundPosterUrl = background
                this.year = year
                this.plot = plot
                this.tags = tags
            }

            isSeries -> {
                val seasons = dataObj["resource"]?.getObj()?.get("seasons")?.getArr()
                    ?: subject["seasons"]?.getArr()
                val episodes = buildList {
                    seasons?.forEach { sEl ->
                        val sObj = sEl.getObj() ?: return@forEach
                        val se = sObj["se"]?.getInt() ?: 1
                        val maxEp = sObj["maxEp"]?.getInt() ?: 1
                        for (ep in 1..maxEp) {
                            val metaEp = cinemeta?.episodes?.get(se to ep)
                            add(
                                newEpisode("$payload|$se|$ep") {
                                    this.name = metaEp?.name ?: "Episode $ep"
                                    this.season = se
                                    this.episode = ep
                                    this.posterUrl = metaEp?.thumbnail ?: poster
                                    this.description = metaEp?.overview
                                }
                            )
                        }
                    }
                }
                newTvSeriesLoadResponse(title, payload, TvType.TvSeries, episodes) {
                    this.posterUrl = poster
                    this.backgroundPosterUrl = background
                    this.year = year ?: cinemeta?.year
                    this.plot = plot
                    this.tags = tags
                }
            }

            else -> {
                val tvType = if (tags.any { it.equals("Anime", true) }) TvType.Anime else TvType.Movie
                newMovieLoadResponse(title, payload, tvType, payload) {
                    this.posterUrl = poster
                    this.backgroundPosterUrl = background
                    this.year = year ?: cinemeta?.year
                    this.plot = plot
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
        val parts = data.split("|")
        val sid = parts.getOrElse(0) { extractSubjectId(data) ?: return false }
        val detailPath = parts.getOrElse(1) { "" }.ifBlank { resolveDetailPath(sid) }
        val se = parts.getOrElse(3) { "0" }
        val ep = parts.getOrElse(4) { "0" }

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
            if (sorted.isNotEmpty()) {
                videoListCache[cacheKey] = now to sorted
            }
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
        val activeDp = detailPath.ifBlank { resolveDetailPath(sid) }

        val mobileDeferred = async {
            withMbPlayPermit {
                fetchMobilePlayInfoVideos(sid, lang, se, ep, enableDash, captionCache)
            }
        }
        val h5Deferred = async {
            fetchH5AoneroomFallback(sid, lang, se, ep, activeDp, enableDash)
        }
        val hdDeferred = async {
            fetchMovieBoxHdFallback(sid, lang, se, ep, activeDp, enableDash, captionCache)
        }
        val tvDeferred = async {
            fetchTvBffPlayback(sid, se, ep, lang, enableDash, captionCache)
        }
        val detectorDeferred = async {
            fetchDetectorFallbackVideos(sid, lang, enableDash)
        }

        val combined = mutableListOf<StreamCandidate>()
        combined += mobileDeferred.await()
        combined += h5Deferred.await()
        combined += hdDeferred.await()
        combined += tvDeferred.await()
        combined += detectorDeferred.await()
        combined.distinctBy { "${it.videoUrl}|${it.quality}|${it.videoTitle}" }
    }

    private suspend fun <T> withMbPlayPermit(block: suspend () -> T): T =
        mbPlayGate.withPermit {
            val now = System.currentTimeMillis()
            val elapsed = now - mbPlayLastAt
            if (elapsed < 350L) {
                kotlinx.coroutines.delay(350L - elapsed)
            }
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
            .filterNot { c ->
                excludedAudio.any { ex -> c.videoTitle.contains(ex, ignoreCase = true) }
            }
            .sortedWith(
                compareByDescending<StreamCandidate> { c ->
                    if (preferredAudio.isNotBlank() && c.videoTitle.contains(preferredAudio, ignoreCase = true)) 1 else 0
                }
                    .thenBy { c -> kotlin.math.abs(c.quality - preferredQuality) }
                    .thenByDescending { c.quality }
            )
    }

    private fun resolveDetailPath(sid: String): String {
        detailPathCache[sid]?.let { return it }
        val obj = getCachedDetails(sid)?.getObj()
        val dp = obj?.get("subject")?.getObj()?.get("detailPath")?.getStr()
            ?: obj?.get("detailPath")?.getStr()
            ?: ""
        if (dp.isNotBlank()) detailPathCache[sid] = dp
        return dp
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
                if (decoded.startsWith("http")) {
                    return "${decoded.trimEnd('/')}/index.mpd"
                }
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
                val poster = subject["cover"]?.getObj()?.get("url")?.getStr()
                    ?: subject["cover"]?.getStr()
                val subjectType = subject["subjectType"]?.getInt() ?: 1
                val dp = subject["detailPath"]?.getStr().orEmpty()

                when {
                    forceType == TvType.Live || subjectType == 3 -> {
                        val payload = "$id|$dp|3|live"
                        add(newMovieSearchResponse(title, payload, TvType.Live) { posterUrl = poster })
                    }

                    subjectType == 2 -> {
                        val payload = "$id|$dp|2"
                        add(newTvSeriesSearchResponse(title, payload) { posterUrl = poster })
                    }

                    else -> {
                        val payload = "$id|$dp|1"
                        add(newMovieSearchResponse(title, payload) { posterUrl = poster })
                    }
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
        val arr = dataObj["captions"]?.getArr()
            ?: dataObj["subtitles"]?.getArr()
            ?: return emptyList()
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
        if (urlOrData.contains("|")) return urlOrData.substringBefore("|").ifBlank { null }
        val match = Regex("(?:id=|subjectId=|/movies/[^?]+\\?id=)(\\d+)").find(urlOrData)
        return match?.groupValues?.get(1) ?: urlOrData.takeIf { it.all(Char::isDigit) }
    }

    private fun encodeUrl(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun md5(input: String): String =
        MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun safeGetJsonWithHeaders(
        urlPath: String,
        isDetails: Boolean = false,
        overrideHost: String? = null,
        overrideReferer: String? = null,
        forceNoToken: Boolean = false,
        isMobileApi: Boolean = false
    ): Pair<JsonElement?, Headers>? {
        val hosts = if (overrideHost != null) listOf(overrideHost) else getOrderedCandidateHosts()
        for (host in hosts) {
            runCatching {
                val req = Request.Builder()
                    .url("${host.trimEnd('/')}$urlPath")
                    .headers(getApiHeaders(isDetails = isDetails, forceNoToken = forceNoToken))
                    .apply { if (overrideReferer != null) header("Referer", overrideReferer) }
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val body = resp.body?.string() ?: return@runCatching null
                    lastWorkingHost = host
                    return json.parseToJsonElement(body) to resp.headers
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
        if (!forceNoToken && !bearerToken.isNullOrBlank()) {
            add("Authorization", "Bearer $bearerToken")
        }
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

    private suspend fun fetchMobilePlayInfoVideos(
        sid: String,
        lang: String,
        se: String,
        ep: String,
        enableDash: Boolean,
        captionCache: ConcurrentHashMap<String, List<SubtitleTrackData>>
    ): List<StreamCandidate> {
        val dataObj = safeGetJsonWithHeaders(
            "/wefeed-mobile-bff/subject-api/play-info/v2?subjectId=$sid&se=$se&ep=$ep",
            isMobileApi = true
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
                captionCache.computeIfAbsent("$streamId|${resId.orEmpty()}") {
                    fetchExternalCaptionsBlocking(sid, streamId, se, ep, resId)
                }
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

    private suspend fun fetchH5AoneroomFallback(
        sid: String,
        lang: String,
        se: String,
        ep: String,
        detailPath: String,
        enableDash: Boolean
    ): List<StreamCandidate> = emptyList()

    private suspend fun fetchMovieBoxHdFallback(
        sid: String,
        lang: String,
        se: String,
        ep: String,
        activeDp: String,
        enableDash: Boolean,
        captionCache: ConcurrentHashMap<String, List<SubtitleTrackData>>
    ): List<StreamCandidate> = emptyList()

    private suspend fun fetchTvBffPlayback(
        sid: String,
        se: String,
        ep: String,
        lang: String,
        enableDash: Boolean,
        captionCache: ConcurrentHashMap<String, List<SubtitleTrackData>>
    ): List<StreamCandidate> = emptyList()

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

    private fun fetchExternalCaptionsBlocking(
        sid: String,
        streamId: String,
        se: String,
        ep: String,
        resourceId: String?
    ): List<SubtitleTrackData> = emptyList()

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

