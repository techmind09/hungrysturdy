package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

class MovieFoxSflixProvider : MainAPI() {
    override var mainUrl = "https://sflix.film"
    override var name = "MovieFox"
    override var lang = "en"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)
    private val host = "https://repo-ten-dusky-76.vercel.app"

    override val mainPage = mainPageOf(
        "movie|featured" to "Featured",
        "movie|trending" to "Trending Now",
        "movie|upcoming" to "Coming Soon",
        "movie|cinema" to "Cinema",
        "movie|popular_movies" to "Popular Movies",
        "movie|action_thriller" to "Action & Thriller",
        "movie|hollywood" to "Hollywood",
        "movie|bollywood" to "Bollywood",
        "movie|south_indian" to "South Indian",
        "movie|punjabi" to "Trending Punjabi",
        "series|top_series" to "Top Series",
        "series|indian_drama" to "Indian Drama",
        "series|short_tv" to "Hot Short TV",
        "series|kdrama" to "K-Drama",
        "series|cdrama" to "C-Drama",
        "series|anime" to "Top Anime",
        "series|turkish_drama" to "Turkish Drama",
        "series|western_tv" to "Western TV"
    )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun endpoint(resource: String, type: String, id: String) =
        "$host/$resource/$type/${enc(id)}.json"
    private suspend fun json(url: String): JSONObject =
        JSONObject(app.get(url, timeout = 55000).text)

    private fun results(array: JSONArray?, type: String): List<SearchResponse> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id")
            val title = item.optString("name")
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            val kind = if (item.optString("type") == "series") "series" else type
            newMovieSearchResponse(title, endpoint("meta", kind, id),
                if (kind == "series") TvType.TvSeries else TvType.Movie) {
                posterUrl = item.optString("poster").takeIf { it.isNotBlank() && it != "null" }
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val parts = request.data.split("|")
        val type = parts[0]
        val key = parts[1]
        val extra = if (page > 1) "/skip=" + ((page - 1) * 20) else ""
        val url = "$host/catalog/$type/sflix-$key$extra.json"
        val items = runCatching { results(json(url).optJSONArray("metas"), type) }.getOrDefault(emptyList())
        return newHomePageResponse(listOf(HomePageList(request.name, items)), hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = enc(query)
        return listOf("movie" to "featured", "series" to "top_series").flatMap { (type, key) ->
            runCatching {
                results(json("$host/catalog/$type/sflix-$key/search=$q.json").optJSONArray("metas"), type)
            }.getOrDefault(emptyList())
        }.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val meta = json(url).getJSONObject("meta")
        val id = meta.getString("id")
        val type = meta.optString("type", "movie")
        val title = meta.getString("name")
        val poster = meta.optString("poster").takeIf { it.isNotBlank() && it != "null" }
        val plotText = meta.optString("description").takeIf { it.isNotBlank() }
        val stream = endpoint("stream", type, id)
        if (type == "series") {
            val videos = meta.optJSONArray("videos") ?: JSONArray()
            val episodes = (0 until videos.length()).mapNotNull { i ->
                val v = videos.optJSONObject(i) ?: return@mapNotNull null
                val vid = v.optString("id")
                if (vid.isBlank()) return@mapNotNull null
                newEpisode(endpoint("stream", "series", vid)) {
                    name = v.optString("title").takeIf { it.isNotBlank() }
                    season = v.optInt("season", 1)
                    episode = v.optInt("episode", 1)
                }
            }
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                posterUrl = poster
                plot = plotText
            }
        }
        return newMovieLoadResponse(title, url, TvType.Movie, stream) {
            posterUrl = poster
            plot = plotText
        }
    }

    override suspend fun loadLinks(
        data: String, isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val streams = runCatching { json(data).optJSONArray("streams") }.getOrNull() ?: return false
        var found = false
        for (i in 0 until streams.length()) {
            val item = streams.optJSONObject(i) ?: continue
            val url = item.optString("url")
            if (!url.startsWith("https://") && !url.startsWith("http://")) continue
            val hdr = item.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")
            val headers = mutableMapOf<String, String>()
            hdr?.keys()?.forEach { key -> headers[key] = hdr.optString(key) }
            val kind = when {
                url.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                url.contains(".mpd", true) -> ExtractorLinkType.DASH
                else -> ExtractorLinkType.VIDEO
            }
            callback(newExtractorLink(name, item.optString("name", name), url, type = kind) {
                this.headers = headers
            })
            found = true
        }
        return found
    }
}
