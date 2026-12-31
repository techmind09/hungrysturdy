package com.hungrysturdy

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Element
import java.net.URLEncoder
import java.util.Collections

private const val TAG = "CineGoHD"

class Play4uExtractor : ExtractorApi() {
    override val name = "Play4u"
    override val mainUrl = "https://play4u.top"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val effectiveReferer = referer ?: mainUrl
        try {
            val res = app.get(
                url,
                referer = effectiveReferer,
                headers = mapOf("User-Agent" to USER_AGENT)
            )
            val body = res.text

            val mediaRegex = Regex(
                """https?://[^\s"'<>\\]+\.(?:m3u8|mp4|mkv)(?:\?[^\s"'<>\\]*)?""",
                RegexOption.IGNORE_CASE
            )
            val foundUrls = mediaRegex.findAll(body)
                .map { it.value.replace("\\/", "/").replace("\\u0026", "&") }
                .distinct()
                .toList()

            for (mediaUrl in foundUrls) {
                val isHls = mediaUrl.contains(".m3u8", ignoreCase = true)
                callback(
                    newExtractorLink(
                        source = name,
                        name = if (isHls) "$name HLS" else "$name Direct",
                        url = mediaUrl,
                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = url
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf(
                            "User-Agent" to USER_AGENT,
                            "Referer" to url
                        )
                    }
                )
            }

            if (foundUrls.isEmpty()) {
                val doc = res.document
                val iframes = doc.select("iframe[src]")
                    .map { fixUrl(it.attr("src")) }
                    .filter { it.startsWith("http") && it != url }
                    .distinct()

                for (iframeUrl in iframes) {
                    loadExtractor(iframeUrl, url, subtitleCallback, callback)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Play4uExtractor error for $url: ${e.message}")
        }
    }
}

class CineGoHDProvider : MainAPI() {
    override var mainUrl = "https://cinegohd.top"
    override var name = "CineGoHD"
    override val hasMainPage = true
    override var lang = "en"
    override val hasQuickSearch = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AsianDrama,
        TvType.Documentary
    )

    private val tmdbPosterBase = "https://image.tmdb.org/t/p/w500"
    private val tmdbBackdropBase = "https://image.tmdb.org/t/p/w1280"
    private val bingeBase = "https://bingeapi.st"

