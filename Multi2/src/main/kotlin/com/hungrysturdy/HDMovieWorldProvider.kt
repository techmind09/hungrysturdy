package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.net.URLEncoder

class HDMovieWorldProvider : MainAPI() {
    override var mainUrl = "https://hdmovieworld.pro"
    override var name = "HDMovieWorld"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries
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

    private fun Element.toSearchResponse(): SearchResponse? {
        val anchor = selectFirst("a[href]") ?: return null
        val href = fixUrl(anchor.attr("href"))
        val title = selectFirst(".movie-title")?.text()?.trim()
            ?: anchor.attr("title").trim()
        if (title.isBlank()) return null

        val poster = selectFirst(".movie-poster-container img")?.let { img ->
            fixUrlNull(img.attr("data-src").ifBlank { img.attr("src") })
        }

        val isSeries = href.contains("/webseries/", ignoreCase = true) ||
            selectFirst(".content-type-badge.series") != null

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                posterUrl = poster
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                posterUrl = poster
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val separator = if (request.data.contains("?")) "&" else "?"
        val url = if (page > 1) "${request.data}${separator}page=$page" else request.data

        val doc = app.get(url).document
        val home = doc.select(".movie-grid article")
            .mapNotNull { it.toSearchResponse() }

        return newHomePageResponse(
            list = HomePageList(request.name, home),
            hasNext = home.isNotEmpty()
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val doc = app.get("$mainUrl/search?q=$encodedQuery").document
        return doc.select(".movie-grid article, .search-results article")
            .mapNotNull { it.toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document
        val title = doc.selectFirst("h1.movie-title")?.text()?.trim() ?: "Unknown"
        val poster = fixUrlNull(
            doc.selectFirst(".poster-float img")?.attr("src")
                ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
        )
        val plot = doc.selectFirst(".movie-description-full")
            ?.ownText()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".movie-description")?.text()?.trim()

        val ratingText = doc.selectFirst(".badge.rating, .rating-badge")?.text()
            ?: doc.text()
        val ratingValue = Regex("""(\d+(?:\.\d+)?)\s*/\s*10""").find(ratingText)
            ?.groupValues?.getOrNull(1)?.toDoubleOrNull()

        val qualityItems = doc.select("#downloadSection a.quality-download-btn, #downloadSection a[href*='download-prepare']")
            .mapNotNull { el ->
                val rawHref = el.attr("href")
                val label = el.selectFirst(".quality-label")?.text()?.trim()
                    ?: el.text().trim()
                val decodedUrl = decodeDownloadPrepareUrl(rawHref)
                if (decodedUrl != null) label to decodedUrl else null
            }
            .distinctBy { it.second }

        val jsonArray = JSONArray()
        for ((label, linkUrl) in qualityItems) {
            val obj = JSONObject()
            obj.put("label", label)
            obj.put("url", linkUrl)
            jsonArray.put(obj)
        }

        return newMovieLoadResponse(title, url, TvType.Movie, jsonArray.toString()) {
            posterUrl = poster
            this.plot = plot
            score = ratingValue?.let { Score.from10(it) }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val options = parseOptions(data)
        if (options.isEmpty()) return false

        var emittedAny = false
        val trackingCallback: (ExtractorLink) -> Unit = { link ->
            emittedAny = true
            callback.invoke(link)
        }

        val dispatchedUrls = mutableSetOf<String>()
        for (option in options) {
            val candidates = collectCandidateUrls(option.url)
            for (candidateUrl in candidates) {
                if (!dispatchedUrls.add(candidateUrl)) continue
                dispatchToExtractor(
                    targetUrl = candidateUrl,
                    qualityLabel = option.label,
                    subtitleCallback = subtitleCallback,
                    callback = trackingCallback
                )
            }
        }

        return emittedAny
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

    private suspend fun dispatchToExtractor(
        targetUrl: String,
        qualityLabel: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val lower = targetUrl.lowercase()
        when {
            lower.contains("hubcloud") || lower.contains("hubcdn") -> {
                HubCloudExtractor().getUrl(targetUrl, qualityLabel, subtitleCallback, callback)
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

    private fun parseOptions(raw: String): List<DownloadOption> {
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<DownloadOption>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val label = item.optString("label", "")
                val url = item.optString("url", "")
                if (url.isNotBlank()) {
                    list.add(DownloadOption(label, url))
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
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

    private data class DownloadOption(
        val label: String,
        val url: String
    )
}

