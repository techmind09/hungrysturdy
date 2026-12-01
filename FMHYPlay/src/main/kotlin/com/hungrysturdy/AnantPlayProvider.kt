package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

class AnantPlayProvider : MainAPI() {

    override var mainUrl = "https://v3-cinemeta.strem.io"
    private val aioBaseUrl = "https://aiometadata.elfhosted.com/stremio/c4de7c76-33cf-4043-bea0-aa539117a10d"
    private val kitsuBaseUrl = "https://anime-kitsu.strem.fun"

    private val indexUrl = "https://raw.githubusercontent.com/AnantPlay/index/main/index.json"
    private val fallbackSitesUrl = "https://raw.githubusercontent.com/AnantPlay/scraper/main/sites.json"
    private val fallbackDeeplinksUrl = "https://raw.githubusercontent.com/AnantPlay/sources/main/deeplinks.json"
    private val fallbackEventsUrl = "https://raw.githubusercontent.com/AnantPlay/scraper/main/events.json"
    private val collectionsUrl = "https://raw.githubusercontent.com/AnantPlay/scraper/main/collections.json"
    private val fallbackIptvUrl = "https://iptv-org.github.io/iptv/index.m3u"

    // Priority target servers: Movy, Cinejoy, 7movies + extra fallback domains
    private val priorityServers = listOf(
        SiteEntry("Movy", listOf("https://movy.sx")),
        SiteEntry("Cinejoy", listOf("https://cinejoy.pk")),
        SiteEntry("7movies", listOf("https://7movies.to", "https://app7movies.ac")),
        SiteEntry("Bingr", listOf("https://bingr.one"))
    )