    override val mainPage = mainPageOf(
        // --- Home Shelves & Highlights ---
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=trending&c=IN&days=30&provider=0" to "Trending Worldwide",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=ott&c=IN&days=30&provider=0" to "Latest OTT Releases (30 Days)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=ott&c=IN&days=7&provider=0" to "New on OTT (This Week)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=cinema&c=IN&days=30&provider=0" to "Recently in Theaters",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=top&c=IN&days=30&provider=0" to "Top 10 Movies (India)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=tvtop&c=IN&days=30&provider=0" to "Top 10 TV Shows (India)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=top&c=US&days=30&provider=0" to "Top 10 Movies (US)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=episodes&c=IN&days=30&provider=0" to "New Episodes & Seasons",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=rated&c=IN&days=30&provider=0" to "Top Rated of All Time",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=soon&c=IN&days=30&provider=0" to "Coming Soon",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=gems&c=IN&days=30&provider=0" to "Hidden Gems",

        // --- Regional & Language Categories ---
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_original_language=en&sort_by=popularity.desc" to "Hollywood Movies",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_original_language=hi&sort_by=popularity.desc" to "Bollywood (Hindi)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=south&c=IN&days=30&provider=0" to "South Indian Movies",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_original_language=bn&sort_by=popularity.desc" to "Dhallywood (Bangla)",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=korea&c=IN&days=30&provider=0" to "Korean Drama",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=anime&c=IN&days=30&provider=0" to "Anime",
        "$mainUrl/wp-json/cinego-home/v1/shelf?s=world&c=IN&days=30&provider=0" to "International Cinema",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/tv/popular" to "Popular TV Shows",

        // --- OTT Platforms ---
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D8%26sort_by%3Dpopularity.desc" to "OTT: Netflix",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D119%26sort_by%3Dpopularity.desc" to "OTT: Amazon Prime Video",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D337%26sort_by%3Dpopularity.desc" to "OTT: Disney Plus",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D2336%26sort_by%3Dpopularity.desc" to "OTT: JioHotstar",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D1899%26sort_by%3Dpopularity.desc" to "OTT: HBO Max",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D350%26sort_by%3Dpopularity.desc" to "OTT: Apple TV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D15%26sort_by%3Dpopularity.desc" to "OTT: Hulu",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D531%26sort_by%3Dpopularity.desc" to "OTT: Paramount Plus",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D283%26sort_by%3Dpopularity.desc" to "OTT: Crunchyroll",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D232%26sort_by%3Dpopularity.desc" to "OTT: Zee5",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D237%26sort_by%3Dpopularity.desc" to "OTT: Sony LIV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D315%26sort_by%3Dpopularity.desc" to "OTT: Hoichoi",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D386%26sort_by%3Dpopularity.desc" to "OTT: Peacock Premium",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D11%26sort_by%3Dpopularity.desc" to "OTT: MUBI",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D344%26sort_by%3Dpopularity.desc" to "OTT: Rakuten Viki",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D73%26sort_by%3Dpopularity.desc" to "OTT: Tubi TV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D300%26sort_by%3Dpopularity.desc" to "OTT: Pluto TV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D524%26sort_by%3Dpopularity.desc" to "OTT: Discovery+",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DAE%26with_watch_providers%3D1715%26sort_by%3Dpopularity.desc" to "OTT: Shahid VIP",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DPH%26with_watch_providers%3D158%26sort_by%3Dpopularity.desc" to "OTT: Viu",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D581%26sort_by%3Dpopularity.desc" to "OTT: iQIYI",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D532%26sort_by%3Dpopularity.desc" to "OTT: aha",

        // --- All Genres ---
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=28&sort_by=popularity.desc" to "Genre: Action",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=12&sort_by=popularity.desc" to "Genre: Adventure",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=16&sort_by=popularity.desc" to "Genre: Animation",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=35&sort_by=popularity.desc" to "Genre: Comedy",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=80&sort_by=popularity.desc" to "Genre: Crime",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=99&sort_by=popularity.desc" to "Genre: Documentary",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=18&sort_by=popularity.desc" to "Genre: Drama",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=10751&sort_by=popularity.desc" to "Genre: Family",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=14&sort_by=popularity.desc" to "Genre: Fantasy",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=36&sort_by=popularity.desc" to "Genre: History",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=27&sort_by=popularity.desc" to "Genre: Horror",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=10402&sort_by=popularity.desc" to "Genre: Music",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=9648&sort_by=popularity.desc" to "Genre: Mystery",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=10749&sort_by=popularity.desc" to "Genre: Romance",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=878&sort_by=popularity.desc" to "Genre: Sci-Fi",
        "$mainUrl/wp-json/cinego/v1/feed?feed=/discover/movie&with_genres=53&sort_by=popularity.desc" to "Genre: Thriller"
    )

    private fun resolveImageUrl(path: String?, base: String = tmdbPosterBase): String? {
        val clean = path?.trim().orEmpty()
        if (clean.isEmpty() || clean.equals("null", ignoreCase = true)) return null
        return when {
            clean.startsWith("http://") || clean.startsWith("https://") -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> "$base$clean"
            else -> fixUrl(clean)
        }
    }

