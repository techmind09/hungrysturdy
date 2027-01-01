package com.hungrysturdy

import android.net.Uri
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.concurrent.ConcurrentHashMap

class PrmoviesProvider : MainAPI() {
    override var mainUrl = "https://prmovies.moe"
    override var name = "Prmovies"
    override val hasMainPage = true
    override var lang = "en"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private val mirrorDomains = listOf(
        "https://prmovies.moe",
        "https://prmovies.mba",
        "https://prmovies.style",
        "https://prmovies.com.cv",
        "https://prmovies.kids",
        "https://prmovies.coupons",
        "https://prmovies.com"
    )

    private val userAgent =
        "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.6367.82 Mobile Safari/537.36"

    private val browserHeaders = mapOf(
        "User-Agent" to userAgent,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    private val cfMutexMap = ConcurrentHashMap<String, Mutex>()
    private val cfKillerMap = ConcurrentHashMap<String, CloudflareKiller>()

    private fun mutexFor(url: String): Mutex =
        cfMutexMap.getOrPut(try { Uri.parse(url).host ?: mainUrl } catch (_: Exception) { mainUrl }) { Mutex() }

    private fun killerFor(url: String): CloudflareKiller =
        cfKillerMap.getOrPut(try { Uri.parse(url).host ?: mainUrl } catch (_: Exception) { mainUrl }) { CloudflareKiller() }

    private fun isCloudflarePage(response: NiceResponse): Boolean {
        if (response.code in listOf(403, 503)) return true
        val body = response.text
        return body.contains("Just a moment...", ignoreCase = true) ||
            body.contains("cdn-cgi/challenge-platform", ignoreCase = true)
    }

    private fun normalizeUrl(raw: String?, baseUrl: String): String? {
        val trimmed = raw?.trim()?.replace("\\/", "/")?.takeIf { it.isNotBlank() } ?: return null
        return when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> fixUrlNull(trimmed) ?: run {
                try {
                    Uri.parse(baseUrl).buildUpon().encodedPath(trimmed.removePrefix("/")).build().toString()
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    override val mainPage
        get() = listOf(
            MainPageData("Latest", "$mainUrl/"),
            MainPageData("Trending", "$mainUrl/genre/top-rated/"),
            MainPageData("New Movies", "$mainUrl/release-year/2026/"),
            MainPageData("Hollywood Dubbed", "$mainUrl/genre/hollywood-dubbed/"),
            MainPageData("South Dubbed", "$mainUrl/genre/south-special/"),
            MainPageData("Unofficial Hindi Dubbed", "https://hhdmovies.forum/genre/unofficial-dubbed/"),
            MainPageData("Bollywood (2026)", "$mainUrl/account/?ptype=post&tax_category%5B0%5D=bollywood&tax_release-year=2026&wpas=1"),
            MainPageData("Bollywood (2025)", "$mainUrl/account/?ptype=post&tax_category%5B0%5D=bollywood&tax_release-year=2025&wpas=1"),
            MainPageData("Bollywood (2024)", "$mainUrl/account/?ptype=post&tax_category%5B0%5D=bollywood&tax_release-year=2024&wpas=1"),
            MainPageData("Hollywood (2026)", "$mainUrl/account/?ptype=post&tax_category%5B0%5D=hollywood&tax_release-year=2026&wpas=1"),
            MainPageData("Hollywood (2025)", "$mainUrl/account/?ptype=post&tax_category%5B0%5D=hollywood&tax_release-year=2025&wpas=1"),
            MainPageData("Hollywood (2024)", "$mainUrl/account/?ptype=post&tax_category%5B0%5D=hollywood&tax_release-year=2024&wpas=1"),
            MainPageData("English Series", "$mainUrl/series/"),
            MainPageData("Netflix", "$mainUrl/director/netflix/"),
            MainPageData("Amazon Prime", "$mainUrl/director/amazon-prime/"),
            MainPageData("Altbalaji", "$mainUrl/director/altbalaji/"),
            MainPageData("Zee5", "$mainUrl/director/zee5/"),
            MainPageData("Voot", "$mainUrl/director/voot-originals/"),
            MainPageData("Mx Player", "$mainUrl/director/mx-player/"),
            MainPageData("Hotstar", "$mainUrl/director/hotstar/"),
            MainPageData("Viu", "$mainUrl/director/viu-originals/"),
            MainPageData("Sony Liv", "$mainUrl/director/sonyliv-original/")
        )

    private suspend fun fetchSingleUrl(targetUrl: String, referer: String? = null): NiceResponse? {
        return try {
            val response = app.get(targetUrl, headers = browserHeaders, referer = referer)
            val resolved = if (!isCloudflarePage(response)) {
                response
            } else {
                mutexFor(targetUrl).withLock {
                    val cfKiller = killerFor(targetUrl)
                    val retryResponse = app.get(
                        targetUrl,
                        headers = browserHeaders,
                        interceptor = cfKiller,
                        referer = referer
                    )
                    if (isCloudflarePage(retryResponse)) {
                        cfKiller.savedCookies.clear()
                        app.get(
                            targetUrl,
                            headers = browserHeaders,
                            interceptor = cfKiller,
                            referer = referer
                        )
                    } else {
                        retryResponse
                    }
                }
            }
            if (resolved.code in 200..299 && !isCloudflarePage(resolved)) resolved else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun getPage(url: String, referer: String? = null): NiceResponse? {
        val matchedDomain = mirrorDomains.firstOrNull { url.startsWith(it, ignoreCase = true) }
            ?: return fetchSingleUrl(url, referer)

        val candidates = (listOf(mainUrl.trimEnd('/')) + mirrorDomains).distinct()
        for (domain in candidates) {
            val candidateUrl = domain + url.substring(matchedDomain.length)
            val response = fetchSingleUrl(candidateUrl, referer)
            if (response != null) {
                if (mainUrl != domain) mainUrl = domain
                return response
            }
        }
        return null
    }

    private fun extractItems(html: String): List<SearchResponse> {
        val doc = Jsoup.parse(html)
        val items = mutableListOf<SearchResponse>()
        for (card in doc.select(".ml-item")) {
            val a = card.selectFirst("a.ml-mask") ?: continue
            val url = normalizeUrl(a.attr("href"), mainUrl) ?: continue
            val title = (
                a.attr("oldtitle").ifBlank { null }
                    ?: a.attr("title").ifBlank { null }
                    ?: card.selectFirst(".mli-info h2")?.text()
                    ?: card.selectFirst("img.mli-thumb")?.attr("alt")
                )?.trim().orEmpty()
            if (title.isBlank()) continue

            val thumb = card.selectFirst("img.mli-thumb")
            val poster = normalizeUrl(
                thumb?.attr("data-original")?.ifBlank { null } ?: thumb?.attr("src"),
                mainUrl
            ).orEmpty()

            val isSeries = url.contains("/series/", true) ||
                Regex("""(?i)\bseason\s*\d|\bepisode\s*\d|\bs\d{1,2}\b""").containsMatchIn(title)

            val response = if (isSeries) {
                newTvSeriesSearchResponse(title, url, TvType.TvSeries) {
                    this.posterUrl = poster
                }
            } else {
                newMovieSearchResponse(title, url, TvType.Movie) {
                    this.posterUrl = poster
                }
            }
            items.add(response)
        }
        return items
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val pageUrl = if (page <= 1) {
            request.data
        } else if (request.data.endsWith("/")) {
            "${request.data}page/$page/"
        } else {
            "${request.data}/page/$page/"
        }
        val html = getPage(pageUrl)?.text ?: return newHomePageResponse(emptyList(), hasNext = false)
        val items = extractItems(html)
        return newHomePageResponse(listOf(HomePageList(request.name, items)), hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = Uri.encode(query.trim())
        val html = getPage("$mainUrl/?s=$encoded")?.text ?: return emptyList()
        return extractItems(html)
    }

    override suspend fun load(url: String): LoadResponse {
        val html = getPage(url)?.text ?: throw ErrorLoadingException("Failed to load page")
        val doc = Jsoup.parse(html)

        val title = doc.selectFirst("h3[itemprop=name]")?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?: "Unknown"

        val poster = normalizeUrl(
            doc.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }
                ?: doc.selectFirst("div.mvic-thumb")?.attr("style")?.let { style ->
                    Regex("""url\(['"]?([^'")]+)['"]?\)""").find(style)?.groupValues?.get(1)
                },
            url
        ).orEmpty()

        val plot = doc.selectFirst("p.f-desc")?.text()?.trim().orEmpty()
        val year = doc.select("a[href*=/release-year/]").firstOrNull()?.text()?.trim()
            ?.let { Regex("""(\d{4})""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
            ?: Regex("""\b(19|20)\d{2}\b""").find(title)?.groupValues?.get(0)?.toIntOrNull()
        val tags = doc.select(".mvici-left a[href*=/genre/]").mapNotNull { it.text().trim().ifBlank { null } }
        val duration = doc.selectFirst(".mvici-right span[itemprop=duration]")?.text()?.trim()
            ?.let { Regex("""(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }

        if (url.contains("/series/", true)) {
            val episodes = mutableListOf<Episode>()
            for (tvseason in doc.select("#seasons .tvseason")) {
                val seasonTitle = tvseason.selectFirst(".les-title strong")?.text() ?: "Season 1"
                val season = Regex("""(?i)\bseason\s*(\d+)""").find(seasonTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                for (a in tvseason.select(".les-content a[href]")) {
                    val href = normalizeUrl(a.attr("href"), url) ?: continue
                    val label = a.text().trim()
                    val epNum = Regex("""(?i)\bepisode\s*[-:]?\s*(\d+)""").find(label)?.groupValues?.get(1)?.toIntOrNull()
                    episodes.add(
                        newEpisode(href) {
                            this.name = label
                            this.season = season
                            this.episode = epNum ?: 0
                        }
                    )
                }
            }
            if (episodes.isNotEmpty()) {
                return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = poster
                    this.plot = plot
                    this.year = year
                    this.tags = tags
                    this.duration = duration
                }
            }
        }

        val isSeries = Regex("""(?i)\bseason\s*\d|\bepisode\s*\d|\bs\d{1,2}\b""").containsMatchIn(title)
        if (isSeries) {
            val episodes = listOf(
                newEpisode(url) {
                    this.name = title
                    this.season = 1
                    this.episode = 1
                }
            )
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.duration = duration
            }
        }

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
            this.year = year
            this.tags = tags
            this.duration = duration
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var emitted = false
        val safeCallback: suspend (ExtractorLink) -> Unit = { link ->
            emitted = true
            callback(link)
        }

        return try {
            val pageUrl = data.substringBefore("#")
            val response = getPage(pageUrl) ?: return false
            val html = response.text
            val doc = Jsoup.parse(html)

            val fromDom = if (pageUrl.contains("/episode/", true)) {
                resolveEpisodePage(doc, pageUrl, subtitleCallback, safeCallback)
            } else {
                resolvePagePlayer(doc, pageUrl, subtitleCallback, safeCallback)
            }

            if (!fromDom && !emitted) {
                emitDirectMediaFromText(html, pageUrl, "Prmovies", safeCallback)
            }

            emitted
        } catch (e: Exception) {
            e.printStackTrace()
            emitted
        }
    }

    private suspend fun resolvePagePlayer(
        doc: Element,
        pageUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        var found = false

        val tabLabels = mutableMapOf<String, String>()
        for (li in doc.select(".player_nav .idTabs li")) {
            val anchor = li.selectFirst("a[href^=#]") ?: continue
            val tabId = anchor.attr("href").removePrefix("#").trim()
            if (tabId.isBlank()) continue
            val server = li.selectFirst(".les-title strong")?.text()?.trim().orEmpty()
            val qual = anchor.text().trim().ifBlank {
                li.selectFirst(".les-content")?.text()?.trim().orEmpty()
            }
            val label = listOf(server, qual).filter { it.isNotBlank() }.joinToString(" • ")
            if (label.isNotBlank()) tabLabels[tabId] = label
        }

        val downloadElements = doc.select(
            "#list-downloads a[href], #list-dl a[href], [id='lnk list-downloads'] a[href]"
        )
        val downloadMeta = mutableMapOf<String, String>()
        for (a in downloadElements) {
            val href = normalizeUrl(a.attr("href"), pageUrl) ?: continue
            val lang = a.selectFirst(".lang_tit")?.text()?.trim()?.takeIf { it.isNotBlank() }
            val qual = a.select(".lnk-dl").map { it.text().trim() }
                .firstOrNull { it.contains("p", true) || it.contains("4k", true) }
            val meta = listOfNotNull(lang, qual).joinToString(" • ")
            if (meta.isNotBlank()) {
                downloadMeta[normalizeMediaKey(href)] = meta
            }
        }

        val seenKeys = LinkedHashSet<String>()

        for (iframe in doc.select("#player2 iframe, #content-embed iframe, div.movieplay iframe, .player-box iframe, iframe")) {
            val rawSrc = iframe.attr("src").ifBlank { null }
                ?: iframe.attr("data-src").ifBlank { null }
                ?: iframe.attr("data-lazy-src").ifBlank { null }
            val src = normalizeUrl(rawSrc, pageUrl) ?: continue
            if (src.contains("googleads", true) || src.contains("doubleclick", true)) continue

            val key = normalizeMediaKey(src)
            if (!seenKeys.add(key)) continue

            val tabId = iframe.parents().firstOrNull { it.id().startsWith("tab") }?.id()
            val label = listOfNotNull(tabLabels[tabId], downloadMeta[key])
                .distinct()
                .joinToString(" | ")
                .ifBlank { "Prmovies" }
            val quality = parseQuality(label)

            if (resolveEmbedUrl(src, pageUrl, label, quality, subtitleCallback, callback)) {
                found = true
            }
        }

        for (a in downloadElements) {
            val href = normalizeUrl(a.attr("href"), pageUrl) ?: continue
            val key = normalizeMediaKey(href)
            if (!seenKeys.add(key)) continue

            val label = downloadMeta[key]?.let { "$it • Download" } ?: "Prmovies • Download"
            val quality = parseQuality(label)
            if (resolveEmbedUrl(href, pageUrl, label, quality, subtitleCallback, callback)) {
                found = true
            }
        }

        return found
    }

    private suspend fun resolveEpisodePage(
        doc: Element,
        pageUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val seenKeys = LinkedHashSet<String>()

        for (iframe in doc.select("#player2 iframe, #content-embed iframe, div.movieplay iframe, iframe")) {
            val rawSrc = iframe.attr("src").ifBlank { null }
                ?: iframe.attr("data-src").ifBlank { null }
                ?: iframe.attr("data-lazy-src").ifBlank { null }
            val src = normalizeUrl(rawSrc, pageUrl) ?: continue
            if (src.contains("googleads", true) || src.contains("doubleclick", true)) continue

            val key = normalizeMediaKey(src)
            if (!seenKeys.add(key)) continue

            if (resolveEmbedUrl(src, pageUrl, "Prmovies", Qualities.Unknown.value, subtitleCallback, callback)) {
                found = true
            }
        }
        return found
    }

    private suspend fun resolveEmbedUrl(
        embedUrl: String,
        referer: String,
        label: String,
        quality: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        return when {
            embedUrl.contains("vidsrc", true) -> resolveVidsrc(embedUrl, referer, callback)
            embedUrl.contains("speedostream", true) -> resolveSpeedostream(embedUrl, label, quality, callback)
            else -> {
                val pendingLinks = mutableListOf<ExtractorLink>()
                loadExtractor(embedUrl, referer, subtitleCallback) { link ->
                    pendingLinks.add(link)
                }
                if (pendingLinks.isNotEmpty()) {
                    pendingLinks.forEach { callback(it) }
                    true
                } else {
                    val body = getPage(embedUrl, referer = referer)?.text ?: return false
                    emitDirectMediaFromText(body, embedUrl, label, callback, quality)
                }
            }
        }
    }

    private fun unpackIfNeeded(text: String): String {
        val packedMatches = Regex("""eval\(function\(p,a,c,k,e,d\)[\s\S]*?\.split\('\|'\)\)\)""")
            .findAll(text)
            .map { it.value }
            .toList()
        if (packedMatches.isEmpty()) return text

        val unpacked = packedMatches.mapNotNull { packed ->
            try {
                JsUnpacker(packed).unpack()
            } catch (_: Exception) {
                null
            }
        }
        return if (unpacked.isEmpty()) text else "$text\n${unpacked.joinToString("\n")}"
    }

    private suspend fun emitDirectMediaFromText(
        text: String,
        referer: String,
        label: String,
        callback: suspend (ExtractorLink) -> Unit,
        quality: Int = Qualities.Unknown.value
    ): Boolean {
        val expanded = unpackIfNeeded(text)
        val cleaned = expanded.replace("\\/", "/")
        val mediaUrls = linkedSetOf<String>()

        Regex("""file\s*:\s*["']([^"']+\.(?:m3u8|mp4)[^"']*)["']""", RegexOption.IGNORE_CASE)
            .findAll(cleaned).forEach { mediaUrls.add(it.groupValues[1]) }

        Regex("""https?://[^\s"'\\<>]+\.(?:m3u8|mp4)[^\s"'\\<>]*""", RegexOption.IGNORE_CASE)
            .findAll(cleaned).forEach { mediaUrls.add(it.groupValues[0]) }

        if (mediaUrls.isEmpty()) return false

        val origin = try {
            val uri = Uri.parse(referer)
            "${uri.scheme ?: "https"}://${uri.host}/"
        } catch (_: Exception) {
            referer
        }

        for (rawUrl in mediaUrls) {
            val url = normalizeUrl(rawUrl, referer) ?: continue
            val type = if (url.contains(".mp4", true)) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
            callback(
                newExtractorLink(
                    source = name,
                    name = label.take(50).ifBlank { name },
                    url = url,
                    type = type
                ) {
                    this.quality = quality
                    this.referer = origin
                    this.headers = mapOf("User-Agent" to userAgent, "Referer" to origin)
                }
            )
        }
        return true
    }

    private fun normalizeMediaKey(url: String): String {
        val id = Regex("""embed-([a-zA-Z0-9]+)""").find(url)?.groupValues?.get(1)
            ?: Regex("""/([a-zA-Z0-9]+)\.html(?:$|\?)""").find(url)?.groupValues?.get(1)
        return id?.lowercase() ?: url.substringBefore("?").lowercase()
    }

    private fun parseQuality(label: String): Int = when {
        label.contains("2160", true) || label.contains("4k", true) -> Qualities.P2160.value
        label.contains("1080", true) -> Qualities.P1080.value
        label.contains("720", true) -> Qualities.P720.value
        label.contains("480", true) -> Qualities.P480.value
        label.contains("360", true) -> Qualities.P360.value
        else -> Qualities.Unknown.value
    }

    private suspend fun resolveSpeedostream(
        embedUrl: String,
        label: String,
        quality: Int = Qualities.Unknown.value,
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val clean = normalizeUrl(embedUrl, mainUrl) ?: return false
            val uri = Uri.parse(clean)
            val host = uri.host ?: "speedostream1.com"
            val baseOrigin = "${uri.scheme ?: "https"}://$host/"

            val mediaId = Regex("""embed-([a-zA-Z0-9]+)""").find(clean)?.groupValues?.get(1)
                ?: Regex("""/([a-zA-Z0-9]+)\.html""").find(clean)?.groupValues?.get(1)
            val targetEmbedUrl = if (!clean.contains("embed-", true) && mediaId != null) {
                "${uri.scheme ?: "https"}://$host/embed-$mediaId.html"
            } else {
                clean
            }

            val r = getPage(targetEmbedUrl, referer = baseOrigin) ?: return false
            if (!r.isSuccessful) return false
            val text = r.text
            if (text.contains("Embeds disabled", true)) return false

            emitDirectMediaFromText(text, baseOrigin, label, callback, quality)
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolveVidsrc(
        embedUrl: String,
        referer: String,
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val clean = normalizeUrl(embedUrl, referer) ?: return false
            val r1 = getPage(clean, referer = referer) ?: return false
            val d1 = Jsoup.parse(r1.text)

            val playerUrl = d1.select("iframe[src], iframe[data-src]")
                .mapNotNull { el ->
                    normalizeUrl(el.attr("src").ifBlank { el.attr("data-src") }, clean)
                }
                .firstOrNull { it.startsWith("http", true) }
                ?: return false

            val r2 = getPage(playerUrl, referer = clean) ?: return false
            emitDirectMediaFromText(r2.text, playerUrl, "Prmovies", callback)
        } catch (_: Exception) {
            false
        }
    }
}

