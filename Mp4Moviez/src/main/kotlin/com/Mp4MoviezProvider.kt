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
        "$mainUrl/" to "Latest Updates",
        "$mainUrl/1/bollywood-movies.html" to "Bollywood Movies",
        "$mainUrl/3/hollywood-hindi-movies.html" to "Hollywood Hindi Movies",
        "$mainUrl/4/south-indian-hindi-dubbed-movies.html" to "South Indian Hindi Dubbed Movies",
        "$mainUrl/5/hollywood-english-movies.html" to "Hollywood English Movies",
        "$mainUrl/6/punjabi-movies.html" to "Punjabi Movies",
        "$mainUrl/7/tamil-movies.html" to "Tamil Movies",
        "$mainUrl/8/telugu-movies.html" to "Telugu Movies",
        "$mainUrl/9/bengali-movies.html" to "Bengali Movies",
        "$mainUrl/10/gujarati-movies.html" to "Gujarati Movies",
        "$mainUrl/11/marathi-movies.html" to "Marathi Movies",
        "$mainUrl/12/wwe-shows.html" to "WWE Shows",
        "$mainUrl/13/tv-series-and-shows-hindi.html" to "TV Series and Shows Hindi",
        "$mainUrl/14/kannada-movies.html" to "Kannada Movies",
        "$mainUrl/15/malayalam-movies.html" to "Malayalam Movies",
        "$mainUrl/63/hindi-short-films.html" to "Hindi Short Films",
        "$mainUrl/72/hollywood-tv-shows-and-series.html" to "Hollywood TV Shows And Series",
        "$mainUrl/76/hollywood-hindi-dubbed-tv-series.html" to "Hollywood Hindi Dubbed TV Series",
        "$mainUrl/93/hollywood-series-box-hindi.html" to "Hollywood Series Box Hindi",
        "$mainUrl/102/bhojpuri-movies.html" to "Bhojpuri Movies",
        "$mainUrl/108/korean-movies.html" to "Korean Movies",
        "$mainUrl/165/others-movies.html" to "Others Movies",
        "$mainUrl/211/unofficial-dubbed-movies.html" to "Unofficial Dubbed Movies",
        "$mainUrl/218/hindi-web-series.html" to "Hindi Web Series",
        "$mainUrl/222/hollywood-franchises-and-film-series-hindi-dubbed-movies.html" to "Hollywood Franchises Hindi Dubbed",
        "$mainUrl/243/hot-hindi-web-series.html" to "Hot Hindi Web Series",
        "$mainUrl/276/bangladeshi-movies.html" to "Bangladeshi Movies",
        "$mainUrl/336/anime-series-and-movies.html" to "Anime Series And Movies",
        "$mainUrl/88/hot-web-series.html" to "Latest Hindi Hot Web Series",
        "$mainUrl/189/netflix-series-hindi-dubbed.html" to "New Hindi Dubbed Series",
        "$mainUrl/167/tagalog-movies.html" to "Tagalog Hot Movies",
        "$mainUrl/267/filipino-movies.html" to "Filipino Hot Movies",
        "$mainUrl/296/latest-hindi-short-films-(2024).html" to "New Hindi Short Films",
        "$mainUrl/245/ullu-web-series.html" to "ULLU Web series"
    )

    private fun getBaseUrl(url: String): String {
        return try {
            val uri = java.net.URI(url)
            "${uri.scheme}://${uri.host}"
        } catch (e: Exception) {
            mainUrl
        }
    }

    private fun resolveUrl(rawHref: String, baseUrl: String): String {
        val trimmed = rawHref.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return if (trimmed.startsWith("/")) "$baseUrl$trimmed" else "$baseUrl/$trimmed"
    }

    private fun normalizePosterKey(poster: String): String {
        return poster.substringBefore("?").substringAfterLast("/").lowercase().trim()
    }

    private fun extractPoster(container: Element, baseUrl: String): String? {
        val img = container.selectFirst("img") ?: return null
        val src = img.attr("data-src").ifBlank {
            img.attr("data-original").ifBlank {
                img.attr("srcset").substringBefore(" ").ifBlank {
                    img.attr("src")
                }
            }
        }.trim()
        if (
            src.isBlank() ||
            src.contains("folder.gif", true) ||
            src.contains("blank", true) ||
            src.contains("spacer", true) ||
            src.startsWith("data:", true)
        ) return null
        return resolveUrl(src, baseUrl)
    }

    private fun Element.toMovieCard(baseUrl: String): SearchResponse? {
        val aTag = this.selectFirst("a[href]") ?: return null
        val href = resolveUrl(aTag.attr("href"), baseUrl)
        if (href.isBlank()) return null

        val rawTitle = this.selectFirst("span.moviename")?.text()?.trim()
            ?: this.selectFirst("div.moviename")?.text()?.trim()
            ?: aTag.attr("title").trim().ifBlank { aTag.text().trim() }
        if (rawTitle.isBlank()) return null

        val poster = extractPoster(this, baseUrl) ?: return null
        val isSeries = rawTitle.contains("Season", ignoreCase = true) ||
                rawTitle.contains("Series", ignoreCase = true) ||
                rawTitle.contains("Episode", ignoreCase = true) ||
                href.contains("series", ignoreCase = true)

        val type = if (isSeries) TvType.TvSeries else TvType.Movie
        return newMovieSearchResponse(rawTitle, href, type) {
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
        strictGlobal: Boolean
    ): List<SearchResponse> {
        val localUrls = HashSet<String>()
        val localPosters = HashSet<String>()
        val result = ArrayList<SearchResponse>(items.size)

        for (item in items) {
            val poster = item.posterUrl ?: continue
            val urlKey = item.url.trim().lowercase()
            val posterKey = normalizePosterKey(poster)

            if (!localUrls.add(urlKey)) continue
            if (posterKey.isNotBlank() && !localPosters.add(posterKey)) continue

            if (strictGlobal) {
                if (!globalSeenUrls.add(urlKey)) continue
                if (posterKey.isNotBlank() && !globalSeenPosters.add(posterKey)) continue
            }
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
        val response = try {
            app.get(url)
        } catch (e: Exception) {
            return newHomePageResponse(
                list = HomePageList(request.name, emptyList(), isHorizontalImages = false),
                hasNext = false
            )
        }

        val activeBaseUrl = getBaseUrl(response.url)
        val doc = response.document

        // Sirf actual movie/series cards (div.fl) parse karein — div.tags ko kabhi fallback na banayein
        val rawItems = doc.select("div.fl").mapNotNull { it.toMovieCard(activeBaseUrl) }
        val uniqueItems = deduplicateItems(rawItems, strictGlobal = true).ifEmpty {
            deduplicateItems(rawItems, strictGlobal = false)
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
        val response = try {
            app.get(searchUrl)
        } catch (e: Exception) {
            return emptyList()
        }

        val activeBaseUrl = getBaseUrl(response.url)
        val items = response.document.select("div.fl").mapNotNull { it.toMovieCard(activeBaseUrl) }
        return deduplicateItems(items, strictGlobal = false)
    }

    override suspend fun load(url: String): LoadResponse? {
        val response = app.get(url)
        val activeBaseUrl = getBaseUrl(response.url)
        val document = response.document

        val title = document.selectFirst("div.jatt1 div.moviename")?.text()?.trim()
            ?: document.selectFirst("div.update")?.text()?.trim()
            ?: document.title().substringBefore("Free Download").trim()

        val poster = extractPoster(document.selectFirst("div.space2") ?: document, activeBaseUrl)
            ?: document.selectFirst("img.posterss")?.attr("src")?.let { resolveUrl(it, activeBaseUrl) }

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

        val downloadPageLink = document.selectFirst("div.mast a[href]")?.attr("href")
            ?.let { resolveUrl(it, activeBaseUrl) }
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
        val response = app.get(data)
        val activeBaseUrl = getBaseUrl(response.url)
        val doc = response.document
        val mastLinks = doc.select("div.mast a[href]")
        var foundAny = false

        for (element in mastLinks) {
            val rawHref = element.attr("href").trim()
            if (rawHref.isBlank()) continue
            val href = resolveUrl(rawHref, activeBaseUrl)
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

