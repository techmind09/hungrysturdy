package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

class ArrowTvProvider : MainAPI() {

    companion object {
        private val NETMIRROR_DOMAINS = listOf(
            "https://netmirror.live",
            "https://netmirror.ltd",
            "https://netmirror.show"
        )

        @Volatile
        private var cachedNetMirrorUrl: String? = null

        private val ARROWTV_CATEGORIES = listOf(
            "" to "Home",
            "/4k" to "Stream in 4K",
            "/movies" to "Movies",
            "/tv" to "TV Shows",
            "/anime" to "Anime",
            "/kdrama" to "K-Drama",
            "/api/platform?platform=netflix&type=movie" to "Netflix Movies",
            "/api/platform?platform=netflix&type=tv" to "Netflix Series",
            "/api/platform?platform=prime&type=movie" to "Prime Video Movies",
            "/api/platform?platform=prime&type=tv" to "Prime Video Series",
            "/api/platform?platform=disney&type=movie" to "Disney+ Movies",
            "/api/platform?platform=disney&type=tv" to "Disney+ Series",
            "/api/platform?platform=apple&type=movie" to "Apple TV+ Movies",
            "/api/platform?platform=apple&type=tv" to "Apple TV+ Series",
            "/api/platform?platform=hbo&type=movie" to "HBO Max Movies",
            "/api/platform?platform=hbo&type=tv" to "HBO Max Series",
            "/api/platform?platform=hulu&type=movie" to "Hulu Movies",
            "/api/platform?platform=hulu&type=tv" to "Hulu Series",
            "/api/platform?platform=paramount&type=movie" to "Paramount+ Movies",
            "/api/platform?platform=paramount&type=tv" to "Paramount+ Series",
            "/api/platform?platform=crunchyroll&type=tv" to "Crunchyroll Anime",
            "/api/platform?platform=peacock&type=movie" to "Peacock Movies",
            "/api/platform?platform=starz&type=movie" to "Starz Movies",
            "/api/platform?platform=amc&type=tv" to "AMC+ Series"
        )

        private val NETMIRROR_CATEGORIES = listOf(
            // Core & Trending
            "nm:/browse/hindi-movies/" to "Hindi Movies",
            "nm:/browse/hindi-web-series/" to "Hindi Web Series",
            "nm:/browse/trending/" to "Trending Now",
            "nm:/browse/latest-movies/" to "Latest Movies",
            "nm:/browse/latest-series/" to "Latest Web Series",

            // Dubbed International & Regional Hits
            "nm:/browse/south-indian-movies-in-hindi/" to "South Indian Movies (Hindi)",
            "nm:/browse/hollywood-movies-in-hindi/" to "Hollywood Movies (Hindi)",
            "nm:/browse/hollywood-web-series-in-hindi/" to "Hollywood Series (Hindi)",
            "nm:/browse/korean-dramas-in-hindi/" to "K-Dramas (Hindi)",
            "nm:/browse/turkish-dramas-in-hindi/" to "Turkish Dramas (Hindi)",
            "nm:/browse/chinese-dramas-in-hindi/" to "Chinese Dramas (Hindi)",
            "nm:/browse/anime/" to "Anime (NetMirror)",

            // English & Original Language
            "nm:/browse/english-movies/" to "English Movies",
            "nm:/browse/english-web-series/" to "English Web Series",
            "nm:/browse/pakistani-dramas/" to "Pakistani Dramas",

            // Indian Regional Languages
            "nm:/browse/punjabi-movies/" to "Punjabi Movies",
            "nm:/browse/tamil-movies/" to "Tamil Movies",
            "nm:/browse/telugu-movies/" to "Telugu Movies",
            "nm:/browse/malayalam-movies/" to "Malayalam Movies",
            "nm:/browse/kannada-movies/" to "Kannada Movies",
            "nm:/browse/marathi-movies/" to "Marathi Movies",
            "nm:/browse/bengali-movies/" to "Bengali Movies",
            "nm:/browse/gujarati-movies/" to "Gujarati Movies",
            "nm:/browse/bhojpuri-movies/" to "Bhojpuri Movies",

            // Genre-Based Categories
            "nm:/browse/action-movies/" to "Action",
            "nm:/browse/thriller-movies/" to "Thriller & Suspense",
            "nm:/browse/horror-movies/" to "Horror",
            "nm:/browse/comedy-movies/" to "Comedy",
            "nm:/browse/romance-movies/" to "Romance",
            "nm:/browse/sci-fi-movies/" to "Sci-Fi & Fantasy",
            "nm:/browse/crime-web-series/" to "Crime & Mystery",
            "nm:/browse/kids-movies/" to "Kids & Family",
            "nm:/browse/documentaries/" to "Documentaries"
        )

        private val ALL_CATEGORIES = (ARROWTV_CATEGORIES + NETMIRROR_CATEGORIES)
            .distinctBy { (path, _) -> path.trim().lowercase().trimEnd('/') }
            .distinctBy { (_, title) -> title.trim().lowercase() }
    }

