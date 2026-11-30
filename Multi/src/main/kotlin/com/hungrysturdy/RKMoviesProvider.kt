package com.hungrysturdy

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

class RKMoviesProvider : MainAPI() {

    override var mainUrl = "https://h5-api.aoneroom.com"
    override var name = "RKMovies"
    override val hasMainPage = true
    override var lang = "hi"

    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime
    )

    private val apiBase = "$mainUrl/wefeed-h5api-bff"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val posterHeaders = mapOf(
        "Referer" to "https://movie-box.co/",
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    )

    private val defaultHeaders: Map<String, String>
        get() = mapOf(
            "Accept" to "application/json",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to "https://movie-box.co/",
            "Origin" to "https://movie-box.co",
            "X-Client-Info" to """{"timezone":"Asia/Kolkata"}""",
            "X-Request-Lang" to "en",
            "X-Forwarded-For" to "34.80.0.1",
            "X-Real-IP" to "34.80.0.1",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        )

        override val mainPage = mainPageOf(
        // -------- CORE & TRENDING --------
        "home" to "Home",
        "trending" to "Trending Now",
        """{"channelId":1,"sort":"Latest"}""" to "Latest Movies",
        """{"channelId":1,"sort":"Hottest"}""" to "Popular Movies",
        """{"channelId":1,"sort":"Rating"}""" to "Top Rated Movies",
        """{"channelId":2,"sort":"Latest"}""" to "Latest TV Shows",
        """{"channelId":2,"sort":"Hottest"}""" to "Popular TV Shows",
        """{"channelId":2,"sort":"Rating"}""" to "Top Rated TV Shows",
        """{"channelId":1006,"genre":"Anime","sort":"Hottest"}""" to "Anime",
        """{"channelId":1006,"genre":"Anime","sort":"Latest"}""" to "Latest Anime",

        // -------- REGIONAL & LANGUAGE DUBS --------
        """{"channelId":1,"classify":"Hindi dub","country":"India","sort":"Hottest"}""" to "Bollywood",
        """{"channelId":1,"classify":"Hindi dub","sort":"Hottest"}""" to "Hindi Dubbed Movies",
        """{"channelId":2,"classify":"Hindi dub","sort":"Hottest"}""" to "Hindi Dubbed Series",
        """{"channelId":1,"classify":"Tamil dub","sort":"Hottest"}""" to "Tamil",
        """{"channelId":1,"classify":"Telugu dub","sort":"Hottest"}""" to "Telugu",
        """{"channelId":1,"classify":"Malayalam dub","sort":"Hottest"}""" to "Malayalam",
        """{"channelId":1,"classify":"Kannada dub","sort":"Hottest"}""" to "Kannada",
        """{"channelId":1,"classify":"Punjabi dub","sort":"Hottest"}""" to "Punjabi",
        """{"channelId":1,"classify":"Bengali dub","sort":"Hottest"}""" to "Bengali",
        """{"channelId":1,"classify":"Urdu dub","sort":"Hottest"}""" to "Urdu Dubbed",
        """{"channelId":1,"classify":"English dub","sort":"Hottest"}""" to "English Dubbed",

        // -------- COUNTRIES & DRAMAS --------
        """{"channelId":1,"country":"United States","sort":"Hottest"}""" to "Hollywood",
        """{"channelId":2,"country":"United States","sort":"Hottest"}""" to "Western TV",
        """{"channelId":2,"country":"Korea","sort":"Hottest"}""" to "K-Drama",
        """{"channelId":2,"country":"China","sort":"Hottest"}""" to "C-Drama",
        """{"channelId":2,"country":"Thailand","sort":"Hottest"}""" to "Thai BL & Dramas",
        """{"channelId":2,"country":"Japan","sort":"Hottest"}""" to "J-Drama",
        """{"channelId":2,"country":"Turkey","sort":"Hottest"}""" to "Turkish Dramas",
        """{"channelId":2,"country":"Pakistan","sort":"Hottest"}""" to "Pakistani Dramas",

        // -------- ALL GENRES (MOVIES) --------
        """{"channelId":1,"genre":"Action","sort":"Hottest"}""" to "Action",
        """{"channelId":1,"genre":"Adventure","sort":"Hottest"}""" to "Adventure",
        """{"channelId":1,"genre":"Animation","sort":"Hottest"}""" to "Animation",
        """{"channelId":1,"genre":"Biography","sort":"Hottest"}""" to "Biography",
        """{"channelId":1,"genre":"Comedy","sort":"Hottest"}""" to "Comedy",
        """{"channelId":1,"genre":"Crime","sort":"Hottest"}""" to "Crime",
        """{"channelId":1,"genre":"Documentary","sort":"Hottest"}""" to "Documentary",
        """{"channelId":1,"genre":"Drama","sort":"Hottest"}""" to "Drama",
        """{"channelId":1,"genre":"Family","sort":"Hottest"}""" to "Family",
        """{"channelId":1,"genre":"Fantasy","sort":"Hottest"}""" to "Fantasy",
        """{"channelId":1,"genre":"Film-Noir","sort":"Hottest"}""" to "Film-Noir",
        """{"channelId":1,"genre":"History","sort":"Hottest"}""" to "History",
        """{"channelId":1,"genre":"Horror","sort":"Hottest"}""" to "Horror",
        """{"channelId":1,"genre":"LGBTQ","sort":"Hottest"}""" to "LGBTQ",
        """{"channelId":1,"genre":"Music","sort":"Hottest"}""" to "Music",
        """{"channelId":1,"genre":"Musical","sort":"Hottest"}""" to "Musical",
        """{"channelId":1,"genre":"Mystery","sort":"Hottest"}""" to "Mystery",
        """{"channelId":1,"genre":"Romance","sort":"Hottest"}""" to "Romance",
        """{"channelId":1,"genre":"Sci-Fi","sort":"Hottest"}""" to "Sci-Fi",
        """{"channelId":1,"genre":"Short","sort":"Hottest"}""" to "Short Films",
        """{"channelId":1,"genre":"Sport","sort":"Hottest"}""" to "Sport",
        """{"channelId":1,"genre":"Thriller","sort":"Hottest"}""" to "Thriller",
        """{"channelId":1,"genre":"War","sort":"Hottest"}""" to "War",
        """{"channelId":1,"genre":"Western","sort":"Hottest"}""" to "Western",

        // -------- TV-SPECIFIC GENRES --------
        """{"channelId":2,"genre":"Reality-TV","sort":"Hottest"}""" to "Reality TV",
        """{"channelId":2,"genre":"Game-Show","sort":"Hottest"}""" to "Game Shows",
        """{"channelId":2,"genre":"Talk-Show","sort":"Hottest"}""" to "Talk Shows",
        """{"channelId":2,"genre":"News","sort":"Hottest"}""" to "News"
    )

    // ---------------- MAIN PAGE ----------------

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {

        if (request.data == "home") {
            if (page > 1) return newHomePageResponse(emptyList(), hasNext = false)

            val homeRes = runCatching {
                app.get("$apiBase/home", headers = defaultHeaders)
                    .parsedSafe<HomeApiResponse>()
            }.getOrNull()

            val skipTypes = setOf("BANNER", "FILTER", "SPORT_LIVE")
            val lists = mutableListOf<HomePageList>()

            homeRes?.data?.operatingList?.forEach { op ->
                val opType = op.type ?: ""
                val opTitle = op.title?.trim() ?: ""
                if (opType in skipTypes) return@forEach
                if (opTitle.contains("hot short tv", ignoreCase = true)) return@forEach

                val items = op.subjects
                    ?.mapNotNull { it.toSearchResponse() }
                    ?.distinctBy { it.url }
                    ?: emptyList()

                if (items.isNotEmpty()) {
                    lists.add(
                        HomePageList(
                            name = opTitle.ifBlank { "Featured" },
                            list = items
                        )
                    )
                }
            }

            return newHomePageResponse(lists, hasNext = false)
        }

        val response = runCatching {
            if (request.data == "trending") {
                app.get(
                    "$apiBase/subject/trending?page=$page&perPage=30",
                    headers = defaultHeaders
                ).parsedSafe<ListApiResponse>()
            } else {
                val baseMap = parseJson<MutableMap<String, Any>>(request.data)
                baseMap["page"] = page
                baseMap["perPage"] = 30
                val body = baseMap.toJson().toRequestBody(jsonMediaType)

                app.post(
                    "$apiBase/subject/filter",
                    headers = defaultHeaders,
                    requestBody = body
                ).parsedSafe<ListApiResponse>()
            }
        }.getOrNull()

        val data = response?.data
            ?: return newHomePageResponse(request.name, emptyList())

        val subjects = data.subjectList ?: data.items ?: emptyList()

        val items = subjects.mapNotNull {
            it.toSearchResponse()
        }.distinctBy { it.url }

        val hasNext = data.pager?.hasMore ?: (items.size >= 20)

        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    // ---------------- SEARCH ----------------

    override suspend fun search(query: String): List<SearchResponse> {
        val payload = mapOf(
            "keyword" to query,
            "page" to 1,
            "perPage" to 40,
            "subjectType" to 0
        ).toJson().toRequestBody(jsonMediaType)

        val response = runCatching {
            app.post(
                "$apiBase/subject/search",
                headers = defaultHeaders,
                requestBody = payload
            ).parsedSafe<ListApiResponse>()
        }.getOrNull()

        val data = response?.data ?: return emptyList()

        return (data.items ?: data.subjectList ?: emptyList())
            .mapNotNull { it.toSearchResponse() }
            .distinctBy { it.url }
    }

    // ---------------- LOAD DETAIL ----------------

    override suspend fun load(url: String): LoadResponse? {
        val detailPath = url.substringAfter("/movieDetail/")
            .substringBefore("?")
            .trim('/')

        if (detailPath.isBlank()) return null

        val encoded = URLEncoder.encode(detailPath, "UTF-8")

        val response = runCatching {
            app.get(
                "$apiBase/detail?detailPath=$encoded",
                headers = defaultHeaders
            ).parsedSafe<DetailApiResponse>()
        }.getOrNull() ?: return null

        val detail = response.data ?: return null
        val subject = detail.subject ?: return null

        val title = subject.title ?: return null
        val poster = formatPosterUrl(subject.cover?.url, 600)
        val year = subject.releaseDate?.take(4)?.toIntOrNull()
        val plot = subject.description

        val tags = subject.genre
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()

        val score = Score.from10(subject.imdbRatingValue)

        val actors = detail.stars
            ?.mapNotNull { star ->
                val actorName = star.name?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null

                ActorData(
                    Actor(actorName, formatPosterUrl(star.avatarUrl, 200)),
                    roleString = star.character
                )
            }
            ?.distinctBy { it.actor.name }

        val recommendations = subject.subjectId?.let { sid ->
            val encodedSid = URLEncoder.encode(sid, "UTF-8")
            runCatching {
                app.get(
                    "$apiBase/subject/detail-rec?subjectId=$encodedSid&page=1&perPage=12",
                    headers = defaultHeaders
                ).parsedSafe<ListApiResponse>()
                    ?.data
                    ?.let {
                        (it.items ?: it.subjectList ?: emptyList())
                            .mapNotNull { item -> item.toSearchResponse() }
                            .distinctBy { it.url }
                    }
            }.getOrNull()
        }

        // Collect all available audio dubs
        val dubTargets = subject.dubs
            ?.mapNotNull { dub ->
                val dp = dub.detailPath?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val langLabel = dub.lanName?.trim()?.takeIf { it.isNotBlank() } ?: "Audio"
                DubTarget(
                    subjectId = dub.subjectId?.takeIf { it.isNotBlank() },
                    detailPath = dp,
                    lanName = langLabel
                )
            }
            ?.distinctBy { it.detailPath }
            ?: emptyList()

        val seasons = detail.resource?.seasons ?: emptyList()
        val isMovie = seasons.isEmpty() || (seasons.size == 1 && seasons[0].se == 0)

        val subjectId = subject.subjectId ?: ""
        val finalDetailPath = subject.detailPath ?: detailPath

        if (isMovie) {
            val playData = PlayLoadData(
                subjectId = subjectId,
                detailPath = finalDetailPath,
                se = 0,
                ep = 0,
                dubs = dubTargets
            ).toJson()

            return newMovieLoadResponse(title, url, TvType.Movie, playData) {
                this.posterUrl = poster
                this.posterHeaders = this@RKMoviesProvider.posterHeaders
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = score
                this.actors = actors
                this.recommendations = recommendations
            }
        }

        val episodes = mutableListOf<Episode>()
        val usedEpisodes = mutableSetOf<String>()

        for (season in seasons) {
            val seasonNumber = season.se ?: continue

            val episodeNumbers = if (!season.allEp.isNullOrBlank()) {
                season.allEp.split(",").mapNotNull { it.trim().toIntOrNull() }
            } else {
                val maxEpisode = season.maxEp ?: 0
                if (maxEpisode <= 0) emptyList() else (1..maxEpisode).toList()
            }

            for (episodeNumber in episodeNumbers.distinct().sorted()) {
                if (episodeNumber <= 0) continue
                val episodeKey = "$seasonNumber-$episodeNumber"
                if (!usedEpisodes.add(episodeKey)) continue

                val playData = PlayLoadData(
                    subjectId = subjectId,
                    detailPath = finalDetailPath,
                    se = seasonNumber,
                    ep = episodeNumber,
                    dubs = dubTargets
                ).toJson()

                episodes.add(
                    newEpisode(playData) {
                        this.name = "Episode $episodeNumber"
                        this.season = seasonNumber
                        this.episode = episodeNumber
                    }
                )
            }
        }

        if (episodes.isEmpty()) return null

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
            this.posterUrl = poster
            this.posterHeaders = this@RKMoviesProvider.posterHeaders
            this.year = year
            this.plot = plot
            this.tags = tags
            this.score = score
            this.actors = actors
            this.recommendations = recommendations
        }
    }

    // ---------------- LOAD LINKS (ALL AUDIO LANGUAGES) ----------------

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val playReq = runCatching {
            parseJson<PlayLoadData>(data)
        }.getOrNull() ?: return false

        if (playReq.subjectId.isBlank()) return false

        // Build list of all audio language targets (Hindi first if available)
        val targets = mutableListOf<DubTarget>()
        val primaryDub = playReq.dubs.find { it.detailPath == playReq.detailPath }
        targets.add(
            DubTarget(
                subjectId = playReq.subjectId,
                detailPath = playReq.detailPath,
                lanName = primaryDub?.lanName ?: "Original"
            )
        )
        playReq.dubs.forEach { dub ->
            if (dub.detailPath != playReq.detailPath && dub.detailPath.isNotBlank()) {
                targets.add(dub)
            }
        }

        // Put Hindi dubs at the top for quick selection
        val sortedTargets = targets.sortedByDescending {
            it.lanName.contains("hindi", ignoreCase = true)
        }

        val usedSubtitles = mutableSetOf<String>()
        val usedStreamUrls = mutableSetOf<String>()
        var emitted = 0

        for (target in sortedTargets) {
            val targetSid = target.subjectId?.takeIf { it.isNotBlank() } ?: runCatching {
                val encDp = URLEncoder.encode(target.detailPath, "UTF-8")
                app.get("$apiBase/detail?detailPath=$encDp", headers = defaultHeaders)
                    .parsedSafe<DetailApiResponse>()?.data?.subject?.subjectId
            }.getOrNull()

            if (targetSid.isNullOrBlank()) continue

            val encodedSid = URLEncoder.encode(targetSid, "UTF-8")
            val encodedDp = URLEncoder.encode(target.detailPath, "UTF-8")

            val playHeaders = defaultHeaders + mapOf(
                "Referer" to "https://movie-box.co/movies/${target.detailPath}"
            )

            val playUrl = "$apiBase/subject/play?subjectId=$encodedSid&se=${playReq.se}&ep=${playReq.ep}&detailPath=$encodedDp"

            val response = runCatching {
                app.get(playUrl, headers = playHeaders)
                    .parsedSafe<PlayApiResponse>()
            }.getOrNull()

            val playData = response?.data ?: continue

            val streams = (
                (playData.streams ?: emptyList()) +
                (playData.hls ?: emptyList())
            )
                .filter { it.vipLocked != true && !it.url.isNullOrBlank() }
                .distinctBy { it.url }

            if (streams.isEmpty()) continue

            // Fetch subtitles
            streams.firstOrNull()?.id?.takeIf { it.isNotBlank() }?.let { streamId ->
                val captionUrl = "$apiBase/subject/caption?id=${URLEncoder.encode(streamId, "UTF-8")}&subjectId=$encodedSid&detailPath=$encodedDp"
                val captionResponse = runCatching {
                    app.get(captionUrl, headers = playHeaders)
                        .parsedSafe<CaptionApiResponse>()
                }.getOrNull()

                captionResponse?.data?.captions?.forEach { caption ->
                    val subtitleUrl = caption.url?.takeIf { it.isNotBlank() } ?: return@forEach
                    if (usedSubtitles.add(subtitleUrl)) {
                        subtitleCallback.invoke(
                            SubtitleFile(
                                lang = caption.lanName ?: caption.lan ?: "Subtitle",
                                url = subtitleUrl
                            )
                        )
                    }
                }
            }

            // Emit video links labeled with audio language
            for (stream in streams) {
                val streamUrl = stream.url?.takeIf { it.isNotBlank() } ?: continue
                if (!usedStreamUrls.add(streamUrl)) continue

                val isM3u8 = stream.format.equals("HLS", ignoreCase = true) ||
                    streamUrl.contains(".m3u8", ignoreCase = true)

                val quality = getQualityFromName(stream.resolutions)
                val resLabel = stream.resolutions?.takeIf { it.isNotBlank() && it != "0" }?.let { "${it}p" } ?: ""

                callback.invoke(
                    newExtractorLink(
                        source = "$name [${target.lanName}]",
                        name = "$name [${target.lanName}] $resLabel".trim(),
                        url = streamUrl,
                        type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "https://movie-box.co/"
                        this.quality = quality
                    }
                )
                emitted++
            }
        }

        return emitted > 0
    }

    // ---------------- HELPERS ----------------

    private fun formatPosterUrl(rawUrl: String?, width: Int = 350): String? {
        val url = rawUrl?.trim()?.takeIf { it.startsWith("http") } ?: return null
        if (url.contains("imdb", ignoreCase = true) || url.endsWith(".gif", ignoreCase = true)) {
            return url
        }
        return if (url.contains("aoneroom.com", ignoreCase = true) && !url.contains("x-oss-process=")) {
            val sep = if (url.contains("?")) "&" else "?"
            "$url${sep}x-oss-process=image/resize,w_$width/format,webp"
        } else {
            url
        }
    }

    private fun Subject.toSearchResponse(): SearchResponse? {
        val dp = detailPath?.takeIf { it.isNotBlank() } ?: return null
        val title = title?.takeIf { it.isNotBlank() } ?: return null
        val poster = formatPosterUrl(cover?.url, 350) ?: return null
        val href = "$mainUrl/movieDetail/$dp"

        val type = when (subjectType) {
            2 -> TvType.TvSeries
            1006 -> TvType.Anime
            else -> TvType.Movie
        }

        return newMovieSearchResponse(title, href, type) {
            this.posterUrl = poster
            this.posterHeaders = this@RKMoviesProvider.posterHeaders
            this.year = releaseDate?.take(4)?.toIntOrNull()
        }
    }

    // ---------------- DATA CLASSES ----------------

    data class PlayLoadData(
        val subjectId: String,
        val detailPath: String,
        val se: Int,
        val ep: Int,
        val dubs: List<DubTarget> = emptyList()
    )

    data class DubTarget(
        val subjectId: String? = null,
        val detailPath: String,
        val lanName: String
    )

    data class DubItem(
        @JsonProperty("subjectId") val subjectId: String? = null,
        @JsonProperty("lanName") val lanName: String? = null,
        @JsonProperty("lanCode") val lanCode: String? = null,
        @JsonProperty("detailPath") val detailPath: String? = null
    )

    data class HomeApiResponse(
        @JsonProperty("code") val code: Int? = null,
        @JsonProperty("data") val data: HomeData? = null
    )

    data class HomeData(
        @JsonProperty("operatingList") val operatingList: List<OperatingItem>? = null
    )

    data class OperatingItem(
        @JsonProperty("type") val type: String? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("subjects") val subjects: List<Subject>? = null
    )

    data class ListApiResponse(
        @JsonProperty("code") val code: Int? = null,
        @JsonProperty("message") val message: String? = null,
        @JsonProperty("data") val data: ListData? = null
    )

    data class DetailApiResponse(
        @JsonProperty("code") val code: Int? = null,
        @JsonProperty("message") val message: String? = null,
        @JsonProperty("data") val data: DetailData? = null
    )

    data class PlayApiResponse(
        @JsonProperty("code") val code: Int? = null,
        @JsonProperty("message") val message: String? = null,
        @JsonProperty("data") val data: PlayData? = null
    )

    data class CaptionApiResponse(
        @JsonProperty("code") val code: Int? = null,
        @JsonProperty("message") val message: String? = null,
        @JsonProperty("data") val data: CaptionData? = null
    )

    data class ListData(
        @JsonProperty("subjectList") val subjectList: List<Subject>? = null,
        @JsonProperty("items") val items: List<Subject>? = null,
        @JsonProperty("pager") val pager: Pager? = null
    )

    data class Pager(
        @JsonProperty("hasMore") val hasMore: Boolean? = null
    )

    data class Subject(
        @JsonProperty("subjectId") val subjectId: String? = null,
        @JsonProperty("detailPath") val detailPath: String? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("cover") val cover: Cover? = null,
        @JsonProperty("releaseDate") val releaseDate: String? = null,
        @JsonProperty("countryName") val countryName: String? = null,
        @JsonProperty("genre") val genre: String? = null,
        @JsonProperty("imdbRatingValue") val imdbRatingValue: String? = null,
        @JsonProperty("description") val description: String? = null,
        @JsonProperty("subjectType") val subjectType: Int? = null,
        @JsonProperty("dubs") val dubs: List<DubItem>? = null
    )

    data class Cover(
        @JsonProperty("url") val url: String? = null
    )

    data class DetailData(
        @JsonProperty("subject") val subject: Subject? = null,
        @JsonProperty("stars") val stars: List<Star>? = null,
        @JsonProperty("resource") val resource: Resource? = null
    )

    data class Star(
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("character") val character: String? = null,
        @JsonProperty("avatarUrl") val avatarUrl: String? = null
    )

    data class Resource(
        @JsonProperty("seasons") val seasons: List<Season>? = null
    )

    data class Season(
        @JsonProperty("se") val se: Int? = null,
        @JsonProperty("maxEp") val maxEp: Int? = null,
        @JsonProperty("allEp") val allEp: String? = null
    )

    data class PlayData(
        @JsonProperty("streams") val streams: List<StreamItem>? = null,
        @JsonProperty("hls") val hls: List<StreamItem>? = null
    )

    data class StreamItem(
        @JsonProperty("id") val id: String? = null,
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("resolutions") val resolutions: String? = null,
        @JsonProperty("format") val format: String? = null,
        @JsonProperty("vipLocked") val vipLocked: Boolean? = null
    )

    data class CaptionData(
        @JsonProperty("captions") val captions: List<CaptionItem>? = null
    )

    data class CaptionItem(
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("lanName") val lanName: String? = null,
        @JsonProperty("lan") val lan: String? = null
    )
}

