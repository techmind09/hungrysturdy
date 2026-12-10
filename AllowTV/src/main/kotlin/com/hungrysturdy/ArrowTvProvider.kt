package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class ArrowTvProvider : MainAPI() {

    companion object {
        // Updated active domains with fallbacks
        private val SSR_DOMAINS = listOf(
            "https://netmirror.center",
            "https://netmirror.fyi",
            "https://netmirrors.pro",
            "https://netmirror.live",
            "https://netmirror.ltd"
        )
        private const val SPA_DOMAIN = "https://netmirror.show"

        @Volatile
        private var cachedSsrDomain: String? = null

        @Volatile
        private var cachedSpaApiBase: String? = null

        private val ALL_UNIFIED_CATEGORIES = listOf(
            // Core & Highlights
            "/new-releases/" to "New Releases",
            "/top-10/" to "Top 10",
            "/movies/" to "Movies",
            "/web-series/" to "Web Series",
            "/browse/trending/" to "Trending Now",

            // Hindi & Bollywood
            "/browse/hindi-movies/" to "Hindi Movies",
            "/browse/hindi-web-series/" to "Hindi Web Series",
            "/browse/bollywood-thriller-movies/" to "Bollywood Thrillers",
            "/browse/bollywood-horror-movies/" to "Bollywood Horror",
            "/browse/indian-crime-thriller-series/" to "Indian Crime Series",

            // Hindi Dubbed
            "/browse/south-indian-movies-in-hindi/" to "South Movies in Hindi",
            "/browse/hollywood-movies-in-hindi/" to "Hollywood in Hindi",
            "/browse/hollywood-web-series-in-hindi/" to "Hollywood Series in Hindi",
            "/browse/korean-dramas-in-hindi/" to "K-Dramas in Hindi",
            "/browse/anime-in-hindi/" to "Anime in Hindi",
            "/browse/turkish-dramas-in-hindi/" to "Turkish Dramas in Hindi",
            "/browse/chinese-dramas-in-hindi/" to "Chinese Dramas in Hindi",

            // Original International & Anime
            "/browse/hollywood-movies/" to "Hollywood Movies",
            "/browse/english-web-series/" to "English Web Series",
            "/browse/korean-dramas/" to "Korean Dramas",
            "/browse/anime/" to "Anime",
            "/browse/pakistani-dramas/" to "Pakistani Dramas",

            // Indian Regional Languages
            "/browse/telugu-movies/" to "Telugu Movies",
            "/browse/tamil-movies/" to "Tamil Movies",
            "/browse/malayalam-movies/" to "Malayalam Movies",
            "/browse/kannada-movies/" to "Kannada Movies",
            "/browse/punjabi-movies/" to "Punjabi Movies",
            "/browse/marathi-movies/" to "Marathi Movies",
            "/browse/bengali-movies/" to "Bengali Movies",
            "/browse/gujarati-movies/" to "Gujarati Movies",
            "/browse/bhojpuri-movies/" to "Bhojpuri Movies",

            // Standard Genres
            "/browse/action-movies/" to "Action",
            "/browse/thriller-movies/" to "Thriller & Suspense",
            "/browse/horror-movies/" to "Horror Movies",
            "/browse/comedy-movies/" to "Comedy",
            "/browse/romance-movies/" to "Romance",
            "/browse/sci-fi-movies/" to "Sci-Fi & Fantasy",
            "/browse/kids-movies/" to "Kids & Family",
            "/browse/documentaries/" to "Documentaries",

            // netmirror.show Exclusive Collections & Countries
            "spa:genre:SuperHero-Movies" to "SuperHero Movies",
            "spa:genre:Marvel-Studio-Movies" to "Marvel Studio Movies",
            "spa:genre:DC-Studio-Movies" to "DC Studio Movies",
            "spa:genre:Mega-Beasts-Monster" to "Mega Beasts (Monster)",
            "spa:genre:Zombie-Movies" to "Zombie Movies",
            "spa:genre:Disaster-And-Rescue" to "Disaster & Rescue",
            "spa:country:Korea" to "Korean Content",
            "spa:country:Japan" to "Japanese Content",
            "spa:country:Turkey" to "Turkish Content"
        ).distinctBy { (route, _) ->
            route.trim().lowercase().trimEnd('/')
        }.distinctBy { (_, title) ->
            title.trim().lowercase()
        }
    }

    override var mainUrl = SSR_DOMAINS.first()
    override var name = "ArrowTV"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AsianDrama
    )

    private val cfInterceptor = CloudflareKiller()

    override val mainPage = mainPageOf(
        *ALL_UNIFIED_CATEGORIES.toTypedArray()
    )

    private suspend fun getReferer(): Map<String, String>? {
        val active = getWorkingSsrDomain()
        return if (active.isNotBlank()) mapOf("Referer" to "$active/") else null
    }

    private suspend fun getWorkingSsrDomain(): String {
        cachedSsrDomain?.let { return it }

        for (domain in SSR_DOMAINS) {
            try {
                val res = app.get(
                    domain,
                    interceptor = cfInterceptor,
                    timeout = 12L
                )
                if (res.code in 200..399 &&
                    res.text.contains("NetMirror", ignoreCase = true) &&
                    !res.text.contains("loadingSkeleton")
                ) {
                    cachedSsrDomain = domain
                    mainUrl = domain
                    return domain
                }
            } catch (_: Exception) {
            }
        }
        return SSR_DOMAINS.first()
    }

    private suspend fun getSpaApiBase(): String? {
        cachedSpaApiBase?.let { return it }
        try {
            val html = app.get(SPA_DOMAIN, interceptor = cfInterceptor, timeout = 10L).text
            val scriptPath = Regex("""src=["'](/assets/index-[^"']+\.js)["']""")
                .find(html)?.groupValues?.getOrNull(1) ?: return null

            val jsCode = app.get("$SPA_DOMAIN$scriptPath", interceptor = cfInterceptor, timeout = 12L).text
            val apiMatch = Regex("""["'](https://[a-zA-Z0-9.-]+(?:/api|/v\d+)?)["']""")
                .findAll(jsCode)
                .map { it.groupValues[1] }
                .firstOrNull { url ->
                    !url.contains("themoviedb.org") &&
                    !url.contains("googletagmanager.com") &&
                    !url.contains("cloudflareinsights.com") &&
                    !url.contains("llvpn.com") &&
                    !url.contains("w3.org")
                }

            if (!apiMatch.isNullOrBlank()) {
                cachedSpaApiBase = apiMatch.trimEnd('/')
                return cachedSpaApiBase
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun resolveUrl(baseUrl: String, path: String): String {
        return when {
            path.startsWith("http://") || path.startsWith("https://") -> path
            path.startsWith("//") -> "https:$path"
            path.startsWith("/") -> "$baseUrl$path"
            else -> "$baseUrl/$path"
        }
    }

    private suspend fun fetchSsrDocument(pathOrUrl: String): Pair<String, Document> {
        val activeBase = getWorkingSsrDomain()
        val orderedBases = listOf(activeBase) + SSR_DOMAINS.filter { it != activeBase }

        var lastError: String? = null
        for (base in orderedBases) {
            try {
                val targetUrl = if (pathOrUrl.startsWith("http")) {
                    val uriPath = pathOrUrl.substringAfter("://").substringAfter("/", "")
                    "$base/$uriPath"
                } else {
                    resolveUrl(base, pathOrUrl)
                }

                val response = app.get(
                    targetUrl,
                    interceptor = cfInterceptor,
                    headers = mapOf(
                        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                        "Referer" to "$base/"
                    ),
                    timeout = 15L
                )

                if (response.code in 200..399 && !response.text.contains("loadingSkeleton")) {
                    cachedSsrDomain = base
                    mainUrl = base
                    return base to response.document
                } else {
                    lastError = "HTTP ${response.code} on $base"
                }
            } catch (e: Exception) {
                lastError = "${e.javaClass.simpleName}: ${e.message}"
            }
        }
        throw ErrorLoadingException("NetMirror unreachable ($lastError). CloudStream Settings me DNS-over-HTTPS (Cloudflare) ON karein.")
    }

    private suspend fun parseSpaJsonList(jsonText: String, baseUrl: String): List<SearchResponse> {
        val results = mutableListOf<SearchResponse>()
        try {
            val root = JSONObject(jsonText)
            val arr = root.optJSONArray("results")
                ?: root.optJSONArray("data")
                ?: root.optJSONObject("data")?.optJSONArray("results")
                ?: return emptyList()

            val referer = getReferer()

            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val tmdbId = item.optString("tmdb_id").ifBlank { item.optString("id") }
                val title = item.optString("title").ifBlank { item.optString("name") }
                if (tmdbId.isBlank() || title.isBlank()) continue

                val mediaType = item.optString("media_type").ifBlank {
                    if (item.has("first_air_date") || item.optString("type") == "tv") "tv" else "movie"
                }
                val posterPath = item.optString("poster_path").ifBlank { item.optString("poster") }
                val posterUrl = when {
                    posterPath.startsWith("http") -> posterPath
                    posterPath.startsWith("/") -> "https://image.tmdb.org/t/p/w500$posterPath"
                    else -> null
                }
                val rating = item.optDouble("vote_average", 0.0).takeIf { it > 0.0 }
                val watchUrl = "$baseUrl/watch-tmdb/$tmdbId?type=$mediaType"

                if (mediaType == "tv") {
                    results.add(
                        newTvSeriesSearchResponse(title, watchUrl, TvType.TvSeries) {
                            this.posterUrl = posterUrl
                            this.score = rating?.let { Score.from10(it) }
                            this.posterHeaders = referer
                        }
                    )
                } else {
                    results.add(
                        newMovieSearchResponse(title, watchUrl, TvType.Movie) {
                            this.posterUrl = posterUrl
                            this.score = rating?.let { Score.from10(it) }
                            this.posterHeaders = referer
                        }
                    )
                }
            }
        } catch (_: Exception) {
        }
        return results
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val route = request.data

        if (route.startsWith("spa:")) {
            val parts = route.split(":")
            val filterKey = parts.getOrNull(1).orEmpty()
            val filterVal = parts.getOrNull(2).orEmpty()
            val ssrBase = getWorkingSsrDomain()

            val spaApi = getSpaApiBase()
            if (!spaApi.isNullOrBlank()) {
                try {
                    val apiRes = app.get(
                        "$spaApi/discover?$filterKey=$filterVal&page=$page",
                        interceptor = cfInterceptor,
                        headers = mapOf("Referer" to "$SPA_DOMAIN/"),
                        timeout = 10L
                    )
                    if (apiRes.code == 200) {
                        val spaItems = parseSpaJsonList(apiRes.text, ssrBase).distinctBy { it.url }
                        if (spaItems.isNotEmpty()) {
                            return newHomePageResponse(
                                list = HomePageList(request.name, spaItems, isHorizontalImages = true),
                                hasNext = spaItems.size >= 10
                            )
                        }
                    }
                } catch (_: Exception) {
                }
            }

            val queryTerm = filterVal.replace("-", " ")
            val encoded = java.net.URLEncoder.encode(queryTerm, "UTF-8")
            val (baseUrl, doc) = fetchSsrDocument("/search?q=$encoded&page=$page")
            val fallbackItems = doc.select("a.js-card, a.ts, .t10 a").mapNotNull {
                it.toSearchResponse(baseUrl)
            }.distinctBy {
                it.url.substringAfter("://").substringAfter("/").substringBefore("?").trimEnd('/')
            }

            return newHomePageResponse(
                list = HomePageList(request.name, fallbackItems, isHorizontalImages = true),
                hasNext = fallbackItems.size >= 12
            )
        }

        val pageSuffix = if (page > 1) "?page=$page" else ""
        val (baseUrl, doc) = fetchSsrDocument("$route$pageSuffix")

        val items = doc.select("a.js-card, .t10 a").mapNotNull { card ->
            card.toSearchResponse(baseUrl)
        }.distinctBy {
            it.url.substringAfter("://").substringAfter("/").substringBefore("?").trimEnd('/')
        }

        return newHomePageResponse(
            list = HomePageList(request.name, items, isHorizontalImages = true),
            hasNext = items.size >= 12
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")
        val (baseUrl, doc) = fetchSsrDocument("/search?q=$encodedQuery")

        val combined = mutableListOf<SearchResponse>()
        combined.addAll(
            doc.select("a.js-card, a.ts, .t10 a").mapNotNull { it.toSearchResponse(baseUrl) }
        )

        val spaApi = getSpaApiBase()
        if (!spaApi.isNullOrBlank()) {
            try {
                val res = app.get(
                    "$spaApi/search?query=$encodedQuery",
                    interceptor = cfInterceptor,
                    headers = mapOf("Referer" to "$SPA_DOMAIN/"),
                    timeout = 8L
                )
                if (res.code == 200) {
                    combined.addAll(parseSpaJsonList(res.text, baseUrl))
                }
            } catch (_: Exception) {
            }
        }

        return combined.distinctBy {
            it.url.substringAfter("://").substringAfter("/").substringBefore("?").trimEnd('/')
        }
    }

    private suspend fun Element.toSearchResponse(baseUrl: String): SearchResponse? {
        val href = attr("href").takeIf { it.isNotBlank() } ?: return null
        val fullUrl = resolveUrl(baseUrl, href)

        val title = attr("data-title").takeIf { it.isNotBlank() }
            ?: attr("aria-label").replace(Regex("\\s*\\(\\d{4}\\)\\s*$"), "").takeIf { it.isNotBlank() }
            ?: selectFirst(".c-title, .ts-t, .title")?.text()?.trim()
            ?: return null

        val poster = attr("data-poster").takeIf { it.isNotBlank() }
            ?: selectFirst("img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }

        val typeAttr = attr("data-type").lowercase()
        val year = attr("data-year").toIntOrNull()
        val rating = attr("data-rating").toDoubleOrNull()
        val referer = getReferer()

        val isSeries = typeAttr == "tv" ||
                href.contains("/tv/", ignoreCase = true) ||
                href.contains("type=tv", ignoreCase = true) ||
                selectFirst(".c-ov-m")?.text()?.contains("TV show", ignoreCase = true) == true ||
                title.contains(Regex("S\\d+", RegexOption.IGNORE_CASE))

        return if (isSeries) {
            newTvSeriesSearchResponse(title, fullUrl, TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
                this.score = rating?.let { Score.from10(it) }
                this.posterHeaders = referer
            }
        } else {
            newMovieSearchResponse(title, fullUrl, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                this.score = rating?.let { Score.from10(it) }
                this.posterHeaders = referer
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val (baseUrl, doc) = fetchSsrDocument(url)

        val articleEl = doc.selectFirst("article.td, article.tp")
        val articleTmdbId = articleEl?.attr("data-tm").orEmpty()

        val isLikelyTv = url.contains("type=tv", ignoreCase = true) ||
                url.contains("/tv/", ignoreCase = true) ||
                doc.select("#season-select, .td-se, #episode-grid").isNotEmpty()

        val playHref = doc.selectFirst("a.td-play, a.hero-play, a.btn-play, a[href^='/play/'], a[href^='/watch-tmdb/']")
            ?.attr("href")

        var playerDoc = doc
        if (!url.contains("/play/") && !url.contains("/watch-tmdb/")) {
            val targetPlayerPath = playHref?.takeIf { it.isNotBlank() }
                ?: if (articleTmdbId.isNotBlank()) {
                    "/watch-tmdb/$articleTmdbId?type=${if (isLikelyTv) "tv" else "movie"}"
                } else null

            if (!targetPlayerPath.isNullOrBlank()) {
                try {
                    playerDoc = fetchSsrDocument(targetPlayerPath).second
                } catch (_: Exception) {
                    if (articleTmdbId.isNotBlank()) {
                        try {
                            playerDoc = fetchSsrDocument(
                                "/watch-tmdb/$articleTmdbId?type=${if (isLikelyTv) "tv" else "movie"}"
                            ).second
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

        val configEl = playerDoc.selectFirst("#player-config")

        val title = configEl?.attr("data-title")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1.td-name, h1.sr, .nmw-title, .nmw-info-title, .td-det h2, h1")?.text()?.trim()
            ?: return null

        val tmdbId = configEl?.attr("data-tmdbid")?.takeIf { it.isNotBlank() }
            ?: Regex("/watch-tmdb/(\\d+)").find(url)?.groupValues?.getOrNull(1)
            ?: articleTmdbId

        val typeAttr = configEl?.attr("data-type")?.lowercase()
            ?: if (isLikelyTv || configEl?.attr("data-istv") == "1") "tv" else "movie"

        val poster = configEl?.attr("data-poster")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property='og:image']")?.attr("content")

        val backdrop = configEl?.attr("data-backdrop")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".td-bg img.bg, .hero-img")?.attr("src")

        val detailsMap = mutableMapOf<String, String>()
        doc.select(".td-det dl dt").forEach { dt ->
            val key = dt.text().trim().lowercase()
            val ddVal = dt.nextElementSibling()?.text()?.trim().orEmpty()
            if (key.isNotBlank() && ddVal.isNotBlank()) {
                detailsMap[key] = ddVal
            }
        }

        val year = configEl?.attr("data-year")?.toIntOrNull()
            ?: detailsMap["release year"]?.toIntOrNull()
            ?: doc.select(".td-meta span, .nmw-meta span, .nmw-info-meta span")
                .firstNotNullOfOrNull { it.text().trim().toIntOrNull() }

        val plot = doc.selectFirst(".td-desc, .td-det p, .nmw-info-ov")?.text()?.trim()

        val tags = detailsMap["genre"]?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
            ?: doc.select(".td-meta span").lastOrNull()?.text()?.split(",")?.map { it.trim() }

        val ratingScore = detailsMap["score"]
            ?.replace("★", "")
            ?.substringBefore("/")
            ?.trim()
            ?.toDoubleOrNull()
            ?: doc.selectFirst(".td-score")?.text()?.replace("★", "")?.trim()?.toDoubleOrNull()

        val actors = detailsMap["starring"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.map { ActorData(Actor(it)) }
            ?: emptyList()

        val embedsJson = configEl?.attr("data-embeds").orEmpty()
        val dlmTemplate = configEl?.attr("data-dlm").orEmpty()
        val dltTemplate = configEl?.attr("data-dlt").orEmpty()

        val recommendations = doc.select(".td-grid a.js-card, .mlt a.js-card").mapNotNull {
            it.toSearchResponse(baseUrl)
        }.distinctBy {
            it.url.substringAfter("://").substringAfter("/").substringBefore("?").trimEnd('/')
        }

        val referer = getReferer()

        if (typeAttr == "tv") {
            val episodes = mutableListOf<Episode>()
            val seasonsJson = configEl?.attr("data-seasons").orEmpty()

            if (seasonsJson.isNotBlank()) {
                try {
                    val seasonsArr = JSONArray(seasonsJson)
                    for (i in 0 until seasonsArr.length()) {
                        val sObj = seasonsArr.getJSONObject(i)
                        val seNum = sObj.optInt("se", 1)
                        val epCount = sObj.optInt("ep", 1)

                        for (epNum in 1..epCount) {
                            val epPayload = JSONObject().apply {
                                put("tmdb", tmdbId)
                                put("type", "tv")
                                put("se", seNum)
                                put("ep", epNum)
                                put("embeds", embedsJson)
                                put("dlt", dltTemplate)
                            }.toString()

                            episodes.add(
                                newEpisode(epPayload) {
                                    this.name = "Episode $epNum"
                                    this.season = seNum
                                    this.episode = epNum
                                }
                            )
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (episodes.isEmpty()) {
                playerDoc.select("#episode-grid .ep-btn, .eps .ep").forEach { btn ->
                    val seNum = btn.attr("data-se").toIntOrNull() ?: 1
                    val epNum = btn.attr("data-ep").toIntOrNull() ?: 1
                    val epTitle = btn.selectFirst(".nmw-ep-t, .ep-t span")?.text()?.trim() ?: "Episode $epNum"
                    val epThumb = btn.selectFirst("img")?.attr("src")
                    val epDesc = btn.selectFirst(".nmw-ep-ov, .ep-o")?.text()?.trim()

                    val epPayload = JSONObject().apply {
                        put("tmdb", tmdbId)
                        put("type", "tv")
                        put("se", seNum)
                        put("ep", epNum)
                        put("embeds", embedsJson)
                        put("dlt", dltTemplate)
                    }.toString()

                    episodes.add(
                        newEpisode(epPayload) {
                            this.name = epTitle
                            this.season = seNum
                            this.episode = epNum
                            this.posterUrl = epThumb
                            this.description = epDesc
                        }
                    )
                }
            }

            return newTvSeriesLoadResponse(
                title,
                url,
                TvType.TvSeries,
                episodes.distinctBy { "${it.season}-${it.episode}" }
            ) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = ratingScore?.let { Score.from10(it) }
                this.actors = actors
                this.recommendations = recommendations
                this.posterHeaders = referer
            }
        } else {
            val moviePayload = JSONObject().apply {
                put("tmdb", tmdbId)
                put("type", "movie")
                put("se", 1)
                put("ep", 1)
                put("embeds", embedsJson)
                put("dlm", dlmTemplate)
            }.toString()

            return newMovieLoadResponse(title, url, TvType.Movie, moviePayload) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = ratingScore?.let { Score.from10(it) }
                this.actors = actors
                this.recommendations = recommendations
                this.posterHeaders = referer
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val activeBase = getWorkingSsrDomain()
        val payload = JSONObject(data)

        val tmdbId = payload.optString("tmdb")
        val type = payload.optString("type", "movie")
        val se = payload.optInt("se", 1).toString()
        val ep = payload.optInt("ep", 1).toString()
        val embedsRaw = payload.optString("embeds")
        val dlTemplate = if (type == "tv") payload.optString("dlt") else payload.optString("dlm")

        val embedUrls = mutableListOf<String>()

        if (embedsRaw.isNotBlank()) {
            try {
                val arr = JSONArray(embedsRaw)
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val template = if (type == "tv") item.optString("t") else item.optString("m")
                    if (template.isNotBlank() && tmdbId.isNotBlank()) {
                        val resolved = template
                            .replace("{tmdb}", tmdbId)
                            .replace("{se}", se)
                            .replace("{ep}", ep)
                        embedUrls.add(resolved)
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (tmdbId.isNotBlank()) {
            val defaultServers = if (type == "tv") {
                listOf(
                    "https://player.vidgold.net/embed/tv/$tmdbId/$se/$ep",
                    "https://player.moonflix.website/tv/$tmdbId/$se/$ep",
                    "https://vidbolt.xyz/tv/$tmdbId/$se/$ep?theme=E50914&autoPlay=true",
                    "https://embed.vidrift.net/embed/tv/$tmdbId/$se/$ep?brandColor=e50914",
                    "https://vidly.pro/tv/$tmdbId/$se/$ep?color=e50914",
                    "https://vidfast.pro/tv/$tmdbId/$se/$ep",
                    "https://vidcore.org/embed/tv/$tmdbId/$se/$ep?theme=e50914"
                )
            } else {
                listOf(
                    "https://player.vidgold.net/embed/movie/$tmdbId",
                    "https://player.moonflix.website/movie/$tmdbId",
                    "https://vidbolt.xyz/movie/$tmdbId?theme=E50914&autoPlay=true",
                    "https://embed.vidrift.net/embed/movie/$tmdbId?brandColor=e50914",
                    "https://vidly.pro/movie/$tmdbId?color=e50914",
                    "https://vidfast.pro/movie/$tmdbId",
                    "https://vidcore.org/embed/movie/$tmdbId?theme=e50914"
                )
            }
            embedUrls.addAll(defaultServers)
        }

        if (dlTemplate.isNotBlank() && tmdbId.isNotBlank()) {
            embedUrls.add(
                dlTemplate
                    .replace("{tmdb}", tmdbId)
                    .replace("{se}", se)
                    .replace("{ep}", ep)
            )
        }

        val uniqueEmbeds = embedUrls.distinct()
        uniqueEmbeds.forEach { embedUrl ->
            loadExtractor(embedUrl, "$activeBase/", subtitleCallback, callback)
        }

        return uniqueEmbeds.isNotEmpty()
    }
}
