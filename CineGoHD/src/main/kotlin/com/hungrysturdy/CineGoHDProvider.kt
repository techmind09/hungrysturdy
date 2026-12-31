package com.hungrysturdy

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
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
        // Main Sections
        "$ottApi?feed=/discover/movie&filters=sort_by%3Dpopularity.desc&page=" to "Trending Movies",
        "$ottApi?feed=/discover/movie&filters=sort_by%3Dprimary_release_date.desc&page=" to "New Releases",
        "$ottApi?feed=/discover/movie&filters=sort_by%3Dvote_average.desc%26vote_count.gte%3D200&page=" to "Top Rated Movies",
        "$ottApi?feed=/discover/tv&filters=sort_by%3Dpopularity.desc&page=" to "Trending TV Shows",
        "$ottApi?feed=/discover/tv&filters=sort_by%3Dvote_average.desc%26vote_count.gte%3D100&page=" to "Top Rated TV Shows",

        // Languages / Regions
        "$ottApi?feed=/discover/movie&filters=with_original_language%3Den%26sort_by%3Dpopularity.desc&page=" to "Hollywood (English)",
        "$ottApi?feed=/discover/movie&filters=with_original_language%3Dhi%26sort_by%3Dpopularity.desc&page=" to "Bollywood (Hindi)",
        "$ottApi?feed=/discover/movie&filters=with_original_language%3Dbn%26sort_by%3Dpopularity.desc&page=" to "Dhallywood (Bangla)",

        // OTT Platforms
        "$ottApi?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D8%26sort_by%3Dpopularity.desc&page=" to "OTT - Netflix",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D119%26sort_by%3Dpopularity.desc&page=" to "OTT - Amazon Prime",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D337%26sort_by%3Dpopularity.desc&page=" to "OTT - Disney+",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D122%26sort_by%3Dpopularity.desc&page=" to "OTT - JioHotstar",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D232%26sort_by%3Dpopularity.desc&page=" to "OTT - Zee5",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D237%26sort_by%3Dpopularity.desc&page=" to "OTT - Sony LIV",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D1899%26sort_by%3Dpopularity.desc&page=" to "OTT - Max (HBO)",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D350%26sort_by%3Dpopularity.desc&page=" to "OTT - Apple TV+",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D15%26sort_by%3Dpopularity.desc&page=" to "OTT - Hulu",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D283%26sort_by%3Dpopularity.desc&page=" to "OTT - Crunchyroll",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D531%26sort_by%3Dpopularity.desc&page=" to "OTT - Paramount+",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D386%26sort_by%3Dpopularity.desc&page=" to "OTT - Peacock",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D315%26sort_by%3Dpopularity.desc&page=" to "Hoichoi",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D11%26sort_by%3Dpopularity.desc&page=" to "MUBI",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D344%26sort_by%3Dpopularity.desc&page=" to "Rakuten Viki",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D73%26sort_by%3Dpopularity.desc&page=" to "Tubi TV",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D300%26sort_by%3Dpopularity.desc&page=" to "Pluto TV",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D524%26sort_by%3Dpopularity.desc&page=" to "Discovery+",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D1715%26sort_by%3Dpopularity.desc&page=" to "Shahid VIP",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D158%26sort_by%3Dpopularity.desc&page=" to "Viu",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DUS%26with_watch_providers%3D581%26sort_by%3Dpopularity.desc&page=" to "iQIYI",
        "$ottApi?feed=/discover/movie&filters=watch_region%3DIN%26with_watch_providers%3D532%26sort_by%3Dpopularity.desc&page=" to "aha",

        // Genres
        "$ottApi?feed=/discover/movie&filters=with_genres%3D28%26sort_by%3Dpopularity.desc&page=" to "Genre - Action",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D12%26sort_by%3Dpopularity.desc&page=" to "Genre - Adventure",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D16%26sort_by%3Dpopularity.desc&page=" to "Genre - Animation",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D35%26sort_by%3Dpopularity.desc&page=" to "Genre - Comedy",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D80%26sort_by%3Dpopularity.desc&page=" to "Genre - Crime",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D18%26sort_by%3Dpopularity.desc&page=" to "Genre - Drama",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D10751%26sort_by%3Dpopularity.desc&page=" to "Genre - Family",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D27%26sort_by%3Dpopularity.desc&page=" to "Genre - Horror",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D9648%26sort_by%3Dpopularity.desc&page=" to "Genre - Mystery",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D10749%26sort_by%3Dpopularity.desc&page=" to "Genre - Romance",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D878%26sort_by%3Dpopularity.desc&page=" to "Genre - Sci-Fi",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D53%26sort_by%3Dpopularity.desc&page=" to "Genre - Thriller",
        "$ottApi?feed=/discover/movie&filters=with_genres%3D99%26sort_by%3Dpopularity.desc&page=" to "Genre - Documentary"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val isTvFeed = request.data.contains("feed=/discover/tv")
        val url = request.data + page
        val res = runCatching { app.get(url).parsedSafe<CineGoResponse>() }.getOrNull()
        val items = res?.results?.mapNotNull { it.toSearchResponse(isTvFeed) } ?: emptyList()
        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = items.isNotEmpty()
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val doc = app.get("$mainUrl/search/?q=$encoded").document
        val results = mutableListOf<SearchResponse>()

        doc.select("article.card, a.card, .filmTile").forEach { el ->
            val linkEl = if (el.tagName() == "a") el else el.selectFirst("a[href]")
            val link = linkEl?.attr("href")?.takeIf { it.isNotBlank() } ?: return@forEach
            val title = el.selectFirst("h3, .filmTitle")?.text()?.trim()
                ?.ifBlank { el.attr("title").trim() }
                ?: return@forEach
            val poster = el.selectFirst("img")?.let {
                it.attr("src").ifBlank { it.attr("data-src") }
            }?.let { fixUrlNull(it) }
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
        val doc = app.get(url).document
        val seedJson = doc.selectFirst("script#cgSeed")?.data()

        if (seedJson.isNullOrBlank()) {
            val title = doc.selectFirst("#mTitle, h1")?.text()?.trim() ?: return null
            val poster = doc.selectFirst("#mPoster, .poster img")?.attr("src")?.let { fixUrlNull(it) }
            val plot = doc.selectFirst("#mSyn, p.syn")?.text()?.trim()
            val isTv = url.contains("/series/") || url.contains("/tv/")
            return if (isTv) {
                val ep = newEpisode(url) {
                    this.name = "Episode 1"
                    this.season = 1
                    this.episode = 1
                }
                newTvSeriesLoadResponse(title, url, TvType.TvSeries, listOf(ep)) {
                    this.posterUrl = poster
                    this.plot = plot
                }
            } else {
                newMovieLoadResponse(title, url, TvType.Movie, url) {
                    this.posterUrl = poster
                    this.plot = plot
                }
            }
        }

        val jsonObj = JSONObject(seedJson)
        val item = jsonObj.optJSONObject("item") ?: return null
        val kind = jsonObj.optString("kind", if (url.contains("/series/") || url.contains("/tv/")) "tv" else "movie")

        val tmdbId = item.optInt("id")
        val imdbId = item.optString("imdb_id", "").takeIf { it.isNotBlank() }
        val title = item.optString("title").ifBlank { item.optString("name", "Unknown") }
        val overview = item.optString("overview").takeIf { it.isNotBlank() }
        val posterPath = item.optString("poster_path")
        val backdropPath = item.optString("backdrop_path")
        val releaseDate = item.optString("release_date").ifBlank { item.optString("first_air_date") }
        val year = releaseDate.take(4).toIntOrNull()
        val voteAverage = item.optDouble("vote_average", 0.0).takeIf { it > 0.0 }

        val posterUrl = if (posterPath.startsWith("/")) "$tmdbImageBase$posterPath" else fixUrlNull(posterPath)
        val backgroundUrl = if (backdropPath.startsWith("/")) "$tmdbBackdropBase$backdropPath" else posterUrl

        val genresArr: JSONArray? = item.optJSONArray("genres")
        val tags = mutableListOf<String>()
        if (genresArr != null) {
            for (i in 0 until genresArr.length()) {
                val gName = genresArr.optJSONObject(i)?.optString("name")?.trim()
                if (!gName.isNullOrBlank()) tags.add(gName)
            }
        }

        val baseData = JSONObject().apply {
            put("tmdbId", tmdbId)
            put("imdbId", imdbId ?: "")
            put("kind", kind)
            put("pageUrl", url)
        }

        return if (kind == "tv") {
            val episodes = mutableListOf<Episode>()
            val seasonsArr = item.optJSONArray("seasons")

            if (seasonsArr != null && seasonsArr.length() > 0) {
                for (i in 0 until seasonsArr.length()) {
                    val sObj = seasonsArr.optJSONObject(i) ?: continue
                    val sNum = sObj.optInt("season_number", 0)
                    if (sNum <= 0) continue
                    val epCount = sObj.optInt("episode_count", 0).coerceAtMost(100)
                    val sPoster = sObj.optString("poster_path").takeIf { it.startsWith("/") }
                        ?.let { "$tmdbImageBase$it" } ?: posterUrl

                    for (ep in 1..epCount) {
                        val epData = JSONObject(baseData.toString()).apply {
                            put("season", sNum)
                            put("episode", ep)
                        }.toString()

                        episodes.add(
                            newEpisode(epData) {
                                this.name = "Episode $ep"
                                this.season = sNum
                                this.episode = ep
                                this.posterUrl = sPoster
                            }
                        )
                    }
                }
            }

            if (episodes.isEmpty()) {
                val epData = JSONObject(baseData.toString()).apply {
                    put("season", 1)
                    put("episode", 1)
                }.toString()
                episodes.add(
                    newEpisode(epData) {
                        this.name = "Episode 1"
                        this.season = 1
                        this.episode = 1
                        this.posterUrl = posterUrl
                    }
                )
            }

            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = posterUrl
                this.backgroundPosterUrl = backgroundUrl
                this.plot = overview
                this.year = year
                this.tags = tags
                score = voteAverage?.let { Score.from10(it) }
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, baseData.toString()) {
                this.posterUrl = posterUrl
                this.backgroundPosterUrl = backgroundUrl
                this.plot = overview
                this.year = year
                this.tags = tags
                score = voteAverage?.let { Score.from10(it) }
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
        val json = runCatching { JSONObject(data) }.getOrNull()
        val tmdbId = json?.optInt("tmdbId") ?: 0
        val imdbId = json?.optString("imdbId").orEmpty()
        val kind = json?.optString("kind", "movie") ?: "movie"
        val season = json?.optInt("season", 0) ?: 0
        val episode = json?.optInt("episode", 0) ?: 0
        val pageUrl = json?.optString("pageUrl").orEmpty()

        val idToUse = imdbId.ifBlank { tmdbId.toString() }

        // 1. Pro Server (bingeapi.st)
        val bingeUrl = if (kind == "tv" && season > 0 && episode > 0) {
            "https://bingeapi.st/embed/tv/$idToUse/$season/$episode"
        } else {
            "https://bingeapi.st/embed/movie/$idToUse"
        }
        runCatching { loadExtractor(bingeUrl, "$mainUrl/", subtitleCallback, callback) }

        // 2. Lite Server (play4u.org)
        if (imdbId.startsWith("tt")) {
            val play4uUrl = if (kind == "tv" && season > 0 && episode > 0) {
                "https://play4u.org/$imdbId-$season-$episode"
            } else {
                "https://play4u.org/$imdbId"
            }
            runCatching { Play4uExtractor().getUrl(play4uUrl, "$mainUrl/", subtitleCallback, callback) }
        }

        // 3. Direct Download API check (cghddm)
        if (tmdbId > 0) {
            try {
                val dlRes = app.get("$mainUrl/wp-json/cghddm/v1/$kind/$tmdbId").text
                val dlJson = JSONObject(dlRes)
                val dlUrl = dlJson.optString("url")
                if (dlUrl.startsWith("http")) {
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = "CineGo HD Direct",
                            url = dlUrl,
                            type = if (dlUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = "$mainUrl/"
                            this.quality = Qualities.P1080.value
                        }
                    )
                }
            } catch (_: Exception) {}
        }

        // 4. Page iframe fallback (including play4u.org embeds)
        if (pageUrl.startsWith("http")) {
            runCatching {
                val doc = app.get(pageUrl).document
                val iframe = doc.selectFirst("iframe[src]")?.attr("src")?.let { fixUrlNull(it) }
                if (iframe != null && !iframe.contains("about:blank")) {
                    if (iframe.contains("play4u.org", ignoreCase = true)) {
                        Play4uExtractor().getUrl(iframe, pageUrl, subtitleCallback, callback)
                    } else {
                        loadExtractor(iframe, pageUrl, subtitleCallback, callback)
                    }
                }
            }
        }

        return true
    }

    private fun CineGoItem.toSearchResponse(isTvFeed: Boolean): SearchResponse? {
        val titleText = title ?: name ?: return null
        val idVal = id ?: return null
        val poster = if (posterPath?.startsWith("/") == true) "$tmdbImageBase$posterPath" else null
        return if (isTvFeed) {
            newTvSeriesSearchResponse(titleText, "$mainUrl/series/$idVal/", TvType.TvSeries) {
                this.posterUrl = poster
            }
        } else {
            newMovieSearchResponse(titleText, "$mainUrl/movie/$idVal/", TvType.Movie) {
                this.posterUrl = poster
            }
        }
    }

    data class CineGoResponse(
        @JsonProperty("results") val results: List<CineGoItem>? = emptyList()
    )

    data class CineGoItem(
        @JsonProperty("id") val id: Int? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("poster_path") val posterPath: String? = null,
        @JsonProperty("adult") val adult: Boolean? = false
    )
}

