package com.hungrysturdy

import android.content.Context
import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class AllMoviesHubProvider(
    private val appContext: Context? = null
) : MainAPI() {
    override var mainUrl = "https://allmovies.cam"
    override var name = "AllMoviesHub"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama
    )

    companion object {
        @Volatile
        private var runtimeDomain: String = "https://allmovies.cam"

        @Volatile
        private var useTmdb: Boolean = true

        @Volatile
        private var useRpdb: Boolean = true

        @Volatile
        private var rpdbKey: String = AllMoviesHubSettings.DEFAULT_RPDB_KEY

        @Volatile
        private var fastHome: Boolean = false

        @Volatile
        private var enableBollyDrive: Boolean = true

        @Volatile
        private var enableXCloud: Boolean = true

        @Volatile
        private var enableFilePress: Boolean = true

        @Volatile
        private var enableGDFlix: Boolean = true

        @Volatile
        private var enableHlsUnwrap: Boolean = true

        private data class TmdbMatch(val posterUrl: String?, val backdropUrl: String?)
        private val tmdbCache = ConcurrentHashMap<String, TmdbMatch>()

        private val seenUrlsByRun = ConcurrentHashMap<String, MutableSet<String>>()
        private val seenTitlesByRun = ConcurrentHashMap<String, MutableSet<String>>()
        @Volatile
        private var lastHomeRunStamp: Long = 0L

        fun applySettings(context: Context) {
            runtimeDomain = AllMoviesHubSettings.getActiveDomain(context)
            useTmdb = AllMoviesHubSettings.isTmdbEnabled(context)
            useRpdb = AllMoviesHubSettings.isRpdbEnabled(context)
            rpdbKey = AllMoviesHubSettings.getRpdbKey(context)
            fastHome = AllMoviesHubSettings.isFastHomeEnabled(context)
            enableBollyDrive = AllMoviesHubSettings.isBollyDriveEnabled(context)
            enableXCloud = AllMoviesHubSettings.isXCloudEnabled(context)
            enableFilePress = AllMoviesHubSettings.isFilePressEnabled(context)
            enableGDFlix = AllMoviesHubSettings.isGDFlixEnabled(context)
            enableHlsUnwrap = AllMoviesHubSettings.isHlsUnwrapEnabled(context)
        }

        fun clearCache() {
            tmdbCache.clear()
            seenUrlsByRun.clear()
            seenTitlesByRun.clear()
            lastHomeRunStamp = 0L
        }

        private fun normalizeTitleKey(title: String, year: Int?): String {
            val base = title
                .lowercase()
                .replace(Regex("""\b(19|20)\d{2}\b"""), " ")
                .replace(
                    Regex(
                        """\b(season\s*\d+|s\d+|ep-\d+|hindi|dubbed|dual audio|multi audio|web-?dl|webrip|hdrip|camrip|hdtc|480p|720p|1080p|2160p|4k|org|hq)\b"""
                    ),
                    " "
                )
                .replace(Regex("""[^a-z0-9]+"""), " ")
                .trim()
                .replace(Regex("""\s+"""), " ")
            return if (year != null) "$base|$year" else base
        }
    }

    init {
        appContext?.let { applySettings(it) }
        mainUrl = runtimeDomain
    }

    private fun currentBaseUrl(): String {
        mainUrl = runtimeDomain
        return runtimeDomain
    }

    private val tmdbApiKey = "e76d52f346700d0edf06fb2e938f98ad"
    private val tmdbBearerToken =
        "eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiJlNzZkNTJmMzQ2NzAwZDBlZGYwNmZiMmU5MzhmOThhZCIsIm5iZiI6MTc3NzkwNzk4NS4xNiwic3ViIjoiNjlmOGI5MTEzODdlMWExNWY3MzI3MWQxIiwic2NvcGVzIjpbImFwaV9yZWFkIl0sInZlcnNpb24iOjF9.xKkhmPxRCBvBPok8br1xxjIMEHfkAO_jQZQ5nBkX2Cc"

    private val fallbackDomains = listOf(
        "https://allmovies.cam",
        "https://allmovieshub.support"
    )

    private val bollyDriveHosts = listOf(
        "bollydrive",
        "bollydrive.hair"
    )

    override val mainPage = mainPageOf(
        "$mainUrl/page/" to "Latest Updates",
        "$mainUrl/bollywood-movies/page/" to "Bollywood Movies",
        "$mainUrl/hollywood-hindi-movies/page/" to "Hollywood Hindi Dubbed",
        "$mainUrl/south-hindi-dubbed/page/" to "South Hindi Dubbed",
        "$mainUrl/dual-audio-movies/page/" to "Dual Audio Movies",
        "$mainUrl/dual-audio-series/page/" to "Dual Audio Series",
        "$mainUrl/netflix/page/" to "Netflix",
        "$mainUrl/amazon-prime/page/" to "Amazon Prime",
        "$mainUrl/jiohotstar/page/" to "JioHotstar",
        "$mainUrl/zee5/page/" to "ZEE5",
        "$mainUrl/sonyliv/page/" to "SonyLIV",
        "$mainUrl/mx-player/page/" to "MX Player",
        "$mainUrl/korean-drama-hindi/page/" to "K-Drama Hindi",
        "$mainUrl/chinese-drama-hindi/page/" to "C-Drama Hindi",
        "$mainUrl/animation-movies/page/" to "Animation Movies",
        "$mainUrl/1080p/page/" to "1080p Movies",
        "$mainUrl/720p/page/" to "720p Movies",
        "$mainUrl/480p/page/" to "480p Movies",
        "$mainUrl/complete-season/page/" to "Complete Season",
        "$mainUrl/movies-collection/page/" to "Movies Collection"
    )

    private fun originOf(url: String): String = runCatching {
        val uri = URI(url)
        if (!uri.host.isNullOrBlank()) "${uri.scheme ?: "https"}://${uri.host}" else currentBaseUrl()
    }.getOrDefault(currentBaseUrl()).trimEnd('/')

    private fun normalizeUrl(url: String): String =
        url.trim().replace(Regex("(?<!:)//+"), "/")

    private fun resolveUrl(base: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return normalizeUrl(trimmed)
        if (trimmed.startsWith("//")) return normalizeUrl("https:$trimmed")
        val cleanBase = base.trimEnd('/')
        val combined = if (trimmed.startsWith("/")) "${originOf(cleanBase)}$trimmed" else "$cleanBase/$trimmed"
        return normalizeUrl(combined)
    }

    private fun decodeBase64Url(input: String): String? = runCatching {
        val normalized = input.replace('-', '+').replace('_', '/')
        val padLen = (4 - normalized.length % 4) % 4
        val padded = normalized + "=".repeat(padLen)
        val bytes = Base64.decode(padded, Base64.DEFAULT)
        val decoded = String(bytes, Charsets.UTF_8).trim()
        if (decoded.startsWith("http://") || decoded.startsWith("https://")) normalizeUrl(decoded) else null
    }.getOrNull()

    private fun resolveAssetUrl(raw: String?): String? {
        val base = currentBaseUrl()
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (trimmed.contains("no_image", ignoreCase = true)) return null
        if (trimmed.contains("wpmerge-img.php", ignoreCase = true)) {
            val uParam = Regex("""[?&]u=([^&]+)""").find(trimmed)?.groupValues?.getOrNull(1)
            if (!uParam.isNullOrBlank()) return decodeBase64Url(uParam)
            return if (trimmed.startsWith("/")) "${originOf(base)}$trimmed" else resolveUrl(base, trimmed)
        }
        return if (trimmed.startsWith("/")) "${originOf(base)}$trimmed" else resolveUrl(base, trimmed)
    }

    private fun cleanQueryTitle(raw: String): String = raw
        .replace(Regex("""\[[^\]]*\]"""), " ")
        .replace(Regex("""\{[^}]*\}"""), " ")
        .replace(Regex("""\([^)]*\)"""), " ")
        .replace(
            Regex(
                """\b(Download|Full Movie|Web Series|Complete|Hindi|Dubbed|Dual Audio|Multi Audio|WEB-DL|WEBRip|HDRip|Bluray|Blu-Ray|CAMRip|HDTC|4K|UHD|HEVC|DD5\.1|480p|720p|1080p|2160p|Collection|Season\s*\d*|EP-\d+|V\d+|ORG|HQ|Cleaned)\b""",
                RegexOption.IGNORE_CASE
            ),
            " "
        )
        .replace(Regex("""[:|–—\-]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()

    private suspend fun searchTmdb(endpoint: String, query: String, year: Int?): JSONObject? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val yearParam = year?.let {
            if (endpoint == "tv") "&first_air_date_year=$it" else "&year=$it"
        }.orEmpty()
        val url = "https://api.themoviedb.org/3/search/$endpoint?query=$encoded$yearParam&api_key=$tmdbApiKey"

        val body = runCatching {
            app.get(
                url,
                headers = mapOf(
                    "Authorization" to "Bearer $tmdbBearerToken",
                    "Accept" to "application/json"
                ),
                timeout = 4
            ).text
        }.getOrNull() ?: return null

        return runCatching {
            val results = JSONObject(body).optJSONArray("results") ?: return@runCatching null
            if (results.length() > 0) results.getJSONObject(0) else null
        }.getOrNull()
    }

    private suspend fun fetchTmdbPoster(title: String, year: Int?, isSeries: Boolean): TmdbMatch {
        if (!useTmdb) return TmdbMatch(null, null)

        val primaryQuery = cleanQueryTitle(title).ifBlank { title }
        val rpdbEnabled = useRpdb
        val activeRpdbKey = rpdbKey
        val cacheKey = "${if (isSeries) "tv" else "movie"}:${primaryQuery.lowercase()}:${year ?: "any"}:$rpdbEnabled:$activeRpdbKey"
        tmdbCache[cacheKey]?.let { return it }

        val primaryType = if (isSeries) "tv" else "movie"
        val secondaryType = if (isSeries) "movie" else "tv"

        val hit = withTimeoutOrNull(4_500L) {
            searchTmdb(primaryType, primaryQuery, year)
                ?: searchTmdb(primaryType, primaryQuery, null)
                ?: searchTmdb(secondaryType, primaryQuery, year)
        }

        val match = if (hit != null) {
            val id = hit.optInt("id", -1)
            val posterPath = hit.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }
            val backdropPath = hit.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" }

            val posterUrl = when {
                rpdbEnabled && id > 0 -> {
                    val prefix = if (isSeries) "series" else "movie"
                    "https://api.ratingposterdb.com/$activeRpdbKey/tmdb/poster-default/$prefix-$id.jpg"
                }
                posterPath != null -> "https://image.tmdb.org/t/p/w500$posterPath"
                else -> null
            }

            TmdbMatch(
                posterUrl = posterUrl,
                backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }
            )
        } else {
            TmdbMatch(null, null)
        }

        tmdbCache[cacheKey] = match
        return match
    }

    private suspend fun getWithFallback(url: String, referer: String? = null): String? {
        val base = currentBaseUrl()
        val primary = runCatching {
            app.get(url, referer = referer ?: base, timeout = 12).text
        }.getOrNull()
        if (!primary.isNullOrBlank()) return primary

        val path = runCatching {
            val uri = URI(url)
            uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")
        }.getOrDefault(url.removePrefix(base))

        val candidates = (listOf(base) + fallbackDomains).distinct()
        for (domain in candidates) {
            if (domain == base) continue
            val res = runCatching {
                app.get("$domain$path", referer = domain, timeout = 12).text
            }.getOrNull()
            if (!res.isNullOrBlank()) {
                runtimeDomain = domain
                mainUrl = domain
                return res
            }
        }
        return null
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val base = currentBaseUrl()
        val path = runCatching { URI(request.data).rawPath }.getOrDefault(request.data.removePrefix(base))
        val cleanBase = "$base${path.trimEnd('/')}/page/"
        val targetUrl = if (page <= 1) cleanBase.removeSuffix("page/") else "${cleanBase}$page/"

        val html = withTimeoutOrNull(15_000L) {
            getWithFallback(targetUrl, base)
        } ?: return newHomePageResponse(HomePageList(request.name, emptyList()), hasNext = false)

        val doc = Jsoup.parse(html, targetUrl)
        val rawElements = doc.select("div.blog-items article.post-item, article.post-item")
            .distinctBy { it.selectFirst("h3.entry-title a, h2.entry-title a, a.blog-img")?.attr("href") }
            .take(24)

        val shouldUseTmdb = useTmdb && !fastHome
        val items = if (!shouldUseTmdb) {
            rawElements.mapNotNull { el ->
                runCatching { el.toSearchResultWithoutTmdb(base) }.getOrNull()
            }
        } else {
            withTimeoutOrNull(12_000L) {
                rawElements.chunked(6).flatMap { batch ->
                    batch.amap { el ->
                        runCatching { el.toSearchResult(base, useTmdb = true) }.getOrNull()
                    }.filterNotNull()
                }
            } ?: rawElements.mapNotNull { el ->
                runCatching { el.toSearchResultWithoutTmdb(base) }.getOrNull()
            }
        }

        val now = System.currentTimeMillis()
        if (page == 1 && request.name == "Latest Updates" && now - lastHomeRunStamp > 15_000L) {
            seenUrlsByRun.clear()
            seenTitlesByRun.clear()
            lastHomeRunStamp = now
        }

        val runKey = "home_p$page"
        val seenUrls = seenUrlsByRun.computeIfAbsent(runKey) { ConcurrentHashMap.newKeySet() }
        val seenTitles = seenTitlesByRun.computeIfAbsent(runKey) { ConcurrentHashMap.newKeySet() }

        val dedupedPerRow = items.distinctBy { it.url.trimEnd('/').lowercase() }
        val crossCategoryUnique = dedupedPerRow.filter { item ->
            val normUrl = item.url.trimEnd('/').lowercase()
            val year = Regex("""\b(19|20)\d{2}\b""").find(item.name)?.value?.toIntOrNull()
            val normTitle = normalizeTitleKey(item.name, year)

            val newUrl = seenUrls.add(normUrl)
            val newTitle = normTitle.isBlank() || seenTitles.add(normTitle)
            newUrl && newTitle
        }

        val finalItems = when {
            request.name == "Latest Updates" -> dedupedPerRow
            crossCategoryUnique.isNotEmpty() -> crossCategoryUnique
            else -> dedupedPerRow
        }

        val hasNext = doc.selectFirst(
            "div.wp-pagenavi a.next, div.wp-pagenavi a[href*='/page/${page + 1}/'], div.wp-pagenavi a:matches(^${page + 1}$)"
        ) != null

        return newHomePageResponse(
            list = HomePageList(request.name, finalItems),
            hasNext = hasNext
        )
    }

    private fun Element.toSearchResultWithoutTmdb(baseUrl: String): SearchResponse? {
        val linkEl = selectFirst("h3.entry-title a, h2.entry-title a, a.blog-img") ?: return null
        val rawHref = linkEl.attr("href").trim()
        if (rawHref.isBlank()) return null
        val href = resolveUrl(baseUrl, rawHref)

        val rawTitle = attr("data-title").ifBlank {
            linkEl.attr("title").ifBlank { linkEl.text() }
        }.trim()
        if (rawTitle.isBlank()) return null

        val title = rawTitle
            .replace(Regex("""^Download\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(480p|720p|1080p|2160p|4K).*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        val isSeries = href.contains("/series/", true) ||
            rawTitle.contains("Season", true) ||
            rawTitle.contains("Series", true) ||
            rawTitle.contains("EP-", true) ||
            rawTitle.contains("Episode", true) ||
            rawTitle.contains("Complete Season", true)

        val posterUrl = selectFirst("img.featured-image, img.xfieldimage, img")?.let { img ->
            val src = img.attr("data-src").ifBlank {
                img.attr("data-lazy-src").ifBlank { img.attr("src") }
            }
            resolveAssetUrl(src)
        }

        val qualityText = selectFirst("div.poster-quality")?.text()?.trim().orEmpty()
        val quality = getQualityFromString(
            when {
                qualityText.contains("4K", true) -> "4K"
                qualityText.contains("Blu-Ray", true) || qualityText.contains("Bluray", true) -> "Bluray"
                qualityText.contains("WEB-DL", true) -> "WebDL"
                qualityText.contains("WEBRIP", true) -> "WebRip"
                qualityText.contains("HDTC", true) -> "HDTC"
                qualityText.contains("CAM", true) -> "Cam"
                else -> rawTitle
            }
        )

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.quality = quality
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.quality = quality
            }
        }
    }

    private suspend fun Element.toSearchResult(baseUrl: String, useTmdb: Boolean = true): SearchResponse? {
        val base = toSearchResultWithoutTmdb(baseUrl) ?: return null
        val rawTitle = attr("data-title").ifBlank {
            selectFirst("h3.entry-title a, h2.entry-title a, a.blog-img")?.let {
                it.attr("title").ifBlank { it.text() }
            }.orEmpty()
        }.trim()
        val year = Regex("""\b(19|20)\d{2}\b""").find(rawTitle)?.value?.toIntOrNull()
        val isSeries = base is TvSeriesSearchResponse

        val posterUrl = if (useTmdb && AllMoviesHubProvider.useTmdb) {
            fetchTmdbPoster(base.name, year, isSeries).posterUrl ?: base.posterUrl
        } else {
            base.posterUrl
        }

        return if (isSeries) {
            newTvSeriesSearchResponse(base.name, base.url, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.quality = base.quality
            }
        } else {
            newMovieSearchResponse(base.name, base.url, TvType.Movie) {
                this.posterUrl = posterUrl
                this.quality = base.quality
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val base = currentBaseUrl()
        val searchUrl = "$base/index.php?do=search&subaction=search&titleonly=3&story=${query.replace(" ", "+")}"
        val html = getWithFallback(searchUrl, base) ?: return emptyList()
        val doc = Jsoup.parse(html, searchUrl)
        return doc.select("div.blog-items article.post-item, article.post-item")
            .distinctBy { it.selectFirst("h3.entry-title a, h2.entry-title a, a.blog-img")?.attr("href") }
            .take(20)
            .amap { it.toSearchResult(base, useTmdb = useTmdb) }
            .filterNotNull()
    }

    override suspend fun load(url: String): LoadResponse? {
        val base = currentBaseUrl()
        val pageUrl = resolveUrl(base, url)
        val html = getWithFallback(pageUrl, base) ?: return null
        val doc = Jsoup.parse(html, pageUrl)

        val rawTitle = doc.selectFirst("h1.entry-title, h1, meta[property=og:title]")?.let {
            if (it.tagName() == "meta") it.attr("content") else it.text()
        }?.trim().orEmpty()
        if (rawTitle.isBlank()) return null

        val title = rawTitle
            .replace(Regex("""^Download\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(480p|720p|1080p|2160p|4K).*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        val year = Regex("""\b(19|20)\d{2}\b""").find(rawTitle)?.value?.toIntOrNull()
        val isSeries = pageUrl.contains("/series/", true) ||
            rawTitle.contains("Season", true) ||
            rawTitle.contains("Series", true) ||
            rawTitle.contains("EP-", true) ||
            rawTitle.contains("Episode", true)

        val tmdbMatch = fetchTmdbPoster(title, year, isSeries)
        val decodedFallback = resolveAssetUrl(
            doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?: doc.selectFirst("img.featured-image, img.xfieldimage, .entry-content img")?.let { img ->
                    img.attr("data-src").ifBlank { img.attr("data-lazy-src").ifBlank { img.attr("src") } }
                }
        )
        val poster = tmdbMatch.posterUrl ?: decodedFallback

        val plot = doc.select("div.entry-content p, .entry-content p")
            .map { it.text().trim() }
            .firstOrNull { p ->
                p.length in 45..420 &&
                    !p.startsWith("download ", ignoreCase = true) &&
                    !p.contains("1080p", ignoreCase = true) &&
                    !p.contains("480p", ignoreCase = true)
            } ?: doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()

        val tags = doc.select("#metatag a, .entry-categories a, a[rel=tag]")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && !it.startsWith("download ", ignoreCase = true) }
            .distinct()

        val contentLinks = doc.select("div.entry-content a[href], .dwd-button[href], a.button[href]")
            .mapNotNull { el ->
                val href = el.attr("data-bd-href").ifBlank { el.attr("href") }.trim()
                if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript:")) return@mapNotNull null
                val lower = href.lowercase()
                if (
                    lower.contains("telegram") ||
                    lower.contains("t.me") ||
                    lower.contains("instagram") ||
                    lower.contains("youtube") ||
                    lower.contains("sharethis.com")
                ) {
                    return@mapNotNull null
                }
                val full = resolveUrl(base, href)
                val label = el.text().trim().ifBlank { "Server" }
                label to full
            }
            .distinctBy { it.second }

        val recommendations = doc.select("article.post-item")
            .filter { it.selectFirst("h3.entry-title a, h2.entry-title a, a.blog-img")?.attr("href") != pageUrl }
            .distinctBy { it.selectFirst("h3.entry-title a, h2.entry-title a, a.blog-img")?.attr("href") }
            .take(8)
            .amap { it.toSearchResult(base, useTmdb = false) }
            .filterNotNull()

        val serializedData = contentLinks.joinToString("||") { (label, link) ->
            "$label::$link"
        }

        return if (isSeries) {
            val episodes = contentLinks.mapIndexed { idx, (label, link) ->
                newEpisode(link) {
                    this.name = label
                    this.episode = idx + 1
                }
            }
            newTvSeriesLoadResponse(title, pageUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = tmdbMatch.backdropUrl
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(title, pageUrl, TvType.Movie, serializedData.ifBlank { pageUrl }) {
                this.posterUrl = poster
                this.backgroundPosterUrl = tmdbMatch.backdropUrl
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        }
    }

    private fun isBollyDriveUrl(url: String): Boolean {
        val u = url.lowercase()
        return bollyDriveHosts.any { u.contains(it) } || u.contains("photos-stream-api.php")
    }

    private fun isDirectStream(url: String): Boolean {
        val u = url.lowercase()
        if (u.contains("sharethis.com") || u.contains("photos-stream-api.php")) return false
        return u.contains(".mp4") ||
            u.contains(".mkv") ||
            u.contains(".webm") ||
            u.contains(".m3u8") ||
            u.contains("workers.dev") ||
            u.contains("googleusercontent.com") ||
            u.contains("r2.dev")
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val base = currentBaseUrl()
        val entries = if (data.contains("::")) {
            data.split("||").mapNotNull { pair ->
                val parts = pair.split("::", limit = 2)
                if (parts.size == 2) parts[0] to parts[1] else null
            }
        } else {
            listOf("Download" to data)
        }

        if (entries.isEmpty()) return false

        var emittedAny = false
        val safeCallback: (ExtractorLink) -> Unit = { link ->
            val u = link.url.lowercase()
            if (
                !u.endsWith(".html") &&
                !u.endsWith(".htm") &&
                !u.endsWith(".php") &&
                !u.contains("sharethis.com")
            ) {
                emittedAny = true
                callback(link)
            }
        }

        withTimeoutOrNull(45_000L) {
            entries.take(8).amap { (label, rawUrl) ->
                val link = resolveUrl(base, rawUrl)
                if (link.contains("sharethis.com", ignoreCase = true)) return@amap
                runCatching {
                    when {
                        isBollyDriveUrl(link) -> {
                            if (enableBollyDrive) {
                                extractFromBollyDrive(link, base, label, subtitleCallback, safeCallback)
                            }
                        }
                        else ->
                            dispatchExtractor(link, base, label, subtitleCallback, safeCallback)
                    }
                }
            }
        }

        return emittedAny
    }

    private suspend fun extractFromBollyDrive(
        bdUrl: String,
        referer: String,
        label: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val bdHtml = runCatching { app.get(bdUrl, referer = referer, timeout = 15).text }.getOrNull() ?: return
        val bdDoc = Jsoup.parse(bdHtml, bdUrl)

        bdDoc.select("a[href*='workers.dev'], a[href*='.mkv'], a[href*='.mp4']").forEach { el ->
            val href = normalizeUrl(el.attr("href"))
            if (href.startsWith("http")) {
                val btnText = el.text().trim().ifBlank { "Cloud Resume" }
                callback(
                    newExtractorLink(
                        source = name,
                        name = "$name • $btnText",
                        url = href,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = bdUrl
                        this.quality = Qualities.P1080.value
                    }
                )
            }
        }

        bdDoc.select("button[data-dv]").forEach { btn ->
            val dvUrl = btn.attr("data-dv").trim()
            if (dvUrl.startsWith("http")) {
                callback(
                    newExtractorLink(
                        source = name,
                        name = "$name • Server 10Gbps",
                        url = dvUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = bdUrl
                        this.quality = Qualities.P1080.value
                    }
                )
            }
        }

        val mirrorLinks = bdDoc.select("a[href]")
            .mapNotNull { a ->
                val rawHref = a.attr("href").trim()
                if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:")) return@mapNotNull null
                val full = resolveUrl(bdUrl, rawHref)
                val u = full.lowercase()
                if (u.contains("sharethis.com")) return@mapNotNull null
                val supported = (enableBollyDrive && isBollyDriveUrl(full)) ||
                    (enableXCloud && u.contains("xcloud")) ||
                    (enableFilePress && (u.contains("filepress") || u.contains("filebee"))) ||
                    (enableGDFlix && u.contains("gdflix")) ||
                    u.contains("gofile.io") ||
                    (enableHlsUnwrap && u.contains("shedv455ess")) ||
                    u.contains("/redirect/") ||
                    u.contains("/stream_")
                if (!supported) return@mapNotNull null
                val mirrorName = a.text().trim().ifBlank { label }
                mirrorName to full
            }
            .distinctBy { it.second }

        mirrorLinks.take(8).amap { (mirrorName, mirrorUrl) ->
            runCatching {
                dispatchExtractor(mirrorUrl, bdUrl, mirrorName, subtitleCallback, callback)
            }
        }
    }

    private suspend fun resolveStreamOrUnwrapHtml(
        streamUrl: String,
        referer: String,
        label: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val res = runCatching {
            app.get(streamUrl, referer = referer, timeout = 12)
        }.getOrNull() ?: return

        val contentType = res.headers["content-type"].orEmpty().lowercase()
        val body = res.text

        if (contentType.contains("text/html")) {
            val extracted = Regex(
                """https?://[^\s"'<>\\]+\.(?:m3u8|mp4|mkv)(?:\?[^\s"'<>\\]*)?""",
                RegexOption.IGNORE_CASE
            )
                .findAll(body)
                .map { normalizeUrl(it.value.replace("\\/", "/")) }
                .distinct()
                .toList()

            for (candidate in extracted) {
                val isHls = candidate.contains(".m3u8", ignoreCase = true)
                callback(
                    newExtractorLink(
                        source = name,
                        name = "$name • $label (HLS)",
                        url = candidate,
                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = streamUrl
                        this.quality = Qualities.P1080.value
                    }
                )
            }
            return
        }

        val isHls = streamUrl.contains(".m3u8", ignoreCase = true) || contentType.contains("mpegurl")
        callback(
            newExtractorLink(
                source = name,
                name = "$name • $label",
                url = streamUrl,
                type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = referer
                this.quality = Qualities.P1080.value
            }
        )
    }

    private suspend fun dispatchExtractor(
        mirrorUrl: String,
        referer: String,
        mirrorName: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val cleanUrl = normalizeUrl(mirrorUrl)
        if (cleanUrl.contains("sharethis.com", ignoreCase = true)) return

        when {
            enableHlsUnwrap && (
                cleanUrl.contains("shedv455ess", ignoreCase = true) ||
                    (cleanUrl.contains(".m3u8", ignoreCase = true) && cleanUrl.contains("/stream", ignoreCase = true))
            ) ->
                resolveStreamOrUnwrapHtml(cleanUrl, referer, mirrorName, callback)
            cleanUrl.contains("xcloud", ignoreCase = true) -> {
                if (enableXCloud) {
                    XCloudExtractor().getUrl(cleanUrl, referer, subtitleCallback, callback)
                }
            }
            cleanUrl.contains("filepress", ignoreCase = true) || cleanUrl.contains("filebee", ignoreCase = true) -> {
                if (enableFilePress) {
                    FilePressExtractor().getUrl(cleanUrl, referer, subtitleCallback, callback)
                }
            }
            cleanUrl.contains("gdflix", ignoreCase = true) -> {
                if (enableGDFlix) {
                    GDFlixExtractor().getUrl(cleanUrl, referer, subtitleCallback, callback)
                }
            }
            isDirectStream(cleanUrl) ->
                callback(
                    newExtractorLink(
                        source = name,
                        name = "$name • $mirrorName",
                        url = cleanUrl,
                        type = if (cleanUrl.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = referer
                        this.quality = Qualities.Unknown.value
                    }
                )
            else -> {
                if (cleanUrl.contains("gamovideo", ignoreCase = true)) return
                val collected = mutableListOf<ExtractorLink>()
                runCatching {
                    loadExtractor(cleanUrl, referer, subtitleCallback) { ext ->
                        collected.add(ext)
                    }
                }
                for (ext in collected) {
                    callback(
                        newExtractorLink(
                            source = ext.source,
                            name = "${ext.name} • $mirrorName",
                            url = ext.url,
                            type = ext.type
                        ) {
                            this.referer = ext.referer
                            this.quality = ext.quality
                            this.headers = ext.headers
                            this.extractorData = ext.extractorData
                        }
                    )
                }
            }
        }
    }
}