    override var mainUrl = "https://arrowtv.net"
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

    private val punkflixBase = "https://punkflix.net"
    private val subtitleApiBase = "https://proxy1.flikhub.net/subtitles"
    private val playerReferer = "https://player.cinezo.live/"
    private val playerOrigin = "https://player.cinezo.live"

    private val tmdbPosterBase = "https://image.tmdb.org/t/p/w500"
    private val tmdbBackdropBase = "https://image.tmdb.org/t/p/w1280"
    private val tmdbStillBase = "https://image.tmdb.org/t/p/w342"

    override val mainPage = mainPageOf(
        *ALL_CATEGORIES.toTypedArray()
    )

    // ==================== NETMIRROR DOMAIN MIRROR HELPERS ====================

    private suspend fun getWorkingNetMirrorDomain(): String {
        cachedNetMirrorUrl?.let { return it }

        for (domain in NETMIRROR_DOMAINS) {
            try {
                val res = app.get(domain, timeout = 8L)
                if (res.code in 200..399 && res.text.contains("NetMirror", ignoreCase = true)) {
                    cachedNetMirrorUrl = domain
                    return domain
                }
            } catch (_: Exception) {
                // Next mirror try karein
            }
        }
        return NETMIRROR_DOMAINS.first()
    }

    private fun resolveUrl(baseUrl: String, path: String): String {
        return when {
            path.startsWith("http://") || path.startsWith("https://") -> path
            path.startsWith("//") -> "https:$path"
            path.startsWith("/") -> "$baseUrl$path"
            else -> "$baseUrl/$path"
        }
    }

    private fun isNetMirrorUrl(url: String): Boolean {
        return NETMIRROR_DOMAINS.any { domain ->
            val host = domain.substringAfter("://")
            url.contains(host, ignoreCase = true)
        } || url.contains("netmirror.", ignoreCase = true) || url.contains("/play/", ignoreCase = true)
    }

    private suspend fun fetchNetMirrorWithFallback(pathOrUrl: String): Pair<String, Document> {
        val activeBase = getWorkingNetMirrorDomain()
        val orderedBases = listOf(activeBase) + NETMIRROR_DOMAINS.filter { it != activeBase }

        var lastError: Exception? = null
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
                    headers = mapOf(
                        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
                        "Referer" to "$base/"
                    ),
                    timeout = 10L
                )

                if (response.code in 200..399) {
                    cachedNetMirrorUrl = base
                    return base to response.document
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: ErrorLoadingException("Saare NetMirror domains unreachable hain.")
    }

    // ==================== MAIN PAGE ====================

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        // 1. NetMirror Categories (Mirror Domain Fallback ke saath)
        if (request.data.startsWith("nm:")) {
            val path = request.data.removePrefix("nm:")
            val pageSuffix = if (page > 1) "?page=$page" else ""
            val (baseUrl, doc) = fetchNetMirrorWithFallback("$path$pageSuffix")

            val items = doc.select("a.js-card").mapNotNull { card ->
                card.toNetMirrorSearchResponse(baseUrl)
            }.distinctBy {
                it.url.substringAfter("://").substringAfter("/").trimEnd('/')
            }

            return newHomePageResponse(
                list = HomePageList(request.name, items, isHorizontalImages = true),
                hasNext = items.size >= 12
            )
        }

        // 2. ArrowTV Platform JSON API Categories
        if (request.data.startsWith("/api/")) {
            val apiUrl = "$mainUrl${request.data}&page=$page"
            val defaultType = if (request.data.contains("type=tv")) "tv" else "movie"
            val responseText = app.get(apiUrl, referer = "$mainUrl/").text

            val (items, hasNext) = parseTmdbJsonList(responseText, defaultType, page)
            return newHomePageResponse(
                list = HomePageList(request.name, items),
                hasNext = hasNext
            )
        }