class Play4uExtractor : ExtractorApi() {
    override val name = "Play4u (Lite)"
    override val mainUrl = "https://play4u.org"
    override val requiresReferer = true

    private fun resolveUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$mainUrl$trimmed"
            else -> "$mainUrl/$trimmed"
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val effectiveReferer = referer ?: "$mainUrl/"
        val response = app.get(url, referer = effectiveReferer)
        val html = response.text
        val document = response.document

        val sources = linkedSetOf<String>()

        document.select("video source[src], source[src]").forEach { el ->
            resolveUrl(el.attr("src"))?.let { sources.add(it) }
        }

        val unpacked = getAndUnpack(html)
        val searchBlob = "$html\n${unpacked ?: ""}"

        Regex("""https?://[^"'\s\\<>]+\.(?:m3u8|mp4)[^"'\s\\<>]*""")
            .findAll(searchBlob)
            .forEach { match ->
                sources.add(match.value.replace("\\/", "/"))
            }

        Regex("""https?://[^"'\s\\<>]+\.(?:vtt|srt)[^"'\s\\<>]*""")
            .findAll(searchBlob)
            .forEach { match ->
                val subUrl = match.value.replace("\\/", "/")
                subtitleCallback.invoke(
                    newSubtitleFile("English / Auto", subUrl)
                )
            }

        sources.forEach { streamUrl ->
            val isM3u8 = streamUrl.contains(".m3u8", ignoreCase = true)
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = if (isM3u8) "$name HLS" else "$name MP4",
                    url = streamUrl,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = url
                }
            )
        }

        if (sources.isEmpty()) {
            val nestedIframe = resolveUrl(document.selectFirst("iframe[src]")?.attr("src"))
            if (nestedIframe != null && nestedIframe != url) {
                loadExtractor(nestedIframe, url, subtitleCallback, callback)
            }
        }
    }
}

