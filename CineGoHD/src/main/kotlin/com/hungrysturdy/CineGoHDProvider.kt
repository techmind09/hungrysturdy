package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Element
import java.net.URLEncoder

class CineGoHDProvider : MainAPI() {
    override var mainUrl = "https://cinegohd.top"
    override var name = "CineGo HD"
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

    private val tmdbImageBase = "https://image.tmdb.org/t/p/w500"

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

        // --- OTT Platforms (from CineGo OTT Rail & Hub) ---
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

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = when {
            request.data.contains("/wp-json/cinego/v1/ott") -> {
                // /ott endpoint expects page inside the encoded 'filters' query parameter
                "${request.data}%26page%3D$page"
            }
            request.data.contains("?") -> "${request.data}&page=$page"
            else -> "${request.data}?page=$page"
        }

        val items = mutableListOf<SearchResponse>()

        try {
            val responseText = app.get(url).text.trim()
            if (responseText.startsWith("[")) {
                // /wp-json/cinego-home/v1/shelf returns a JSONArray directly
                val array = JSONArray(responseText)
                for (i in 0 until array.length()) {
                    parseShelfItem(array.getJSONObject(i))?.let { items.add(it) }
                }
            } else if (responseText.startsWith("{")) {
                // /wp-json/cinego/v1/feed & /ott return TMDB-style {"results": [...]}
                val obj = JSONObject(responseText)
                val results = obj.optJSONArray("results") ?: JSONArray()
                val defaultType = if (request.data.contains("/tv")) "tv" else "movie"
                for (i in 0 until results.length()) {
                    parseTmdbItem(results.getJSONObject(i), defaultType)?.let { items.add(it) }
                }
            }
        } catch (e: Exception) {
            if (page == 1) {
                val doc = app.get(mainUrl).document
                doc.select("article.card, a.card").forEach { el ->
                    parseHtmlCard(el)?.let { items.add(it) }
                }
            }
        }

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = items.distinctBy { it.url },
                isHorizontalImages = false
            ),
            hasNext = items.isNotEmpty()
        )
    }

    private fun parseShelfItem(obj: JSONObject): SearchResponse? {
        val id = obj.optString("id").takeIf { it.isNotEmpty() } ?: return null
        val title = obj.optString("title").takeIf { it.isNotEmpty() } ?: return null
        val type = obj.optString("type", "movie")
        val posterPath = obj.optString("poster")
        val posterUrl = if (posterPath.startsWith("/")) "$tmdbImageBase$posterPath" else posterPath
        val year = obj.optString("year").toIntOrNull()
        val rating = obj.optDouble("rating", 0.0)

        val isTv = type == "tv" || type == "series"
        val itemUrl = if (isTv) "$mainUrl/series/$id/" else "$mainUrl/movie/$id/"

        return if (isTv) {
            newTvSeriesSearchResponse(title, itemUrl, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        } else {
            newMovieSearchResponse(title, itemUrl, TvType.Movie) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        }
    }

    private fun parseTmdbItem(obj: JSONObject, fallbackType: String = "movie"): SearchResponse? {
        if (obj.optBoolean("adult", false)) return null
        val id = obj.optInt("id", 0)
        if (id == 0) return null

        val title = obj.optString("title").ifEmpty { obj.optString("name") }
        if (title.isEmpty()) return null

        val mediaType = obj.optString("media_type", fallbackType)
        val isTv = mediaType == "tv" || obj.has("first_air_date")

        val posterPath = obj.optString("poster_path")
        val posterUrl = if (posterPath.startsWith("/")) "$tmdbImageBase$posterPath" else null

        val date = obj.optString("release_date").ifEmpty { obj.optString("first_air_date") }
        val year = date.take(4).toIntOrNull()
        val rating = obj.optDouble("vote_average", 0.0)

        val itemUrl = if (isTv) "$mainUrl/series/$id/" else "$mainUrl/movie/$id/"

        return if (isTv) {
            newTvSeriesSearchResponse(title, itemUrl, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        } else {
            newMovieSearchResponse(title, itemUrl, TvType.Movie) {
                this.posterUrl = posterUrl
                this.year = year
                if (rating > 0) this.score = Score.from10(rating)
            }
        }
    }

    private fun parseHtmlCard(el: Element): SearchResponse? {
        val anchor = if (el.tagName() == "a") el else el.selectFirst("h3 a, a")
        var href = anchor?.attr("href") ?: ""
        val openAttr = el.attr("data-open")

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

        val poster = el.selectFirst("img")?.attr("src")?.takeIf { it.isNotEmpty() }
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
            val json = JSONObject(app.get(searchApi).text)
            val results = json.optJSONArray("results") ?: JSONArray()
            for (i in 0 until results.length()) {
                val item = results.getJSONObject(i)
                val mediaType = item.optString("media_type")
                if (mediaType == "person") continue
                parseTmdbItem(item)?.let { resultsList.add(it) }
            }
        } catch (e: Exception) {
            val doc = app.get("$mainUrl/search/?q=$encodedQuery").document
            doc.select("article.card, a.card").forEach { el ->
                parseHtmlCard(el)?.let { resultsList.add(it) }
            }
        }

        return resultsList.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url).document
        val seedText = doc.selectFirst("script#cgSeed")?.data()

        if (!seedText.isNullOrEmpty()) {
            val seedJson = JSONObject(seedText)
            val kind = seedJson.optString("kind", if (url.contains("/series/")) "tv" else "movie")
            val item = seedJson.optJSONObject("item") ?: return null

            val tmdbId = item.optInt("id")
            val imdbId = item.optString("imdb_id").takeIf { it.isNotEmpty() }
            val title = item.optString("title").ifEmpty { item.optString("name") }
            val overview = item.optString("overview")
            val posterPath = item.optString("poster_path")
            val backdropPath = item.optString("backdrop_path")

            val posterUrl = if (posterPath.startsWith("/")) "$tmdbImageBase$posterPath" else null
            val backdropUrl = if (backdropPath.startsWith("/")) "https://image.tmdb.org/t/p/w1280$backdropPath" else null

            val date = item.optString("release_date").ifEmpty { item.optString("first_air_date") }
            val year = date.take(4).toIntOrNull()
            val runtime = item.optInt("runtime", 0).takeIf { it > 0 }
            val rating = item.optDouble("vote_average", 0.0)

            val genres = mutableListOf<String>()
            val genresArr = item.optJSONArray("genres")
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    genresArr.getJSONObject(i).optString("name").takeIf { it.isNotEmpty() }?.let { genres.add(it) }
                }
            }

            val recommendations = doc.select("section.cgMoreFilms article.filmTile").mapNotNull { tile ->
                val a = tile.selectFirst("a") ?: return@mapNotNull null
                val recHref = fixUrl(a.attr("href"))
                val recTitle = tile.selectFirst(".filmTitle")?.text()?.trim() ?: return@mapNotNull null
                val recPoster = tile.selectFirst("img")?.attr("src")
                newMovieSearchResponse(recTitle, recHref, TvType.Movie) {
                    this.posterUrl = recPoster
                }
            }

            if (kind == "tv") {
                val episodes = mutableListOf<Episode>()
                val seasonsArr = item.optJSONArray("seasons")
                if (seasonsArr != null) {
                    for (i in 0 until seasonsArr.length()) {
                        val sObj = seasonsArr.getJSONObject(i)
                        val seasonNum = sObj.optInt("season_number", 0)
                        val epCount = sObj.optInt("episode_count", 0)
                        if (seasonNum <= 0) continue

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

                return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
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

                return newMovieLoadResponse(title, url, TvType.Movie, movieData) {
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
        val poster = doc.selectFirst("img.cg-cover")?.attr("src")
        val backdrop = doc.selectFirst("img.cg-backdrop")?.attr("src")

        val tmdbId = Regex("""/(?:movie|series)/(\d+)""").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val movieData = JSONObject().apply {
            put("type", "movie")
            put("tmdbId", tmdbId)
            put("pageUrl", url)
        }.toString()

        return newMovieLoadResponse(title, url, TvType.Movie, movieData) {
            this.posterUrl = poster
            this.backgroundPosterUrl = backdrop
            this.plot = plot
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

        if (tmdbId == 0) return false

        // 1. Direct Download Manager API (cghddm)
        if (type == "movie") {
            try {
                val dlRes = app.get(
                    "$mainUrl/wp-json/cghddm/v1/movie/$tmdbId",
                    referer = pageUrl
                ).text
                val dlJson = JSONObject(dlRes)
                val downloadUrl = dlJson.optString("url")
                    .ifEmpty { dlJson.optString("download_url") }
                    .ifEmpty { dlJson.optString("link") }

                if (downloadUrl.startsWith("http")) {
                    loadExtractor(downloadUrl, pageUrl, subtitleCallback, callback)
                }
            } catch (_: Exception) {
            }
        }

        // 2. Pro (binge) & Lite (play4u) Availability API
        val servers = listOf("binge" to "CineGo Pro", "play4u" to "CineGo Lite")
        servers.amap { (serverKey, serverLabel) ->
            try {
                val availUrl = if (type == "tv") {
                    "$mainUrl/wp-json/cinego/v1/availability?type=tv&id=$tmdbId&season=$season&episode=$episode&server=$serverKey"
                } else {
                    "$mainUrl/wp-json/cinego/v1/availability?type=movie&id=$tmdbId&server=$serverKey"
                }

                val res = app.get(availUrl, referer = pageUrl).text
                val resJson = JSONObject(res)
                val embedUrl = resJson.optString("url")
                    .ifEmpty { resJson.optString("embed") }
                    .ifEmpty { resJson.optString("src") }
                    .ifEmpty { resJson.optJSONObject("servers")?.optString(serverKey) ?: "" }

                if (embedUrl.startsWith("http")) {
                    loadExtractor(embedUrl, pageUrl, subtitleCallback) { link ->
                        callback.invoke(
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
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }

        return true
    }
}
