package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class AnantPlayProvider : MainAPI() {

    override var mainUrl = "https://v3-cinemeta.strem.io"
    private val indexUrl = "https://raw.githubusercontent.com/AnantPlay/index/main/index.json"
    private val fallbackSitesUrl = "https://raw.githubusercontent.com/AnantPlay/scraper/main/sites.json"
    private val fallbackDeeplinksUrl = "https://raw.githubusercontent.com/AnantPlay/sources/main/deeplinks.json"

    override var name = "AnantPlay"
    override val hasMainPage = true
    override val hasQuickSearch = false
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime
    )

    data class SiteEntry(
        val name: String,
        val urls: List<String>
    )

    override val mainPage = mainPageOf(
        "$mainUrl/catalog/movie/top.json" to "Trending Movies",
        "$mainUrl/catalog/series/top.json" to "Trending Series"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val skip = if (page <= 1) 0 else (page - 1) * 20
        val url = if (skip > 0 && request.data.endsWith(".json")) {
            request.data.removeSuffix(".json") + "/skip=$skip.json"
        } else {
            request.data
        }
        val items = parseMetas(app.get(url).text, inferType(url))
        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val results = mutableListOf<SearchResponse>()
        runCatching {
            results.addAll(parseMetas(app.get("$mainUrl/catalog/movie/top/search=$encoded.json").text, TvType.Movie))
        }
        runCatching {
            results.addAll(parseMetas(app.get("$mainUrl/catalog/series/top/search=$encoded.json").text, TvType.TvSeries))
        }
        return results.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val meta = JSONObject(app.get(url).text).optJSONObject("meta") ?: JSONObject()
        val title = meta.optString("name").ifBlank { "Untitled" }
        val poster = meta.optString("poster").takeIf { it.isNotBlank() }
        val background = meta.optString("background").takeIf { it.isNotBlank() }
        val plot = meta.optString("description").takeIf { it.isNotBlank() }
        val year = meta.optString("releaseInfo", meta.optString("year"))
            .let { Regex("""\d{4}""").find(it)?.value?.toIntOrNull() }
        val genres = meta.optJSONArray("genres")?.toStringList() ?: emptyList()

        val isSeries = url.contains("/meta/series/") || url.contains("/series/") || meta.optString("type") == "series"
        return if (isSeries) {
            val imdbId = Regex("""tt\d+""").find(url)?.value ?: ""
            val episodes = mutableListOf<Episode>()
            val videos = meta.optJSONArray("videos") ?: JSONArray()
            for (i in 0 until videos.length()) {
                val vid = videos.optJSONObject(i) ?: continue
                val season = if (!vid.isNull("imdbSeason")) vid.optInt("imdbSeason") else vid.optInt("season")
                val ep = if (!vid.isNull("imdbEpisode")) vid.optInt("imdbEpisode")
                else vid.optInt("episode", vid.optInt("number"))
                if (season >= 1 && ep >= 1) {
                    val epId = vid.optString("id").ifBlank { "$imdbId:$season:$ep" }
                    episodes.add(
                        newEpisode(epId) {
                            this.name = vid.optString("name", vid.optString("title")).ifBlank { "Episode $ep" }
                            this.season = season
                            this.episode = ep
                            this.posterUrl = vid.optString("thumbnail").takeIf { it.isNotBlank() }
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
        var addedAny = false
        val imdbId = Regex("""tt\d+""").find(data)?.value ?: return false
        val tail = data.substringAfterLast("/").removeSuffix(".json")
        val split = tail.split(":")
        val season = split.getOrNull(1)?.toIntOrNull()
        val episode = split.getOrNull(2)?.toIntOrNull()

        val feeds = resolveFeedUrls()
        val sites = parseSitesList(app.get(feeds.first).text)
        val deeplinks = runCatching { JSONObject(app.get(feeds.second).text) }.getOrNull()

        // Har site aur uske mirrors par target URL bana kar extractor try karna
        for (site in sites.take(15)) {
            val candidateUrls = buildCandidateUrls(site.urls, deeplinks, imdbId, season, episode)
            for (targetUrl in candidateUrls) {
                runCatching {
                    val pageText = app.get(targetUrl, referer = site.urls.first()).text

                    // 1. Direct m3u8 / mp4 links mile to server show hoga
                    val streams = Regex("""https?://[^\s"'<>\\]+(?:\.m3u8|\.mp4)[^\s"'<>\\]*""")
                        .findAll(pageText)
                        .map { it.value }
                        .distinct()
                        .toList()

                    for ((idx, streamUrl) in streams.withIndex()) {
                        callback.invoke(
                            newExtractorLink(
                                source = site.name,
                                name = "${site.name} #${idx + 1}",
                                url = streamUrl,
                                isM3u8 = streamUrl.contains(".m3u8", ignoreCase = true)
                            ) {
                                referer = site.urls.first()
                            }
                        )
                        addedAny = true
                    }

                    // 2. Embed / hoster links mile to CloudStream extractor chalana
                    if (streams.isEmpty()) {
                        val embeds = Regex("""https?://[^\s"'<>\\]+/(?:embed|e|player)/[^\s"'<>\\]+""")
                            .findAll(pageText)
                            .map { it.value }
                            .distinct()
                            .take(3)
                        for (embedUrl in embeds) {
                            if (loadExtractor(embedUrl, site.urls.first(), subtitleCallback, callback)) {
                                addedAny = true
                            }
                        }
                    }
                }
                if (addedAny) break
            }
        }

        return addedAny
    }

    private suspend fun resolveFeedUrls(): Pair<String, String> {
        var sitesUrl = fallbackSitesUrl
        var deepUrl = fallbackDeeplinksUrl
        runCatching {
            val root = JSONObject(app.get(indexUrl).text)
            val sources = root.optJSONArray("sources") ?: return@runCatching
            for (i in 0 until sources.length()) {
                val obj = sources.optJSONObject(i) ?: continue
                when (obj.optString("type")) {
                    "sites" -> obj.optString("url").takeIf { it.startsWith("http") }?.let { sitesUrl = it }
                    "deeplinks" -> obj.optString("url").takeIf { it.startsWith("http") }?.let { deepUrl = it }
                }
            }
        }
        return sitesUrl to deepUrl
    }

    private fun parseSitesList(jsonText: String): List<SiteEntry> {
        val out = mutableListOf<SiteEntry>()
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

    private fun buildCandidateUrls(
        baseUrls: List<String>,
        deeplinks: JSONObject?,
        imdbId: String,
        season: Int?,
        episode: Int?
    ): List<String> {
        val result = mutableListOf<String>()
        val kind = if (season != null && episode != null) "tv" else "movie"

        for (base in baseUrls) {
            val host = runCatching { java.net.URI(base).host?.removePrefix("www.") }.getOrNull()
            val rule = if (host != null && deeplinks != null) {
                deeplinks.optJSONObject(host)?.optString(kind)?.takeIf { it.isNotBlank() }
            } else null

            if (rule != null) {
                val resolved = rule
                    .replace("{imdb}", imdbId)
                    .replace("{season}", season?.toString() ?: "")
                    .replace("{episode}", episode?.toString() ?: "")
                    .replace("{audio}", "sub")
                if (!resolved.contains("{")) {
                    val full = if (resolved.startsWith("http")) resolved else base.trimEnd('/') + "/" + resolved.trimStart('/')
                    result.add(full)
                }
            } else {
                val path = if (season != null && episode != null) {
                    "/tv/$imdbId/$season/$episode"
                } else {
                    "/movie/$imdbId"
                }
                result.add(base.trimEnd('/') + path)
            }
        }
        return result.distinct()
    }

    private fun inferType(url: String): TvType = when {
        url.contains("/catalog/series/") || url.contains("/meta/series/") -> TvType.TvSeries
        url.contains("/catalog/anime/") -> TvType.Anime
        else -> TvType.Movie
    }

    private fun parseMetas(jsonText: String, fallbackType: TvType): List<SearchResponse> {
        val out = mutableListOf<SearchResponse>()
        runCatching {
            val metas = JSONObject(jsonText).optJSONArray("metas") ?: return@runCatching
            for (i in 0 until metas.length()) {
                val item = metas.optJSONObject(i) ?: continue
                val id = item.optString("id").ifBlank { continue }
                val name = item.optString("name").ifBlank { continue }
                val poster = item.optString("poster").takeIf { it.isNotBlank() }
                val type = when (item.optString("type")) {
                    "series" -> TvType.TvSeries
                    "anime" -> TvType.Anime
                    "movie" -> TvType.Movie
                    else -> fallbackType
                }
                val pathType = if (type == TvType.TvSeries) "series" else "movie"
                val metaUrl = "$mainUrl/meta/$pathType/$id.json"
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

