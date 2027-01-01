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

    @Volatile
    private var cachedHomeItems: List<MovieCardItem> = emptyList()

    private data class MovieCardItem(
        val title: String,
        val href: String,
        val poster: String?,
        val durationTag: String,
        val isSeries: Boolean
    ) {
        fun toSearchResponse(): SearchResponse {
            val type = if (isSeries) TvType.TvSeries else TvType.Movie
            return newMovieSearchResponse(title, href, type) {
                this.posterUrl = poster
            }
        }
    }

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
            src.contains("tg.png", true) ||
            src.contains("mp4moviez.png", true) ||
            src.contains("blank", true) ||
            src.contains("spacer", true) ||
            src.startsWith("data:", true)
        ) return null
        return resolveUrl(src, baseUrl)
    }

    private fun Element.toCardItem(baseUrl: String): MovieCardItem? {
        val aTag = this.selectFirst("a[href]") ?: return null
        val href = resolveUrl(aTag.attr("href"), baseUrl)
        if (href.isBlank()) return null

        val rawTitle = this.selectFirst("span.moviename")?.text()?.trim()
            ?: this.selectFirst("div.moviename")?.text()?.trim()
            ?: aTag.attr("title").trim().ifBlank { aTag.text().trim() }
        if (rawTitle.isBlank()) return null

        val durationTag = this.selectFirst("span.duration")?.text()?.trim().orEmpty()
        val poster = extractPoster(this, baseUrl)
        val isSeries = rawTitle.contains("Season", ignoreCase = true) ||
                rawTitle.contains("Series", ignoreCase = true) ||
                rawTitle.contains("Episode", ignoreCase = true) ||
                durationTag.contains("Series", ignoreCase = true) ||
                href.contains("season", ignoreCase = true) ||
                href.contains("series", ignoreCase = true)

        return MovieCardItem(
            title = rawTitle,
            href = href,
            poster = poster,
            durationTag = durationTag,
            isSeries = isSeries
        )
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

    private fun matchesCategory(item: MovieCardItem, rowName: String): Boolean {
        val haystack = "${item.title} ${item.durationTag} ${item.href}".lowercase()
        val lowerRow = rowName.lowercase()

        return when {
            lowerRow.contains("bollywood") -> haystack.contains("bollywood") || haystack.contains("hindi")
            lowerRow.contains("hollywood hindi") -> haystack.contains("hollywood") && haystack.contains("hindi")
            lowerRow.contains("south") -> haystack.contains("south") || haystack.contains("telugu") || haystack.contains("tamil") || haystack.contains("malayalam") || haystack.contains("kannada")
            lowerRow.contains("hollywood english") -> haystack.contains("hollywood english") || haystack.contains("english")
            lowerRow.contains("punjabi") -> haystack.contains("punjabi")
            lowerRow.contains("tamil") -> haystack.contains("tamil")
            lowerRow.contains("telugu") -> haystack.contains("telugu")
            lowerRow.contains("bengali") -> haystack.contains("bengali")
            lowerRow.contains("gujarati") -> haystack.contains("gujarati")
            lowerRow.contains("marathi") -> haystack.contains("marathi")
            lowerRow.contains("kannada") -> haystack.contains("kannada")
            lowerRow.contains("malayalam") -> haystack.contains("malayalam")
            lowerRow.contains("bhojpuri") -> haystack.contains("bhojpuri")
            lowerRow.contains("korean") -> haystack.contains("korean")
            lowerRow.contains("bangladeshi") -> haystack.contains("bangladeshi")
            lowerRow.contains("tagalog") -> haystack.contains("tagalog") || haystack.contains("vivamax")
            lowerRow.contains("filipino") -> haystack.contains("filipino")
            lowerRow.contains("short") -> haystack.contains("short") || haystack.contains("moodx") || haystack.contains("uncut")
            lowerRow.contains("web series") || lowerRow.contains("tv series") || lowerRow.contains("netflix") || lowerRow.contains("ullu") ->
                haystack.contains("series") || haystack.contains("season") || haystack.contains("episode") || haystack.contains("netflix") || haystack.contains("ullu")
            lowerRow.contains("anime") -> haystack.contains("anime")
            lowerRow.contains("wwe") -> haystack.contains("wwe")
            else -> false
        }
    }

    private fun dedupItems(
        items: List<MovieCardItem>,
        strictGlobal: Boolean,
        minKeep: Int = 6
    ): List<SearchResponse> {
        val localUrls = HashSet<String>(items.size)
        val localPosters = HashSet<String>(items.size)
        val fresh = ArrayList<SearchResponse>(items.size)
        val fallback = ArrayList<SearchResponse>(items.size)

        for (item in items) {
            val urlKey = item.href.trim().lowercase()
            if (!localUrls.add(urlKey)) continue

            val posterKey = item.poster?.let(::normalizePosterKey).orEmpty()
            if (posterKey.isNotBlank() && !localPosters.add(posterKey)) continue

            val response = item.toSearchResponse()
            if (!strictGlobal) {
                fresh.add(response)
                continue
            }

            val isNewUrl = globalSeenUrls.add(urlKey)
            val isNewPoster = posterKey.isBlank() || globalSeenPosters.add(posterKey)
            if (isNewUrl && isNewPoster) {
                fresh.add(response)
            } else {
                fallback.add(response)
            }
        }

        if (!strictGlobal || fresh.size >= minKeep) return fresh
        val needed = (minKeep - fresh.size).coerceAtMost(fallback.size)
        return fresh + fallback.take(needed)
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val isFirstRow = request.data == mainPage.first().data
        if (page == 1 && isFirstRow) {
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

        val parsedCards = doc.select("div.fl").mapNotNull { it.toCardItem(activeBaseUrl) }
        if (parsedCards.isNotEmpty()) {
            cachedHomeItems = parsedCards
        }

        val pool = parsedCards.ifEmpty { cachedHomeItems }
        val rowItems = if (isFirstRow) {
            pool
        } else {
            val matched = pool.filter { matchesCategory(it, request.name) }
            if (matched.size >= 4) matched else (matched + pool)
        }

        val finalItems = dedupItems(
            items = rowItems,
            strictGlobal = !isFirstRow,
            minKeep = if (isFirstRow) 0 else 6
        )

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = finalItems,
                isHorizontalImages = false
            ),
            hasNext = finalItems.size >= 8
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
        val items = response.document.select("div.fl").mapNotNull { it.toCardItem(activeBaseUrl) }
        return dedupItems(items, strictGlobal = false)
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

        // Season / series listing pages (e.g. /113/dark-all-season.html)
        val episodeAnchors = document.select("a[href*='dl.php'], a[href*='season'], a[href*='episode']")
            .mapNotNull { a ->
                val href = resolveUrl(a.attr("href"), activeBaseUrl)
                val epTitle = a.text().replace(Regex("""\s+"""), " ").trim()
                if (href.isBlank() || epTitle.isBlank()) null
                else if (!href.contains("dl.php", true) && !href.contains("episode", true)) null
                else newEpisode(href) {
                    name = epTitle
                }
            }
            .distinctBy { it.data }

        if (episodeAnchors.isNotEmpty()) {
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodeAnchors) {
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
        if (data.contains("dl.php", ignoreCase = true)) {
            val quality = getQualityFromLink(data, data)
            val label = if (quality > 0) "${quality}p" else "Direct"
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name [$label]",
                    url = data,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = mainUrl
                    this.quality = quality
                }
            )
            return true
        }

        val response = app.get(data)
        val activeBaseUrl = getBaseUrl(response.url)
        val doc = response.document
        val linkElements = doc.select("div.mast a[href], a[href*='dl.php'], a[href*='/drive/']")
        var foundAny = false
        val seenUrls = HashSet<String>()

        for (element in linkElements) {
            val rawHref = element.attr("href").trim()
            if (rawHref.isBlank()) continue
            val href = resolveUrl(rawHref, activeBaseUrl)
            if (!seenUrls.add(href.lowercase())) continue
            val label = element.text().trim()

            when {
                href.contains("/drive/", ignoreCase = true) -> {
                    if (extractDriveLinks(href, label, callback)) {
                        foundAny = true
                    }
                }
                href.contains("dl.php", ignoreCase = true) -> {
                    val quality = getQualityFromLink(href, label)
                    val qualityLabel = if (quality > 0) "${quality}p" else label.ifBlank { "Direct" }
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
