package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class AllMoviesHubProvider : MainAPI() {
    override var mainUrl = "https://allmovies.cam"
    override var name = "AllMoviesHub"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama
    )

    private val fallbackDomains = listOf(
        "https://allmovies.cam",
        "https://allmovieshub.support"
    )

    override val mainPage = mainPageOf(
        "$mainUrl/page/" to "Latest Updates",
        "$mainUrl/bollywood-movies/page/" to "Bollywood Movies",
        "$mainUrl/hollywood-hindi-movies/page/" to "Hollywood Hindi Dubbed",
        "$mainUrl/south-hindi-dubbed/page/" to "South Hindi Dubbed",
        "$mainUrl/dual-audio-movies/page/" to "Dual Audio Movies",
        "$mainUrl/dual-audio-series/page/" to "Dual Audio Series",
        "$mainUrl/netflix/page/" to "Netflix",
        "$mainUrl/amazon-prime/page/" to "Amazon Prime",
        "$mainUrl/jiohotstar/page/" to "JioHotstar",
        "$mainUrl/zee5/page/" to "ZEE5",
        "$mainUrl/sonyliv/page/" to "SonyLIV",
        "$mainUrl/mx-player/page/" to "MX Player",
        "$mainUrl/korean-drama-hindi/page/" to "K-Drama Hindi",
        "$mainUrl/chinese-drama-hindi/page/" to "C-Drama Hindi",
        "$mainUrl/animation-movies/page/" to "Animation Movies",
        "$mainUrl/1080p/page/" to "1080p Movies",
        "$mainUrl/720p/page/" to "720p Movies",
        "$mainUrl/480p/page/" to "480p Movies",
        "$mainUrl/complete-season/page/" to "Complete Season",
        "$mainUrl/movies-collection/page/" to "Movies Collection"
    )

    private fun resolveUrl(base: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (trimmed.startsWith("//")) return "https:$trimmed"
        val cleanBase = base.trimEnd('/')
        return if (trimmed.startsWith("/")) "$cleanBase$trimmed" else "$cleanBase/$trimmed"
    }

    private suspend fun getWithFallback(url: String, referer: String? = null): String? {
        val primary = runCatching {
            app.get(url, referer = referer ?: mainUrl, timeout = 25).text
        }.getOrNull()
        if (!primary.isNullOrBlank()) return primary

        val path = url.removePrefix(mainUrl)
        for (domain in fallbackDomains) {
            if (domain == mainUrl) continue
            val res = runCatching {
                app.get("$domain$path", referer = domain, timeout = 25).text
            }.getOrNull()
            if (!res.isNullOrBlank()) {
                mainUrl = domain
                return res
            }
        }
        return null
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val targetUrl = if (page <= 1) {
            request.data.removeSuffix("page/")
        } else {
            "${request.data}$page/"
        }

        val html = getWithFallback(targetUrl, mainUrl)
            ?: return newHomePageResponse(HomePageList(request.name, emptyList()), hasNext = false)

        val doc = Jsoup.parse(html, targetUrl)
        val items = doc.select("div.blog-items article.post-item, article.post-item")
            .mapNotNull { it.toSearchResult(targetUrl) }
            .distinctBy { it.url }

        val hasNext = doc.selectFirst("div.wp-pagenavi a:matches(^${page + 1}$), div.wp-pagenavi a.next") != null

        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    private fun Element.toSearchResult(baseUrl: String): SearchResponse? {
        val linkEl = selectFirst("h3.entry-title a, h2.entry-title a, a.blog-img") ?: return null
        val rawHref = linkEl.attr("href").trim()
        if (rawHref.isBlank()) return null
        val href = resolveUrl(baseUrl, rawHref)

        val rawTitle = attr("data-title").ifBlank {
            linkEl.attr("title").ifBlank { linkEl.text() }
        }.trim()
        if (rawTitle.isBlank()) return null

        val title = rawTitle
            .replace(Regex("""^Download\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(480p|720p|1080p|2160p|4K).*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        val posterUrl = selectFirst("img.featured-image, img.xfieldimage, img")?.let { img ->
            val src = img.attr("data-src").ifBlank {
                img.attr("data-lazy-src").ifBlank { img.attr("src") }
            }
            if (src.isBlank()) null else resolveUrl(baseUrl, src)
        }

        val qualityText = selectFirst("div.poster-quality")?.text()?.trim().orEmpty()
        val quality = getQualityFromString(
            when {
                qualityText.contains("4K", true) -> "4K"
                qualityText.contains("Blu-Ray", true) || qualityText.contains("Bluray", true) -> "Bluray"
                qualityText.contains("WEB-DL", true) -> "WebDL"
                qualityText.contains("WEBRIP", true) -> "WebRip"
                qualityText.contains("HDTC", true) -> "HDTC"
                qualityText.contains("CAM", true) -> "Cam"
                else -> rawTitle
            }
        )

        val isSeries = rawTitle.contains("Season", true) ||
            rawTitle.contains("Series", true) ||
            rawTitle.contains("EP-", true) ||
            rawTitle.contains("Episode", true) ||
            rawTitle.contains("Complete Season", true)

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.quality = quality
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.quality = quality
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/index.php?do=search&subaction=search&titleonly=3&story=${query.replace(" ", "+")}"
        val html = getWithFallback(searchUrl, mainUrl) ?: return emptyList()
        val doc = Jsoup.parse(html, searchUrl)
        return doc.select("div.blog-items article.post-item, article.post-item")
            .mapNotNull { it.toSearchResult(searchUrl) }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val pageUrl = resolveUrl(mainUrl, url)
        val html = getWithFallback(pageUrl, mainUrl) ?: return null
        val doc = Jsoup.parse(html, pageUrl)

        val rawTitle = doc.selectFirst("h1.entry-title, h1, meta[property=og:title]")?.let {
            if (it.tagName() == "meta") it.attr("content") else it.text()
        }?.trim().orEmpty()
        if (rawTitle.isBlank()) return null

        val title = rawTitle
            .replace(Regex("""^Download\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+(480p|720p|1080p|2160p|4K).*$""", RegexOption.IGNORE_CASE), "")
            .trim()

        val poster = (doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?: doc.selectFirst("img.featured-image, img.xfieldimage, .entry-content img")?.attr("src"))
            ?.takeIf { it.isNotBlank() }
            ?.let { resolveUrl(pageUrl, it) }

        val plot = doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?: doc.select("div.entry-content p")
                .map { it.text().trim() }
                .firstOrNull { it.length > 40 }

        val year = Regex("""\b(19|20)\d{2}\b""").find(rawTitle)?.value?.toIntOrNull()

        val tags = doc.select("#metatag a, .entry-categories a, a[rel=tag]")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val contentLinks = doc.select("div.entry-content a[href], .dwd-button[href], a.button[href]")
            .mapNotNull { el ->
                val href = el.attr("data-bd-href").ifBlank { el.attr("href") }.trim()
                if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript:")) return@mapNotNull null
                if (href.contains("telegram", true) || href.contains("t.me", true)) return@mapNotNull null
                val full = resolveUrl(pageUrl, href)
                val label = el.text().trim().ifBlank { "Server" }
                label to full
            }
            .distinctBy { it.second }

        val isSeries = rawTitle.contains("Season", true) ||
            rawTitle.contains("Series", true) ||
            rawTitle.contains("EP-", true) ||
            rawTitle.contains("Episode", true)

        val recommendations = doc.select("article.post-item")
            .mapNotNull { it.toSearchResult(pageUrl) }
            .filter { it.url != pageUrl }
            .distinctBy { it.url }

        val serializedData = contentLinks.joinToString("||") { (label, link) ->
            "$label::$link"
        }

        return if (isSeries) {
            val episodes = contentLinks.mapIndexed { idx, (label, link) ->
                newEpisode(link) {
                    this.name = label
                    this.episode = idx + 1
                }
            }
            newTvSeriesLoadResponse(title, pageUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(title, pageUrl, TvType.Movie, serializedData.ifBlank { pageUrl }) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val entries = if (data.contains("::")) {
            data.split("||").mapNotNull { pair ->
                val parts = pair.split("::", limit = 2)
                if (parts.size == 2) parts[0] to parts[1] else null
            }
        } else {
            listOf("Download" to data)
        }

        if (entries.isEmpty()) return false

        entries.amap { (label, rawUrl) ->
            val link = resolveUrl(mainUrl, rawUrl)
            when {
                link.contains("bollydrive", ignoreCase = true) -> {
                    val bdHtml = runCatching { app.get(link, referer = mainUrl).text }.getOrNull()
                        ?: return@amap
                    val bdDoc = Jsoup.parse(bdHtml, link)
                    val mirrorLinks = bdDoc.select("a[href]")
                        .mapNotNull { a ->
                            val rawMirror = a.attr("href").trim()
                            if (rawMirror.isBlank()) return@mapNotNull null
                            val href = resolveUrl(link, rawMirror)
                            val mirrorName = a.text().trim().ifBlank { label }
                            mirrorName to href
                        }
                        .filter { (_, href) ->
                            href.contains("xcloud", true) ||
                                href.contains("filepress", true) ||
                                href.contains("filebee", true) ||
                                href.contains("gdflix", true) ||
                                href.contains("gofile", true) ||
                                href.contains("pixeldrain", true)
                        }
                        .distinctBy { it.second }

                    mirrorLinks.amap { (mirrorName, mirrorUrl) ->
                        dispatchExtractor(mirrorUrl, link, mirrorName, subtitleCallback, callback)
                    }
                }
                else -> dispatchExtractor(link, mainUrl, label, subtitleCallback, callback)
            }
        }

        return true
    }

    private suspend fun dispatchExtractor(
        mirrorUrl: String,
        referer: String,
        mirrorName: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        when {
            mirrorUrl.contains("xcloud", ignoreCase = true) ->
                XCloudExtractor().getUrl(mirrorUrl, referer, subtitleCallback, callback)
            mirrorUrl.contains("filepress", ignoreCase = true) || mirrorUrl.contains("filebee", ignoreCase = true) ->
                FilePressExtractor().getUrl(mirrorUrl, referer, subtitleCallback, callback)
            mirrorUrl.contains("gdflix", ignoreCase = true) ->
                GDFlixExtractor().getUrl(mirrorUrl, referer, subtitleCallback, callback)
            else -> {
                val collected = mutableListOf<ExtractorLink>()
                loadExtractor(mirrorUrl, referer, subtitleCallback) { ext ->
                    collected.add(ext)
                }
                for (ext in collected) {
                    callback(
                        newExtractorLink(
                            source = ext.source,
                            name = "${ext.name} •$mirrorName",
                            url = ext.url,
                            type = ext.type
                        ) {
                            this.referer = ext.referer
                            this.quality = ext.quality
                            this.headers = ext.headers
                            this.extractorData = ext.extractorData
                        }
                    )
                }
            }
        }
    }
}

