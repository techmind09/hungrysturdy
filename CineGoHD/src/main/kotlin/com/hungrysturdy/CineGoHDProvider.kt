package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.network.WebViewResolver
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
        // Main Sections - Movies
        "$ottApi?feed=/discover/movie&filters=sort_by%3Dpopularity.desc%26page%3D" to "Trending Movies",
        "$ottApi?feed=/discover/movie&filters=sort_by%3Dprimary_release_date.desc%26page%3D" to "New Releases",
        "$ottApi?feed=/discover/movie&filters=sort_by%3Dvote_average.desc%26vote_count.gte%3D200%26page%3D" to "Top Rated Movies",

        // Main Sections - TV Series
        "$ottApi?feed=/discover/tv&filters=sort_by%3Dpopularity.desc%26page%3D" to "Trending TV Shows",
        "$ottApi?feed=/discover/tv&filters=sort_by%3Dvote_average.desc%26vote_count.gte%3D150%26page%3D" to "Top Rated TV Shows",

        // Languages / Regions
        "$ottApi?feed=/discover/movie&filters=with_original_language%3Den%26sort_by%3Dpopularity.desc%26page%3D" to "Hollywood (English)",
        "$ottApi?feed=/discover/movie&filters=with_original_language%3Dhi%26sort_by%3Dpopularity.desc%26page%3D" to "Bollywood (Hindi)",
        "$ottApi?feed=/discover/movie&filters=with_original_language%3Dbn%26sort_by%3Dpopularity.desc%26page%3D" to "Dhallywood (Bangla)",

        // OTT Platforms (TMDB Networks)
        "$ottApi?feed=/discover/tv&filters=with_networks%3D213%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Netflix",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D1024%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Amazon Prime",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D2739%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Disney+",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D3919%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - JioHotstar",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D3477%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Zee5",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D2552%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Apple TV+",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D49%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Max (HBO)",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D453%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Hulu",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D1112%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Crunchyroll",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D4330%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Paramount+",
        "$ottApi?feed=/discover/tv&filters=with_networks%3D3353%26sort_by%3Dpopularity.desc%26page%3D" to "OTT - Peacock",

        // All Genres
        "$ottApi?feed=/discover/movie&filters=with_genres%3D28%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Action",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D12%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Adventure",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D16%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Animation",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D35%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Comedy",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D80%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Crime",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D99%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Documentary",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D18%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Drama",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D10751%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Family",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D14%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Fantasy",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D36%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - History",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D27%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Horror",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D9648%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Mystery",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D10749%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Romance",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D878%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Sci-Fi",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D53%26sort_by%3Dpopularity.desc%26page%3D" to "Genre - Thriller"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = request.data + page
        val isTv = request.data.contains("/discover/tv")
        val text = app.get(url, referer = "$mainUrl/").text
        val items = mutableListOf<SearchResponse>()

        try {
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

        return newHomePageResponse(request.name, items)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val doc = app.get("$mainUrl/search/?q=$encoded").document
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
        return results
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url).document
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
                val dlRes = app.get("$mainUrl/wp-json/cghddm/v1/movie/$tmdbId").text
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
            "https://bingeapi.st/embed/tv/$idToUse/$season/$episode"
        } else {
            "https://bingeapi.st/embed/movie/$idToUse"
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
                "https://embed.su/embed/tv/$tmdbId/$season/$episode"
            )
        } else {
            listOf(
                "https://vidsrc.to/embed/movie/$idToUse",
                "https://vidsrc.xyz/embed/movie?tmdb=$tmdbId",
                "https://embed.su/embed/movie/$tmdbId"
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

