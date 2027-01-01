package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

class FilmyZilaProvider : MainAPI() {
    override var mainUrl = "https://filmzilla.net"
    override var name = "FilmyZilla"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime
    )

    private val json = Json { ignoreUnknownKeys = true }

    @kotlinx.serialization.Serializable
    data class CloudLinkItem(
        val url: String,
        val label: String
    )

    override val mainPage = mainPageOf(
        "$mainUrl/page/" to "Latest Updates",
        "$mainUrl/bollywood-hindi-movies/page/" to "Bollywood Hindi Movies",
        "$mainUrl/hollywood-hindi-movies/page/" to "Hollywood Hindi Movies",
        "$mainUrl/south-hindi-dubbed-movie/page/" to "South Hindi Dubbed",
        "$mainUrl/web-series/page/" to "Web Series",
        "$mainUrl/punjabi-movies/page/" to "Punjabi Movies",
        "$mainUrl/animation-movies/page/" to "Animation Movies",
        "$mainUrl/japanese-anime/page/" to "Japanese Anime",
        "$mainUrl/marvel-hollywood-movies/page/" to "Marvel Hollywood Movies",
        "$mainUrl/imdb-top-movies/page/" to "IMDB Top Movies"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page == 1) {
            request.data.replace("/page/", "/")
        } else {
            "${request.data}$page/"
        }

        val document = app.get(url).document
        val home = document.select("div.fz-movie-row").mapNotNull {
            it.toSearchResult()
        }

        val hasNext = document.select("div.fz-pagination a:contains(Next)").isNotEmpty()
        return newHomePageResponse(request.name, home, hasNext)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val titleElement = this.selectFirst("a.fz-title-link") ?: return null
        val title = titleElement.selectFirst("div.fz-title")?.text()?.trim() ?: return null
        val href = fixUrl(titleElement.attr("href"))

        val posterUrl = this.selectFirst("img.fz-poster")?.let { img ->
            val src = img.attr("src")
            if (src.isNotBlank()) fixUrl(src) else null
        }

        val isSeries = title.contains("S0", ignoreCase = true) ||
            title.contains("Season", ignoreCase = true) ||
            title.contains("Episode", ignoreCase = true) ||
            this.selectFirst("div.fz-category")?.text()?.contains("Web Series", ignoreCase = true) == true

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/index.php?do=search&subaction=search&story=$query"
        val document = app.get(searchUrl).document
        return document.select("div.fz-movie-row").mapNotNull {
            it.toSearchResult()
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document

        val infoMap = mutableMapOf<String, String>()
        document.select("section.fz-classic-info div.fz-classic-line").forEach { line ->
            val key = line.selectFirst("strong")?.text()?.removeSuffix(":")?.trim()?.lowercase()
            val value = line.selectFirst("span")?.text()?.trim()
            if (!key.isNullOrBlank() && !value.isNullOrBlank()) {
                infoMap[key] = value
            }
        }

        val title = infoMap["name"]
            ?: document.selectFirst("section.fz-classic-info ~ div.head h1, div.head h1")?.text()?.trim()
            ?: return null

        val poster = document.selectFirst("section.fz-classic-info div.fz-classic-poster img")?.let { img ->
            val src = img.attr("src").ifBlank { img.attr("data-thumb") }
            fixUrlNull(src)
        }

        val genres = infoMap["genre"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }

        val duration = infoMap["duration"]?.let { parseDuration(it) }
        val year = infoMap["release date"]?.let { Regex("""\d{4}""").find(it)?.value?.toIntOrNull() }
            ?: Regex("""\((\d{4})\)""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val plot = infoMap["description"]
        val actors = infoMap["starcast"]
            ?.split(",")
            ?.map { Actor(it.trim()) }
            ?.filter { it.name.isNotBlank() }

        val recommendations = document.select("div.head:contains(Related Movies) ~ div.fz-movie-row")
            .mapNotNull { it.toSearchResult() }

        val episodeGroups = extractEpisodeGroups(document)
        val isSeries = episodeGroups.isNotEmpty() ||
            title.contains("S0", ignoreCase = true) ||
            title.contains("Season", ignoreCase = true) ||
            title.contains("Episode", ignoreCase = true) ||
            title.contains("Web Series", ignoreCase = true)

        return if (isSeries) {
            val episodes = if (episodeGroups.isNotEmpty()) {
                episodeGroups.mapIndexed { idx, (epNumber, items) ->
                    newEpisode(json.encodeToString(items)) {
                        this.name = "Episode $epNumber"
                        this.episode = epNumber.toIntOrNull() ?: (idx + 1)
                    }
                }
            } else {
                val fallbackItems = extractDownloadItems(document)
                listOf(
                    newEpisode(json.encodeToString(fallbackItems)) {
                        this.name = title
                        this.episode = 1
                    }
                )
            }

            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = genres
                this.duration = duration
                this.actors = actors
                this.recommendations = recommendations
            }
        } else {
            val movieItems = extractDownloadItems(document)
            val dataPayload = if (movieItems.isNotEmpty()) json.encodeToString(movieItems) else url

            newMovieLoadResponse(title, url, TvType.Movie, dataPayload) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = genres
                this.duration = duration
                this.actors = actors
                this.recommendations = recommendations
            }
        }
    }

    private fun extractDownloadItems(document: org.jsoup.nodes.Document): List<CloudLinkItem> {
        val primary = document.select("div.download-area a.download[href]")
        val source = if (primary.isNotEmpty()) primary else document.select("div.download-area div.dlink a[href]")
        return source.map { anchor ->
            CloudLinkItem(
                url = fixUrl(anchor.attr("href")),
                label = anchor.text().trim()
            )
        }.distinctBy { it.url }
    }

    private fun extractEpisodeGroups(document: org.jsoup.nodes.Document): List<Pair<String, List<CloudLinkItem>>> {
        val container = document.selectFirst("div.download-area center > div, div.download-area")
            ?: return emptyList()

        val groups = linkedMapOf<String, MutableList<CloudLinkItem>>()
        var currentEpisode: String? = null
        val epRegex = Regex("""Episode\s*-?\s*(\d+)""", RegexOption.IGNORE_CASE)

        fun visitNode(node: org.jsoup.nodes.Node) {
            when (node) {
                is TextNode -> {
                    val txt = node.text().trim()
                    if (txt.contains("S01 END", ignoreCase = true) || txt.contains("END--", ignoreCase = true)) {
                        currentEpisode = null
                        return
                    }
                    val match = epRegex.find(txt)
                    if (match != null) {
                        currentEpisode = match.groupValues[1].padStart(2, '0')
                        groups.putIfAbsent(currentEpisode!!, mutableListOf())
                    }
                }
                is Element -> {
                    if (node.tagName() == "div" && node.hasClass("dlink")) {
                        val anchor = node.selectFirst("a[href]") ?: return
                        val epKey = currentEpisode ?: "01"
                        groups.getOrPut(epKey) { mutableListOf() }.add(
                            CloudLinkItem(
                                url = fixUrl(anchor.attr("href")),
                                label = anchor.text().trim()
                            )
                        )
                        return
                    }
                    node.childNodes().forEach { visitNode(it) }
                }
            }
        }

        container.childNodes().forEach { visitNode(it) }
        return groups.filterValues { it.isNotEmpty() }.entries.map { it.key to it.value }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val items: List<CloudLinkItem> = if (data.trimStart().startsWith("[")) {
            runCatching { json.decodeFromString<List<CloudLinkItem>>(data) }.getOrDefault(emptyList())
        } else {
            val doc = app.get(data).document
            extractDownloadItems(doc)
        }

        var found = false
        val visited = mutableSetOf<String>()

        suspend fun resolveTarget(targetUrl: String, referer: String, baseLabel: String, depth: Int) {
            if (depth > 3 || !visited.add(targetUrl)) return

            if (targetUrl.contains("pixeldrain.com/u/", true)) {
                val id = targetUrl.substringAfter("/u/").substringBefore("?").substringBefore("/")
                val direct = "https://pixeldrain.com/api/file/$id?download"
                callback.invoke(
                    newExtractorLink(
                        source = "Pixeldrain",
                        name = "$name - Pixeldrain ($baseLabel)",
                        url = direct,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = parseQualityFromLabel(baseLabel)
                        this.referer = targetUrl
                    }
                )
                found = true
                return
            }

            if (targetUrl.contains(".mp4", true) || targetUrl.contains(".mkv", true) || targetUrl.contains(".m3u8", true)) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name - $baseLabel",
                        url = targetUrl,
                        type = if (targetUrl.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.quality = parseQualityFromLabel(baseLabel)
                        this.referer = referer
                    }
                )
                found = true
                return
            }

            val noRedirect = app.get(targetUrl, referer = referer, allowRedirects = false)
            val location = noRedirect.headers["Location"]?.let { fixUrl(it) }
            if (location != null && location != targetUrl) {
                resolveTarget(location, targetUrl, baseLabel, depth + 1)
                return
            }

            val response = app.get(targetUrl, referer = referer)
            val finalUrl = response.url
            if (finalUrl != targetUrl && (finalUrl.contains(".mp4", true) || finalUrl.contains(".mkv", true) || finalUrl.contains(".m3u8", true))) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name - $baseLabel",
                        url = finalUrl,
                        type = if (finalUrl.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.quality = parseQualityFromLabel(baseLabel)
                        this.referer = targetUrl
                    }
                )
                found = true
                return
            }

            val doc = response.document

            // /cloud/... intermediate page par primary a.download button
            val cloudDownload = doc.selectFirst("div.download-area a.download[href]")?.attr("href")
            if (!cloudDownload.isNullOrBlank()) {
                resolveTarget(fixUrl(cloudDownload), targetUrl, baseLabel, depth + 1)
            }

            // FilesDL landing page (new1.files-dl.in/l.p...) ke host buttons
            val hostKeywords = listOf(
                "hubcloud", "gofile", "pixeldrain", "drivenext",
                "transfer.it", "buzz", "cloud direct", "drive", "gdflix"
            )
            doc.select("a[href]").forEach { a ->
                val href = fixUrlNull(a.attr("href")) ?: return@forEach
                val text = a.text().trim()
                val lower = (href + " " + text).lowercase()

                if (lower.contains("t.me") || lower.contains("telegram")) return@forEach

                val isHostButton = hostKeywords.any { lower.contains(it) }
                if (isHostButton) {
                    val hostLabel = if (text.isNotBlank()) text else baseLabel
                    if (href.contains("gofile.io", true) || href.contains("hubcloud", true) || href.contains("gdflix", true)) {
                        found = loadExtractor(href, targetUrl, subtitleCallback, callback) || found
                    } else if (href.contains("pixeldrain.com", true)) {
                        resolveTarget(href, targetUrl, hostLabel, depth + 1)
                    } else {
                        found = loadExtractor(href, targetUrl, subtitleCallback, callback) || found
                    }
                }
            }

            doc.select("iframe[src], video source[src]").forEach { el ->
                val src = fixUrlNull(el.attr("src")) ?: return@forEach
                found = loadExtractor(src, targetUrl, subtitleCallback, callback) || found
            }
        }

        items.forEach { item ->
            resolveTarget(item.url, mainUrl, item.label, 0)
        }

        return found
    }

    private fun parseQualityFromLabel(label: String): Int = when {
        label.contains("2160p", true) || label.contains("4k", true) -> Qualities.P2160.value
        label.contains("1080p", true) -> Qualities.P1080.value
        label.contains("720p", true) -> Qualities.P720.value
        label.contains("480p", true) -> Qualities.P480.value
        label.contains("360p", true) -> Qualities.P360.value
        else -> Qualities.Unknown.value
    }

    private fun parseDuration(raw: String): Int? {
        val hours = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val mins = Regex("""(\d+)\s*m""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val total = hours * 60 + mins
        return if (total > 0) total else null
    }
}
