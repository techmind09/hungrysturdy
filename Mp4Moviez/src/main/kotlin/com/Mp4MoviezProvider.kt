package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class Mp4MoviezProvider : MainAPI() {
    override var mainUrl = "https://www.mp4moviez.capital"
    override var name = "Mp4Moviez"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.NSFW
    )

    override val mainPage = mainPageOf(
        "$mainUrl/cat/bollywood-movies.html" to "Bollywood Movies",
        "$mainUrl/cat/hollywood-movies.html" to "Hollywood Movies",
        "$mainUrl/cat/telugu-movies.html" to "Telugu Movies",
        "$mainUrl/cat/tamil-movies.html" to "Tamil Movies",
        "$mainUrl/cat/south-indian-movies.html" to "South Indian Movies",
        "$mainUrl/cat/web-series.html" to "Web Series",
        "$mainUrl/cat/hindi-web-series.html" to "Hindi Web Series",
        "$mainUrl/cat/korean-drama.html" to "Korean Drama",
        "$mainUrl/cat/18-movies.html" to "18+ Movies",
        "$mainUrl/cat/hot-hindi-web-series.html" to "Hot Hindi Web Series"
    )

    private val headers = mapOf(
        "User-Agent" to USER_AGENT,
        "Referer" to "$mainUrl/"
    )

    private fun cleanUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> fixUrl(trimmed)
        }
    }

    private fun inferType(urlOrTitle: String, categoryName: String = ""): TvType {
        val hay = "$urlOrTitle $categoryName".lowercase()
        return when {
            hay.contains("18+") || hay.contains("/18-movies") || hay.contains("hot-hindi") -> TvType.NSFW
            hay.contains("series") || hay.contains("drama") || hay.contains("season") || hay.contains("ep-") -> TvType.TvSeries
            else -> TvType.Movie
        }
    }

    private fun extractCards(doc: Document, categoryName: String): List<SearchResponse> {
        val containers = listOf(
            "div.fl",
            "div.movie-box",
            "div.thumb-box",
            "div.item",
            "article"
        )

        var elements: List<Element> = emptyList()
        for (selector in containers) {
            val found = doc.select(selector)
            if (found.isNotEmpty()) {
                elements = found
                break
            }
        }

        val seenUrls = HashSet<String>()
        return elements.mapNotNull { el ->
            val linkEl = el.selectFirst("a[href]") ?: return@mapNotNull null
            val href = cleanUrl(linkEl.attr("href")) ?: return@mapNotNull null
            if (href == mainUrl || href.endsWith("/") || !seenUrls.add(href)) return@mapNotNull null

            val imgEl = el.selectFirst("img")
            val rawPoster = imgEl?.attr("data-src")?.ifBlank { null }
                ?: imgEl?.attr("data-lazy-src")?.ifBlank { null }
                ?: imgEl?.attr("src")
            val poster = cleanUrl(rawPoster)

            val rawTitle = imgEl?.attr("alt")?.ifBlank { null }
                ?: linkEl.attr("title")?.ifBlank { null }
                ?: el.selectFirst(".title, .name, h2, h3")?.text()?.ifBlank { null }
                ?: linkEl.text()
            val title = rawTitle.trim()
            if (title.isBlank()) return@mapNotNull null

            val tvType = inferType(href, categoryName)
            newMovieSearchResponse(title, href, tvType) {
                this.posterUrl = poster
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = request.data.trimEnd('/')
        val pageUrls = if (page == 1) {
            listOf(base)
        } else {
            listOf("$base?page=$page", "$base/page/$page")
        }

        var items: List<SearchResponse> = emptyList()
        for (target in pageUrls) {
            val res = app.get(target, headers = headers)
            if (!res.isSuccessful) continue
            val parsed = extractCards(res.document, request.name)
            if (parsed.isNotEmpty()) {
                items = parsed
                break
            }
        }

        // Fallback to homepage sections if a category URL returns 404/empty
        if (items.isEmpty() && page == 1) {
            val homeDoc = app.get(mainUrl, headers = headers).document
            items = extractCards(homeDoc, request.name).take(12)
        }

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = items.size >= 10
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val candidates = listOf(
            "$mainUrl/search/$encoded.html",
            "$mainUrl/?s=$encoded"
        )
        for (url in candidates) {
            val res = app.get(url, headers = headers)
            if (!res.isSuccessful) continue
            val results = extractCards(res.document, query)
            if (results.isNotEmpty()) return results
        }
        return emptyList()
    }

    override suspend fun load(url: String): LoadResponse {
        val cleanTarget = cleanUrl(url) ?: throw ErrorLoadingException("Invalid URL")
        val res = app.get(cleanTarget, headers = headers)
        if (!res.isSuccessful) {
            throw ErrorLoadingException("Failed to load page (${res.code})")
        }
        val doc = res.document

        val slugTitle = cleanTarget.substringAfterLast("/")
            .substringBeforeLast(".")
            .replace("-", " ")
            .replace("_", " ")
            .trim()
            .ifBlank { "Unknown" }

        val title = doc.selectFirst("h1, h2.title, .movie-title, meta[property=og:title]")
            ?.let { el -> if (el.tagName() == "meta") el.attr("content") else el.text() }
            ?.trim()
            ?.ifBlank { null }
            ?: slugTitle

        val poster = cleanUrl(
            doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?: doc.selectFirst("img.poster, div.thumb img, .movie-poster img")?.let {
                    it.attr("data-src").ifBlank { it.attr("src") }
                }
        )

        val plot = doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?: doc.selectFirst("div.description, p.plot, .synopsis, .storyline")?.text()
            ?.trim()

        val hostLinks = doc.select("a[href]")
            .mapNotNull { cleanUrl(it.attr("href")) }
            .filter { link ->
                link.contains("gofile.io", ignoreCase = true) ||
                    link.contains("voe.sx", ignoreCase = true) ||
                    link.contains("brittanytotalunder.com", ignoreCase = true) ||
                    link.contains("megaup.net", ignoreCase = true) ||
                    link.contains("links4mad.online", ignoreCase = true) ||
                    link.contains("hubcloud", ignoreCase = true) ||
                    link.contains("gdflix", ignoreCase = true)
            }
            .distinct()

        // Always pass at least the page URL so loadLinks can scrape/resolve if direct hosts aren't on the page
        val payload = if (hostLinks.isNotEmpty()) {
            hostLinks.joinToString("||")
        } else {
            cleanTarget
        }

        val tvType = inferType(cleanTarget, title)
        return newMovieLoadResponse(title, cleanTarget, tvType, payload) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val rawLinks = data.split("||").map { it.trim() }.filter { it.isNotBlank() }
        if (rawLinks.isEmpty()) return false

        val expandedLinks = ArrayList<String>()
        for (link in rawLinks) {
            if (link.startsWith(mainUrl, ignoreCase = true)) {
                val doc = app.get(link, headers = headers).document
                doc.select("a[href], iframe[src]")
                    .mapNotNull { el ->
                        val attr = if (el.hasAttr("href")) el.attr("href") else el.attr("src")
                        cleanUrl(attr)
                    }
                    .filter { candidate ->
                        candidate.contains("gofile.io", ignoreCase = true) ||
                            candidate.contains("voe.sx", ignoreCase = true) ||
                            candidate.contains("brittanytotalunder.com", ignoreCase = true) ||
                            candidate.contains("megaup.net", ignoreCase = true) ||
                            candidate.contains("links4mad.online", ignoreCase = true)
                    }
                    .forEach { expandedLinks.add(it) }
            } else {
                expandedLinks.add(link)
            }
        }

        val targets = (if (expandedLinks.isNotEmpty()) expandedLinks else rawLinks).distinct()
        var foundAny = false

        targets.amap { rawLink ->
            try {
                when {
                    rawLink.contains("gofile.io", ignoreCase = true) -> {
                        GofileExtractor().getUrl(rawLink, mainUrl, subtitleCallback) {
                            foundAny = true
                            callback(it)
                        }
                    }
                    rawLink.contains("voe.sx", ignoreCase = true) ||
                        rawLink.contains("brittanytotalunder.com", ignoreCase = true) -> {
                        VoeExtractor().getUrl(rawLink, mainUrl, subtitleCallback) {
                            foundAny = true
                            callback(it)
                        }
                    }
                    rawLink.contains("megaup.net", ignoreCase = true) -> {
                        MegaUpExtractor().getUrl(rawLink, mainUrl, subtitleCallback) {
                            foundAny = true
                            callback(it)
                        }
                    }
                    else -> {
                        loadExtractor(rawLink, mainUrl, subtitleCallback) {
                            foundAny = true
                            callback(it)
                        }
                    }
                }
            } catch (_: Exception) {
                // Keep resolving remaining mirrors
            }
        }

        return foundAny
    }
}