    private fun inferTvType(requestName: String, requestUrl: String, isTv: Boolean): TvType {
        val lower = requestName.lowercase()
        return when {
            lower.contains("anime") || lower.contains("crunchyroll") -> TvType.Anime
            lower.contains("korean") || lower.contains("drama") || requestUrl.contains("s=korea") -> TvType.AsianDrama
            lower.contains("documentary") || requestUrl.contains("with_genres=99") -> TvType.Documentary
            isTv -> TvType.TvSeries
            else -> TvType.Movie
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = when {
            request.data.contains("/wp-json/cinego-home/v1/filmography") -> request.data
            request.data.contains("/wp-json/cinego/v1/ott") -> "${request.data}%26page%3D$page"
            request.data.contains("filters=") && request.data.contains("page%3D") ->
                request.data.replace(Regex("page%3D\\d+"), "page%3D$page")
            request.data.contains("?") -> "${request.data}&page=$page"
            else -> "${request.data}?page=$page"
        }

        val items = mutableListOf<SearchResponse>()
        var totalPages = Int.MAX_VALUE

        try {
            val responseText = app.get(url, referer = mainUrl).text.trim()
            when {
                responseText.startsWith("[") -> {
                    val array = JSONArray(responseText)
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        parseShelfItem(obj, request.name, request.data)?.let { items.add(it) }
                    }
                }
                responseText.startsWith("{") -> {
                    val obj = JSONObject(responseText)
                    when {
                        obj.has("films") -> {
                            val personName = obj.optString("name").trim()
                            val films = obj.optJSONArray("films") ?: JSONArray()
                            for (i in 0 until films.length()) {
                                val filmObj = films.optJSONObject(i) ?: continue
                                parseFilmographyItem(filmObj, request.name, request.data, personName)
                                    ?.let { items.add(it) }
                            }
                            totalPages = 1
                        }
                        else -> {
                            totalPages = obj.optInt("total_pages", Int.MAX_VALUE).coerceAtLeast(1)
                            val results = obj.optJSONArray("results") ?: JSONArray()
                            val defaultType = if (request.data.contains("/tv")) "tv" else "movie"
                            for (i in 0 until results.length()) {
                                val itemObj = results.optJSONObject(i) ?: continue
                                parseTmdbItem(itemObj, defaultType, request.name, request.data)
                                    ?.let { items.add(it) }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getMainPage error for ${request.name}: ${e.message}")
            if (page == 1) {
                val doc = app.get(mainUrl).document
                doc.select("article.card, a.card").forEach { el ->
                    parseHtmlCard(el)?.let { items.add(it) }
                }
            }
        }

        val deduped = items.distinctBy { it.url }
        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = deduped,
                isHorizontalImages = false
            ),
            hasNext = deduped.isNotEmpty() && page < totalPages
        )
    }

    private fun parseFilmographyItem(
        obj: JSONObject,
        requestName: String,
        requestUrl: String,
        personName: String = ""
    ): SearchResponse? {
        val id = obj.optInt("id", 0)
        if (id == 0) return null

        val rawTitle = obj.optString("title").ifEmpty { obj.optString("name") }.trim()
        if (rawTitle.isEmpty()) return null

        val title = if (personName.isNotEmpty()) "$rawTitle ($personName)" else rawTitle
        val posterUrl = resolveImageUrl(obj.optString("poster_path"), tmdbPosterBase)
        val year = obj.optString("release_date").take(4).toIntOrNull()
        val rating = obj.optDouble("vote_average", 0.0)
        val tvType = inferTvType(requestName, requestUrl, isTv = false)
        val itemUrl = "$mainUrl/movie/$id/"

        return newMovieSearchResponse(title, itemUrl, tvType) {
            this.posterUrl = posterUrl
            this.year = year
            if (rating > 0) this.score = Score.from10(rating)
        }
    }

    private fun parseShelfItem(
        obj: JSONObject,
        requestName: String,
        requestUrl: String
    ): SearchResponse? {
        val id = obj.optString("id").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: return null
        val title = obj.optString("title").trim().takeIf { it.isNotEmpty() && !it.equals("null", true) } ?: return null
        val type = obj.optString("type", "movie").lowercase()
        val posterUrl = resolveImageUrl(obj.optString("poster"), tmdbPosterBase)
        val year = obj.optString("year").take(4).toIntOrNull()
        val rating = obj.optDouble("rating", 0.0)

        val isTv = type == "tv" || type == "series"
        val itemUrl = if (isTv) "$mainUrl/series/$id/" else "$mainUrl/movie/$id/"
        val tvType = inferTvType(requestName, requestUrl, isTv)

        return if (isTv) {
            newTvSeriesSearchResponse(title, itemUrl, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        } else {
            newMovieSearchResponse(title, itemUrl, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        }
    }

    private fun parseTmdbItem(
        obj: JSONObject,
        fallbackType: String = "movie",
        requestName: String = "",
        requestUrl: String = ""
    ): SearchResponse? {
        if (obj.optBoolean("adult", false)) return null
        val id = obj.optInt("id", 0)
        if (id == 0) return null

        val title = obj.optString("title").ifEmpty { obj.optString("name") }.trim()
        if (title.isEmpty() || title.equals("null", true)) return null

        val mediaType = obj.optString("media_type", fallbackType)
        val isTv = mediaType == "tv" || obj.has("first_air_date")

        val posterUrl = resolveImageUrl(obj.optString("poster_path"), tmdbPosterBase)
        val date = obj.optString("release_date").ifEmpty { obj.optString("first_air_date") }
        val year = date.take(4).toIntOrNull()
        val rating = obj.optDouble("vote_average", 0.0)

        val itemUrl = if (isTv) "$mainUrl/series/$id/" else "$mainUrl/movie/$id/"
        val tvType = inferTvType(requestName, requestUrl, isTv)

        return if (isTv) {
            newTvSeriesSearchResponse(title, itemUrl, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        } else {
            newMovieSearchResponse(title, itemUrl, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        }
    }

    private fun parseHtmlCard(el: Element): SearchResponse? {
        val anchor = if (el.tagName().equals("a", ignoreCase = true)) el else el.selectFirst("h3 a, a")
        var href = anchor?.attr("href")?.trim().orEmpty()
        val openAttr = el.attr("data-open").trim()

        if (href.isEmpty() && openAttr.startsWith("tmdb-")) {
            val parts = openAttr.split("-")
            if (parts.size >= 3) {
                val kind = if (parts[1] == "tv") "series" else "movie"
                href = "$mainUrl/$kind/${parts[2]}/"
            }
        }
        if (href.isEmpty()) return null
        val fullUrl = fixUrl(href)

        val title = el.selectFirst("h3")?.text()?.trim()
            ?: el.attr("title").trim()
        if (title.isEmpty()) return null

        val poster = resolveImageUrl(el.selectFirst("img")?.attr("src"), tmdbPosterBase)
        val isTv = fullUrl.contains("/series/")

        return if (isTv) {
            newTvSeriesSearchResponse(title, fullUrl, TvType.TvSeries) {
                this.posterUrl = poster
            }
        } else {
            newMovieSearchResponse(title, fullUrl, TvType.Movie) {
                this.posterUrl = poster
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val searchApi = "$mainUrl/wp-json/cinego/v1/feed?feed=/search/multi&query=$encodedQuery&page=1"
        val resultsList = mutableListOf<SearchResponse>()

        try {
            val json = JSONObject(app.get(searchApi, referer = mainUrl).text)
            val results = json.optJSONArray("results") ?: JSONArray()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                if (item.optString("media_type") == "person") continue
                parseTmdbItem(item)?.let { resultsList.add(it) }
            }
        } catch (_: Exception) {
            val doc = app.get("$mainUrl/search/?q=$encodedQuery").document
            doc.select("article.card, a.card").forEach { el ->
                parseHtmlCard(el)?.let { resultsList.add(it) }
            }
        }

        return resultsList.distinctBy { it.url }
    }

    private suspend fun fetchExtraRecommendations(tmdbId: Int, isTv: Boolean): List<SearchResponse> {
        if (tmdbId == 0) return emptyList()
        val out = mutableListOf<SearchResponse>()

        try {
            val feedPath = if (isTv) "%2Ftv%2F$tmdbId%2Fsimilar" else "%2Fmovie%2F$tmdbId%2Fsimilar"
            val simUrl = "$mainUrl/wp-json/cinego/v1/feed?feed=$feedPath&filters=language%3Den-US%26page%3D1"
            val simJson = JSONObject(app.get(simUrl, referer = mainUrl).text)
            val results = simJson.optJSONArray("results") ?: JSONArray()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                parseTmdbItem(item, if (isTv) "tv" else "movie")?.let { out.add(it) }
            }
        } catch (_: Exception) {
        }

        if (!isTv) {
            for (part in listOf("director", "support")) {
                try {
                    val filmUrl = "$mainUrl/wp-json/cinego-home/v1/filmography?movie=$tmdbId&part=$part"
                    val filmJson = JSONObject(app.get(filmUrl, referer = mainUrl).text)
                    val personName = filmJson.optString("name").trim()
                    val films = filmJson.optJSONArray("films") ?: JSONArray()
                    for (i in 0 until films.length()) {
                        val filmObj = films.optJSONObject(i) ?: continue
                        parseFilmographyItem(filmObj, "", "", personName)?.let { out.add(it) }
                    }
                } catch (_: Exception) {
                }
            }
        }

        return out.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, referer = mainUrl).document
        val seedText = doc.selectFirst("script#cgSeed")?.data()?.trim()

        if (!seedText.isNullOrEmpty()) {
            val seedJson = JSONObject(seedText)
            val kind = seedJson.optString("kind", if (url.contains("/series/")) "tv" else "movie")
            val item = seedJson.optJSONObject("item") ?: return null

            val tmdbId = item.optInt("id", 0)
            val imdbId = item.optString("imdb_id").takeIf { it.isNotEmpty() && !it.equals("null", true) }
            val title = item.optString("title").ifEmpty { item.optString("name") }.trim()
            if (title.isEmpty()) return null

            val overview = item.optString("overview").takeIf { it.isNotEmpty() && !it.equals("null", true) }
            val posterUrl = resolveImageUrl(item.optString("poster_path"), tmdbPosterBase)
            val backdropUrl = resolveImageUrl(item.optString("backdrop_path"), tmdbBackdropBase)

            val date = item.optString("release_date").ifEmpty { item.optString("first_air_date") }
            val year = date.take(4).toIntOrNull()
            val runtime = item.optInt("runtime", 0).takeIf { it > 0 }
            val rating = item.optDouble("vote_average", 0.0)

            val genres = mutableListOf<String>()
            item.optJSONArray("genres")?.let { genresArr ->
                for (i in 0 until genresArr.length()) {
                    genresArr.optJSONObject(i)?.optString("name")
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { genres.add(it) }
                }
            }

            val htmlRecs = doc.select("section.cgMoreFilms article.filmTile").mapNotNull { tile ->
                val a = tile.selectFirst("a") ?: return@mapNotNull null
                val recHref = fixUrl(a.attr("href"))
                val recTitle = tile.selectFirst(".filmTitle")?.text()?.trim() ?: return@mapNotNull null
                val recPoster = resolveImageUrl(tile.selectFirst("img")?.attr("src"), tmdbPosterBase)
                if (recHref.contains("/series/")) {
                    newTvSeriesSearchResponse(recTitle, recHref, TvType.TvSeries) {
                        this.posterUrl = recPoster
                    }
                } else {
                    newMovieSearchResponse(recTitle, recHref, TvType.Movie) {
                        this.posterUrl = recPoster
                    }
                }
            }

            val recommendations = if (htmlRecs.isNotEmpty()) {
                htmlRecs.distinctBy { it.url }
            } else {
                fetchExtraRecommendations(tmdbId, kind == "tv")
            }

            return if (kind == "tv") {
                val episodes = mutableListOf<Episode>()
                item.optJSONArray("seasons")?.let { seasonsArr ->
                    for (i in 0 until seasonsArr.length()) {
                        val sObj = seasonsArr.optJSONObject(i) ?: continue
                        val seasonNum = sObj.optInt("season_number", 0)
                        val epCount = sObj.optInt("episode_count", 0)
                        if (seasonNum <= 0 || epCount <= 0) continue

                        for (epNum in 1..epCount) {
                            val epData = JSONObject().apply {
                                put("type", "tv")
                                put("tmdbId", tmdbId)
                                put("imdbId", imdbId ?: "")
                                put("season", seasonNum)
                                put("episode", epNum)
                                put("pageUrl", "$mainUrl/series/$tmdbId/season/$seasonNum/episode/$epNum/")
                            }.toString()

                            episodes.add(
                                newEpisode(epData) {
                                    this.name = "Episode $epNum"
                                    this.season = seasonNum
                                    this.episode = epNum
                                }
                            )
                        }
                    }
                }

                newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = posterUrl
                    this.backgroundPosterUrl = backdropUrl
                    this.year = year
                    this.plot = overview
                    this.tags = genres
                    if (rating > 0) this.score = Score.from10(rating)
                    this.recommendations = recommendations
                }
            } else {
                val movieData = JSONObject().apply {
                    put("type", "movie")
                    put("tmdbId", tmdbId)
                    put("imdbId", imdbId ?: "")
                    put("pageUrl", url)
                }.toString()

                newMovieLoadResponse(title, url, TvType.Movie, movieData) {
                    this.posterUrl = posterUrl
                    this.backgroundPosterUrl = backdropUrl
                    this.year = year
                    this.plot = overview
                    this.duration = runtime
                    this.tags = genres
                    if (rating > 0) this.score = Score.from10(rating)
                    this.recommendations = recommendations
                }
            }
        }

        val title = doc.selectFirst("h1")?.text()?.trim() ?: return null
        val plot = doc.selectFirst(".cg-copy p")?.text()?.trim()
        val poster = resolveImageUrl(doc.selectFirst("img.cg-cover")?.attr("src"), tmdbPosterBase)
        val backdrop = resolveImageUrl(doc.selectFirst("img.cg-backdrop")?.attr("src"), tmdbBackdropBase)

        val isTv = url.contains("/series/")
        val tmdbId = Regex("""/(?:movie|series)/(\d+)""").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val data = JSONObject().apply {
            put("type", if (isTv) "tv" else "movie")
            put("tmdbId", tmdbId)
            put("pageUrl", url)
        }.toString()

        return if (isTv) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, emptyList()) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, data) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
            }
        }
    }

    private fun extractUrlsFromJson(raw: String, serverKey: String? = null): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("http")) return listOf(trimmed)

