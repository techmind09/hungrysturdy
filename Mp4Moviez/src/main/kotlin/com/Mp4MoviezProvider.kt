package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class Mp4MoviezProvider : MainAPI() {
    override var mainUrl = "https://mp4moviez.blog"
    override var name = "Mp4Moviez"
    override var lang = "hi"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val hasQuickSearch = false
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.NSFW
    )

    private val moeUrl = "https://mp4moviez.moe"
    private val seenUrls = ConcurrentHashMap.newKeySet<String>()
    private val seenPosters = ConcurrentHashMap.newKeySet<String>()

    override val mainPage = mainPageOf(
        // mp4moviez.blog (Elementor/WordPress rows)
        "$mainUrl/" to "Latest Movie",
        "$mainUrl/category/bollywood-movies/" to "Bollywood Movies",
        "$mainUrl/category/hollywood-movies/" to "Hollywood Movies",
        "$mainUrl/category/south-indian-movies/" to "South Indian Movies",
        "$mainUrl/category/netflix-series/" to "Netflix Series",
        "$mainUrl/category/web-sereis/" to "Web Series",
        "$mainUrl/category/uncategorized/" to "Uncategorized",

        // mp4moviez.moe (direct catalog rows)
        "$moeUrl/" to "Moe - Latest Updates",
        "$moeUrl/1/bollywood-movies.html" to "Moe - Bollywood Movies",
        "$moeUrl/3/hollywood-hindi-movies.html" to "Moe - Hollywood Hindi Movies",
        "$moeUrl/4/south-indian-hindi-dubbed-movies.html" to "Moe - South Hindi Dubbed",
        "$moeUrl/5/hollywood-english-movies.html" to "Moe - Hollywood English",
        "$moeUrl/6/punjabi-movies.html" to "Moe - Punjabi Movies",
        "$moeUrl/7/tamil-movies.html" to "Moe - Tamil Movies",
        "$moeUrl/8/telugu-movies.html" to "Moe - Telugu Movies",
        "$moeUrl/9/bengali-movies.html" to "Moe - Bengali Movies",
        "$moeUrl/10/gujarati-movies.html" to "Moe - Gujarati Movies",
        "$moeUrl/11/marathi-movies.html" to "Moe - Marathi Movies",
        "$moeUrl/12/wwe-shows.html" to "Moe - WWE Shows",
        "$moeUrl/13/tv-series-and-shows-hindi.html" to "Moe - TV Series Hindi",
        "$moeUrl/14/kannada-movies.html" to "Moe - Kannada Movies",
        "$moeUrl/15/malayalam-movies.html" to "Moe - Malayalam Movies",
        "$moeUrl/63/hindi-short-films.html" to "Moe - Hindi Short Films",
        "$moeUrl/72/hollywood-tv-shows-and-series.html" to "Moe - Hollywood TV Shows",
        "$moeUrl/76/hollywood-hindi-dubbed-tv-series.html" to "Moe - Hollywood Hindi Series",
        "$moeUrl/102/bhojpuri-movies.html" to "Moe - Bhojpuri Movies",
        "$moeUrl/108/korean-movies.html" to "Moe - Korean Movies",
        "$moeUrl/218/hindi-web-series.html" to "Moe - Hindi Web Series",
        "$moeUrl/336/anime-series-and-movies.html" to "Moe - Anime",
        "$moeUrl/88/hot-web-series.html" to "Moe - Hot Web Series",
        "$moeUrl/189/netflix-series-hindi-dubbed.html" to "Moe - Netflix Hindi Series",
        "$moeUrl/245/ullu-web-series.html" to "Moe - ULLU Web Series"
    )

    private fun resolveUrl(raw: String, baseUrl: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return if (trimmed.startsWith("/")) "$baseUrl$trimmed" else "$baseUrl/$trimmed"
    }

    private fun getBaseUrl(url: String): String {
        return try {
            val uri = java.net.URI(url)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            mainUrl
        }
    }

    private fun isMoeUrl(url: String): Boolean {
        return url.contains("mp4moviez.moe", ignoreCase = true) ||
            url.contains("mp4moviez4k.com", ignoreCase = true)
    }

    private fun posterKey(poster: String): String {
        return poster.substringBefore("?").substringAfterLast("/").lowercase().trim()
    }

    private fun extractPoster(container: Element, baseUrl: String): String? {
        val img = container.selectFirst("img") ?: return null
        val src = img.attr("data-src").ifBlank {
            img.attr("data-lazy-src").ifBlank {
                img.attr("data-original").ifBlank {
                    img.attr("src")
                }
            }
        }.trim()
        if (
            src.isBlank() ||
            src.startsWith("data:", true) ||
            src.contains("emoji", true) ||
            src.contains("folder.gif", true) ||
            src.contains("tg.png", true) ||
            src.contains("mp4moviez.png", true)
        ) {
            return null
        }
        return resolveUrl(src, baseUrl)
    }

    private fun toBlogResult(post: Element, baseUrl: String, strictGlobal: Boolean): SearchResponse? {
        val titleLink = post.selectFirst("h4.elementor-post__title a[href]")
            ?: post.selectFirst("a.elementor-post__thumbnail__link[href]")
            ?: post.selectFirst("a[href]")
            ?: return null

        val url = resolveUrl(titleLink.attr("href"), baseUrl)
        if (url.isBlank()) return null

        val title = post.selectFirst("h4.elementor-post__title a")?.text()?.trim()
            ?.ifBlank { post.selectFirst("img")?.attr("alt")?.trim() }
            ?: return null

        val poster = extractPoster(post, baseUrl)

        if (strictGlobal) {
            val urlKey = url.lowercase()
            val pKey = poster?.let(::posterKey).orEmpty()
            if (!seenUrls.add(urlKey)) return null
            if (pKey.isNotBlank() && !seenPosters.add(pKey)) return null
        }

        val classes = "${post.className()} $title $url".lowercase()
        val type = when {
            classes.contains("series") || classes.contains("season") || classes.contains("drama") -> TvType.TvSeries
            classes.contains("18+") || classes.contains("unrated") -> TvType.NSFW
            else -> TvType.Movie
        }

        return newMovieSearchResponse(title, url, type) {
            this.posterUrl = poster
        }
    }

    private fun toMoeResult(card: Element, baseUrl: String, strictGlobal: Boolean): SearchResponse? {
        val aTag = card.selectFirst("a[href]") ?: return null
        val url = resolveUrl(aTag.attr("href"), baseUrl)
        if (url.isBlank()) return null

        val title = card.selectFirst("span.moviename")?.text()?.trim()
            ?: card.selectFirst("div.moviename")?.text()?.trim()
            ?: card.selectFirst("img")?.attr("alt")?.trim()
            ?: aTag.text().trim()
        if (title.isBlank()) return null

        val poster = extractPoster(card, baseUrl)

        if (strictGlobal) {
            val urlKey = url.lowercase()
            val pKey = poster?.let(::posterKey).orEmpty()
            if (!seenUrls.add(urlKey)) return null
            if (pKey.isNotBlank() && !seenPosters.add(pKey)) return null
        }

        val lower = "$title $url".lowercase()
        val type = when {
            lower.contains("season") || lower.contains("series") || lower.contains("episode") -> TvType.TvSeries
            lower.contains("18+") || lower.contains("tagalog") || lower.contains("filipino") || lower.contains("ullu") || lower.contains("vivamax") -> TvType.NSFW
            else -> TvType.Movie
        }

        return newMovieSearchResponse(title, url, type) {
            this.posterUrl = poster
        }
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val isHome = request.data == "$mainUrl/"
        if (page == 1 && isHome) {
            seenUrls.clear()
            seenPosters.clear()
        }

        val isMoe = isMoeUrl(request.data)
        val targetUrl = if (isMoe) {
            if (page == 1) {
                request.data
            } else {
                val clean = request.data.trimEnd('/')
                if (clean == moeUrl) "$moeUrl/page/$page.html"
                else "${clean.removeSuffix(".html")}/page/$page.html"
            }
        } else {
            val base = request.data.trimEnd('/')
            if (page == 1) request.data
            else if (isHome) "$mainUrl/page/$page/"
            else "$base/page/$page/"
        }

        val response = try {
            app.get(targetUrl, allowRedirects = true, timeout = 30)
        } catch (_: Exception) {
            return newHomePageResponse(request.name, emptyList(), hasNext = false)
        }

        val baseUrl = getBaseUrl(response.url)
        val doc = response.document

        val items = if (isMoe) {
            val cards = doc.select("div.fl")
            val strict = cards.mapNotNull { toMoeResult(it, baseUrl, strictGlobal = true) }
                .distinctBy { it.url.lowercase() }
            if (strict.size >= 4) strict
            else cards.mapNotNull { toMoeResult(it, baseUrl, strictGlobal = false) }
                .distinctBy { it.url.lowercase() }
        } else {
            val articles = doc.select("article.elementor-post")
            val strict = articles.mapNotNull { toBlogResult(it, baseUrl, strictGlobal = !isHome) }
                .distinctBy { it.url.lowercase() }
            if (strict.size >= 4 || isHome) strict
            else articles.mapNotNull { toBlogResult(it, baseUrl, strictGlobal = false) }
                .distinctBy { it.url.lowercase() }
        }

        return newHomePageResponse(
            request.name,
            items,
            hasNext = items.size >= 8
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()

        val blogEncoded = URLEncoder.encode(trimmed, "UTF-8")
        val moeEncoded = blogEncoded.replace("+", "%20")

        val blogResults = try {
            val res = app.get("$mainUrl/?s=$blogEncoded", allowRedirects = true, timeout = 30)
            val base = getBaseUrl(res.url)
            res.document.select("article.elementor-post, article.post")
                .mapNotNull { toBlogResult(it, base, strictGlobal = false) }
        } catch (_: Exception) {
            emptyList()
        }

        val moeResults = try {
            val res = app.get("$moeUrl/search/$moeEncoded.html", allowRedirects = true, timeout = 30)
            val base = getBaseUrl(res.url)
            res.document.select("div.fl")
                .mapNotNull { toMoeResult(it, base, strictGlobal = false) }
        } catch (_: Exception) {
            emptyList()
        }

        return (blogResults + moeResults).distinctBy { it.url.lowercase() }
    }

    override suspend fun load(url: String): LoadResponse? {
        val response = app.get(url, allowRedirects = true, timeout = 30)
        val baseUrl = getBaseUrl(response.url)
        val doc = response.document

        if (isMoeUrl(response.url)) {
            val title = doc.selectFirst("div.jatt1 div.moviename")?.text()?.trim()
                ?: doc.selectFirst("div.update")?.text()?.trim()
                ?: doc.title().substringBefore("Free Download").trim()

            val poster = extractPoster(doc.selectFirst("div.space2") ?: doc, baseUrl)
                ?: doc.selectFirst("img.posterss")?.attr("src")?.let { resolveUrl(it, baseUrl) }

            val plot = doc.selectFirst("div.jatt div.description")?.text()?.trim()
            val tags = doc.selectFirst("div.jatt1 div.genre")?.text()?.split(",")
                ?.map { it.trim() }?.filter { it.isNotEmpty() }
            val year = Regex("\\b(19|20)\\d{2}\\b").find(title)?.groupValues?.getOrNull(0)?.toIntOrNull()
            val score = Score.from10(doc.select("div.jatt1 div.duration").text().trim())
            val actors = doc.selectFirst("div.jatt1 div.category")?.text()?.split(",")
                ?.map { it.trim() }?.filter { it.isNotEmpty() }?.map { ActorData(Actor(it)) }

            val episodes = doc.select("a[href*='dl.php'], a[href*='episode']")
                .mapNotNull { a ->
                    val href = resolveUrl(a.attr("href"), baseUrl)
                    val epTitle = a.text().replace(Regex("\\s+"), " ").trim()
                    if (href.isBlank() || epTitle.isBlank()) null
                    else newEpisode(href) { name = epTitle }
                }
                .distinctBy { it.data }

            if (episodes.isNotEmpty()) {
                return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = poster
                    this.plot = plot
                    this.year = year
                    this.tags = tags
                    this.score = score
                    if (!actors.isNullOrEmpty()) this.actors = actors
                }
            }

            val downloadLink = doc.selectFirst("div.mast a[href]")?.attr("href")
                ?.let { resolveUrl(it, baseUrl) } ?: url

            return newMovieLoadResponse(title, url, TvType.Movie, downloadLink) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.score = score
                if (!actors.isNullOrEmpty()) this.actors = actors
            }
        }

        val title = doc.selectFirst("h1.entry-title, h1.elementor-heading-title")?.text()?.trim()
            ?: doc.title().substringBefore(" - ").trim()

        val poster = extractPoster(doc.selectFirst(".elementor-widget-theme-post-featured-image, article") ?: doc, baseUrl)
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content")?.trim()

        val plot = doc.select(".entry-content p, .elementor-widget-theme-post-content p")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
            .take(4)
            .joinToString("\n\n")

        val tags = doc.select("a[rel=tag], .ast-terms-link a")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val year = Regex("\\b(19|20)\\d{2}\\b").find(title)?.groupValues?.getOrNull(0)?.toIntOrNull()

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.tags = tags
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
                    this.referer = moeUrl
                    this.quality = quality
                }
            )
            return true
        }

        val response = try {
            app.get(data, allowRedirects = true, timeout = 30)
        } catch (_: Exception) {
            return false
        }

        val baseUrl = getBaseUrl(response.url)
        val doc = response.document
        var foundAny = false
        val seen = HashSet<String>()

        if (isMoeUrl(response.url)) {
            val linkElements = doc.select("div.mast a[href], a[href*='dl.php'], a[href*='/drive/']")
            for (element in linkElements) {
                val href = resolveUrl(element.attr("href"), baseUrl)
                if (href.isBlank() || !seen.add(href.lowercase())) continue
                val label = element.text().trim()

                when {
                    href.contains("/drive/", ignoreCase = true) -> {
                        if (extractDriveLinks(href, label, callback)) foundAny = true
                    }
                    href.contains("dl.php", ignoreCase = true) -> {
                        val quality = getQualityFromLink(href, label)
                        val qLabel = if (quality > 0) "${quality}p" else label.ifBlank { "Direct" }
                        callback.invoke(
                            newExtractorLink(
                                source = name,
                                name = "$name [$qLabel]",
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
                        if (loadExtractor(href, data, subtitleCallback, callback)) foundAny = true
                    }
                }
            }
            return foundAny
        }

        val candidates = doc.select("iframe[src], video source[src], a[href]")
        for (el in candidates) {
            val raw = if (el.tagName() == "a") el.attr("href") else el.attr("src")
            val full = resolveUrl(raw, baseUrl)
            if (full.isBlank() || !seen.add(full.lowercase())) continue
            if (full.contains("mp4moviez.blog", true) || full.contains("wpastra.com", true)) continue

            if (full.endsWith(".m3u8", true) || full.endsWith(".mp4", true)) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = name,
                        url = full,
                        type = if (full.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = data
                        this.quality = Qualities.Unknown.value
                    }
                )
                foundAny = true
            } else if (el.tagName() == "iframe") {
                if (loadExtractor(full, data, subtitleCallback, callback)) {
                    foundAny = true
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
            val pageDoc = app.get(driveUrl, referer = moeUrl).document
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
                    .replace(Regex("\\s+"), " ")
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
        } catch (_: Exception) {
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