        // 3. ArrowTV SSR HTML Pages (Home, /4k, /movies, /tv, /anime, /kdrama)
        val url = when {
            request.data.isEmpty() -> mainUrl
            page > 1 -> "$mainUrl${request.data}?page=$page"
            else -> "$mainUrl${request.data}"
        }

        val document = app.get(url).document
        val homePageLists = mutableListOf<HomePageList>()

        val sections = document.select("section.a-sec")
        if (sections.isNotEmpty() && page == 1) {
            sections.forEach { section ->
                if (section.hasClass("a-apps") || section.hasClass("a-swap")) return@forEach

                val sectionTitle = section.selectFirst("h2.a-sec-title")?.text()?.trim()
                    ?: return@forEach

                val items = section.select("a.a-card").mapNotNull { it.toArrowSearchResponse() }
                if (items.isNotEmpty()) {
                    homePageLists.add(
                        HomePageList(
                            name = if (request.data.isEmpty()) sectionTitle else "${request.name} - $sectionTitle",
                            list = items,
                            isHorizontalImages = section.hasClass("a-top10")
                        )
                    )
                }
            }
        }

        if (homePageLists.isEmpty()) {
            val items = document.select("a.a-card").mapNotNull { it.toArrowSearchResponse() }
            if (items.isNotEmpty()) {
                homePageLists.add(HomePageList(request.name, items))
            }
        }

        val hasNext = request.data.isNotEmpty() &&
            document.selectFirst("a[href*=page=${page + 1}]") != null

