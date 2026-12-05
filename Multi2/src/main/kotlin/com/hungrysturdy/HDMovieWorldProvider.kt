package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.net.URLEncoder

class HDMovieWorldProvider : MainAPI() {
    override var mainUrl = "https://hdmovieworld.pro"
    override var name = "HDMovieWorld"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private val defaultCookies = mapOf(
        "_ga" to "GA1.1.1207315733.1796399968"
    )

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    private val cleanGenres = listOf(
        "Action",
        "Adventure",
        "Animation",
        "Biography",
        "Comedy",
        "Crime",
        "Documentary",
        "Drama",
        "Family",
        "Fantasy",
        "Historical",
        "History",
        "Horror",
        "Kids",
        "Music",
        "Musical",
        "Mystery",
        "Mythological",
        "Political",
        "Politics",
        "Psychological",
        "Reality",
        "Romance",
        "Sci-Fi",
        "Science Fiction",
        "Scifi Fantasy",
        "Short",
        "Social",
        "Sports",
        "Spy",
        "Survival",
        "Suspense",
        "Thriller",
        "Tv Movie",
        "War",
        "Western",
        "South"
    )

    private fun buildGenreUrl(genre: String): String {
        val encoded = URLEncoder.encode(genre.trim(), "UTF-8").replace("+", "%20")
        return "$mainUrl/?genre=$encoded&sort=latest&type=all"
    }

    override val mainPage: List<MainPageData> by lazy {
        val pages = mutableListOf(
            MainPageData("Latest", "$mainUrl/?sort=latest&type=all"),
            MainPageData("Most Popular", "$mainUrl/?sort=popular&type=all"),
            MainPageData("Movies", "$mainUrl/?type=movies&sort=latest"),
            MainPageData("Web Series", "$mainUrl/?type=series&sort=latest"),
            MainPageData("Browse Web Series", "$mainUrl/webseries"),
            MainPageData("300MB Movies", "$mainUrl/300mb-movies"),
            MainPageData("Dual Audio Movies", "$mainUrl/dual-audio-movies"),
            MainPageData("Bollywood Movies", "$mainUrl/bollywood-movies"),
            MainPageData("Hollywood Dubbed", "$mainUrl/hollywood-movies")
        )
        for (genre in cleanGenres) {
            pages.add(MainPageData(genre, buildGenreUrl(genre)))
        }
        pages
    }

    data class QualityLink(
        val url: String,
        val label: String
    )

    data class LoadPayload(
        val pageUrl: String,
        val items: List<QualityLink>
    )

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = selectFirst("a[href]") ?: return null
        val href = fixUrlNull(linkEl.attr("href")) ?: return null
        val fullTitle = selectFirst(".movie-title")?.text()?.trim()
            ?: linkEl.attr("title").trim()
        if (fullTitle.isBlank()) return null

        val poster = fixUrlNull(
            selectFirst(".movie-poster-container img")?.let { img ->
                img.attr("data-src").ifBlank { img.attr("src") }
            }
        )

        val isSeries = href.contains("/webseries/", ignoreCase = true) ||
            selectFirst(".content-type-badge.series") != null

        val cleanTitle = fullTitle.substringBefore("(").trim().ifBlank { fullTitle }