        val found = mutableListOf<String>()
        val urlRegex = Regex("""https?://[^\s"'<>\\]+""")

        fun collectAny(value: Any?) {
            when (value) {
                is String -> {
                    val clean = value.replace("\\/", "/").replace("\\u0026", "&").trim()
                    if (clean.startsWith("http://") || clean.startsWith("https://")) {
                        found.add(clean)
                    }
                }
                is JSONObject -> {
                    if (serverKey != null && value.has(serverKey)) {
                        collectAny(value.opt(serverKey))
                    }
                    val iter = value.keys()
                    while (iter.hasNext()) {
                        collectAny(value.opt(iter.next()))
                    }
                }
                is JSONArray -> {
                    for (i in 0 until value.length()) {
                        collectAny(value.opt(i))
                    }
                }
            }
        }

        try {
            when {
                trimmed.startsWith("{") -> collectAny(JSONObject(trimmed))
                trimmed.startsWith("[") -> collectAny(JSONArray(trimmed))
                else -> urlRegex.findAll(trimmed).forEach {
                    found.add(it.value.replace("\\/", "/").replace("\\u0026", "&"))
                }
            }
        } catch (_: Exception) {
            urlRegex.findAll(trimmed).forEach {
                found.add(it.value.replace("\\/", "/").replace("\\u0026", "&"))
            }
        }

