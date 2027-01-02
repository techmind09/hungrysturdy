package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

class FilmyZilaProvider(
    private val filesDlExtractor: FilesDlExtractor = FilesDlExtractor()
) : MainAPI() {
    override var mainUrl = "https://afilmyzila.in"
    override var name = "FilmyZilla"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime
    )

    private data class CloudLinkItem(
        val url: String,
        val label: String
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Trending & Latest",
        "$mainUrl/treding-movies/" to "Trending Movies",
        "$mainUrl/south-hindi-dubbed-movie/" to "South Hindi Dubbed Movie",
        "$mainUrl/bollywood-hindi-movies/" to "Bollywood Hindi Movies",
        "$mainUrl/hollywood-hindi-movies/" to "Hollywood Hindi Movies",
        "$mainUrl/punjabi-movies/" to "Punjabi Movies",
        "$mainUrl/web-series/" to "Web Series",
        "$mainUrl/animation-movies/" to "Animation Movies",
        "$mainUrl/hq-dubbed-movies-uncut/" to "HQ Dubbed Movies UnCut",
        "$mainUrl/hq-hindi-dub-movie-with-ads/" to "HQ Hindi Dub Movie With ads",
        "$mainUrl/imdb-top-movies/" to "IMDB Top Movies",
        "$mainUrl/japanese-anime/" to "Japanese Anime",
        "$mainUrl/marvel-hollywood-movies/" to "Marvel Hollywood Movies",
        "$mainUrl/movies/" to "Movies"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = request.data.trimEnd('/')
        val url = if (page <= 1) "$base/" else "$base/page/$page/"

        val response = app.get(url, referer = mainUrl)
        val document = response.document
        val pageBase = response.url.ifBlank { url }

        val hasNext = document.select("div.fz-pagination a").any {
            it.text().contains("Next", ignoreCase = true) || it.attr("href").contains("/page/${page + 1}")
        }

        if (base == mainUrl && page <= 1) {
            val sectionedLists = extractHomeSections(document, pageBase)
            if (sectionedLists.isNotEmpty()) {
                return newHomePageResponse(sectionedLists, hasNext = hasNext)
            }
        }

        val items = document.select("div.fz-movie-row")
            .mapNotNull { it.toSearchResult(pageBase) }
            .distinctBy { it.url }

        return newHomePageResponse(
            HomePageList(
                name = request.name,
                list = items,
                isHorizontalImages = false
            ),
            hasNext = hasNext
        )
    }

    private fun extractHomeSections(document: Document, pageBase: String): List<HomePageList> {
        val bodyChildren = document.body()?.children() ?: return emptyList()
        val sections = mutableListOf<HomePageList>()
        val seenSectionNames = HashSet<String>()

        var currentTitle: String? = null
        val currentItems = mutableListOf<SearchResponse>()
        val seenUrlsInSection = HashSet<String>()

        fun flush() {
            val title = currentTitle?.trim().orEmpty()
            if (title.isNotBlank() && currentItems.isNotEmpty() && seenSectionNames.add(title.lowercase())) {
                sections.add(
                    HomePageList(
                        name = title,
                        list = currentItems.toList(),
                        isHorizontalImages = false
                    )
                )
            }
            currentItems.clear()
            seenUrlsInSection.clear()
        }

        for (el in bodyChildren) {
            if (el.hasClass("head")) {
                val heading = el.text().trim()
                val isWantedHeading = heading.contains("Trending", ignoreCase = true) ||
                    heading.contains("Latest Updates", ignoreCase = true) ||
                    heading.contains("Categories", ignoreCase = true)
                if (isWantedHeading) {
                    flush()
                    currentTitle = heading
                } else if (currentTitle != null) {
                    flush()
                    currentTitle = null
                }
            } else if (currentTitle != null && el.hasClass("fz-movie-row")) {
                val res = el.toSearchResult(pageBase) ?: continue
                if (seenUrlsInSection.add(res.url)) {
                    currentItems.add(res)
                }
            }
        }
        flush()

        return sections
    }

    private fun Element.toSearchResult(pageBase: String = mainUrl): SearchResponse? {
        val titleElement = this.selectFirst("a.fz-title-link") ?: return null
        val title = titleElement.selectFirst("div.fz-title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: return null

        val rawHref = titleElement.attr("href").trim()
        if (rawHref.isBlank()) return null
        val href = resolveUrl(pageBase, rawHref)

        val img = this.selectFirst("img.fz-poster, img")
        val rawPoster = listOfNotNull(
            img?.attr("src")?.trim(),
            img?.attr("data-src")?.trim(),
            img?.attr("data-thumb")?.trim()
        ).firstOrNull { it.isNotBlank() }
        val posterUrl = rawPoster?.let { resolveUrl(pageBase, it) }

        val categoryText = this.selectFirst("div.fz-category")?.text().orEmpty()
        val isSeries = isSeriesTitle(title, categoryText)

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

    private fun isSeriesTitle(title: String, categoryText: String = ""): Boolean {
        val hasSeasonCode = Regex("""\bS\d{1,2}\b""", RegexOption.IGNORE_CASE).containsMatchIn(title)
        return hasSeasonCode ||
            title.contains("Season", ignoreCase = true) ||
            title.contains("Web Series", ignoreCase = true) ||
            categoryText.contains("Web Series", ignoreCase = true)
    }

    private fun resolveUrl(base: String, raw: String): String {
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        val cleanBase = base.trimEnd('/')
        return if (raw.startsWith("/")) "$cleanBase$raw" else "$cleanBase/$raw"
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/index.php?do=search&subaction=search&story=$query"
        val document = app.get(searchUrl, referer = mainUrl).document
        return document.select("div.fz-movie-row")
            .mapNotNull { it.toSearchResult(mainUrl) }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val response = app.get(url, referer = mainUrl)
        val document = response.document
        val pageBase = response.url.ifBlank { url }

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
            val src = listOfNotNull(
                img.attr("src").trim(),
                img.attr("data-thumb").trim()
            ).firstOrNull { it.isNotBlank() }
            src?.let { resolveUrl(pageBase, it) }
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
            ?.map { ActorData(Actor(it.trim())) }
            ?.filter { it.actor.name.isNotBlank() }

        val recommendations = document.select("div.head:contains(Related Movies) ~ div.fz-movie-row")
            .mapNotNull { it.toSearchResult(pageBase) }
            .distinctBy { it.url }

        val episodeGroups = extractEpisodeGroups(document, pageBase)
        val isSeries = episodeGroups.isNotEmpty() || isSeriesTitle(title)

        return if (isSeries) {
            val episodes = if (episodeGroups.isNotEmpty()) {
                episodeGroups.mapIndexed { idx, (epNumber, items) ->
                    newEpisode(encodeItems(items)) {
                        this.name = "Episode $epNumber"
                        this.episode = epNumber.toIntOrNull() ?: (idx + 1)
                    }
                }
            } else {
                val fallbackItems = extractDownloadItems(document, pageBase)
                listOf(
                    newEpisode(encodeItems(fallbackItems)) {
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
            val movieItems = extractDownloadItems(document, pageBase)
            val dataPayload = if (movieItems.isNotEmpty()) encodeItems(movieItems) else url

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

    private fun encodeItems(items: List<CloudLinkItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("url", item.url)
                    put("label", item.label)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeItems(raw: String): List<CloudLinkItem> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val u = obj.optString("url").takeIf { it.isNotBlank() } ?: continue
                val l = obj.optString("label")
                add(CloudLinkItem(u, l))
            }
        }
    }.getOrDefault(emptyList())

    private fun extractDownloadItems(document: Document, pageBase: String): List<CloudLinkItem> {
        val primary = document.select("div.download-area a.download[href]")
        val source = if (primary.isNotEmpty()) primary else document.select("div.download-area div.dlink a[href]")
        return source.map { anchor ->
            CloudLinkItem(
                url = resolveUrl(pageBase, anchor.attr("href").trim()),
                label = anchor.text().trim()
            )
        }.distinctBy { it.url }
    }

    private fun extractEpisodeGroups(document: Document, pageBase: String): List<Pair<String, List<CloudLinkItem>>> {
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
                        val epKey = currentEpisode ?: return
                        groups.getOrPut(epKey) { mutableListOf() }.add(
                            CloudLinkItem(
                                url = resolveUrl(pageBase, anchor.attr("href").trim()),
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
            decodeItems(data)
        } else {
            val resp = app.get(data, referer = mainUrl)
            extractDownloadItems(resp.document, resp.url.ifBlank { data })
        }

        var found = false

        items.forEach { item ->
            val targetUrl = item.url
            val lower = targetUrl.lowercase()

            when {
                "/cloud/" in lower || "files-dl" in lower || "filesdl" in lower || "/l.php" in lower || "/l.p" in lower -> {
                    var emitted = false
                    runCatching {
                        filesDlExtractor.getUrl(
                            url = targetUrl,
                            referer = mainUrl,
                            subtitleCallback = subtitleCallback
                        ) { link ->
                            emitted = true
                            callback(link)
                        }
                    }
                    if (!emitted) {
                        found = loadExtractor(targetUrl, mainUrl, subtitleCallback, callback) || found
                    } else {
                        found = true
                    }
                }
                lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".m3u8") -> {
                    callback(
                        newExtractorLink(
                            source = name,
                            name = "$name - ${item.label}",
                            url = targetUrl,
                            type = if (lower.endsWith(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.quality = parseQualityFromLabel(item.label)
                            this.referer = mainUrl
                        }
                    )
                    found = true
                }
                else -> {
                    found = loadExtractor(targetUrl, mainUrl, subtitleCallback, callback) || found
                }
            }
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

