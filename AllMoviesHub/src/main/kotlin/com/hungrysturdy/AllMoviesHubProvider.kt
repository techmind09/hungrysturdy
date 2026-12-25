package com.hungrysturdy

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI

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

    private fun originOf(url: String): String = runCatching {
        val uri = URI(url)
        if (!uri.host.isNullOrBlank()) "${uri.scheme ?: "https"}://${uri.host}" else mainUrl
    }.getOrDefault(mainUrl).trimEnd('/')

    private fun normalizeUrl(url: String): String =
        url.trim().replace(Regex("(?<!:)//+"), "/")

    private fun resolveUrl(base: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return normalizeUrl(trimmed)
        if (trimmed.startsWith("//")) return normalizeUrl("https:$trimmed")
        val cleanBase = base.trimEnd('/')
        val combined = if (trimmed.startsWith("/")) "${originOf(cleanBase)}$trimmed" else "$cleanBase/$trimmed"
        return normalizeUrl(combined)
    }

    private fun decodeBase64Url(input: String): String? = runCatching {
        val normalized = input.replace('-', '+').replace('_', '/')
        val padLen = (4 - normalized.length % 4) % 4
        val padded = normalized + "=".repeat(padLen)
        val bytes = Base64.decode(padded, Base64.DEFAULT)
        val decoded = String(bytes, Charsets.UTF_8).trim()
        if (decoded.startsWith("http://") || decoded.startsWith("https://")) normalizeUrl(decoded) else null
    }.getOrNull()

    private fun resolveAssetUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (trimmed.contains("no_image", ignoreCase = true)) return null

        if (trimmed.contains("wpmerge-img.php", ignoreCase = true)) {
            val uParam = Regex("""[?&]u=([^&]+)""").find(trimmed)?.groupValues?.getOrNull(1)
            if (!uParam.isNullOrBlank()) {
                decodeBase64Url(uParam)?.let { return it }
            }
            return if (trimmed.startsWith("/")) "${originOf(mainUrl)}$trimmed" else resolveUrl(mainUrl, trimmed)
        }

        return if (trimmed.startsWith("/")) "${originOf(mainUrl)}$trimmed" else resolveUrl(mainUrl, trimmed)
    }

    private suspend fun getWithFallback(url: String, referer: String? = null): String? {
        val primary = runCatching {
            app.get(url, referer = referer ?: mainUrl, timeout = 25).text
        }.getOrNull()
        if (!primary.isNullOrBlank()) return primary

        val path = runCatching {
            val uri = URI(url)
            uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")
        }.getOrDefault(url.removePrefix(mainUrl))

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
            .mapNotNull { it.toSearchResult(mainUrl) }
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
            resolveAssetUrl(src)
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

        val isSeries = href.contains("/series/", true) ||
            rawTitle.contains("Season", true) ||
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
            .mapNotNull { it.toSearchResult(mainUrl) }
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

        val poster = resolveAssetUrl(
            doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?: doc.selectFirst("img.featured-image, img.xfieldimage, .entry-content img")?.let { img ->
                    img.attr("data-src").ifBlank { img.attr("data-lazy-src").ifBlank { img.attr("src") } }
                }
        )

        val plot = doc.select("div.entry-content p, .entry-content p")
            .map { it.text().trim() }
            .firstOrNull { p ->
                p.length in 45..420 &&
                    !p.startsWith("download ", ignoreCase = true) &&
                    !p.contains("1080p", ignoreCase = true) &&
                    !p.contains("480p", ignoreCase = true)
            } ?: doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()

        val year = Regex("""\b(19|20)\d{2}\b""").find(rawTitle)?.value?.toIntOrNull()

        val tags = doc.select("#metatag a, .entry-categories a, a[rel=tag]")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && !it.startsWith("download ", ignoreCase = true) }
            .distinct()

        val contentLinks = doc.select("div.entry-content a[href], .dwd-button[href], a.button[href]")
            .mapNotNull { el ->
                val href = el.attr("data-bd-href").ifBlank { el.attr("href") }.trim()
                if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript:")) return@mapNotNull null
                val lower = href.lowercase()
                if (
                    lower.contains("telegram") ||
                    lower.contains("t.me") ||
                    lower.contains("instagram") ||
                    lower.contains("youtube")
                ) {
                    return@mapNotNull null
                }
                val full = resolveUrl(mainUrl, href)
                val label = el.text().trim().ifBlank { "Server" }
                label to full
            }
            .distinctBy { it.second }

        val isSeries = pageUrl.contains("/series/", true) ||
            rawTitle.contains("Season", true) ||
            rawTitle.contains("Series", true) ||
            rawTitle.contains("EP-", true) ||
            rawTitle.contains("Episode", true)

        val recommendations = doc.select("article.post-item")
            .mapNotNull { it.toSearchResult(mainUrl) }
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

    private fun isDirectStream(url: String): Boolean {
        val u = url.lowercase()
        return u.contains(".mp4") ||
            u.contains(".mkv") ||
            u.contains(".webm") ||
            u.contains(".m3u8") ||
            u.contains("workers.dev") ||
            u.contains("googleusercontent.com") ||
            u.contains("r2.dev")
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

        var emittedAny = false
        val safeCallback: (ExtractorLink) -> Unit = { link ->
            val u = link.url.lowercase()
            if (!u.endsWith(".html") && !u.endsWith(".htm") && !u.endsWith(".php")) {
                emittedAny = true
                callback(link)
            }
        }

        entries.amap { (label, rawUrl) ->
            val link = resolveUrl(mainUrl, rawUrl)
            runCatching {
                when {
                    link.contains("bollydrive", ignoreCase = true) ->
                        extractFromBollyDrive(link, mainUrl, label, subtitleCallback, safeCallback)
                    else ->
                        dispatchExtractor(link, mainUrl, label, subtitleCallback, safeCallback)
                }
            }
        }

        return emittedAny
    }

    private suspend fun extractFromBollyDrive(
        bdUrl: String,
        referer: String,
        label: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val bdHtml = runCatching { app.get(bdUrl, referer = referer, timeout = 25).text }.getOrNull() ?: return
        val bdDoc = Jsoup.parse(bdHtml, bdUrl)

        bdDoc.select("a[href*='workers.dev'], a[href*='.mkv'], a[href*='.mp4']").forEach { el ->
            val href = normalizeUrl(el.attr("href"))
            if (href.startsWith("http")) {
                val btnText = el.text().trim().ifBlank { "Cloud Resume" }
                callback(
                    newExtractorLink(
                        source = name,
                        name = "$name • $btnText",
                        url = href,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = bdUrl
                        this.quality = Qualities.P1080.value
                    }
                )
            }
        }

        bdDoc.select("button[data-dv]").forEach { btn ->
            val dvUrl = btn.attr("data-dv").trim()
            if (dvUrl.startsWith("http")) {
                callback(
                    newExtractorLink(
                        source = name,
                        name = "$name • Server 10Gbps",
                        url = dvUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = bdUrl
                        this.quality = Qualities.P1080.value
                    }
                )
            }
        }

        val mirrorLinks = bdDoc.select("a[href]")
            .mapNotNull { a ->
                val rawHref = a.attr("href").trim()
                if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:")) return@mapNotNull null
                val full = resolveUrl(bdUrl, rawHref)
                val u = full.lowercase()
                val supported = u.contains("xcloud") ||
                    u.contains("filepress") ||
                    u.contains("filebee") ||
                    u.contains("gdflix") ||
                    u.contains("gofile.io") ||
                    u.contains("/redirect/") ||
                    u.contains("/stream_")
                if (!supported) return@mapNotNull null
                val mirrorName = a.text().trim().ifBlank { label }
                mirrorName to full
            }
            .distinctBy { it.second }

        mirrorLinks.take(10).amap { (mirrorName, mirrorUrl) ->
            runCatching {
                dispatchExtractor(mirrorUrl, bdUrl, mirrorName, subtitleCallback, callback)
            }
        }
    }

    private suspend fun dispatchExtractor(
        mirrorUrl: String,
        referer: String,
        mirrorName: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val cleanUrl = normalizeUrl(mirrorUrl)
        when {
            cleanUrl.contains("xcloud", ignoreCase = true) ->
                XCloudExtractor().getUrl(cleanUrl, referer, subtitleCallback, callback)
            cleanUrl.contains("filepress", ignoreCase = true) || cleanUrl.contains("filebee", ignoreCase = true) ->
                FilePressExtractor().getUrl(cleanUrl, referer, subtitleCallback, callback)
            cleanUrl.contains("gdflix", ignoreCase = true) ->
                GDFlixExtractor().getUrl(cleanUrl, referer, subtitleCallback, callback)
            isDirectStream(cleanUrl) ->
                callback(
                    newExtractorLink(
                        source = name,
                        name = "$name • $mirrorName",
                        url = cleanUrl,
                        type = if (cleanUrl.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = referer
                        this.quality = Qualities.Unknown.value
                    }
                )
            else -> {
                if (cleanUrl.contains("gamovideo", ignoreCase = true)) return
                val collected = mutableListOf<ExtractorLink>()
                runCatching {
                    loadExtractor(cleanUrl, referer, subtitleCallback) { ext ->
                        collected.add(ext)
                    }
                }
                for (ext in collected) {
                    callback(
                        newExtractorLink(
                            source = ext.source,
                            name = "${ext.name} • $mirrorName",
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

