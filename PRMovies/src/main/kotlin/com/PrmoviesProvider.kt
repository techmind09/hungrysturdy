package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import android.net.Uri
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import com.lagradost.nicehttp.NiceResponse
import com.lagradost.cloudstream3.network.CloudflareKiller
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PrmoviesProvider : MainAPI() {
    override var mainUrl = "https://prmovies.moe"
    override var name = "Prmovies"
    override val hasMainPage = true
    override var lang = "en"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    private val mirrorDomains = listOf(
        "https://prmovies.style",
        "https://prmovies.moe",
        "https://prmovies.com.cv",
        "https://prmovies.kids",
        "https://prmovies.coupons",
        "https://prmovies.com"
    )

    private val userAgent = "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.6367.82 Mobile Safari/537.36"

    private val browserHeaders = mapOf(
        "User-Agent" to userAgent,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
        "Cookie" to "domain-alert=1"
    )

    private val cfMutexMap = ConcurrentHashMap<String, Mutex>()
    private val cfKillerMap = ConcurrentHashMap<String, CloudflareKiller>()

    private fun mutexFor(url: String): Mutex =
        cfMutexMap.getOrPut(try { Uri.parse(url).host ?: mainUrl } catch (e: Exception) { mainUrl }) { Mutex() }

    private fun killerFor(url: String): CloudflareKiller =
        cfKillerMap.getOrPut(try { Uri.parse(url).host ?: mainUrl } catch (e: Exception) { mainUrl }) { CloudflareKiller() }

    private fun isCloudflarePage(response: NiceResponse): Boolean {
        if (response.code in listOf(403, 503)) return true
        val body = response.text
        return body.contains("Just a moment...", ignoreCase = true) ||
            body.contains("cdn-cgi/challenge-platform", ignoreCase = true)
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
                    val retryResponse = app.get(targetUrl, headers = browserHeaders, interceptor = cfKiller, referer = referer)
                    if (isCloudflarePage(retryResponse)) {
                        cfKiller.savedCookies.clear()
                        app.get(targetUrl, headers = browserHeaders, interceptor = cfKiller, referer = referer)
                    } else {
                        retryResponse
                    }
                }
            }
            if (resolved.code in 200..299 && !isCloudflarePage(resolved)) resolved else null
        } catch (e: Exception) {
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
                if (mainUrl != domain) {
                    mainUrl = domain
                }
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
            val url = fixUrlNull(a.attr("href")) ?: continue
            val title = (a.attr("oldtitle")
                ?: a.attr("title")
                ?: card.selectFirst(".mli-info h2")?.text()
                ?: card.selectFirst("img.mli-thumb")?.attr("alt"))
                ?.trim() ?: ""
            if (title.isBlank()) continue
            val thumb = card.selectFirst("img.mli-thumb")
            val poster = thumb?.attr("data-original")?.takeIf { it.isNotBlank() }
                ?: thumb?.attr("src")?.takeIf { it.isNotBlank() }
                ?: ""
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
        } else {
            if (request.data.endsWith("/")) {
                "${request.data}page/$page/"
            } else {
                "${request.data}/page/$page/"
            }
        }
        val html = getPage(pageUrl)?.text ?: return newHomePageResponse(emptyList<HomePageList>(), hasNext = false)
        val items = extractItems(html)
        return newHomePageResponse(listOf(HomePageList(request.name, items)), hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val html = getPage("$mainUrl/?s=${query.trim().replace(" ", "+")}")?.text ?: return emptyList()
        return extractItems(html)
    }

    override suspend fun load(url: String): LoadResponse {
        val html = getPage(url)?.text ?: throw ErrorLoadingException("Failed to load page")
        val doc = Jsoup.parse(html)

        val title = doc.selectFirst("h3[itemprop=name]")?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?: "Unknown"

        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }
            ?: doc.selectFirst("div.mvic-thumb")?.attr("style")?.let { style ->
                Regex("""url\(['"]?([^'")]+)['"]?\)""").find(style)?.groupValues?.get(1)
            }
            ?: ""

        val plot = doc.selectFirst("p.f-desc")?.text()?.trim() ?: ""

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
                    val href = fixUrlNull(a.attr("href")) ?: continue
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
        var found = false
        try {
            val pageUrl = data.substringBefore("#").substringBefore("?")
            val html = getPage(pageUrl)?.text ?: return false
            val doc = Jsoup.parse(html)

            found = if (pageUrl.contains("/episode/", true)) {
                resolveEpisodePage(doc, pageUrl, callback)
            } else {
                resolvePagePlayer(doc, pageUrl, callback)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return found
    }

    private suspend fun resolvePagePlayer(
        doc: Element,
        pageUrl: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false

        val tabLabels = mutableMapOf<String, String>()
        for (li in doc.select(".player_nav .idTabs li")) {
            val anchor = li.selectFirst("a[href^=#]") ?: continue
            val tabId = anchor.attr("href").removePrefix("#").trim()
            if (tabId.isBlank()) continue
            val server = li.selectFirst(".les-title strong")?.text()?.trim().orEmpty()
            val qual = li.selectFirst(".les-content")?.text()?.trim().orEmpty()
            val label = listOf(server, qual).filter { it.isNotBlank() }.joinToString(" • ")
            if (label.isNotBlank()) tabLabels[tabId] = label
        }

        val downloadMeta = mutableMapOf<String, String>()
        for (a in doc.select("#list-downloads a[href]")) {
            val href = fixUrlNull(a.attr("href")) ?: continue
            val cols = a.select(".lnk-dl").map { it.text().trim() }
            val lang = cols.getOrNull(1)?.takeIf { it.isNotBlank() }
            val qual = cols.getOrNull(2)?.takeIf { it.isNotBlank() }
            val meta = listOfNotNull(lang, qual).joinToString(" • ")
            if (meta.isNotBlank()) {
                downloadMeta[normalizeMediaKey(href)] = meta
            }
        }

        val seenKeys = LinkedHashSet<String>()

        // 1. Player iframes
        for (iframe in doc.select("#player2 iframe[src], #content-embed iframe[src], div.movieplay iframe[src]")) {
            val src = fixUrlNull(iframe.attr("src")) ?: continue
            val key = normalizeMediaKey(src)
            if (!seenKeys.add(key)) continue

            if (src.contains("vidsrc", true)) {
                if (resolveVidsrc(src, pageUrl, callback)) found = true
            } else if (src.contains("speedostream", true)) {
                val tabId = iframe.parents().firstOrNull { it.id().startsWith("tab") }?.id()
                val label = listOfNotNull(tabLabels[tabId], downloadMeta[key])
                    .distinct()
                    .joinToString(" | ")
                    .ifBlank { "Prmovies" }
                val quality = parseQuality(label)
                if (resolveSpeedostream(src, label, quality, callback)) found = true
            }
        }

        // 2. Download links (#list-downloads)
        for (a in doc.select("#list-downloads a[href]")) {
            val href = fixUrlNull(a.attr("href")) ?: continue
            val key = normalizeMediaKey(href)
            if (!seenKeys.add(key)) continue

            val label = downloadMeta[key]?.let { "$it • Download" } ?: "Prmovies • Download"
            val quality = parseQuality(label)
            if (href.contains("speedostream", true)) {
                if (resolveSpeedostream(href, label, quality, callback)) found = true
            } else {
                loadExtractor(href, pageUrl, {}, callback)
                found = true
            }
        }

        return found
    }

    private suspend fun resolveEpisodePage(
        doc: Element,
        pageUrl: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val seenKeys = LinkedHashSet<String>()

        for (iframe in doc.select("#player2 iframe[src], #content-embed iframe[src], div.movieplay iframe[src]")) {
            val src = fixUrlNull(iframe.attr("src")) ?: continue
            val key = normalizeMediaKey(src)
            if (!seenKeys.add(key)) continue

            if (src.contains("vidsrc", true)) {
                if (resolveVidsrc(src, pageUrl, callback)) found = true
            } else if (src.contains("speedostream", true)) {
                if (resolveSpeedostream(src, "Prmovies", Qualities.Unknown.value, callback)) found = true
            }
        }
        return found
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
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val clean = fixUrlNull(embedUrl) ?: return false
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

            val m3u8 = Regex("""file\s*:\s*["']([^"']+\.m3u8[^"']*)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""sources\s*:\s*\[\s*\{?\s*file\s*:\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""https?:[^"'\\\s]+\.m3u8[^"'\\\s]*""").find(text)?.groupValues?.get(0)
            if (m3u8.isNullOrBlank()) return false

            callback(
                newExtractorLink(
                    source = name,
                    name = label.take(50).ifBlank { name },
                    url = m3u8,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.quality = quality
                    this.referer = baseOrigin
                    this.headers = mapOf("User-Agent" to userAgent, "Referer" to baseOrigin)
                }
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun resolveVidsrc(
        embedUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val clean = fixUrlNull(embedUrl) ?: return false
            val r1 = getPage(clean, referer = referer) ?: return false
            val d1 = Jsoup.parse(r1.text)

            var target: String? = null
            d1.select("iframe[src]").forEach {
                val s = it.attr("src")
                if (s.isNotBlank()) {
                    target = if (s.startsWith("http")) s else fixUrlNull(s)
                    return@forEach
                }
            }
            val playerUrl = target ?: return false
            if (!playerUrl.startsWith("http")) return false

            val r2 = getPage(playerUrl, referer = clean) ?: return false
            val text = r2.text

            val m3u8 = Regex("""file\s*:\s*["']([^"']+\.m3u8[^"']*)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""file["']?\s*["']?["']?([^"']+\.m3u8[^"']*)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""https:[^"' ]+\.m3u8[^"' ]*""").find(text)?.groupValues?.get(0)
            if (m3u8.isNullOrBlank()) return false

            callback(
                newExtractorLink(
                    source = name,
                    name = "Prmovies",
                    url = m3u8,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.quality = Qualities.Unknown.value
                    this.referer = playerUrl
                    this.headers = mapOf("User-Agent" to userAgent, "Referer" to playerUrl)
                }
            )
            true
        } catch (e: Exception) {
            false
        }
    }
}