        return found
            .filter {
                !it.contains("image.tmdb.org") &&
                    !it.endsWith(".jpg", true) &&
                    !it.endsWith(".png", true) &&
                    !it.endsWith(".webp", true)
            }
            .map { fixUrl(it) }
            .distinct()
    }

    private suspend fun resolveBingeApi(
        type: String,
        tmdbId: Int,
        season: Int,
        episode: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        collectedLinks: MutableList<ExtractorLink>
    ): Boolean {
        val embedUrl = if (type == "tv") {
            "$bingeBase/embed/tv/$tmdbId/$season/$episode"
        } else {
            "$bingeBase/embed/movie/$tmdbId"
        }
        return try {
            val res = app.get(
                embedUrl,
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Referer" to "$mainUrl/"
                )
            )
            val body = res.text
            Log.d(TAG, "BingeAPI embed [$embedUrl] len=${body.length}")

            val mediaRegex = Regex(
                """https?://[^\s"'<>\\]+\.(?:m3u8|mp4|mkv)(?:\?[^\s"'<>\\]*)?""",
                RegexOption.IGNORE_CASE
            )
            val directUrls = mediaRegex.findAll(body)
                .map { it.value.replace("\\/", "/").replace("\\u0026", "&") }
                .distinct()
                .toList()

            var added = false
            for (mediaUrl in directUrls) {
                val isHls = mediaUrl.contains(".m3u8", ignoreCase = true)
                collectedLinks.add(
                    newExtractorLink(
                        source = "$name (Pro)",
                        name = if (isHls) "Pro HLS" else "Pro Direct",
                        url = mediaUrl,
                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "$bingeBase/"
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf(
                            "User-Agent" to USER_AGENT,
                            "Referer" to "$bingeBase/"
                        )
                    }
                )
                added = true
            }

            if (!added) {
                val before = collectedLinks.size
                loadExtractor(embedUrl, "$mainUrl/", subtitleCallback) { link ->
                    collectedLinks.add(link)
                }
                added = collectedLinks.size > before
            }
            added
        } catch (e: Exception) {
            Log.e(TAG, "resolveBingeApi error: ${e.message}")
            false
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val json = JSONObject(data)
        val type = json.optString("type", "movie")
        val tmdbId = json.optInt("tmdbId", 0)
        val season = json.optInt("season", 1)
        val episode = json.optInt("episode", 1)
        val pageUrl = json.optString("pageUrl", mainUrl)

        if (tmdbId == 0) {
            Log.e(TAG, "loadLinks: tmdbId is 0 for data=$data")
            return false
        }

        val commonHeaders = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to pageUrl
        )
        val collectedLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        var foundAny = false

        // 1. Direct Download Manager API (cghddm)
        if (type == "movie") {
            try {
                val dlUrl = "$mainUrl/wp-json/cghddm/v1/movie/$tmdbId"
                val dlRes = app.get(dlUrl, headers = commonHeaders).text
                Log.d(TAG, "cghddm [$tmdbId]: ${dlRes.take(400)}")
                val downloadUrls = extractUrlsFromJson(dlRes)
                for (downloadUrl in downloadUrls) {
                    val isDirectMedia = downloadUrl.contains(".m3u8", true) ||
                        downloadUrl.contains(".mp4", true) ||
                        downloadUrl.contains(".mkv", true)

                    if (isDirectMedia) {
                        val isHls = downloadUrl.contains(".m3u8", true)
                        collectedLinks.add(
                            newExtractorLink(
                                source = "$name Direct",
                                name = if (isHls) "$name Direct HLS" else "$name Direct",
                                url = downloadUrl,
                                type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                            ) {
                                this.referer = pageUrl
                                this.quality = Qualities.Unknown.value
                                this.headers = commonHeaders
                            }
                        )
                        foundAny = true
                    } else {
                        val directLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                        val ok = loadExtractor(downloadUrl, pageUrl, subtitleCallback) { link ->
                            directLinks.add(link)
                        }
                        if (directLinks.isNotEmpty()) {
                            collectedLinks.addAll(directLinks)
                            foundAny = true
                        } else if (ok) {
                            foundAny = true
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "cghddm error for $tmdbId: ${e.message}")
            }
        }

        // 2. Pro (binge) & Lite (play4u) Availability API + Direct BingeAPI Embed fallback
        val servers = listOf("binge" to "CineGo Pro", "play4u" to "CineGo Lite")
        val results = coroutineScope {
            val availJobs = servers.map { (serverKey, serverLabel) ->
                async {
                    try {
                        val availUrl = if (type == "tv") {
                            "$mainUrl/wp-json/cinego/v1/availability?type=tv&id=$tmdbId&season=$season&episode=$episode&server=$serverKey"
                        } else {
                            "$mainUrl/wp-json/cinego/v1/availability?type=movie&id=$tmdbId&server=$serverKey"
                        }

                        val res = app.get(availUrl, headers = commonHeaders).text
                        Log.d(TAG, "availability [$serverKey] [$tmdbId]: ${res.take(400)}")
                        val embedUrls = extractUrlsFromJson(res, serverKey)
                        if (embedUrls.isEmpty()) return@async false

                        val beforeCount = collectedLinks.size
                        for (embedUrl in embedUrls) {
                            val isDirectMedia = embedUrl.contains(".m3u8", true) ||
                                embedUrl.contains(".mp4", true) ||
                                embedUrl.contains(".mkv", true)

                            if (isDirectMedia) {
                                val isHls = embedUrl.contains(".m3u8", true)
                                collectedLinks.add(
                                    newExtractorLink(
                                        source = "$name ($serverLabel)",
                                        name = if (isHls) "$serverLabel HLS" else "$serverLabel Direct",
                                        url = embedUrl,
                                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                                    ) {
                                        this.referer = pageUrl
                                        this.quality = Qualities.Unknown.value
                                        this.headers = commonHeaders
                                    }
                                )
                            } else if (serverKey == "play4u") {
                                val play4uLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                Play4uExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { link ->
                                    play4uLinks.add(link)
                                }
                                if (play4uLinks.isEmpty()) {
                                    loadExtractor(embedUrl, pageUrl, subtitleCallback) { link ->
                                        play4uLinks.add(link)
                                    }
                                }
                                collectedLinks.addAll(play4uLinks)
                            } else {
                                val serverLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                loadExtractor(embedUrl, pageUrl, subtitleCallback) { link ->
                                    serverLinks.add(link)
                                }
                                val wrappedLinks = serverLinks.map { link ->
                                    newExtractorLink(
                                        source = "$name ($serverLabel)",
                                        name = "$serverLabel - ${link.name}",
                                        url = link.url,
                                        type = link.type
                                    ) {
                                        this.referer = link.referer
                                        this.quality = link.quality
                                        this.headers = link.headers
                                        this.extractorData = link.extractorData
                                    }
                                }
                                collectedLinks.addAll(wrappedLinks)
                            }
                        }
                        collectedLinks.size > beforeCount
                    } catch (e: Exception) {
                        Log.e(TAG, "availability [$serverKey] error for $tmdbId: ${e.message}")
                        false
                    }
                }
            }
            val bingeJob = async {
                resolveBingeApi(type, tmdbId, season, episode, subtitleCallback, collectedLinks)
            }
            (availJobs + bingeJob).awaitAll()
        }

        for (link in collectedLinks) {
            callback(link)
        }

        return foundAny || results.any { it } || collectedLinks.isNotEmpty()
    }
}