        return newHomePageResponse(homePageLists, hasNext = hasNext)
    }

    // ==================== SEARCH (ARROWTV + NETMIRROR) ====================

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val results = mutableListOf<SearchResponse>()

        // ArrowTV Search
        runCatching {
            val doc = app.get("$mainUrl/search?q=$encoded").document
            results.addAll(doc.select("a.a-card").mapNotNull { it.toArrowSearchResponse() })
        }

        // NetMirror Search (with Domain Mirror Fallback)
        runCatching {
            val (baseUrl, doc) = fetchNetMirrorWithFallback("/search?q=$encoded")
            results.addAll(
                doc.select("a.js-card, a.ts").mapNotNull { it.toNetMirrorSearchResponse(baseUrl) }
            )
        }

        return results.distinctBy {
            it.url.substringAfter("://").trimEnd('/')
        }
    }

    // ==================== PARSERS ====================

    private fun parseTmdbJsonList(
        jsonText: String,
        defaultMediaType: String,
        currentPage: Int
    ): Pair<List<SearchResponse>, Boolean> {
        val trimmed = jsonText.trim()
        if (trimmed.isEmpty()) return emptyList<SearchResponse>() to false

        var totalPages = currentPage
        val array: JSONArray = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            val obj = JSONObject(trimmed)
            totalPages = obj.optInt("total_pages", obj.optInt("totalPages", currentPage + 1))
            obj.optJSONArray("results")
                ?: obj.optJSONArray("items")
                ?: obj.optJSONArray("data")
                ?: JSONArray()
        }

        val list = mutableListOf<SearchResponse>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val id = item.optInt("id", -1)
            if (id == -1) continue

            val mediaType = item.optString("media_type").ifBlank { defaultMediaType }
            val isTv = mediaType.equals("tv", ignoreCase = true)

            val title = item.optString("title")
                .ifBlank { item.optString("name") }
                .ifBlank { item.optString("original_title") }
                .ifBlank { item.optString("original_name") }
            if (title.isBlank()) continue

            val posterUrl = buildTmdbImg(item.optString("poster_path"), tmdbPosterBase)
            val href = if (isTv) "$mainUrl/tv/$id" else "$mainUrl/movie/$id"

            val response = if (isTv) {
                newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                    this.posterUrl = posterUrl
                }
            } else {
                newMovieSearchResponse(title, href, TvType.Movie) {
                    this.posterUrl = posterUrl
                }
            }
            list.add(response)
        }

        val hasNext = list.isNotEmpty() && currentPage < totalPages
        return list to hasNext
    }

    private fun Element.toArrowSearchResponse(): SearchResponse? {
        if (selectFirst(".a-soon") != null) return null

        val href = fixUrlNull(attr("href")) ?: return null
        if (!href.contains("/movie/") && !href.contains("/tv/")) return null

        val title = selectFirst(".a-cap b")?.text()?.trim()
            ?: attr("aria-label").replace(Regex("^\\d+\\.\\s*"), "").trim()
        if (title.isBlank()) return null

        val posterUrl = selectFirst("img.a-img")?.attr("src")?.let { fixUrlNull(it) }
        val isTv = href.contains("/tv/")
        val is4k = selectFirst(".a-4k") != null

        return if (isTv) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
                if (is4k) this.quality = SearchQuality.UHD
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                if (is4k) this.quality = SearchQuality.UHD
            }
        }
    }

    private fun Element.toNetMirrorSearchResponse(baseUrl: String): SearchResponse? {
        val href = attr("href").takeIf { it.isNotBlank() } ?: return null
        val fullUrl = resolveUrl(baseUrl, href)

        val title = attr("data-title").takeIf { it.isNotBlank() }
            ?: selectFirst(".c-title, .ts-t, .title")?.text()?.trim()
            ?: return null

        val poster = attr("data-poster").takeIf { it.isNotBlank() }
            ?: selectFirst("img")?.let { it.attr("data-src").ifBlank { it.attr("src") } }

        val typeAttr = attr("data-type").lowercase()
        val year = attr("data-year").toIntOrNull()
        val rating = attr("data-rating").toDoubleOrNull()

        val isSeries = typeAttr == "tv" ||
            href.contains("/tv/", ignoreCase = true) ||
            title.contains(Regex("S\\d+", RegexOption.IGNORE_CASE))

        return if (isSeries) {
            newTvSeriesSearchResponse(title, fullUrl, TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
                this.score = rating?.let { Score.from10(it) }
            }
        } else {
            newMovieSearchResponse(title, fullUrl, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                this.score = rating?.let { Score.from10(it) }
            }
        }
    }

    // ==================== LOAD (ARROWTV + NETMIRROR) ====================

    override suspend fun load(url: String): LoadResponse? {
        return if (isNetMirrorUrl(url)) {
            loadNetMirror(url)
        } else {
            loadArrowTv(url)
        }
    }

    private suspend fun loadNetMirror(url: String): LoadResponse? {
        val (baseUrl, doc) = fetchNetMirrorWithFallback(url)

        val playHref = doc.selectFirst("a.hero-play, a.td-play, a.btn-play, a[href^='/play/']")
            ?.attr("href")

        val (_, playerDoc) = if (!url.contains("/play/") && !playHref.isNullOrBlank()) {
            fetchNetMirrorWithFallback(playHref)
        } else {
            baseUrl to doc
        }

        val configEl = playerDoc.selectFirst("#player-config")

        val title = configEl?.attr("data-title")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("h1.td-name, h1.nmw-info-title, .title, h1")?.text()?.trim()
            ?: return null

        val tmdbId = configEl?.attr("data-tmdbid").orEmpty()
        val typeAttr = configEl?.attr("data-type")?.lowercase()
            ?: if (url.contains("/tv/") || doc.select("#season-select").isNotEmpty()) "tv" else "movie"

        val poster = configEl?.attr("data-poster")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property='og:image']")?.attr("content")

        val backdrop = configEl?.attr("data-backdrop")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".td-bg img, .hero-img")?.attr("src")

        val year = configEl?.attr("data-year")?.toIntOrNull()
        val plot = doc.selectFirst(".td-desc, .nmw-info-ov, .description")?.text()?.trim()
        val embedsJson = configEl?.attr("data-embeds").orEmpty()

        val recommendations = doc.select(".td-grid a.js-card, .mlt a.js-card").mapNotNull {
            it.toNetMirrorSearchResponse(baseUrl)
        }.distinctBy {
            it.url.substringAfter("://").substringAfter("/").trimEnd('/')
        }

        if (typeAttr == "tv") {
            val episodes = mutableListOf<Episode>()
            val seasonsJson = configEl?.attr("data-seasons").orEmpty()

            if (seasonsJson.isNotBlank()) {
                runCatching {
                    val seasonsArr = JSONArray(seasonsJson)
                    for (i in 0 until seasonsArr.length()) {
                        val sObj = seasonsArr.getJSONObject(i)
                        val seNum = sObj.optInt("se", 1)
                        val epCount = sObj.optInt("ep", 1)

                        for (epNum in 1..epCount) {
                            val epPayload = buildPayload(tmdbId, "tv", seNum, epNum, embedsJson)
                            episodes.add(
                                newEpisode(epPayload) {
                                    this.name = "Episode $epNum"
                                    this.season = seNum
                                    this.episode = epNum
                                }
                            )
                        }
                    }
                }
            }

            if (episodes.isEmpty()) {
                playerDoc.select("#episode-grid .ep-btn").forEach { btn ->
                    val seNum = btn.attr("data-se").toIntOrNull() ?: 1
                    val epNum = btn.attr("data-ep").toIntOrNull() ?: 1
                    val epTitle = btn.selectFirst(".nmw-ep-t")?.text()?.trim() ?: "Episode $epNum"
                    val epThumb = btn.selectFirst("img")?.attr("src")
                    val epDesc = btn.selectFirst(".nmw-ep-ov")?.text()?.trim()

                    val epPayload = buildPayload(tmdbId, "tv", seNum, epNum, embedsJson)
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

            // Agar NetMirror page par episodes nahi mile lekin tmdbId hai, toh ArrowTV API se fetch kar lo
            if (episodes.isEmpty() && tmdbId.isNotBlank()) {
                episodes.addAll(fetchAllTvEpisodes(tmdbId, null, embedsJson))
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
                this.recommendations = recommendations
            }
        } else {
            val moviePayload = buildPayload(tmdbId, "movie", 1, 1, embedsJson)
            return newMovieLoadResponse(title, url, TvType.Movie, moviePayload) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.year = year
                this.plot = plot
                this.recommendations = recommendations
            }
        }
    }

    private suspend fun loadArrowTv(url: String): LoadResponse? {
        val isTv = url.contains("/tv/")
        val type = if (isTv) "tv" else "movie"
        val tmdbId = Regex("/(?:watch/)?(?:movie|tv)/(\\d+)").find(url)?.groupValues?.get(1)
            ?: return null

        val pageUrl = "$mainUrl/$type/$tmdbId"

        val mediaJson = runCatching {
            val raw = app.get("$mainUrl/api/media-info?id=$tmdbId&type=$type", referer = "$mainUrl/").text.trim()
            if (raw.startsWith("{")) JSONObject(raw) else null
        }.getOrNull()

        val dataObj = mediaJson?.optJSONObject("data") ?: mediaJson

        var title = dataObj?.optString("title")
            ?.ifBlank { dataObj.optString("name") }
            ?.ifBlank { dataObj.optString("original_title") }
            ?.ifBlank { dataObj.optString("original_name") }
            ?.ifBlank { null }

        var poster = buildTmdbImg(dataObj?.optString("poster_path"), tmdbPosterBase)
        val backdrop = buildTmdbImg(dataObj?.optString("backdrop_path"), tmdbBackdropBase)
        var plot = dataObj?.optString("overview")?.ifBlank { null }

        val dateStr = dataObj?.optString("release_date")
            ?.ifBlank { dataObj.optString("first_air_date") }
        val year = dateStr?.take(4)?.toIntOrNull()

        val tags = mutableListOf<String>()
        val genresArr = dataObj?.optJSONArray("genres")
        if (genresArr != null) {
            for (i in 0 until genresArr.length()) {
                val g = genresArr.optJSONObject(i)?.optString("name")
                    ?: genresArr.optString(i)
                if (!g.isNullOrBlank()) tags.add(g)
            }
        }

        if (title.isNullOrBlank()) {
            val doc = app.get(pageUrl, referer = "$mainUrl/").document
            title = doc.selectFirst("h1.cz-watch-title, h1")?.text()?.trim()
                ?: doc.selectFirst("meta[property=og:title]")?.attr("content")
                    ?.replace(" - ArrowTV", "")?.trim()
                ?: "TMDB $tmdbId"
            if (poster == null) {
                poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
            }
            if (plot == null) {
                plot = doc.selectFirst("meta[name=description]")?.attr("content")
            }
        }

        return if (isTv) {
            val episodes = fetchAllTvEpisodes(tmdbId, dataObj, "").ifEmpty {
                listOf(
                    newEpisode(buildPayload(tmdbId, "tv", 1, 1, "")) {
                        this.name = "Season 1 Episode 1"
                        this.season = 1
                        this.episode = 1
                    }
                )
            }

            newTvSeriesLoadResponse(title, pageUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
                this.year = year
                if (tags.isNotEmpty()) this.tags = tags
            }
        } else {
            val duration = dataObj?.optInt("runtime", 0)?.takeIf { it > 0 }
            val moviePayload = buildPayload(tmdbId, "movie", 1, 1, "")
            newMovieLoadResponse(title, pageUrl, TvType.Movie, moviePayload) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
                this.year = year
                this.duration = duration
                if (tags.isNotEmpty()) this.tags = tags
            }
        }
    }

    private fun buildPayload(
        tmdbId: String,
        type: String,
        se: Int,
        ep: Int,
        embedsJson: String
    ): String {
        return JSONObject().apply {
            put("tmdb", tmdbId)
            put("type", type)
            put("se", se)
            put("ep", ep)
            if (embedsJson.isNotBlank()) put("embeds", embedsJson)
        }.toString()
    }

    private suspend fun fetchAllTvEpisodes(
        tmdbId: String,
        mediaInfoObj: JSONObject?,
        embedsJson: String
    ): List<Episode> {
        val seasonNumbers = mutableListOf<Int>()

        val seasonsRaw = runCatching {
            app.get("$mainUrl/api/tv-seasons?id=$tmdbId", referer = "$mainUrl/").text.trim()
        }.getOrNull()

        val seasonsArray: JSONArray? = when {
            seasonsRaw.isNullOrBlank() -> mediaInfoObj?.optJSONArray("seasons")
            seasonsRaw.startsWith("[") -> JSONArray(seasonsRaw)
            seasonsRaw.startsWith("{") -> {
                val root = JSONObject(seasonsRaw)
                root.optJSONArray("seasons")
                    ?: root.optJSONArray("data")
                    ?: root.optJSONArray("results")
            }
            else -> null
        }

        if (seasonsArray != null) {
            for (i in 0 until seasonsArray.length()) {
                val sObj = seasonsArray.optJSONObject(i) ?: continue
                val sNum = sObj.optInt(
                    "season_number",
                    sObj.optInt("seasonNumber", sObj.optInt("season", -1))
                )
                if (sNum > 0) seasonNumbers.add(sNum)
            }
        }

        if (seasonNumbers.isEmpty()) seasonNumbers.add(1)

        return seasonNumbers.distinct().sorted().amap { seasonNum ->
            fetchSeasonEpisodes(tmdbId, seasonNum, embedsJson)
        }.flatten()
    }

    private suspend fun fetchSeasonEpisodes(
        tmdbId: String,
        seasonNum: Int,
        embedsJson: String
    ): List<Episode> {
        val raw = runCatching {
            app.get(
                "$mainUrl/api/tv-episodes?id=$tmdbId&season=$seasonNum",
                referer = "$mainUrl/"
            ).text.trim()
        }.getOrNull() ?: return emptyList()

        if (raw.isEmpty()) return emptyList()

        val epArray: JSONArray = if (raw.startsWith("[")) {
            JSONArray(raw)
        } else {
            val root = JSONObject(raw)
            root.optJSONArray("episodes")
                ?: root.optJSONArray("data")
                ?: root.optJSONArray("results")
                ?: JSONArray()
        }

        val list = mutableListOf<Episode>()
        for (i in 0 until epArray.length()) {
            val epObj = epArray.optJSONObject(i) ?: continue
            val epNum = epObj.optInt(
                "episode_number",
                epObj.optInt("episodeNumber", epObj.optInt("episode", i + 1))
            )
            val epName = epObj.optString("name")
                .ifBlank { epObj.optString("title") }
                .ifBlank { "Episode $epNum" }
            val epDesc = epObj.optString("overview").ifBlank { null }
            val epPoster = buildTmdbImg(
                epObj.optString("still_path").ifBlank { epObj.optString("poster_path") },
                tmdbStillBase
            )
            val runtime = epObj.optInt("runtime", 0).takeIf { it > 0 }

            list.add(
                newEpisode(buildPayload(tmdbId, "tv", seasonNum, epNum, embedsJson)) {
                    this.name = epName
                    this.season = seasonNum
                    this.episode = epNum
                    this.description = epDesc
                    this.posterUrl = epPoster
                    this.runTime = runtime
                }
            )
        }
        return list
    }

    private fun buildTmdbImg(path: String?, base: String): String? {
        if (path.isNullOrBlank() || path == "null") return null
        return if (path.startsWith("http")) path else "$base$path"
    }

    // ==================== LOAD LINKS (CINEZO + NETMIRROR SERVERS) ====================

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // Cloudstream newEpisode() me mainUrl prefix add ho sakta hai, isliye '{' se JSON extract karo
        val jsonStart = data.indexOf('{')
        val payload = if (jsonStart != -1) {
            runCatching { JSONObject(data.substring(jsonStart)) }.getOrNull()
        } else {
            val clean = data.substringAfterLast("/")
            val parts = clean.split("|")
            if (parts.size >= 2) {
                JSONObject().apply {
                    put("type", parts[0])
                    put("tmdb", parts[1])
                    put("se", parts.getOrNull(2)?.toIntOrNull() ?: 1)
                    put("ep", parts.getOrNull(3)?.toIntOrNull() ?: 1)
                }
            } else {
                null
            }
        } ?: return false

        val tmdbId = payload.optString("tmdb")
        if (tmdbId.isBlank()) return false

        val type = payload.optString("type", "movie")
        val se = payload.optInt("se", 1).toString()
        val ep = payload.optInt("ep", 1).toString()
        val embedsRaw = payload.optString("embeds")

        val headers = mapOf(
            "Referer" to playerReferer,
            "Origin" to playerOrigin,
            "User-Agent" to USER_AGENT
        )

        var foundAny = false

        // 1. Subtitles (Flikhub API)
        val subtitleApiUrl = if (type == "tv") {
            "$subtitleApiBase/tv/$tmdbId/$se/$ep"
        } else {
            "$subtitleApiBase/movie/$tmdbId"
        }
        fetchSubtitles(subtitleApiUrl, headers, subtitleCallback)

        // 2. Cinezo / Punkflix Direct JSON Server
        val punkflixUrl = if (type == "tv") {
            "$punkflixBase/tv/$tmdbId/$se/$ep.json"
        } else {
            "$punkflixBase/movie/$tmdbId.json"
        }
        if (loadPunkflixStreams(punkflixUrl, headers, subtitleCallback, callback)) {
            foundAny = true
        }

        // 3. NetMirror Embed Servers (Page data-embeds + Fallback Servers)
        val activeNetMirrorBase = getWorkingNetMirrorDomain()
        val embedUrls = mutableListOf<String>()

        if (embedsRaw.isNotBlank()) {
            runCatching {
                val arr = JSONArray(embedsRaw)
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val template = if (type == "tv") item.optString("t") else item.optString("m")
                    if (template.isNotBlank()) {
                        embedUrls.add(
                            template
                                .replace("{tmdb}", tmdbId)
                                .replace("{se}", se)
                                .replace("{ep}", ep)
                        )
                    }
                }
            }
        }

        val fallbackTemplates = if (type == "tv") {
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
        embedUrls.addAll(fallbackTemplates)

        val embedResults = embedUrls.distinct().amap { embedUrl ->
            runCatching {
                loadExtractor(embedUrl, "$activeNetMirrorBase/", subtitleCallback, callback)
            }.getOrDefault(false)
        }

        if (embedResults.any { it }) {
            foundAny = true
        }

        return foundAny
    }

    private suspend fun loadPunkflixStreams(
        punkflixUrl: String,
        headers: Map<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val raw = runCatching {
            app.get(punkflixUrl, referer = playerReferer, headers = headers).text.trim()
        }.getOrNull() ?: return false

        if (raw.isEmpty()) return false

        val foundStreams = linkedMapOf<String, String>()

        runCatching {
            if (raw.startsWith("{")) {
                collectMediaFromJson(JSONObject(raw), foundStreams, subtitleCallback)
            } else if (raw.startsWith("[")) {
                collectMediaFromJsonArray(JSONArray(raw), foundStreams, subtitleCallback)
            }
        }

        if (foundStreams.isEmpty()) {
            val unescaped = raw.replace("\\/", "/")
            Regex("""https?://[^\s"'<>\\]+\.(?:m3u8|mp4)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
                .findAll(unescaped)
                .forEachIndexed { idx, match ->
                    foundStreams.putIfAbsent(match.value, "Cinezo ${idx + 1}")
                }
        }

        if (foundStreams.isEmpty()) return false

        var emitted = false
        foundStreams.forEach { (streamUrl, label) ->
            if (streamUrl.contains(".m3u8", ignoreCase = true)) {
                val generated = runCatching {
                    M3u8Helper.generateM3u8(
                        source = label,
                        streamUrl = streamUrl,
                        referer = playerReferer,
                        headers = headers
                    )
                }.getOrDefault(emptyList())

                if (generated.isNotEmpty()) {
                    generated.forEach(callback)
                    emitted = true
                } else {
                    callback.invoke(
                        newExtractorLink(
                            source = label,
                            name = label,
                            url = streamUrl,
                            type = ExtractorLinkType.M3U8
                        ) {
                            this.referer = playerReferer
                            this.headers = headers
                            this.quality = Qualities.Unknown.value
                        }
                    )
                    emitted = true
                }
            } else {
                callback.invoke(
                    newExtractorLink(
                        source = label,
                        name = label,
                        url = streamUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = playerReferer
                        this.headers = headers
                        this.quality = Qualities.Unknown.value
                    }
                )
                emitted = true
            }
        }

        return emitted
    }

    private suspend fun collectMediaFromJson(
        obj: JSONObject,
        streams: MutableMap<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        val directUrl = obj.optString("url")
            .ifBlank { obj.optString("file") }
            .ifBlank { obj.optString("src") }
            .ifBlank { obj.optString("stream") }
            .ifBlank { obj.optString("hls") }
            .ifBlank { obj.optString("playlist") }

        if (directUrl.startsWith("http") &&
            (directUrl.contains(".m3u8", true) || directUrl.contains(".mp4", true) || directUrl.contains("punkflix.net", true))
        ) {
            val label = obj.optString("name")
                .ifBlank { obj.optString("server") }
                .ifBlank { obj.optString("quality") }
                .ifBlank { obj.optString("label") }
                .ifBlank { "Cinezo" }
            streams.putIfAbsent(directUrl, label)
        }

        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.opt(key)
            when (value) {
                is JSONObject -> collectMediaFromJson(value, streams, subtitleCallback)
                is JSONArray -> {
                    if (key.contains("sub", true) || key.contains("track", true) || key.contains("caption", true)) {
                        for (i in 0 until value.length()) {
                            val subObj = value.optJSONObject(i) ?: continue
                            val subUrl = subObj.optString("url")
                                .ifBlank { subObj.optString("file") }
                                .ifBlank { subObj.optString("src") }
                            if (subUrl.startsWith("http")) {
                                val lang = subObj.optString("display")
                                    .ifBlank { subObj.optString("label") }
                                    .ifBlank { subObj.optString("lang") }
                                    .ifBlank { "Subtitle" }
                                subtitleCallback.invoke(newSubtitleFile(lang, subUrl))
                            }
                        }
                    } else {
                        collectMediaFromJsonArray(value, streams, subtitleCallback)
                    }
                }
                is String -> {
                    if (value.startsWith("http") &&
                        (value.contains(".m3u8", true) || value.contains(".mp4", true))
                    ) {
                        streams.putIfAbsent(value, "Cinezo ($key)")
                    }
                }
            }
        }
    }

    private suspend fun collectMediaFromJsonArray(
        arr: JSONArray,
        streams: MutableMap<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        for (i in 0 until arr.length()) {
            when (val item = arr.opt(i)) {
                is JSONObject -> collectMediaFromJson(item, streams, subtitleCallback)
                is JSONArray -> collectMediaFromJsonArray(item, streams, subtitleCallback)
                is String -> {
                    if (item.startsWith("http") &&
                        (item.contains(".m3u8", true) || item.contains(".mp4", true))
                    ) {
                        streams.putIfAbsent(item, "Cinezo ${i + 1}")
                    }
                }
            }
        }
    }

    private suspend fun fetchSubtitles(
        apiUrl: String,
        headers: Map<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        val raw = runCatching {
            app.get(apiUrl, referer = playerReferer, headers = headers).text.trim()
        }.getOrNull() ?: return

        if (raw.isEmpty()) return

        runCatching {
            val array: JSONArray = if (raw.startsWith("[")) {
                JSONArray(raw)
            } else {
                val root = JSONObject(raw)
                root.optJSONArray("subtitles")
                    ?: root.optJSONArray("tracks")
                    ?: root.optJSONArray("data")
                    ?: root.optJSONArray("results")
                    ?: JSONArray()
            }

            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val subUrl = item.optString("url")
                    .ifBlank { item.optString("file") }
                    .ifBlank { item.optString("src") }
                    .ifBlank { item.optString("link") }
                if (subUrl.isBlank()) continue

                val lang = item.optString("display")
                    .ifBlank { item.optString("label") }
                    .ifBlank { item.optString("language") }
                    .ifBlank { item.optString("lang") }
                    .ifBlank { "Unknown" }

                subtitleCallback.invoke(newSubtitleFile(lang, subUrl))
            }
        }
    }
}

