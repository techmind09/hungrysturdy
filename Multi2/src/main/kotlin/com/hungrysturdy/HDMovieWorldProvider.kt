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

    private val fallbackGenres = listOf(
        "Action",
        "Action & Adventure",
        "Action Adventure",
        "Adult",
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
        "N/a",
        "Political",
        "Politics",
        "Psychological",
        "Reality",
        "Romance",
        "Sci-Fi",
        "Science Fiction",
        "Scifi",
        "Scifi Fantasy",
        "Short",
        "Social",
        "Sport",
        "Sports",
        "Spy",
        "Survival",
        "Suspense",
        "Thrille",
        "Thriller",
        "Tv Movie",
        "War",
        "Western",
        "South"
    )

    override val mainPage: List<MainPageData>
        get() {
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

            val scrapedGenres = runCatching {
                app.get("$mainUrl/").document
                    .select("#genreGlassPopup .genre-glass-grid a.genre-glass-item:not(.genre-all) span.genre-label")
                    .mapNotNull { it.text().trim().takeIf { label -> label.isNotBlank() } }
                    .distinct()
            }.getOrDefault(emptyList())

            val genresToUse = if (scrapedGenres.isNotEmpty()) scrapedGenres else fallbackGenres
            for (genre in genresToUse) {
                pages.add(MainPageData(genre, buildGenreUrl(genre)))
            }

            return pages
        }

    private fun buildGenreUrl(genre: String): String {
        val encoded = URLEncoder.encode(genre.trim(), "UTF-8").replace("+", "%20")
        return "$mainUrl/?genre=$encoded&sort=latest&type=all"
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

        val extractor = HubCloudExtractor()
        for (option in options) {
            val resolvedUrl = resolveIntermediateLink(option.url)
            if (resolvedUrl.contains("hubcloud", ignoreCase = true) ||
                resolvedUrl.contains("hubcdn", ignoreCase = true)
            ) {
                extractor.getUrl(
                    url = resolvedUrl,
                    referer = option.label,
                    subtitleCallback = subtitleCallback,
                    callback = callback
                )
            } else {
                loadExtractor(resolvedUrl, mainUrl, subtitleCallback, callback)
            }
        }

        return true
    }

    private suspend fun resolveIntermediateLink(rawUrl: String): String {
        val clean = rawUrl.replace("&amp;", "&").trim()
        if (!clean.contains("thedailysamachar.in", ignoreCase = true)) {
            return clean
        }
        return runCatching {
            val resp = app.get(clean, referer = mainUrl)
            val finalUrl = resp.url.trim()
            if (finalUrl.isNotBlank() && !finalUrl.contains("thedailysamachar.in", ignoreCase = true)) {
                return@runCatching finalUrl
            }
            val doc = resp.document
            val candidate = doc.selectFirst("a[href*='hubcloud'], a[href*='hubcdn'], a[href*='gdflix']")
                ?.attr("href")?.trim()
            if (!candidate.isNullOrBlank()) candidate else clean
        }.getOrDefault(clean)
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

