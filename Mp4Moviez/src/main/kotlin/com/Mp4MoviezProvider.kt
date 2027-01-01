package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import java.util.concurrent.ConcurrentHashMap

class Mp4MoviezProvider : MainAPI() {
    override var mainUrl = "https://mp4moviez.moe"
    override var name = "Mp4Moviez"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AnimeMovie,
        TvType.Anime
    )

    private val globalSeenUrls = ConcurrentHashMap.newKeySet<String>()
    private val globalSeenPosters = ConcurrentHashMap.newKeySet<String>()

    override val mainPage = mainPageOf(
        "$mainUrl/1/bollywood-movies.html" to "Bollywood Movies",
        "$mainUrl/3/hollywood-hindi-movies.html" to "Hollywood Hindi Movies",
        "$mainUrl/4/south-indian-hindi-dubbed-movies.html" to "South Indian Hindi Dubbed Movies",
        "$mainUrl/5/hollywood-english-movies.html" to "Hollywood English Movies",
        "$mainUrl/6/punjabi-movies.html" to "Punjabi Movies",
        "$mainUrl/10/tamil-movies.html" to "Tamil Movies",
        "$mainUrl/12/telugu-movies.html" to "Telugu Movies",
        "$mainUrl/9/bengali-movies.html" to "Bengali Movies",
        "$mainUrl/8/gujarati-movies.html" to "Gujarati Movies",
        "$mainUrl/11/marathi-movies.html" to "Marathi Movies",
        "$mainUrl/wwe-shows.html" to "WWE Shows",
        "$mainUrl/tv-series-and-shows-hindi.html" to "TV Series and Shows Hindi",
        "$mainUrl/14/kannada-movies.html" to "Kannada Movies",
        "$mainUrl/13/malayalam-movies.html" to "Malayalam Movies",
        "$mainUrl/hindi-short-films.html" to "Hindi Short Films",
        "$mainUrl/hollywood-tv-shows-and-series.html" to "Hollywood TV Shows And Series",
        "$mainUrl/76/hollywood-hindi-dubbed-tv-series.html" to "Hollywood Hindi Dubbed TV Series",
        "$mainUrl/hollywood-series-box-hindi.html" to "Hollywood Series Box Hindi",
        "$mainUrl/7/bhojpuri-movies.html" to "Bhojpuri Movies",
        "$mainUrl/korean-movies.html" to "Korean Movies",
        "$mainUrl/unofficial-dubbed-movies.html" to "Unofficial Dubbed Movies",
        "$mainUrl/218/hindi-web-series.html" to "Hindi Web Series",
        "$mainUrl/hollywood-franchises-hindi-dubbed.html" to "Hollywood Franchises Hindi Dubbed",
        "$mainUrl/bangladeshi-movies.html" to "Bangladeshi Movies",
        "$mainUrl/336/anime-series-and-movies.html" to "Anime Series And Movies",
        "$mainUrl/ullu-web-series.html" to "ULLU Web series"
    )

    private fun getBaseUrl(url: String): String {
        return try {
            val uri = java.net.URI(url)
            "${uri.scheme}://${uri.host}"
        } catch (e: Exception) {
            mainUrl
        }
    }

    private fun normalizePosterKey(poster: String): String {
        return poster.substringBefore("?").substringAfterLast("/").lowercase().trim()
    }

    private fun extractPoster(container: Element): String? {
        val img = container.selectFirst("img") ?: return null
        val src = img.attr("data-src").ifBlank {
            img.attr("data-original").ifBlank {
                img.attr("srcset").substringBefore(" ").ifBlank {
                    img.attr("src")
                }
            }
        }.trim()
        if (src.isBlank() || src.contains("blank", true) || src.contains("spacer", true) || src.startsWith("data:", true)) {
            return null
        }
        return fixUrl(src)
    }

    private fun Element.toMovieCard(): SearchResponse? {
        val aTag = this.selectFirst("a[href]") ?: return null
        val href = fixUrl(aTag.attr("href")).trim()
        if (href.isBlank()) return null

        val rawTitle = this.selectFirst("span.moviename")?.text()?.trim()
            ?: this.selectFirst("div.moviename")?.text()?.trim()
            ?: this.selectFirst("h2, h3, .title")?.text()?.trim()
            ?: aTag.attr("title").trim().ifBlank { aTag.text().trim() }
        if (rawTitle.isBlank()) return null

        val poster = extractPoster(this)
        val isSeries = rawTitle.contains("Season", ignoreCase = true) ||
                rawTitle.contains("Series", ignoreCase = true) ||
                rawTitle.contains("Episode", ignoreCase = true) ||
                href.contains("series", ignoreCase = true)

        val type = if (isSeries) TvType.TvSeries else TvType.Movie
        return newMovieSearchResponse(rawTitle, href, type) {
            this.posterUrl = poster
        }
    }

    private fun Element.toFolderCard(pageUrl: String): SearchResponse? {
        val href = fixUrl(this.attr("href")).trim()
        if (href.isBlank() || href == pageUrl || href == mainUrl || href == "$mainUrl/") return null

        val lower = href.lowercase()
        if (
            lower.contains("dmca") ||
            lower.contains("contact") ||
            lower.contains("request") ||
            lower.contains("search") ||
            lower.contains("login") ||
            lower.endsWith("#")
        ) return null

        val title = this.text().replace(Regex("""\s+"""), " ")
            .removeSuffix("Hot")
            .removeSuffix("First On NET")
            .trim()
        if (title.isBlank() || title.length < 2) return null

        val poster = this.parent()?.let { extractPoster(it) }
        val isSeries = title.contains("Series", ignoreCase = true) ||
                title.contains("Shows", ignoreCase = true) ||
                title.contains("Season", ignoreCase = true)

        return newMovieSearchResponse(
            title,
            href,
            if (isSeries) TvType.TvSeries else TvType.Movie
        ) {
            this.posterUrl = poster
        }
    }

    private fun buildPageUrl(baseRequestUrl: String, page: Int): String {
        if (page == 1) return baseRequestUrl
        val normalized = baseRequestUrl.trimEnd('/')
        return if (normalized == mainUrl) {
            "$mainUrl/page/$page.html"
        } else {
            val withoutHtml = normalized.removeSuffix(".html")
            "$withoutHtml/page/$page.html"
        }
    }

    private fun deduplicateItems(
        items: List<SearchResponse>,
        strictGlobalPoster: Boolean
    ): List<SearchResponse> {
        val localUrls = HashSet<String>()
        val localPosters = HashSet<String>()
        val result = ArrayList<SearchResponse>(items.size)

        for (item in items) {
            val urlKey = item.url.trim().lowercase()
            if (!localUrls.add(urlKey)) continue

            val poster = item.posterUrl
            if (!poster.isNullOrBlank()) {
                val posterKey = normalizePosterKey(poster)
                if (posterKey.isNotBlank() && !localPosters.add(posterKey)) continue
                if (strictGlobalPoster && !globalSeenPosters.add(posterKey)) continue
            }

            if (strictGlobalPoster && !globalSeenUrls.add(urlKey)) continue
            result.add(item)
        }
        return result
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        if (page == 1 && request.data == mainPage.first().data) {
            globalSeenUrls.clear()
            globalSeenPosters.clear()
        }

        val url = buildPageUrl(request.data, page)
        val doc = try {
            app.get(url).document
        } catch (e: Exception) {
            return newHomePageResponse(
                list = HomePageList(request.name, emptyList(), isHorizontalImages = false),
                hasNext = false
            )
        }

        val cardSelectors = listOf("div.fl", "div.movie-item", "article.item", "div.thumb", "ul.movies li")
        var rawItems: List<SearchResponse> = emptyList()
        for (selector in cardSelectors) {
            val parsed = doc.select(selector).mapNotNull { it.toMovieCard() }
            if (parsed.isNotEmpty()) {
                rawItems = parsed
                break
            }
        }

        // Folder-style category pages (e.g. Bollywood Movies -> 2026..2007, Hollywood Hindi -> years/franchises)
        if (rawItems.isEmpty() && page == 1) {
            val folderLinks = doc.select("div.cat a[href], div.list a[href], ul a[href], a[href*='.html']")
            rawItems = folderLinks.mapNotNull { it.toFolderCard(url) }
        }

        val uniqueItems = deduplicateItems(rawItems, strictGlobalPoster = true).ifEmpty {
            deduplicateItems(rawItems, strictGlobalPoster = false)
        }

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = uniqueItems,
                isHorizontalImages = false
            ),
            hasNext = uniqueItems.size >= 8
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = java.net.URLEncoder.encode(query.trim(), "UTF-8")
            .replace("+", "%20")
        val searchUrl = "$mainUrl/search/$encodedQuery.html"
        val document = try {
            app.get(searchUrl).document
        } catch (e: Exception) {
            return emptyList()
        }

        val items = document.select("div.fl").mapNotNull { it.toMovieCard() }
        return deduplicateItems(items, strictGlobalPoster = false)
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document

        val title = document.selectFirst("div.jatt1 div.moviename")?.text()?.trim()
            ?: document.selectFirst("div.update")?.text()?.trim()
            ?: document.title().substringBefore("Free Download").trim()

        val poster = extractPoster(document.selectFirst("div.space2") ?: document)
            ?: document.selectFirst("img.posterss")?.attr("src")?.let { fixUrl(it) }

        val plot = document.selectFirst("div.jatt div.description")?.text()?.trim()
        val genreText = document.selectFirst("div.jatt1 div.genre")?.text()?.trim()
            ?: document.selectFirst("div.genre")?.text()?.trim()
        val tags = genreText?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }

        val releaseDateText = document.selectFirst("div.jatt div.releasedate")?.text()?.trim()
        val year = releaseDateText?.let { Regex("""\b(19|20)\d{2}\b""").find(it)?.value?.toIntOrNull() }
            ?: Regex("""\((\d{4})\)""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val ratingText = document.select("div.jatt1 div.duration").text().trim()
        val score = Score.from10(ratingText)

        val actors = document.selectFirst("div.jatt1 div.category")?.text()
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.map { ActorData(Actor(it)) }

        val downloadPageLink = document.selectFirst("div.mast a[href]")?.attr("href")?.let { fixUrl(it) }
            ?: url

        return newMovieLoadResponse(title, url, TvType.Movie, downloadPageLink) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.tags = tags
            this.score = score
            if (!actors.isNullOrEmpty()) {
                this.actors = actors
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
        val mastLinks = doc.select("div.mast a[href]")
        var foundAny = false

        for (element in mastLinks) {
            val rawHref = element.attr("href").trim()
            if (rawHref.isBlank()) continue
            val href = fixUrl(rawHref)
            val label = element.text().trim()

            when {
                href.contains("/drive/", ignoreCase = true) -> {
                    if (extractDriveLinks(href, label, callback)) {
                        foundAny = true
                    }
                }
                href.contains("dl.php", ignoreCase = true) -> {
                    val quality = getQualityFromLink(href, label)
                    val qualityLabel = if (quality > 0) "${quality}p" else label
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = "$name [$qualityLabel]",
                            url = href,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.referer = data
                            this.quality = quality
                        }
                    )
                    foundAny = true
                }
                else -> {
                    if (loadExtractor(href, data, subtitleCallback, callback)) {
                        foundAny = true
                    }
                }
            }
        }

        return foundAny
    }

    private suspend fun extractDriveLinks(
        driveUrl: String,
        label: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val baseUrl = getBaseUrl(driveUrl)
            val pageDoc = app.get(driveUrl, referer = mainUrl).document

            val formAction = pageDoc.selectFirst("form[action*='/generate']")?.attr("action")
            val resultDoc = if (!formAction.isNullOrBlank()) {
                val generateUrl = if (formAction.startsWith("http")) formAction else "$baseUrl$formAction"
                app.post(
                    url = generateUrl,
                    referer = driveUrl,
                    headers = mapOf(
                        "Content-Type" to "application/x-www-form-urlencoded",
                        "Origin" to baseUrl
                    )
                ).document
            } else {
                pageDoc
            }

            val serverAnchors = resultDoc.select("a[href*='/dl/']")
            val seenUrls = mutableSetOf<String>()
            var added = false

            for (anchor in serverAnchors) {
                val href = anchor.attr("href").trim()
                if (href.isBlank()) continue
                val fullUrl = if (href.startsWith("http")) href else "$baseUrl$href"
                if (!seenUrls.add(fullUrl)) continue

                val serverName = anchor.text().trim()
                    .replace(Regex("""\s+"""), " ")
                    .ifBlank { "Direct Server" }

                val quality = getQualityFromLink(driveUrl, label)

                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name - $serverName",
                        url = fullUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = driveUrl
                        this.quality = quality
                    }
                )
                added = true
            }
            added
        } catch (e: Exception) {
            false
        }
    }

    private fun getQualityFromLink(url: String, text: String): Int {
        val combined = "$url $text"
        return when {
            combined.contains("1080", ignoreCase = true) -> Qualities.P1080.value
            combined.contains("720", ignoreCase = true) -> Qualities.P720.value
            combined.contains("480", ignoreCase = true) -> Qualities.P480.value
            combined.contains("360", ignoreCase = true) -> Qualities.P360.value
            combined.contains("240", ignoreCase = true) -> Qualities.P240.value
            else -> Qualities.Unknown.value
        }
    }
}

