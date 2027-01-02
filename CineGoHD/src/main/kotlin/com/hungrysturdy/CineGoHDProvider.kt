package com.hungrysturdy

import android.util.Base64
import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Collections

private const val TAG = "CineGoHD"

class CineGoHDProvider : MainAPI() {
    override var mainUrl = "https://cinegohd.top"
    override var name = "CineGoHD"
    override val hasMainPage = true
    override var lang = "en"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AsianDrama,
        TvType.Documentary
    )

    private val tmdbPosterBase = "https://image.tmdb.org/t/p/w500"
    private val tmdbBackdropBase = "https://image.tmdb.org/t/p/w1280"
    private val bingeBase = "https://bingeapi.st"
    private val bingeHome = "https://bingeapi.com/"
    private val bingeSalt = "8d0332232640f6e6a422f2603be4be29"
    private val play4uFallbackHosts = listOf("https://play4u.org", "https://play4u.top")
    private val elysianoraExtractor = ElysianoraExtractor()
    private val play4uExtractor = Play4uExtractor()

    private val domainUrls = listOf(
        "https://kshitij8473.github.io/plugin-domains/domains.json",
        "https://raw.githubusercontent.com/KSHITIJ8473/plugin-domains/main/domains.json",
        "https://cdn.jsdelivr.net/gh/KSHITIJ8473/plugin-domains@main/domains.json"
    )
    private val hdhubStatusHosts = listOf(
        "https://h4.suncdn.org/host/",
        "https://points.topapii.com/host/",
        "https://ml.theapii.org/host/",
        "https://dns.pingora.fyi/v2/host",
        "https://cdn.hub4u.cloud/host/"
    )

    @Volatile
    private var cachedDomains: Map<String, String> = emptyMap()

    @Volatile
    private var cachedDomainsAt: Long = 0L

    override val mainPage = mainPageOf(
        "$mainUrl/trending/" to "Trending Worldwide",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=ott&c=IN&days=30&provider=0" to "Latest OTT Releases (30 Days)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=ott&c=IN&days=7&provider=0" to "New on OTT (This Week)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=cinema&c=IN&days=30&provider=0" to "Recently in Theaters",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=top&c=IN&days=30&provider=0" to "Top 10 Movies (India)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=tvtop&c=IN&days=30&provider=0" to "Top 10 TV Shows (India)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=top&c=US&days=30&provider=0" to "Top 10 Movies (US)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=episodes&c=IN&days=30&provider=0" to "New Episodes & Seasons",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=rated&c=IN&days=30&provider=0" to "Top Rated of All Time",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=soon&c=IN&days=30&provider=0" to "Coming Soon",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=gems&c=IN&days=30&provider=0" to "Hidden Gems",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&filters=with_origin_country%3DUS%26with_original_language%3Den%26sort_by%3Dpopularity.desc" to "Hollywood Movies",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&filters=with_origin_country%3DIN%26with_original_language%3Dhi%26sort_by%3Dpopularity.desc" to "Bollywood (Hindi)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=south&c=IN&days=30&provider=0" to "South Indian Movies",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&filters=with_origin_country%3DBD%26with_original_language%3Dbn%26sort_by%3Dpopularity.desc" to "Dhallywood (Bangla)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=korea&c=IN&days=30&provider=0" to "Korean Drama",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=anime&c=IN&days=30&provider=0" to "Anime",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=world&c=IN&days=30&provider=0" to "International Cinema",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/tv/popular&filters=language%3Den-US" to "Popular TV Shows",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D8%26sort_by%3Dpopularity.desc" to "OTT: Netflix",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D119%26sort_by%3Dpopularity.desc" to "OTT: Amazon Prime Video",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D337%26sort_by%3Dpopularity.desc" to "OTT: Disney Plus",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D2336%26sort_by%3Dpopularity.desc" to "OTT: JioHotstar",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D1899%26sort_by%3Dpopularity.desc" to "OTT: HBO Max",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D350%26sort_by%3Dpopularity.desc" to "OTT: Apple TV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D15%26sort_by%3Dpopularity.desc" to "OTT: Hulu",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D531%26sort_by%3Dpopularity.desc" to "OTT: Paramount Plus",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D283%26sort_by%3Dpopularity.desc" to "OTT: Crunchyroll",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D232%26sort_by%3Dpopularity.desc" to "OTT: Zee5",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D237%26sort_by%3Dpopularity.desc" to "OTT: Sony LIV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D315%26sort_by%3Dpopularity.desc" to "OTT: Hoichoi",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DBD%26with_watch_providers%3D220%26sort_by%3Dpopularity.desc" to "OTT: Chorki",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D386%26sort_by%3Dpopularity.desc" to "OTT: Peacock Premium",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D11%26sort_by%3Dpopularity.desc" to "OTT: MUBI",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D344%26sort_by%3Dpopularity.desc" to "OTT: Rakuten Viki",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D73%26sort_by%3Dpopularity.desc" to "OTT: Tubi TV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D300%26sort_by%3Dpopularity.desc" to "OTT: Pluto TV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D524%26sort_by%3Dpopularity.desc" to "OTT: Discovery+",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DAE%26with_watch_providers%3D1715%26sort_by%3Dpopularity.desc" to "OTT: Shahid VIP",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DPH%26with_watch_providers%3D158%26sort_by%3Dpopularity.desc" to "OTT: Viu",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D581%26sort_by%3Dpopularity.desc" to "OTT: iQIYI",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D532%26sort_by%3Dpopularity.desc" to "OTT: aha"
    )

    private suspend fun getRemoteDomain(key: String): String? {
        val now = System.currentTimeMillis()
        if (cachedDomains.isEmpty() || now - cachedDomainsAt > 5 * 60_000L) {
            for (u in domainUrls) {
                try {
                    val obj = JSONObject(app.get(u, timeout = 5L).text)
                    val map = mutableMapOf<String, String>()
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.optString(k, "").trim().trim('"', '\'').trimEnd('/')
                        if (v.startsWith("http")) map[k] = v
                    }
                    if (map.isNotEmpty()) {
                        cachedDomains = map
                        cachedDomainsAt = now
                        break
                    }
                } catch (_: Exception) {
                }
            }
        }
        return cachedDomains[key] ?: cachedDomains["${key}_url"] ?: cachedDomains["justplay_$key"]
    }

    private suspend fun getHdhubDomain(): String {
        getRemoteDomain("hdhub4u")?.let { return it }
        for (host in hdhubStatusHosts) {
            try {
                val res = app.get(host, headers = mapOf("User-Agent" to USER_AGENT, "Referer" to "https://hdhub4u.hot/"), timeout = 8L)
                val enc = JSONObject(res.text).optString("c")
                if (enc.isNotBlank()) {
                    val decoded = String(Base64.decode(enc, Base64.DEFAULT), Charsets.UTF_8).substringBefore("?").trim()
                    if (decoded.startsWith("http")) return decoded.trimEnd('/')
                }
            } catch (_: Exception) {
            }
        }
        return "https://new17.hdhub4u.cl"
    }

    private fun normalizeSiteUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return mainUrl
        return when {
            trimmed.startsWith("https://cinegohd.top") ->
                trimmed.replaceFirst("https://cinegohd.top", mainUrl)
            trimmed.startsWith("http://cinegohd.top") ->
                trimmed.replaceFirst("http://cinegohd.top", mainUrl)
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$mainUrl$trimmed"
            else -> fixUrl(trimmed)
        }
    }

    private fun cleanTitle(raw: String?): String? {
        val t = raw?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (t.isEmpty() || t.equals("null", ignoreCase = true)) return null
        return t
    }

    private fun resolveImageUrl(path: String?, base: String = tmdbPosterBase): String? {
        val clean = path?.trim().orEmpty()
        if (clean.isEmpty() || clean.equals("null", ignoreCase = true)) return null
        val url = when {
            clean.startsWith("http://") || clean.startsWith("https://") -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> "$base$clean"
            else -> fixUrl(clean)
        }
        return url.replace("/t/p/w342/", "/t/p/w500/")
    }

    private fun inferTvType(requestName: String, requestUrl: String, isTv: Boolean): TvType {
        val lower = requestName.lowercase()
        return when {
            lower.contains("anime") || lower.contains("crunchyroll") -> TvType.Anime
            lower.contains("korean") || lower.contains("drama") || requestUrl.contains("s=korea") -> TvType.AsianDrama
            lower.contains("documentary") -> TvType.Documentary
            isTv -> TvType.TvSeries
            else -> TvType.Movie
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val baseReq = normalizeSiteUrl(request.data)
        val isShelf = baseReq.contains("/wp-json/cinego-home/v1/shelf")
        val isFilmography = baseReq.contains("/wp-json/cinego-home/v1/filmography")

        // Shelf & filmography endpoints do not paginate; stop on page > 1 to prevent duplicate posters
        if ((isShelf || isFilmography) && page > 1) {
            return newHomePageResponse(
                list = HomePageList(
                    name = request.name,
                    list = emptyList(),
                    isHorizontalImages = false
                ),
                hasNext = false
            )
        }

        val isApi = baseReq.contains("/wp-json/")
        val url = when {
            isShelf || isFilmography -> baseReq
            baseReq.contains("filters=") -> {
                if (baseReq.contains("page%3D")) {
                    baseReq.replace(Regex("page%3D\\d+"), "page%3D$page")
                } else {
                    "${baseReq}%26page%3D$page"
                }
            }
            isApi -> {
                if (baseReq.contains("?")) "${baseReq}&filters=page%3D$page"
                else "${baseReq}?filters=page%3D$page"
            }
            else -> {
                val cleanBase = baseReq.trimEnd('/')
                if (page <= 1) "$cleanBase/" else "$cleanBase/page/$page/"
            }
        }

        val items = mutableListOf<SearchResponse>()
        var hasNextPage = false

        try {
            if (isApi) {
                val responseText = app.get(url, referer = "$mainUrl/").text.trim()
                when {
                    responseText.startsWith("[") -> {
                        val array = JSONArray(responseText)
                        for (i in 0 until array.length()) {
                            val obj = array.optJSONObject(i) ?: continue
                            parseShelfItem(obj, request.name, baseReq)?.let { items.add(it) }
                        }
                        // Non-paginated array response
                        hasNextPage = false
                    }
                    responseText.startsWith("{") -> {
                        val obj = JSONObject(responseText)
                        when {
                            obj.has("films") -> {
                                val personName = cleanTitle(obj.optString("name")).orEmpty()
                                val films = obj.optJSONArray("films") ?: JSONArray()
                                for (i in 0 until films.length()) {
                                    val filmObj = films.optJSONObject(i) ?: continue
                                    parseFilmographyItem(filmObj, request.name, baseReq, personName)
                                        ?.let { items.add(it) }
                                }
                                hasNextPage = false
                            }
                            else -> {
                                val totalPages = obj.optInt("total_pages", 1).coerceAtLeast(1)
                                val results = obj.optJSONArray("results") ?: JSONArray()
                                val defaultType = if (baseReq.contains("/tv")) "tv" else "movie"
                                for (i in 0 until results.length()) {
                                    val itemObj = results.optJSONObject(i) ?: continue
                                    parseTmdbItem(itemObj, defaultType, request.name, baseReq)
                                        ?.let { items.add(it) }
                                }
                                hasNextPage = items.isNotEmpty() && page < totalPages
                            }
                        }
                    }
                }
            } else {
                val doc = app.get(url, referer = "$mainUrl/").document
                doc.select("main .grid a.card, main .grid article.card").forEach { el ->
                    parseHtmlCard(el, request.name, baseReq)?.let { items.add(it) }
                }
                hasNextPage = items.isNotEmpty() &&
                    doc.selectFirst("nav.cg-pager a.cg-forward, a[rel=next]") != null
            }
        } catch (e: Exception) {
            Log.e(TAG, "getMainPage error for ${request.name} (page=$page): ${e.message}")
        }

        val deduped = items.distinctBy { it.url.trimEnd('/').lowercase() }
        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = deduped,
                isHorizontalImages = false
            ),
            hasNext = hasNextPage && deduped.isNotEmpty()
        )
    }

    private fun parseFilmographyItem(
        obj: JSONObject,
        requestName: String,
        requestUrl: String,
        personName: String = ""
    ): SearchResponse? {
        val id = obj.optInt("id", 0)
        if (id == 0) return null

        val rawTitle = cleanTitle(obj.optString("title").ifEmpty { obj.optString("name") }) ?: return null
        val title = if (personName.isNotEmpty()) "$rawTitle ($personName)" else rawTitle
        val posterUrl = resolveImageUrl(
            obj.optString("poster_path").ifEmpty { obj.optString("backdrop_path") },
            tmdbPosterBase
        )
        val year = obj.optString("release_date").take(4).toIntOrNull()
        val rating = obj.optDouble("vote_average", 0.0)
        val tvType = inferTvType(requestName, requestUrl, isTv = false)
        val itemUrl = "$mainUrl/movie/$id/"

        return newMovieSearchResponse(title, itemUrl, tvType) {
            this.posterUrl = posterUrl
            this.year = year
            if (rating > 0) this.score = Score.from10(rating)
        }
    }

    private fun parseShelfItem(
        obj: JSONObject,
        requestName: String,
        requestUrl: String
    ): SearchResponse? {
        val id = obj.optString("id").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: return null
        val title = cleanTitle(obj.optString("title").ifEmpty { obj.optString("name") }) ?: return null
        val type = obj.optString("type", "movie").lowercase()
        val posterUrl = resolveImageUrl(
            obj.optString("poster").ifEmpty { obj.optString("backdrop") },
            tmdbPosterBase
        )
        val year = obj.optString("year").take(4).toIntOrNull()
        val rating = obj.optDouble("rating", 0.0)

        val isTv = type == "tv" || type == "series"
        val itemUrl = if (isTv) "$mainUrl/series/$id/" else "$mainUrl/movie/$id/"
        val tvType = inferTvType(requestName, requestUrl, isTv)

        return if (isTv) {
            newTvSeriesSearchResponse(title, itemUrl, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        } else {
            newMovieSearchResponse(title, itemUrl, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        }
    }

    private fun parseTmdbItem(
        obj: JSONObject,
        fallbackType: String = "movie",
        requestName: String = "",
        requestUrl: String = ""
    ): SearchResponse? {
        if (obj.optBoolean("adult", false)) return null
        val id = obj.optInt("id", 0)
        if (id == 0) return null

        val title = cleanTitle(obj.optString("title").ifEmpty { obj.optString("name") }) ?: return null
        val mediaType = obj.optString("media_type", fallbackType)
        val isTv = mediaType == "tv" || obj.has("first_air_date")

        val posterUrl = resolveImageUrl(
            obj.optString("poster_path").ifEmpty { obj.optString("backdrop_path") },
            tmdbPosterBase
        )
        val date = obj.optString("release_date").ifEmpty { obj.optString("first_air_date") }
        val year = date.take(4).toIntOrNull()
        val rating = obj.optDouble("vote_average", 0.0)

        val itemUrl = if (isTv) "$mainUrl/series/$id/" else "$mainUrl/movie/$id/"
        val tvType = inferTvType(requestName, requestUrl, isTv)

        return if (isTv) {
            newTvSeriesSearchResponse(title, itemUrl, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        } else {
            newMovieSearchResponse(title, itemUrl, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        }
    }

    private fun parseHtmlCard(
        el: Element,
        requestName: String = "",
        requestUrl: String = ""
    ): SearchResponse? {
        val anchor = if (el.tagName().equals("a", ignoreCase = true)) el else el.selectFirst("h3 a, a")
        var href = anchor?.attr("href")?.trim().orEmpty()
        val openAttr = el.attr("data-open").trim()

        if (href.isEmpty() && openAttr.startsWith("tmdb-")) {
            val parts = openAttr.split("-")
            if (parts.size >= 3) {
                val kind = if (parts[1] == "tv") "series" else "movie"
                href = "$mainUrl/$kind/${parts[2]}/"
            }
        }
        if (href.isEmpty()) return null
        val fullUrl = normalizeSiteUrl(href)

        val title = cleanTitle(
            el.selectFirst("h3, .filmTitle")?.text() ?: el.attr("title")
        ) ?: return null

        val img = el.selectFirst("img")
        val rawImg = img?.attr("data-src")?.takeIf { it.isNotBlank() }
            ?: img?.attr("data-lazy-src")?.takeIf { it.isNotBlank() }
            ?: img?.attr("src")
        val poster = resolveImageUrl(rawImg, tmdbPosterBase)
        val yearText = el.selectFirst(".c-in")?.ownText()?.trim()
            ?: el.selectFirst(".c-meta span")?.text()?.trim()
        val year = Regex("""\b(19|20)\d{2}\b""").find(yearText.orEmpty())?.value?.toIntOrNull()
        val isTv = fullUrl.contains("/series/")
        val tvType = inferTvType(requestName, requestUrl, isTv)

        return if (isTv) {
            newTvSeriesSearchResponse(title, fullUrl, tvType) {
                this.posterUrl = poster
                this.year = year
            }
        } else {
            newMovieSearchResponse(title, fullUrl, tvType) {
                this.posterUrl = poster
                this.year = year
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val encodedFilters = URLEncoder.encode("query=$query&page=1", "UTF-8")
        val searchApi = "$mainUrl/wp-json/cinego/v1/feed?feed=/search/multi&filters=$encodedFilters"
        val resultsList = mutableListOf<SearchResponse>()

        try {
            val json = JSONObject(app.get(searchApi, referer = "$mainUrl/").text)
            val results = json.optJSONArray("results") ?: JSONArray()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                if (item.optString("media_type") == "person") continue
                parseTmdbItem(item)?.let { resultsList.add(it) }
            }
        } catch (_: Exception) {
        }

        if (resultsList.isEmpty()) {
            try {
                val doc = app.get("$mainUrl/search/?q=$encodedQuery", referer = "$mainUrl/").document
                doc.select("main .grid a.card, main .grid article.card, article.filmTile").forEach { el ->
                    parseHtmlCard(el)?.let { resultsList.add(it) }
                }
            } catch (_: Exception) {
            }
        }

        return resultsList.distinctBy { it.url.trimEnd('/').lowercase() }
    }

    private suspend fun fetchExtraRecommendations(tmdbId: Int, isTv: Boolean): List<SearchResponse> {
        if (tmdbId == 0) return emptyList()
        val out = mutableListOf<SearchResponse>()

        try {
            val feedPath = if (isTv) "%2Ftv%2F$tmdbId%2Fsimilar" else "%2Fmovie%2F$tmdbId%2Fsimilar"
            val simUrl = "$mainUrl/wp-json/cinego/v1/feed?feed=$feedPath&filters=language%3Den-US%26page%3D1"
            val simJson = JSONObject(app.get(simUrl, referer = "$mainUrl/").text)
            val results = simJson.optJSONArray("results") ?: JSONArray()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                parseTmdbItem(item, if (isTv) "tv" else "movie")?.let { out.add(it) }
            }
        } catch (_: Exception) {
        }

        if (!isTv) {
            for (part in listOf("director", "support")) {
                try {
                    val filmUrl = "$mainUrl/wp-json/cinego-home/v1/filmography?movie=$tmdbId&part=$part"
                    val filmJson = JSONObject(app.get(filmUrl, referer = "$mainUrl/").text)
                    val personName = cleanTitle(filmJson.optString("name")).orEmpty()
                    val films = filmJson.optJSONArray("films") ?: JSONArray()
                    for (i in 0 until films.length()) {
                        val filmObj = films.optJSONObject(i) ?: continue
                        parseFilmographyItem(filmObj, "", "", personName)?.let { out.add(it) }
                    }
                } catch (_: Exception) {
                }
            }
        }

        return out.distinctBy { it.url.trimEnd('/').lowercase() }
    }

    override suspend fun load(url: String): LoadResponse? {
        val targetUrl = normalizeSiteUrl(url)
        val doc = app.get(targetUrl, referer = "$mainUrl/").document
        val seedText = doc.selectFirst("script#cgSeed")?.data()?.trim()

        if (!seedText.isNullOrEmpty()) {
            val seedJson = JSONObject(seedText)
            val kind = seedJson.optString("kind", if (targetUrl.contains("/series/")) "tv" else "movie")
            val item = seedJson.optJSONObject("item") ?: return null

            val tmdbId = item.optInt("id", 0)
            val imdbId = item.optString("imdb_id").takeIf { it.isNotEmpty() && !it.equals("null", true) }
            val title = cleanTitle(item.optString("title").ifEmpty { item.optString("name") }) ?: return null

            val overview = item.optString("overview").takeIf { it.isNotEmpty() && !it.equals("null", true) }
            val posterUrl = resolveImageUrl(
                item.optString("poster_path").ifEmpty { item.optString("backdrop_path") },
                tmdbPosterBase
            )
            val backdropUrl = resolveImageUrl(
                item.optString("backdrop_path").ifEmpty { item.optString("poster_path") },
                tmdbBackdropBase
            )

            val date = item.optString("release_date").ifEmpty { item.optString("first_air_date") }
            val year = date.take(4).toIntOrNull()
            val runtime = item.optInt("runtime", 0).takeIf { it > 0 }
            val rating = item.optDouble("vote_average", 0.0)

            val genres = mutableListOf<String>()
            item.optJSONArray("genres")?.let { genresArr ->
                for (i in 0 until genresArr.length()) {
                    cleanTitle(genresArr.optJSONObject(i)?.optString("name"))?.let { genres.add(it) }
                }
            }

            val htmlRecs = doc.select("section.cgMoreFilms article.filmTile").mapNotNull { tile ->
                parseHtmlCard(tile)
            }

            val recommendations = if (htmlRecs.isNotEmpty()) {
                htmlRecs.distinctBy { it.url.trimEnd('/').lowercase() }
            } else {
                fetchExtraRecommendations(tmdbId, kind == "tv")
            }

            return if (kind == "tv") {
                val episodes = mutableListOf<Episode>()
                item.optJSONArray("seasons")?.let { seasonsArr ->
                    for (i in 0 until seasonsArr.length()) {
                        val sObj = seasonsArr.optJSONObject(i) ?: continue
                        val seasonNum = sObj.optInt("season_number", 0)
                        val epCount = sObj.optInt("episode_count", 0)
                        if (seasonNum <= 0 || epCount <= 0) continue

                        for (epNum in 1..epCount) {
                            val epData = JSONObject().apply {
                                put("type", "tv")
                                put("title", title)
                                put("year", year ?: 0)
                                put("tmdbId", tmdbId)
                                put("imdbId", imdbId ?: "")
                                put("season", seasonNum)
                                put("episode", epNum)
                                put("pageUrl", "$mainUrl/series/$tmdbId/season/$seasonNum/episode/$epNum/")
                            }.toString()

                            episodes.add(
                                newEpisode(epData) {
                                    this.name = "Episode $epNum"
                                    this.season = seasonNum
                                    this.episode = epNum
                                    this.posterUrl = posterUrl
                                }
                            )
                        }
                    }
                }

                newTvSeriesLoadResponse(title, targetUrl, TvType.TvSeries, episodes) {
                    this.posterUrl = posterUrl
                    this.backgroundPosterUrl = backdropUrl
                    this.year = year
                    this.plot = overview
                    this.tags = genres
                    if (rating > 0) this.score = Score.from10(rating)
                    this.recommendations = recommendations
                }
            } else {
                val movieData = JSONObject().apply {
                    put("type", "movie")
                    put("title", title)
                    put("year", year ?: 0)
                    put("tmdbId", tmdbId)
                    put("imdbId", imdbId ?: "")
                    put("pageUrl", targetUrl)
                }.toString()

                newMovieLoadResponse(title, targetUrl, TvType.Movie, movieData) {
                    this.posterUrl = posterUrl
                    this.backgroundPosterUrl = backdropUrl
                    this.year = year
                    this.plot = overview
                    this.duration = runtime
                    this.tags = genres
                    if (rating > 0) this.score = Score.from10(rating)
                    this.recommendations = recommendations
                }
            }
        }

        val title = cleanTitle(doc.selectFirst("h1, #mTitle")?.text() ?: doc.title().substringBefore("|"))
            ?: return null
        val plot = doc.selectFirst(".cg-copy p, #mSyn")?.text()?.trim()
        val poster = resolveImageUrl(doc.selectFirst("img.cg-cover, #mPoster")?.attr("src"), tmdbPosterBase)
        val backdrop = resolveImageUrl(doc.selectFirst("img.cg-backdrop, #mBackdrop")?.attr("src"), tmdbBackdropBase)

        val isTv = targetUrl.contains("/series/")
        val tmdbId = Regex("""/(?:movie|series)/(\d+)""").find(targetUrl)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val seMatch = Regex("""/season/(\d+)/episode/(\d+)""").find(targetUrl)
        val seasonNum = seMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        val episodeNum = seMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 1

        val data = JSONObject().apply {
            put("type", if (isTv) "tv" else "movie")
            put("title", title)
            put("tmdbId", tmdbId)
            put("season", seasonNum)
            put("episode", episodeNum)
            put("pageUrl", targetUrl)
        }.toString()

        return if (isTv) {
            val ep = newEpisode(data) {
                this.name = "Episode $episodeNum"
                this.season = seasonNum
                this.episode = episodeNum
                this.posterUrl = poster
            }
            newTvSeriesLoadResponse(title, targetUrl, TvType.TvSeries, listOf(ep)) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
            }
        } else {
            newMovieLoadResponse(title, targetUrl, TvType.Movie, data) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
            }
        }
    }

    private fun extractUrlsFromJson(raw: String, serverKey: String? = null): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("http")) return listOf(trimmed)

        val found = mutableListOf<String>()
        val urlRegex = Regex("""https?://[^\s"'<>\\]+""")

        fun collectAny(value: Any?) {
            when (value) {
                is String -> {
                    val clean = value.replace("\\/", "/").replace("\\u0026", "&").trim()
                    if (clean.startsWith("http://") || clean.startsWith("https://")) {
                        found.add(clean)
                    }
                }
                is JSONObject -> {
                    if (serverKey != null && value.has(serverKey)) {
                        collectAny(value.opt(serverKey))
                    }
                    val iter = value.keys()
                    while (iter.hasNext()) {
                        collectAny(value.opt(iter.next()))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until value.length()) {
                        collectAny(value.opt(i))
                    }
                }
            }
        }

        try {
            when {
                trimmed.startsWith("{") -> collectAny(JSONObject(trimmed))
                trimmed.startsWith("[") -> collectAny(JSONArray(trimmed))
                else -> urlRegex.findAll(trimmed).forEach {
                    found.add(it.value.replace("\\/", "/").replace("\\u0026", "&"))
                }
            }
        } catch (_: Exception) {
            urlRegex.findAll(trimmed).forEach {
                found.add(it.value.replace("\\/", "/").replace("\\u0026", "&"))
            }
        }

        return found
            .filter {
                !it.contains("image.tmdb.org") &&
                    !it.endsWith(".jpg", true) &&
                    !it.endsWith(".png", true) &&
                    !it.endsWith(".webp", true)
            }
            .map { fixUrl(it) }
            .distinct()
    }

    private suspend fun addDirectCineGoLink(
        out: MutableList<ExtractorLink>,
        label: String,
        url: String,
        referer: String,
        qualityInt: Int = Qualities.Unknown.value
    ) {
        val isHls = url.contains(".m3u8", true)
        out.add(
            newExtractorLink(
                source = name,
                name = "$name · $label",
                url = url,
                type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = referer
                this.quality = qualityInt
                this.headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Referer" to referer,
                    "Origin" to referer.trimEnd('/')
                )
            }
        )
    }

    private suspend fun wrapLinks(
        rawLinks: List<ExtractorLink>,
        serverLabel: String,
        out: MutableList<ExtractorLink>
    ) {
        rawLinks.forEachIndexed { idx, link ->
            val cleaned = link.name
                .replace(Regex("""^(CineGoHD|Play4u|Elysianora)\s*(·|-)?\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
            val finalName = if (cleaned.isNotEmpty()) {
                "$name · $serverLabel ($cleaned)"
            } else {
                "$name · $serverLabel ${idx + 1}"
            }
            out.add(
                newExtractorLink(
                    source = name,
                    name = finalName,
                    url = link.url,
                    type = link.type
                ) {
                    this.referer = link.referer
                    this.quality = link.quality
                    this.headers = link.headers
                    this.extractorData = link.extractorData
                }
            )
        }
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun decodeBingeConfig(html: String): String? {
        val k = Regex("""\bk=\[([0-9,\s]+)\]""").find(html)?.groupValues?.get(1)
            ?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: return null
        val d = Regex("""\bd=\[([0-9,\s]+)\]""").find(html)?.groupValues?.get(1)
            ?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: return null
        if (k.isEmpty() || d.isEmpty()) return null
        val raw = ByteArray(d.size) { (d[it] xor k[it % k.size]).toByte() }
        return String(raw, Charsets.UTF_8)
    }

    private fun decryptBinge(enc: String, ticket: String): String? {
        return try {
            val key = sha256((bingeSalt + ticket).toByteArray(Charsets.UTF_8))
            val norm = enc.trim().replace('-', '+').replace('_', '/')
            val padded = norm + "=".repeat((4 - norm.length % 4) % 4)
            val data = Base64.decode(padded, Base64.DEFAULT)
            if (data.size <= 16) return null
            val iv = data.copyOfRange(0, 16)
            val body = data.copyOfRange(16, data.size)
            val out = ByteArray(body.size)
            var offset = 0
            var counter = 0
            while (offset < body.size) {
                val block = sha256(
                    key + iv + byteArrayOf(
                        (counter ushr 24).toByte(),
                        (counter ushr 16).toByte(),
                        (counter ushr 8).toByte(),
                        counter.toByte()
                    )
                )
                val n = minOf(32, body.size - offset)
                for (i in 0 until n) out[offset + i] = (body[offset + i].toInt() xor block[i].toInt()).toByte()
                offset += n
                counter++
            }
            String(out, Charsets.UTF_8).takeIf { it.trimStart().startsWith("{") }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun bingeApiJson(path: String, ticket: String): JSONObject? {
        return try {
            val text = app.get(
                "$bingeBase$path",
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Accept" to "application/json",
                    "X-BB-Player" to "1",
                    "X-BB-Ticket" to ticket
                ),
                timeout = 15L
            ).text
            if (text.trimStart().startsWith("{")) JSONObject(text) else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun resolveBingeApi(
        type: String,
        tmdbId: Int,
        imdbId: String,
        season: Int,
        episode: Int,
        collectedSubs: MutableList<SubtitleFile>,
        collectedLinks: MutableList<ExtractorLink>
    ) {
        val id = if (tmdbId > 0) tmdbId.toString() else imdbId.takeIf { it.startsWith("tt") } ?: return
        val embedUrl = if (type == "tv") {
            "$bingeBase/embed/tv/$id/$season/$episode"
        } else {
            "$bingeBase/embed/movie/$id"
        }
        try {
            val html = app.get(
                embedUrl,
                headers = mapOf("User-Agent" to USER_AGENT, "Referer" to bingeHome),
                timeout = 15L
            ).text
            val ticketRegex = Regex("""ticket:\s*"([^"]+)"""")
            val config = if (ticketRegex.containsMatchIn(html)) html else decodeBingeConfig(html) ?: return
            val ticket = ticketRegex.find(config)?.groupValues?.get(1) ?: return
            val srcEnc = bingeApiJson("/api/player/sources", ticket)?.optString("enc").orEmpty()
            val sources = decryptBinge(srcEnc, ticket)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
            if (!sources.optBoolean("ok", false)) return
            val servers = sources.optJSONArray("servers") ?: return
            val entries = mutableListOf<Pair<String, String>>()
            for (i in 0 until servers.length()) {
                val s = servers.optJSONObject(i) ?: continue
                val src = s.optString("source_url").ifBlank { s.optString("sourceUrl") }.takeIf { it.isNotBlank() } ?: continue
                entries.add(s.optString("label").ifBlank { "Binge ${i + 1}" } to src)
            }
            coroutineScope {
                val gate = Semaphore(4)
                entries.distinctBy { it.second }.map { (label, src) ->
                    async {
                        gate.withPermit {
                            val path = "/api/player/resolve?src=" + URLEncoder.encode(src, "UTF-8")
                            val enc = withTimeoutOrNull(12_000L) {
                                bingeApiJson(path, ticket)?.optString("enc")
                            } ?: return@withPermit
                            val resolved = decryptBinge(enc, ticket)?.let { runCatching { JSONObject(it) }.getOrNull() }
                                ?: return@withPermit
                            if (!resolved.optBoolean("ok", false)) return@withPermit
                            val url = resolved.optString("url").takeIf { it.startsWith("http") } ?: return@withPermit
                            val q = Regex("""(\d{3,4})p""").find(resolved.optString("quality"))
                                ?.groupValues?.get(1)?.toIntOrNull() ?: Qualities.Unknown.value
                            addDirectCineGoLink(collectedLinks, "Binge · $label", url, "$bingeBase/", q)
                            resolved.optJSONArray("subtitles")?.let { arr ->
                                for (i in 0 until arr.length()) {
                                    val s = arr.optJSONObject(i) ?: continue
                                    val su = s.optString("url").takeIf { it.startsWith("http") } ?: continue
                                    collectedSubs.add(newSubtitleFile(s.optString("label").ifBlank { "English" }, su))
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "resolveBingeApi error [$id]: ${e.message}")
        }
    }

    private suspend fun resolvePlay4uCandidates(
        type: String,
        title: String,
        year: Int,
        tmdbId: Int,
        imdbId: String,
        season: Int,
        episode: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        collectedLinks: MutableList<ExtractorLink>
    ) {
        val dynamicHost = getRemoteDomain("play4u")?.takeIf { it.contains("play4u") }
        val hosts = (listOfNotNull(dynamicHost) + play4uFallbackHosts).distinct()
        val candidates = linkedSetOf<String>()

        for (host in hosts) {
            if (title.isNotBlank()) {
                try {
                    val encoded = URLEncoder.encode(title, "UTF-8")
                    val mediaFilter = if (type == "tv") "series" else "movie"
                    val searchUrl = "$host/api/search.php?q=$encoded&page=1&per_page=8&type=$mediaFilter"
                    val res = app.get(searchUrl, referer = "$host/", timeout = 12L)
                    if (res.isSuccessful) {
                        val items = JSONObject(res.text).optJSONArray("items") ?: JSONArray()
                        val normTitle = title.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
                        val ranked = (0 until items.length()).mapNotNull { idx ->
                            val item = items.optJSONObject(idx) ?: return@mapNotNull null
                            val watch = item.optString("watch", "").trim()
                            if (!watch.startsWith("/")) return@mapNotNull null
                            val itemTitle = item.optString("title", "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
                            val itemYear = item.optString("year", "").take(4).toIntOrNull() ?: 0
                            var score = 0
                            if (itemTitle == normTitle) score += 20
                            else if (normTitle.isNotEmpty() && (itemTitle.contains(normTitle) || normTitle.contains(itemTitle))) score += 10
                            if (year > 0 && itemYear == year) score += 10
                            "$host$watch" to score
                        }.sortedByDescending { it.second }
                        ranked.take(2).forEach { candidates.add(it.first) }
                    }
                } catch (_: Exception) {
                }
            }
            if (imdbId.isNotBlank()) candidates.add("$host/watch/$imdbId")
            if (tmdbId > 0) {
                candidates.add(
                    if (type == "tv") "$host/watch/tv/$tmdbId/$season/$episode"
                    else "$host/watch/movie/$tmdbId"
                )
            }
        }

        for (watchUrl in candidates.take(6)) {
            val raw = Collections.synchronizedList(mutableListOf<ExtractorLink>())
            play4uExtractor.getUrl(watchUrl, "$watchUrl/", subtitleCallback) { raw.add(it) }
            if (raw.isNotEmpty()) {
                wrapLinks(raw, "Play4u", collectedLinks)
                break
            }
        }
    }

    private suspend fun resolveHdhubMatch(
        title: String,
        imdbId: String,
        collectedSubs: MutableList<SubtitleFile>,
        collectedLinks: MutableList<ExtractorLink>
    ) {
        val query = imdbId.takeIf { it.startsWith("tt") } ?: title.takeIf { it.isNotBlank() } ?: return
        try {
            val base = getHdhubDomain()
            val enc = URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://search.pingora.fyi/collections/post/documents/search?q=$enc&query_by=post_title,imdb_id&limit=3"
            val text = app.get(searchUrl, headers = mapOf("User-Agent" to USER_AGENT, "Referer" to "$base/"), timeout = 12L).text
            val hits = JSONObject(text).optJSONArray("hits") ?: return
            val docObj = hits.optJSONObject(0)?.optJSONObject("document") ?: return
            val permalink = docObj.optString("permalink").takeIf { it.isNotBlank() } ?: return
            val path = runCatching { URI(permalink).path }.getOrNull()
            val postUrl = if (!path.isNullOrBlank()) "$base$path" else permalink
            val html = app.get(postUrl, headers = mapOf("User-Agent" to USER_AGENT, "Referer" to "$base/"), timeout = 15L).text
            val soup = Jsoup.parse(html, postUrl)
            val watchHosts = listOf("vidaraa", "hubstream", "hubcdn", "playdrive", "play4u")
            val anchors = soup.select("a[href]").mapNotNull { a ->
                val href = a.absUrl("href").ifBlank { a.attr("href") }
                val host = runCatching { URI(href).host?.lowercase().orEmpty() }.getOrDefault("")
                if (href.startsWith("http") && watchHosts.any { it in host }) href to host else null
            }.distinctBy { it.first }.take(6)

            for ((href, host) in anchors) {
                when {
                    "vidaraa" in host -> {
                        val code = href.substringBefore("?").trimEnd('/').substringAfterLast('/')
                        if (code.isNotBlank()) {
                            val body = JSONObject().put("filecode", code).put("device", "android").toString()
                                .toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
                            val res = app.post("https://vidaraa.cc/api/stream", headers = mapOf("User-Agent" to USER_AGENT, "Referer" to href), requestBody = body, timeout = 15L)
                            val obj = JSONObject(res.text)
                            val stream = obj.optString("streaming_url")
                            if (stream.startsWith("http")) {
                                addDirectCineGoLink(collectedLinks, "HDHub · Vidaraa", stream, "https://vidaraa.cc/")
                            }
                            val sub = obj.optJSONArray("subtitles")?.optJSONObject(0)?.optString("file_path")
                            if (!sub.isNullOrBlank() && sub.startsWith("http")) {
                                collectedSubs.add(newSubtitleFile("English", sub))
                            }
                        }
                    }
                    "hubstream" in host -> {
                        val hash = href.substringAfter("#", "").substringBefore("&")
                        if (hash.isNotBlank()) {
                            val res = app.get("https://hubstream.art/api/public/resolve?file1=" + URLEncoder.encode(hash, "UTF-8"), timeout = 15L)
                            val target = JSONObject(res.text).optString("url")
                            if (target.startsWith("http")) {
                                addDirectCineGoLink(collectedLinks, "HDHub · HubStream", target, "$base/")
                            }
                        }
                    }
                    "hubcdn" in host -> {
                        val pageHtml = app.get(href, headers = mapOf("User-Agent" to USER_AGENT, "Referer" to "$base/"), timeout = 15L).text
                        val reurl = Regex("""var\s+reurl\s*=\s*"([^"]+)"""").find(pageHtml)?.groupValues?.get(1)
                        val link = reurl?.let { Regex("""link=(https?://[^&"']+)""").find(it)?.groupValues?.get(1) }
                            ?.let { URLDecoder.decode(it, "UTF-8") }
                        if (!link.isNullOrBlank() && link.startsWith("http")) {
                            addDirectCineGoLink(collectedLinks, "HDHub · Instant", link, "$base/")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, "resolveHdhubMatch error [$query]: ${e.message}")
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val json = JSONObject(data)
        val type = json.optString("type", "movie")
        val title = json.optString("title", "")
        val year = json.optInt("year", 0)
        val tmdbId = json.optInt("tmdbId", 0)
        val imdbId = json.optString("imdbId", "")
        val season = json.optInt("season", 1)
        val episode = json.optInt("episode", 1)
        val pageUrl = normalizeSiteUrl(json.optString("pageUrl", mainUrl))

        if (tmdbId == 0 && title.isBlank()) return false

        val commonHeaders = mapOf("User-Agent" to USER_AGENT, "Referer" to pageUrl)
        val collectedLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val collectedSubs = Collections.synchronizedList(mutableListOf<SubtitleFile>())

        coroutineScope {
            val dmJob = async {
                if (type == "movie" && tmdbId > 0) {
                    try {
                        val dlRes = app.get("$mainUrl/wp-json/cghddm/v1/movie/$tmdbId", headers = commonHeaders, timeout = 15L).text
                        for (downloadUrl in extractUrlsFromJson(dlRes)) {
                            when {
                                downloadUrl.contains(".m3u8", true) || downloadUrl.contains(".mp4", true) || downloadUrl.contains(".mkv", true) ->
                                    addDirectCineGoLink(collectedLinks, "Direct DL", downloadUrl, pageUrl)
                                downloadUrl.contains("elysianora.top", true) -> {
                                    val raw = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                    elysianoraExtractor.getUrl(downloadUrl, pageUrl, subtitleCallback) { raw.add(it) }
                                    wrapLinks(raw, "Direct DL", collectedLinks)
                                }
                                else -> {
                                    val raw = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                    loadExtractor(downloadUrl, pageUrl, subtitleCallback) { raw.add(it) }
                                    wrapLinks(raw, "Direct DL", collectedLinks)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "cghddm error for $tmdbId: ${e.message}")
                    }
                }
            }

            val availJobs = listOf("binge" to "Server 1", "play4u" to "Server 2").map { (key, label) ->
                async {
                    if (tmdbId == 0) return@async
                    try {
                        val availUrl = if (type == "tv") {
                            "$mainUrl/wp-json/cinego/v1/availability?type=tv&id=$tmdbId&season=$season&episode=$episode&server=$key"
                        } else {
                            "$mainUrl/wp-json/cinego/v1/availability?type=movie&id=$tmdbId&server=$key"
                        }
                        val res = app.get(availUrl, headers = commonHeaders, timeout = 15L).text
                        for (embedUrl in extractUrlsFromJson(res, key)) {
                            when {
                                embedUrl.contains(".m3u8", true) || embedUrl.contains(".mp4", true) || embedUrl.contains(".mkv", true) ->
                                    addDirectCineGoLink(collectedLinks, label, embedUrl, pageUrl)
                                key == "play4u" || embedUrl.contains("play4u.", true) -> {
                                    val raw = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                    play4uExtractor.getUrl(embedUrl, pageUrl, subtitleCallback) { raw.add(it) }
                                    wrapLinks(raw, label, collectedLinks)
                                }
                                embedUrl.contains("elysianora.top", true) -> {
                                    val raw = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                    elysianoraExtractor.getUrl(embedUrl, pageUrl, subtitleCallback) { raw.add(it) }
                                    wrapLinks(raw, label, collectedLinks)
                                }
                                else -> {
                                    val raw = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                    loadExtractor(embedUrl, pageUrl, subtitleCallback) { raw.add(it) }
                                    wrapLinks(raw, label, collectedLinks)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "availability [$key] error for $tmdbId: ${e.message}")
                    }
                }
            }

            val bingeJob = async {
                resolveBingeApi(type, tmdbId, imdbId, season, episode, collectedSubs, collectedLinks)
            }

            val play4uJob = async {
                resolvePlay4uCandidates(type, title, year, tmdbId, imdbId, season, episode, subtitleCallback, collectedLinks)
            }

            val hdhubJob = async {
                resolveHdhubMatch(title, imdbId, collectedSubs, collectedLinks)
            }

            (listOf(dmJob, bingeJob, play4uJob, hdhubJob) + availJobs).awaitAll()
        }

        collectedSubs.distinctBy { it.url }.forEach { subtitleCallback(it) }
        val uniqueLinks = collectedLinks.distinctBy { it.url }
        uniqueLinks.forEach { callback(it) }
        return uniqueLinks.isNotEmpty()
    }
}