    override var name = "AnantPlay"
    override val hasMainPage = true
    override val hasQuickSearch = false
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.Live
    )

    private data class SiteEntry(
        val name: String,
        val urls: List<String>
    )

    private data class M3uChannel(
        val title: String,
        val group: String,
        val logo: String?,
        val url: String
    )

    private data class FeedUrls(
        val sitesUrl: String,
        val deeplinksUrl: String,
        val eventsUrl: String,
        val iptvUrl: String
    )

    private val promoRegex = Regex("""/(?:promo|promos|preroll|pre-roll|bumper|bumpers)/""")
    private val carriedRegex = Regex("""[?&][^=&]+=(https?(?::|%3A)[^&]+)""", RegexOption.IGNORE_CASE)
    private val blockedHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "adservice.google.com"
    )

    override val mainPage = mainPageOf(
        "$mainUrl/catalog/movie/top.json" to "Trending Movies",
        "$mainUrl/catalog/series/top.json" to "Trending Series",
        "$mainUrl/catalog/movie/top/genre=Action.json" to "Action Movies",
        "$mainUrl/catalog/movie/top/genre=Comedy.json" to "Comedy Movies",
        "$mainUrl/catalog/movie/top/genre=Sci-Fi.json" to "Sci-Fi Movies",
        "$mainUrl/catalog/series/top/genre=Action.json" to "Action Series",
        "$aioBaseUrl/catalog/anime/mal.airing.json" to "Airing Anime",
        "anantplay://live-sports" to "Live Sports",
        "anantplay://music" to "Music",
        "brand://disney" to "Disney",
        "brand://pixar" to "Pixar",
        "brand://marvel" to "Marvel",
        "brand://starwars" to "Star Wars",
        "brand://natgeo" to "National Geographic",
        "brand://nickelodeon" to "Nickelodeon",
        "brand://cartoonnetwork" to "Cartoon Network",
        "brand://dreamworks" to "DreamWorks",
        "brand://illumination" to "Illumination",
        "brand://paramount" to "Paramount",
        "brand://universal" to "Universal",
        "brand://warner" to "Warner Bros.",
        "brand://sony" to "Sony Pictures",
        "brand://fox" to "20th Century",
        "brand://lionsgate" to "Lionsgate",
        "brand://a24" to "A24",
        "brand://ghibli" to "Studio Ghibli"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        return when {
            request.data == "anantplay://live-sports" -> {
                val items = if (page == 1) loadSportsItems() else emptyList()
                newHomePageResponse(request.name, items, hasNext = false)
            }
            request.data == "anantplay://music" -> {
                val items = if (page == 1) loadMusicItems() else emptyList()
                newHomePageResponse(request.name, items, hasNext = false)
            }
            request.data.startsWith("brand://") -> {
                val brandId = request.data.removePrefix("brand://")
                val items = if (page == 1) loadBrandTitles(brandId) else emptyList()
                newHomePageResponse(request.name, items, hasNext = false)
            }
            else -> {
                val skip = if (page <= 1) 0 else (page - 1) * 20
                val url = if (skip > 0 && request.data.endsWith(".json")) {
                    request.data.removeSuffix(".json") + "/skip=$skip.json"
                } else {
                    request.data
                }
                val text = runCatching { app.get(url, timeout = 10).text }.getOrDefault("")
                val sourceBase = if (url.startsWith(aioBaseUrl)) aioBaseUrl else mainUrl
                val items = parseMetas(text, inferType(url), sourceBase)
                newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val results = mutableListOf<SearchResponse>()

        runCatching {
            val m = app.get("$mainUrl/catalog/movie/top/search=$encoded.json", timeout = 8).text
            results.addAll(parseMetas(m, TvType.Movie, mainUrl))
        }
        runCatching {
            val s = app.get("$mainUrl/catalog/series/top/search=$encoded.json", timeout = 8).text
            results.addAll(parseMetas(s, TvType.TvSeries, mainUrl))
        }
        runCatching {
            results.addAll(loadSportsItems().filter { it.name.contains(trimmed, ignoreCase = true) })
        }
        runCatching {
            results.addAll(loadMusicItems().filter { it.name.contains(trimmed, ignoreCase = true) })
        }
        return results.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        if (url.startsWith("event::")) {
            val raw = runCatching { URLDecoder.decode(url.removePrefix("event::"), "UTF-8") }.getOrDefault("")
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
            val title = obj.optString("title").ifBlank { "Live Sport" }
            val league = obj.optString("league")
            val sport = obj.optString("sport")
            val poster = obj.optJSONArray("logos")?.optString(0)?.takeIf { it.startsWith("http") }
            val desc = buildString {
                if (sport.isNotBlank()) append(sport)
                if (league.isNotBlank()) append(if (isNotEmpty()) " · $league" else league)
            }.ifBlank { "Live sports event" }

            return newMovieLoadResponse(title, url, TvType.Live, url) {
                posterUrl = poster
                plot = desc
            }
        }

        if (url.startsWith("http") && !url.contains("/meta/")) {
            val title = url.substringAfterLast("/").substringBefore("?").ifBlank { "Live Stream" }
            return newMovieLoadResponse(title, url, TvType.Live, url) {
                plot = "Live stream via AnantPlay"
            }
        }

        val rawText = runCatching { app.get(url, timeout = 10).text }.getOrDefault("")
        val trimmed = rawText.trimStart()
        if (!trimmed.startsWith("{")) {
            throw ErrorLoadingException("Metadata not available in JSON format")
        }

        val meta = JSONObject(trimmed).optJSONObject("meta") ?: JSONObject()
        val title = meta.optString("name").ifBlank { "Untitled" }
        val poster = meta.optString("poster").takeIf { it.isNotBlank() && it.startsWith("http") }
        val background = meta.optString("background").takeIf { it.isNotBlank() && it.startsWith("http") }
        val plot = meta.optString("description").takeIf { it.isNotBlank() }
        val year = meta.optString("releaseInfo", meta.optString("year"))
            .let { Regex("""\d{4}""").find(it)?.value?.toIntOrNull() }
        val genres = meta.optJSONArray("genres")?.toStringList() ?: emptyList()

        val isSeries = url.contains("/meta/series/") || url.contains("/series/") || meta.optString("type") == "series"
        return if (isSeries) {
            val metaId = meta.optString("id").ifBlank { url.substringAfterLast("/").removeSuffix(".json") }
            val episodes = mutableListOf<Episode>()
            val videos = meta.optJSONArray("videos") ?: JSONArray()
            for (i in 0 until videos.length()) {
                val vid = videos.optJSONObject(i) ?: continue
                val season = if (!vid.isNull("imdbSeason")) vid.optInt("imdbSeason") else vid.optInt("season")
                val ep = if (!vid.isNull("imdbEpisode")) vid.optInt("imdbEpisode")
                else vid.optInt("episode", vid.optInt("number"))
                if (season >= 1 && ep >= 1) {
                    val epData = vid.optString("id").takeIf { it.isNotBlank() } ?: "$metaId:$season:$ep"
                    episodes.add(
                        newEpisode(epData) {
                            this.name = vid.optString("name", vid.optString("title")).ifBlank { "Episode $ep" }
                            this.season = season
                            this.episode = ep
                            this.posterUrl = vid.optString("thumbnail").takeIf { it.isNotBlank() && it.startsWith("http") }
                            this.description = vid.optString("overview", vid.optString("description"))
                                .takeIf { it.isNotBlank() }
                        }
                    )
                }
            }
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                posterUrl = poster
                backgroundPosterUrl = background
                this.plot = plot
                this.year = year
                this.tags = genres
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                posterUrl = poster
                backgroundPosterUrl = background
                this.plot = plot
                this.year = year
                this.tags = genres
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.isBlank()) return false

        if (data.startsWith("event::")) {
            val raw = runCatching { URLDecoder.decode(data.removePrefix("event::"), "UTF-8") }.getOrDefault("")
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return false
            val linksArr = obj.optJSONArray("links") ?: return false
            var anyEventLink = false

            for (i in 0 until linksArr.length()) {
                val linkObj = linksArr.optJSONObject(i) ?: continue
                val serverLabel = linkObj.optString("name").ifBlank { "Server ${i + 1}" }
                val targetUrl = linkObj.optString("url").trim()
                if (!targetUrl.startsWith("http")) continue

                runCatching {
                    val pageText = app.get(targetUrl, referer = targetUrl, timeout = 8).text
                    val streams = extractUrls(pageText)
                        .map { unwrapCarriedUrl(it) }
                        .filter { isValidMediaHost(it) && !isPromoUrl(it) && isStreamUrl(it) }
                        .distinct()
                        .sortedBy { streamPriority(it) }

                    if (streams.isNotEmpty()) {
                        streams.forEachIndexed { idx, sUrl ->
                            val isHls = cleanPath(sUrl).endsWith(".m3u8")
                            callback.invoke(
                                newExtractorLink(
                                    source = serverLabel,
                                    name = if (streams.size > 1) "$serverLabel #${idx + 1}" else serverLabel,
                                    url = sUrl,
                                    type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                                ) {
                                    this.referer = targetUrl
                                    this.headers = mapOf("Referer" to targetUrl)
                                }
                            )
                            anyEventLink = true
                        }
                    } else if (loadExtractor(targetUrl, targetUrl, subtitleCallback, callback)) {
                        anyEventLink = true
                    } else {
                        val embeds = extractUrls(pageText)
                            .filter { isValidMediaHost(it) && !isPromoUrl(it) }
                            .filter {
                                val low = it.lowercase()
                                low.contains("/embed") || low.contains("/e/") || low.contains("/player") || low.contains("m3u8")
                            }
                            .distinct()
                            .take(3)
                        for (emb in embeds) {
                            if (loadExtractor(emb, targetUrl, subtitleCallback, callback)) {
                                anyEventLink = true
                            }
                        }
                    }
                }
            }
            return anyEventLink
        }

        if (data.startsWith("http") && !data.contains("/meta/")) {
            val isHls = cleanPath(data).endsWith(".m3u8")
            callback.invoke(
                newExtractorLink(
                    source = "AnantPlay Live",
                    name = "Stream",
                    url = data,
                    type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = data
                    this.headers = mapOf("Referer" to data)
                }
            )
            return true
        }

        val imdbId = Regex("""tt\d+""").find(data)?.value ?: return false
        val tmdbId = resolveTmdbId(imdbId)
        val tail = data.substringAfterLast("/").removeSuffix(".json")
        val split = tail.split(":")
        val season = split.getOrNull(1)?.toIntOrNull()
        val episode = split.getOrNull(2)?.toIntOrNull()

        val feeds = resolveFeedUrls()
        val scrapedSites = parseSitesList(runCatching { app.get(feeds.sitesUrl, timeout = 8).text }.getOrDefault(""))
            .filter { site ->
                val n = site.name.lowercase()
                n.contains("movy") || n.contains("cinejoy") || n.contains("7movies") || n.contains("7 movie")
            }
        val deeplinks = runCatching {
            JSONObject(app.get(feeds.deeplinksUrl, timeout = 8).text)
        }.getOrNull()

        val targetServers = (priorityServers + scrapedSites)
            .groupBy { it.name.lowercase() }
            .map { (_, group) ->
                val mergedUrls = group.flatMap { it.urls }
                    .map { it.trim().trimEnd('/') }
                    .filter { it.startsWith("http") }
                    .distinct()
                SiteEntry(group.first().name, mergedUrls)
            }

        var addedAny = false

        for (site in targetServers) {
            val baseReferer = site.urls.firstOrNull() ?: continue
            val candidateUrls = buildServerCandidateUrls(
                serverName = site.name,
                baseUrls = site.urls,
                deeplinks = deeplinks,
                imdbId = imdbId,
                tmdbId = tmdbId,
                season = season,
                episode = episode
            )

            for (targetUrl in candidateUrls) {
                runCatching {
                    val pageText = app.get(targetUrl, referer = baseReferer, timeout = 7).text

                    extractUrls(pageText)
                        .filter { isValidMediaHost(it) && isSubtitleUrl(it) }
                        .distinct()
                        .forEach { subUrl ->
                            subtitleCallback.invoke(
                                SubtitleFile(
                                    lang = inferSubtitleLang(subUrl),
                                    url = subUrl
                                )
                            )
                        }

                    val directStreams = extractUrls(pageText)
                        .map { unwrapCarriedUrl(it) }
                        .filter { isValidMediaHost(it) && !isPromoUrl(it) && isStreamUrl(it) }
                        .distinct()
                        .sortedBy { streamPriority(it) }

                    directStreams.forEachIndexed { idx, streamUrl ->
                        val isHls = cleanPath(streamUrl).endsWith(".m3u8")
                        callback.invoke(
                            newExtractorLink(
                                source = site.name,
                                name = "${site.name} #${idx + 1}",
                                url = streamUrl,
                                type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                            ) {
                                this.referer = baseReferer
                                this.headers = mapOf("Referer" to baseReferer)
                            }
                        )
                        addedAny = true
                    }

                    val embeds = extractUrls(pageText)
                        .filter { isValidMediaHost(it) && !isPromoUrl(it) }
                        .filter {
                            val low = it.lowercase()
                            low.contains("/embed") || low.contains("/e/") || low.contains("/player") || low.contains("youtube.com") || low.contains("youtu.be")
                        }
                        .distinct()
                        .take(3)

                    for (embedUrl in embeds) {
                        runCatching {
                            if (loadExtractor(embedUrl, baseReferer, subtitleCallback, callback)) {
                                addedAny = true
                            }
                        }
                    }

                    if (!addedAny && (targetUrl.contains("/embed") || targetUrl.contains("/e/") || targetUrl.contains("/watch"))) {
                        runCatching {
                            if (loadExtractor(targetUrl, baseReferer, subtitleCallback, callback)) {
                                addedAny = true
                            }
                        }
                    }
                }
            }
        }

        return addedAny
    }

    private suspend fun resolveTmdbId(imdbId: String): String? {
        return runCatching {
            val metaText = app.get("$mainUrl/meta/movie/$imdbId.json", timeout = 5).text
            val obj = JSONObject(metaText).optJSONObject("meta")
            obj?.optString("moviedb_id")?.takeIf { it.isNotBlank() }
                ?: obj?.optString("tmdb")?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: runCatching {
            val metaText = app.get("$mainUrl/meta/series/$imdbId.json", timeout = 5).text
            val obj = JSONObject(metaText).optJSONObject("meta")
            obj?.optString("moviedb_id")?.takeIf { it.isNotBlank() }
                ?: obj?.optString("tmdb")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun buildServerCandidateUrls(
        serverName: String,
        baseUrls: List<String>,
        deeplinks: JSONObject?,
        imdbId: String,
        tmdbId: String?,
        season: Int?,
        episode: Int?
    ): List<String> {
        val result = mutableListOf<String>()
        val isTv = season != null && episode != null
        val kind = if (isTv) "tv" else "movie"

        for (base in baseUrls) {
            val cleanBase = base.trimEnd('/')
            val host = runCatching { URI(cleanBase).host?.removePrefix("www.") }.getOrNull()
            val rule = if (host != null && deeplinks != null) {
                deeplinks.optJSONObject(host)?.optString(kind)?.takeIf { it.isNotBlank() }
            } else null

            if (rule != null) {
                val resolved = rule
                    .replace("{imdb}", imdbId)
                    .replace("{tmdb}", tmdbId ?: imdbId)
                    .replace("{season}", season?.toString() ?: "")
                    .replace("{episode}", episode?.toString() ?: "")
                    .replace("{audio}", "sub")
                if (!resolved.contains("{")) {
                    val full = if (resolved.startsWith("http")) resolved else "$cleanBase/${resolved.trimStart('/')}"
                    result.add(full)
                }
            }

            when (serverName.lowercase()) {
                "movy" -> {
                    if (tmdbId != null) {
                        if (isTv) {
                            result.add("$cleanBase/tv/$tmdbId/$season/$episode")
                            result.add("$cleanBase/watch/tv/$tmdbId/$season/$episode")
                        } else {
                            result.add("$cleanBase/movie/$tmdbId")
                            result.add("$cleanBase/watch/movie/$tmdbId")
                        }
                    }
                    result.add(if (isTv) "$cleanBase/tv/$imdbId/$season/$episode" else "$cleanBase/movie/$imdbId")
                }
                "cinejoy" -> {
                    if (tmdbId != null) {
                        if (isTv) {
                            result.add("$cleanBase/watch/tv/$tmdbId/$season/$episode")
                            result.add("$cleanBase/tv/$tmdbId/$season/$episode")
                        } else {
                            result.add("$cleanBase/watch/movie/$tmdbId")
                            result.add("$cleanBase/movie/$tmdbId")
                        }
                    }
                    result.add(if (isTv) "$cleanBase/watch/tv/$imdbId/$season/$episode" else "$cleanBase/watch/movie/$imdbId")
                }
                "7movies" -> {
                    if (isTv) {
                        result.add("$cleanBase/tv/$imdbId/$season/$episode")
                        result.add("$cleanBase/embed/tv/$imdbId/$season/$episode")
                        if (tmdbId != null) result.add("$cleanBase/tv/$tmdbId/$season/$episode")
                    } else {
                        result.add("$cleanBase/movie/$imdbId")
                        result.add("$cleanBase/embed/movie/$imdbId")
                        if (tmdbId != null) result.add("$cleanBase/movie/$tmdbId")
                    }
                }
                else -> {
                    result.add(if (isTv) "$cleanBase/tv/$imdbId/$season/$episode" else "$cleanBase/movie/$imdbId")
                }
            }
        }
        return result.distinct()
    }

    private suspend fun loadBrandTitles(brandId: String): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        runCatching {
            val text = app.get(collectionsUrl, timeout = 10).text
            val platforms = JSONObject(text).optJSONObject("platforms") ?: return@runCatching
            val pKeys = platforms.keys()
            while (pKeys.hasNext()) {
                val pObj = platforms.optJSONObject(pKeys.next()) ?: continue
                val brands = pObj.optJSONArray("brands") ?: continue
                for (i in 0 until brands.length()) {
                    val bObj = brands.optJSONObject(i) ?: continue
                    if (bObj.optString("id") != brandId) continue
                    val titles = bObj.optJSONArray("titles") ?: continue
                    for (t in 0 until titles.length().coerceAtMost(40)) {
                        val item = titles.optJSONObject(t) ?: continue
                        val id = item.optString("id").trim()
                        val name = item.optString("name").trim()
                        if (id.isEmpty() || name.isEmpty()) continue
                        val poster = item.optString("poster").takeIf { it.startsWith("http") }
                        val tvType = if (item.optString("type") == "series") TvType.TvSeries else TvType.Movie
                        val pathType = if (tvType == TvType.TvSeries) "series" else "movie"
                        val metaUrl = "$mainUrl/meta/$pathType/$id.json"
                        out.add(
                            newMovieSearchResponse(name, metaUrl, tvType) {
                                posterUrl = poster
                            }
                        )
                    }
                    return out.distinctBy { it.url }
                }
            }
        }
        return out
    }

    private suspend fun loadSportsItems(): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val feeds = resolveFeedUrls()

        runCatching {
            val text = app.get(feeds.eventsUrl, timeout = 8).text
            val trimmed = text.trimStart()
            if (trimmed.startsWith("{")) {
                val root = JSONObject(trimmed)
                val arr = root.optJSONArray("events") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val ev = arr.optJSONObject(i) ?: continue
                    val title = ev.optString("title").trim()
                    if (title.isEmpty()) continue
                    val links = ev.optJSONArray("links")
                    if (links == null || links.length() == 0) continue

                    val logos = ev.optJSONArray("logos")
                    val poster = if (logos != null && logos.length() > 0) {
                        logos.optString(0).takeIf { it.startsWith("http") }
                    } else null

                    val encodedEvent = URLEncoder.encode(ev.toString(), "UTF-8")
                    out.add(
                        newMovieSearchResponse(title, "event::$encodedEvent", TvType.Live) {
                            posterUrl = poster
                        }
                    )
                }
            }
        }

        return out.distinctBy { it.name }
    }

    private suspend fun loadMusicItems(): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        val feeds = resolveFeedUrls()
        runCatching {
            val m3u = app.get(feeds.iptvUrl, timeout = 10).text
            parseM3u(m3u)
                .filter {
                    it.group.contains("music", ignoreCase = true) ||
                        it.title.contains("music", ignoreCase = true) ||
                        it.title.contains("mtv", ignoreCase = true) ||
                        it.title.contains("9xm", ignoreCase = true)
                }
                .take(30)
                .forEach { ch ->
                    out.add(
                        newMovieSearchResponse(ch.title, ch.url, TvType.Live) {
                            posterUrl = ch.logo
                        }
                    )
                }
        }
        return out.distinctBy { it.url }
    }

    private fun parseM3u(m3u: String): List<M3uChannel> {
        val list = mutableListOf<M3uChannel>()
        var currentTitle = ""
        var currentGroup = ""
        var currentLogo: String? = null
        for (raw in m3u.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:")) {
                currentGroup = Regex("""group-title="([^"]*)"""").find(line)?.groupValues?.getOrNull(1) ?: ""
                currentLogo = Regex("""tvg-logo="([^"]*)"""").find(line)?.groupValues?.getOrNull(1)?.takeIf { it.startsWith("http") }
                currentTitle = line.substringAfter(",", "").trim()
            } else if (!line.startsWith("#") && (line.startsWith("http://") || line.startsWith("https://"))) {
                if (currentTitle.isNotEmpty()) {
                    list.add(M3uChannel(currentTitle, currentGroup, currentLogo, line))
                }
                currentTitle = ""
                currentGroup = ""
                currentLogo = null
            }
        }
        return list
    }

    private suspend fun resolveFeedUrls(): FeedUrls {
        var sitesUrl = fallbackSitesUrl
        var deepUrl = fallbackDeeplinksUrl
        var eventsUrl = fallbackEventsUrl
        var iptvUrl = fallbackIptvUrl

        runCatching {
            val root = JSONObject(app.get(indexUrl, timeout = 8).text)
            val sources = root.optJSONArray("sources") ?: return@runCatching
            for (i in 0 until sources.length()) {
                val obj = sources.optJSONObject(i) ?: continue
                if (obj.optBoolean("adult")) continue
                val u = obj.optString("url").trim()
                if (!u.startsWith("http")) continue
                when (obj.optString("type")) {
                    "sites" -> sitesUrl = u
                    "deeplinks" -> deepUrl = u
                    "events" -> eventsUrl = u
                    "playlist" -> if (iptvUrl == fallbackIptvUrl) iptvUrl = u
                }
            }
        }
        return FeedUrls(sitesUrl, deepUrl, eventsUrl, iptvUrl)
    }

    private fun parseSitesList(jsonText: String): List<SiteEntry> {
        val out = mutableListOf<SiteEntry>()
        if (jsonText.isBlank()) return out
        runCatching {
            val root = JSONObject(jsonText)
            val rows = root.optJSONObject("rows") ?: return@runCatching
            val keys = rows.keys()
            while (keys.hasNext()) {
                val arr = rows.optJSONArray(keys.next()) ?: continue
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    val main = item.optString("url").trim()
                    if (name.isEmpty() || !main.startsWith("http")) continue

                    val list = mutableListOf(main)
                    val mirrors = item.optJSONArray("mirrors")
                    if (mirrors != null) {
                        for (m in 0 until mirrors.length()) {
                            val mUrl = mirrors.optString(m).trim()
                            if (mUrl.startsWith("http") && mUrl !in list) list.add(mUrl)
                        }
                    }
                    out.add(SiteEntry(name, list))
                }
            }
        }
        return out.distinctBy { it.urls.first() }
    }

    private fun plainUrl(url: String): String {
        val qIdx = url.indexOf('?')
        val hIdx = url.indexOf('#')
        val cut = when {
            qIdx >= 0 && hIdx >= 0 -> minOf(qIdx, hIdx)
            qIdx >= 0 -> qIdx
            hIdx >= 0 -> hIdx
            else -> url.length
        }
        return url.substring(0, cut)
    }

    private fun unwrapCarriedUrl(url: String): String {
        val lowerPlain = plainUrl(url).lowercase()
        val isAlreadyMedia = lowerPlain.endsWith(".m3u8") ||
            lowerPlain.endsWith(".mpd") ||
            lowerPlain.endsWith(".flv") ||
            lowerPlain.endsWith(".vtt") ||
            lowerPlain.endsWith(".srt")
        if (!isAlreadyMedia) {
            val match = carriedRegex.find(url)
            if (match != null) {
                val decoded = runCatching { URLDecoder.decode(match.groupValues[1], "UTF-8") }.getOrNull()
                if (decoded != null && decoded.startsWith("http", ignoreCase = true)) {
                    return decoded
                }
            }
        }
        return url
    }

    private fun cleanPath(url: String): String = plainUrl(unwrapCarriedUrl(url)).lowercase()

    private fun isPromoUrl(url: String): Boolean = promoRegex.containsMatchIn(cleanPath(url))

    private fun isStreamUrl(url: String): Boolean {
        val p = cleanPath(url)
        return p.endsWith(".m3u8") || p.endsWith(".mpd") || p.endsWith(".flv")
    }

    private fun isSubtitleUrl(url: String): Boolean {
        val p = cleanPath(url)
        return p.endsWith(".vtt") || p.endsWith(".srt")
    }

    private fun isValidMediaHost(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        return blockedHosts.none { host == it || host.endsWith(".$it") }
    }

    private fun streamPriority(url: String): Int {
        val p = cleanPath(url)
        val fileName = p.substringAfterLast('/')
        return when {
            p.endsWith(".mpd") -> 2
            p.endsWith(".m3u8") && fileName.contains("master") -> 0
            else -> 1
        }
    }

    private fun inferSubtitleLang(url: String): String {
        val p = cleanPath(url)
        return when {
            Regex("""(?:^|[^a-z])(hi|hin|hindi)(?:[^a-z]|$)""").containsMatchIn(p) -> "Hindi"
            Regex("""(?:^|[^a-z])(en|eng|english)(?:[^a-z]|$)""").containsMatchIn(p) -> "English"
            else -> "Subtitle"
        }
    }

    private fun extractUrls(text: String): List<String> =
        Regex("""https?://[^\s"'<>\\]+""").findAll(text).map { it.value }.toList()

    private fun inferType(url: String): TvType = when {
        url.contains("/catalog/series/") || url.contains("/meta/series/") -> TvType.TvSeries
        url.contains("/catalog/anime/") -> TvType.Anime
        else -> TvType.Movie
    }

    private fun parseMetas(jsonText: String, fallbackType: TvType, sourceBase: String): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        if (jsonText.isBlank() || !jsonText.trimStart().startsWith("{")) return out
        runCatching {
            val metas = JSONObject(jsonText).optJSONArray("metas") ?: return@runCatching
            for (i in 0 until metas.length()) {
                val item = metas.optJSONObject(i) ?: continue
                val id = item.optString("id").trim()
                val name = item.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) continue

                val poster = item.optString("poster").takeIf { it.isNotBlank() && it.startsWith("http") }
                val type = when (item.optString("type")) {
                    "series" -> TvType.TvSeries
                    "anime" -> TvType.Anime
                    "movie" -> TvType.Movie
                    else -> fallbackType
                }
                val pathType = if (type == TvType.TvSeries) "series" else "movie"

                val metaUrl = if (id.startsWith("tt")) {
                    "$mainUrl/meta/$pathType/$id.json"
                } else if (id.startsWith("kitsu:")) {
                    "$kitsuBaseUrl/meta/$pathType/${URLEncoder.encode(id, "UTF-8")}.json"
                } else {
                    "$sourceBase/meta/$pathType/${URLEncoder.encode(id, "UTF-8")}.json"
                }

                out.add(
                    newMovieSearchResponse(name, metaUrl, type) {
                        posterUrl = poster
                    }
                )
            }
        }
        return out
    }

    private fun JSONArray.toStringList(): List<String> {
        val list = mutableListOf<String>()
        for (i in 0 until length()) {
            val s = optString(i)
            if (s.isNotBlank()) list.add(s)
        }
        return list
    }
}

