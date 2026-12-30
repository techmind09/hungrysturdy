package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import java.net.URLEncoder

class CineGoHDProvider : MainAPI() {
    override var mainUrl = "https://cinegohd.top"
    override var name = "CineGoHD"
    override val hasMainPage = true
    override var lang = "en"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries
    )

    private val tmdbImageBase = "https://image.tmdb.org/t/p/w500"
    private val tmdbBackdropBase = "https://image.tmdb.org/t/p/w1280"
    private val ottApi = "$mainUrl/wp-json/cinego/v1/ott"

    override val mainPage = mainPageOf(
        // Main Sections - Movies (API + HTML Fallback)
        "$ottApi?feed=/discover/movie&filters=sort_by=popularity.desc&page=" to "Trending Movies",
        "$ottApi?feed=/discover/movie&filters=sort_by=primary_release_date.desc&page=" to "New Releases",
        "$ottApi?feed=/discover/movie&filters=sort_by=vote_average.desc&vote_count.gte=200&page=" to "Top Rated Movies",

        // Main Sections - TV Series
        "$ottApi?feed=/discover/tv&filters=sort_by=popularity.desc&page=" to "Trending TV Shows",
        "$ottApi?feed=/discover/tv&filters=sort_by=vote_average.desc&vote_count.gte=150&page=" to "Top Rated TV Shows",

        // Languages / Regions
        "$ottApi?feed=/discover/movie&filters=with_original_language=en&sort_by=popularity.desc&page=" to "Hollywood (English)",
        "$ottApi?feed=/discover/movie&filters=with_original_language=hi&sort_by=popularity.desc&page=" to "Bollywood (Hindi)",
        "$ottApi?feed=/discover/movie&filters=with_original_language=bn&sort_by=popularity.desc&page=" to "Dhallywood (Bangla)",

        // OTT Platforms (TMDB Networks / Watch Providers)
        "$ottApi?feed=/discover/tv&filters=with_networks=213&sort_by=popularity.desc&page=" to "OTT - Netflix",
        "$ottApi?feed=/discover/tv&filters=with_networks=1024&sort_by=popularity.desc&page=" to "OTT - Amazon Prime",
        "$ottApi?feed=/discover/tv&filters=with_networks=2739&sort_by=popularity.desc&page=" to "OTT - Disney+",
        "$ottApi?feed=/discover/tv&filters=with_networks=3919&sort_by=popularity.desc&page=" to "OTT - JioHotstar",
        "$ottApi?feed=/discover/tv&filters=with_networks=3477&sort_by=popularity.desc&page=" to "OTT - Zee5",
        "$ottApi?feed=/discover/tv&filters=with_networks=2552&sort_by=popularity.desc&page=" to "OTT - Apple TV+",
        "$ottApi?feed=/discover/tv&filters=with_networks=49&sort_by=popularity.desc&page=" to "OTT - Max (HBO)",
        "$ottApi?feed=/discover/tv&filters=with_networks=453&sort_by=popularity.desc&page=" to "OTT - Hulu",
        "$ottApi?feed=/discover/tv&filters=with_networks=1112&sort_by=popularity.desc&page=" to "OTT - Crunchyroll",
        "$ottApi?feed=/discover/tv&filters=with_networks=4330&sort_by=popularity.desc&page=" to "OTT - Paramount+",
        "$ottApi?feed=/discover/tv&filters=with_networks=3353&sort_by=popularity.desc&page=" to "OTT - Peacock",

        // All Genres
        "$ottApi?feed=/discover/movie&filters=with_genres=28&sort_by=popularity.desc&page=" to "Genre - Action",
        "$ottApi?feed=/discover/movie&filters=with_genres=12&sort_by=popularity.desc&page=" to "Genre - Adventure",
        "$ottApi?feed=/discover/movie&filters=with_genres=16&sort_by=popularity.desc&page=" to "Genre - Animation",
        "$ottApi?feed=/discover/movie&filters=with_genres=35&sort_by=popularity.desc&page=" to "Genre - Comedy",
        "$ottApi?feed=/discover/movie&filters=with_genres=80&sort_by=popularity.desc&page=" to "Genre - Crime",
        "$ottApi?feed=/discover/movie&filters=with_genres=99&sort_by=popularity.desc&page=" to "Genre - Documentary",
        "$ottApi?feed=/discover/movie&filters=with_genres=18&sort_by=popularity.desc&page=" to "Genre - Drama",
        "$ottApi?feed=/discover/movie&filters=with_genres=10751&sort_by=popularity.desc&page=" to "Genre - Family",
        "$ottApi?feed=/discover/movie&filters=with_genres=14&sort_by=popularity.desc&page=" to "Genre - Fantasy",
        "$ottApi?feed=/discover/movie&filters=with_genres=36&sort_by=popularity.desc&page=" to "Genre - History",
        "$ottApi?feed=/discover/movie&filters=with_genres=27&sort_by=popularity.desc&page=" to "Genre - Horror",
        "$ottApi?feed=/discover/movie&filters=with_genres=9648&sort_by=popularity.desc&page=" to "Genre - Mystery",
        "$ottApi?feed=/discover/movie&filters=with_genres=10749&sort_by=popularity.desc&page=" to "Genre - Romance",
        "$ottApi?feed=/discover/movie&filters=with_genres=878&sort_by=popularity.desc&page=" to "Genre - Sci-Fi",
        "$ottApi?feed=/discover/movie&filters=with_genres=53&sort_by=popularity.desc&page=" to "Genre - Thriller"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val isTv = request.data.contains("/discover/tv")
        val items = mutableListOf<SearchResponse>()

        // 1. Properly encode nested `filters` param for WordPress REST API
        val parts = request.data.split("filters=")
        val apiUrl = if (parts.size == 2) {
            val basePart = parts[0]
            val rawFilters = parts[1] + page
            val encodedFilters = URLEncoder.encode(rawFilters, "UTF-8")
            "${basePart}filters=$encodedFilters"
        } else {
            request.data + page
        }

        try {
            val text = app.get(
                url = apiUrl,
                referer = "$mainUrl/",
                headers = mapOf("Accept" to "application/json")
            ).text

            val root = JSONObject(text)
            val arr = root.optJSONArray("results")
                ?: root.optJSONArray("data")
                ?: root.optJSONObject("data")?.optJSONArray("results")

            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optInt("id", 0)
                    val title = obj.optString("title").ifBlank { obj.optString("name") }
                    if (id == 0 || title.isBlank()) continue

                    val posterPath = obj.optString("poster_path")
                    val poster = if (posterPath.startsWith("/")) "$tmdbImageBase$posterPath" else fixPosterUrl(posterPath)

                    if (isTv) {
                        items.add(newTvSeriesSearchResponse(title, "$mainUrl/series/$id/", TvType.TvSeries) {
                            this.posterUrl = poster
                        })
                    } else {
                        items.add(newMovieSearchResponse(title, "$mainUrl/movie/$id/", TvType.Movie) {
                            this.posterUrl = poster
                        })
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. HTML Fallback if REST API returns empty (uses actual CineGoHD homepage structure)
        if (items.isEmpty() && page == 1) {
            try {
                val doc = app.get(mainUrl, referer = "$mainUrl/").document
                val sectionSelector = when (request.name) {
                    "Trending Movies" -> "#cg21-trending .card"
                    "New Releases" -> "#featuredReleasesGrid .card"
                    "Hollywood (English)" -> "#englishMoviesGrid .card"
                    "Bollywood (Hindi)" -> "#hindiMoviesGrid .card"
                    "Dhallywood (Bangla)" -> "#banglaMoviesGrid .card"
                    "Trending TV Shows", "Top Rated TV Shows" -> "#seriesGrid .card"
                    else -> ".cgTrack .card, article.card"
                }

                doc.select(sectionSelector).forEach { el ->
                    val link = if (el.tagName() == "a") el.attr("href") else el.selectFirst("a")?.attr("href") ?: return@forEach
                    val title = el.selectFirst("h3")?.text()?.trim() ?: el.attr("title").ifBlank { return@forEach }
                    val img = el.selectFirst("img")
                    val rawPoster = img?.attr("data-src")?.ifBlank { img.attr("src") }
                    val poster = fixPosterUrl(rawPoster)
                    val tvItem = link.contains("/series/") || link.contains("/tv/")

                    if (tvItem) {
                        items.add(newTvSeriesSearchResponse(title, fixUrl(link), TvType.TvSeries) {
                            this.posterUrl = poster
                        })
                    } else {
                        items.add(newMovieSearchResponse(title, fixUrl(link), TvType.Movie) {
                            this.posterUrl = poster
                        })
                    }
                }
            } catch (_: Exception) {}
        }

        return newHomePageResponse(request.name, items.distinctBy { it.url })
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val doc = app.get("$mainUrl/search/?q=$encoded", referer = "$mainUrl/").document
        val results = mutableListOf<SearchResponse>()

        doc.select("article.card, .filmTile, a.card").forEach { el ->
            val link = if (el.tagName() == "a") el.attr("href") else el.selectFirst("a")?.attr("href") ?: return@forEach
            val title = el.selectFirst("h3, .filmTitle, .title")?.text()?.trim() ?: el.attr("title").ifBlank { return@forEach }
            val img = el.selectFirst("img")
            val rawPoster = img?.attr("data-src")?.ifBlank { img.attr("src") }
            val poster = fixPosterUrl(rawPoster)
            val isTv = link.contains("/series/") || link.contains("/tv/")

            if (isTv) {
                results.add(newTvSeriesSearchResponse(title, fixUrl(link), TvType.TvSeries) {
                    this.posterUrl = poster
                })
            } else {
                results.add(newMovieSearchResponse(title, fixUrl(link), TvType.Movie) {
                    this.posterUrl = poster
                })
            }
        }
        return results.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url, referer = "$mainUrl/").document
        val seedJson = doc.selectFirst("script#cgSeed")?.data() ?: return null
        val jsonObj = JSONObject(seedJson)
        val item = jsonObj.optJSONObject("item") ?: return null
        val kind = jsonObj.optString("kind", if (url.contains("/series/") || url.contains("/tv/")) "tv" else "movie")

        val tmdbId = item.optInt("id")
        val imdbId = item.optString("imdb_id", "").takeIf { it.isNotBlank() }
        val title = item.optString("title").ifBlank { item.optString("name", "Unknown") }
        val overview = item.optString("overview")
        val posterPath = item.optString("poster_path")
        val backdropPath = item.optString("backdrop_path")
        val year = item.optString("release_date").ifBlank { item.optString("first_air_date") }
            .take(4).toIntOrNull()
        val ratingVal = item.optDouble("vote_average", 0.0)

        val posterUrl = if (posterPath.startsWith("/")) "$tmdbImageBase$posterPath" else fixPosterUrl(posterPath)
        val backgroundUrl = if (backdropPath.startsWith("/")) "$tmdbBackdropBase$backdropPath" else posterUrl

        val genresArr = item.optJSONArray("genres")
        val tags = mutableListOf<String>()
        if (genresArr != null) {
            for (i in 0 until genresArr.length()) {
                tags.add(genresArr.getJSONObject(i).optString("name"))
            }
        }

        return if (kind == "tv") {
            val episodes = mutableListOf<Episode>()
            val seasonsArr = item.optJSONArray("seasons")
            if (seasonsArr != null) {
                for (s in 0 until seasonsArr.length()) {
                    val seasonObj = seasonsArr.getJSONObject(s)
                    val seasonNum = seasonObj.optInt("season_number")
                    val epCount = seasonObj.optInt("episode_count")
                    if (seasonNum <= 0 || epCount <= 0) continue

                    for (e in 1..epCount) {
                        val epData = JSONObject().apply {
                            put("tmdbId", tmdbId)
                            put("imdbId", imdbId ?: "")
                            put("kind", "tv")
                            put("season", seasonNum)
                            put("episode", e)
                        }.toString()

                        episodes.add(
                            newEpisode(epData) {
                                this.name = "Episode $e"
                                this.season = seasonNum
                                this.episode = e
                                this.posterUrl = posterUrl
                            }
                        )
                    }
                }
            }

            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = posterUrl
                this.backgroundPosterUrl = backgroundUrl
                this.plot = overview
                this.year = year
                this.tags = tags
                this.score = Score.from10(ratingVal)
            }
        } else {
            val dataString = JSONObject().apply {
                put("tmdbId", tmdbId)
                put("imdbId", imdbId ?: "")
                put("kind", "movie")
            }.toString()

            newMovieLoadResponse(title, url, TvType.Movie, dataString) {
                this.posterUrl = posterUrl
                this.backgroundPosterUrl = backgroundUrl
                this.plot = overview
                this.year = year
                this.tags = tags
                this.score = Score.from10(ratingVal)
                this.duration = item.optInt("runtime").takeIf { it > 0 }
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val json = JSONObject(data)
        val tmdbId = json.optInt("tmdbId")
        val imdbId = json.optString("imdbId")
        val kind = json.optString("kind", "movie")
        val season = json.optInt("season", 1)
        val episode = json.optInt("episode", 1)
        val idToUse = imdbId.ifBlank { tmdbId.toString() }

        var foundLinks = false

        // 1. Direct Download API check (cghddm) - Movies only
        if (kind == "movie") {
            try {
                val dlRes = app.get("$mainUrl/wp-json/cghddm/v1/movie/$tmdbId", referer = "$mainUrl/").text
                val urlRegex = Regex("""https?://[^\s"']+\.(?:m3u8|mp4|mkv)(?:\?[^\s"']*)?""", RegexOption.IGNORE_CASE)
                val matches = urlRegex.findAll(dlRes).map { it.value }.distinct().toList()
                matches.forEach { linkUrl ->
                    foundLinks = true
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = "CineGo HD Direct",
                            url = linkUrl,
                            type = if (linkUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = "$mainUrl/"
                            this.quality = Qualities.P1080.value
                        }
                    )
                }
            } catch (_: Exception) {}
        }

        // 2. Pro Server (bingeapi.st) via WebViewResolver
        val bingeUrl = if (kind == "tv") {
            "https://bingeapi.st/embed/tv/$tmdbId/$season/$episode"
        } else {
            "https://bingeapi.st/embed/movie/$tmdbId"
        }
        try {
            val resolver = WebViewResolver(
                interceptUrl = Regex("""https?://.*\.(m3u8|mp4)(\?.*)?""", RegexOption.IGNORE_CASE),
                additionalUrls = listOf(Regex("""https?://.*/(playlist|master|index).*""", RegexOption.IGNORE_CASE))
            )
            val intercepted = app.get(
                url = bingeUrl,
                referer = "$mainUrl/",
                interceptor = resolver
            )
            val streamUrl = intercepted.url
            if (streamUrl.contains(".m3u8") || streamUrl.contains(".mp4")) {
                foundLinks = true
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "CineGo Pro",
                        url = streamUrl,
                        type = if (streamUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "https://bingeapi.st/"
                        this.quality = Qualities.P1080.value
                    }
                )
            }
        } catch (_: Exception) {}

        // 3. Fallback Multi-Embed Servers via loadExtractor
        val embedList = if (kind == "tv") {
            listOf(
                "https://vidsrc.to/embed/tv/$idToUse/$season/$episode",
                "https://vidsrc.xyz/embed/tv?tmdb=$tmdbId&season=$season&episode=$episode",
                "https://embed.su/embed/tv/$tmdbId/$season/$episode",
                "https://autoembed.co/tv/tmdb/$tmdbId-$season-$episode",
                "https://multiembed.mov/?video_id=$tmdbId&tmdb=1&s=$season&e=$episode"
            )
        } else {
            listOf(
                "https://vidsrc.to/embed/movie/$idToUse",
                "https://vidsrc.xyz/embed/movie?tmdb=$tmdbId",
                "https://embed.su/embed/movie/$tmdbId",
                "https://autoembed.co/movie/tmdb/$tmdbId",
                "https://multiembed.mov/?video_id=$tmdbId&tmdb=1"
            )
        }

        embedList.forEach { embed ->
            try {
                if (loadExtractor(embed, "$mainUrl/", subtitleCallback, callback)) {
                    foundLinks = true
                }
            } catch (_: Exception) {}
        }

        return foundLinks
    }

    private fun fixPosterUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return when {
            raw.startsWith("http") -> raw
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> "$tmdbImageBase$raw"
            else -> "$mainUrl/$raw"
        }
    }
}

