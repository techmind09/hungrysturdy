package com.hungrysturdy

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicInteger

class GokuHDProvider : MainAPI() {
    override var mainUrl: String
        get() = GokuHdSettings.gokuMainUrl
        set(value) {
            if (value.isNotBlank()) GokuHdSettings.gokuMainUrl = value
        }

    override var name = "GokuHD"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA,
        TvType.Movie,
        TvType.TvSeries,
        TvType.Cartoon
    )

    // ToonPlay / StreamIndia secondary backend (dynamic from settings)
    private val toonPlayMainUrl: String
        get() = GokuHdSettings.toonPlayMainUrl

    private val infoApiBase: String
        get() = GokuHdSettings.infoApiBase

    private val extractApiBases: List<String>
        get() = buildList {
            if (GokuHdSettings.isSourceEnabled("streamindia_extract")) {
                add("https://anime.streamindia.co.in/api")
            }
            add(infoApiBase)
        }.distinct()

    override val mainPage: List<MainPageData>
        get() = mainPageOf(*GokuHdSettings.getEnabledMainPagePairs().toTypedArray())

    private fun toonApiHeaders(origin: String = toonPlayMainUrl): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "Referer" to "$origin/",
        "Origin" to origin
    )

    private fun timeoutMs(): Long = GokuHdSettings.timeoutSeconds.toLong() * 1000L

    private fun createSlug(title: String): String {
        return title.lowercase()
            .replace(Regex("[^a-z0-9\\s-]"), "")
            .trim()
            .replace(Regex("\\s+"), "-")
    }

    private fun extractSeasonFromTitle(title: String): Int {
        return Regex("""(?i)(?:season|s)\s*0*(\d+)""").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 1
    }

    private fun cleanTitleForMatch(rawTitle: String): String {
        val cleaned = rawTitle
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(
                Regex("""(?i)\b(hindi|english|japanese|tamil|telugu|malayalam|kannada|bengali|dubbed|subbed|dub|sub|dual\s*audio|multi\s*audio|season\s*\d+|s\d+|complete|all\s*episodes|full\s*movie|movie|hd|480p|720p|1080p|4k|watch|online|free|download)\b"""),
                " "
            )
            .replace(Regex("""[:\-–|]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.ifBlank { rawTitle.trim() }
    }

    private fun resolveRelativeUrl(baseDomain: String, rawHref: String): String {
        val clean = rawHref.trim()
        if (clean.isBlank()) return ""
        return when {
            clean.startsWith("http://", true) || clean.startsWith("https://", true) -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> "${baseDomain.removeSuffix("/")}$clean"
            else -> "${baseDomain.removeSuffix("/")}/$clean"
        }
    }

    private fun replaceUrlOrigin(fullUrl: String, newOrigin: String): String {
        return try {
            val uri = URI(fullUrl)
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            "${newOrigin.removeSuffix("/")}$path$query"
        } catch (_: Exception) {
            fullUrl
        }
    }

    /**
     * Fetches a GokuHD URL with automatic Moved-Domain detection + Clone/Mirror URL failover.
     * Returns Pair(responseText, activeBaseDomainUsed).
     */
    private suspend fun fetchGokuHtmlWithFailover(targetUrl: String): Pair<String, String>? {
        val candidates = GokuHdSettings.allGokuCandidateDomains()
        val originalOrigin = GokuHdSettings.extractOrigin(targetUrl) ?: mainUrl

        for ((index, candidateDomain) in candidates.withIndex()) {
            val effectiveUrl = if (index == 0 && targetUrl.startsWith(candidateDomain, ignoreCase = true)) {
                targetUrl
            } else {
                replaceUrlOrigin(targetUrl, candidateDomain)
            }

            val res = withTimeoutOrNull(timeoutMs()) {
                try {
                    VegaNet.fetchWithCf(effectiveUrl, referer = "$candidateDomain/")
                } catch (_: Exception) {
                    null
                }
            }

            if (res != null && res.code in 200..399 && res.text.isNotBlank()) {
                // Check if page canonical / refresh indicates domain moved
                if (GokuHdSettings.autoFollowMovedDomain && res.text.contains("<html", ignoreCase = true)) {
                    val detected = extractMovedHostFromHtml(res.text, candidateDomain)
                    if (detected != null) {
                        GokuHdSettings.promoteActiveGokuDomain(detected)
                    }
                }
                if (index > 0 && GokuHdSettings.autoFollowMovedDomain) {
                    GokuHdSettings.promoteActiveGokuDomain(candidateDomain)
                }
                return res.text to candidateDomain
            }

            // If primary failed, check HTTP redirect directly via app.get
            if (index == 0 && GokuHdSettings.autoFollowMovedDomain) {
                val movedOrigin = GokuHdSettings.detectMovedDomain(originalOrigin, GokuHdSettings.timeoutSeconds.toLong())
                if (movedOrigin != null && !movedOrigin.equals(candidateDomain, ignoreCase = true)) {
                    GokuHdSettings.promoteActiveGokuDomain(movedOrigin)
                    val movedUrl = replaceUrlOrigin(targetUrl, movedOrigin)
                    val movedRes = withTimeoutOrNull(timeoutMs()) {
                        try {
                            VegaNet.fetchWithCf(movedUrl, referer = "$movedOrigin/")
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (movedRes != null && movedRes.code in 200..399 && movedRes.text.isNotBlank()) {
                        return movedRes.text to movedOrigin
                    }
                }
            }
        }
        return null
    }

    private fun extractMovedHostFromHtml(html: String, currentDomain: String): String? {
        return try {
            val currentOrigin = GokuHdSettings.extractOrigin(currentDomain) ?: return null
            val doc = Jsoup.parse(html)
            val metaRefresh = doc.selectFirst("meta[http-equiv=refresh]")?.attr("content").orEmpty()
            val refreshUrl = Regex("""(?i)url\s*=\s*['"]?([^'";\s]+)""").find(metaRefresh)?.groupValues?.get(1).orEmpty()
            val refreshOrigin = GokuHdSettings.extractOrigin(refreshUrl)
            if (refreshOrigin != null && !refreshOrigin.equals(currentOrigin, true)) {
                return refreshOrigin
            }
            val canonical = doc.selectFirst("link[rel=canonical]")?.attr("href").orEmpty()
            val canonicalOrigin = GokuHdSettings.extractOrigin(canonical)
            if (canonicalOrigin != null && !canonicalOrigin.equals(currentOrigin, true)) {
                // Only promote canonical if it looks like a moved goku/anime site and not an external CDN
                if (!canonicalOrigin.contains("google") && !canonicalOrigin.contains("cloudflare")) {
                    return canonicalOrigin
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun titleMatchScore(targetClean: String, candidateRaw: String, desiredSeason: Int, isMovie: Boolean): Int {
        val candClean = cleanTitleForMatch(candidateRaw).lowercase()
        val tgt = targetClean.lowercase()
        if (candClean.isBlank() || tgt.isBlank()) return 0

        var score = 0
        if (candClean == tgt) score += 100
        else if (candClean.contains(tgt) || tgt.contains(candClean)) score += 60

        val targetWords = tgt.split(Regex("\\s+")).filter { it.length >= 2 }.toSet()
        val candWords = candClean.split(Regex("\\s+")).filter { it.length >= 2 }.toSet()
        if (targetWords.isNotEmpty() && candWords.isNotEmpty()) {
            val overlap = targetWords.intersect(candWords).size
            val ratio = (overlap * 100) / targetWords.size
            score += ratio
        }

        if (!isMovie && desiredSeason > 1) {
            val candSeason = extractSeasonFromTitle(candidateRaw)
            if (candSeason == desiredSeason) score += 40
            else if (candSeason > 1 && candSeason != desiredSeason) score -= 25
        }
        val candIsMovie = candidateRaw.contains("movie", true)
        if (isMovie && candIsMovie) score += 20
        if (!isMovie && candIsMovie) score -= 15

        return score
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data.startsWith("toon:")) {
            val sectionKey = request.data.removePrefix("toon:")
            val results = mutableListOf<SearchResponse>()

            if (page == 1 && !sectionKey.startsWith("lang:") && GokuHdSettings.isSourceEnabled("toonplay")) {
                try {
                    val res = app.get(
                        "$infoApiBase/home",
                        headers = toonApiHeaders(),
                        timeout = GokuHdSettings.timeoutSeconds.toLong()
                    ).text
                    val dataObj = JSONObject(res).optJSONObject("data")
                    val arr = dataObj?.optJSONArray(sectionKey)

                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            parseToonApiItem(obj)?.let { results.add(it) }
                        }
                    }
                } catch (_: Exception) {}
            }

            if ((results.isEmpty() || page > 1 || sectionKey.startsWith("lang:")) &&
                GokuHdSettings.anilistFallback &&
                GokuHdSettings.isSourceEnabled("anilist")
            ) {
                results.addAll(fetchAniListFallback(sectionKey, page))
            }

            val unique = results.distinctBy { it.url }
            return newHomePageResponse(request.name, unique, hasNext = unique.isNotEmpty())
        }

        if (!GokuHdSettings.isSourceEnabled("gokuhd")) {
            return newHomePageResponse(request.name, emptyList(), hasNext = false)
        }

        val pageUrl = if (page <= 1) {
            request.data
        } else {
            val trimmed = request.data.removeSuffix("/")
            "$trimmed/page/$page/"
        }

        val (html, activeDomain) = fetchGokuHtmlWithFailover(pageUrl)
            ?: return newHomePageResponse(emptyList(), hasNext = false)
        val doc = Jsoup.parse(html)

        val home = doc.select("a:has(p.poster-title), article, div.post, div.item")
            .mapNotNull { it.toSearchResult(activeDomain) }
            .distinctBy { it.url }

        return newHomePageResponse(request.name, home, hasNext = home.isNotEmpty())
    }

    private fun Element.toSearchResult(baseDomain: String = mainUrl): SearchResponse? {
        val titleEl = this.selectFirst("p.poster-title, .poster-title, .entry-title a, h2.entry-title a, h3.entry-title a, h2 a, h3 a, .post-title a, a[title]")
            ?: (if (this.tagName() == "a") this else this.selectFirst("a[href]"))
            ?: return null

        val rawTitle = titleEl.attr("title").takeIf { it.isNotBlank() }
            ?: titleEl.text().trim()
                .ifBlank { this.selectFirst("img")?.attr("alt")?.trim().orEmpty() }

        val title = rawTitle.replace("Permalink to ", "", ignoreCase = true).trim()
        if (title.isBlank()) return null

        val hrefTag = if (this.tagName() == "a") this else (titleEl.takeIf { it.tagName() == "a" } ?: this.selectFirst("a[href]"))
        val href = resolveRelativeUrl(baseDomain, hrefTag?.attr("href").orEmpty())
        if (href.isBlank() || href == baseDomain || href == "$baseDomain/") return null

        val img = this.selectFirst("img")
        val posterUrl = resolveRelativeUrl(
            baseDomain,
            img?.attr("data-lazy-src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("srcset")?.substringBefore(" ")?.takeIf { it.isNotBlank() }
                ?: img?.attr("src").orEmpty()
        )

        val isDub = title.contains("Hindi", true) || title.contains("Dub", true)
        val isSub = title.contains("Sub", true)

        return newAnimeSearchResponse(title, href, TvType.Anime) {
            this.posterUrl = posterUrl
            this.addDubStatus(isDub, isSub)
        }
    }

    private fun parseToonApiItem(item: JSONObject, originBase: String = toonPlayMainUrl): SearchResponse? {
        val title = item.optString("title").trim()
        val id = item.optString("id").trim()
        if (title.isBlank() || id.isBlank()) return null

        val typeStr = item.optString("type").lowercase()
        val isMovie = typeStr.contains("movie") || id.startsWith("movies-") || id.startsWith("movie-")

        val poster = item.optString("image").ifBlank {
            item.optString("poster_image").ifBlank {
                item.optString("image_url").ifBlank {
                    item.optString("backdrop")
                }
            }
        }.trim()

        val epCount = item.optInt("latest_episode", 0).takeIf { it > 0 }
            ?: Regex("""EP:(\d+)""").find(item.optString("episodes"))?.groupValues?.get(1)?.toIntOrNull()

        val itemUrl = "$originBase/watch/$id"

        return newAnimeSearchResponse(title, itemUrl, if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = fixUrlNull(poster)
            this.addDubStatus(DubStatus.Dubbed, epCount)
            this.addDubStatus(DubStatus.Subbed, epCount)
        }
    }

    private suspend fun fetchAniListFallback(section: String, page: Int): List<SearchResponse> {
        val sort = when (section) {
            "trending", "hero" -> "TRENDING_DESC"
            "latest_releases", "global_latest_releases" -> "UPDATED_AT_DESC"
            else -> "POPULARITY_DESC"
        }
        val format = if (section == "popular_movies") "MOVIE" else "TV"

        val query = """
            query {
              Page(page: $page, perPage: 30) {
                media(type: ANIME, format: $format, sort: [$sort]) {
                  id
                  title { english romaji }
                  coverImage { extraLarge large }
                  format
                  episodes
                }
              }
            }
        """.trimIndent()

        return try {
            val res = app.post(
                "https://graphql.anilist.co",
                headers = mapOf("Content-Type" to "application/json"),
                json = mapOf("query" to query),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text

            val mediaArray = JSONObject(res)
                .optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()

            val list = mutableListOf<SearchResponse>()
            for (i in 0 until mediaArray.length()) {
                val item = mediaArray.optJSONObject(i) ?: continue
                val titleObj = item.optJSONObject("title")
                val title = titleObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: titleObj?.optString("romaji").orEmpty()
                if (title.isBlank()) continue

                val poster = item.optJSONObject("coverImage")?.let {
                    it.optString("extraLarge").ifBlank { it.optString("large") }
                }.orEmpty()

                val isMovie = item.optString("format") == "MOVIE"
                val slug = createSlug(title)
                val prefix = if (isMovie) "movies" else "series"
                val epCount = item.optInt("episodes", 0).takeIf { it > 0 }

                list.add(
                    newAnimeSearchResponse(title, "$toonPlayMainUrl/watch/$prefix-$slug", if (isMovie) TvType.AnimeMovie else TvType.Anime) {
                        this.posterUrl = poster
                        this.addDubStatus(DubStatus.Dubbed, epCount)
                        this.addDubStatus(DubStatus.Subbed, epCount)
                    }
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun searchGokuStyleDomain(baseDomain: String, cleanQuery: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
        val searchUrl = "${baseDomain.removeSuffix("/")}/search.php?q=$encodedQuery&page=1"
        val out = mutableListOf<SearchResponse>()

        val text = withTimeoutOrNull(timeoutMs()) {
            VegaNet.retry(attempts = GokuHdSettings.retryAttempts, gapMs = 700L) {
                try {
                    val res = VegaNet.fetchWithCf(searchUrl, referer = "$baseDomain/")
                    if (res?.code == 200) res.text else null
                } catch (_: Exception) {
                    null
                }
            }
        }

        if (!text.isNullOrBlank()) {
            try {
                val hits = JSONObject(text).optJSONArray("hits")
                if (hits != null) {
                    for (i in 0 until hits.length()) {
                        val d = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                        val title = d.optString("post_title")
                        val permalink = d.optString("permalink")
                        val poster = d.optString("post_thumbnail").takeIf { it.startsWith("http") }
                            ?: d.optString("poster").takeIf { it.startsWith("http") }
                            ?: ""

                        if (title.isBlank() || permalink.isBlank()) continue

                        val absUrl = resolveRelativeUrl(baseDomain, permalink)
                        val isDub = title.contains("Hindi", true) || title.contains("Dub", true)
                        val isSub = title.contains("Sub", true)

                        out.add(
                            newAnimeSearchResponse(title, absUrl, TvType.Anime) {
                                this.posterUrl = resolveRelativeUrl(baseDomain, poster)
                                this.addDubStatus(isDub, isSub)
                            }
                        )
                    }
                }
            } catch (_: Exception) {}
        }

        // Fallback WordPress / HTML search on GokuHD clone domains
        if (out.isEmpty()) {
            val wpUrl = "${baseDomain.removeSuffix("/")}/?s=$encodedQuery"
            val html = withTimeoutOrNull(timeoutMs()) {
                try {
                    VegaNet.fetchWithCf(wpUrl, referer = "$baseDomain/")?.text
                } catch (_: Exception) {
                    null
                }
            }
            if (!html.isNullOrBlank()) {
                val doc = Jsoup.parse(html)
                doc.select("a:has(p.poster-title), article, div.post, div.item, div.result-item, li.film_list-wrap")
                    .mapNotNull { it.toSearchResult(baseDomain) }
                    .forEach { out.add(it) }
            }
        }

        return out.distinctBy { it.url }
    }

    private suspend fun searchGokuHDOnly(cleanQuery: String): List<SearchResponse> {
        if (!GokuHdSettings.isSourceEnabled("gokuhd")) return emptyList()

        for ((idx, domain) in GokuHdSettings.allGokuCandidateDomains().withIndex()) {
            val results = searchGokuStyleDomain(domain, cleanQuery)
            if (results.isNotEmpty()) {
                if (idx > 0 && GokuHdSettings.autoFollowMovedDomain) {
                    GokuHdSettings.promoteActiveGokuDomain(domain)
                }
                return results
            }
        }
        return emptyList()
    }

    private suspend fun searchToonPlayOnly(
        cleanQuery: String,
        apiBaseOverride: String = infoApiBase,
        originOverride: String = toonPlayMainUrl
    ): List<SearchResponse> {
        if (apiBaseOverride == infoApiBase && !GokuHdSettings.isSourceEnabled("toonplay")) return emptyList()

        val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
        val out = mutableListOf<SearchResponse>()

        try {
            val res = app.get(
                "$apiBaseOverride/search?q=$encodedQuery",
                headers = toonApiHeaders(originOverride),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            val root = JSONObject(res)
            val arr = root.optJSONArray("results")
                ?: root.optJSONArray("data")
                ?: root.optJSONObject("data")?.optJSONArray("results")
                ?: root.optJSONObject("data")?.optJSONArray("anime")

            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseToonApiItem(obj, originOverride)?.let { out.add(it) }
                }
            }
        } catch (_: Exception) {}

        if (out.isEmpty()) {
            try {
                val homeRes = app.get(
                    "$apiBaseOverride/home",
                    headers = toonApiHeaders(originOverride),
                    timeout = GokuHdSettings.timeoutSeconds.toLong()
                ).text
                val dataObj = JSONObject(homeRes).optJSONObject("data")
                val sections = listOf("trending", "popular_series", "popular_movies", "latest_releases", "global_latest_releases")
                for (sec in sections) {
                    val arr = dataObj?.optJSONArray(sec) ?: continue
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (obj.optString("title").contains(cleanQuery, ignoreCase = true)) {
                            parseToonApiItem(obj, originOverride)?.let { out.add(it) }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        return out.distinctBy { it.url }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        return if (GokuHdSettings.parallelFetch) {
            coroutineScope {
                val gokuDeferred = async { searchGokuHDOnly(cleanQuery) }
                val toonDeferred = async { searchToonPlayOnly(cleanQuery) }
                (gokuDeferred.await() + toonDeferred.await()).distinctBy { it.url }
            }
        } else {
            (searchGokuHDOnly(cleanQuery) + searchToonPlayOnly(cleanQuery)).distinctBy { it.url }
        }
    }

    private data class GokuParsedPage(
        val title: String,
        val poster: String,
        val description: String,
        val isMovie: Boolean,
        val allMovieLinks: List<EpisodeLink>,
        val episodeMap: Map<Int, List<EpisodeLink>>
    )

    private suspend fun parseGokuHDPage(url: String, customDomain: String? = null): GokuParsedPage? {
        val pair = if (customDomain == null) {
            fetchGokuHtmlWithFailover(url)
        } else {
            val text = withTimeoutOrNull(timeoutMs()) {
                try {
                    VegaNet.fetchWithCf(url, referer = "$customDomain/")?.text
                } catch (_: Exception) {
                    null
                }
            }
            if (text.isNullOrBlank()) null else (text to customDomain)
        } ?: return null

        val (html, activeDomain) = pair
        val doc = Jsoup.parse(html)

        val title = doc.selectFirst(".single-post-title")?.text()
            ?: doc.selectFirst("h1.entry-title")?.text()
            ?: doc.selectFirst("h2.entry-title")?.text()
            ?: doc.selectFirst("h1")?.text()
            ?: "Anime"

        val poster = resolveRelativeUrl(
            activeDomain,
            doc.selectFirst("meta[property='og:image']")?.attr("content")
                ?: doc.selectFirst(".single-entry-body img")?.attr("src")
                ?: doc.selectFirst(".post-image img")?.attr("src")
                ?: doc.selectFirst("div.post-thumbnail img")?.attr("src")
                ?: ""
        )

        val description = doc.selectFirst(".xp-plot-box")?.text()
            ?: doc.selectFirst(".entry-content")?.text()
            ?: doc.selectFirst("div.entry-summary")?.text()
            ?: "No Plot Found"

        val isMovie = title.contains("Movie", true)
        val episodeMap = LinkedHashMap<Int, MutableList<EpisodeLink>>()
        val allLinksForMovie = mutableListOf<EpisodeLink>()

        doc.select("a.wp-download-btn, a.xp-download-btn, a.btn-download, a.btn, .single-entry-body a, .entry-content a, div.btn-danger, button.btn").forEach { element ->
            val epLink = element.attr("href").takeIf { it.isNotBlank() }
                ?: element.attr("onclick").let { onclick ->
                    Regex("""openInNewTab\(['"]([^'"]+)['"]\)""").find(onclick)?.groupValues?.get(1)
                } ?: ""

            val epName = element.text().trim()
            val parentText = element.parent()?.previousElementSibling()?.text().orEmpty()

            if (epLink.startsWith("http") && GokuHDSources.isServerLink(epLink)) {
                allLinksForMovie.add(EpisodeLink(epLink, null))

                val epNum = Regex("""(?i)ep(?:isode)?\.?\s*0*(\d{1,3})""").find(epName)?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex("""(?i)ep(?:isode)?\.?\s*0*(\d{1,3})""").find(parentText)?.groupValues?.get(1)?.toIntOrNull()
                    ?: 1

                episodeMap.getOrPut(epNum) { mutableListOf() }.add(EpisodeLink(epLink, epNum))
            }
        }

        val finalEpisodeMap = LinkedHashMap<Int, List<EpisodeLink>>()
        if (episodeMap.size <= 1 && episodeMap[1]?.any { it.source.contains("nexdrive", true) } == true) {
            val nexLinks = episodeMap[1].orEmpty()
            val detectedEps = mutableSetOf<Int>()
            nexLinks.forEach { linkObj ->
                GokuHDSources.fetchDrivePage(linkObj.source)?.episodes?.keys?.let { detectedEps.addAll(it) }
            }
            if (detectedEps.isNotEmpty()) {
                detectedEps.sorted().forEach { epNum ->
                    finalEpisodeMap[epNum] = nexLinks.map { EpisodeLink(it.source, epNum) }
                }
            } else {
                finalEpisodeMap[1] = nexLinks
            }
        } else {
            episodeMap.forEach { (epNum, links) ->
                finalEpisodeMap[epNum] = links.distinctBy { it.source }
            }
        }

        return GokuParsedPage(
            title = title,
            poster = poster,
            description = description,
            isMovie = isMovie,
            allMovieLinks = allLinksForMovie.distinctBy { it.source },
            episodeMap = finalEpisodeMap
        )
    }

    override suspend fun load(url: String): LoadResponse {
        if (url.contains("toonplay.in", ignoreCase = true) ||
            url.contains("animesalt", ignoreCase = true) ||
            url.startsWith(toonPlayMainUrl, ignoreCase = true)
        ) {
            return loadToonPlay(url)
        }

        val parsed = parseGokuHDPage(url) ?: throw ErrorLoadingException("Failed to load page")
        val seasonNum = extractSeasonFromTitle(parsed.title)

        return if (parsed.isMovie) {
            val movieData = CombinedEpisodeData(
                title = parsed.title,
                season = 1,
                episode = 1,
                isMovie = true,
                gokuLinks = parsed.allMovieLinks
            ).toJson()

            newMovieLoadResponse(parsed.title, url, TvType.AnimeMovie, movieData) {
                this.posterUrl = parsed.poster
                this.plot = parsed.description
            }
        } else {
            val episodes = parsed.episodeMap.map { (epNum, links) ->
                val epData = CombinedEpisodeData(
                    title = parsed.title,
                    season = seasonNum,
                    episode = epNum,
                    isMovie = false,
                    gokuLinks = links
                ).toJson()

                newEpisode(epData) {
                    this.name = "Episode $epNum"
                    this.season = seasonNum
                    this.episode = epNum
                }
            }

            newTvSeriesLoadResponse(parsed.title, url, TvType.Anime, episodes) {
                this.posterUrl = parsed.poster
                this.plot = parsed.description
            }
        }
    }

    private suspend fun loadToonPlay(url: String): LoadResponse {
        val slugId = url.substringAfter("id=")
            .substringAfter("/watch/")
            .substringAfter("/info/")
            .substringBefore("?")
            .substringBefore("&")
            .trim('/')

        var title = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
            .replace("-", " ")
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        var poster = ""
        var backdrop = ""
        var plot = ""
        var year: Int? = null
        val tags = mutableListOf<String>()
        var isMovie = slugId.startsWith("movies-") || slugId.startsWith("movie-")
        val episodes = mutableListOf<Episode>()
        val recommendations = mutableListOf<SearchResponse>()

        try {
            val res = app.get(
                "$infoApiBase/info?id=$slugId",
                headers = toonApiHeaders(),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            val root = JSONObject(res)
            val anime = root.optJSONObject("anime") ?: root.optJSONObject("data")

            if (anime != null) {
                title = anime.optString("title").ifBlank { title }
                poster = anime.optString("image").ifBlank { poster }
                backdrop = anime.optString("backdrop").ifBlank { poster }
                plot = anime.optString("overview").ifBlank { plot }
                year = anime.optString("year").toIntOrNull()

                val typeStr = anime.optString("type").lowercase()
                if (typeStr.contains("movie")) isMovie = true

                val genresArr = anime.optJSONArray("genres")
                if (genresArr != null) {
                    for (i in 0 until genresArr.length()) {
                        val g = genresArr.optString(i).trim()
                        if (g.isNotBlank()) tags.add(g)
                    }
                }

                val recsArr = anime.optJSONArray("recommendations")
                if (recsArr != null) {
                    for (i in 0 until recsArr.length()) {
                        val rObj = recsArr.optJSONObject(i) ?: continue
                        parseToonApiItem(rObj)?.let { recommendations.add(it) }
                    }
                }

                val seasonsList = anime.optJSONArray("seasonsList")
                if (seasonsList != null && seasonsList.length() > 0) {
                    for (sIdx in 0 until seasonsList.length()) {
                        val sObj = seasonsList.optJSONObject(sIdx) ?: continue
                        val seasonNum = sObj.optString("season").toIntOrNull() ?: (sIdx + 1)
                        val epsArr = sObj.optJSONArray("episodes") ?: continue

                        for (eIdx in 0 until epsArr.length()) {
                            val epObj = epsArr.optJSONObject(eIdx) ?: continue
                            val epNum = epObj.optInt("number", eIdx + 1)
                            val epTitle = epObj.optString("title").ifBlank { "Episode $epNum" }
                            val epId = epObj.optString("id").trim('/')
                            val epThumb = epObj.optString("image").trim()

                            val episodeUrl = when {
                                epId.startsWith("http") -> epId
                                epId.isNotBlank() -> "https://animesalt.cx/$epId/"
                                else -> "https://animesalt.cx/episode/${slugId.removePrefix("series-")}-${seasonNum}x$epNum/"
                            }

                            val epData = CombinedEpisodeData(
                                title = title,
                                season = seasonNum,
                                episode = epNum,
                                isMovie = isMovie,
                                toonEpisodeUrl = episodeUrl,
                                toonSlugId = slugId
                            ).toJson()

                            episodes.add(
                                newEpisode(epData) {
                                    this.name = epTitle
                                    this.season = seasonNum
                                    this.episode = epNum
                                    this.posterUrl = fixUrlNull(epThumb)
                                }
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")

        return if (isMovie) {
            val movieEpisodeUrl = if (episodes.isNotEmpty()) {
                tryParseJson<CombinedEpisodeData>(episodes.first().data)?.toonEpisodeUrl
                    ?: "https://animesalt.cx/movies/$cleanSlug/"
            } else {
                "https://animesalt.cx/movies/$cleanSlug/"
            }

            val movieData = CombinedEpisodeData(
                title = title,
                season = 1,
                episode = 1,
                isMovie = true,
                toonEpisodeUrl = movieEpisodeUrl,
                toonSlugId = slugId
            ).toJson()

            newMovieLoadResponse(title, url, TvType.AnimeMovie, movieData) {
                this.posterUrl = fixUrlNull(poster)
                this.backgroundPosterUrl = fixUrlNull(backdrop)
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        } else {
            if (episodes.isEmpty()) {
                val epData = CombinedEpisodeData(
                    title = title,
                    season = 1,
                    episode = 1,
                    isMovie = false,
                    toonEpisodeUrl = "https://animesalt.cx/episode/$cleanSlug-1x1/",
                    toonSlugId = slugId
                ).toJson()
                episodes.add(
                    newEpisode(epData) {
                        this.name = "Episode 1"
                        this.season = 1
                        this.episode = 1
                    }
                )
            }

            newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
                this.posterUrl = fixUrlNull(poster)
                this.backgroundPosterUrl = fixUrlNull(backdrop)
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val combined = tryParseJson<CombinedEpisodeData>(data)

        // Legacy fallback if raw URL or old payload is passed
        if (combined == null) {
            if (data.contains("animesalt.cx", ignoreCase = true)) {
                return if (GokuHdSettings.isSourceEnabled("toonplay")) {
                    resolveToonPlayFromUrl(data, "", subtitleCallback, callback)
                } else {
                    false
                }
            }
            if (data.startsWith("http")) {
                return if (GokuHdSettings.isSourceEnabled("gokuhd")) {
                    resolveGokuLinks(listOf(EpisodeLink(data, null)), callback)
                } else {
                    false
                }
            }
            return false
        }

        suspend fun runGoku(): Boolean {
            if (!GokuHdSettings.isSourceEnabled("gokuhd")) return false
            return withTimeoutOrNull(timeoutMs()) {
                try {
                    val linksToResolve = if (combined.gokuLinks.isNotEmpty()) {
                        combined.gokuLinks
                    } else if (combined.title.isNotBlank()) {
                        findMatchingGokuLinks(combined)
                    } else {
                        emptyList()
                    }
                    if (linksToResolve.isNotEmpty()) {
                        resolveGokuLinks(linksToResolve, callback)
                    } else {
                        false
                    }
                } catch (_: Exception) {
                    false
                }
            } ?: false
        }

        suspend fun runToon(): Boolean {
            if (!GokuHdSettings.isSourceEnabled("toonplay")) return false
            return withTimeoutOrNull(timeoutMs()) {
                try {
                    if (!combined.toonEpisodeUrl.isNullOrBlank()) {
                        resolveToonPlayFromUrl(combined.toonEpisodeUrl, combined.toonSlugId, subtitleCallback, callback)
                    } else if (combined.title.isNotBlank()) {
                        findAndResolveToonPlay(combined, subtitleCallback, callback)
                    } else {
                        false
                    }
                } catch (_: Exception) {
                    false
                }
            } ?: false
        }

        val extraDomains = if (combined.title.isNotBlank()) {
            GokuHdSettings.getEnabledCustomDomains()
        } else {
            emptyList()
        }

        return if (GokuHdSettings.parallelFetch) {
            coroutineScope {
                val gokuJob = async { runGoku() }
                val toonJob = async { runToon() }
                val customJobs = extraDomains.map { domainSrc ->
                    async {
                        withTimeoutOrNull(timeoutMs()) {
                            resolveCustomDomainSource(domainSrc, combined, subtitleCallback, callback)
                        } ?: false
                    }
                }
                val gokuFound = gokuJob.await()
                val toonFound = toonJob.await()
                val customFound = customJobs.awaitAll().any { it }
                gokuFound || toonFound || customFound
            }
        } else {
            val gokuFound = runGoku()
            val toonFound = runToon()
            var customFound = false
            for (domainSrc in extraDomains) {
                val ok = withTimeoutOrNull(timeoutMs()) {
                    resolveCustomDomainSource(domainSrc, combined, subtitleCallback, callback)
                } ?: false
                if (ok) customFound = true
            }
            gokuFound || toonFound || customFound
        }
    }

    // =========================================================================
    // CUSTOM / OTHER DOMAIN AUTO TITLE-MATCHING STREAM FETCHER
    // =========================================================================
    private suspend fun resolveCustomDomainSource(
        domainSrc: GokuHdSettings.CustomDomainSource,
        combined: CombinedEpisodeData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return false

        val base = GokuHdSettings.normalizeDomainUrl(domainSrc.baseUrl)
        if (base.isBlank()) return false

        // 1. ToonPlay / StreamIndia API compatible domain
        if (domainSrc.mode == "TOON_API") {
            val apiBase = if (base.endsWith("/api")) base else "$base/api"
            return findAndResolveToonPlay(
                combined = combined,
                subtitleCallback = subtitleCallback,
                callback = callback,
                sourceLabel = domainSrc.name,
                apiBaseOverride = apiBase,
                originOverride = base
            )
        }

        // 2. GokuHD Clone layout domain
        if (domainSrc.mode == "GOKU_CLONE") {
            val results = searchGokuStyleDomain(base, query)
            val best = pickBestTitleMatch(results, query, combined) ?: return false
            val parsed = parseGokuHDPage(best.url, customDomain = base) ?: return false
            val links = if (combined.isMovie || parsed.isMovie) {
                parsed.allMovieLinks
            } else {
                parsed.episodeMap[combined.episode] ?: parsed.episodeMap[1].orEmpty()
            }
            if (links.isEmpty()) return false
            return resolveGokuLinks(links, callback, sourceLabel = domainSrc.name, refererBase = base)
        }

        // 3. AUTO or GENERIC_EMBED: multi-strategy search + title match + multi-extractor playback
        if (domainSrc.mode == "AUTO") {
            // Try StreamIndia/Toon API if endpoint responds
            val apiBase = if (base.endsWith("/api")) base else "$base/api"
            val apiMatches = searchToonPlayOnly(query, apiBaseOverride = apiBase, originOverride = base)
            if (apiMatches.isNotEmpty()) {
                val ok = findAndResolveToonPlay(
                    combined = combined,
                    subtitleCallback = subtitleCallback,
                    callback = callback,
                    sourceLabel = domainSrc.name,
                    apiBaseOverride = apiBase,
                    originOverride = base
                )
                if (ok) return true
            }
        }

        val searchCandidates = searchGenericDomain(base, query)
        val bestMatch = pickBestTitleMatch(searchCandidates, query, combined) ?: return false

        val pageHtml = fetchGenericHtml(bestMatch.url, referer = "$base/") ?: return false
        val doc = Jsoup.parse(pageHtml)

        // If series and episode page link exists, navigate into the matching episode page
        val targetDoc = if (!combined.isMovie) {
            val epPageUrl = findMatchingEpisodeLink(doc, base, combined.season, combined.episode)
            if (epPageUrl != null && !epPageUrl.equals(bestMatch.url, ignoreCase = true)) {
                fetchGenericHtml(epPageUrl, referer = bestMatch.url)?.let { Jsoup.parse(it) } ?: doc
            } else {
                doc
            }
        } else {
            doc
        }

        return extractAndEmitStreamsFromPage(
            doc = targetDoc,
            rawHtml = targetDoc.outerHtml(),
            pageUrl = bestMatch.url,
            baseDomain = base,
            sourceLabel = domainSrc.name,
            episodeNum = if (combined.isMovie) null else combined.episode,
            subtitleCallback = subtitleCallback,
            callback = callback
        )
    }

    private fun pickBestTitleMatch(
        results: List<SearchResponse>,
        cleanQuery: String,
        combined: CombinedEpisodeData
    ): SearchResponse? {
        if (results.isEmpty()) return null
        val scored = results.map { item ->
            item to titleMatchScore(cleanQuery, item.name, combined.season, combined.isMovie)
        }.sortedByDescending { it.second }
        val top = scored.first()
        return if (top.second >= 35) top.first else null
    }

    private suspend fun fetchGenericHtml(url: String, referer: String): String? {
        return withTimeoutOrNull(timeoutMs()) {
            try {
                VegaNet.fetchWithCf(url, referer = referer)?.text?.takeIf { it.isNotBlank() }
                    ?: app.get(url, headers = mapOf("Referer" to referer), timeout = GokuHdSettings.timeoutSeconds.toLong()).text
            } catch (_: Exception) {
                try {
                    app.get(url, headers = mapOf("Referer" to referer), timeout = GokuHdSettings.timeoutSeconds.toLong()).text
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private suspend fun searchGenericDomain(baseDomain: String, cleanQuery: String): List<SearchResponse> {
        val gokuStyle = searchGokuStyleDomain(baseDomain, cleanQuery)
        if (gokuStyle.isNotEmpty()) return gokuStyle

        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val searchUrls = listOf(
            "$baseDomain/search?q=$encoded",
            "$baseDomain/search?keyword=$encoded",
            "$baseDomain/search/$encoded/"
        )

        for (sUrl in searchUrls) {
            val html = fetchGenericHtml(sUrl, referer = "$baseDomain/") ?: continue
            val doc = Jsoup.parse(html)
            val parsed = doc.select("article, div.post, div.item, div.flw-item, div.result-item, li.item, a:has(img)")
                .mapNotNull { it.toSearchResult(baseDomain) }
                .distinctBy { it.url }
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun findMatchingEpisodeLink(doc: Document, baseDomain: String, season: Int, episode: Int): String? {
        val epPad = episode.toString().padStart(2, '0')
        val sPad = season.toString().padStart(2, '0')
        val patterns = listOf(
            Regex("""(?i)\bs0*$season\s*e0*$episode\b"""),
            Regex("""(?i)\b${season}x0*$episode\b"""),
            Regex("""(?i)\bep(?:isode)?\.?\s*0*$episode\b"""),
            Regex("""(?i)-s0*${sPad}e0*${epPad}(?:[^0-9]|$)"""),
            Regex("""(?i)-episode-0*$episode(?:[^0-9]|$)""")
        )

        val anchors = doc.select("a[href]")
        for (a in anchors) {
            val href = resolveRelativeUrl(baseDomain, a.attr("href"))
            if (href.isBlank() || href.startsWith("javascript", true)) continue
            if (GokuHDSources.isServerLink(href)) continue
            val text = "${a.text()} ${a.attr("title")} $href"
            if (patterns.any { it.containsMatchIn(text) }) {
                return href
            }
        }
        return null
    }

    private suspend fun extractAndEmitStreamsFromPage(
        doc: Document,
        rawHtml: String,
        pageUrl: String,
        baseDomain: String,
        sourceLabel: String,
        episodeNum: Int?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)

        // A. GokuHDSources compatible links (NexDrive / file hosts / download buttons)
        val gokuStyleLinks = mutableListOf<EpisodeLink>()
        doc.select("a[href], button[onclick]").forEach { el ->
            val link = el.attr("href").takeIf { it.isNotBlank() }
                ?: Regex("""openInNewTab\(['"]([^'"]+)['"]\)""").find(el.attr("onclick"))?.groupValues?.get(1).orEmpty()
            if (link.startsWith("http") && GokuHDSources.isServerLink(link)) {
                gokuStyleLinks.add(EpisodeLink(link, episodeNum))
            }
        }
        if (gokuStyleLinks.isNotEmpty()) {
            val ok = resolveGokuLinks(
                sources = gokuStyleLinks.distinctBy { it.source },
                callback = callback,
                sourceLabel = sourceLabel,
                refererBase = baseDomain
            )
            if (ok) emitted.incrementAndGet()
        }

        // B. Embedded iframes & player attributes
        val embedUrls = linkedSetOf<String>()
        doc.select("iframe[src], iframe[data-src], iframe[data-lazy-src]").forEach { el ->
            val src = el.attr("data-src").ifBlank { el.attr("data-lazy-src").ifBlank { el.attr("src") } }
            val resolved = resolveRelativeUrl(baseDomain, src)
            if (resolved.startsWith("http")) embedUrls.add(resolved)
        }
        doc.select("[data-embed], [data-video], [data-url], [data-player]").forEach { el ->
            val src = el.attr("data-embed")
                .ifBlank { el.attr("data-video") }
                .ifBlank { el.attr("data-url") }
                .ifBlank { el.attr("data-player") }
            val resolved = resolveRelativeUrl(baseDomain, src)
            if (resolved.startsWith("http")) embedUrls.add(resolved)
        }

        for ((idx, embedUrl) in embedUrls.withIndex()) {
            if (maxLinks != null && emitted.get() >= maxLinks) break
            val collected = mutableListOf<ExtractorLink>()
            try {
                when {
                    embedUrl.contains("ravok", true) && GokuHdSettings.isSourceEnabled("ravok") ->
                        RavokExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("flixcloud", true) && GokuHdSettings.isSourceEnabled("flixcloud") ->
                        FlixCloudExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("abyss", true) && GokuHdSettings.isSourceEnabled("abyss") ->
                        AbyssPlayerExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                    else ->
                        loadExtractor(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                }
            } catch (_: Exception) {}

            for (link in collected) {
                if (maxLinks != null && emitted.get() >= maxLinks) break
                val qLabel = GokuHdSettings.qualityLabelOf(link.quality)
                val formatted = GokuHdSettings.formatLinkName(
                    source = sourceLabel,
                    server = link.name.ifBlank { "Server ${idx + 1}" },
                    lang = null,
                    qualityLabel = qLabel
                )
                if (!GokuHdSettings.shouldKeepLink("${link.name} $formatted", link.quality)) continue
                val c = emitted.incrementAndGet()
                if (maxLinks != null && c > maxLinks) break

                callback.invoke(
                    newExtractorLink(
                        source = sourceLabel,
                        name = formatted,
                        url = link.url,
                        type = link.type
                    ) {
                        this.referer = link.referer.ifBlank { pageUrl }
                        this.quality = link.quality
                        this.headers = link.headers
                    }
                )
            }
        }

        // C. Direct M3U8 / MP4 stream URLs found in video tags or inline scripts
        val directStreams = linkedSetOf<String>()
        doc.select("video source[src], video[src]").forEach { el ->
            val resolved = resolveRelativeUrl(baseDomain, el.attr("src"))
            if (resolved.startsWith("http")) directStreams.add(resolved)
        }
        Regex("""https?://[^\s"'<>\\]+\.(?:m3u8|mp4)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
            .findAll(rawHtml)
            .forEach { directStreams.add(it.value.replace("\\/", "/")) }

        for ((idx, streamUrl) in directStreams.withIndex()) {
            if (maxLinks != null && emitted.get() >= maxLinks) break
            val isHls = streamUrl.contains(".m3u8", ignoreCase = true)
            val qualityVal = VegaNet.qualityOf(streamUrl)
            val qLabel = GokuHdSettings.qualityLabelOf(qualityVal)
            val formatted = GokuHdSettings.formatLinkName(
                source = sourceLabel,
                server = if (isHls) "Direct HLS ${idx + 1}" else "Direct MP4 ${idx + 1}",
                lang = null,
                qualityLabel = qLabel
            )
            if (!GokuHdSettings.shouldKeepLink(formatted, qualityVal)) continue
            val c = emitted.incrementAndGet()
            if (maxLinks != null && c > maxLinks) break

            callback.invoke(
                newExtractorLink(
                    source = sourceLabel,
                    name = formatted,
                    url = streamUrl,
                    type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = pageUrl
                    this.quality = qualityVal
                }
            )
        }

        return emitted.get() > 0
    }

    private suspend fun findMatchingGokuLinks(combined: CombinedEpisodeData): List<EpisodeLink> {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return emptyList()

        val searchResults = searchGokuHDOnly(query)
        if (searchResults.isEmpty()) return emptyList()

        val bestMatch = pickBestTitleMatch(searchResults, query, combined) ?: searchResults.first()
        val parsed = parseGokuHDPage(bestMatch.url) ?: return emptyList()
        return if (combined.isMovie || parsed.isMovie) {
            parsed.allMovieLinks
        } else {
            parsed.episodeMap[combined.episode] ?: parsed.episodeMap[1].orEmpty()
        }
    }

    private suspend fun findAndResolveToonPlay(
        combined: CombinedEpisodeData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        sourceLabel: String = "ToonPlay",
        apiBaseOverride: String = infoApiBase,
        originOverride: String = toonPlayMainUrl
    ): Boolean {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return false

        val searchResults = searchToonPlayOnly(query, apiBaseOverride, originOverride)
        if (searchResults.isEmpty()) return false

        val bestMatch = pickBestTitleMatch(searchResults, query, combined) ?: searchResults.first()

        val slugId = bestMatch.url.substringAfter("/watch/").substringBefore("?").trim('/')
        if (slugId.isBlank()) return false

        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
        var targetEpUrl: String? = null

        try {
            val res = app.get(
                "$apiBaseOverride/info?id=$slugId",
                headers = toonApiHeaders(originOverride),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            val root = JSONObject(res)
            val anime = root.optJSONObject("anime") ?: root.optJSONObject("data")
            val seasonsList = anime?.optJSONArray("seasonsList")

            if (seasonsList != null && seasonsList.length() > 0) {
                for (sIdx in 0 until seasonsList.length()) {
                    val sObj = seasonsList.optJSONObject(sIdx) ?: continue
                    val sNum = sObj.optString("season").toIntOrNull() ?: (sIdx + 1)
                    if (!combined.isMovie && sNum != combined.season) continue

                    val epsArr = sObj.optJSONArray("episodes") ?: continue
                    for (eIdx in 0 until epsArr.length()) {
                        val epObj = epsArr.optJSONObject(eIdx) ?: continue
                        val eNum = epObj.optInt("number", eIdx + 1)
                        if (combined.isMovie || eNum == combined.episode) {
                            val epId = epObj.optString("id").trim('/')
                            targetEpUrl = when {
                                epId.startsWith("http") -> epId
                                epId.isNotBlank() -> "https://animesalt.cx/$epId/"
                                else -> "https://animesalt.cx/episode/$cleanSlug-${combined.season}x${combined.episode}/"
                            }
                            break
                        }
                    }
                    if (targetEpUrl != null) break
                }
            }
        } catch (_: Exception) {}

        val finalUrl = targetEpUrl ?: if (combined.isMovie) {
            "https://animesalt.cx/movies/$cleanSlug/"
        } else {
            "https://animesalt.cx/episode/$cleanSlug-${combined.season}x${combined.episode}/"
        }

        val apiBases = if (apiBaseOverride == infoApiBase) extractApiBases else listOf(apiBaseOverride)
        return resolveToonPlayFromUrl(
            episodeUrl = finalUrl,
            slugId = slugId,
            subtitleCallback = subtitleCallback,
            callback = callback,
            sourceLabel = sourceLabel,
            extractBasesOverride = apiBases,
            originOverride = originOverride
        )
    }

    private suspend fun resolveGokuLinks(
        sources: List<EpisodeLink>,
        callback: (ExtractorLink) -> Unit,
        sourceLabel: String = "GokuHD",
        refererBase: String = mainUrl
    ): Boolean {
        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)

        sources.amap { sourceObj ->
            if (maxLinks != null && emitted.get() >= maxLinks) return@amap
            val servers = GokuHDSources.resolve(sourceObj.source, sourceObj.episode)
            for (server in servers) {
                if (maxLinks != null && emitted.get() >= maxLinks) break
                val qualityVal = VegaNet.qualityOf(server.name)
                val qualityLabel = GokuHdSettings.qualityLabelOf(qualityVal)
                val formattedName = GokuHdSettings.formatLinkName(
                    source = sourceLabel,
                    server = server.name,
                    lang = null,
                    qualityLabel = qualityLabel
                )

                if (!GokuHdSettings.shouldKeepLink("${server.name} $formattedName", qualityVal)) continue

                val count = emitted.incrementAndGet()
                if (maxLinks != null && count > maxLinks) break

                callback.invoke(
                    newExtractorLink(
                        source = sourceLabel,
                        name = formattedName,
                        url = server.url,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = qualityVal
                        this.headers = server.headers
                        this.referer = refererBase
                    }
                )
            }
        }
        return emitted.get() > 0
    }

    private suspend fun resolveToonPlayFromUrl(
        episodeUrl: String,
        slugId: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        sourceLabel: String = "ToonPlay",
        extractBasesOverride: List<String> = extractApiBases,
        originOverride: String = toonPlayMainUrl
    ): Boolean {
        val candidateEpisodeUrls = mutableListOf(episodeUrl)
        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
        if (episodeUrl.contains("/movies/") && cleanSlug.isNotBlank()) {
            candidateEpisodeUrls.add("https://animesalt.cx/episode/$cleanSlug-1x1/")
        }

        val serverPlayers = mutableListOf<Pair<String, String>>()

        for (epUrl in candidateEpisodeUrls.distinct()) {
            val encodedUrl = URLEncoder.encode(epUrl, "UTF-8")
            for (apiBase in extractBasesOverride) {
                try {
                    val res = app.get(
                        "$apiBase/extract?url=$encodedUrl",
                        headers = toonApiHeaders(originOverride),
                        timeout = GokuHdSettings.timeoutSeconds.toLong()
                    ).text
                    val root = JSONObject(res)
                    val dataObj = root.optJSONObject("data") ?: continue

                    val watchServers = dataObj.optJSONArray("watchServers")
                    if (watchServers != null) {
                        for (i in 0 until watchServers.length()) {
                            val srv = watchServers.optJSONObject(i) ?: continue
                            val sName = srv.optString("name", "Server ${i + 1}")
                            val sUrl = srv.optString("url").trim()
                            if (sUrl.isNotBlank()) {
                                serverPlayers.add(sName to sUrl)
                            }
                        }
                    }

                    val playerUrls = dataObj.optJSONArray("videoPlayerUrls")
                    if (playerUrls != null) {
                        for (i in 0 until playerUrls.length()) {
                            val pUrl = playerUrls.optString(i).trim()
                            if (pUrl.isNotBlank()) {
                                serverPlayers.add("Server ${i + 1}" to pUrl)
                            }
                        }
                    }

                    val singleUrl = dataObj.optString("videoPlayerUrl").trim()
                    if (singleUrl.isNotBlank()) {
                        serverPlayers.add("Primary" to singleUrl)
                    }
                } catch (_: Exception) {}
            }
            if (serverPlayers.isNotEmpty()) break
        }

        val distinctPlayers = serverPlayers.distinctBy { it.second }
        if (distinctPlayers.isEmpty()) return false

        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)

        for ((serverName, playerUrl) in distinctPlayers) {
            if (maxLinks != null && emitted.get() >= maxLinks) break

            if (playerUrl.contains("data=")) {
                try {
                    var decodedUrl = URLDecoder.decode(playerUrl, "UTF-8")
                    if (decodedUrl.contains("%3D") || decodedUrl.contains("%2F")) {
                        decodedUrl = URLDecoder.decode(decodedUrl, "UTF-8")
                    }
                    val rawBase64 = decodedUrl.substringAfter("data=").substringBefore("&").replace(" ", "+")
                    val jsonStr = String(Base64.decode(rawBase64, Base64.DEFAULT))
                    val jsonArray = JSONArray(jsonStr)

                    for (i in 0 until jsonArray.length()) {
                        if (maxLinks != null && emitted.get() >= maxLinks) break
                        val obj = jsonArray.optJSONObject(i) ?: continue
                        val langName = obj.optString("language", "Multi")
                        val innerLink = obj.optString("link").replace("\\/", "/").trim()
                        if (innerLink.isNotBlank()) {
                            val collected = mutableListOf<ExtractorLink>()
                            if (innerLink.contains("flixcloud", true)) {
                                if (GokuHdSettings.isSourceEnabled("flixcloud")) {
                                    FlixCloudExtractor().getUrl(innerLink, "https://animesalt.streamindia.co.in/", subtitleCallback) { link ->
                                        collected.add(link)
                                    }
                                }
                            } else {
                                if (GokuHdSettings.isSourceEnabled("abyss")) {
                                    AbyssPlayerExtractor().getUrl(innerLink, "https://animesalt.streamindia.co.in/", subtitleCallback) { link ->
                                        collected.add(link)
                                    }
                                }
                            }
                            for (link in collected) {
                                if (maxLinks != null && emitted.get() >= maxLinks) break
                                val qLabel = GokuHdSettings.qualityLabelOf(link.quality)
                                val formattedName = GokuHdSettings.formatLinkName(
                                    source = sourceLabel,
                                    server = serverName,
                                    lang = langName,
                                    qualityLabel = qLabel
                                )
                                if (!GokuHdSettings.shouldKeepLink("$langName $serverName $formattedName", link.quality)) continue

                                val count = emitted.incrementAndGet()
                                if (maxLinks != null && count > maxLinks) break

                                callback.invoke(
                                    newExtractorLink(
                                        source = sourceLabel,
                                        name = formattedName,
                                        url = link.url,
                                        type = link.type
                                    ) {
                                        this.referer = link.referer
                                        this.quality = link.quality
                                        this.headers = link.headers
                                    }
                                )
                            }
                        }
                    }
                } catch (_: Exception) {}
            } else {
                val collected = mutableListOf<ExtractorLink>()
                when {
                    playerUrl.contains("ravok", true) -> {
                        if (GokuHdSettings.isSourceEnabled("ravok")) {
                            RavokExtractor().getUrl(playerUrl, "$originOverride/", subtitleCallback) { link ->
                                collected.add(link)
                            }
                        }
                    }
                    playerUrl.contains("flixcloud", true) -> {
                        if (GokuHdSettings.isSourceEnabled("flixcloud")) {
                            FlixCloudExtractor().getUrl(playerUrl, "$originOverride/", subtitleCallback) { link ->
                                collected.add(link)
                            }
                        }
                    }
                    playerUrl.contains("abyss", true) -> {
                        if (GokuHdSettings.isSourceEnabled("abyss")) {
                            AbyssPlayerExtractor().getUrl(playerUrl, "$originOverride/", subtitleCallback) { link ->
                                collected.add(link)
                            }
                        }
                    }
                    else -> {
                        loadExtractor(playerUrl, "$originOverride/", subtitleCallback) { link ->
                            collected.add(link)
                        }
                    }
                }

                for (link in collected) {
                    if (maxLinks != null && emitted.get() >= maxLinks) break
                    val qLabel = GokuHdSettings.qualityLabelOf(link.quality)
                    val formattedName = GokuHdSettings.formatLinkName(
                        source = sourceLabel,
                        server = "${link.name} ($serverName)",
                        lang = null,
                        qualityLabel = qLabel
                    )
                    if (!GokuHdSettings.shouldKeepLink("${link.name} $serverName $formattedName", link.quality)) continue

                    val count = emitted.incrementAndGet()
                    if (maxLinks != null && count > maxLinks) break

                    callback.invoke(
                        newExtractorLink(
                            source = sourceLabel,
                            name = formattedName,
                            url = link.url,
                            type = link.type
                        ) {
                            this.referer = link.referer
                            this.quality = link.quality
                            this.headers = link.headers
                        }
                    )
                }
            }
        }

        return emitted.get() > 0
    }

    data class EpisodeLink(
        val source: String,
        val episode: Int? = null
    )

    data class CombinedEpisodeData(
        val title: String = "",
        val season: Int = 1,
        val episode: Int = 1,
        val isMovie: Boolean = false,
        val gokuLinks: List<EpisodeLink> = emptyList(),
        val toonEpisodeUrl: String? = null,
        val toonSlugId: String = ""
    )
}
