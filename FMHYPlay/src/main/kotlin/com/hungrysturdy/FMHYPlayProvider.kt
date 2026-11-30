package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import java.net.URLEncoder

class FMHYPlayProvider : MainAPI() {
    override var mainUrl = "https://v3-cinemeta.strem.io"
    override var name = "FMHYPlay"
    override val hasMainPage = true
    override var lang = "en"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.Live
    )

    companion object {
        private const val CINEMETA = "https://v3-cinemeta.strem.io"
        private const val KITSU = "https://anime-kitsu.strem.fun"
        private const val IPTV_MAIN = "https://iptv-org.github.io/iptv/index.m3u"
        private const val IPTV_EXTRAS = "https://raw.githubusercontent.com/fmhyplay/sources/main/sources.txt"
    }

    override val mainPage = mainPageOf(
        "$CINEMETA/catalog/movie/top.json" to "Top Movies",
        "$CINEMETA/catalog/series/top.json" to "Top Series",
        "$KITSU/catalog/anime/kitsu-anime-trending.json" to "Trending Anime",
        "$KITSU/catalog/anime/kitsu-anime-airing.json" to "New Airing Anime",
        "iptv:Movies" to "Live TV · Movies",
        "iptv:Entertainment" to "Live TV · Entertainment",
        "iptv:Sports" to "Live TV · Sports",
        "iptv:News" to "Live TV · News",
        "iptv:Music" to "Live TV · Music"
    )

    // --- M3U Cache for IPTV ---
    private data class IptvChannel(
        val name: String,
        val url: String,
        val logo: String,
        val group: String,
        val ua: String,
        val ref: String
    )

    @Volatile
    private var cachedChannels: List<IptvChannel>? = null

    private suspend fun getIptvChannels(): List<IptvChannel> {
        cachedChannels?.let { return it }
        val text = runCatching { app.get(IPTV_MAIN).text }.getOrDefault("")
        val parsed = parseM3u(text)
        cachedChannels = parsed
        return parsed
    }

    private fun parseM3u(m3u: String): List<IptvChannel> {
        val list = mutableListOf<IptvChannel>()
        var name = ""
        var logo = ""
        var group = "Other"
        var ua = ""
        var ref = ""
        var active = false

        for (rawLine in m3u.lines()) {
            val line = rawLine.trim()
            if (line.startsWith("#EXTINF")) {
                active = true
                logo = extractAttr(line, "tvg-logo")
                group = extractAttr(line, "group-title").ifEmpty { "Other" }
                ua = extractAttr(line, "http-user-agent")
                ref = extractAttr(line, "http-referrer")
                name = line.substringAfterLast(",", "").trim()
            } else if (active && line.startsWith("#EXTVLCOPT:")) {
                if (line.contains("http-referrer=")) ref = line.substringAfter("http-referrer=")
                if (line.contains("http-user-agent=")) ua = line.substringAfter("http-user-agent=")
            } else if (active && line.isNotEmpty() && !line.startsWith("#")) {
                if (line.startsWith("http") && name.isNotEmpty()) {
                    list.add(IptvChannel(name, line, logo, group, ua, ref))
                }
                active = false
            }
        }
        return list
    }

    private fun extractAttr(line: String, key: String): String {
        val token = "$key=\""
        val start = line.indexOf(token)
        if (start < 0) return ""
        val end = line.indexOf('"', start + token.length)
        return if (end > start) line.substring(start + token.length, end) else ""
    }

    // --- Main Page ---
    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = request.data

        if (url.startsWith("iptv:")) {
            val cat = url.removePrefix("iptv:")
            val channels = getIptvChannels()
                .filter { it.group.split(";").any { g -> g.equals(cat, ignoreCase = true) } }
                .drop((page - 1) * 40)
                .take(40)

            val items = channels.map { ch ->
                val dataJson = JSONObject().apply {
                    put("isLive", true)
                    put("name", ch.name)
                    put("url", ch.url)
                    put("logo", ch.logo)
                    put("ua", ch.ua)
                    put("ref", ch.ref)
                }.toString()

                newLiveSearchResponse(ch.name, dataJson, TvType.Live) {
                    this.posterUrl = ch.logo.ifEmpty { null }
                }
            }
            return newHomePageResponse(request.name, items, channels.size == 40)
        }

        val pagedUrl = if (page > 1) {
            val skip = (page - 1) * 50
            url.replace(".json", "/skip=$skip.json")
        } else url

        val res = app.get(pagedUrl).text
        val metas = JSONObject(res).optJSONArray("metas") ?: return newHomePageResponse(request.name, emptyList())
        val isAnime = url.contains("kitsu")
        val isSeries = url.contains("/series/")

        val items = mutableListOf<SearchResponse>()
        for (i in 0 until metas.length()) {
            val obj = metas.getJSONObject(i)
            val id = if (isAnime) obj.optString("imdb_id").ifEmpty { obj.optString("id") } else obj.optString("id")
            val title = obj.optString("name")
            if (id.isEmpty() || title.isEmpty()) continue

            val typeStr = when {
                isAnime -> if (obj.optString("type") == "movie") "movie" else "series"
                isSeries -> "series"
                else -> "movie"
            }
            val poster = obj.optString("poster").replace("/poster/small/", "/poster/medium/")
            val dataUrl = "$CINEMETA/meta/$typeStr/$id.json"

            val tvType = when {
                isAnime -> TvType.Anime
                typeStr == "series" -> TvType.TvSeries
                else -> TvType.Movie
            }

            items.add(
                newMovieSearchResponse(title, dataUrl, tvType) {
                    this.posterUrl = poster.ifEmpty { null }
                }
            )
        }

        return newHomePageResponse(request.name, items, items.isNotEmpty())
    }

    // --- Search ---
    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val results = mutableListOf<SearchResponse>()

        // 1. Cinemeta Movies & Series
        listOf("movie", "series").forEach { type ->
            runCatching {
                val res = app.get("$CINEMETA/catalog/$type/top/search=$encoded.json").text
                val metas = JSONObject(res).optJSONArray("metas") ?: return@runCatching
                for (i in 0 until minOf(metas.length(), 15)) {
                    val obj = metas.getJSONObject(i)
                    val id = obj.optString("id")
                    val title = obj.optString("name")
                    if (id.isEmpty() || title.isEmpty()) continue

                    val poster = obj.optString("poster").replace("/poster/small/", "/poster/medium/")
                    val tvType = if (type == "series") TvType.TvSeries else TvType.Movie
                    results.add(
                        newMovieSearchResponse(title, "$CINEMETA/meta/$type/$id.json", tvType) {
                            this.posterUrl = poster.ifEmpty { null }
                        }
                    )
                }
            }
        }

        // 2. IPTV Channels Search
        val matchingChannels = getIptvChannels()
            .filter { it.name.contains(query, ignoreCase = true) }
            .take(15)

        matchingChannels.forEach { ch ->
            val dataJson = JSONObject().apply {
                put("isLive", true)
                put("name", ch.name)
                put("url", ch.url)
                put("logo", ch.logo)
                put("ua", ch.ua)
                put("ref", ch.ref)
            }.toString()

            results.add(
                newLiveSearchResponse(ch.name, dataJson, TvType.Live) {
                    this.posterUrl = ch.logo.ifEmpty { null }
                }
            )
        }

        return results
    }

    // --- Load ---
    override suspend fun load(url: String): LoadResponse {
        // Live TV Channel
        if (url.trim().startsWith("{")) {
            val obj = JSONObject(url)
            val title = obj.optString("name", "Live TV")
            val logo = obj.optString("logo")
            return newLiveStreamLoadResponse(title, url, url) {
                this.posterUrl = logo.ifEmpty { null }
            }
        }

        // Cinemeta Movie / Series
        val res = app.get(url).text
        val meta = JSONObject(res).getJSONObject("meta")
        val id = meta.optString("id")
        val tmdbId = meta.optInt("moviedb_id", 0).let { if (it > 0) it.toString() else "" }
        val type = meta.optString("type", "movie")
        val title = meta.optString("name")
        val poster = meta.optString("poster").replace("/poster/small/", "/poster/medium/")
        val bg = meta.optString("background")
        val plot = meta.optString("description")
        val year = Regex("\\d{4}").find(meta.optString("releaseInfo", meta.optString("year")))?.value?.toIntOrNull()

        if (type == "series") {
            val videos = meta.optJSONArray("videos")
            val episodes = mutableListOf<Episode>()
            if (videos != null) {
                for (i in 0 until videos.length()) {
                    val ep = videos.getJSONObject(i)
                    val s = ep.optInt("season", 0)
                    val e = ep.optInt("episode", ep.optInt("number", 0))
                    if (s < 1 || e < 1) continue

                    val epData = JSONObject().apply {
                        put("type", "series")
                        put("imdb", id)
                        put("tmdb", tmdbId)
                        put("season", s)
                        put("episode", e)
                    }.toString()

                    episodes.add(
                        newEpisode(epData) {
                            this.name = ep.optString("name", ep.optString("title", "Episode $e"))
                            this.season = s
                            this.episode = e
                            this.posterUrl = ep.optString("thumbnail").ifEmpty { null }
                            this.description = ep.optString("overview", ep.optString("description"))
                        }
                    )
                }
            }
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster.ifEmpty { null }
                this.backgroundPosterUrl = bg.ifEmpty { null }
                this.plot = plot
                this.year = year
            }
        }

        val movieData = JSONObject().apply {
            put("type", "movie")
            put("imdb", id)
            put("tmdb", tmdbId)
        }.toString()

        return newMovieLoadResponse(title, url, TvType.Movie, movieData) {
            this.posterUrl = poster.ifEmpty { null }
            this.backgroundPosterUrl = bg.ifEmpty { null }
            this.plot = plot
            this.year = year
        }
    }

    // --- Load Links ---
    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val obj = JSONObject(data)

        // 1. Direct IPTV Stream (from Iptv.java)
        if (obj.optBoolean("isLive", false)) {
            val streamUrl = obj.getString("url")
            val name = obj.optString("name", "Live")
            val ua = obj.optString("ua")
            val ref = obj.optString("ref")
            val headers = mutableMapOf<String, String>()
            if (ua.isNotEmpty()) headers["User-Agent"] = ua
            if (ref.isNotEmpty()) headers["Referer"] = ref

            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = name,
                    url = streamUrl,
                    type = if (streamUrl.contains(".mpd", true)) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
                ) {
                    this.referer = ref
                    this.headers = headers
                    this.quality = Qualities.Unknown.value
                }
            )
            return true
        }

        // 2. Movies / Series (FMHYPlay uses WebView sniffing on third-party sites.
        //    Pass imdb/tmdb/season/episode to your preferred embed extractors here)
        val imdb = obj.optString("imdb")
        val tmdb = obj.optString("tmdb")
        val type = obj.optString("type")
        val season = obj.optInt("season", 1)
        val episode = obj.optInt("episode", 1)

        val embedUrls = mutableListOf<String>()
        if (type == "movie") {
            if (imdb.isNotEmpty()) embedUrls.add("https://vidsrc.cc/v2/embed/movie/$imdb")
            if (tmdb.isNotEmpty()) embedUrls.add("https://vidsrc.to/embed/movie/$tmdb")
        } else {
            if (imdb.isNotEmpty()) embedUrls.add("https://vidsrc.cc/v2/embed/tv/$imdb/$season/$episode")
            if (tmdb.isNotEmpty()) embedUrls.add("https://vidsrc.to/embed/tv/$tmdb/$season/$episode")
        }

        embedUrls.forEach { embed ->
            loadExtractor(embed, mainUrl, subtitleCallback, callback)
        }

        return true
    }
}
