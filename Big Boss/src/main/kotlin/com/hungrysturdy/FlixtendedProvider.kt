package com.hungrysturdy

import android.util.Base64
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class FlixtendedProvider : MainAPI() {
    private val tmdbBase = "https://api.themoviedb.org/3"
    private val tmdbApiKey = "e76d52f346700d0edf06fb2e938f98ad"
    private val imgBase = "https://image.tmdb.org/t/p/w500"

    // Optional Scraper/IPTV backend base URL (e.g. "https://scraper.example")
    private val scraperBaseUrl = ""

    override var mainUrl = "https://www.themoviedb.org"
    override var name = "Flixtended"
    override val hasMainPage = true
    override var lang = "en"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Anime,
        TvType.Live
    )

    override val mainPage = mainPageOf(
        "$tmdbBase/trending/tv/day?api_key=$tmdbApiKey&language=en-US" to "Top 10 series today",
        "$tmdbBase/trending/tv/week?api_key=$tmdbApiKey&language=en-US" to "Trending series",
        "$tmdbBase/trending/movie/week?api_key=$tmdbApiKey&language=en-US" to "Trending movies",
        "$tmdbBase/movie/now_playing?api_key=$tmdbApiKey&language=en-US" to "New movies",
        "$tmdbBase/tv/on_the_air?api_key=$tmdbApiKey&language=en-US" to "New episodes",
        "$tmdbBase/tv/popular?api_key=$tmdbApiKey&language=en-US" to "Popular series",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=ta" to "Top 10 Tamil movies",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=hi" to "Top 10 Hindi movies",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=hi" to "Top 10 Hindi series",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=ml" to "Top 10 Malayalam series",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=ta" to "Top 10 Tamil series",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=te" to "Top 10 Telugu series",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=337&watch_region=US" to "Popular movies on Disney+",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=8&watch_region=US" to "Popular series on Netflix",
        "$tmdbBase/movie/top_rated?api_key=$tmdbApiKey&language=en-US" to "Top rated movies",
        "$tmdbBase/tv/top_rated?api_key=$tmdbApiKey&language=en-US" to "Top rated series",
        "$tmdbBase/movie/upcoming?api_key=$tmdbApiKey&language=en-US" to "Upcoming movies",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=14" to "Fantasy",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=10751" to "Family",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=18" to "Drama",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=28" to "Action",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=99" to "Documentary"
    )

    private data class StreamPayload(
        val mediaType: String, // "movie", "tv", or "live"
        val tmdbId: Int,
        val title: String,
        val season: Int? = null,
        val episode: Int? = null,
        val releaseYear: Int? = null,
        val runtimeMinutes: Int? = null,
        val countries: List<String> = emptyList(),
        val genres: List<String> = emptyList(),
        val languages: List<String> = emptyList(),
        val directUrl: String? = null
    ) {
        fun encode(): String {
            val json = JSONObject().apply {
                put("mediaType", mediaType)
                put("tmdbId", tmdbId)
                put("title", title)
                season?.let { put("season", it) }
                episode?.let { put("episode", it) }
                releaseYear?.let { put("releaseYear", it) }
                runtimeMinutes?.let { put("runtimeMinutes", it) }
                put("countries", countries.joinToString(","))
                put("genres", genres.joinToString(","))
                put("languages", languages.joinToString(","))
                directUrl?.let { put("directUrl", it) }
            }.toString()
            return "flixtended://" + Base64.encodeToString(
                json.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP
            )
        }

        companion object {
            fun decode(raw: String): StreamPayload? {
                return try {
                    if (!raw.startsWith("flixtended://")) return null
                    val b64 = raw.removePrefix("flixtended://")
                    val jsonStr = String(
                        Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP),
                        Charsets.UTF_8
                    )
                    val obj = JSONObject(jsonStr)
                    StreamPayload(
                        mediaType = obj.optString("mediaType", "movie"),
                        tmdbId = obj.optInt("tmdbId", 0),
                        title = obj.optString("title", ""),
                        season = obj.optInt("season", -1).takeIf { it > 0 },
                        episode = obj.optInt("episode", -1).takeIf { it > 0 },
                        releaseYear = obj.optInt("releaseYear", -1).takeIf { it > 0 },
                        runtimeMinutes = obj.optInt("runtimeMinutes", -1).takeIf { it > 0 },
                        countries = obj.optString("countries", "")
                            .split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        genres = obj.optString("genres", "")
                            .split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        languages = obj.optString("languages", "")
                            .split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        directUrl = obj.optString("directUrl", "").takeIf { it.isNotBlank() }
                    ).takeIf { it.title.isNotBlank() }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    data class TmdbNamedItem(
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("iso_3166_1") val isoCountry: String? = null,
        @JsonProperty("iso_639_1") val isoLang: String? = null
    )

    data class TmdbItem(
        @JsonProperty("id") val id: Int? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("poster_path") val posterPath: String? = null,
        @JsonProperty("overview") val overview: String? = null,
        @JsonProperty("release_date") val releaseDate: String? = null,
        @JsonProperty("first_air_date") val firstAirDate: String? = null,
        @JsonProperty("media_type") val mediaType: String? = null,
        @JsonProperty("runtime") val runtime: Int? = null,
        @JsonProperty("seasons") val seasons: List<TmdbSeason>? = null,
        @JsonProperty("genres") val genres: List<TmdbNamedItem>? = null,
        @JsonProperty("production_countries") val productionCountries: List<TmdbNamedItem>? = null,
        @JsonProperty("spoken_languages") val spokenLanguages: List<TmdbNamedItem>? = null
    )

    data class TmdbSeason(
        @JsonProperty("season_number") val seasonNumber: Int? = null,
        @JsonProperty("episode_count") val episodeCount: Int? = null
    )

    data class TmdbEpisode(
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("episode_number") val episodeNumber: Int? = null,
        @JsonProperty("season_number") val seasonNumber: Int? = null,
        @JsonProperty("still_path") val stillPath: String? = null
    )

    data class TmdbSeasonDetails(
        @JsonProperty("episodes") val episodes: List<TmdbEpisode>? = null
    )

    data class TmdbSearchResponse(
        @JsonProperty("results") val results: List<TmdbItem>? = null
    )

    private fun TmdbItem.toSearchResponse(forceType: TvType? = null): SearchResponse? {
        val itemId = id ?: return null
        val itemTitle = (title ?: name)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val poster = posterPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
        val isTv = forceType == TvType.TvSeries ||
            mediaType == "tv" ||
            (forceType == null && firstAirDate != null && title == null)

        val url = if (isTv) "$tmdbBase/tv/$itemId" else "$tmdbBase/movie/$itemId"
        return if (isTv) {
            newTvSeriesSearchResponse(itemTitle, url, TvType.TvSeries) {
                posterUrl = poster
            }
        } else {
            newMovieSearchResponse(itemTitle, url, TvType.Movie) {
                posterUrl = poster
            }
        }
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        if (request.data == "iptv://channels") {
            val channels = fetchIptvChannels()
            return newHomePageResponse(
                list = HomePageList(
                    name = request.name,
                    list = channels,
                    isHorizontalImages = true
                ),
                hasNext = false
            )
        }

        val sep = if (request.data.contains("?")) "&" else "?"
        val url = "${request.data}${sep}page=$page"
        val res = app.get(url).parsedSafe<TmdbSearchResponse>()
        val isTv = request.data.contains("/tv")

        val items = res?.results.orEmpty().mapNotNull { item ->
            item.toSearchResponse(if (isTv) TvType.TvSeries else TvType.Movie)
        }

        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()

        val encoded = urlEncode(q)
        val movieUrl = "$tmdbBase/search/movie?api_key=$tmdbApiKey&query=$encoded&include_adult=false"
        val tvUrl = "$tmdbBase/search/tv?api_key=$tmdbApiKey&query=$encoded&include_adult=false"

        val movies = app.get(movieUrl).parsedSafe<TmdbSearchResponse>()?.results.orEmpty()
            .mapNotNull { it.toSearchResponse(TvType.Movie) }
        val tvShows = app.get(tvUrl).parsedSafe<TmdbSearchResponse>()?.results.orEmpty()
            .mapNotNull { it.toSearchResponse(TvType.TvSeries) }

        return movies + tvShows
    }

    override suspend fun load(url: String): LoadResponse? {
        if (url.startsWith("iptv://")) {
            val payload = StreamPayload.decode(url.removePrefix("iptv://"))
            val streamUrl = payload?.directUrl ?: return null
            return newLiveStreamLoadResponse(payload.title, url, streamUrl) {
                posterUrl = null
            }
        }

        val isTv = url.contains("/tv/")
        val detailsUrl = "$url?api_key=$tmdbApiKey&language=en-US"
        val details = app.get(detailsUrl).parsedSafe<TmdbItem>() ?: return null
        val tmdbId = details.id ?: return null

        val itemTitle = (details.title ?: details.name)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val poster = details.posterPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
        val dateStr = details.releaseDate ?: details.firstAirDate
        val year = dateStr?.take(4)?.toIntOrNull()

        val countries = details.productionCountries.orEmpty().mapNotNull {
            it.name?.takeIf { s -> s.isNotBlank() } ?: it.isoCountry
        }
        val genres = details.genres.orEmpty().mapNotNull { it.name?.takeIf { s -> s.isNotBlank() } }
        val languages = details.spokenLanguages.orEmpty().mapNotNull {
            it.name?.takeIf { s -> s.isNotBlank() } ?: it.isoLang
        }

        return if (isTv) {
            val episodes = mutableListOf<Episode>()
            details.seasons.orEmpty()
                .filter { (it.seasonNumber ?: 0) > 0 }
                .forEach { season ->
                    val sNum = season.seasonNumber ?: return@forEach
                    val seasonUrl = "$url/season/$sNum?api_key=$tmdbApiKey&language=en-US"
                    val seasonData = app.get(seasonUrl).parsedSafe<TmdbSeasonDetails>()

                    seasonData?.episodes.orEmpty().forEach { ep ->
                        val epNum = ep.episodeNumber ?: return@forEach
                        val payloadData = StreamPayload(
                            mediaType = "tv",
                            tmdbId = tmdbId,
                            title = itemTitle,
                            season = sNum,
                            episode = epNum,
                            releaseYear = year,
                            countries = countries,
                            genres = genres,
                            languages = languages
                        ).encode()

                        episodes.add(
                            newEpisode(payloadData) {
                                name = ep.name?.takeIf { it.isNotBlank() } ?: "Episode $epNum"
                                this.season = sNum
                                this.episode = epNum
                                posterUrl = ep.stillPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
                            }
                        )
                    }
                }

            newTvSeriesLoadResponse(itemTitle, url, TvType.TvSeries, episodes) {
                posterUrl = poster
                plot = details.overview
                this.year = year
            }
        } else {
            val payloadData = StreamPayload(
                mediaType = "movie",
                tmdbId = tmdbId,
                title = itemTitle,
                releaseYear = year,
                runtimeMinutes = details.runtime,
                countries = countries,
                genres = genres,
                languages = languages
            ).encode()

            newMovieLoadResponse(itemTitle, url, TvType.Movie, payloadData) {
                posterUrl = poster
                plot = details.overview
                this.year = year
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.startsWith("http://") || data.startsWith("https://")) {
            return emitLink(
                callback = callback,
                sourceName = "IPTV",
                streamName = "IPTV Live",
                url = data,
                isM3u8 = data.contains(".m3u8", ignoreCase = true)
            )
        }

        val payload = StreamPayload.decode(data) ?: return false
        if (payload.mediaType == "live" && !payload.directUrl.isNullOrBlank()) {
            return emitLink(
                callback = callback,
                sourceName = "IPTV",
                streamName = "IPTV · ${payload.title}",
                url = payload.directUrl,
                isM3u8 = payload.directUrl.contains(".m3u8", ignoreCase = true)
            )
        }

        var foundAny = false
        val order = orderedProviders(payload)

        for (providerKey in order) {
            val added = when (providerKey) {
                "scraper" -> resolveScraperApi(payload, subtitleCallback, callback)
                "castle" -> resolveCastle(payload, subtitleCallback, callback)
                "netmirror" -> resolveNetMirror(payload, subtitleCallback, callback)
                "mxplayer" -> resolveMxPlayer(payload, callback)
                "dramacool" -> resolveDramacool(payload, subtitleCallback, callback)
                "youtube" -> resolveYouTube(payload, subtitleCallback, callback)
                else -> false
            }
            if (added) {
                foundAny = true
            }
        }

        return foundAny
    }

    private fun orderedProviders(payload: StreamPayload): List<String> {
        val baseOrder = buildList {
            if (scraperBaseUrl.isNotBlank()) add("scraper")
            addAll(listOf("castle", "netmirror", "mxplayer", "youtube", "dramacool"))
        }
        val countrySet = payload.countries.map { it.lowercase() }.toSet()
        val genreSet = payload.genres.map { it.lowercase() }.toSet()
        val langSet = payload.languages.map { it.lowercase() }.toSet()

        val priority = when {
            countrySet.contains("india") || countrySet.contains("in") ->
                buildList {
                    if (scraperBaseUrl.isNotBlank()) add("scraper")
                    addAll(listOf("castle", "netmirror", "mxplayer", "youtube"))
                }
            genreSet.contains("animation") && (
                countrySet.contains("japan") || countrySet.contains("jp") ||
                    langSet.contains("japanese") || langSet.contains("ja")
            ) -> buildList {
                if (scraperBaseUrl.isNotBlank()) add("scraper")
                addAll(listOf("dramacool", "netmirror", "castle"))
            }
            countrySet.any { it.contains("korea") || it.contains("china") || it.contains("japan") } ||
                genreSet.any { it.contains("drama") } ->
                buildList {
                    if (scraperBaseUrl.isNotBlank()) add("scraper")
                    addAll(listOf("dramacool", "netmirror", "castle"))
                }
            else -> baseOrder
        }

        return (priority + baseOrder).distinct()
    }

    private suspend fun fetchIptvChannels(): List<SearchResponse> {
        if (scraperBaseUrl.isBlank()) return emptyList()
        val cleanBase = scraperBaseUrl.trim().replace(Regex("/+$"), "")
        val endpoint = "$cleanBase/api/v2/dlhd/channels"
        return try {
            val raw = app.get(endpoint).text
            val root = JSONObject(raw)
            val arr: JSONArray = root.optJSONArray("channels")
                ?: root.optJSONArray("data")
                ?: JSONArray()
            val out = mutableListOf<SearchResponse>()
            for (i in 0 until arr.length()) {
                val ch = arr.optJSONObject(i) ?: continue
                val chName = ch.optString("name", "").ifBlank { ch.optString("title", "") }.trim()
                val streamUrl = ch.optString("url", "").ifBlank { ch.optString("streamUrl", "") }.trim()
                if (chName.isBlank() || streamUrl.isBlank()) continue
                val poster = ch.optString("logo", "").ifBlank { ch.optString("poster", "") }.takeIf { it.isNotBlank() }
                val encoded = StreamPayload(
                    mediaType = "live",
                    tmdbId = 0,
                    title = chName,
                    directUrl = streamUrl
                ).encode()
                out.add(
                    newLiveSearchResponse(chName, "iptv://$encoded", TvType.Live) {
                        posterUrl = poster
                    }
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private data class EnabledScraperProvider(
        val id: String,
        val displayName: String
    )

    private suspend fun fetchEnabledScraperProviders(root: String): List<EnabledScraperProvider> {
        return try {
            val body = JSONObject(app.get("$root/providers").text)
            if (!body.optBoolean("success", false)) return emptyList()
            val arr = body.optJSONArray("providers") ?: return emptyList()
            val list = mutableListOf<EnabledScraperProvider>()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                if (!p.optBoolean("enabled", false)) continue
                val id = p.optString("id", "").trim()
                if (id.isEmpty()) continue
                val label = p.optString("alias", "").trim()
                    .ifBlank { p.optString("name", "").trim() }
                    .ifBlank { id }
                list.add(EnabledScraperProvider(id = id, displayName = label))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun resolveScraperApi(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (scraperBaseUrl.isBlank() || payload.tmdbId <= 0) return false
        val cleanBase = scraperBaseUrl.trim().replace(Regex("/+$"), "")
        val root = if (cleanBase.endsWith("/api/v2")) cleanBase else "$cleanBase/api/v2"

        val providers = fetchEnabledScraperProviders(root)
        val targets = if (providers.isNotEmpty()) {
            providers
        } else {
            listOf(EnabledScraperProvider(id = "vidsrc", displayName = "Scraper"))
        }

        var emittedAny = false
        for (prov in targets) {
            val baseParams = if (payload.mediaType == "tv" && payload.season != null && payload.episode != null) {
                "tmdbId=${payload.tmdbId}&season=${payload.season}&episode=${payload.episode}&provider=${urlEncode(prov.id)}"
            } else {
                "tmdbId=${payload.tmdbId}&provider=${urlEncode(prov.id)}"
            }
            val path = if (payload.mediaType == "tv" && payload.season != null && payload.episode != null) {
                "stream-tv"
            } else {
                "stream-movie"
            }

            var body = try {
                JSONObject(app.get("$root/$path?$baseParams").text)
            } catch (_: Exception) {
                continue
            }

            if (!body.optBoolean("success", false) &&
                body.optString("error", "").contains("Full stream collection is disabled", ignoreCase = true)
            ) {
                body = try {
                    JSONObject(app.get("$root/$path?$baseParams").text)
                } catch (_: Exception) {
                    continue
                }
            }

            if (!body.optBoolean("success", false)) continue
            val linksArr = body.optJSONArray("links") ?: continue

            for (i in 0 until linksArr.length()) {
                val item = linksArr.optJSONObject(i) ?: continue
                val streamUrl = item.optString("url", "")
                if (streamUrl.isBlank()) continue
                val qualityStr = item.optString("quality", "unknown quality")
                val server = item.optString("server", "").trim().ifBlank { prov.displayName }
                val audioLang = item.optString("language", "").ifBlank {
                    item.optString("lang", "").ifBlank { item.optString("audio", "") }
                }.trim()
                val isM3u8 = item.optBoolean("isM3U8", false) || streamUrl.contains(".m3u8", ignoreCase = true)
                val headersMap = mutableMapOf<String, String>()
                item.optJSONObject("headers")?.let { hObj ->
                    val keys = hObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = hObj.optString(k, "")
                        if (v.isNotBlank()) headersMap[k] = v
                    }
                }
                val streamTitle = buildString {
                    append(server)
                    append(" · ")
                    append(qualityStr)
                    if (audioLang.isNotBlank()) append(" [$audioLang]")
                }
                if (emitLink(
                        callback = callback,
                        sourceName = server,
                        streamName = streamTitle,
                        url = streamUrl,
                        isM3u8 = isM3u8,
                        headers = headersMap,
                        quality = parseQuality(qualityStr)
                    )
                ) {
                    emittedAny = true
                }

                item.optJSONArray("subtitles")?.let { subsArr ->
                    for (j in 0 until subsArr.length()) {
                        val sub = subsArr.optJSONObject(j) ?: continue
                        val subFile = sub.optString("file", "").ifBlank { sub.optString("url", "") }
                        if (subFile.isBlank()) continue
                        val lang = sub.optString("label", "").ifBlank { sub.optString("lang", "Unknown") }
                        subtitleCallback.invoke(newSubtitleFile(lang, subFile))
                    }
                }
            }
        }
        return emittedAny
    }

    private suspend fun emitLink(
        callback: (ExtractorLink) -> Unit,
        sourceName: String,
        streamName: String,
        url: String,
        isM3u8: Boolean,
        headers: Map<String, String> = emptyMap(),
        quality: Int = Qualities.Unknown.value
    ): Boolean {
        if (url.isBlank()) return false
        val linkType = if (isM3u8 || url.contains(".m3u8", ignoreCase = true)) {
            ExtractorLinkType.M3U8
        } else {
            ExtractorLinkType.VIDEO
        }
        callback.invoke(
            newExtractorLink(
                source = sourceName,
                name = streamName,
                url = url,
                type = linkType
            ) {
                this.referer = headers["Referer"] ?: headers["referer"] ?: mainUrl
                this.headers = headers
                this.quality = quality
            }
        )
        return true
    }

    // -----------------------------------------------------------------
    // 1. NetMirror (Nalanda)
    // -----------------------------------------------------------------
    private suspend fun resolveNetMirror(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (payload.tmdbId <= 0) return false
        val bases = listOf("https://net79.cc", "https://net27.cc")
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36",
            "Accept" to "application/json"
        )
        val streamHeaders = mapOf(
            "Referer" to "https://videodownloader.site/",
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"
        )

        var workingBase: String? = null
        for (b in bases) {
            try {
                val test = JSONObject(app.get("$b/api/embed-tmdb/857598", headers = headers).text)
                if (test.optBoolean("ok", false)) {
                    workingBase = b
                    break
                }
            } catch (_: Exception) {
            }
        }
        val base = workingBase ?: return false

        val endpoint = if (payload.mediaType == "tv" && payload.season != null && payload.episode != null) {
            "$base/api/embed-tmdb/${payload.tmdbId}?type=tv&s=${payload.season}&e=${payload.episode}"
        } else {
            "$base/api/embed-tmdb/${payload.tmdbId}"
        }

        val jsonStr = try {
            app.get(endpoint, headers = headers).text
        } catch (_: Exception) {
            return false
        }
        val obj = try {
            JSONObject(jsonStr)
        } catch (_: Exception) {
            return false
        }
        if (!obj.optBoolean("ok", false)) return false

        var emitted = false
        val seenKeys = mutableSetOf<String>()

        val streamsArr = obj.optJSONArray("streams")
        if (streamsArr != null) {
            val list = mutableListOf<JSONObject>()
            for (i in 0 until streamsArr.length()) {
                streamsArr.optJSONObject(i)?.let { list.add(it) }
            }
            list.sortByDescending { it.optInt("resolution", 0) }
            for (s in list) {
                val u = s.optString("url", "")
                if (u.isBlank()) continue
                val res = s.optString("resolution", "")
                val audioLang = s.optString("language", "").ifBlank {
                    s.optString("lang", "").ifBlank {
                        s.optString("audio", "").ifBlank { s.optString("title", "") }
                    }
                }.trim()
                val resLabel = if (res.isNotBlank()) "${res}p" else "Auto"
                val label = if (audioLang.isNotBlank()) "$resLabel [$audioLang]" else resLabel
                if (!seenKeys.add("$label|$u")) continue
                if (emitLink(
                        callback = callback,
                        sourceName = "Nalanda",
                        streamName = "Nalanda · $label",
                        url = u,
                        isM3u8 = u.contains("m3u8", ignoreCase = true),
                        headers = streamHeaders,
                        quality = parseQuality(res)
                    )
                ) {
                    emitted = true
                }
            }
        }

        for (pair in listOf("mp4" to obj.optString("mp4", ""), "fallbackHls" to obj.optString("fallbackHls", ""))) {
            var u = pair.second
            if (u.isBlank()) continue
            if (u.startsWith("/")) u = "$base$u"
            val label = if (pair.first == "mp4") {
                val r = obj.optString("resolution", "")
                if (r.isNotBlank()) "${r}p" else "MP4"
            } else {
                "HLS"
            }
            if (!seenKeys.add("$label|$u")) continue
            if (emitLink(
                    callback = callback,
                    sourceName = "Nalanda",
                    streamName = "Nalanda · $label",
                    url = u,
                    isM3u8 = u.contains("m3u8", ignoreCase = true),
                    headers = streamHeaders,
                    quality = parseQuality(label)
                )
            ) {
                emitted = true
            }
        }

        val captionsArr = obj.optJSONArray("captions")
        if (captionsArr != null) {
            for (i in 0 until captionsArr.length()) {
                val cap = captionsArr.optJSONObject(i) ?: continue
                var subUrl = cap.optString("url", "")
                if (subUrl.isBlank()) continue
                if (subUrl.startsWith("/")) subUrl = "$base$subUrl"
                subUrl = unwrapNetMirrorSubtitle(subUrl)
                val lang = cap.optString("name", "").trim().ifBlank {
                    cap.optString("lang", "").trim().ifBlank { "Unknown" }
                }
                subtitleCallback.invoke(newSubtitleFile(lang, subUrl))
            }
        }

        return emitted
    }

    private fun unwrapNetMirrorSubtitle(url: String): String {
        return try {
            val uri = java.net.URI(url)
            if (uri.path?.contains("/api/proxy/video") == true) {
                val query = uri.rawQuery ?: return url
                for (part in query.split("&")) {
                    val idx = part.indexOf("=")
                    if (idx > 0 && part.substring(0, idx) == "url") {
                        val decoded = java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                        if (decoded.isNotBlank()) return decoded
                    }
                }
            }
            url
        } catch (_: Exception) {
            url
        }
    }

    // -----------------------------------------------------------------
    // 2. Castle (Hampi) — Fetches ALL audio language tracks & resolutions
    // -----------------------------------------------------------------
    private suspend fun resolveCastle(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val base = "https://api.fstcy.com"
        val pkg = "com.external.castle"
        val channel = "IndiaA"
        val apkSignKey = "ED0955EB04E67A1D9F3305B95454FED485261475"
        val pepper = "T!BgJB"
        val ua = "okhttp/4.9.3"
        val headers = mapOf(
            "User-Agent" to ua,
            "Accept" to "application/json",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to "$base/"
        )

        val secKey = try {
            val secUrl = "$base/v0.1/system/getSecurityKey/1?channel=$channel&clientType=1&lang=en-US"
            val secObj = JSONObject(app.get(secUrl, headers = headers).text)
            secObj.optString("data", "").takeIf { it.isNotBlank() } ?: return false
        } catch (_: Exception) {
            return false
        }

        fun decryptCastle(blobB64: String, keyB64: String): JSONObject? {
            return try {
                val keyBytes = Base64.decode(keyB64, Base64.DEFAULT)
                val material = keyBytes + pepper.toByteArray(Charsets.UTF_8)
                val aesBytes = material.copyOfRange(0, 16)
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(aesBytes, "AES"),
                    IvParameterSpec(aesBytes)
                )
                val plain = String(
                    cipher.doFinal(Base64.decode(blobB64.trim(), Base64.DEFAULT)),
                    Charsets.UTF_8
                )
                val outer = JSONObject(plain)
                outer.optJSONObject("data") ?: outer
            } catch (_: Exception) {
                null
            }
        }

        fun unwrapCastle(raw: String, keyB64: String): JSONObject? {
            var blob = raw.trim()
            try {
                val obj = JSONObject(raw)
                val d = obj.optString("data", "")
                if (d.isNotBlank()) blob = d
            } catch (_: Exception) {
            }
            return decryptCastle(blob, keyB64)
        }

        suspend fun castleGet(url: String): JSONObject? {
            return try {
                unwrapCastle(app.get(url, headers = headers).text, secKey)
            } catch (_: Exception) {
                null
            }
        }

        suspend fun castlePost(url: String, body: JSONObject): JSONObject? {
            return try {
                val postHeaders = headers + mapOf("Content-Type" to "application/json; charset=utf-8")
                unwrapCastle(app.post(url, headers = postHeaders, json = body.toString()).text, secKey)
            } catch (_: Exception) {
                null
            }
        }

        val searchUrl = "$base/film-api/v1.1.0/movie/searchByKeyword" +
            "?channel=$channel&clientType=1&keyword=${urlEncode(payload.title).replace("+", "%20")}" +
            "&lang=en-US&mode=1&packageName=$pkg&page=1&size=30"
        val searchData = castleGet(searchUrl) ?: return false
        val rows = searchData.optJSONArray("rows") ?: return false

        var bestRow: JSONObject? = null
        var bestScore = 0.0
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val candTitle = row.optString("title", "")
            if (candTitle.isBlank()) continue
            val score = matchTitleScore(payload.title, candTitle)
            if (score > bestScore) {
                bestScore = score
                bestRow = row
                if (score >= 100.0) break
            }
        }
        val match = bestRow ?: return false
        var seriesId = match.optString("id", "").ifBlank { match.optString("redirectId", "") }
        if (seriesId.isBlank()) return false

        var detail = castleGet("$base/film-api/v1.9.9/movie?channel=$channel&clientType=1&lang=en-US&movieId=$seriesId&packageName=$pkg")
            ?: return false

        if (payload.mediaType == "tv" && payload.season != null) {
            val seasons = detail.optJSONArray("seasons")
            if (seasons != null && seasons.length() > 1) {
                for (i in 0 until seasons.length()) {
                    val sObj = seasons.optJSONObject(i) ?: continue
                    if (sObj.optString("number", "") == payload.season.toString()) {
                        val seasonMovieId = sObj.optString("movieId", "")
                        if (seasonMovieId.isNotBlank()) {
                            seriesId = seasonMovieId
                            detail = castleGet("$base/film-api/v1.9.9/movie?channel=$channel&clientType=1&lang=en-US&movieId=$seriesId&packageName=$pkg")
                                ?: return false
                        }
                        break
                    }
                }
            }
        }

        val episodes = detail.optJSONArray("episodes") ?: return false
        if (episodes.length() == 0) return false

        val targetEp: JSONObject? = if (payload.mediaType == "tv" && payload.episode != null) {
            var found: JSONObject? = null
            for (i in 0 until episodes.length()) {
                val ep = episodes.optJSONObject(i) ?: continue
                if (ep.optString("number", "") == payload.episode.toString()) {
                    found = ep
                    break
                }
            }
            found
        } else {
            episodes.optJSONObject(0)
        }

        val epObj = targetEp ?: return false
        val episodeId = epObj.optString("id", "")
        if (episodeId.isBlank()) return false

        // Always iterate ALL language tracks so every audio language is exposed
        val rawTracks = epObj.optJSONArray("tracks")
        val trackPlans = mutableListOf<Pair<String?, String>>()
        if (rawTracks != null && rawTracks.length() > 0) {
            for (i in 0 until rawTracks.length()) {
                val t = rawTracks.optJSONObject(i) ?: continue
                val langId = t.optString("languageId", "").takeIf { it.isNotBlank() }
                val langName = t.optString("languageName", "").trim()
                    .ifBlank { t.optString("abbreviate", "").trim() }
                trackPlans.add(langId to langName)
            }
        }
        if (trackPlans.isEmpty()) {
            trackPlans.add(null to "")
        }

        val videoEndpoint = "$base/film-api/v2.0.1/movie/getVideo2?clientType=1&packageName=$pkg&channel=$channel&lang=en-US"
        val resolutions = listOf(3 to "1080p", 2 to "720p", 1 to "480p")
        val seenKeys = mutableSetOf<String>()
        var subsCollected = false
        var emitted = false

        for ((langId, langName) in trackPlans) {
            for ((resCode, resLabel) in resolutions) {
                val reqBody = JSONObject().apply {
                    put("mode", "1")
                    put("appMarket", "GuanWang")
                    put("clientType", "1")
                    put("woolUser", "false")
                    put("apkSignKey", apkSignKey)
                    put("androidVersion", "13")
                    put("movieId", seriesId)
                    put("episodeId", episodeId)
                    put("isNewUser", "true")
                    put("resolution", resCode.toString())
                    put("packageName", pkg)
                    if (langId != null) put("languageId", langId)
                }

                val data = castlePost(videoEndpoint, reqBody) ?: continue
                val videoUrl = data.optString("videoUrl", "").ifBlank { data.optString("url", "") }
                if (videoUrl.isBlank()) continue

                if (!subsCollected) {
                    val subs = data.optJSONArray("subtitles")
                    if (subs != null) {
                        for (i in 0 until subs.length()) {
                            val s = subs.optJSONObject(i) ?: continue
                            val subUrl = s.optString("url", "")
                            if (subUrl.isBlank()) continue
                            val subLang = s.optString("abbreviate", "").ifBlank {
                                s.optString("title", "").ifBlank { "Unknown" }
                            }
                            subtitleCallback.invoke(newSubtitleFile(subLang, subUrl))
                        }
                    }
                    subsCollected = true
                }

                val label = if (langName.isNotBlank()) "$resLabel [$langName]" else resLabel
                // Deduplicate identical URL+label pairs while preserving all distinct audio tracks
                if (!seenKeys.add("$label|$videoUrl")) continue

                if (emitLink(
                        callback = callback,
                        sourceName = "Hampi",
                        streamName = "Hampi · $label",
                        url = videoUrl,
                        isM3u8 = videoUrl.contains("m3u8", ignoreCase = true),
                        headers = mapOf("Referer" to "$base/", "User-Agent" to ua),
                        quality = parseQuality(resLabel)
                    )
                ) {
                    emitted = true
                }
            }
        }

        return emitted
    }

    // -----------------------------------------------------------------
    // 3. MX Player (Dholavira)
    // -----------------------------------------------------------------
    private suspend fun resolveMxPlayer(
        payload: StreamPayload,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val apiBase = "https://api.mxplayer.in/v1/web"
        val userId = UUID.randomUUID().toString()
        val params = "device-density=2&platform=com.mxplay.desktop" +
            "&content-languages=hi,en,ta,te,ml,kn&kids-mode-enabled=false&userid=$userId"
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36",
            "Accept" to "application/json, text/plain, */*",
            "Content-Type" to "application/json",
            "Referer" to "https://www.mxplayer.in/",
            "Origin" to "https://www.mxplayer.in"
        )

        val wantedType = if (payload.mediaType == "tv") "tvshow" else "movie"
        val searchUrl = "$apiBase/search/resultv2?query=${urlEncode(payload.title)}&$params"
        val searchObj = try {
            JSONObject(app.post(searchUrl, headers = headers, json = "{}").text)
        } catch (_: Exception) {
            return false
        }

        var bestItem: JSONObject? = null
        var bestScore = 0.0
        val sections = searchObj.optJSONArray("sections")
        if (sections != null) {
            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i) ?: continue
                val items = sec.optJSONArray("items") ?: continue
                for (j in 0 until items.length()) {
                    val it = items.optJSONObject(j) ?: continue
                    if (it.optString("type", "") != wantedType) continue
                    val candTitle = it.optString("title", "")
                    val score = matchTitleScore(payload.title, candTitle)
                    if (score > bestScore) {
                        bestScore = score
                        bestItem = it
                    }
                }
            }
        }
        if (bestScore < 40.0 || bestItem == null) return false
        val itemId = bestItem.optString("id", "")
        if (itemId.isBlank()) return false

        val targetId: String
        val detailType: String
        val label: String

        if (payload.mediaType == "tv" && payload.season != null && payload.episode != null) {
            val epId = findMxEpisodeId(apiBase, itemId, payload.season, payload.episode, params, headers)
                ?: return false
            targetId = epId
            detailType = "episode"
            label = "${bestItem.optString("title", "MX Player")} S${payload.season}E${payload.episode}"
        } else {
            targetId = itemId
            detailType = "movie"
            label = bestItem.optString("title", "MX Player")
        }

        val detailObj = try {
            JSONObject(app.get("$apiBase/detail/video?type=$detailType&id=$targetId&$params", headers = headers).text)
        } catch (_: Exception) {
            return false
        }

        val streamObj = detailObj.optJSONObject("stream") ?: return false
        if (streamObj.length() == 0 || streamObj.optBoolean("drmProtect", false)) return false

        val audioLangs = mutableListOf<String>()
        detailObj.optJSONArray("languages")?.let { langsArr ->
            for (i in 0 until langsArr.length()) {
                val l = langsArr.optString(i, "").trim()
                if (l.isNotBlank()) audioLangs.add(l)
            }
        }
        val langTag = if (audioLangs.isNotEmpty()) " [${audioLangs.joinToString("/")}]" else ""

        val hlsUrls = resolveAllMxHls(streamObj)
        if (hlsUrls.isEmpty()) return false

        var emitted = false
        for ((tier, hlsUrl) in hlsUrls) {
            if (emitLink(
                    callback = callback,
                    sourceName = "Dholavira",
                    streamName = "Dholavira · $label ($tier)$langTag",
                    url = hlsUrl,
                    isM3u8 = true,
                    headers = mapOf("Referer" to "https://www.mxplayer.in/")
                )
            ) {
                emitted = true
            }
        }
        return emitted
    }

    private suspend fun findMxEpisodeId(
        apiBase: String,
        showId: String,
        season: Int,
        episode: Int,
        params: String,
        headers: Map<String, String>
    ): String? {
        return try {
            val showObj = JSONObject(app.get("$apiBase/detail/video?type=tvshow&id=$showId&$params", headers = headers).text)
            val tabs = showObj.optJSONArray("tabs") ?: return null
            var seasonApi: String? = null
            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i) ?: continue
                val tabTitle = tab.optString("title", "").lowercase()
                val seq = tab.optInt("sequence", -1)
                if (seq == season || tabTitle.contains("season $season")) {
                    seasonApi = tab.optString("api", "")
                    break
                }
            }
            if (seasonApi.isNullOrBlank() && tabs.length() > 0) {
                seasonApi = tabs.optJSONObject(0)?.optString("api", "")
            }
            if (seasonApi.isNullOrBlank()) return null

            var nextToken: String? = null
            do {
                var fullApi = seasonApi
                if (!fullApi.startsWith("http")) {
                    fullApi = "$apiBase/${fullApi.replaceFirst(Regex("^/+"), "")}"
                }
                val sep = if (fullApi.contains("?")) "&" else "?"
                val pageUrl = if (nextToken == null) {
                    "$fullApi${sep}$params"
                } else {
                    "$fullApi${sep}next=${urlEncode(nextToken)}&$params"
                }
                val pageObj = JSONObject(app.get(pageUrl, headers = headers).text)
                val items = pageObj.optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val it = items.optJSONObject(i) ?: continue
                        if (it.optInt("sequence", -1) == episode) {
                            val id = it.optString("id", "")
                            if (id.isNotBlank()) return id
                        }
                    }
                }
                val n = pageObj.optString("next", "")
                nextToken = n.takeIf { it.isNotBlank() }
            } while (nextToken != null)
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveAllMxHls(stream: JSONObject): List<Pair<String, String>> {
        val cdnBase = "https://d3sgzbosmwirao.cloudfront.net/"
        fun norm(u: String?): String {
            if (u.isNullOrBlank()) return ""
            return if (u.startsWith("http")) u else "$cdnBase${u.replaceFirst(Regex("^/+"), "")}"
        }

        val out = mutableListOf<Pair<String, String>>()
        val seen = mutableSetOf<String>()

        stream.optJSONObject("hls")?.let { hls ->
            for (k in listOf("high", "base", "main")) {
                val u = norm(hls.optString(k, ""))
                if (u.isNotBlank() && seen.add(u)) out.add(k.uppercase() to u)
            }
        }
        stream.optJSONObject("thirdParty")?.let { third ->
            val u = norm(third.optString("hlsUrl", ""))
            if (u.isNotBlank() && seen.add(u)) out.add("3RD" to u)
        }
        stream.optJSONObject("mxplay")?.optJSONObject("hls")?.let { hls2 ->
            for (k in listOf("high", "base", "main")) {
                val u = norm(hls2.optString(k, ""))
                if (u.isNotBlank() && seen.add(u)) out.add("MX-${k.uppercase()}" to u)
            }
        }
        return out
    }

    // -----------------------------------------------------------------
    // 4. Dramacool (Madurai) — Exposes VidBasic + Direct Servers
    // -----------------------------------------------------------------
    private suspend fun resolveDramacool(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val bases = listOf("https://asianc.id", "https://asianctv.do")
        val vidBasicOrigin = "https://vidbasic.top"
        val vidBasicKey = "94588293375053432799222445521289"
        val vidBasicIv = "5259228356829423"
        val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

        fun resolveUrl(href: String, base: String): String {
            if (href.startsWith("http")) return href
            if (href.startsWith("//")) return "https:$href"
            val cleanBase = base.trimEnd('/')
            return "$cleanBase${if (href.startsWith("/")) "" else "/"}$href"
        }

        fun decryptVidBasic(cipherB64: String): String? {
            return try {
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(vidBasicKey.toByteArray(Charsets.UTF_8), "AES"),
                    IvParameterSpec(vidBasicIv.toByteArray(Charsets.UTF_8))
                )
                String(cipher.doFinal(Base64.decode(cipherB64.trim(), Base64.DEFAULT)), Charsets.UTF_8)
            } catch (_: Exception) {
                null
            }
        }

        var detailHtml: String? = null
        var detailUrl: String? = null
        var activeBase = bases.first()

        for (b in bases) {
            try {
                val searchUrl = "$b/search?type=drama&keyword=${urlEncode(payload.title)}"
                val doc = app.get(searchUrl, headers = mapOf("User-Agent" to ua, "Referer" to "$b/")).document
                val candidates = doc.select("li a[href*=/drama-detail/]")
                var bestHref: String? = null
                var bestScore = 0.0
                for (a in candidates) {
                    val href = a.attr("href")
                    if (href.isBlank()) continue
                    val candTitle = a.attr("title").ifBlank {
                        a.parent()?.selectFirst("h3")?.text().orEmpty()
                    }
                    if (candTitle.isBlank()) continue
                    val score = matchTitleScore(payload.title, candTitle)
                    if (score > bestScore) {
                        bestScore = score
                        bestHref = href
                    }
                }
                if (bestHref != null && bestScore > 0.0) {
                    activeBase = b
                    detailUrl = resolveUrl(bestHref, b)
                    detailHtml = app.get(detailUrl, headers = mapOf("User-Agent" to ua, "Referer" to "$b/")).text
                    break
                }
            } catch (_: Exception) {
            }
        }

        val html = detailHtml ?: return false
        val epLinks = mutableListOf<Pair<String, Int?>>()
        val listIdx = html.indexOf("all-episode")
        if (listIdx >= 0) {
            val endIdx = html.indexOf("</ul>", listIdx).let { if (it >= 0) it else html.length }
            val block = html.substring(listIdx, endIdx)
            val liRegex = Regex("<li[^>]*>(.*?)</li>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            for (m in liRegex.findAll(block)) {
                val itemHtml = m.groupValues[1]
                val href = Regex("""<a\s[^>]*href="([^"]+)"""", RegexOption.IGNORE_CASE)
                    .find(itemHtml)?.groupValues?.get(1) ?: continue
                val epTitle = Regex("<h3[^>]*>([^<]*)</h3>", RegexOption.IGNORE_CASE)
                    .find(itemHtml)?.groupValues?.get(1)?.trim().orEmpty()
                val epNum = Regex("""episode\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
                    .find(epTitle)?.groupValues?.get(1)?.split(".")?.firstOrNull()?.toIntOrNull()
                epLinks.add(resolveUrl(href, activeBase) to epNum)
            }
        }
        val orderedEps = epLinks.reversed()
        if (orderedEps.isEmpty()) return false

        val targetEpUrl: String = if (payload.mediaType == "tv" && payload.episode != null) {
            orderedEps.firstOrNull { it.second == payload.episode }?.first
                ?: orderedEps.getOrNull(payload.episode - 1)?.first
                ?: return false
        } else {
            orderedEps.first().first
        }

        val epHtml = try {
            app.get(targetEpUrl, headers = mapOf("User-Agent" to ua, "Referer" to (detailUrl ?: activeBase))).text
        } catch (_: Exception) {
            return false
        }

        val iframeSrc = Regex("""<iframe[^>]*src="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(epHtml)?.groupValues?.get(1) ?: return false
        val embedUrl = resolveUrl(iframeSrc, vidBasicOrigin)
        val embedHtml = try {
            app.get(embedUrl, headers = mapOf("User-Agent" to ua, "Referer" to targetEpUrl)).text
        } catch (_: Exception) {
            return false
        }

        var emittedAny = false
        val serverRegex = Regex("""<li[^>]*data-video="([^"]+)"[^>]*>(.*?)</li>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        for (m in serverRegex.findAll(embedHtml)) {
            val v = m.groupValues[1].trim()
            if (v.isBlank()) continue
            val serverLabel = m.groupValues[2].replace(Regex("<[^>]+>"), "").trim().ifBlank { "Server" }
            val resolvedServer = resolveUrl(v, vidBasicOrigin)

            if (v.contains("3rdplayer")) {
                val playerHtml = try {
                    app.get(
                        resolvedServer,
                        headers = mapOf(
                            "User-Agent" to ua,
                            "Referer" to embedUrl,
                            "Origin" to vidBasicOrigin
                        )
                    ).text
                } catch (_: Exception) {
                    continue
                }

                val crypto = Regex("""data-name=['"]crypto['"][^>]*data-value=['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
                    .find(playerHtml)?.groupValues?.get(1)
                    ?: Regex("""data-value=['"]([^'"]+)['"][^>]*data-name=['"]crypto['"]""", RegexOption.IGNORE_CASE)
                        .find(playerHtml)?.groupValues?.get(1)
                    ?: continue

                val streamUrl = decryptVidBasic(crypto)?.takeIf { it.startsWith("http") } ?: continue

                try {
                    val subParam = java.net.URI(resolvedServer).rawQuery
                        ?.split("&")
                        ?.firstOrNull { it.startsWith("sub=") }
                        ?.substringAfter("sub=")
                    if (!subParam.isNullOrBlank()) {
                        val decodedSubParam = java.net.URLDecoder.decode(subParam, "UTF-8")
                        val subUrl = decryptVidBasic(decodedSubParam)?.takeIf { it.startsWith("http") }
                        if (subUrl != null) {
                            subtitleCallback.invoke(newSubtitleFile("English", subUrl))
                        }
                    }
                } catch (_: Exception) {
                }

                if (emitLink(
                        callback = callback,
                        sourceName = "Madurai",
                        streamName = "Madurai · VidBasic",
                        url = streamUrl,
                        isM3u8 = streamUrl.contains(".m3u8", ignoreCase = true),
                        headers = mapOf(
                            "Referer" to "$vidBasicOrigin/",
                            "Origin" to vidBasicOrigin,
                            "User-Agent" to ua
                        )
                    )
                ) {
                    emittedAny = true
                }
            } else {
                val lowerPath = try {
                    java.net.URI(resolvedServer).path?.lowercase().orEmpty()
                } catch (_: Exception) {
                    ""
                }
                if (lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".mp4")) {
                    if (emitLink(
                            callback = callback,
                            sourceName = "Madurai",
                            streamName = "Madurai · $serverLabel",
                            url = resolvedServer,
                            isM3u8 = lowerPath.endsWith(".m3u8"),
                            headers = mapOf("Referer" to embedUrl, "User-Agent" to ua)
                        )
                    ) {
                        emittedAny = true
                    }
                } else {
                    try {
                        loadExtractor(resolvedServer, embedUrl, subtitleCallback, callback)
                        emittedAny = true
                    } catch (_: Exception) {
                    }
                }
            }
        }

        return emittedAny
    }

    // -----------------------------------------------------------------
    // 5. YouTube (Travancore — Movies only)
    // -----------------------------------------------------------------
    private suspend fun resolveYouTube(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (payload.mediaType != "movie") return false

        val searchUrl = "https://www.youtube.com/youtubei/v1/search?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8&prettyPrint=false"
        val playerUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        val androidUa = "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
        val webUa = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

        val officialChannels = setOf(
            "UCrtwzlQDYRs4vReNd_Ro91w",
            "UCvANYBOSmq2IasMM-djF-cQ",
            "UCD85jumzboZE1k_tsbPzuVQ",
            "UCWNylFF5xSiHkUgLBAkrg7Q",
            "UCcGv6BE6dGAzgVGf0Ds-SXw",
            "UCohACvzMUuJhJ7llReBHRag",
            "UCGH6FMbhlmVDUP96nQVYe2Q",
            "UCBOmfqgTZi7yDp4-3Lr_3lA",
            "UCEKWXRsfUHkan-D_ljU8Asw",
            "UCYauDsl-rswjQGpA0_-Z9Pw",
            "UCpcsv3Ow-8IhoUGDEfPetsQ",
            "UCyoXW-Dse7fURq30EWl_CUA",
            "UCzqUBVAHHK6vz2e7z94tBuQ"
        )

        val blockedPhrases = listOf(
            "explained", "explanation", "full story", "audio story", "movie story",
            "story in malayalam", "story in hindi", "story in tamil", "story explained",
            "movie explained", "explained in malayalam", "explained in hindi",
            "explained in tamil", "katha", "kadhay", "vivaranam", "summary",
            "review", "narration", "narrated", "trailer", "teaser", "songs",
            "scenes", "climax", "comedy scenes"
        )
        val blockedRegexes = blockedPhrases.map {
            Regex("\\b${Regex.escape(it)}\\b", RegexOption.IGNORE_CASE)
        }

        fun isBlocked(text: String): Boolean = blockedRegexes.any { it.containsMatchIn(text) }

        fun runsText(node: JSONObject?): String {
            if (node == null) return ""
            val simple = node.optString("simpleText", "")
            if (simple.isNotBlank()) return simple
            val runs = node.optJSONArray("runs") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                sb.append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
            }
            return sb.toString()
        }

        fun parseLength(str: String?): Int? {
            if (str.isNullOrBlank()) return null
            val parts = str.split(":")
            if (parts.size > 3) return null
            var sec = 0
            for (p in parts) {
                val n = p.toIntOrNull() ?: return null
                sec = sec * 60 + n
            }
            return sec
        }

        val queryParts = mutableListOf(payload.title)
        payload.releaseYear?.let { if (it > 0) queryParts.add(it.toString()) }
        queryParts.add("full movie")

        val searchBody = JSONObject().apply {
            put("context", JSONObject().put("client", JSONObject().apply {
                put("clientName", "WEB")
                put("clientVersion", "2.20240111.09.00")
                put("hl", "en")
                put("gl", "US")
            }))
            put("query", queryParts.joinToString(" "))
        }

        val searchJson = try {
            JSONObject(
                app.post(
                    searchUrl,
                    headers = mapOf("Content-Type" to "application/json", "User-Agent" to webUa),
                    json = searchBody.toString()
                ).text
            )
        } catch (_: Exception) {
            return false
        }

        data class YtCand(
            val videoId: String,
            val title: String,
            val durationSec: Int,
            val channelId: String,
            val description: String
        )

        val candidates = mutableListOf<YtCand>()
        val sections = searchJson
            .optJSONObject("contents")
            ?.optJSONObject("twoColumnSearchResultsRenderer")
            ?.optJSONObject("primaryContents")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")

        if (sections != null) {
            for (i in 0 until sections.length()) {
                val secItems = sections.optJSONObject(i)
                    ?.optJSONObject("itemSectionRenderer")
                    ?.optJSONArray("contents") ?: continue
                for (j in 0 until secItems.length()) {
                    val renderer = secItems.optJSONObject(j)?.optJSONObject("videoRenderer") ?: continue
                    val vid = renderer.optString("videoId", "")
                    val vTitle = runsText(renderer.optJSONObject("title"))
                    val dur = parseLength(renderer.optJSONObject("lengthText")?.optString("simpleText", ""))
                    if (vid.isBlank() || vTitle.isBlank() || dur == null) continue

                    var chanId = ""
                    val ownerRuns = renderer.optJSONObject("ownerText")?.optJSONArray("runs")
                    if (ownerRuns != null && ownerRuns.length() > 0) {
                        chanId = ownerRuns.optJSONObject(0)
                            ?.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                            ?.optString("browseId", "").orEmpty()
                    }
                    if (chanId.isBlank()) {
                        val bylineRuns = renderer.optJSONObject("longBylineText")?.optJSONArray("runs")
                        if (bylineRuns != null && bylineRuns.length() > 0) {
                            chanId = bylineRuns.optJSONObject(0)
                                ?.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("browseEndpoint")
                                ?.optString("browseId", "").orEmpty()
                        }
                    }
                    val desc = runsText(renderer.optJSONObject("descriptionSnippet"))
                    candidates.add(YtCand(vid, vTitle, dur, chanId, desc))
                }
            }
        }

        val wantedTokens = tokenize(payload.title).toSet()
        if (wantedTokens.isEmpty()) return false
        val wantedNorm = wantedTokens.joinToString(" ")
        val runtimeSec = payload.runtimeMinutes?.times(60)

        val ranked = candidates.mapNotNull { cand ->
            val candTokens = tokenize(cand.title).toSet()
            if (!wantedTokens.all { candTokens.contains(it) }) return@mapNotNull null
            if (isBlocked("${cand.title} ${cand.description}")) return@mapNotNull null

            if (runtimeSec != null) {
                val diff = kotlin.math.abs(cand.durationSec - runtimeSec)
                if (diff > 30 * 60) return@mapNotNull null
            } else {
                if (cand.durationSec < 3600) return@mapNotNull null
                val isOff = officialChannels.contains(cand.channelId)
                val startsTitle = tokenize(cand.title).joinToString(" ").startsWith(wantedNorm)
                if (!isOff && !startsTitle) return@mapNotNull null
            }

            var rank = 0
            if (officialChannels.contains(cand.channelId)) rank += 100
            if (tokenize(cand.title).joinToString(" ").startsWith(wantedNorm)) rank += 10
            if (runtimeSec != null) {
                rank -= kotlin.math.abs(cand.durationSec - runtimeSec) / 60
            } else {
                rank -= kotlin.math.abs(cand.durationSec - 7200) / 60
            }
            cand to rank
        }.sortedByDescending { it.second }.map { it.first }

        var emittedAny = false
        for (cand in ranked.take(5)) {
            val playerBody = JSONObject().apply {
                put("context", JSONObject().put("client", JSONObject().apply {
                    put("clientName", "ANDROID")
                    put("clientVersion", "20.10.38")
                    put("userAgent", androidUa)
                    put("hl", "en")
                    put("timeZone", "UTC")
                    put("utcOffsetMinutes", 0)
                    put("osName", "Android")
                    put("osVersion", "11")
                }))
                put("videoId", cand.videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val playerJson = try {
                JSONObject(
                    app.post(
                        playerUrl,
                        headers = mapOf("Content-Type" to "application/json", "User-Agent" to androidUa),
                        json = playerBody.toString()
                    ).text
                )
            } catch (_: Exception) {
                continue
            }

            val status = playerJson.optJSONObject("playabilityStatus")?.optString("status", "")
            if (status != "OK") continue

            val isOfficial = officialChannels.contains(cand.channelId)
            val shortDesc = playerJson.optJSONObject("videoDetails")?.optString("shortDescription", "").orEmpty()
            if (!isOfficial && shortDesc.isNotBlank() && isBlocked("${cand.title} $shortDesc")) {
                continue
            }

            val formats = playerJson.optJSONObject("streamingData")?.optJSONArray("formats") ?: continue
            var bestUrl = ""
            var bestHeight = -1
            var bestLabel = ""
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val u = f.optString("url", "")
                val mime = f.optString("mimeType", "")
                if (u.isBlank() || !mime.startsWith("video/mp4")) continue
                val h = f.optInt("height", 0)
                if (h > bestHeight) {
                    bestHeight = h
                    bestUrl = u
                    bestLabel = f.optString("qualityLabel", "${h}p")
                }
            }
            if (bestUrl.isBlank()) continue

            val captionTracks = playerJson
                .optJSONObject("captions")
                ?.optJSONObject("playerCaptionsTracklistRenderer")
                ?.optJSONArray("captionTracks")
            if (captionTracks != null) {
                for (i in 0 until captionTracks.length()) {
                    val tr = captionTracks.optJSONObject(i) ?: continue
                    val baseSubUrl = tr.optString("baseUrl", "")
                    if (baseSubUrl.isBlank()) continue
                    val lang = runsText(tr.optJSONObject("name")).ifBlank {
                        tr.optString("languageCode", "Unknown")
                    }
                    subtitleCallback.invoke(newSubtitleFile(lang, "$baseSubUrl&fmt=vtt"))
                }
            }

            if (emitLink(
                    callback = callback,
                    sourceName = "Travancore",
                    streamName = "Travancore · ${bestLabel.ifBlank { "YouTube" }}",
                    url = bestUrl,
                    isM3u8 = false,
                    headers = mapOf("User-Agent" to androidUa),
                    quality = parseQuality(bestLabel)
                )
            ) {
                emittedAny = true
            }
        }

        return emittedAny
    }

    // -----------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------
    private fun tokenize(input: String): List<String> = input
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .split(" ")
        .filter { it.isNotBlank() }

    private fun matchTitleScore(wantRaw: String, candRaw: String): Double {
        val candCleaned = candRaw.replace(Regex("\\(\\d{4}\\)"), "").trim()
        val want = tokenize(wantRaw).joinToString("")
        val cand = tokenize(candCleaned).joinToString("")
        if (want.isEmpty() || cand.isEmpty()) return 0.0
        if (cand == want) return 100.0
        var score = 0.0
        if (cand.startsWith(want) || want.startsWith(cand)) {
            score += 40.0
        } else if (cand.contains(want) || want.contains(cand)) {
            score += 25.0
        }
        val wSet = tokenize(wantRaw).toSet()
        val cSet = tokenize(candCleaned).toSet()
        if (wSet.isNotEmpty() && cSet.isNotEmpty()) {
            val inter = wSet.intersect(cSet).size.toDouble()
            val union = wSet.union(cSet).size.toDouble()
            score += 35.0 * (inter / union)
        }
        return score
    }

    private fun parseQuality(raw: String): Int {
        val clean = raw.lowercase()
        return when {
            clean.contains("2160") || clean.contains("4k") -> Qualities.P2160.value
            clean.contains("1440") || clean.contains("2k") -> Qualities.P1440.value
            clean.contains("1080") -> Qualities.P1080.value
            clean.contains("720") -> Qualities.P720.value
            clean.contains("480") -> Qualities.P480.value
            clean.contains("360") -> Qualities.P360.value
            clean.contains("240") -> Qualities.P240.value
            else -> Qualities.Unknown.value
        }
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
}