        return if (isSeries) {
            newTvSeriesSearchResponse(cleanTitle, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.quality = getQualityFromString(fullTitle)
            }
        } else {
            newMovieSearchResponse(cleanTitle, href, TvType.Movie) {
                this.posterUrl = poster
                this.quality = getQualityFromString(fullTitle)
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val separator = if (request.data.contains("?")) "&" else "?"
        val url = if (page > 1) "${request.data}${separator}page=$page" else request.data
        val doc = app.get(url, referer = "$mainUrl/", headers = defaultHeaders, cookies = defaultCookies).document
        val items = doc.select(".movie-grid article").mapNotNull { it.toSearchResult() }
        val hasNext = doc.selectFirst("nav.pagination a[rel=next], nav.pagination a.next") != null
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val encodedQuery = URLEncoder.encode(trimmed, "UTF-8")
        val doc = app.get(
            "$mainUrl/search?q=$encodedQuery",
            referer = "$mainUrl/",
            headers = defaultHeaders,
            cookies = defaultCookies
        ).document
        return doc.select(".movie-grid article, .search-results article")
            .mapNotNull { it.toSearchResult() }
    }

    private fun extractQualityButtons(doc: org.jsoup.nodes.Document): List<QualityLink> {
        val primary = doc.select(
            "#downloadSection a.quality-download-btn, " +
                "#downloadSection a[href*='download-prepare'], " +
                "#downloadSection a[href]"
        ).mapNotNull { el ->
            val rawHref = el.attr("href").trim()
            if (rawHref.isBlank() || rawHref == "#" || rawHref.startsWith("javascript:", true)) {
                return@mapNotNull null
            }
            val label = el.selectFirst(".quality-label")?.text()?.trim()
                ?: el.text().replace(Regex("""\s+"""), " ").trim()
            val decodedUrl = decodeDownloadPrepareUrl(rawHref) ?: fixUrlNull(rawHref)
            if (decodedUrl != null && !decodedUrl.contains("t.me/", true) && !decodedUrl.contains("telegram", true)) {
                QualityLink(decodedUrl, label)
            } else {
                null
            }
        }

        if (primary.isNotEmpty()) {
            return primary.distinctBy { it.url }
        }

        return doc.select("a[href]")
            .mapNotNull { el ->
                val rawHref = el.attr("href").trim()
                val lower = rawHref.lowercase()
                val isHost = lower.contains("hubcloud") ||
                    lower.contains("hubcdn") ||
                    lower.contains("gamerxyt") ||
                    lower.contains("gdflix") ||
                    lower.contains("multicloudlinks") ||
                    lower.contains("dlinstant") ||
                    lower.contains("reqinstant") ||
                    lower.contains("thedailysamachar.in") ||
                    lower.contains("pixeldrain") ||
                    lower.contains("drive.google.com")
                if (!isHost) return@mapNotNull null
                val resolved = decodeDownloadPrepareUrl(rawHref) ?: fixUrlNull(rawHref) ?: return@mapNotNull null
                val label = el.text().replace(Regex("""\s+"""), " ").trim()
                QualityLink(resolved, label)
            }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, referer = "$mainUrl/", headers = defaultHeaders, cookies = defaultCookies).document
        val rawTitle = doc.selectFirst("h1.movie-title")?.text()?.trim() ?: "Unknown"
        val title = rawTitle.substringBefore("(").trim().ifBlank { rawTitle }

        val poster = fixUrlNull(
            doc.selectFirst(".poster-float img")?.attr("src")
                ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
        )

        val year = Regex("""\((\d{4})\)""").find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()
            ?: doc.selectFirst(".badge.year")?.text()?.trim()?.toIntOrNull()

        val ratingText = doc.selectFirst(".badge.rating, .rating-badge")?.text() ?: doc.text()
        val rating = Regex("""(\d+(?:\.\d+)?)\s*/\s*10""").find(ratingText)?.groupValues?.get(1)

        val infoText = doc.selectFirst(".movie-description-full")?.text().orEmpty()
        val plot = Regex("""Synopsis:\s*([\s\S]*?)(?:\n⚡|\n\n|$)""", RegexOption.IGNORE_CASE)
            .find(infoText)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".movie-description")?.text()?.trim()

