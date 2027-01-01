package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.jsoup.nodes.Document
import org.jsoup.select.Elements

class FilmyZilaProvider : MainAPI() {
    override var mainUrl = "https://filmizila.pro"
    override var name = "FilmyZilla"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Anime
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Trending & Latest",
        "$mainUrl/bollywood-hindi-movies/" to "Bollywood Hindi Movies",
        "$mainUrl/south-hindi-dubbed-movie/" to "South Hindi Dubbed Movie",
        "$mainUrl/hollywood-hindi-movies/" to "Hollywood Hindi Movies",
        "$mainUrl/web-series/" to "Web Series",
        "$mainUrl/hq-dubbed-movies-uncut/" to "HQ Dubbed Movies UnCut",
        "$mainUrl/hq-hindi-dub-movie-with-ads/" to "HQ Hindi Dub Movie With ads",
        "$mainUrl/imdb-top-movies/" to "IMDb Top Movies",
        "$mainUrl/japanese-anime/" to "Japanese Anime",
        "$mainUrl/marvel-hollywood-movies/" to "Marvel Hollywood Movies",
        "$mainUrl/punjabi-movies/" to "Punjabi Movies",
        "$mainUrl/animation-movies/" to "Animation Movies",
        "$mainUrl/movies/" to "Movies",
        "$mainUrl/treding-movies/" to "Trending Movies"
    )

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9,hi;q=0.8"
    )

    private fun resolveAgainst(base: String, raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return runCatching {
            val baseUri = URI(if (base.startsWith("http")) base else "https://$base")
            baseUri.resolve(trimmed).toString()
        }.getOrElse { fixUrl(trimmed) }
    }

    private fun cleanTitle(raw: String): String {
        return raw
            .replace(Regex("""\[[^\]]*]|\{[^}]*}|\([^)]*HQCam[^)]*\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun extractYear(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        return Regex("""\b(19\d{2}|20\d{2})\b""").find(text)?.value?.toIntOrNull()
    }

    private fun parseDurationMinutes(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val h = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val m = Regex("""(\d+)\s*m""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val total = h * 60 + m
        return if (total > 0) total else null
    }

    private fun inferTvType(title: String, category: String): TvType {
        val combined = "$title $category".lowercase()
        return when {
            "anime" in combined -> TvType.Anime
            "web series" in combined || "s0" in combined || "episode" in combined -> TvType.TvSeries
            else -> TvType.Movie
        }
    }

    private fun parseRowElements(rows: Elements): List<SearchResponse> {
        return rows.mapNotNull { row ->
            val linkEl = row.selectFirst("a.fz-title-link, a.fz-poster-link, a[href]") ?: return@mapNotNull null
            val href = resolveAgainst(mainUrl, linkEl.attr("href")) ?: return@mapNotNull null
            val titleRaw = row.selectFirst("div.fz-title")?.text()?.trim()
                ?: row.selectFirst("img.fz-poster")?.attr("alt")?.trim()
                ?: linkEl.text().trim()
            if (titleRaw.isBlank()) return@mapNotNull null

            val poster = resolveAgainst(mainUrl, row.selectFirst("img.fz-poster")?.attr("src"))
            val category = row.selectFirst("div.fz-category")?.text()?.trim().orEmpty()
            val type = inferTvType(titleRaw, category)
            val year = extractYear(titleRaw)

            if (type == TvType.TvSeries || type == TvType.Anime) {
                newTvSeriesSearchResponse(cleanTitle(titleRaw), href, type) {
                    this.posterUrl = poster
                    this.year = year
                }
            } else {
                newMovieSearchResponse(cleanTitle(titleRaw), href, type) {
                    this.posterUrl = poster
                    this.year = year
                }
            }
        }.distinctBy { it.url }
    }

    private fun parseRows(doc: Document): List<SearchResponse> =
        parseRowElements(doc.select("div.fz-movie-row"))

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val targetUrl = if (page <= 1) {
            request.data
        } else {
            val base = request.data.trimEnd('/')
            "$base/page/$page/"
        }

        val doc = app.get(targetUrl, headers = defaultHeaders, referer = mainUrl).document
        val items = parseRows(doc)
        val hasNext = doc.selectFirst("div.fz-pagination a[href*='/page/']") != null

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val candidates = listOf(
            "$mainUrl/index.php?do=search&subaction=search&story=$encoded",
            "$mainUrl/?do=search&subaction=search&story=$encoded"
        )

        for (url in candidates) {
            val res = runCatching { app.get(url, headers = defaultHeaders, referer = mainUrl).document }.getOrNull()
                ?: continue
            val parsed = parseRows(res)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun fieldValue(doc: Document, label: String): String? {
        return doc.select("section.fz-classic-info .fz-classic-line").firstOrNull { el ->
            el.selectFirst("strong")?.text()?.contains(label, ignoreCase = true) == true
        }?.selectFirst("span")?.text()?.trim()?.takeIf { it.isNotBlank() }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, headers = defaultHeaders, referer = mainUrl).document

        val rawHeading = doc.selectFirst("div.head h1, h1#movie-heading, section.fz-classic-info .fz-classic-line:contains(Name:) span")
            ?.text()?.trim() ?: "Unknown"
        val nameField = fieldValue(doc, "Name") ?: rawHeading
        val title = cleanTitle(nameField)

        val poster = resolveAgainst(
            mainUrl,
            doc.selectFirst("section.fz-classic-info .fz-classic-poster img")?.attr("src")
                ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
        )
        val plot = fieldValue(doc, "Description")
            ?: doc.selectFirst("meta[name=description]")?.attr("content")?.trim()
        val tags = fieldValue(doc, "Genre")
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
        val duration = parseDurationMinutes(fieldValue(doc, "Duration"))
        val year = extractYear(fieldValue(doc, "Release Date") ?: nameField)
        val actors = fieldValue(doc, "Starcast")
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.map { ActorData(Actor(it)) }

        val qualityLinks = doc.select("div.download-area .dlink a[href]")
            .mapNotNull { resolveAgainst(url, it.attr("href")) }
            .distinct()

        val recommendations = parseRowElements(doc.select("div.fz-movie-row"))

        val isSeries = title.contains(Regex("""\bS\d{1,2}\b|Web Series|Episode""", RegexOption.IGNORE_CASE))

        return if (isSeries) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, emptyList()) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.duration = duration
                this.year = year
                this.actors = actors
                this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, qualityLinks.ifEmpty { listOf(url) }) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.duration = duration
                this.year = year
                this.actors = actors
                this.recommendations = recommendations
            }
        }
    }

    private fun isCloudflareChallenge(doc: Document): Boolean {
        val text = doc.text().lowercase()
        return "just a moment" in text || "performing security verification" in text || "cf-turnstile" in doc.html()
    }

    private suspend fun collectServerUrlsFromFilesDl(
        filesDlUrl: String,
        referer: String,
        visited: MutableSet<String>,
        out: MutableList<Pair<String, String>>
    ) {
        if (!visited.add(filesDlUrl)) return
        val response = runCatching {
            app.get(filesDlUrl, headers = defaultHeaders, referer = referer)
        }.getOrNull() ?: return

        val doc = response.document
        if (isCloudflareChallenge(doc)) return

        val base = response.url.ifBlank { filesDlUrl }
        doc.select("div.buttons a.dl-button[href]").forEach { a ->
            val resolved = resolveAgainst(base, a.attr("href")) ?: return@forEach
            val label = a.text().replace(Regex("""\s+"""), " ").trim().ifBlank { "FilesDL" }
            out.add(label to resolved)
        }
    }

    private suspend fun resolveHostLink(
        label: String,
        candidateUrl: String,
        referer: String,
        collected: MutableList<ExtractorLink>
    ) {
        val lower = candidateUrl.lowercase()

        if (lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".m3u8")) {
            collected.add(
                newExtractorLink(
                    source = name,
                    name = "$name - $label",
                    url = candidateUrl,
                    type = if (lower.endsWith(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = referer
                    this.quality = Qualities.Unknown.value
                }
            )
            return
        }

        if ("/l.php" in lower || "files-dl" in lower || "filesdl" in lower) {
            val resp = runCatching {
                app.get(candidateUrl, headers = defaultHeaders, referer = referer, allowRedirects = false)
            }.getOrNull() ?: return

            val location = resp.headers["location"]?.let { resolveAgainst(candidateUrl, it) }
            if (!location.isNullOrBlank()) {
                val locLower = location.lowercase()
                if (locLower.endsWith(".mp4") || locLower.endsWith(".mkv") || locLower.endsWith(".m3u8")) {
                    collected.add(
                        newExtractorLink(
                            source = name,
                            name = "$name - $label",
                            url = location,
                            type = if (locLower.endsWith(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = candidateUrl
                            this.quality = Qualities.Unknown.value
                        }
                    )
                    return
                }
                loadExtractor(location, candidateUrl, {}) { link ->
                    runBlocking { collected.add(link) }
                }
                return
            }
        }

        loadExtractor(candidateUrl, referer, {}) { link ->
            runBlocking { collected.add(link) }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val candidates = data.split("|", ",", "\n")
            .map { it.trim() }
            .filter { it.startsWith("http") }
            .distinct()

        if (candidates.isEmpty()) return false

        val visitedCloud = mutableSetOf<String>()
        val serverEntries = mutableListOf<Pair<String, String>>()

        for (link in candidates) {
            when {
                "/cloud/" in link && ("files-dl" in link || "filesdl" in link) -> {
                    collectServerUrlsFromFilesDl(link, mainUrl, visitedCloud, serverEntries)
                }
                "/cloud/" in link -> {
                    val pageDoc = runCatching {
                        app.get(link, headers = defaultHeaders, referer = mainUrl).document
                    }.getOrNull()
                    val dlHref = pageDoc?.selectFirst("a.download[href], div.download-area a[href]")
                        ?.attr("href")
                        ?.let { resolveAgainst(link, it) }
                    if (!dlHref.isNullOrBlank()) {
                        collectServerUrlsFromFilesDl(dlHref, link, visitedCloud, serverEntries)
                    } else {
                        serverEntries.add("Cloud" to link)
                    }
                }
                else -> {
                    serverEntries.add("Mirror" to link)
                }
            }
        }

        val collected = java.util.Collections.synchronizedList(mutableListOf<ExtractorLink>())
        serverEntries.distinctBy { it.second }.amap { (label, target) ->
            runCatching {
                resolveHostLink(label, target, mainUrl, collected)
            }
        }

        collected.distinctBy { it.url }.forEach { callback(it) }
        return collected.isNotEmpty()
    }
}

