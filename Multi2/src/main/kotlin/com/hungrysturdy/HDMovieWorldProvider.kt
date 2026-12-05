package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import java.net.URLDecoder

class HDMovieWorldProvider : MainAPI() {
    override var mainUrl = "https://hdmovieworld.pro"
    override var name = "HDMovieHub"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries
    )

    override val mainPage = mainPageOf(
        "$mainUrl/?page=" to "Latest Movies",
        "$mainUrl/webseries?page=" to "Web Series",
        "$mainUrl/dual-audio-movies?page=" to "Dual Audio",
        "$mainUrl/300mb-movies?page=" to "300MB Movies"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page == 1) request.data.substringBefore("?page=") else "${request.data}$page"
        val doc = app.get(url).document
        val items = doc.select("a.similar-movie-item, .movie-card a, article a")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val doc = app.get("$mainUrl/search?q=${query.trim().replace(" ", "+")}").document
        return doc.select("a.similar-movie-item, .movie-card a, article a")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val href = fixUrlNull(this.attr("href")) ?: return null
        if (!href.contains("/movie/") && !href.contains("/series/")) return null

        val title = this.selectFirst(".similar-movie-title, .movie-title, h2, h3")?.text()?.trim()
            ?: this.attr("title").trim()
        if (title.isBlank()) return null

        val posterUrl = fixUrlNull(
            this.selectFirst("img")?.attr("data-src")?.ifBlank { null }
                ?: this.selectFirst("img")?.attr("src")
        )
        val isSeries = title.contains(Regex("S\\d+|Season|Episode|Series", RegexOption.IGNORE_CASE))

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url).document

        val title = doc.selectFirst("h1.movie-title")?.text()?.trim() ?: return null
        val poster = fixUrlNull(doc.selectFirst(".poster-float img")?.attr("src"))
        val backdrop = fixUrlNull(doc.selectFirst("img.backdrop-image")?.attr("src"))
        val plot = doc.selectFirst(".movie-description-full, .movie-description")?.text()?.trim()
        val year = doc.selectFirst(".badge.year")?.text()?.trim()?.toIntOrNull()
        val rating = doc.selectFirst(".badge.rating")?.text()
            ?.replace(Regex("[^0-9.]"), "")
            ?.toRatingInt()
        val tags = doc.select(".genre-pill:not(.brand-genre-pill)").map { it.text().trim() }

        // Trailer extraction from yt-facade onclick="loadYouTube('ID')"
        val ytOnClick = doc.selectFirst("#ytFacade")?.attr("onclick") ?: ""
        val ytId = Regex("loadYouTube\\('([^']+)'\\)").find(ytOnClick)?.groupValues?.get(1)
        val trailerUrl = ytId?.let { "https://www.youtube.com/watch?v=$it" }

        // Extract all quality download links from #downloadSection
        val downloadButtons = doc.select("#downloadSection a.quality-download-btn")
        val extractedLinks = mutableListOf<Pair<String, String>>() // Pair(QualityLabel, DecodedTargetUrl)

        for (btn in downloadButtons) {
            val rawHref = btn.attr("href")
            val label = btn.selectFirst(".quality-label")?.text()?.trim() ?: "Server"
            val targetUrl = extractTargetUrl(rawHref)
            if (targetUrl.isNotBlank()) {
                extractedLinks.add(label to targetUrl)
            }
        }

        // Check if it's a Series (either by title or if links point to HubDrive pack pages)
        val isSeries = title.contains(Regex("S\\d+|Season|Web\\s*Series", RegexOption.IGNORE_CASE)) ||
                extractedLinks.any { it.second.contains("hubdrive", ignoreCase = true) }

        if (isSeries) {
            // Map of (Season, Episode) -> List of "Quality|Url"
            val episodeMap = linkedMapOf<Pair<Int, Int>, MutableList<String>>()
            val episodeNames = mutableMapOf<Pair<Int, Int>, String>()

            for ((qualityLabel, link) in extractedLinks) {
                if (link.contains("hubdrive", ignoreCase = true)) {
                    // Fetch HubDrive Pack Page (.pack-clean-file)
                    runCatching {
                        val packDoc = app.get(link).document
                        val baseUri = link.substringBefore("/pack").substringBefore("/file").trimEnd('/')
                        packDoc.select(".pack-clean-list .pack-clean-file").forEach { row ->
                            val epTitle = row.selectFirst(".pack-clean-title")?.text()?.trim() ?: ""
                            val epHref = row.selectFirst("a.pack-clean-link")?.attr("href")
                                ?: Regex("window\\.open\\('([^']+)'").find(row.attr("onclick"))?.groupValues?.get(1)
                                ?: return@forEach

                            val fullEpUrl = if (epHref.startsWith("http")) epHref else "$baseUri$epHref"
                            val seMatch = Regex("S(\\d+)E(\\d+)", RegexOption.IGNORE_CASE).find(epTitle)
                            val seasonNum = seMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1
                            val epNum = seMatch?.groupValues?.get(2)?.toIntOrNull() ?: (episodeMap.size + 1)

                            val key = seasonNum to epNum
                            episodeMap.getOrPut(key) { mutableListOf() }.add("$qualityLabel|$fullEpUrl")
                            episodeNames.putIfAbsent(key, epTitle.ifBlank { "Episode $epNum" })
                        }
                    }
                } else {
                    // Direct season/episode link fallback (e.g., HubCloud single/zip)
                    val seMatch = Regex("S(\\d+)(?:E(\\d+))?", RegexOption.IGNORE_CASE).find("$title $qualityLabel")
                    val seasonNum = seMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    val epNum = seMatch?.groupValues?.get(2)?.toIntOrNull() ?: 1
                    val key = seasonNum to epNum
                    episodeMap.getOrPut(key) { mutableListOf() }.add("$qualityLabel|$link")
                    episodeNames.putIfAbsent(key, "Season $seasonNum Episode $epNum")
                }
            }

            if (episodeMap.isNotEmpty()) {
                val episodes = episodeMap.entries.sortedWith(compareBy({ it.key.first }, { it.key.second }))
                    .map { (key, links) ->
                        newEpisode(links.joinToString(",,,")) {
                            this.name = episodeNames[key] ?: "Episode ${key.second}"
                            this.season = key.first
                            this.episode = key.second
                        }
                    }

                return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = poster
                    this.backgroundPosterUrl = backdrop
                    this.plot = plot
                    this.year = year
                    this.rating = rating
                    this.tags = tags
                }
            }
        }

        // Movie Response: pass all quality links joined by ",,,"
        val movieData = extractedLinks.joinToString(",,,") { "${it.first}|${it.second}" }
        return newMovieLoadResponse(title, url, TvType.Movie, movieData) {
            this.posterUrl = poster
            this.backgroundPosterUrl = backdrop
            this.plot = plot
            this.year = year
            this.rating = rating
            this.tags = tags
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val entries = data.split(",,,").filter { it.isNotBlank() }

        entries.apmap { entry ->
            val parts = entry.split("|", limit = 2)
            val qualityLabel = if (parts.size == 2) parts[0] else ""
            var targetUrl = if (parts.size == 2) parts[1] else parts[0]

            // Agar link abhi bhi /download-prepare middleware hai toh resolve karo
            if (targetUrl.contains("/download-prepare")) {
                val fullMiddleware = fixUrl(targetUrl)
                val middlewareDoc = app.get(fullMiddleware).document
                targetUrl = middlewareDoc.selectFirst("a#manualDownloadBtn")?.attr("href")
                    ?: extractTargetUrl(targetUrl)
            }

            // Extractors ko call karo (HubCloud, HubDrive, HubCDN, etc.)
            when {
                targetUrl.contains("hubcloud", ignoreCase = true) -> {
                    HubCloudExtractor().getUrl(targetUrl, qualityLabel, subtitleCallback, callback)
                }
                targetUrl.contains("hubdrive", ignoreCase = true) -> {
                    HubDriveExtractor().getUrl(targetUrl, qualityLabel, subtitleCallback, callback)
                }
                else -> {
                    loadExtractor(targetUrl, mainUrl, subtitleCallback, callback)
                }
            }
        }
        return true
    }

    /**
     * /download-prepare?url=https%253A%252F%252Fhubcloud.mov... ko double-decode karta hai
     */
    private fun extractTargetUrl(href: String): String {
        if (!href.contains("url=")) return fixUrl(href)
        val rawParam = href.substringAfter("url=").substringBefore("&")
        var decoded = rawParam
        repeat(2) {
            runCatching { decoded = URLDecoder.decode(decoded, "UTF-8") }
        }
        return decoded
    }
}