        val actors = Regex("""Cast:\s*([^\n]+)""", RegexOption.IGNORE_CASE)
            .find(infoText)?.groupValues?.getOrNull(1)
            ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }
            .orEmpty()

        val tags = doc.select(".genre-pills .genre-pill")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val trailer = doc.selectFirst(".yt-facade")?.attr("onclick")
            ?.let { Regex("""loadYouTube\(['"]([^'"]+)['"]\)""").find(it)?.groupValues?.getOrNull(1) }
            ?.let { "https://www.youtube.com/embed/$it" }

        val buttons = extractQualityButtons(doc)
        val payload = LoadPayload(pageUrl = url, items = buttons).toJson()

        return newMovieLoadResponse(title, url, TvType.Movie, payload) {
            this.posterUrl = poster
            this.year = year
            this.plot = plot
            this.tags = tags
            this.score = Score.from10(rating)
            addActors(actors)
            addTrailer(trailer)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val parsedPayload = runCatching { parseJson<LoadPayload>(data) }.getOrNull()
        var links = parsedPayload?.items.orEmpty()

        if (links.isEmpty() && !parsedPayload?.pageUrl.isNullOrBlank()) {
            val freshDoc = runCatching {
                app.get(parsedPayload!!.pageUrl, referer = "$mainUrl/", headers = defaultHeaders, cookies = defaultCookies).document
            }.getOrNull()
            if (freshDoc != null) {
                links = extractQualityButtons(freshDoc)
            }
        }

        if (links.isEmpty()) {
            val fallbackList = runCatching { parseJson<List<QualityLink>>(data) }.getOrNull().orEmpty()
            links = if (fallbackList.isNotEmpty()) fallbackList else listOf(QualityLink(data, ""))
        }

        var emittedCount = 0
        val wrappedCallback: (ExtractorLink) -> Unit = { extLink ->
            emittedCount++
            callback.invoke(extLink)
        }

        val dispatched = mutableSetOf<String>()

        links.amap { item ->
            val candidates = collectCandidateUrls(item.url)
            for (targetUrl in candidates) {
                if (!dispatched.add(targetUrl)) continue
                val lower = targetUrl.lowercase()
                when {
                    lower.contains("multicloudlinks.com") -> {
                        MultiCloudLinksExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("reqinstant.") -> {
                        ReqInstantExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("dlinstant.") -> {
                        DlInstantExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("hubcloud") || lower.contains("hubcdn") || lower.contains("gamerxyt") -> {
                        HubCloudExtractor().getUrl(targetUrl, item.label, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("gdflix") -> {
                        GDFlixExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("mcloud") -> {
                        MCloudExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("vegadrive") -> {
                        VegaDriveExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("dotflix") -> {
                        DotflixExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("drive.google.com") -> {
                        GDriveExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("pixeldrain") -> {
                        PixeldrainExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("voe.") -> {
                        VoeExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    lower.contains("streamtape") ||
                        lower.contains("shavetape") ||
                        lower.contains("strcloud") ||
                        lower.contains("strtape") ||
                        lower.contains("stape.fun") -> {
                        StreamTapeExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                    else -> {
                        loadExtractor(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                    }
                }
            }
        }

        return emittedCount > 0
    }

    private suspend fun collectCandidateUrls(rawUrl: String): List<String> {
        val ordered = linkedSetOf<String>()
        val initial = rawUrl.replace("&amp;", "&").trim()
        if (!initial.startsWith("http", ignoreCase = true)) return emptyList()
        ordered.add(initial)

        if (initial.contains("thedailysamachar.in", ignoreCase = true) ||
            initial.contains("link.", ignoreCase = true)
        ) {
            ordered.addAll(resolveDailySamacharSteps(initial))
        }

        return ordered.toList()
    }

    private suspend fun resolveDailySamacharSteps(startUrl: String): List<String> {
        val results = linkedSetOf<String>()
        var currentUrl = startUrl
        var currentReferer = "$mainUrl/"

        repeat(6) {
            val resp = runCatching {
                app.get(
                    currentUrl,
                    referer = currentReferer,
                    headers = defaultHeaders,
                    cookies = defaultCookies
                )
            }.getOrNull() ?: return@repeat

            val landed = resp.url.trim()
            if (landed.startsWith("http", ignoreCase = true)) {
                results.add(landed)
                if (landed.contains("hubcloud", true) ||
                    landed.contains("hubcdn", true) ||
                    landed.contains("gamerxyt", true) ||
                    landed.contains("gdflix", true)
                ) {
                    return results.toList()
                }
            }

            val doc = resp.document
            val html = resp.text

            // Direct target host links in page
            doc.select(
                "a[href*='hubcloud'], a[href*='hubcdn'], a[href*='gamerxyt'], " +
                    "a[href*='gdflix'], a[href*='mcloud'], a[href*='vegadrive'], " +
                    "a[href*='dotflix'], a[href*='drive.google.com'], a[href*='pixeldrain']"
            ).mapNotNull { it.absUrl("href").ifBlank { it.attr("href") }.trim().takeIf { h -> h.startsWith("http") } }
                .forEach { results.add(it) }

            if (results.any { it.contains("hubcloud", true) || it.contains("gamerxyt", true) }) {
                return results.toList()
            }

            // Next step / Continue / Get link button or form
            val nextButtonHref = doc.select("a[href]")
                .firstOrNull { a ->
                    val txt = a.text().trim().lowercase()
                    val h = a.attr("href").trim()
                    h.startsWith("http") &&
                        !h.contains("hai8g.com", true) &&
                        (txt.contains("continue") || txt.contains("get link") || txt.contains("next") || txt.contains("download"))
                }
                ?.let { it.absUrl("href").ifBlank { it.attr("href") }.trim() }

            val jsHref = Regex("""(?:window\.location(?:\.href)?|location\.href)\s*=\s*['"](https?://[^'"]+)['"]""")
                .find(html)?.groupValues?.getOrNull(1)
                ?.takeIf { !it.contains("hai8g.com", true) }

            val nextStep = nextButtonHref ?: jsHref
            if (!nextStep.isNullOrBlank() && nextStep != currentUrl) {
                currentReferer = landed.ifBlank { currentUrl }
                currentUrl = nextStep
            } else {
                return@repeat
            }
        }

        return results.toList()
    }

    private fun decodeDownloadPrepareUrl(href: String): String? {
        if (href.isBlank()) return null
        val encodedPart = Regex("""[?&]url=([^&]+)""").find(href)?.groupValues?.getOrNull(1)
            ?: return null

        var current = encodedPart
        repeat(2) {
            current = try {
                URLDecoder.decode(current, "UTF-8")
            } catch (_: Exception) {
                current
            }
        }
        return current.takeIf { it.startsWith("http") }
    }
}

