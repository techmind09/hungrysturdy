package com.hungrysturdy

import android.util.Base64
import android.util.Log
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Element
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Collections

private const val TAG = "CineGoHD"

class CineGoHDProvider : MainAPI() {
    override var mainUrl = "http://cinegohd.top"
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
    private val elysianoraExtractor = ElysianoraExtractor()

    @Volatile
    private var play4uBaseUrl = "https://play4u.org"

    private val play4uSealPrefix = "pa!~"
    private val play4uDefaultSealKey = "pa4u-stream-seal-v1"
    private val play4uLockSalt =
        "f7329be5140bfa12d1865b74cb5b39a310bf83344e86a977dce89065d549f926"
    private val play4uSealKeyPattern = Regex("""window\.__PA_SEAL_KEY__\s*=\s*"([^"]*)"""")
    private val lockMapper = ObjectMapper()

    override val mainPage = mainPageOf(
        // --- Home Shelves & Highlights (matched to cine.html) ---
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

        // --- OTT Platforms (matched to #ottRail in cine.html) ---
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
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DBD%26with_watch_providers%3D220%26sort_by%3Dpopularity.desc" to "OTT: Chorki",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D386%26sort_by%3Dpopularity.desc" to "OTT: Peacock Premium",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D11%26sort_by%3Dpopularity.desc" to "OTT: MUBI",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D344%26sort_by%3Dpopularity.desc" to "OTT: Rakuten Viki",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D73%26sort_by%3Dpopularity.desc" to "OTT: Tubi TV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D300%26sort_by%3Dpopularity.desc" to "OTT: Pluto TV",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D524%26sort_by%3Dpopularity.desc" to "OTT: Discovery+",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DAE%26with_watch_providers%3D1715%26sort_by%3Dpopularity.desc" to "OTT: Shahid VIP",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DPH%26with_watch_providers%3D158%26sort_by%3Dpopularity.desc" to "OTT: Viu",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D581%26sort_by%3Dpopularity.desc" to "OTT: iQIYI",
        "$mainUrl/wp-json/cinego/v1/ott?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D532%26sort_by%3Dpopularity.desc" to "OTT: aha"
    )

    private fun normalizeSiteUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return mainUrl
        return when {
            trimmed.startsWith("https://cinegohd.top") ->
                trimmed.replaceFirst("https://cinegohd.top", mainUrl)
            trimmed.startsWith("http://cinegohd.top") ->
                trimmed.replaceFirst("http://cinegohd.top", mainUrl)
            trimmed.startsWith("//") -> "http:$trimmed"
            trimmed.startsWith("/") -> "$mainUrl$trimmed"
            else -> fixUrl(trimmed)
        }
    }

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
            lower.contains("documentary") -> TvType.Documentary
            isTv -> TvType.TvSeries
            else -> TvType.Movie
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val baseReq = normalizeSiteUrl(request.data)
        val url = when {
            baseReq.contains("/wp-json/cinego-home/v1/filmography") -> baseReq
            baseReq.contains("/wp-json/cinego/v1/ott") -> "${baseReq}%26page%3D$page"
            baseReq.contains("filters=") && baseReq.contains("page%3D") ->
                baseReq.replace(Regex("page%3D\\d+"), "page%3D$page")
            baseReq.contains("?") -> "${baseReq}&page=$page"
            else -> "${baseReq}?page=$page"
        }

        val items = mutableListOf<SearchResponse>()
        var totalPages = Int.MAX_VALUE

