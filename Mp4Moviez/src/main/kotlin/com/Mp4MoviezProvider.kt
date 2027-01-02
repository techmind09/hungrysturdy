package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class Mp4MoviezProvider : MainAPI() {
    override var mainUrl = "https://mp4moviez.in"
    override var name = "Mp4Moviez"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest Updates",
        "$mainUrl/353/latest-bollywood-movies-(2026).html" to "Latest Bollywood Movies (2026)",
        "$mainUrl/360/latest-south-indian-hindi-dubbed-movies-(2026).html" to "Latest South Hindi Dubbed (2026)",
        "$mainUrl/359/latest-hollywood-hindi-dubbed-movies-(2026).html" to "Hollywood Hindi Dubbed (2026)",
        "$mainUrl/185/latest-hindi-complete-web-series.html" to "Latest Hindi Complete Web Series",
        "$mainUrl/1/bollywood-movies.html" to "Bollywood Movies",
        "$mainUrl/13/tv-series-and-shows-hindi.html" to "TV Series and Shows Hindi"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val targetUrl = if (page <= 1) request.data else "${request.data}&p=$page"
        val document = app.get(targetUrl).document

        val items = mutableListOf<SearchResponse>()

        document.select("div.fl").forEach { element ->
            element.toMovieSearchResponse()?.let { items.add(it) }
        }

        if (items.isEmpty()) {
            document.select("div.movies, div.movie").forEach { element ->
                val link = element.selectFirst("a") ?: return@forEach
                val href = fixUrlNull(link.attr("href")) ?: return@forEach
                val title = link.text().trim()
                if (title.isBlank()) return@forEach

                val poster = fixUrlNull(element.selectFirst("img")?.attr("src"))
                val isSeries = title.contains("series", ignoreCase = true) ||
                    title.contains("shows", ignoreCase = true)

                if (isSeries) {
                    items.add(
                        newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                            posterUrl = poster
                        }
                    )
                } else {
                    items.add(
                        newMovieSearchResponse(title, href, TvType.Movie) {
                            posterUrl = poster
                        }
                    )
                }
            }
        }

        val hasNext = document.select("a.next, a.pagess").isNotEmpty()
        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    private fun Element.toMovieSearchResponse(): SearchResponse? {
        val anchor = selectFirst("a") ?: return null
        val href = fixUrlNull(anchor.attr("href")) ?: return null
        val img = selectFirst("img")
        val poster = fixUrlNull(img?.attr("src"))

        val rawTitle = selectFirst("span.moviename")?.text()?.trim()
            ?: anchor.select("div > div").lastOrNull()?.text()?.trim()
            ?: img?.attr("alt")?.trim()
            ?: return null

        val cleanTitle = rawTitle
            .removeSuffix("Added")
            .replace(Regex("\\s+"), " ")
            .trim()

        val categoryText = selectFirst("span.duration")?.text().orEmpty()
        val isSeries = cleanTitle.contains("series", ignoreCase = true) ||
            categoryText.contains("series", ignoreCase = true) ||
            categoryText.contains("tv", ignoreCase = true)

        return if (isSeries) {
            newTvSeriesSearchResponse(cleanTitle, href, TvType.TvSeries) {
                posterUrl = poster
            }
        } else {
            newMovieSearchResponse(cleanTitle, href, TvType.Movie) {
                posterUrl = poster
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val searchUrl = "$mainUrl/search/$encoded.html"
        val document = app.get(searchUrl).document

        return document.select("div.fl").mapNotNull { it.toMovieSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document

        val title = doc.selectFirst("div.moviename")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("div.update")?.text()?.trim()
            ?: doc.selectFirst("title")?.text()?.substringBefore(" Free Download")?.trim()
            ?: "Unknown"

        val poster = fixUrlNull(
            doc.selectFirst("img.posterss")?.attr("src")
                ?: doc.selectFirst("div.space2 img")?.attr("src")
        )

        val plot = doc.selectFirst("div.description")?.text()?.trim()
        val tags = doc.select("div.genre")
            .firstOrNull { it.parent()?.selectFirst("b")?.text()?.contains("Genre", true) == true }
            ?.text()
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }

        val rating = doc.selectFirst("div.duration")?.text()?.trim()?.toDoubleOrNull()

        val year = doc.selectFirst("div.releasedate")?.text()
            ?.let { Regex("\\b(19|20)\\d{2}\\b").find(it)?.value?.toIntOrNull() }

        val actors = doc.select("div.jatt1")
            .firstOrNull { it.selectFirst("b")?.text()?.contains("Staring", true) == true }
            ?.selectFirst("div.category")
            ?.text()
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.map { ActorData(Actor(it)) }

        val downloadHubUrl = doc.select("div.mast a")
            .firstOrNull { !it.attr("href").contains("dl.php") }
            ?.let { fixUrlNull(it.attr("href")) }
            ?: url

        val isSeries = title.contains("series", ignoreCase = true) ||
            title.contains("season", ignoreCase = true)

        return if (isSeries) {
            newTvSeriesLoadResponse(title, downloadHubUrl, TvType.TvSeries, emptyList()) {
                posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.year = year
                this.actors = actors
            }
        } else {
            newMovieLoadResponse(title, downloadHubUrl, TvType.Movie, emptyList()) {
                posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.year = year
                this.actors = actors
                score = rating?.let { Score.from10(it) }
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(data).document
        var foundAny = false

        val mastAnchors = doc.select("div.mast a")
        for (anchor in mastAnchors) {
            val href = anchor.attr("href").trim()
            if (href.isBlank()) continue
            val resolved = fixUrlNull(href) ?: href
            val label = anchor.text().trim()

            when {
                resolved.contains("gofile.io", ignoreCase = true) -> {
                    loadExtractor(resolved, data, subtitleCallback, callback)
                    foundAny = true
                }
                resolved.contains("voe.", ignoreCase = true) -> {
                    loadExtractor(resolved, data, subtitleCallback, callback)
                    foundAny = true
                }
                resolved.contains("megaup.", ignoreCase = true) -> {
                    loadExtractor(resolved, data, subtitleCallback, callback)
                    foundAny = true
                }
                resolved.contains("mp4moviez4k.com/drive/") -> {
                    if (extractDriveLinks(resolved, callback)) {
                        foundAny = true
                    }
                }
                resolved.contains("dl.php") -> {
                    val quality = parseQualityFromText("$label $resolved")
                    callback(
                        newExtractorLink<ExtractorLink>(
                            source = "$name DL",
                            name = label.ifBlank { "Mp4Moviez Download" },
                            url = resolved,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.referer = data
                            this.quality = quality
                        }
                    )
                    foundAny = true
                }
            }
        }

        if (!foundAny && data.contains("mp4moviez4k.com/drive/")) {
            foundAny = extractDriveLinks(data, callback)
        }

        return foundAny
    }

    private suspend fun extractDriveLinks(
        driveUrl: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val driveBase = driveUrl.substringBefore("/drive/")
        val initialResponse = app.get(driveUrl, referer = mainUrl)
        var doc = initialResponse.document

        var dlAnchors = doc.select("a[href*='/dl/']")
        if (dlAnchors.isEmpty()) {
            val formAction = doc.selectFirst("form[action*='/generate']")?.attr("action")
                ?: "${driveUrl.trimEnd('/')}/generate"
            val postUrl = if (formAction.startsWith("http")) formAction else "$driveBase$formAction"

            doc = app.post(
                url = postUrl,
                referer = driveUrl,
                cookies = initialResponse.cookies
            ).document
            dlAnchors = doc.select("a[href*='/dl/']")
        }

        val headerTitle = doc.selectFirst("div.file-header")?.text()?.trim().orEmpty()
        val quality = parseQualityFromText(headerTitle)

        var emitted = false
        val seenUrls = mutableSetOf<String>()

        for (a in dlAnchors) {
            val href = a.attr("href").trim()
            if (href.isBlank()) continue
            val fullUrl = if (href.startsWith("http")) href else "$driveBase$href"
            if (!seenUrls.add(fullUrl)) continue

            val serverLabel = a.text().replace(Regex("\\s+"), " ").trim()
                .ifBlank { "Direct Server" }

            callback(
                newExtractorLink<ExtractorLink>(
                    source = "Mp4MoviezHD",
                    name = "$serverLabel (${Qualities.getStringByInt(quality)})",
                    url = fullUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = driveUrl
                    this.quality = quality
                }
            )
            emitted = true
        }

        return emitted
    }

    private fun parseQualityFromText(text: String): Int = when {
        text.contains("2160", true) || text.contains("4k", true) -> Qualities.P2160.value
        text.contains("1080", true) -> Qualities.P1080.value
        text.contains("720", true) -> Qualities.P720.value
        text.contains("480", true) -> Qualities.P480.value
        text.contains("360", true) -> Qualities.P360.value
        text.contains("240", true) -> Qualities.P240.value
        else -> Qualities.Unknown.value
    }
}

