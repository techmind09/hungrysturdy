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

    private fun isSeriesUrlOrDoc(url: String, title: String, doc: org.jsoup.nodes.Document): Boolean {
        if (url.contains("/webseries/", ignoreCase = true)) return true
        if (doc.selectFirst("meta[itemtype*='TVSeries']") != null) return true
        if (doc.selectFirst(".season-badge") != null) return true
        return Regex("""\bSeason\s*\d+\b|\bS\d+\b""", RegexOption.IGNORE_CASE).containsMatchIn(title)
    }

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
            selectFirst(".content-type-badge.series") != null ||
            selectFirst(".season-badge") != null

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

    private fun buildSeriesEpisodes(
        rawTitle: String,
        buttons: List<QualityLink>,
        doc: org.jsoup.nodes.Document
    ): List<Episode> {
        val defaultSeason = Regex("""Season\s*(\d+)""", RegexOption.IGNORE_CASE)
            .find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""\bS0*(\d+)\b""", RegexOption.IGNORE_CASE)
                .find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()
            ?: 1

        // Agar page par explicit Episode/Ep links ya buttons hain toh unhein group karein
        val epAnchors = doc.select("#downloadSection a[href]")
            .mapNotNull { el ->
                val text = el.text().replace(Regex("""\s+"""), " ").trim()
                val epMatch = Regex("""(?:Episode|Ep|E)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE).find(text)
                    ?: Regex("""(?:Episode|Ep|E)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE).find(el.attr("href"))
                val epNum = epMatch?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
                val sNum = Regex("""(?:Season|S)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(text)?.groupValues?.get(1)?.toIntOrNull() ?: defaultSeason
                val decoded = decodeDownloadPrepareUrl(el.attr("href").trim()) ?: fixUrlNull(el.attr("href").trim())
                if (decoded != null) Triple(sNum, epNum, QualityLink(decoded, text)) else null
            }

        if (epAnchors.isNotEmpty()) {
            return epAnchors
                .groupBy { it.first to it.second }
                .entries
                .sortedBy { it.key.first * 1000 + it.key.second }
                .map { (se, items) ->
                    val (sNum, epNum) = se
                    val qList = items.map { it.third }.distinctBy { it.url }
                    newEpisode(LoadPayload(pageUrl = "", items = qList).toJson()) {
                        this.name = "Episode $epNum"
                        this.season = sNum
                        this.episode = epNum
                    }
                }
        }

        // Season pack / quality pack buttons ke liye har quality/pack ko play karne layak episode banayein
        if (buttons.isNotEmpty()) {
            return buttons.mapIndexed { index, qLink ->
                val sNum = Regex("""(?:Season|S)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(qLink.label)?.groupValues?.get(1)?.toIntOrNull() ?: defaultSeason
                newEpisode(LoadPayload(pageUrl = "", items = listOf(qLink)).toJson()) {
                    this.name = qLink.label.ifBlank { "Complete Pack ${index + 1}" }
                    this.season = sNum
                    this.episode = index + 1
                }
            }
        }

        return listOf(
            newEpisode(LoadPayload(pageUrl = "", items = emptyList()).toJson()) {
                this.name = rawTitle
                this.season = defaultSeason
                this.episode = 1
            }
        )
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

        if (isSeriesUrlOrDoc(url, rawTitle, doc)) {
            val episodes = buildSeriesEpisodes(rawTitle, buttons, doc)
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = Score.from10(rating)
                addActors(actors)
                addTrailer(trailer)
            }
        }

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
                app.get(
                    parsedPayload!!.pageUrl,
                    referer = "$mainUrl/",
                    headers = defaultHeaders,
                    cookies = defaultCookies
                ).document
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
        val hdExtractor = HDMovieWorldExtractor()

        links.amap { item ->
            val targetUrl = item.url.replace("&amp;", "&").trim()
            if (targetUrl.isBlank() || !dispatched.add(targetUrl)) return@amap

            val lower = targetUrl.lowercase()
            when {
                lower.contains("thedailysamachar.in") ||
                    lower.contains("hubcloud") ||
                    lower.contains("hubcdn") ||
                    lower.contains("gamerxyt") -> {
                    hdExtractor.getUrl(targetUrl, item.label, subtitleCallback, wrappedCallback)
                }
                lower.contains("multicloudlinks.com") -> {
                    MultiCloudLinksExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                }
                lower.contains("reqinstant.") -> {
                    ReqInstantExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                }
                lower.contains("dlinstant.") -> {
                    DlInstantExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                }
                else -> {
                    loadExtractor(targetUrl, mainUrl, subtitleCallback, wrappedCallback)
                }
            }
        }

        return emittedCount > 0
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