        try {
            val responseText = app.get(url, referer = "$mainUrl/").text.trim()
            when {
                responseText.startsWith("[") -> {
                    val array = JSONArray(responseText)
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        parseShelfItem(obj, request.name, baseReq)?.let { items.add(it) }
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
                                parseFilmographyItem(filmObj, request.name, baseReq, personName)
                                    ?.let { items.add(it) }
                            }
                            totalPages = 1
                        }
                        else -> {
                            totalPages = obj.optInt("total_pages", Int.MAX_VALUE).coerceAtLeast(1)
                            val results = obj.optJSONArray("results") ?: JSONArray()
                            val defaultType = if (baseReq.contains("/tv")) "tv" else "movie"
                            for (i in 0 until results.length()) {
                                val itemObj = results.optJSONObject(i) ?: continue
                                parseTmdbItem(itemObj, defaultType, request.name, baseReq)
                                    ?.let { items.add(it) }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "getMainPage error for ${request.name}: ${e.message}")
            if (page == 1) {
                val doc = app.get("$mainUrl/").document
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
        val fullUrl = normalizeSiteUrl(href)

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
            val json = JSONObject(app.get(searchApi, referer = "$mainUrl/").text)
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
            val simJson = JSONObject(app.get(simUrl, referer = "$mainUrl/").text)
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
                    val filmJson = JSONObject(app.get(filmUrl, referer = "$mainUrl/").text)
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
        val targetUrl = normalizeSiteUrl(url)
        val doc = app.get(targetUrl, referer = "$mainUrl/").document
        val seedText = doc.selectFirst("script#cgSeed")?.data()?.trim()

        if (!seedText.isNullOrEmpty()) {
            val seedJson = JSONObject(seedText)
            val kind = seedJson.optString("kind", if (targetUrl.contains("/series/")) "tv" else "movie")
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
                val recHref = normalizeSiteUrl(a.attr("href"))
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
                                put("title", title)
                                put("year", year ?: 0)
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

                newTvSeriesLoadResponse(title, targetUrl, TvType.TvSeries, episodes) {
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
                    put("title", title)
                    put("year", year ?: 0)
                    put("tmdbId", tmdbId)
                    put("imdbId", imdbId ?: "")
                    put("pageUrl", targetUrl)
                }.toString()

                newMovieLoadResponse(title, targetUrl, TvType.Movie, movieData) {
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

        val title = doc.selectFirst("h1, #mTitle")?.text()?.trim()
            ?: doc.title().substringBefore("|").trim().takeIf { it.isNotEmpty() }
            ?: return null
        val plot = doc.selectFirst(".cg-copy p, #mSyn")?.text()?.trim()
        val poster = resolveImageUrl(doc.selectFirst("img.cg-cover, #mPoster")?.attr("src"), tmdbPosterBase)
        val backdrop = resolveImageUrl(doc.selectFirst("img.cg-backdrop, #mBackdrop")?.attr("src"), tmdbBackdropBase)

        val isTv = targetUrl.contains("/series/")
        val tmdbId = Regex("""/(?:movie|series)/(\d+)""").find(targetUrl)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val seMatch = Regex("""/season/(\d+)/episode/(\d+)""").find(targetUrl)
        val seasonNum = seMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        val episodeNum = seMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 1

        val data = JSONObject().apply {
            put("type", if (isTv) "tv" else "movie")
            put("title", title)
            put("tmdbId", tmdbId)
            put("season", seasonNum)
            put("episode", episodeNum)
            put("pageUrl", targetUrl)
        }.toString()

        return if (isTv) {
            val ep = newEpisode(data) {
                this.name = "Episode $episodeNum"
                this.season = seasonNum
                this.episode = episodeNum
            }
            newTvSeriesLoadResponse(title, targetUrl, TvType.TvSeries, listOf(ep)) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
            }
        } else {
            newMovieLoadResponse(title, targetUrl, TvType.Movie, data) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
            }
        }
    }

    // region Play4u / HDPlay4u Helpers
    private fun refreshPlay4uDomain() {
        try {
            val apiClass = Class.forName("com.play4u.Play4uApi")
            val apiInstance = apiClass.getField("INSTANCE").get(null)
            val mainUrlVal = apiClass.getMethod("getMAIN_URL").invoke(apiInstance) as? String
            if (!mainUrlVal.isNullOrBlank()) {
                play4uBaseUrl = mainUrlVal.trimEnd('/')
            }
        } catch (_: Exception) {
        }
    }

    private fun unsealPlay4u(value: String?, key: String = play4uDefaultSealKey): String {
        if (value.isNullOrBlank()) return ""
        if (!value.startsWith(play4uSealPrefix)) return value
        val b64 = value.substring(play4uSealPrefix.length)
            .replace('-', '+')
            .replace('_', '/')
            .let { s ->
                when (s.length % 4) {
                    1 -> return ""
                    2 -> "$s=="
                    3 -> "$s="
                    else -> s
                }
            }
        return try {
            val raw = Base64.decode(b64, Base64.DEFAULT)
            val kb = key.toByteArray(Charsets.UTF_8)
            val sb = StringBuilder(raw.size)
            for (i in raw.indices) {
                val c = (raw[i].toInt() and 0xFF) xor (kb[i % kb.size].toInt() and 0xFF)
                sb.append(c.toChar())
            }
            val text = sb.toString()
            if (text.isEmpty() || text.any { it.code < 0x20 || it.code > 0x7E }) "" else text
        } catch (e: Exception) {
            Log.d(TAG, "unsealPlay4u error: ${e.message}")
            ""
        }
    }

    private fun sealKeyOfPlay4u(html: String): String {
        val match = play4uSealKeyPattern.find(html)?.groupValues?.getOrNull(1)?.trim()
        return if (match.isNullOrEmpty()) play4uDefaultSealKey else match
    }

    private fun extractWindowVarJson(html: String, varName: String): String? {
        val marker = "window.$varName = "
        val at = html.indexOf(marker)
        if (at < 0) return null
        var start = html.indexOf('=', at) + 1
        while (start < html.length && html[start].isWhitespace()) start++
        if (start >= html.length || html[start] != '{') return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            when (c) {
                '\\' -> escaped = true
                '"' -> inString = !inString
                '{', '[' -> if (!inString) depth++
                '}', ']' -> if (!inString) {
                    depth--
                    if (depth == 0) return html.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun sha256Bytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun hexToBytes(hex: String?): ByteArray? {
        val clean = hex?.trim().orEmpty()
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        return try {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun solveLockBox(box: JSONObject): Int? {
        val s = box.optString("s", "").takeIf { it.isNotEmpty() } ?: return null
        val target = hexToBytes(box.optString("c", null)) ?: return null
        val limit = if (box.has("m") && !box.isNull("m")) box.optInt("m", -1) else -1
        if (limit < 0) return null

        val prefix = s.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256")
        for (n in 0..limit) {
            val numBytes = n.toString().toByteArray(Charsets.UTF_8)
            digest.reset()
            digest.update(prefix)
            digest.update(numBytes)
            if (digest.digest().contentEquals(target)) return n
        }
        return null
    }

    private fun unlockLockBox(box: JSONObject?): List<Pair<List<JsonNode>, JsonNode>> {
        if (box == null || box.optInt("v", 0) != 2) return emptyList()
        val solution = solveLockBox(box) ?: return emptyList()
        val encoded = box.optString("b", "").takeIf { it.isNotEmpty() } ?: return emptyList()
        val data = try {
            java.util.Base64.getDecoder().decode(encoded)
        } catch (_: Exception) {
            return emptyList()
        }
        val s = box.optString("s", "")
        val key = sha256Bytes("$s:$solution:$play4uLockSalt".toByteArray(Charsets.UTF_8))
        val plain = ByteArray(data.size)
        var block = 0
        while (block * 32 < data.size) {
            val indexBytes = ByteArray(4) { i ->
                (block ushr ((3 - i) * 8)).toByte()
            }
            val mask = sha256Bytes(key + indexBytes)
            for (i in 0 until 32) {
                val at = block * 32 + i
                if (at < data.size) {
                    plain[at] = (data[at].toInt() xor mask[i].toInt()).toByte()
                }
            }
            block++
        }
        var end = plain.size
        while (end > 0 && plain[end - 1].toInt() == 0) end--
        val jsonText = String(plain, 0, end, Charsets.UTF_8)
        val tree = try {
            lockMapper.readTree(jsonText) as? ArrayNode
        } catch (_: Exception) {
            null
        } ?: return emptyList()

        return tree.mapNotNull { entry ->
            if (entry is ArrayNode && entry.size() == 2 && entry.get(0).isArray) {
                entry.get(0).toList() to entry.get(1)
            } else {
                null
            }
        }
    }

    private fun childNode(node: JsonNode, step: JsonNode, next: JsonNode): JsonNode? {
        return when (node) {
            is ObjectNode -> {
                val k = step.asText()
                val existing = node.get(k)
                if (existing != null && !existing.isNull) return existing
                val created: JsonNode =
                    if (next.isNumber) lockMapper.createArrayNode() else lockMapper.createObjectNode()
                node.set<JsonNode>(k, created)
                created
            }
            is ArrayNode -> {
                val idx = step.asInt()
                while (node.size() <= idx) node.addNull()
                val existing = node.get(idx)
                if (existing != null && !existing.isNull) return existing
                val created: JsonNode =
                    if (next.isNumber) lockMapper.createArrayNode() else lockMapper.createObjectNode()
                node.set(idx, created)
                created
            }
            else -> null
        }
    }

    private fun applyPatchesToJson(
        json: String,
        patches: List<Pair<List<JsonNode>, JsonNode>>,
        root: String
    ): String {
        if (patches.isEmpty()) return json
        val tree = try {
            lockMapper.readTree(json)
        } catch (_: Exception) {
            return json
        } ?: return json

        for ((path, value) in patches) {
            if (path.isEmpty() || path.first().asText() != root) continue
            var current: JsonNode? = tree
            for (i in 1 until path.size - 1) {
                current = current?.let { childNode(it, path[i], path[i + 1]) }
            }
            val last = path.last()
            when (current) {
                is ObjectNode -> current.set<JsonNode>(last.asText(), value)
                is ArrayNode -> {
                    val idx = last.asInt()
                    while (current.size() <= idx) current.addNull()
                    current.set(idx, value)
                }
            }
        }
        return lockMapper.writeValueAsString(tree)
    }

    private fun usablePlay4uLink(raw: String?): String? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return when {
            clean.startsWith("https://") || clean.startsWith("http://") -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> "$play4uBaseUrl$clean"
            else -> null
        }
    }

    private fun buildPlay4uMirrors(url: String, hosts: List<String>): List<String> {
        if (hosts.isEmpty()) return emptyList()
        val rest = url.removePrefix("https://").removePrefix("http://")
        val host = rest.substringBefore('/', "")
        val path = rest.substringAfter('/', "")
        if (host.isEmpty() || path.isEmpty()) return emptyList()
        return hosts.mapNotNull { raw ->
            val alt = raw.removePrefix("https://").removePrefix("http://").trimEnd('/')
            if (alt.isEmpty() || alt == host) null else "https://$alt/$path"
        }.distinct()
    }

    private fun parseAudioNames(arr: JSONArray?): String? {
        if (arr == null) return null
        val names = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val n = when (item) {
                is JSONObject -> item.optString("name", "").trim()
                is String -> item.trim()
                else -> ""
            }
            if (n.isNotEmpty()) names.add(n)
        }
        return names.distinct().joinToString("/").takeIf { it.isNotBlank() }
    }

    private fun parseMaxQuality(arr: JSONArray?): String? {
        if (arr == null) return null
        var maxH = -1
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val h = when (item) {
                is JSONObject -> {
                    val direct =
                        if (item.has("height") && !item.isNull("height")) item.optInt("height", -1) else -1
                    if (direct > 0) direct
                    else item.optString("slug", "").removeSuffix("p").toIntOrNull() ?: -1
                }
                is String -> item.removeSuffix("p").toIntOrNull() ?: -1
                else -> -1
            }
            if (h > maxH) maxH = h
        }
        return if (maxH > 0) maxH.toString() else null
    }

    private suspend fun addCineGoLink(
        out: MutableList<ExtractorLink>,
        suffix: String,
        url: String,
        quality: String? = null,
        audio: String? = null,
        referer: String = "$play4uBaseUrl/",
        isM3u8: Boolean = true
    ) {
        val label = buildString {
            append(name)
            if (suffix.isNotBlank()) append(" · ").append(suffix)
            if (!quality.isNullOrBlank()) append(" ").append(quality).append("p")
            if (!audio.isNullOrBlank()) append(" · ").append(audio)
        }
        val qualInt = quality?.toIntOrNull() ?: Qualities.Unknown.value
        val linkType = if (isM3u8 || url.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
        out.add(
            newExtractorLink(
                source = name,
                name = label,
                url = url,
                type = linkType
            ) {
                this.referer = referer
                this.quality = qualInt
                this.headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Referer" to referer,
                    "Origin" to referer.trimEnd('/')
                )
            }
        )
    }

    private suspend fun wrapAndAddExtractorLinks(
        rawLinks: List<ExtractorLink>,
        labelSuffix: String,
        out: MutableList<ExtractorLink>
    ) {
        for ((index, link) in rawLinks.withIndex()) {
            val cleanLinkName = link.name
                .replace("Play4u", name, ignoreCase = true)
                .replace("Elysianora", name, ignoreCase = true)
                .replace(Regex("""\bCineGo\s*Pro\b""", RegexOption.IGNORE_CASE), name)
                .replace(Regex("""\bCineGo\s*Lite\b""", RegexOption.IGNORE_CASE), name)
                .trim()

            val finalName = if (cleanLinkName.startsWith(name, ignoreCase = true)) {
                cleanLinkName
            } else if (labelSuffix.isNotBlank()) {
                "$name · $labelSuffix ${index + 1}"
            } else {
                "$name · $cleanLinkName"
            }

            out.add(
                newExtractorLink(
                    source = name,
                    name = finalName,
                    url = link.url,
                    type = link.type
                ) {
                    this.referer = link.referer
                    this.quality = link.quality
                    this.headers = link.headers
                    this.extractorData = link.extractorData
                }
            )
        }
    }

    private suspend fun resolvePlay4uPayloadHtml(
        targetUrl: String,
        type: String,
        season: Int,
        episode: Int,
        out: MutableList<ExtractorLink>
    ): Boolean {
        val res = app.get(
            targetUrl,
            headers = mapOf(
                "User-Agent" to USER_AGENT,
                "Referer" to "$play4uBaseUrl/"
            ),
            timeout = 20
        )
        if (!res.isSuccessful) return false
        val html = res.text
        val sealKey = sealKeyOfPlay4u(html)

        val rawPlayJson = extractWindowVarJson(html, "__PA_PLAY__")
        val rawSeriesJson = extractWindowVarJson(html, "__PA_SERIES__")
        val rawPlayObj = rawPlayJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        val lockBox = rawPlayObj?.optJSONObject("k")
        val patches = unlockLockBox(lockBox)

        val playJson = rawPlayJson?.let { applyPatchesToJson(it, patches, "p") }
        val playObj = playJson?.let { runCatching { JSONObject(it) }.getOrNull() }

        var added = false
        if (playObj != null && playObj.optBoolean("ok", false)) {
            val rvHosts = mutableListOf<String>()
            playObj.optJSONArray("rv")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val h = arr.optString(i, "").trim()
                    if (h.isNotEmpty()) rvHosts.add(h)
                }
            }

            val streams = playObj.optJSONArray("streams")
            if (streams != null && streams.length() > 0) {
                for (i in 0 until streams.length()) {
                    val st = streams.optJSONObject(i) ?: continue
                    val unsealedUrl = unsealPlay4u(st.optString("m3u8_url", null), sealKey)
                    val host = st.optString("domain_name", "").trim()
                    val path = st.optString("m3u8_path", "").trim()
                    val link = usablePlay4uLink(unsealedUrl)
                        ?: if (host.isNotEmpty() && path.startsWith("/")) "https://$host$path" else null

                    if (link != null) {
                        val audio = parseAudioNames(st.optJSONArray("languages"))
                        val qual = parseMaxQuality(st.optJSONArray("qualities"))
                        addCineGoLink(out, "Stream ${i + 1}", link, qual, audio, "$play4uBaseUrl/")
                        added = true

                        buildPlay4uMirrors(link, rvHosts).forEachIndexed { mIdx, mirror ->
                            addCineGoLink(out, "Mirror ${mIdx + 2}", mirror, qual, audio, "$play4uBaseUrl/")
                        }
                    }
                }
            }

            if (!added) {
                val fallbackVideo = usablePlay4uLink(playObj.optJSONObject("item")?.optString("video_url", null))
                if (fallbackVideo != null) {
                    addCineGoLink(out, "Direct", fallbackVideo, null, null, "$play4uBaseUrl/")
                    added = true
                    buildPlay4uMirrors(fallbackVideo, rvHosts).forEachIndexed { mIdx, mirror ->
                        addCineGoLink(out, "Mirror ${mIdx + 2}", mirror, null, null, "$play4uBaseUrl/")
                    }
                }
            }
        }

        if (type == "tv" && rawSeriesJson != null) {
            val seriesJson = applyPatchesToJson(rawSeriesJson, patches, "c")
            val seriesObj = runCatching { JSONObject(seriesJson) }.getOrNull()
            val epObj = seriesObj
                ?.optJSONObject("seasons")
                ?.optJSONObject(season.toString())
                ?.optJSONObject("episodes")
                ?.optJSONObject(episode.toString())

            val epLink = usablePlay4uLink(unsealPlay4u(epObj?.optString("hls", null), sealKey))
            if (epLink != null) {
                val audio = parseAudioNames(epObj?.optJSONArray("languages"))
                val qual = parseMaxQuality(epObj?.optJSONArray("qualities"))
                addCineGoLink(out, "S${season}E${episode}", epLink, qual, audio, "$play4uBaseUrl/")
                added = true
            }
        }

        return added
    }

    private suspend fun resolvePlay4uServers(
        type: String,
        title: String,
        year: Int,
        tmdbId: Int,
        imdbId: String,
        season: Int,
        episode: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        collectedLinks: MutableList<ExtractorLink>
    ) {
        refreshPlay4uDomain()
        val localLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val candidateWatchUrls = linkedSetOf<String>()

        if (title.isNotBlank()) {
            try {
                val encoded = URLEncoder.encode(title, "UTF-8")
                val mediaFilter = if (type == "tv") "series" else "movie"
                val searchUrl = "$play4uBaseUrl/api/search.php?q=$encoded&page=1&per_page=12&type=$mediaFilter"
                val res = app.get(
                    searchUrl,
                    headers = mapOf(
                        "User-Agent" to USER_AGENT,
                        "Referer" to "$play4uBaseUrl/"
                    ),
                    timeout = 15
                )
                if (res.isSuccessful) {
                    val json = JSONObject(res.text)
                    val items = json.optJSONArray("items") ?: JSONArray()
                    val normTitle = title.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

                    val ranked = (0 until items.length()).mapNotNull { idx ->
                        val item = items.optJSONObject(idx) ?: return@mapNotNull null
                        val watch = item.optString("watch", "").trim()
                        if (!watch.startsWith("/")) return@mapNotNull null
                        val itemTitle =
                            item.optString("title", "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
                        val itemYear = item.optString("year", "").take(4).toIntOrNull() ?: 0
                        var score = 0
                        if (itemTitle == normTitle) score += 20
                        else if (normTitle.isNotEmpty() && (itemTitle.contains(normTitle) || normTitle.contains(itemTitle))) score += 10
                        if (year > 0 && itemYear == year) score += 10
                        "$play4uBaseUrl$watch" to score
                    }.sortedByDescending { it.second }

                    ranked.take(3).forEach { candidateWatchUrls.add(it.first) }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Play4u search error: ${e.message}")
            }
        }

        if (imdbId.isNotBlank()) {
            candidateWatchUrls.add("$play4uBaseUrl/watch/$imdbId")
        }
        if (tmdbId > 0) {
            candidateWatchUrls.add(
                if (type == "tv") "$play4uBaseUrl/watch/tv/$tmdbId/$season/$episode"
                else "$play4uBaseUrl/watch/movie/$tmdbId"
            )
        }

        var resolvedAny = false
        for (watchUrl in candidateWatchUrls.take(5)) {
            try {
                if (resolvePlay4uPayloadHtml(watchUrl, type, season, episode, localLinks)) {
                    resolvedAny = true
                    break
                }
            } catch (e: Exception) {
                Log.d(TAG, "Play4u page error [$watchUrl]: ${e.message}")
            }
        }

        if (!resolvedAny) {
            for (watchUrl in candidateWatchUrls.take(3)) {
                val rawFallback = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                loadExtractor(watchUrl, "$play4uBaseUrl/", subtitleCallback) { link ->
                    rawFallback.add(link)
                }
                if (rawFallback.isNotEmpty()) {
                    wrapAndAddExtractorLinks(rawFallback, "Server", localLinks)
                    break
                }
            }
        }

        collectedLinks.addAll(localLinks)
    }
    // endregion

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
                    "Referer" to "$mainUrl/",
                    "Origin" to mainUrl
                ),
                timeout = 15
            )
            val body = res.text
            Log.d(TAG, "BingeAPI [$tmdbId] status=${res.code} len=${body.length}")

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
                if (mediaUrl.contains("elysianora.top", ignoreCase = true)) {
                    val rawEl = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                    elysianoraExtractor.getUrl(mediaUrl, "$bingeBase/", subtitleCallback) { link ->
                        rawEl.add(link)
                    }
                    if (rawEl.isNotEmpty()) {
                        wrapAndAddExtractorLinks(rawEl, "Server", collectedLinks)
                        added = true
                    }
                } else {
                    addCineGoLink(
                        out = collectedLinks,
                        suffix = if (isHls) "HLS" else "Direct",
                        url = mediaUrl,
                        referer = "$bingeBase/",
                        isM3u8 = isHls
                    )
                    added = true
                }
            }

            if (!added && body.contains("iframe", ignoreCase = true)) {
                val rawIframe = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                loadExtractor(embedUrl, "$mainUrl/", subtitleCallback) { link ->
                    rawIframe.add(link)
                }
                if (rawIframe.isNotEmpty()) {
                    wrapAndAddExtractorLinks(rawIframe, "Server", collectedLinks)
                    added = true
                }
            }
            added
        } catch (e: Exception) {
            Log.e(TAG, "resolveBingeApi error [$tmdbId]: ${e.message}")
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
        val title = json.optString("title", "")
        val year = json.optInt("year", 0)
        val tmdbId = json.optInt("tmdbId", 0)
        val imdbId = json.optString("imdbId", "")
        val season = json.optInt("season", 1)
        val episode = json.optInt("episode", 1)
        val pageUrl = normalizeSiteUrl(json.optString("pageUrl", mainUrl))

        if (tmdbId == 0 && title.isBlank()) {
            Log.e(TAG, "loadLinks: missing tmdbId & title for data=$data")
            return false
        }

        val commonHeaders = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to pageUrl
        )
        val collectedLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())

        // 1. Direct Download Manager API (cghddm)
        if (type == "movie" && tmdbId > 0) {
            try {
                val dlUrl = "$mainUrl/wp-json/cghddm/v1/movie/$tmdbId"
                val dlRes = app.get(dlUrl, headers = commonHeaders, timeout = 15).text
                val downloadUrls = extractUrlsFromJson(dlRes)
                for (downloadUrl in downloadUrls) {
                    val isDirectMedia = downloadUrl.contains(".m3u8", true) ||
                        downloadUrl.contains(".mp4", true) ||
                        downloadUrl.contains(".mkv", true)

                    if (isDirectMedia) {
                        val isHls = downloadUrl.contains(".m3u8", true)
                        addCineGoLink(
                            out = collectedLinks,
                            suffix = if (isHls) "HLS" else "Direct",
                            url = downloadUrl,
                            referer = pageUrl,
                            isM3u8 = isHls
                        )
                    } else if (downloadUrl.contains("elysianora.top", true)) {
                        val rawEl = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                        elysianoraExtractor.getUrl(downloadUrl, pageUrl, subtitleCallback) { link ->
                            rawEl.add(link)
                        }
                        wrapAndAddExtractorLinks(rawEl, "Direct", collectedLinks)
                    } else {
                        val rawExt = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                        loadExtractor(downloadUrl, pageUrl, subtitleCallback) { link ->
                            rawExt.add(link)
                        }
                        wrapAndAddExtractorLinks(rawExt, "Direct", collectedLinks)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "cghddm error for $tmdbId: ${e.message}")
            }
        }

        // 2. CineGoHD Availability Servers (#serverRow: binge & play4u) + BingeAPI + Play4u Search
        val servers = listOf("binge" to "Server 1", "play4u" to "Server 2")
        coroutineScope {
            val availJobs = servers.map { (serverKey, serverLabel) ->
                async {
                    if (tmdbId == 0) return@async false
                    try {
                        val availUrl = if (type == "tv") {
                            "$mainUrl/wp-json/cinego/v1/availability?type=tv&id=$tmdbId&season=$season&episode=$episode&server=$serverKey"
                        } else {
                            "$mainUrl/wp-json/cinego/v1/availability?type=movie&id=$tmdbId&server=$serverKey"
                        }

                        val res = app.get(availUrl, headers = commonHeaders, timeout = 15).text
                        val embedUrls = extractUrlsFromJson(res, serverKey)
                        if (embedUrls.isEmpty()) return@async false

                        val beforeCount = collectedLinks.size
                        for (embedUrl in embedUrls) {
                            val isDirectMedia = embedUrl.contains(".m3u8", true) ||
                                embedUrl.contains(".mp4", true) ||
                                embedUrl.contains(".mkv", true)

                            if (isDirectMedia) {
                                val isHls = embedUrl.contains(".m3u8", true)
                                addCineGoLink(
                                    out = collectedLinks,
                                    suffix = serverLabel,
                                    url = embedUrl,
                                    referer = pageUrl,
                                    isM3u8 = isHls
                                )
                            } else if (serverKey == "play4u") {
                                val resolved = resolvePlay4uPayloadHtml(
                                    targetUrl = embedUrl,
                                    type = type,
                                    season = season,
                                    episode = episode,
                                    out = collectedLinks
                                )
                                if (!resolved) {
                                    val serverLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                    loadExtractor(embedUrl, pageUrl, subtitleCallback) { link ->
                                        serverLinks.add(link)
                                    }
                                    wrapAndAddExtractorLinks(serverLinks, serverLabel, collectedLinks)
                                }
                            } else {
                                val serverLinks = Collections.synchronizedList(mutableListOf<ExtractorLink>())
                                loadExtractor(embedUrl, pageUrl, subtitleCallback) { link ->
                                    serverLinks.add(link)
                                }
                                wrapAndAddExtractorLinks(serverLinks, serverLabel, collectedLinks)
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
                if (tmdbId > 0) {
                    resolveBingeApi(type, tmdbId, season, episode, subtitleCallback, collectedLinks)
                } else {
                    false
                }
            }

            val play4uJob = async {
                resolvePlay4uServers(
                    type = type,
                    title = title,
                    year = year,
                    tmdbId = tmdbId,
                    imdbId = imdbId,
                    season = season,
                    episode = episode,
                    subtitleCallback = subtitleCallback,
                    collectedLinks = collectedLinks
                )
            }

            (availJobs + bingeJob + play4uJob).awaitAll()
        }

        val uniqueLinks = collectedLinks.distinctBy { it.url }
        for (link in uniqueLinks) {
            callback(link)
        }
        Log.d(TAG, "loadLinks [$tmdbId] total=${uniqueLinks.size}")
        return uniqueLinks.isNotEmpty()
    }
}

