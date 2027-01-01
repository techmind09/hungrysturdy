package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Document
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

    @Volatile
    private var cachedDiscoveredPages: List<Pair<String, String>>? = null

    private val baseCategories = listOf(
        "$mainUrl/" to "Trending",
        "$mainUrl/1/bollywood-movies.html" to "Bollywood Movies",
        "$mainUrl/3/hollywood-hindi-movies.html" to "Hollywood Hindi Dubbed",
        "$mainUrl/4/south-indian-hindi-dubbed-movies.html" to "South Hindi Dubbed",
        "$mainUrl/5/hollywood-movies.html" to "Hollywood Movies",
        "$mainUrl/6/punjabi-movies.html" to "Punjabi Movies",
        "$mainUrl/7/bhojpuri-movies.html" to "Bhojpuri Movies",
        "$mainUrl/9/bengali-movies.html" to "Bengali Movies",
        "$mainUrl/10/tamil-movies.html" to "Tamil Movies",
        "$mainUrl/11/marathi-movies.html" to "Marathi Movies",
        "$mainUrl/12/telugu-movies.html" to "Telugu Movies",
        "$mainUrl/13/malayalam-movies.html" to "Malayalam Movies",
        "$mainUrl/14/kannada-movies.html" to "Kannada Movies",
        "$mainUrl/218/hindi-web-series.html" to "Hindi Web Series",
        "$mainUrl/76/hollywood-hindi-dubbed-tv-series.html" to "Hollywood Hindi Series",
        "$mainUrl/336/anime-series-and-movies.html" to "Anime",
        "$mainUrl/340/bigg-boss-hindi.html" to "Bigg Boss Hindi",
        "$mainUrl/341/bigg-boss-kannada.html" to "Bigg Boss Kannada",
        "$mainUrl/342/bigg-boss-tamil.html" to "Bigg Boss Tamil",
        "$mainUrl/343/bigg-boss-telugu.html" to "Bigg Boss Telugu",
        "$mainUrl/344/bigg-boss-malayalam.html" to "Bigg Boss Malayalam"
    )

    override val mainPage = mainPageOf(*baseCategories.toTypedArray())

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

    private fun Element.toSearchResult(): SearchResponse? {
        val aTag = this.selectFirst("a") ?: return null
        val href = fixUrl(aTag.attr("href")).trim()
        val rawTitle = this.selectFirst("span.moviename")?.text()?.trim()
            ?: this.selectFirst("div.moviename")?.text()?.trim()
            ?: this.selectFirst("h2, h3, .title")?.text()?.trim()
            ?: aTag.attr("title").trim().ifBlank { aTag.text().trim() }
        if (rawTitle.isBlank() || href.isBlank()) return null

        val poster = this.selectFirst("img")?.let { img ->
            val src = img.attr("data-src").ifBlank {
                img.attr("data-original").ifBlank {
                    img.attr("srcset").substringBefore(" ").ifBlank {
                        img.attr("src")
                    }
                }
            }
            src.trim().takeIf { it.isNotBlank() && !it.contains("blank", true) && !it.contains("spacer", true) }
                ?.let { fixUrl(it) }
        } ?: return null

        val isSeries = rawTitle.contains("Season", ignoreCase = true) ||
                rawTitle.contains("Series", ignoreCase = true) ||
                rawTitle.contains("Episode", ignoreCase = true) ||
                rawTitle.contains("Ep ", ignoreCase = true) ||
                href.contains("series", ignoreCase = true)

        val type = if (isSeries) TvType.TvSeries else TvType.Movie

        return newMovieSearchResponse(rawTitle, href, type) {
            this.posterUrl = poster
        }
    }

    private fun discoverCategoriesAndGenres(homeDoc: Document): List<Pair<String, String>> {
        val discovered = LinkedHashMap<String, String>()
        discovered["$mainUrl/"] = "Trending"

        for (pair in baseCategories) {
            discovered[pair.first] = pair.second
        }

        val navLinks = homeDoc.select("nav a[href], header a[href], div.menu a[href], div.cat a[href], div.genres a[href], ul.menu a[href], a[href*='/genre/'], a[href*='/ott/'], a[href*='/category/']")
        for (a in navLinks) {
            val href = fixUrl(a.attr("href")).trim()
            val text = a.text().replace(Regex("""\s+"""), " ").trim()
            if (href.isBlank() || text.isBlank() || text.length > 40) continue
            if (href.contains("login", true) || href.contains("dmca", true) || href.contains("contact", true) || href.contains("search", true)) continue

            val isCategoryLike = href.endsWith(".html") && (
                href.contains("/genre/", true) ||
                    href.contains("/ott/", true) ||
                    href.contains("/category/", true) ||
                    text.contains("movie", true) ||
                    text.contains("series", true) ||
                    text.contains("anime", true) ||
                    text.contains("ott", true) ||
                    text.contains("action", true) ||
                    text.contains("comedy", true) ||
                    text.contains("horror", true) ||
                    text.contains("thriller", true) ||
                    text.contains("drama", true) ||
                    text.contains("romance", true) ||
                    text.contains("sci-fi", true) ||
                    text.contains("netflix", true) ||
                    text.contains("prime", true) ||
                    text.contains("hotstar", true) ||
                    text.contains("zee5", true) ||
                    text.contains("sonyliv", true)
                )

            if (isCategoryLike && !discovered.containsKey(href)) {
                val label = when {
                    href.contains("/ott/", true) && !text.startsWith("OTT", true) -> "OTT - $text"
                    href.contains("/genre/", true) && !text.startsWith("Genre", true) -> "Genre - $text"
                    else -> text
                }
                discovered[href] = label
            }
        }

        return discovered.entries.map { it.key to it.value }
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

    private fun deduplicateItems(items: List<SearchResponse>, strictGlobal: Boolean): List<SearchResponse> {
        val localUrls = HashSet<String>()
        val localPosters = HashSet<String>()
        val result = ArrayList<SearchResponse>(items.size)

        for (item in items) {
            val poster = item.posterUrl ?: continue
            val posterKey = normalizePosterKey(poster)
            val urlKey = item.url.trim().lowercase()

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

    private suspend fun fetchCategoryItems(url: String, page: Int): List<SearchResponse> {
        val doc = try {
            app.get(url).document
        } catch (e: Exception) {
            return emptyList()
        }

        if (page == 1 && cachedDiscoveredPages == null) {
            cachedDiscoveredPages = discoverCategoriesAndGenres(doc)
        }

        val selectors = listOf("div.fl", "div.movie-item", "article.item", "div.thumb", "ul.movies li")
        var rawItems: List<SearchResponse> = emptyList()
        for (selector in selectors) {
            val parsed = doc.select(selector).mapNotNull { it.toSearchResult() }
            if (parsed.isNotEmpty()) {
                rawItems = parsed
                break
            }
        }

        if (rawItems.isEmpty()) return emptyList()

        // First try strict global deduplication so posters don't repeat across rows
        val uniqueGlobal = deduplicateItems(rawItems, strictGlobal = true)
        if (uniqueGlobal.isNotEmpty()) return uniqueGlobal

        // Fallback to row-level deduplication only if every poster was already seen globally
        return deduplicateItems(rawItems, strictGlobal = false)
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        if (page == 1 && request.data == "$mainUrl/") {
            globalSeenUrls.clear()
            globalSeenPosters.clear()
        }

        val targetUrl = buildPageUrl(request.data, page)
        val items = fetchCategoryItems(targetUrl, page)

        // If a discovered/optional row has no available items on page 1, try resolving from cached live pages
        val resolvedItems = if (items.isNotEmpty()) {
            items
        } else if (page == 1 && request.data != "$mainUrl/") {
            val fallbackMatch = cachedDiscoveredPages
                ?.firstOrNull { it.second.equals(request.name, ignoreCase = true) && it.first != request.data }
            if (fallbackMatch != null) {
                fetchCategoryItems(fallbackMatch.first, page)
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = resolvedItems,
                isHorizontalImages = false
            ),
            hasNext = resolvedItems.size >= 8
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

        val items = document.select("div.fl").mapNotNull { it.toSearchResult() }
        return deduplicateItems(items, strictGlobal = false)
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document

        val title = document.selectFirst("div.jatt1 div.moviename")?.text()?.trim()
            ?: document.selectFirst("div.update")?.text()?.trim()
            ?: document.title().substringBefore("Free Download").trim()

        val poster = document.selectFirst("div.space2 img.posterss")?.attr("src")?.let { fixUrl(it) }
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

