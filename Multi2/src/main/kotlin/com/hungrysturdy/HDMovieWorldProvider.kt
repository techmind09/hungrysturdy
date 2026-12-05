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
        val doc = app.get(url, referer = "$mainUrl/").document
        val items = doc.select(".movie-grid article").mapNotNull { it.toSearchResult() }
        val hasNext = doc.selectFirst("nav.pagination a[rel=next], nav.pagination a.next") != null
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val encodedQuery = URLEncoder.encode(trimmed, "UTF-8")
        val doc = app.get("$mainUrl/search?q=$encodedQuery", referer = "$mainUrl/").document
        return doc.select(".movie-grid article, .search-results article")
            .mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, referer = "$mainUrl/").document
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

        val buttons = doc.select("#downloadSection a.quality-download-btn, #downloadSection a[href*='download-prepare']")
            .mapNotNull { el ->
                val rawHref = el.attr("href").trim()
                val label = el.selectFirst(".quality-label")?.text()?.trim()
                    ?: el.text().trim()
                val decodedUrl = decodeDownloadPrepareUrl(rawHref)
                if (decodedUrl != null) QualityLink(decodedUrl, label) else null
            }
            .distinctBy { it.url }

        return newMovieLoadResponse(title, url, TvType.Movie, buttons.toJson()) {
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
        val links = runCatching { parseJson<List<QualityLink>>(data) }.getOrNull()
            ?: listOf(QualityLink(data, ""))

        val dispatched = mutableSetOf<String>()

        links.amap { item ->
            val candidates = collectCandidateUrls(item.url)
            for (targetUrl in candidates) {
                if (!dispatched.add(targetUrl)) continue
                val lower = targetUrl.lowercase()
                when {
                    lower.contains("hubcloud") || lower.contains("hubcdn") -> {
                        HubCloudExtractor().getUrl(targetUrl, item.label, subtitleCallback, callback)
                    }
                    lower.contains("gdflix") -> {
                        GDFlixExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                    lower.contains("mcloud") -> {
                        MCloudExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                    lower.contains("vegadrive") -> {
                        VegaDriveExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                    lower.contains("dotflix") -> {
                        DotflixExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                    lower.contains("drive.google.com") -> {
                        GDriveExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                    lower.contains("pixeldrain") -> {
                        PixeldrainExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                    lower.contains("voe.") -> {
                        VoeExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                    lower.contains("streamtape") ||
                        lower.contains("shavetape") ||
                        lower.contains("strcloud") ||
                        lower.contains("strtape") ||
                        lower.contains("stape.fun") -> {
                        StreamTapeExtractor().getUrl(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                    else -> {
                        loadExtractor(targetUrl, mainUrl, subtitleCallback, callback)
                    }
                }
            }
        }

        return true
    }

    private suspend fun collectCandidateUrls(rawUrl: String): List<String> {
        val ordered = linkedSetOf<String>()
        val initial = rawUrl.replace("&amp;", "&").trim()
        if (!initial.startsWith("http", ignoreCase = true)) return emptyList()
        ordered.add(initial)

        if (initial.contains("thedailysamachar.in", ignoreCase = true) ||
            initial.contains("link.", ignoreCase = true)
        ) {
            runCatching {
                val resp = app.get(initial, referer = mainUrl)
                val finalUrl = resp.url.trim()
                if (finalUrl.startsWith("http", ignoreCase = true)) {
                    ordered.add(finalUrl)
                }
                val doc = resp.document
                doc.select(
                    "a#manualDownloadBtn[href], a[href*='hubcloud'], a[href*='hubcdn'], " +
                        "a[href*='gdflix'], a[href*='mcloud'], a[href*='vegadrive'], " +
                        "a[href*='dotflix'], a[href*='drive.google.com'], a[href*='pixeldrain']"
                )
                    .mapNotNull { it.attr("href").trim().takeIf { h -> h.startsWith("http", ignoreCase = true) } }
                    .forEach { ordered.add(it) }
            }
        }

        return ordered.toList()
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

