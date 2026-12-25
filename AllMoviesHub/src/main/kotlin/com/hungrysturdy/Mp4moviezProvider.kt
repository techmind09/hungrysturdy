package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.json.JSONArray

class Mp4moviezProvider : MainAPI() {
    override var mainUrl = "https://newmp4movies.in"
    override var name = "Mp4moviez"
    override val hasMainPage = true
    override val hasChromecastSupport = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Anime
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest Updates",
        "$mainUrl/bollywood-hindi-movies/" to "Bollywood Movies",
        "$mainUrl/hollywood-hindi-movies/" to "Hollywood Hindi Dubbed",
        "$mainUrl/south-hindi-dubbed-movie/" to "South Hindi Dubbed",
        "$mainUrl/punjabi-movies/" to "Punjabi Movies",
        "$mainUrl/web-series/" to "Hindi Web Series",
        "$mainUrl/hq-dubbed-movies-uncut/" to "HQ Dubbed UnCut",
        "$mainUrl/animation-movies/" to "Animation Movies",
        "$mainUrl/japanese-anime/" to "Japanese Anime",
        "$mainUrl/marvel-hollywood-movies/" to "Marvel Movies",
        "$mainUrl/imdb-top-movies/" to "IMDb Top Movies"
    )

    private fun Element.toSearchResult(): SearchResponse? {
        val anchor = selectFirst("a[href]") ?: return null
        val href = fixUrl(anchor.attr("href"))
        val titleEl = selectFirst(".moviename") ?: anchor
        val rawTitle = titleEl.text().trim()
        if (rawTitle.isBlank()) return null

        val poster = fixUrlNull(selectFirst("img")?.attr("src"))
        val catText = selectFirst(".duration")?.text()?.lowercase().orEmpty()
        val isSeries = catText.contains("series") ||
            Regex("""\bS\d{1,2}\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle)

        return if (isSeries) {
            newTvSeriesSearchResponse(rawTitle, href, TvType.TvSeries) {
                posterUrl = poster
            }
        } else {
            newMovieSearchResponse(rawTitle, href, TvType.Movie) {
                posterUrl = poster
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val targetUrl = if (page <= 1) {
            request.data
        } else {
            val base = request.data.trimEnd('/')
            if (base == mainUrl) "$mainUrl/page/$page/" else "$base/page/$page/"
        }

        val doc = app.get(targetUrl, referer = mainUrl).document
        val items = doc.select("div.fl").mapNotNull { it.toSearchResult() }.distinctBy { it.url }
        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val response = app.post(
            url = "$mainUrl/index.php?do=search",
            data = mapOf(
                "do" to "search",
                "subaction" to "search",
                "story" to query
            ),
            referer = mainUrl
        )
        val doc = response.document
        val results = doc.select("div.fl").mapNotNull { it.toSearchResult() }.distinctBy { it.url }
        if (results.isNotEmpty()) return results

        val homeDoc = app.get(mainUrl).document
        return homeDoc.select("div.fl")
            .mapNotNull { it.toSearchResult() }
            .filter { it.name.contains(query, ignoreCase = true) }
    }

    private fun extractMetaValue(doc: Document, label: String): String? {
        return doc.select("div.jatt, div.jatt1").firstOrNull { el ->
            el.selectFirst("b")?.text()?.contains(label, ignoreCase = true) == true
        }?.let { el ->
            el.selectFirst("div")?.text()?.trim()
                ?: el.ownText().trim().ifBlank { null }
        }
    }

    private fun parseEpisodesFromArea(
        downloadArea: Element?,
        defaultSeason: Int,
        poster: String?
    ): List<Episode> {
        val container = downloadArea?.selectFirst(".fbs-servers") ?: downloadArea ?: return emptyList()
        val episodesMap = linkedMapOf<Int, MutableList<Pair<String, String>>>()
        var currentEp = 1

        val episodeHeaderRegex = Regex("""Episode\s*[-:]?\s*0?(\d+)""", RegexOption.IGNORE_CASE)

        for (node in container.childNodes()) {
            when (node) {
                is TextNode -> {
                    val match = episodeHeaderRegex.find(node.text())
                    if (match != null) {
                        currentEp = match.groupValues[1].toIntOrNull() ?: currentEp
                        episodesMap.putIfAbsent(currentEp, mutableListOf())
                    }
                }
                is Element -> {
                    val text = node.text()
                    val headerMatch = episodeHeaderRegex.find(text)
                    if (headerMatch != null && node.selectFirst("a[href]") == null) {
                        currentEp = headerMatch.groupValues[1].toIntOrNull() ?: currentEp
                        episodesMap.putIfAbsent(currentEp, mutableListOf())
                    }

                    node.select("a[href]").forEach { a ->
                        val href = a.attr("href").trim()
                        val label = a.selectFirst(".dll")?.text()?.trim()
                            ?: a.attr("title").trim()
                                .ifBlank { "Server" }
                        if (href.isNotBlank()) {
                            episodesMap.getOrPut(currentEp) { mutableListOf() }.add(href to label)
                        }
                    }
                }
            }
        }

        return episodesMap.entries.map { (epNum, links) ->
            val payload = links.distinctBy { it.first }.map { (href, label) ->
                mapOf("url" to href, "label" to label)
            }
            newEpisode(Json.encodeToString(payload)) {
                name = "Episode $epNum"
                season = defaultSeason
                episode = epNum
                posterUrl = poster
            }
        }
    }

    private fun buildActorData(cast: List<String>?): List<ActorData>? {
        return cast
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.map { ActorData(Actor(name = it)) }
            ?.takeIf { it.isNotEmpty() }
    }

    override suspend fun load(url: String): LoadResponse {
        val fullUrl = fixUrl(url)
        val doc = app.get(fullUrl, referer = mainUrl).document

        val rawTitle = doc.selectFirst("h2.download-update")?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore("»")?.trim()
            ?: "Untitled"

        val poster = fixUrlNull(
            doc.selectFirst("img.posterss")?.attr("src")
                ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
        )

        val plot = extractMetaValue(doc, "Movie Description")
            ?: doc.selectFirst("meta[name=description]")?.attr("content")
        val genres = extractMetaValue(doc, "Genre")
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
        val year = extractMetaValue(doc, "Year")?.toIntOrNull()
        val cast = extractMetaValue(doc, "Starcast")
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
        val actorData = buildActorData(cast)
        val durationText = extractMetaValue(doc, "Duration")
        val durationMinutes = durationText?.let { text ->
            val h = Regex("""(\d+)\s*h""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val m = Regex("""(\d+)\s*min""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            (h * 60 + m).takeIf { it > 0 }
        }

        val downloadArea = doc.selectFirst(".download-area")
        val seasonNum = Regex("""[Ss]0?(\d+)""").find(rawTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        val episodes = parseEpisodesFromArea(downloadArea, seasonNum, poster)

        val catText = extractMetaValue(doc, "Movie Category")?.lowercase().orEmpty()
        val isSeries = episodes.size > 1 ||
            catText.contains("series") ||
            rawTitle.contains("Episode", ignoreCase = true)

        return if (isSeries && episodes.isNotEmpty()) {
            newTvSeriesLoadResponse(rawTitle, fullUrl, TvType.TvSeries, episodes) {
                posterUrl = poster
                this.plot = plot
                this.tags = genres
                this.year = year
                this.actors = actorData
                this.duration = durationMinutes
            }
        } else {
            val serverLinks = downloadArea?.select(".fbs-servers .dlink a[href]")
                ?.map { it.attr("href").trim() }
                ?.filter { it.isNotBlank() }
                ?.distinct()
                .orEmpty()

            newMovieLoadResponse(rawTitle, fullUrl, TvType.Movie, serverLinks.ifEmpty { listOf(fullUrl) }) {
                posterUrl = poster
                this.plot = plot
                this.tags = genres
                this.year = year
                this.actors = actorData
                this.duration = durationMinutes
            }
        }
    }

    private suspend fun resolveFilesDl(
        filesDlUrl: String,
        referer: String,
        label: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val res = app.get(filesDlUrl, referer = referer)
        val html = res.text
        val doc = res.document

        val directUrl = Regex("""var\s+targetUrl\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)
            ?: doc.selectFirst("#downloadLinkBox")?.text()?.trim()
            ?: Regex("""https?://[^\s"'<>]+\.r2\.dev/[^\s"'<>]+""").find(html)?.value

        if (!directUrl.isNullOrBlank()) {
            val quality = parseQualityFromLabel(label)
            callback(
                newExtractorLink(
                    source = "$name R2",
                    name = label.ifBlank { "FilesDL R2" },
                    url = directUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = filesDlUrl
                    this.quality = quality
                }
            )
        }
    }

    private fun parseQualityFromLabel(label: String): Int {
        return when {
            label.contains("2160", true) || label.contains("4k", true) -> Qualities.P2160.value
            label.contains("1080", true) -> Qualities.P1080.value
            label.contains("720", true) -> Qualities.P720.value
            label.contains("480", true) -> Qualities.P480.value
            else -> Qualities.Unknown.value
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val candidates = mutableListOf<Pair<String, String>>()

        if (data.trimStart().startsWith("[")) {
            val arr = runCatching { JSONArray(data) }.getOrNull()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val u = obj.optString("url").trim()
                    val l = obj.optString("label").trim()
                    if (u.isNotBlank()) candidates.add(u to l)
                }
            }
        } else if (data.contains("filesdl.one", ignoreCase = true)) {
            candidates.add(data to "FilesDL Server")
        } else {
            val doc = app.get(data, referer = mainUrl).document
            doc.select(".fbs-servers .dlink a[href]").forEach { a ->
                val href = a.attr("href").trim()
                val label = a.selectFirst(".dll")?.text()?.trim() ?: a.attr("title").trim()
                if (href.isNotBlank()) {
                    candidates.add(href to label)
                }
            }
        }

        if (candidates.isEmpty()) return false

        candidates.distinctBy { it.first }.amap { (href, label) ->
            try {
                if (href.contains("filesdl.one", ignoreCase = true)) {
                    resolveFilesDl(href, data, label, callback)
                } else {
                    loadExtractor(href, data, subtitleCallback, callback)
                }
            } catch (_: Exception) {
                // Skip dead or expired mirror links
            }
        }

        return true
    }
}

