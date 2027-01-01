package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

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

    override val mainPage = mainPageOf(
        // Core & Trending
        "$mainUrl/" to "Trending",
        "$mainUrl/latest-updates.html" to "Latest Updates",
        "$mainUrl/popular.html" to "Popular",
        "$mainUrl/coming-soon.html" to "Coming Soon",

        // Movie Industries & Dubbed
        "$mainUrl/1/bollywood-movies.html" to "Bollywood Movies",
        "$mainUrl/3/hollywood-hindi-movies.html" to "Hollywood Hindi Dubbed",
        "$mainUrl/4/south-indian-hindi-dubbed-movies.html" to "South Hindi Dubbed",
        "$mainUrl/5/hollywood-movies.html" to "Hollywood Movies",
        "$mainUrl/6/punjabi-movies.html" to "Punjabi Movies",
        "$mainUrl/7/bhojpuri-movies.html" to "Bhojpuri Movies",
        "$mainUrl/8/gujarati-movies.html" to "Gujarati Movies",
        "$mainUrl/9/bengali-movies.html" to "Bengali Movies",
        "$mainUrl/10/tamil-movies.html" to "Tamil Movies",
        "$mainUrl/11/marathi-movies.html" to "Marathi Movies",
        "$mainUrl/12/telugu-movies.html" to "Telugu Movies",
        "$mainUrl/13/malayalam-movies.html" to "Malayalam Movies",
        "$mainUrl/14/kannada-movies.html" to "Kannada Movies",

        // Web Series, TV & Anime
        "$mainUrl/218/hindi-web-series.html" to "Hindi Web Series",
        "$mainUrl/76/hollywood-hindi-dubbed-tv-series.html" to "Hollywood Hindi Series",
        "$mainUrl/336/anime-series-and-movies.html" to "Anime",
        "$mainUrl/337/korean-drama-hindi-dubbed.html" to "K-Drama Hindi Dubbed",
        "$mainUrl/338/turkish-series-hindi-dubbed.html" to "Turkish Series",
        "$mainUrl/339/reality-tv-shows.html" to "Reality & TV Shows",
        "$mainUrl/340/bigg-boss-hindi.html" to "Bigg Boss Hindi",
        "$mainUrl/341/bigg-boss-kannada.html" to "Bigg Boss Kannada",
        "$mainUrl/342/bigg-boss-tamil.html" to "Bigg Boss Tamil",
        "$mainUrl/343/bigg-boss-telugu.html" to "Bigg Boss Telugu",
        "$mainUrl/344/bigg-boss-malayalam.html" to "Bigg Boss Malayalam",

        // OTT Platforms
        "$mainUrl/ott/netflix.html" to "OTT - Netflix",
        "$mainUrl/ott/amazon-prime-video.html" to "OTT - Amazon Prime Video",
        "$mainUrl/ott/jiohotstar.html" to "OTT - JioHotstar",
        "$mainUrl/ott/disney-plus.html" to "OTT - Disney+",
        "$mainUrl/ott/zee5.html" to "OTT - Zee5",
        "$mainUrl/ott/sonyliv.html" to "OTT - SonyLIV",
        "$mainUrl/ott/jiocinema.html" to "OTT - JioCinema",
        "$mainUrl/ott/mx-player.html" to "OTT - MX Player",
        "$mainUrl/ott/ullu.html" to "OTT - Ullu",
        "$mainUrl/ott/altbalaji.html" to "OTT - ALTBalaji",
        "$mainUrl/ott/hoichoi.html" to "OTT - Hoichoi",
        "$mainUrl/ott/aha.html" to "OTT - Aha",
        "$mainUrl/ott/sun-nxt.html" to "OTT - Sun NXT",
        "$mainUrl/ott/apple-tv-plus.html" to "OTT - Apple TV+",
        "$mainUrl/ott/hulu.html" to "OTT - Hulu",
        "$mainUrl/ott/max.html" to "OTT - Max",
        "$mainUrl/ott/paramount-plus.html" to "OTT - Paramount+",
        "$mainUrl/ott/peacock.html" to "OTT - Peacock",

        // Genres
        "$mainUrl/genre/action.html" to "Genre - Action",
        "$mainUrl/genre/adventure.html" to "Genre - Adventure",
        "$mainUrl/genre/comedy.html" to "Genre - Comedy",
        "$mainUrl/genre/crime.html" to "Genre - Crime",
        "$mainUrl/genre/drama.html" to "Genre - Drama",
        "$mainUrl/genre/family.html" to "Genre - Family",
        "$mainUrl/genre/fantasy.html" to "Genre - Fantasy",
        "$mainUrl/genre/horror.html" to "Genre - Horror",
        "$mainUrl/genre/mystery.html" to "Genre - Mystery",
        "$mainUrl/genre/romance.html" to "Genre - Romance",
        "$mainUrl/genre/sci-fi.html" to "Genre - Sci-Fi",
        "$mainUrl/genre/thriller.html" to "Genre - Thriller",
        "$mainUrl/genre/war-politics.html" to "Genre - War & Politics",
        "$mainUrl/genre/kids.html" to "Genre - Kids",
        "$mainUrl/genre/documentary.html" to "Genre - Documentary",

        // Countries & Quality
        "$mainUrl/country/india.html" to "Country - India",
        "$mainUrl/country/united-states.html" to "Country - United States",
        "$mainUrl/country/south-korea.html" to "Country - South Korea",
        "$mainUrl/country/japan.html" to "Country - Japan",
        "$mainUrl/country/united-kingdom.html" to "Country - United Kingdom",
        "$mainUrl/quality/4k-uhd.html" to "Quality - 4K UHD",
        "$mainUrl/quality/1080p.html" to "Quality - 1080p",
        "$mainUrl/quality/720p.html" to "Quality - 720p"
    )

    private fun getBaseUrl(url: String): String {
        return try {
            val uri = java.net.URI(url)
            "${uri.scheme}://${uri.host}"
        } catch (e: Exception) {
            mainUrl
        }
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val aTag = this.selectFirst("a") ?: return null
        val href = fixUrl(aTag.attr("href"))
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
            src.takeIf { it.isNotBlank() }?.let { fixUrl(it) }
        }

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

    private suspend fun fetchCategoryItems(url: String, fallbackTitle: String): List<SearchResponse> {
        val doc = try {
            app.get(url).document
        } catch (e: Exception) {
            return emptyList()
        }

        val selectors = listOf("div.fl", "div.movie-item", "article.item", "div.thumb", "ul.movies li")
        for (selector in selectors) {
            val parsed = doc.select(selector).mapNotNull { it.toSearchResult() }
            if (parsed.isNotEmpty()) return parsed
        }

        // Fallback search endpoint for OTT / genre / country slugs that return 404 or empty grids
        val slug = url.substringAfterLast("/").removeSuffix(".html")
            .replace("-", " ")
            .removePrefix("bigg boss ")
        if (slug.isNotBlank() && !url.endsWith("/")) {
            return search(slug).take(24)
        }
        return emptyList()
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = buildPageUrl(request.data, page)
        val items = fetchCategoryItems(url, request.name)

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = items,
                isHorizontalImages = false
            ),
            hasNext = items.isNotEmpty()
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

        return document.select("div.fl").mapNotNull { it.toSearchResult() }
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
            ?.map { Actor(it) }

        val downloadPageLink = document.selectFirst("div.mast a[href]")?.attr("href")?.let { fixUrl(it) }
            ?: url

        return newMovieLoadResponse(title, url, TvType.Movie, downloadPageLink) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.tags = tags
            this.score = score
            if (!actors.isNullOrEmpty()) {
                addActors(actors)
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
