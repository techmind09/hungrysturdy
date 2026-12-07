package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

class WatchDramaProvider : MainAPI() {

    override var name = "WatchDrama"
    override var mainUrl = "https://watchdrama.app"
    override var lang = "en"

    override val hasMainPage = true
    override val hasQuickSearch = false
    override val instantLinkLoading = true
    override val hasChromecastSupport = true
    override val hasDownloadSupport = true

    override val supportedTypes = setOf(
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Movie
    )

    private val requestHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
        "Cache-Control" to "no-cache"
    )

    // ---------------------------------------------------------
    // MAIN PAGE — WatchDrama native + HindiDrama-style categories
    // ---------------------------------------------------------
    override val mainPage = mainPageOf(
        // WatchDrama native
        mainUrl to "Home",
        "$mainUrl/genre/romance" to "Romance",
        "$mainUrl/genre/revenge" to "Revenge",
        "$mainUrl/genre/billionaire" to "Billionaire",
        "$mainUrl/genre/ceo" to "CEO & Office",
        "$mainUrl/genre/hidden-identity" to "Hidden Identity",
        "$mainUrl/genre/rebirth" to "Rebirth & Time Travel",
        "$mainUrl/genre/werewolf" to "Werewolf",
        "$mainUrl/genre/fantasy" to "Fantasy",
        "$mainUrl/genre/historical" to "Historical",
        "$mainUrl/genre/secret-baby" to "Secret Baby",
        "$mainUrl/genre/family" to "Family Drama",
        "$mainUrl/genre/strong-heroine" to "Strong Heroine",
        "$mainUrl/genre/action" to "Action",
        "$mainUrl/genre/thriller" to "Thriller & Horror",
        "$mainUrl/genre/anime" to "Anime",
        "$mainUrl/genre/dubbed" to "English Dubbed",

        // HindiDrama-style extra categories (DashReels API)
        "dashreels://popular" to "DashReels - Popular",
        "dashreels://top" to "DashReels - Top Rank",
        "dashreels://new" to "DashReels - New",
        "dashreels://indian" to "DashReels - Indian",
        "dashreels://dubbed" to "DashReels - Dubbed"
    )

    data class StreamData(
        val url: String = "",
        val referer: String = ""
    )

    data class ParsedEpisode(
        val number: Int,
        val episodeId: String,
        val title: String,
        val thumbnailUrl: String,
        val streamUrl: String
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        // DashReels category handling
        if (request.data.startsWith("dashreels://", ignoreCase = true)) {
            val tabId = request.data.substringAfter("dashreels://").trim()
            return getDashReelsMainPage(tabId, request.name)
        }

        if (page > 1) {
            return newHomePageResponse(emptyList(), false)
        }

        val targetUrl = request.data.takeIf { it.isNotBlank() } ?: mainUrl

        val response = runCatching {
            app.get(
                url = targetUrl,
                headers = requestHeaders,
                referer = "$mainUrl/"
            )
        }.getOrElse {
            throw ErrorLoadingException("WatchDrama is unavailable: ${it.message ?: "request failed"}")
        }

        val document = response.document

        if (targetUrl.trimEnd('/') == mainUrl.trimEnd('/')) {
            val sections = parseHomeSections(document)
            if (sections.isNotEmpty()) {
                return newHomePageResponse(sections, false)
            }
        }

        val items = parseCardsFromDocument(document)
        if (items.isEmpty()) {
            throw ErrorLoadingException("No dramas found on ${request.name}")
        }

        return newHomePageResponse(request.name, items, false)
    }

    // ---------------------------------------------------------
    // DashReels main page helper (added from HindiDramaProvider)
    // ---------------------------------------------------------
    private suspend fun getDashReelsMainPage(tabId: String, sectionName: String): HomePageResponse {
        val dashApiBase = "https://lb.dashtoon.ai/reels/api"
        val dashReelsUrl = "https://dashreels.com"
        val items = mutableListOf<SearchResponse>()
        val cleanTabName = sectionName.removePrefix("DashReels - ").trim()

        runCatching {
            val res = app.get(
                url = "$dashApiBase/v2/home?loadAllTabs=true&invalidateCache=false",
                headers = mapOf(
                    "x-tenant" to "reels",
                    "device-properties" to "Country:IN, Version:1.2.72",
                    "Origin" to dashReelsUrl,
                    "Referer" to "$dashReelsUrl/"
                )
            ).text

            val root = org.json.JSONObject(res)
            val showsMap = mutableMapOf<String, org.json.JSONObject>()
            val showsArr = root.optJSONArray("shows") ?: org.json.JSONArray()
            for (i in 0 until showsArr.length()) {
                val sObj = showsArr.optJSONObject(i) ?: continue
                val sId = sObj.optString("id")
                if (sId.isNotBlank()) showsMap[sId] = sObj
            }

            val tabs = root.optJSONArray("tabs") ?: org.json.JSONArray()
            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i) ?: continue
                val id = tab.optString("id")
                val nameStr = tab.optString("displayName")
                if (!id.equals(tabId, ignoreCase = true) && !nameStr.equals(cleanTabName, ignoreCase = true)) continue

                val sections = tab.optJSONArray("sections") ?: org.json.JSONArray()
                for (s in 0 until sections.length()) {
                    val sec = sections.optJSONObject(s) ?: continue
                    val entityIds = sec.optJSONArray("entityIds") ?: continue
                    for (e in 0 until entityIds.length()) {
                        val showId = entityIds.optString(e)
                        val showObj = showsMap[showId] ?: continue
                        val title = showObj.optString("name").ifBlank { showObj.optString("title") }
                        if (title.isBlank()) continue
                        val poster = showObj.optString("posterUrl").ifBlank {
                            showObj.optString("thumbnailUrl").ifBlank { null }
                        }
                        items.add(
                            newTvSeriesSearchResponse(title, "$dashReelsUrl/series/$showId", TvType.TvSeries) {
                                this.posterUrl = poster
                            }
                        )
                    }
                }
            }
        }

        return newHomePageResponse(
            list = HomePageList(name = sectionName, list = items.distinctBy { it.url }, isHorizontalImages = false),
            hasNext = false
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
            .replace("+", "%20")
        val searchUrl = "$mainUrl/search?q=$encodedQuery"

        val response = runCatching {
            app.get(
                url = searchUrl,
                headers = requestHeaders,
                referer = "$mainUrl/"
            )
        }.getOrElse {
            throw ErrorLoadingException("Search failed: ${it.message ?: "request failed"}")
        }

        return parseCardsFromDocument(response.document)
    }

    override suspend fun load(url: String): LoadResponse? {
        val response = runCatching {
            app.get(
                url = url,
                headers = requestHeaders,
                referer = "$mainUrl/"
            )
        }.getOrElse {
            throw ErrorLoadingException("Unable to open drama: ${it.message ?: "request failed"}")
        }

        val document = response.document
        val normalizedHtml = response.text.replace("\\\"", "\"")

        val videoStart = normalizedHtml.indexOf("\"video\":{")
        val episodesStart = normalizedHtml.indexOf(
            "\"episodes\":[",
            startIndex = if (videoStart >= 0) videoStart else 0
        )

        val videoPart = when {
            videoStart >= 0 && episodesStart > videoStart -> normalizedHtml.substring(videoStart, episodesStart)
            videoStart >= 0 -> normalizedHtml.substring(videoStart)
            else -> normalizedHtml
        }

        val title = document.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: extractJsonString(videoPart, "title")
            ?: "WatchDrama"

        val posterUrl = document.selectFirst("meta[property=og:image]")?.attr("content")?.trim()?.takeIf { it.isNotBlank() }
            ?: extractJsonString(videoPart, "posterUrl")

        val description = extractJsonString(videoPart, "description")
            ?: document.selectFirst("meta[name=description]")?.attr("content")?.trim()
            ?: ""

        val category = extractJsonString(videoPart, "category")
        val provider = extractJsonString(videoPart, "providerLabel")
            ?: extractJsonString(videoPart, "provider")
        val genres = extractJsonStringArray(normalizedHtml, "genres")

        val parsedEpisodes = parseEpisodes(normalizedHtml)
        if (parsedEpisodes.isEmpty()) {
            throw ErrorLoadingException("No episodes found for $title")
        }

        val episodes = parsedEpisodes
            .sortedBy { it.number }
            .map { ep ->
                val streamData = StreamData(ep.streamUrl, url)
                newEpisode(AppUtils.toJson(streamData)) {
                    this.name = ep.title.ifBlank { "Episode ${ep.number + 1}" }
                    this.season = 1
                    this.episode = ep.number + 1
                }
            }

        val recommendations = parseRecommendations(document)

        val allTags = buildList {
            category?.takeIf { it.isNotBlank() }?.let { add(it) }
            genres.forEach { add(it) }
            provider?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.distinct()

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
            this.posterUrl = posterUrl
            this.plot = description
            this.tags = allTags
            this.recommendations = recommendations
        }
    }

    // ---------------------------------------------------------
    // LOAD LINKS — native stream + fallback multi-server aggregation
    // ---------------------------------------------------------
    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val streamData = runCatching {
            AppUtils.parseJson<StreamData>(data)
        }.getOrNull()

        val streamUrl = streamData?.url?.takeIf { it.isNotBlank() } ?: data.trim()
        if (!streamUrl.startsWith("http")) {
            return false
        }

        val referer = streamData?.referer?.takeIf { it.isNotBlank() } ?: "$mainUrl/"
        val quality = extractQuality(streamUrl)

        // Primary WatchDrama stream
        callback.invoke(
            newExtractorLink(
                source = name,
                name = "WatchDrama ${quality}p",
                url = streamUrl
            ) {
                this.referer = referer
                this.quality = quality
            }
        )

        // Fallback: try loadExtractor for other server formats
        var found = true
        runCatching {
            loadExtractor(streamUrl, referer, subtitleCallback, callback)
        }

        return found
    }

    private fun parseHomeSections(document: Document): List<HomePageList> {
        val result = ArrayList<HomePageList>()

        document.select("section").forEach { section ->
            val ariaLabel = section.attr("aria-label").trim()
            if (ariaLabel.equals("Featured dramas", ignoreCase = true)) {
                return@forEach
            }

            val heading = section.selectFirst("h2")?.text()?.trim() ?: ""
            if (heading.isBlank()) {
                return@forEach
            }

            val items = section.select("a[href]")
                .asSequence()
                .filter { it.attr("href").trim().startsWith("/watch/") }
                .mapNotNull(::parseCard)
                .distinctBy { it.url }
                .toList()

            if (items.isNotEmpty()) {
                result.add(HomePageList(heading, items))
            }
        }

        return result
    }

    private fun parseCardsFromDocument(document: Document): List<SearchResponse> {
        return document.select("a[href]")
            .asSequence()
            .filter { it.attr("href").trim().startsWith("/watch/") }
            .mapNotNull(::parseCard)
            .distinctBy { it.url }
            .toList()
    }

    private fun parseCard(element: Element): SearchResponse? {
        val href = element.attr("href").trim().takeIf { it.startsWith("/watch/") } ?: return null

        val title = when {
            !element.selectFirst(".card-title")?.text()?.trim().isNullOrBlank() -> {
                element.selectFirst(".card-title")?.text()?.trim().orEmpty()
            }
            element.selectFirst("img[alt]")?.attr("alt")?.trim()?.isNotBlank() == true -> {
                element.selectFirst("img[alt]")?.attr("alt")?.trim().orEmpty()
            }
            else -> {
                val aria = element.attr("aria-label").trim()
                aria.replace(Regex("^Number\\s+\\d+:\\s*", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("^(Play|Show)\\s+", RegexOption.IGNORE_CASE), "")
                    .trim()
            }
        }

        if (title.isBlank()) {
            return null
        }

        val poster = element.selectFirst("img.card-img")?.attr("src")?.trim()?.takeIf { it.isNotBlank() }
            ?: element.selectFirst("img[src]")?.attr("src")?.trim()

        return newTvSeriesSearchResponse(title, fixUrl(href), TvType.TvSeries) {
            this.posterUrl = poster
        }
    }

    private fun parseRecommendations(document: Document): List<SearchResponse> {
        val section = document.select("section").firstOrNull { element ->
            element.selectFirst("h2")?.text()?.trim()?.equals("More Like This", ignoreCase = true) == true
        } ?: return emptyList()

        return section.select("a[href]")
            .asSequence()
            .filter { it.attr("href").trim().startsWith("/watch/") }
            .mapNotNull(::parseCard)
            .distinctBy { it.url }
            .toList()
    }

    private fun parseEpisodes(html: String): List<ParsedEpisode> {
        val regex = Regex(
            """"number"\s*:\s*(\d+)\s*,\s*"episodeId"\s*:\s*"([^"]*)"\s*,\s*"title"\s*:\s*"([^"]*)"\s*,\s*"thumbnailUrl"\s*:\s*"([^"]*)"\s*,\s*"streamUrl"\s*:\s*"([^"]+)"""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )

        return regex.findAll(html)
            .mapNotNull { match ->
                val number = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
                val episodeId = match.groupValues.getOrNull(2)?.unescapeJson() ?: ""
                val title = match.groupValues.getOrNull(3)?.unescapeJson() ?: ""
                val thumbnailUrl = match.groupValues.getOrNull(4)?.unescapeJson() ?: ""
                val streamUrl = match.groupValues.getOrNull(5)?.unescapeJson() ?: ""

                if (episodeId.isBlank() || streamUrl.isBlank()) {
                    return@mapNotNull null
                }

                ParsedEpisode(
                    number = number,
                    episodeId = episodeId,
                    title = title,
                    thumbnailUrl = thumbnailUrl,
                    streamUrl = streamUrl
                )
            }
            .distinctBy { it.number to it.episodeId }
            .toList()
    }

    private fun extractJsonString(source: String, key: String): String? {
        val regex = Regex(
            "\"${Regex.escape(key)}\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        return regex.find(source)
            ?.groupValues
            ?.getOrNull(1)
            ?.unescapeJson()
            ?.takeIf { it.isNotBlank() }
    }

    private fun extractJsonStringArray(source: String, key: String): List<String> {
        val arrayRegex = Regex(
            "\"${Regex.escape(key)}\"\\s*:\\s*\\[([^\\]]*)\\]",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        val content = arrayRegex.find(source)?.groupValues?.getOrNull(1) ?: return emptyList()

        return Regex("\"([^\"]*)\"")
            .findAll(content)
            .map { it.groupValues[1].unescapeJson() }
            .filter { it.isNotBlank() }
            .toList()
    }

    private fun String.unescapeJson(): String {
        var result = this
            .replace("\\/", "/")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\b", "\b")
            .replace("\\f", "\u000C")
            .replace("\\\\", "\\")

        result = Regex("""\\u([0-9a-fA-F]{4})""").replace(result) { match ->
            match.groupValues.getOrNull(1)
                ?.toIntOrNull(16)
                ?.toChar()
                ?.toString()
                ?: match.value
        }

        return result
    }

    private fun extractQuality(url: String): Int {
        val quality = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
            .find(url)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()

        return quality?.takeIf { it > 0 } ?: Qualities.Unknown.value
    }
}
