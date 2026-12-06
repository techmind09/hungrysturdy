package com.hungrysturdy

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class HindiDramaProvider : MainAPI() {
    override var mainUrl = "https://hindidrama.net"
    override var name = "HindiDrama"
    var iconUrl: String? =
        "https://raw.githubusercontent.com/techmind09/hungrysturdy/refs/heads/main/246481509.png"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Movie
    )

    private val dramaVerseUrl = "https://mydverse.com"
    private val katDramaUrl = "https://katdrama.org"

    private val cfKiller by lazy { CloudflareKiller() }

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9,hi;q=0.8"
    )

    private val katCookieHeader =
        "_ga=GA1.1.878454062.1794569904; pp_main_566600af372321e7774c451466cdc753=1; vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724; pp_sub_566600af372321e7774c451466cdc753=2; _ga_99XT71GGK6=GS2.1.s1794569904\$o1\$g1\$t1794569925\$j39\$l0\$h0; xla=s4t"

    private val katHeaders by lazy {
        mapOf(
            "Cookie" to katCookieHeader,
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            "Referer" to "$katDramaUrl/"
        )
    }

    private val xcloudReferer = "https://xcloud.tattoo/"
    private val xcloudStreamReferer = "https://stream.xcloud1.lol/"

    // Connected Extractors from Extractor.kt
    private val hubCloudClient by lazy { HubCloudExtractor() }
    private val gdFlixClient by lazy { GDFlixExtractor() }
    private val mCloudClient by lazy { MCloudExtractor() }
    private val vegaDriveClient by lazy { VegaDriveExtractor() }
    private val dotflixClient by lazy { DotflixExtractor() }
    private val gDriveClient by lazy { GDriveExtractor() }
    private val pixeldrainClient by lazy { PixeldrainExtractor() }
    private val streamTapeClient by lazy { StreamTapeExtractor() }
    private val voeClient by lazy { VoeExtractor() }
    private val flixCloudClient by lazy { FlixCloud() }
    private val ravokBuzzClient by lazy { RavokBuzz() }

    // Categories sirf HindiDrama ki
    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest Added",
        "$mainUrl/trending" to "Trending",
        "$mainUrl/Korean" to "Korean Drama",
        "$mainUrl/Chinese" to "Chinese Drama",
        "$mainUrl/Japanese" to "Japanese Drama",
        "$mainUrl/Indian" to "Indian Drama"
    )

    // ---------------------------------------------------------
    // TITLE CLEANING & MATCHING
    // ---------------------------------------------------------

    private fun cleanTitle(raw: String): String {
        return raw
            .replace(Regex("""\[.*?\]"""), " ")
            .replace(Regex("""\(.*?(?:Dubbed|Subbed|Hindi|English|Season|Ep|Episode|\d{4}).*?\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\|.*$"""), " ")
            .replace(Regex("""–\s*(?:All Episodes|Episode\s*\d+).*$""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""-\s*(?:Episode\s*\d+|Hindi Dubbed|All Episodes).*$""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b(?:Hindi Dubbed|Dual Audio|Multi Audio|Complete|K-Drama|C-Drama|J-Drama|Drama|Season\s*\d+|S\d{1,2})\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun normalizeForMatch(text: String): String {
        return cleanTitle(text)
            .lowercase()
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun scoreTitleMatch(candidateTitle: String, targetTitle: String): Int {
        val normTarget = normalizeForMatch(targetTitle)
        val normCandidate = normalizeForMatch(candidateTitle)
        if (normTarget.isEmpty() || normCandidate.isEmpty()) return 0

        var score = 0
        if (normCandidate == normTarget) score += 120
        if (normCandidate.startsWith(normTarget) || normTarget.startsWith(normCandidate)) score += 60
        if (normCandidate.contains(normTarget) || normTarget.contains(normCandidate)) score += 45

        val targetTokens = normTarget.split(" ").filter { it.length >= 2 }
        val candidateTokens = normCandidate.split(" ").filter { it.length >= 2 }.toSet()
        if (targetTokens.isNotEmpty()) {
            val matched = targetTokens.count { it in candidateTokens }
            val ratio = (matched * 100) / targetTokens.size
            if (ratio >= 80) score += 50
            else if (ratio >= 60) score += 30
            else if (ratio >= 50) score += 15
            else score -= 30
        }
        return score
    }

    private fun buildSearchQueries(title: String): List<String> {
        val cleaned = cleanTitle(title).ifBlank { title.trim() }
        val queries = linkedSetOf<String>()
        if (cleaned.isNotBlank()) queries.add(cleaned)
        if (cleaned.contains(":")) {
            val beforeColon = cleaned.substringBefore(":").trim()
            if (beforeColon.length >= 3) queries.add(beforeColon)
        }
        val words = cleaned.split(" ").filter { it.isNotBlank() }
        if (words.size > 4) {
            queries.add(words.take(3).joinToString(" "))
        }
        return queries.toList()
    }

    // ---------------------------------------------------------
    // MAIN PAGE & SEARCH
    // ---------------------------------------------------------

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page > 1) {
            if (request.data.contains("?")) "${request.data}&page=$page" else "${request.data}?page=$page"
        } else {
            request.data
        }
        val document = app.get(url, headers = defaultHeaders).document
        val home = mutableListOf<HomePageList>()

        if (page == 1 && request.data == "$mainUrl/") {
            val top10 = document.select("section.t10 .t10-item").mapNotNull { it.toTop10SearchResponse() }
            if (top10.isNotEmpty()) {
                home.add(HomePageList("Top 10 This Week", top10, isHorizontalImages = true))
            }
        }

        val gridItems = document.select(".grid .card").mapNotNull { it.toSearchResponse() }
        if (gridItems.isNotEmpty()) {
            home.add(HomePageList(request.name, gridItems, isHorizontalImages = false))
        }

        val hasNext = document.selectFirst(".pager a:contains(Next), .pager a:contains(»)") != null
        return newHomePageResponse(home, hasNext)
    }

    private fun Element.extractHref(): String? {
        val anchor = if (this.tagName() == "a") this else this.selectFirst("a")
        val rawHref = anchor?.attr("href")?.trim()
        return if (rawHref.isNullOrEmpty()) null else fixUrl(rawHref)
    }

    private fun Element.extractPoster(): String? {
        val img = this.selectFirst("img") ?: return null
        val src = img.attr("data-src").ifEmpty { img.attr("src") }
        return fixUrlNull(src)
    }

    private fun Element.toTop10SearchResponse(): SearchResponse? {
        val rawTitle = this.selectFirst("h3")?.text()?.trim() ?: return null
        val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
        val href = this.extractHref() ?: return null
        val posterUrl = this.extractPoster()
        val ratingText = this.selectFirst(".t10-rate")?.text()?.replace("★", "")?.trim()

        return newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
            this.posterUrl = posterUrl
            this.score = Score.from10(ratingText)
        }
    }

    private fun Element.toSearchResponse(): SearchResponse? {
        val rawTitle = this.selectFirst("h3")?.text()?.trim() ?: return null
        val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
        val href = this.extractHref() ?: return null
        val posterUrl = this.extractPoster()
        val pillType = this.selectFirst(".pill")?.text()?.trim()
        val isMovie = pillType.equals("Movie", ignoreCase = true)
        val ratingText = this.selectFirst(".rate")?.text()?.replace("★", "")?.trim()

        return if (isMovie) {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.score = Score.from10(ratingText)
            }
        } else {
            newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                this.posterUrl = posterUrl
                this.score = Score.from10(ratingText)
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> = coroutineScope {
        val cleanQ = cleanTitle(query).ifEmpty { query.trim() }
        val collected = linkedMapOf<String, SearchResponse>()

        val hdDeferred = async {
            runCatching {
                val encoded = URLEncoder.encode(cleanQ, "UTF-8")
                val doc = app.get("$mainUrl/search.php?q=$encoded", headers = defaultHeaders).document
                doc.select(".grid .card, .ac a.it").mapNotNull { el ->
                    val anchor = if (el.tagName() == "a") el else el.selectFirst("a") ?: return@mapNotNull null
                    val rawTitle = anchor.selectFirst("h3, .t")?.text()?.trim()
                        ?: anchor.attr("title").trim().ifEmpty { return@mapNotNull null }
                    val rawHref = anchor.attr("href").trim()
                    if (rawHref.isEmpty()) return@mapNotNull null
                    val href = fixUrl(rawHref)
                    val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
                    newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                        this.posterUrl = anchor.extractPoster()
                    }
                }
            }.getOrDefault(emptyList())
        }

        val dvDeferred = async {
            runCatching {
                val encoded = URLEncoder.encode(cleanQ, "UTF-8")
                val doc = app.get("$dramaVerseUrl/?s=$encoded", headers = defaultHeaders).document
                doc.select("li.post-item, article.item-list, div.post-element").mapNotNull { el ->
                    val titleEl = el.selectFirst("h2.post-title a, h3.post-title a")
                    val thumbEl = el.selectFirst("a.post-thumb")
                    val href = titleEl?.absUrl("href") ?: thumbEl?.absUrl("href") ?: return@mapNotNull null
                    val rawTitle = titleEl?.text()?.trim()
                        ?: thumbEl?.attr("aria-label")?.substringBefore("|")?.trim()
                        ?: return@mapNotNull null
                    val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
                    val posterUrl = el.selectFirst("img")?.let {
                        it.absUrl("data-src").ifEmpty { it.absUrl("src") }
                    }
                    newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                        this.posterUrl = posterUrl
                    }
                }
            }.getOrDefault(emptyList())
        }

        val katDeferred = async {
            runCatching {
                val encoded = URLEncoder.encode(cleanQ, "UTF-8")
                val doc = app.get("$katDramaUrl/?s=$encoded", headers = katHeaders, interceptor = cfKiller).document
                doc.select("article.latest-card, article.post").mapNotNull { el ->
                    val titleEl = el.selectFirst("h3.latest-title a, h2.entry-title a, h2.post-title a, a") ?: return@mapNotNull null
                    val href = resolveRelativeUrl(katDramaUrl, titleEl.attr("href"))
                    val rawTitle = titleEl.text().trim()
                    if (href.isBlank() || rawTitle.isBlank()) return@mapNotNull null
                    val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
                    val posterUrl = el.selectFirst("div.latest-poster img, img")?.let {
                        resolveRelativeUrl(katDramaUrl, it.attr("src").ifEmpty { it.attr("data-src") })
                    }
                    newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                        this.posterUrl = posterUrl
                    }
                }
            }.getOrDefault(emptyList())
        }

        val allResults = hdDeferred.await() + dvDeferred.await() + katDeferred.await()
        for (item in allResults) {
            collected.putIfAbsent(item.url, item)
        }

        collected.values.sortedByDescending { item ->
            scoreTitleMatch(item.name, cleanQ)
        }
    }

    // ---------------------------------------------------------
    // LOAD (PACKS TITLE + EPISODE NUMBER FOR ALL 3 SOURCES)
    // ---------------------------------------------------------

    private fun packEpisodeData(
        title: String,
        episode: Int,
        sourceUrl: String,
        isMovie: Boolean = false
    ): String {
        return JSONObject().apply {
            put("title", title)
            put("episode", episode)
            put("url", sourceUrl)
            put("isMovie", isMovie)
        }.toString()
    }

    override suspend fun load(url: String): LoadResponse? {
        val isKatPage = url.contains("katdrama", ignoreCase = true)
        val isDvPage = url.contains("mydverse", ignoreCase = true) || isEpisodePageUrl(url)

        val document = if (isKatPage) {
            app.get(url, headers = katHeaders, interceptor = cfKiller).document
        } else {
            app.get(url, headers = defaultHeaders).document
        }

        val rawTitle = document.selectFirst("h1.entry-title, h1.post-title, h1.pTtl, h1")?.text()
            ?.substringBefore("– Episode")
            ?.substringBefore("- Episode")
            ?.trim()
            ?: document.selectFirst(".dcard h3")?.text()?.trim()
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")
                ?.removePrefix("Watch ")
                ?.substringBefore(" Episode ")
                ?.substringBefore(" Hindi Dubbed")
                ?.substringBefore("|")
                ?.trim()
            ?: return null

        val title = cleanTitle(rawTitle).ifEmpty { rawTitle }

        val poster = fixUrlNull(
            document.selectFirst("img[src*='themoviedb.org'], .dcard img, .poster img, a.post-thumb img, .post-thumb img, img.poster-img")?.let {
                it.attr("data-src").ifEmpty { it.attr("src") }
            } ?: document.selectFirst("meta[property=og:image]")?.attr("content")
        )

        val description = document.selectFirst(".about p, .entry-content p, .post-body p")?.text()?.trim()
            ?: document.selectFirst("meta[name=description]")?.attr("content")?.trim()

        val genreTags = document.select(".meta .chip:not(.star), .genres a, div.tags a, a[rel=tag]")
            .map { it.text().trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.contains("views", ignoreCase = true) &&
                    !it.matches(Regex("""^\d{4}$""")) &&
                    !it.matches(Regex("""^\d+h.*"""))
            }
            .distinct()

        // 1) If opened from DramaVerse directly
        if (isDvPage) {
            val dvMap = extractDramaVerseEpisodeMap(document, url)
            val eps = dvMap.toSortedMap().map { (epNum, links) ->
                val packed = packEpisodeData(title, epNum, links.distinct().joinToString("|||"), false)
                newEpisode(packed) {
                    this.name = "Episode $epNum"
                    this.episode = epNum
                    this.posterUrl = poster
                }
            }
            return if (eps.isNotEmpty()) {
                newTvSeriesLoadResponse(title, url, TvType.AsianDrama, eps) {
                    this.posterUrl = poster
                    this.plot = description
                    this.tags = genreTags
                }
            } else {
                newMovieLoadResponse(title, url, TvType.Movie, packEpisodeData(title, 1, url, true)) {
                    this.posterUrl = poster
                    this.plot = description
                    this.tags = genreTags
                }
            }
        }

        // 2) If opened from KatDrama directly
        if (isKatPage) {
            val katMap = extractKatDramaEpisodeMap(document, url)
            val eps = katMap.toSortedMap().map { (epNum, links) ->
                val uniqueLinks = links.distinct()
                val quals = uniqueLinks.map { it.substringBefore("|") }.distinct().joinToString(" • ")
                val packed = packEpisodeData(title, epNum, uniqueLinks.joinToString(";;;"), false)
                newEpisode(packed) {
                    this.name = if (quals.isNotBlank()) "Episode $epNum [$quals]" else "Episode $epNum"
                    this.episode = epNum
                    this.posterUrl = poster
                }
            }
            return if (eps.isNotEmpty()) {
                newTvSeriesLoadResponse(title, url, TvType.AsianDrama, eps) {
                    this.posterUrl = poster
                    this.plot = description
                    this.tags = genreTags
                }
            } else {
                newMovieLoadResponse(title, url, TvType.Movie, packEpisodeData(title, 1, url, true)) {
                    this.posterUrl = poster
                    this.plot = description
                    this.tags = genreTags
                }
            }
        }

        // 3) HindiDrama page (default) -> Pack title + epNum so loadLinks fetches HindiDrama + DramaVerse + KatDrama!
        val hindiDramaEpisodes = document.select(".eplist ul li a, a[href*='/hindi-dubbed/watch-']").mapIndexedNotNull { idx, el ->
            val anchor = if (el.tagName() == "a") el else el.selectFirst("a") ?: return@mapIndexedNotNull null
            val rawHref = anchor.attr("href").trim()
            if (rawHref.isEmpty() || rawHref.contains("/hindi-dubbed-online/")) return@mapIndexedNotNull null
            val epHref = fixUrl(rawHref)

            val epTitle = anchor.text().trim().ifEmpty { "Episode ${idx + 1}" }
            val epNum = Regex("""(?:Episode|Ep|E|e)\s*0*(\d+)""")
                .find(epTitle)
                ?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""-e0*(\d+)""", RegexOption.IGNORE_CASE).find(epHref)?.groupValues?.get(1)?.toIntOrNull()
                ?: (idx + 1)

            val packed = packEpisodeData(title, epNum, epHref, false)
            newEpisode(packed) {
                this.name = epTitle
                this.episode = epNum
                this.posterUrl = poster
            }
        }.distinctBy { it.episode to it.name }

        return if (hindiDramaEpisodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, TvType.AsianDrama, hindiDramaEpisodes) {
                this.posterUrl = poster
                this.plot = description
                this.tags = genreTags
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, packEpisodeData(title, 1, url, true)) {
                this.posterUrl = poster
                this.plot = description
                this.tags = genreTags
            }
        }
    }

    // ---------------------------------------------------------
    // LOAD LINKS: FETCHES HINDIDRAMA + DRAMAVERSE + KATDRAMA TOGETHER
    // ---------------------------------------------------------

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = coroutineScope {
        val foundLinks = AtomicBoolean(false)
        val emittedKeys = ConcurrentHashMap.newKeySet<String>()

        val dedupCallback: (ExtractorLink) -> Unit = { extLink ->
            val key = "${extLink.url}|${extLink.name}"
            if (emittedKeys.add(key)) {
                foundLinks.set(true)
                callback.invoke(extLink)
            }
        }

        val trimmed = data.trim()
        var dramaTitle = ""
        var episodeNum = 1
        var primaryData = trimmed

        if (trimmed.startsWith("{")) {
            runCatching {
                val json = JSONObject(trimmed)
                dramaTitle = json.optString("title", "").trim()
                episodeNum = json.optInt("episode", 1).coerceAtLeast(1)
                primaryData = json.optString("url", "").trim()
            }
        }

        val jobs = mutableListOf(
            // Source 1: Primary source (HindiDrama page or direct multi-link payload)
            async {
                runCatching {
                    loadPrimarySourceLinks(primaryData, subtitleCallback, dedupCallback)
                }
            }
        )

        // Source 2: Auto-match & fetch DramaVerse servers by title + episodeNum
        if (dramaTitle.isNotBlank() && !primaryData.contains("|||")) {
            jobs.add(
                async {
                    runCatching {
                        fetchDramaVerseByTitle(dramaTitle, episodeNum, subtitleCallback, dedupCallback)
                    }
                }
            )
        }

        // Source 3: Auto-match & fetch KatDrama servers by title + episodeNum
        if (dramaTitle.isNotBlank() && !primaryData.contains(";;;")) {
            jobs.add(
                async {
                    runCatching {
                        fetchKatDramaByTitle(dramaTitle, episodeNum, subtitleCallback, dedupCallback)
                    }
                }
            )
        }

        jobs.awaitAll()
        foundLinks.get()
    }

    // ---------------------------------------------------------
    // SOURCE 1: HINDIDRAMA / DIRECT PAYLOAD LOADER
    // ---------------------------------------------------------

    private suspend fun loadPrimarySourceLinks(
        primaryData: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (primaryData.isBlank()) return
        val userAgent = defaultHeaders["User-Agent"].orEmpty()

        // Multi-link payload from DramaVerse ("|||") or KatDrama (";;;")
        if (primaryData.contains("|||") || primaryData.contains(";;;") || isSupportedHostUrl(primaryData) || isEpisodePageUrl(primaryData)) {
            val items = primaryData.split("|||", ";;;").map { it.trim() }.filter { it.isNotEmpty() }
            items.amap { item: String ->
                val parts = item.split("|", limit = 2)
                val qualityStr = if (parts.size == 2) parts[0] else ""
                val rawUrl = if (parts.size == 2) parts[1] else parts[0]
                if (rawUrl.isBlank() || isIgnoredOrAdUrl(rawUrl)) return@amap

                val resolved = if (isXCloudHlsUrl(rawUrl) || isTeraBoxHost(rawUrl)) {
                    rawUrl
                } else {
                    resolveIntermediateUrl(rawUrl)
                }

                if (isEpisodePageUrl(resolved)) {
                    val scraped = scrapeEpisodeLinksFromIntermediate(resolved, "$dramaVerseUrl/")
                    scraped.amap { pair: Pair<Int, String> ->
                        routeServerUrl(pair.second, resolved, qualityStr, subtitleCallback, callback)
                    }
                } else {
                    routeServerUrl(resolved, "$mainUrl/", qualityStr, subtitleCallback, callback)
                }
            }
            return
        }

        // Native HindiDrama episode page
        if (!primaryData.startsWith("http", ignoreCase = true)) return

        val document = app.get(primaryData, headers = mapOf("User-Agent" to userAgent)).document
        val pageHtml = document.html()

        val internalEmbedSrc = document.selectFirst("#player iframe, iframe[src*='/embed/']")?.attr("src")?.trim()
            ?: Regex("""["']((?:https?:\\?/\\?/[^"'\s<>]+)?\\?/embed\\?/[^"'\s<>]+)["']""")
                .find(pageHtml)
                ?.groupValues?.get(1)
                ?.replace("\\/", "/")

        val playerPageUrl = if (!internalEmbedSrc.isNullOrEmpty()) fixUrl(internalEmbedSrc) else primaryData
        val playerHtml = if (!internalEmbedSrc.isNullOrEmpty()) {
            app.get(
                playerPageUrl,
                referer = primaryData,
                headers = mapOf(
                    "User-Agent" to userAgent,
                    "Referer" to primaryData
                )
            ).text
        } else {
            pageHtml
        }

        val playerDoc = Jsoup.parse(playerHtml, playerPageUrl)
        val serverList = linkedMapOf<String, String>()

        playerDoc.select(".srv, [data-src], [data-url], [data-embed], [data-link], [data-video]").forEach { el ->
            val sName = el.text().trim().ifEmpty { "Server" }
            val rawUrl = listOf("data-src", "data-url", "data-embed", "data-link", "data-video")
                .firstNotNullOfOrNull { attr -> el.attr(attr).trim().takeIf { it.isNotEmpty() } }
                ?: Regex("""['"]((?:https?:)?//[^'"]+|/[^'"]+)['"]""").find(el.attr("onclick"))?.groupValues?.get(1)

            if (!rawUrl.isNullOrEmpty() && (rawUrl.startsWith("http") || rawUrl.startsWith("//") || rawUrl.startsWith("/"))) {
                val fullUrl = fixUrl(rawUrl)
                if (!fullUrl.contains("hindidrama.net/hindi-dubbed")) {
                    serverList[fullUrl] = sName
                }
            }
        }

        playerDoc.select("iframe").forEach { el ->
            val src = el.attr("data-src").ifEmpty { el.attr("src") }.trim()
            if (src.isNotEmpty() && !src.startsWith("about:")) {
                serverList.putIfAbsent(fixUrl(src), "Embed")
            }
        }

        val urlRegex = Regex("""https?:\\?/\\?/[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}(?:\\?/[^"'\s<>\\]+)""")
        urlRegex.findAll(playerHtml).forEach { match ->
            val cleanUrl = match.value.replace("\\/", "/")
            if (!cleanUrl.contains("hindidrama.net") &&
                !cleanUrl.contains("googletagmanager") &&
                !cleanUrl.contains("cloudflare") &&
                !cleanUrl.contains("bancadeltempoidea") &&
                !cleanUrl.contains("themoviedb") &&
                !cleanUrl.contains("googleapis") &&
                !cleanUrl.contains("gstatic") &&
                !cleanUrl.contains("jsdelivr") &&
                !cleanUrl.contains("w3.org")
            ) {
                val hostLabel = try {
                    URI(cleanUrl).host?.removePrefix("www.")?.substringBefore(".")?.replaceFirstChar { it.uppercase() } ?: "Server"
                } catch (_: Exception) {
                    "Server"
                }
                serverList.putIfAbsent(cleanUrl, hostLabel)
            }
        }

        serverList.entries.toList().amap { entry: Map.Entry<String, String> ->
            val embedUrl = normalizeStreamTapeUrl(entry.key)
            val serverLabel = if (embedUrl.contains("streamtape.com", ignoreCase = true)) {
                "StreamTape"
            } else {
                entry.value
            }

            if (routeServerUrl(embedUrl, playerPageUrl, serverLabel, subtitleCallback, callback)) {
                return@amap
            }

            try {
                val embedOrigin = getOrigin(embedUrl)
                val embedHtml = app.get(
                    embedUrl,
                    referer = playerPageUrl,
                    headers = mapOf("User-Agent" to userAgent, "Referer" to playerPageUrl)
                ).text
                val unpacked = JsUnpacker(embedHtml).unpack() ?: embedHtml

                val decodedChunks = StringBuilder("$embedHtml\n$unpacked")
                Regex("""["']([A-Za-z0-9+/=]{60,})["']""").findAll(embedHtml).forEach { b64Match ->
                    try {
                        val decoded = String(Base64.decode(b64Match.groupValues[1], Base64.DEFAULT))
                        if (decoded.contains("http")) decodedChunks.append("\n").append(decoded)
                    } catch (_: Exception) {
                    }
                }

                val streamUrl = Regex(
                    """["'](https?://[^"'\s<>]+?\.(?:m3u8|mp4)(?:\?[^"'\s<>]*)?)["']""",
                    RegexOption.IGNORE_CASE
                ).findAll(decodedChunks.toString())
                    .map { it.groupValues[1].replace("\\/", "/") }
                    .firstOrNull { !it.contains("preview") && !it.contains("thumb") }

                if (!streamUrl.isNullOrEmpty()) {
                    callback.invoke(
                        newExtractorLink(
                            source = "HindiDrama - $serverLabel",
                            name = "HindiDrama - $serverLabel",
                            url = streamUrl
                        ) {
                            this.referer = embedUrl
                            this.quality = Qualities.Unknown.value
                            this.headers = mapOf(
                                "User-Agent" to userAgent,
                                "Referer" to embedUrl,
                                "Origin" to embedOrigin
                            )
                        }
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    // ---------------------------------------------------------
    // SOURCE 2: DRAMAVERSE AUTO-SEARCH & SERVER EXTRACTOR
    // ---------------------------------------------------------

    private suspend fun fetchDramaVerseByTitle(
        title: String,
        episodeNum: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val candidates = mutableListOf<Pair<String, String>>()
        for (q in buildSearchQueries(title)) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val doc = runCatching {
                app.get("$dramaVerseUrl/?s=$encoded", headers = defaultHeaders).document
            }.getOrNull() ?: continue

            doc.select("li.post-item, article.item-list, div.post-element").forEach { el ->
                val titleEl = el.selectFirst("h2.post-title a, h3.post-title a")
                val thumbEl = el.selectFirst("a.post-thumb")
                val href = titleEl?.absUrl("href") ?: thumbEl?.absUrl("href") ?: return@forEach
                val candTitle = titleEl?.text()?.trim()
                    ?: thumbEl?.attr("aria-label")?.substringBefore("|")?.trim()
                    ?: return@forEach
                candidates.add(candTitle to href)
            }

            if (candidates.isEmpty()) {
                doc.select("a.post-thumb").forEach { thumb ->
                    val href = thumb.absUrl("href")
                    val candTitle = thumb.attr("aria-label").substringBefore("|").trim()
                        .ifEmpty { thumb.selectFirst("img")?.attr("alt")?.trim().orEmpty() }
                    if (href.isNotBlank() && candTitle.isNotBlank()) {
                        candidates.add(candTitle to href)
                    }
                }
            }

            if (candidates.isNotEmpty()) break
        }

        val bestMatch = candidates
            .distinctBy { it.second }
            .map { (candTitle, href) -> Triple(candTitle, href, scoreTitleMatch(candTitle, title)) }
            .filter { it.third >= 40 }
            .maxByOrNull { it.third }
            ?: return

        val postUrl = bestMatch.second
        val postDoc = runCatching {
            app.get(postUrl, headers = defaultHeaders, referer = "$dramaVerseUrl/").document
        }.getOrNull() ?: return

        val epMap = extractDramaVerseEpisodeMap(postDoc, postUrl)
        val epLinks = epMap[episodeNum]
            ?: if (episodeNum == 1 && epMap.size == 1) epMap.values.firstOrNull() else null

        if (epLinks.isNullOrEmpty()) return

        epLinks.distinct().amap { rawLink: String ->
            if (isIgnoredOrAdUrl(rawLink)) return@amap
            val resolved = if (isXCloudHlsUrl(rawLink) || isTeraBoxHost(rawLink)) {
                rawLink
            } else {
                resolveIntermediateUrl(rawLink)
            }
            if (isEpisodePageUrl(resolved)) {
                val scraped = scrapeEpisodeLinksFromIntermediate(resolved, postUrl)
                scraped.filter { it.first == episodeNum }.amap { pair: Pair<Int, String> ->
                    routeServerUrl(pair.second, resolved, "DramaVerse", subtitleCallback, callback)
                }
            } else {
                routeServerUrl(resolved, postUrl, "DramaVerse", subtitleCallback, callback)
            }
        }
    }

    private suspend fun extractDramaVerseEpisodeMap(
        document: Document,
        url: String
    ): Map<Int, MutableList<String>> {
        val episodeMap = linkedMapOf<Int, MutableList<String>>()

        if (document.select("div.EpItem").isNotEmpty()) {
            for ((epNum, epHref) in parseEpisodesFromDocument(document, url)) {
                episodeMap.getOrPut(epNum) { mutableListOf() }.add(epHref)
            }
            if (episodeMap.isNotEmpty()) return episodeMap
        }

        val candidateUrls = linkedSetOf<Pair<String, String>>()

        document.select(
            ".btn-container a.btn-slide[href], a.btn-slide[href], .entry-content a[href], .post-body a[href], article a[href], a.button[href]"
        ).forEach { el ->
            val href = el.absUrl("href").ifEmpty { resolveRelativeUrl(url, el.attr("href")) }
            val label = el.text().trim().ifEmpty { el.selectFirst(".btn-title")?.text()?.trim().orEmpty() }
            if (href.isNotEmpty() && href != url && !isIgnoredOrAdUrl(href)) {
                val isInternalPost = href.startsWith(dramaVerseUrl) &&
                    !href.contains("?") &&
                    !href.contains("go") &&
                    !href.contains("link") &&
                    !href.contains("watch") &&
                    !href.contains("download")
                if (!isInternalPost) {
                    candidateUrls.add(href to label)
                }
            }
        }

        val rawLinkRegex = Regex(
            """https?://[a-zA-Z0-9.-]*(?:blogspot\.com|sohojgyan\.[a-z]+|xcloud\.[a-z]+|xcloud\d*\.[a-z]+|1024tera\.[a-z]+|terabox\.[a-z]+|pixeldrain\.[a-z]+|drive\.google\.com)/[^\s"'<>\\]+""",
            RegexOption.IGNORE_CASE
        )
        rawLinkRegex.findAll(document.html()).forEach { match ->
            val cleanHref = match.value.replace("\\/", "/").replace("&amp;", "&").trim()
            if (
                !isIgnoredOrAdUrl(cleanHref) &&
                !cleanHref.contains("/feeds/") &&
                !cleanHref.contains("/favicon") &&
                !cleanHref.contains("blogger.com")
            ) {
                candidateUrls.add(cleanHref to "Episode")
            }
        }

        for ((candUrl, candLabel) in candidateUrls) {
            val resolved = resolveIntermediateUrl(candUrl)
            if (
                isEpisodePageUrl(resolved) ||
                isEpisodePageUrl(candUrl) ||
                isSafelinkUrl(candUrl) ||
                isSafelinkUrl(resolved)
            ) {
                val scraped = scrapeEpisodeLinksFromIntermediate(resolved, url)
                for ((epNum, epHref) in scraped) {
                    episodeMap.getOrPut(epNum) { mutableListOf() }.add(epHref)
                }
            } else if (isSupportedHostUrl(resolved)) {
                val epNum = parseEpNumber(candLabel, (episodeMap.keys.maxOrNull() ?: 0) + 1)
                episodeMap.getOrPut(epNum) { mutableListOf() }.add(resolved)
            }
        }

        return episodeMap
    }

    // ---------------------------------------------------------
    // SOURCE 3: KATDRAMA AUTO-SEARCH & SERVER EXTRACTOR
    // ---------------------------------------------------------

    private suspend fun fetchKatDramaByTitle(
        title: String,
        episodeNum: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val candidates = mutableListOf<Pair<String, String>>()
        for (q in buildSearchQueries(title)) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val doc = runCatching {
                app.get("$katDramaUrl/?s=$encoded", headers = katHeaders, interceptor = cfKiller).document
            }.getOrNull() ?: continue

            doc.select("article.latest-card, article.post").forEach { el ->
                val titleEl = el.selectFirst("h3.latest-title a, h2.entry-title a, h2.post-title a, a") ?: return@forEach
                val href = resolveRelativeUrl(katDramaUrl, titleEl.attr("href"))
                val candTitle = titleEl.text().trim()
                if (href.isNotBlank() && candTitle.isNotBlank()) {
                    candidates.add(candTitle to href)
                }
            }
            if (candidates.isNotEmpty()) break
        }

        val bestMatch = candidates
            .distinctBy { it.second }
            .map { (candTitle, href) -> Triple(candTitle, href, scoreTitleMatch(candTitle, title)) }
            .filter { it.third >= 40 }
            .maxByOrNull { it.third }
            ?: return

        val postUrl = bestMatch.second
        val postDoc = runCatching {
            app.get(postUrl, headers = katHeaders, interceptor = cfKiller).document
        }.getOrNull() ?: return

        val epMap = extractKatDramaEpisodeMap(postDoc, postUrl)
        val epLinks = epMap[episodeNum]
            ?: if (episodeNum == 1 && epMap.size == 1) epMap.values.firstOrNull() else null

        if (epLinks.isNullOrEmpty()) return

        epLinks.distinct().amap { item: String ->
            val parts = item.split("|", limit = 2)
            val qualityStr = if (parts.size == 2) parts[0] else "HD"
            val rawUrl = if (parts.size == 2) parts[1] else parts[0]
            val cleanUrl = rawUrl.replace("&amp;", "&").trim()
            if (cleanUrl.isNotBlank() && !isIgnoredOrAdUrl(cleanUrl)) {
                routeServerUrl(cleanUrl, postUrl, qualityStr, subtitleCallback, callback)
            }
        }
    }

    private suspend fun extractKatDramaEpisodeMap(
        document: Document,
        url: String
    ): Map<Int, MutableList<String>> {
        val episodeMap = linkedMapOf<Int, MutableList<String>>()
        val mainArticle = document.selectFirst("article.post, article, main, div.site-main, div.entry-content") ?: document
        val visitedArchives = mutableSetOf<String>()

        val archiveLinks = mainArticle.select("a[href], button[data-href], a[data-href]")
            .mapNotNull { el ->
                val href = extractCandidateUrl(el, url)
                val text = el.text().trim()
                if (
                    href.startsWith("http") &&
                    href != url &&
                    !isIgnoredOrAdUrl(href) &&
                    !isSupportedHostUrl(href) &&
                    (
                        href.contains("dramashindi", true) ||
                            href.contains("/archives/", true) ||
                            href.contains("katworld", true) ||
                            text.contains("480p", true) ||
                            text.contains("720p", true) ||
                            text.contains("1080p", true) ||
                            text.contains("Download", true) ||
                            text.contains("Episode", true)
                        )
                ) {
                    href to text
                } else {
                    null
                }
            }

        for ((archiveUrl, btnText) in archiveLinks) {
            if (!visitedArchives.add(archiveUrl)) continue
            val qualityLabel = Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE).find(btnText)?.groupValues?.get(1) ?: "HD"
            runCatching {
                val archiveDoc = app.get(archiveUrl, headers = katHeaders, interceptor = cfKiller).document
                parseArchiveDocument(archiveDoc, archiveUrl, qualityLabel, episodeMap)
            }
        }

        if (episodeMap.isEmpty()) {
            parseArchiveDocument(document, url, "HD", episodeMap)
        }

        return episodeMap
    }

    // ---------------------------------------------------------
    // UNIFIED SERVER & EXTRACTOR.KT ROUTER
    // ---------------------------------------------------------

    private suspend fun routeServerUrl(
        rawUrl: String,
        referer: String,
        qualityStr: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (isIgnoredOrAdUrl(rawUrl)) return false

        val normalizedUrl = normalizeStreamTapeUrl(rawUrl)
        val url = if (isXCloudHlsUrl(normalizedUrl) || isTeraBoxHost(normalizedUrl)) {
            normalizedUrl
        } else {
            resolveIntermediateUrl(normalizedUrl)
        }

        if (isXCloudHlsUrl(url)) {
            return emitXCloudHls(url, xcloudStreamReferer, callback)
        }

        val quality = getQualityFromName(qualityStr)
        val lower = url.lowercase()
        val emittedHere = AtomicBoolean(false)
        val trackCallback: (ExtractorLink) -> Unit = { link ->
            emittedHere.set(true)
            callback.invoke(link)
        }

        when {
            isXCloudHost(url) -> {
                val found = extractXCloud(url, subtitleCallback, trackCallback)
                if (!found) loadExtractor(url, referer, subtitleCallback, trackCallback)
            }

            isTeraBoxHost(url) -> {
                extractTeraBox(url, referer, subtitleCallback, trackCallback)
            }

            lower.contains("hubcloud") || lower.contains("hubcdn") || lower.contains("gamerxyt") -> {
                runCatching {
                    KatServerLogic.extractHubCloudServers(url, qualityStr.ifBlank { referer }, trackCallback)
                }
                runCatching {
                    val hubLinks = hubCloudClient.collectLinks(url, qualityStr.ifBlank { referer }, subtitleCallback)
                    hubLinks.forEach { trackCallback.invoke(it) }
                }
            }

            lower.contains("gdflix") || lower.contains("gdlink") -> {
                runCatching {
                    KatServerLogic.extractGdFlixServers("GDFlix", url, qualityStr.ifBlank { referer }, subtitleCallback, trackCallback)
                }
                runCatching {
                    val gdLinks = gdFlixClient.collectLinks(url, referer, subtitleCallback)
                    gdLinks.forEach { trackCallback.invoke(it) }
                }
            }

            lower.contains("multicloudlinks") -> {
                runCatching { KatServerLogic.extractMultiCloudLinks(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("dlinstant") -> {
                runCatching { KatServerLogic.extractDlInstant(url, referer, trackCallback) }
            }

            lower.contains("howblogs") -> {
                runCatching { KatServerLogic.extractHowBlogsRedirect(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("mcloud") -> {
                runCatching { mCloudClient.getUrl(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("vegadrive") -> {
                runCatching { vegaDriveClient.getUrl(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("dotflix") -> {
                runCatching { dotflixClient.getUrl(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("flixcloud") -> {
                runCatching { flixCloudClient.getUrl(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("ravok.buzz") -> {
                runCatching { ravokBuzzClient.getUrl(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("hbplay.pages.dev") -> {
                runCatching { KatServerLogic.extractHbPlay(url, quality, trackCallback) }
            }

            lower.contains("fuckingfast.net") -> {
                runCatching { KatServerLogic.extractFuckingFast(url, quality, trackCallback) }
            }

            lower.contains("goflix") -> {
                runCatching { KatServerLogic.extractGoFlixMirror(url, quality, subtitleCallback, trackCallback) }
            }

            lower.contains("pixeldrain") -> {
                runCatching { KatServerLogic.extractPixelDrain(url, quality, trackCallback) }
                runCatching { pixeldrainClient.getUrl(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("drive.google.com") ||
                lower.contains("docs.google.com") ||
                lower.contains("drive.usercontent.google.com") -> {
                runCatching { gDriveClient.getUrl(url, referer, subtitleCallback, trackCallback) }
                runCatching { extractGDrive(url, subtitleCallback, trackCallback) }
            }

            lower.contains("streamtape.com") -> {
                runCatching { streamTapeClient.getUrl(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("voe.sx") || lower.contains("voe.to") || lower.contains("voe.co") -> {
                runCatching { voeClient.getUrl(url, referer, subtitleCallback, trackCallback) }
            }

            lower.contains("googleusercontent.com") || lower.contains("r2.dev") || lower.contains("r2.cloudflarestorage.com") -> {
                trackCallback(
                    newExtractorLink(
                        "Direct",
                        "Direct Stream",
                        url,
                        ExtractorLinkType.VIDEO
                    ) {
                        this.referer = referer
                        this.quality = quality
                    }
                )
            }

            else -> {
                val loaded = loadExtractor(url, referer, subtitleCallback, trackCallback) ||
                    loadExtractor(url, "$mainUrl/", subtitleCallback, trackCallback) ||
                    loadExtractor(url, null, subtitleCallback, trackCallback)

                if (!loaded && !emittedHere.get()) {
                    runCatching {
                        val subDoc = app.get(url, headers = defaultHeaders + mapOf("Referer" to referer), interceptor = cfKiller).document
                        val nestedLinks = linkedSetOf<String>()

                        subDoc.select("a[href], button[data-href], a[data-href], iframe[src]").forEach { el ->
                            val candidate = el.attr("href")
                                .ifEmpty { el.attr("data-href") }
                                .ifEmpty { el.attr("data-url") }
                                .ifEmpty { el.attr("src") }
                                .replace("&amp;", "&")
                                .trim()
                            if (candidate.startsWith("http") && !isIgnoredOrAdUrl(candidate) && isSupportedHostUrl(candidate)) {
                                nestedLinks.add(candidate)
                            }
                        }

                        nestedLinks.toList().amap { subUrl: String ->
                            if (subUrl != url) {
                                routeServerUrl(subUrl, url, qualityStr, subtitleCallback, trackCallback)
                            }
                        }
                    }
                }
            }
        }

        return emittedHere.get()
    }

    // ---------------------------------------------------------
    // URL & HOST HELPERS
    // ---------------------------------------------------------

    private fun getOrigin(url: String): String {
        return try {
            val uri = URI(url)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            mainUrl
        }
    }

    private fun resolveRelativeUrl(baseUrl: String, rawPath: String): String {
        val cleaned = rawPath
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .trim()

        if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
            return cleaned
        }

        return try {
            URI(baseUrl).resolve(cleaned).toString()
        } catch (_: Exception) {
            cleaned
        }
    }

    private fun normalizeStreamTapeUrl(rawUrl: String): String {
        val streamTapeMirrors = listOf(
            "streamtape.to",
            "streamtape.net",
            "streamtape.xyz",
            "shavetape.cash",
            "strcloud.link",
            "strtape.tech",
            "stape.fun"
        )
        var updated = rawUrl
        for (mirror in streamTapeMirrors) {
            if (updated.contains(mirror, ignoreCase = true)) {
                updated = updated.replace(mirror, "streamtape.com", ignoreCase = true)
            }
        }
        return updated.replace("streamtape.com/v/", "streamtape.com/e/", ignoreCase = true)
    }

    private fun isXCloudHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("xcloud") || lower.contains("xcloud1.space")
    }

    private fun isXCloudHlsUrl(url: String): Boolean {
        val lower = url.lowercase().substringBefore("#").substringBefore("?")
        return lower.contains(".workers.dev/hls/") ||
            lower.contains(".workers.dev/m3u8/") ||
            lower.endsWith(".m3u8")
    }

    private fun isTeraBoxHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("terabox") ||
            lower.contains("1024tera") ||
            lower.contains("teraboxapp") ||
            lower.contains("teraboxlink") ||
            lower.contains("terasharelink") ||
            lower.contains("4funbox") ||
            lower.contains("mirrobox") ||
            lower.contains("nephobox")
    }

    private fun isKatServerHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("hubcloud") ||
            lower.contains("hubcdn") ||
            lower.contains("gamerxyt") ||
            lower.contains("gdflix") ||
            lower.contains("gdlink") ||
            lower.contains("filebee") ||
            lower.contains("goflix") ||
            lower.contains("hbplay.pages.dev") ||
            lower.contains("fuckingfast.net") ||
            lower.contains("fastdlserver") ||
            lower.contains("multicloudlinks") ||
            lower.contains("dlinstant") ||
            lower.contains("howblogs")
    }

    private fun isSupportedHostUrl(url: String): Boolean {
        val lower = url.lowercase()
        return isXCloudHost(lower) ||
            isTeraBoxHost(lower) ||
            isKatServerHost(lower) ||
            lower.contains("mcloud") ||
            lower.contains("vegadrive") ||
            lower.contains("dotflix") ||
            lower.contains("flixcloud") ||
            lower.contains("ravok.buzz") ||
            lower.contains("streamtape") ||
            lower.contains("voe.sx") ||
            lower.contains("voe.to") ||
            lower.contains("voe.co") ||
            lower.contains("pixeldrain") ||
            lower.contains("drive.google.com") ||
            lower.contains("docs.google.com") ||
            lower.contains("drive.usercontent.google.com") ||
            lower.contains("googleusercontent.com") ||
            lower.contains("gdtot") ||
            lower.contains("filepress") ||
            lower.contains("hubdrive") ||
            lower.contains("workers.dev") ||
            lower.contains("r2.dev") ||
            isXCloudHlsUrl(lower)
    }

    private fun isEpisodePageUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("blogspot.com") || lower.contains("mydverse0")
    }

    private fun isSafelinkUrl(url: String): Boolean {
        return url.lowercase().contains("sohojgyan.com")
    }

    private fun isIgnoredOrAdUrl(href: String): Boolean {
        val lower = href.lowercase()
        return !lower.startsWith("http") ||
            lower.contains("ardance.org") ||
            lower.contains("invoke_layer") ||
            lower.contains("fifa2026") ||
            lower.contains("machb.org") ||
            lower.contains("viinyzfu.com") ||
            lower.contains("join4ra.com") ||
            lower.contains("werefilledwit.org") ||
            lower.contains("zeusy.wiki") ||
            lower.contains("/redir.php") ||
            lower.contains("/redir2.php") ||
            lower.contains("5gvci.com") ||
            lower.contains("llvpn.com") ||
            lower.contains("telegram") ||
            lower.contains("t.me/") ||
            lower.contains("whatsapp") ||
            lower.contains("facebook.com") ||
            lower.contains("twitter.com") ||
            lower.contains("instagram.com") ||
            lower.contains("/search/label/") ||
            lower.contains("/category/") ||
            lower.contains("/tag/") ||
            lower.contains("/author/") ||
            lower.contains("#comment") ||
            (
                lower.contains("google.com") &&
                    !lower.contains("drive.google.com") &&
                    !lower.contains("docs.google.com") &&
                    !lower.contains("drive.usercontent.google.com") &&
                    !lower.contains("googleusercontent.com")
                )
    }

    // ---------------------------------------------------------
    // SAFELINK, REDIRECT & ARCHIVE PARSERS
    // ---------------------------------------------------------

    private fun extractCodeParam(url: String): String? {
        val match = Regex("""[?&]code=([^&#]+)""", RegexOption.IGNORE_CASE).find(url) ?: return null
        return try {
            URLDecoder.decode(match.groupValues[1], "UTF-8").trim().ifBlank { null }
        } catch (_: Exception) {
            match.groupValues[1].trim().ifBlank { null }
        }
    }

    private suspend fun decodeSafelinkByCode(code: String, referer: String): String? {
        if (code.isBlank()) return null
        return try {
            val apiUrl = "https://safe.sohojgyan.com/api/decode/${URLEncoder.encode(code, "UTF-8")}"
            val jsonText = app.get(
                apiUrl,
                headers = defaultHeaders + mapOf("Accept" to "application/json, text/plain, */*"),
                referer = referer
            ).text

            val root = JSONObject(jsonText)
            if (root.optBoolean("success", false)) {
                val originalUrl = root.optJSONObject("data")?.optString("original_url", "")?.trim()
                if (!originalUrl.isNullOrBlank() && originalUrl.startsWith("http")) {
                    return resolveRelativeUrl(referer, originalUrl)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun extractTargetUrlFromHtml(html: String, baseUrl: String): String? {
        val blogspotMatch = Regex(
            """https?://[a-zA-Z0-9.-]*blogspot\.com/p/[^\s"'<>\\]+""",
            RegexOption.IGNORE_CASE
        ).find(html)?.value
        if (!blogspotMatch.isNullOrBlank()) return resolveRelativeUrl(baseUrl, blogspotMatch)

        val b64Regex = Regex("""atob\(\s*["']([A-Za-z0-9+/=]{12,})["']\s*\)""")
        for (m in b64Regex.findAll(html)) {
            try {
                val decoded = String(Base64.decode(m.groupValues[1], Base64.DEFAULT)).trim()
                if (decoded.startsWith("http") && !isIgnoredOrAdUrl(decoded)) return decoded
            } catch (_: Exception) {
            }
        }

        val jsUrlMatch = Regex(
            """(?:window\.location(?:\.href)?|location\.href|location\.replace|href\s*=|url\s*[:=])\s*["'](https?://[^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).findAll(html)
            .map { it.groupValues[1] }
            .firstOrNull { candidate ->
                val clean = candidate.replace("\\/", "/").replace("&amp;", "&").trim()
                !isIgnoredOrAdUrl(clean) && (isEpisodePageUrl(clean) || isSupportedHostUrl(clean))
            }

        return if (!jsUrlMatch.isNullOrBlank()) resolveRelativeUrl(baseUrl, jsUrlMatch) else null
    }

    private suspend fun resolveIntermediateUrl(url: String): String {
        if (isXCloudHlsUrl(url) || isEpisodePageUrl(url) || isTeraBoxHost(url)) return url

        extractCodeParam(url)?.let { code ->
            decodeSafelinkByCode(code, url)?.let { decoded ->
                return resolveIntermediateUrl(decoded)
            }
        }

        var current = url
        var attempts = 0
        var sessionCookies = emptyMap<String, String>()
        val visited = mutableSetOf<String>()

        while (attempts < 10) {
            attempts++
            if (!visited.add(current)) break
            try {
                val resp = app.get(
                    current,
                    headers = defaultHeaders,
                    referer = "$dramaVerseUrl/",
                    cookies = sessionCookies,
                    allowRedirects = false
                )
                sessionCookies = sessionCookies + resp.cookies

                val location = resp.headers["location"] ?: resp.headers["Location"]
                if (!location.isNullOrEmpty()) {
                    val next = resolveRelativeUrl(current, location)
                    extractCodeParam(next)?.let { code ->
                        decodeSafelinkByCode(code, next)?.let { decoded ->
                            return resolveIntermediateUrl(decoded)
                        }
                    }
                    if (!isIgnoredOrAdUrl(next)) {
                        current = next
                        if (isXCloudHlsUrl(current) || isEpisodePageUrl(current) || isTeraBoxHost(current)) return current
                        continue
                    }
                }

                val html = resp.text
                if (html.contains("EpList") || html.contains("EpItem")) return current

                val inlineCode = Regex("""[?&]code=([A-Za-z0-9_-]+)""").find(html)?.groupValues?.getOrNull(1)
                    ?: Regex("""safelink_code["']?\s*[,:]\s*["']([A-Za-z0-9_-]+)["']""").find(html)?.groupValues?.getOrNull(1)
                if (!inlineCode.isNullOrBlank()) {
                    decodeSafelinkByCode(inlineCode, current)?.let { decoded ->
                        return resolveIntermediateUrl(decoded)
                    }
                }

                val extracted = extractTargetUrlFromHtml(html, current)
                if (!extracted.isNullOrBlank() && !isIgnoredOrAdUrl(extracted)) {
                    current = extracted
                    if (isXCloudHlsUrl(current) || isEpisodePageUrl(current) || isTeraBoxHost(current)) return current
                    continue
                }

                val metaMatch = Regex("""content\s*=\s*["'][0-9]+;\s*url=([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
                if (metaMatch != null) {
                    val nextUrl = resolveRelativeUrl(current, metaMatch.groupValues[1])
                    if (!isIgnoredOrAdUrl(nextUrl)) {
                        current = nextUrl
                        if (isXCloudHlsUrl(current) || isEpisodePageUrl(current) || isTeraBoxHost(current)) return current
                        continue
                    }
                }

                val form = resp.document.selectFirst("form[action]")
                if (form != null) {
                    val action = resolveRelativeUrl(current, form.attr("action").ifEmpty { current })
                    val formData = form.select("input[name]").associate { it.attr("name") to it.attr("value") }
                    if (formData.isNotEmpty()) {
                        val postResp = app.post(
                            action,
                            headers = defaultHeaders,
                            referer = current,
                            cookies = sessionCookies,
                            data = formData,
                            allowRedirects = false
                        )
                        sessionCookies = sessionCookies + postResp.cookies
                        val postLoc = postResp.headers["location"] ?: postResp.headers["Location"]
                        if (!postLoc.isNullOrEmpty()) {
                            current = resolveRelativeUrl(action, postLoc)
                            if (isXCloudHlsUrl(current) || isEpisodePageUrl(current) || isTeraBoxHost(current)) return current
                            continue
                        }
                        val postExtracted = extractTargetUrlFromHtml(postResp.text, action)
                        if (!postExtracted.isNullOrBlank()) return postExtracted
                    }
                }

                break
            } catch (_: Exception) {
                break
            }
        }

        return current
    }

    private fun parseEpNumber(text: String, fallback: Int): Int {
        return Regex("""(?i)(?:episode|ep|e)\s*0*(\d+)""")
            .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Regex("""\b0*(\d+)\b""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: fallback
    }

    private fun extractCandidateUrl(el: Element, baseUrl: String): String {
        val raw = el.attr("href").ifEmpty {
            el.attr("data-href").ifEmpty {
                el.attr("data-url").ifEmpty {
                    Regex("""https?://[^\s"'<>]+""").find(el.attr("onclick"))?.value.orEmpty()
                }
            }
        }
        return resolveRelativeUrl(baseUrl, raw)
    }

    private fun parseEpisodesFromDocument(doc: Document, baseUrl: String): List<Pair<Int, String>> {
        val results = mutableListOf<Pair<Int, String>>()
        val seenPairs = mutableSetOf<Pair<Int, String>>()

        val epItems = doc.select("div.EpItem")
        if (epItems.isNotEmpty()) {
            epItems.forEachIndexed { index, item ->
                val epNameText = item.selectFirst(".EpName")?.text()?.trim().orEmpty()
                val epNum = parseEpNumber(epNameText, index + 1)
                item.select("a[href]").forEach { aTag ->
                    val href = resolveRelativeUrl(baseUrl, aTag.attr("href"))
                    if (href.isNotEmpty() && !isIgnoredOrAdUrl(href) && !href.contains("blogspot.com") && seenPairs.add(epNum to href)) {
                        results.add(epNum to href)
                    }
                }
            }
            if (results.isNotEmpty()) return results
        }

        var autoIdx = 1
        doc.select("#postBody a[href], .entry-content a[href], .post-body a[href]").forEach { aTag ->
            val href = resolveRelativeUrl(baseUrl, aTag.attr("href"))
            if (href.isNotEmpty() && !isIgnoredOrAdUrl(href) && !href.contains("blogspot.com") && isSupportedHostUrl(href)) {
                val contextText = aTag.parent()?.selectFirst(".EpName")?.text()
                    ?: aTag.previousElementSibling()?.text()
                    ?: aTag.text()
                val epNum = parseEpNumber(contextText, autoIdx)
                if (seenPairs.add(epNum to href)) {
                    results.add(epNum to href)
                    autoIdx++
                }
            }
        }

        if (results.isEmpty()) {
            val hostRegex = Regex(
                """https?://(?:[a-zA-Z0-9-]+\.)*(?:xcloud\.[a-z]{2,}|xcloud\d*\.[a-z]{2,}|1024tera\.[a-z]{2,}|terabox\.[a-z]{2,}|teraboxapp\.[a-z]{2,}|pixeldrain\.[a-z]{2,}|drive\.google\.com|docs\.google\.com|gdflix\.[a-z]{2,}|gdtot\.[a-z]{2,}|filepress\.[a-z]{2,}|hubcloud\.[a-z]{2,}|hubdrive\.[a-z]{2,}|workers\.dev)/[^\s"'<>]+""",
                RegexOption.IGNORE_CASE
            )
            hostRegex.findAll(doc.html()).forEach { match ->
                var href = match.value.replace("\\/", "/").replace("&amp;", "&").trim().trimEnd(',', ';', ')', ']', '}')
                if (href.contains("refer=")) {
                    runCatching { href = URLDecoder.decode(href.substringAfter("refer=").substringBefore("&"), "UTF-8") }
                }
                if (!isIgnoredOrAdUrl(href) && seenPairs.add(autoIdx to href)) {
                    results.add(autoIdx to href)
                    autoIdx++
                }
            }
        }

        return results
    }

    private suspend fun scrapeEpisodeLinksFromIntermediate(pageUrl: String, refererUrl: String): List<Pair<Int, String>> {
        return try {
            val resolvedStart = resolveIntermediateUrl(pageUrl)
            val resp = app.get(resolvedStart, headers = defaultHeaders, referer = refererUrl)
            val finalUrl = resp.url.ifEmpty { resolvedStart }
            parseEpisodesFromDocument(resp.document, finalUrl)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseArchiveDocument(
        doc: Document,
        baseUrl: String,
        fallbackQuality: String,
        episodeMap: MutableMap<Int, MutableList<String>>
    ) {
        val contentRoot = doc.selectFirst("div.entry-content, article, main") ?: doc.body()
        var currentEp = 1
        var currentQuality = fallbackQuality

        val epRegex = Regex("""(?i)\b(?:episode|ep|e)\s*0*(\d+)\b""")
        val qualRegex = Regex("""(?i)\b(480p|720p|1080p|2160p)\b""")

        for (el in contentRoot.select("*")) {
            val ownText = el.ownText().trim()
            if (ownText.isNotEmpty() && ownText.length < 120 && el.tagName() != "a" && el.tagName() != "button") {
                epRegex.find(ownText)?.groupValues?.get(1)?.toIntOrNull()?.let { parsedEp ->
                    if (parsedEp in 1..500) currentEp = parsedEp
                }
                qualRegex.find(ownText)?.groupValues?.get(1)?.let { currentQuality = it }
            }

            if (el.tagName() == "a" || el.tagName() == "button" || el.hasAttr("data-href") || el.hasAttr("data-url")) {
                val href = extractCandidateUrl(el, baseUrl)
                if (href.startsWith("http") && !isIgnoredOrAdUrl(href) && isSupportedHostUrl(href)) {
                    val linkText = el.text().trim()
                    val epFromLink = epRegex.find(linkText)?.groupValues?.get(1)?.toIntOrNull() ?: currentEp
                    val qualFromLink = qualRegex.find(linkText)?.groupValues?.get(1) ?: currentQuality
                    episodeMap.getOrPut(epFromLink) { mutableListOf() }.add("$qualFromLink|$href")
                }
            }
        }

        if (episodeMap.isEmpty()) {
            Regex(
                """https?://[^\s"'<>\\]+(?:hubcloud|gamerxyt|gdflix|pixeldrain|goflix|hbplay\.pages\.dev|fuckingfast\.net)[^\s"'<>\\]*""",
                RegexOption.IGNORE_CASE
            ).findAll(contentRoot.html()).forEach { m ->
                val clean = m.value.replace("&amp;", "&").replace("\\/", "/")
                episodeMap.getOrPut(1) { mutableListOf() }.add("$fallbackQuality|$clean")
            }
        }
    }

    // ---------------------------------------------------------
    // TERABOX, XCLOUD & GDRIVE BUILT-IN EXTRACTORS
    // ---------------------------------------------------------

    private suspend fun extractTeraBox(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emitted = mutableSetOf<String>()

        if (loadExtractor(url, referer, subtitleCallback, callback)) found = true

        val surl = Regex("""[?&]surl=([^&#]+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1)?.trim()

        val tbHeaders = mapOf(
            "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
            "Accept" to "application/json, text/plain, */*",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to url
        )

        try {
            val resp = app.get(url, headers = defaultHeaders, referer = referer)
            val html = resp.text.replace("\\/", "/").replace("&amp;", "&")

            Regex("""https?://[^\s"'<>\\]+(?:\.m3u8|\.mp4|dlink|stream)[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
                .findAll(html).forEach { m ->
                    val raw = m.value.trim().trimEnd(',', ';', ')', ']', '}')
                    if (raw.startsWith("http") && emitted.add(raw)) {
                        val isHls = raw.substringBefore("?").lowercase().endsWith(".m3u8")
                        callback(
                            newExtractorLink(
                                source = "TeraBox",
                                name = if (isHls) "TeraBox HLS" else "TeraBox Stream",
                                url = raw,
                                type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                            ) {
                                this.referer = url
                                this.headers = tbHeaders
                            }
                        )
                        found = true
                    }
                }

            if (!surl.isNullOrBlank()) {
                val apiEndpoints = listOf(
                    "https://www.1024tera.com/api/shorturlinfo?surl=${URLEncoder.encode(surl, "UTF-8")}&root=1",
                    "https://www.1024tera.com/share/list?shorturl=${URLEncoder.encode(surl, "UTF-8")}&root=1&page=1&num=20"
                )
                for (api in apiEndpoints) {
                    runCatching {
                        val apiResp = app.get(api, headers = tbHeaders, cookies = resp.cookies).text
                        Regex("""["'](?:dlink|fast_dlink|stream_url|url)["']\s*:\s*["'](https?://[^"']+)["']""")
                            .findAll(apiResp)
                            .map { it.groupValues[1].replace("\\/", "/").replace("&amp;", "&") }
                            .forEach { dl ->
                                if (emitted.add(dl)) {
                                    callback(
                                        newExtractorLink("TeraBox", "TeraBox Direct", dl, ExtractorLinkType.VIDEO) {
                                            this.referer = url
                                            this.headers = tbHeaders
                                        }
                                    )
                                    found = true
                                }
                            }
                    }
                }
            }
        } catch (_: Exception) {
        }

        return found
    }

    private suspend fun emitXCloudHls(
        hlsUrl: String,
        refererUrl: String = xcloudStreamReferer,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (!isXCloudHlsUrl(hlsUrl)) return false
        val originUrl = try {
            val u = URI(refererUrl)
            "${u.scheme}://${u.host}"
        } catch (_: Exception) {
            "https://stream.xcloud1.lol"
        }

        callback(
            newExtractorLink("XCloud", "XCloud Direct HLS", hlsUrl, ExtractorLinkType.M3U8) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
                this.headers = mapOf(
                    "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                    "Accept" to "*/*",
                    "Referer" to refererUrl,
                    "Origin" to originUrl
                )
            }
        )
        return true
    }

    private suspend fun emitXCloudVideoLink(
        rawUrl: String,
        label: String,
        refererUrl: String,
        sessionCookies: Map<String, String>,
        emittedUrls: MutableSet<String>,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val fullUrl = resolveRelativeUrl(refererUrl, rawUrl)
        if (isIgnoredOrAdUrl(fullUrl)) return false

        if (isXCloudHlsUrl(fullUrl)) {
            if (!emittedUrls.add(fullUrl)) return false
            return emitXCloudHls(fullUrl, refererUrl, callback)
        }

        var targetUrl = fullUrl
        var hops = 0
        while (hops < 4) {
            hops++
            try {
                val resp = app.get(targetUrl, headers = defaultHeaders, referer = refererUrl, cookies = sessionCookies, allowRedirects = false)
                val loc = resp.headers["location"] ?: resp.headers["Location"]
                if (!loc.isNullOrBlank()) {
                    val next = resolveRelativeUrl(targetUrl, loc)
                    if (isIgnoredOrAdUrl(next) || next == targetUrl) break
                    targetUrl = next
                    if (isXCloudHlsUrl(targetUrl)) break
                    continue
                }
                break
            } catch (_: Exception) {
                break
            }
        }

        if (isIgnoredOrAdUrl(targetUrl) || !emittedUrls.add(targetUrl)) return false
        if (isXCloudHlsUrl(targetUrl)) return emitXCloudHls(targetUrl, refererUrl, callback)

        val cookieHeader = sessionCookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

        callback(
            newExtractorLink("XCloud", label, targetUrl, ExtractorLinkType.VIDEO) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
                val headers = mutableMapOf(
                    "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                    "Accept" to "*/*",
                    "Referer" to refererUrl
                )
                if (cookieHeader.isNotEmpty()) headers["Cookie"] = cookieHeader
                this.headers = headers
            }
        )
        return true
    }

    private suspend fun extractGDrive(
        url: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emitted = mutableSetOf<String>()
        val fileId = Regex("""(?:/d/|id=)([a-zA-Z0-9_-]{15,})""").find(url)?.groupValues?.get(1)

        if (!fileId.isNullOrEmpty()) {
            val gdriveHeaders = mapOf(
                "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                "Referer" to "https://drive.google.com/",
                "Accept" to "*/*"
            )
            val candidateUrls = listOf(
                "https://drive.usercontent.google.com/u/0/uc?id=$fileId&export=download",
                "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
            )
            for (cand in candidateUrls) {
                var finalStreamUrl = cand
                runCatching {
                    val resp = app.get(cand, headers = gdriveHeaders, allowRedirects = false)
                    val loc = resp.headers["location"] ?: resp.headers["Location"]
                    if (!loc.isNullOrBlank()) {
                        finalStreamUrl = resolveRelativeUrl(cand, loc)
                    } else {
                        val formAction = resp.document.selectFirst("form[action]")?.absUrl("action")
                        if (!formAction.isNullOrBlank()) {
                            val params = resp.document.select("form[action] input[name]").joinToString("&") { inp ->
                                "${URLEncoder.encode(inp.attr("name"), "UTF-8")}=${URLEncoder.encode(inp.attr("value"), "UTF-8")}"
                            }
                            finalStreamUrl = if (params.isNotEmpty()) "$formAction?$params" else formAction
                        }
                    }
                }
                if (emitted.add(finalStreamUrl)) {
                    callback(
                        newExtractorLink("GDrive", "GDrive Download/Stream", finalStreamUrl, ExtractorLinkType.VIDEO) {
                            this.referer = "https://drive.google.com/"
                            this.quality = Qualities.P720.value
                            this.headers = gdriveHeaders
                        }
                    )
                    found = true
                }
            }
        }
        return found || loadExtractor(url, "https://drive.google.com/", subtitleCallback, callback)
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

    private suspend fun extractXCloud(
        url: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emittedUrls = mutableSetOf<String>()
        if (isXCloudHlsUrl(url)) return emitXCloudHls(url, xcloudStreamReferer, callback)

        try {
            val resolvedUrl = resolveIntermediateUrl(url)
            if (isXCloudHlsUrl(resolvedUrl)) return emitXCloudHls(resolvedUrl, xcloudStreamReferer, callback)

            val cleanPath = resolvedUrl.substringBefore("?").substringBefore("#").trimEnd('/')
            val mediaId = cleanPath.substringAfterLast("/").removePrefix("stream_").trim()

            val streamPages = linkedSetOf<String>()
            var baseCookies = emptyMap<String, String>()

            if (mediaId.isNotEmpty() && mediaId.length >= 6) {
                streamPages.add("https://stream.xcloud1.lol/$mediaId")
            }

            try {
                val landingResp = app.get(resolvedUrl, headers = defaultHeaders, referer = xcloudReferer)
                val landingFinalUrl = landingResp.url.ifEmpty { resolvedUrl }
                baseCookies = landingResp.cookies
                streamPages.add(landingFinalUrl)

                landingResp.document.select("a[href], [data-href], [data-url]").forEach { el ->
                    val rawHref = when {
                        el.hasAttr("href") -> el.absUrl("href")
                        el.hasAttr("data-href") -> resolveRelativeUrl(landingFinalUrl, el.attr("data-href"))
                        el.hasAttr("data-url") -> resolveRelativeUrl(landingFinalUrl, el.attr("data-url"))
                        else -> ""
                    }
                    if (rawHref.isBlank() || isIgnoredOrAdUrl(rawHref)) return@forEach

                    when {
                        rawHref.contains("stream.xcloud", ignoreCase = true) || rawHref.contains("/stream_", ignoreCase = true) -> {
                            streamPages.add(rawHref)
                        }
                        rawHref.contains("/apis/cloud/redirect/", ignoreCase = true) ||
                            rawHref.contains("/apis/cloud2/redirect/", ignoreCase = true) ||
                            rawHref.contains("/apis/redirect/", ignoreCase = true) -> {
                            val btnLabel = el.text().trim().ifEmpty { "XCloud Direct" }
                            if (emitXCloudVideoLink(rawHref, btnLabel, landingFinalUrl, baseCookies, emittedUrls, callback)) {
                                found = true
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                streamPages.add(resolvedUrl)
            }

            if (mediaId.isNotEmpty() && mediaId.length >= 6) {
                streamPages.add("https://xcloud.tattoo/stream_$mediaId")
                streamPages.add("https://xcloud1.lol/stream_$mediaId")
            }

            for (pageUrl in streamPages) {
                runCatching {
                    val resp = app.get(pageUrl, headers = defaultHeaders, referer = xcloudReferer, cookies = baseCookies)
                    val finalPlayerUrl = resp.url.ifEmpty { pageUrl }
                    val playerCookies = baseCookies + resp.cookies
                    val html = resp.text.replace("\\/", "/").replace("&amp;", "&").replace("\\u0026", "&").replace("\\u003d", "=")

                    Regex(""""lang"\s*:\s*"([^"]+)"[^}]*?"tgid"\s*:\s*(\d+)""", RegexOption.IGNORE_CASE)
                        .findAll(html).forEach { match ->
                            subtitleCallback(SubtitleFile(match.groupValues[1], "https://sub.xcloud.icu/${match.groupValues[2]}"))
                        }

                    val workerDomains = Regex("""https?://[a-zA-Z0-9.-]+\.workers\.dev""", RegexOption.IGNORE_CASE)
                        .findAll(html).map { it.value.trimEnd('/') }.distinct().toList()

                    val hlsLinks = linkedSetOf<String>()
                    for (key in listOf("hlsUrl", "photosHlsUrl", "HLS_URL", "PHOTOS_HLS_URL")) {
                        val rawVal = extractXCloudConfigValue(html, key) ?: continue
                        if (rawVal.startsWith("http://") || rawVal.startsWith("https://")) {
                            hlsLinks.add(rawVal)
                        } else if (rawVal.startsWith("/hls/") || rawVal.startsWith("/m3u8/")) {
                            if (workerDomains.isNotEmpty()) workerDomains.forEach { hlsLinks.add("$it$rawVal") }
                            else hlsLinks.add(resolveRelativeUrl(finalPlayerUrl, rawVal))
                        }
                    }

                    val hlsPatterns = listOf(
                        Regex("""https?://[a-zA-Z0-9.-]+\.workers\.dev/(?:hls|m3u8)/[^\s"'<>\\]+""", RegexOption.IGNORE_CASE),
                        Regex("""https?://[^\s"'<>\\]+\.m3u8(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE),
                        Regex("""(?:src|file|source|url|hls|playlist)\s*[:=]\s*["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
                    )
                    hlsPatterns.forEach { pattern ->
                        pattern.findAll(html).forEach { match ->
                            val candidate = (if (match.groupValues.size > 1 && match.groupValues[1].startsWith("http")) match.groupValues[1] else match.value)
                                .replace("\\/", "/").replace("&amp;", "&").trim().trimEnd(',', ';', ')', ']', '}')
                            if (isXCloudHlsUrl(candidate)) hlsLinks.add(candidate)
                        }
                    }

                    for (hlsUrl in hlsLinks) {
                        if (emittedUrls.add(hlsUrl) && emitXCloudHls(hlsUrl, finalPlayerUrl, callback)) found = true
                    }

                    for ((key, label) in listOf(
                        "primaryUrl" to "XCloud Server 1",
                        "PRIMARY_URL" to "XCloud Server 1",
                        "wasabiUrl" to "XCloud Server 2",
                        "WASABI_URL" to "XCloud Server 2"
                    )) {
                        val rawVal = extractXCloudConfigValue(html, key) ?: continue
                        if (emitXCloudVideoLink(rawVal, label, finalPlayerUrl, playerCookies, emittedUrls, callback)) {
                            found = true
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        return found
    }
}

