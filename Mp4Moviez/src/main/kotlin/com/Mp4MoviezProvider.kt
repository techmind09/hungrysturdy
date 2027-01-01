package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.util.concurrent.atomic.AtomicBoolean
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

    private val knownHosts = listOf(
        "gofile.io",
        "voe.sx",
        "brittanytotalunder.com",
        "megaup.net",
        "links4mad.online",
        "hubcloud",
        "gdflix",
        "pixeldrain",
        "streamtape",
        "dood",
        "mixdrop",
        "filelions",
        "streamwish"
    )

    private fun isTargetHost(url: String): Boolean =
        knownHosts.any { url.contains(it, ignoreCase = true) }

    private fun cleanUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.startsWith("javascript:", true) || trimmed == "#") return null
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

    private fun extractCandidateUrls(doc: Document): List<String> {
        val urls = LinkedHashSet<String>()

        doc.select("a[href], iframe[src], source[src], [data-href], [data-url]").forEach { el ->
            val raw = when {
                el.hasAttr("href") -> el.attr("href")
                el.hasAttr("src") -> el.attr("src")
                el.hasAttr("data-href") -> el.attr("data-href")
                else -> el.attr("data-url")
            }
            cleanUrl(raw)?.let { urls.add(it) }
        }

        // Fallback: catch JS open/location URLs inside buttons/scripts
        val html = doc.html()
        Regex("""https?://[^\s"'<>()]+""")
            .findAll(html)
            .map { it.value.trimEnd('\\', ',', ';') }
            .filter { isTargetHost(it) }
            .forEach { urls.add(it) }

        return urls.toList()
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

        val hostLinks = extractCandidateUrls(doc)
            .filter { isTargetHost(it) || it.contains("download", ignoreCase = true) }
            .distinct()

        val payload = if (hostLinks.isNotEmpty()) {
            (listOf(cleanTarget) + hostLinks).distinct().joinToString("||")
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

        val expanded = LinkedHashSet<String>()
        val intermediatePages = rawLinks.filter { link ->
            link.startsWith(mainUrl, ignoreCase = true) ||
                link.contains("links4mad.online", ignoreCase = true)
        }

        // 1st hop + 2nd hop (for shorteners/redirect pages)
        val queue = ArrayDeque<Pair<String, Int>>()
        intermediatePages.forEach { queue.add(it to 0) }
        val visitedPages = HashSet<String>()

        while (queue.isNotEmpty()) {
            val (pageUrl, depth) = queue.removeFirst()
            if (depth > 2 || !visitedPages.add(pageUrl)) continue

            val res = runCatching { app.get(pageUrl, headers = headers) }.getOrNull() ?: continue
            if (!res.isSuccessful) continue

            for (candidate in extractCandidateUrls(res.document)) {
                if (isTargetHost(candidate)) {
                    expanded.add(candidate)
                    if (candidate.contains("links4mad.online", ignoreCase = true) && depth < 2) {
                        queue.add(candidate to depth + 1)
                    }
                }
            }
        }

        rawLinks.filterNot { it.startsWith(mainUrl, ignoreCase = true) }.forEach { expanded.add(it) }
        val targets = expanded.toList()
        if (targets.isEmpty()) return false

        val foundAny = AtomicBoolean(false)

        targets.amap { rawLink ->
            try {
                when {
                    rawLink.contains("gofile.io", ignoreCase = true) -> {
                        GofileExtractor().getUrl(rawLink, mainUrl, subtitleCallback) {
                            foundAny.set(true)
                            callback(it)
                        }
                    }
                    rawLink.contains("voe.sx", ignoreCase = true) ||
                        rawLink.contains("brittanytotalunder.com", ignoreCase = true) -> {
                        VoeExtractor().getUrl(rawLink, mainUrl, subtitleCallback) {
                            foundAny.set(true)
                            callback(it)
                        }
                    }
                    rawLink.contains("megaup.net", ignoreCase = true) -> {
                        MegaUpExtractor().getUrl(rawLink, mainUrl, subtitleCallback) {
                            foundAny.set(true)
                            callback(it)
                        }
                    }
                    else -> {
                        loadExtractor(rawLink, mainUrl, subtitleCallback) {
                            foundAny.set(true)
                            callback(it)
                        }
                    }
                }
            } catch (_: Exception) {
                // Keep resolving remaining mirrors
            }
        }

        return foundAny.get()
    }
}

