package com.hungrysturdy

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import java.net.URLEncoder

class RKMoviesProvider : MainAPI() {

    override var mainUrl = "https://rkmovies.dpdns.org"
    override var name = "RKMovies"
    override val hasMainPage = true
    override var lang = "hi"

    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime
    )

    private var cachedAdToken: String? = null
    private val tokenParamName = "token"

    private val defaultHeaders: Map<String, String>
        get() = mapOf(
            "Referer" to "$mainUrl/",
            "Origin" to mainUrl,
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        )

    override val mainPage = mainPageOf(
        // -------- TRENDING & CORE --------
        "trending" to "Trending Now",
        "filter?channelId=1&sort=Latest" to "Latest Movies",
        "filter?channelId=1&sort=Hottest" to "Popular Movies",
        "filter?channelId=1&sort=Rating" to "Top Rated Movies",
        "filter?channelId=2&sort=Latest" to "Latest TV Shows",
        "filter?channelId=2&sort=Hottest" to "Popular TV Shows",
        "filter?channelId=2&sort=Rating" to "Top Rated TV Shows",
        "filter?channelId=1006&genre=Anime&sort=Hottest" to "Anime",
        "filter?channelId=1006&genre=Anime&sort=Latest" to "Latest Anime",

        // -------- REGIONAL & LANGUAGE CATEGORIES --------
        "filter?channelId=1&classify=Hindi+dub&country=India&sort=Hottest" to "Bollywood",
        "filter?channelId=1&classify=Hindi+dub&sort=Hottest" to "Hindi Dubbed Movies",
        "filter?channelId=2&classify=Hindi+dub&sort=Hottest" to "Hindi Dubbed Series",
        "filter?channelId=1&classify=Tamil+dub,Telugu+dub,Malayalam+dub,Kannada+dub&sort=Hottest" to "South Indian",
        "filter?channelId=1&classify=Tamil+dub&sort=Hottest" to "Tamil",
        "filter?channelId=1&classify=Telugu+dub&sort=Hottest" to "Telugu",
        "filter?channelId=1&classify=Malayalam+dub&sort=Hottest" to "Malayalam",
        "filter?channelId=1&classify=Kannada+dub&sort=Hottest" to "Kannada",
        "filter?channelId=1&classify=Punjabi+dub&sort=Hottest" to "Punjabi",
        "filter?channelId=1&classify=Bengali+dub&sort=Hottest" to "Bengali",
        "filter?channelId=1&classify=Urdu+dub&sort=Hottest" to "Urdu Dubbed",
        "filter?channelId=1&country=United+States&sort=Hottest" to "Hollywood",
        "filter?channelId=2&country=United+States&sort=Hottest" to "Western TV",
        "filter?channelId=2&country=Korea&sort=Hottest" to "K-Drama",
        "filter?channelId=2&country=China&sort=Hottest" to "C-Drama",
        "filter?channelId=2&country=Thailand&sort=Hottest" to "Thai BL & Dramas",
        "filter?channelId=2&country=Japan&sort=Hottest" to "J-Drama",
        "filter?channelId=2&country=Turkey&sort=Hottest" to "Turkish Dramas",
        "filter?channelId=2&country=Pakistan&sort=Hottest" to "Pakistani Dramas",

        // -------- ALL GENRES (MOVIES) --------
        "filter?channelId=1&genre=Action&sort=Hottest" to "Action",
        "filter?channelId=1&genre=Adventure&sort=Hottest" to "Adventure",
        "filter?channelId=1&genre=Animation&sort=Hottest" to "Animation",
        "filter?channelId=1&genre=Biography&sort=Hottest" to "Biography",
        "filter?channelId=1&genre=Comedy&sort=Hottest" to "Comedy",
        "filter?channelId=1&genre=Crime&sort=Hottest" to "Crime",
        "filter?channelId=1&genre=Documentary&sort=Hottest" to "Documentary",
        "filter?channelId=1&genre=Drama&sort=Hottest" to "Drama",
        "filter?channelId=1&genre=Family&sort=Hottest" to "Family",
        "filter?channelId=1&genre=Fantasy&sort=Hottest" to "Fantasy",
        "filter?channelId=1&genre=Film-Noir&sort=Hottest" to "Film-Noir",
        "filter?channelId=1&genre=History&sort=Hottest" to "History",
        "filter?channelId=1&genre=Horror&sort=Hottest" to "Horror",
        "filter?channelId=1&genre=LGBTQ&sort=Hottest" to "LGBTQ",
        "filter?channelId=1&genre=Music&sort=Hottest" to "Music",
        "filter?channelId=1&genre=Musical&sort=Hottest" to "Musical",
        "filter?channelId=1&genre=Mystery&sort=Hottest" to "Mystery",
        "filter?channelId=1&genre=Romance&sort=Hottest" to "Romance",
        "filter?channelId=1&genre=Sci-Fi&sort=Hottest" to "Sci-Fi",
        "filter?channelId=1&genre=Short&sort=Hottest" to "Short Films",
        "filter?channelId=1&genre=Sport&sort=Hottest" to "Sport",
        "filter?channelId=1&genre=Thriller&sort=Hottest" to "Thriller",
        "filter?channelId=1&genre=War&sort=Hottest" to "War",
        "filter?channelId=1&genre=Western&sort=Hottest" to "Western",

        // -------- TV-SPECIFIC & OTHER GENRES --------
        "filter?channelId=2&genre=Reality-TV&sort=Hottest" to "Reality TV",
        "filter?channelId=2&genre=Game-Show&sort=Hottest" to "Game Shows",
        "filter?channelId=2&genre=Talk-Show&sort=Hottest" to "Talk Shows",
        "filter?channelId=2&genre=News&sort=Hottest" to "News",
        "filter?channelId=1&genre=Other&sort=Hottest" to "Other"
    )

    // ---------------- MAIN PAGE ----------------

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {

        val url = if (request.data == "trending") {
            "$mainUrl/api/trending?page=$page&perPage=30"
        } else {
            "$mainUrl/api/${request.data}&page=$page&perPage=30"
        }

        val response = runCatching {
            app.get(url, headers = defaultHeaders)
                .parsedSafe<ApiResponse<ListData>>()
        }.getOrNull()

        val data = response?.data
            ?: return newHomePageResponse(
                request.name,
                emptyList()
            )

        val subjects = data.subjectList ?: data.items ?: emptyList()

        val items = subjects.mapNotNull {
            it.toSearchResponse()
        }.distinctBy { it.url }

        val hasNext = data.pager?.hasMore
            ?: (items.size >= 20)

        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    // ---------------- SEARCH ----------------

    override suspend fun search(
        query: String
    ): List<SearchResponse> {

        val encoded = URLEncoder.encode(query, "UTF-8")

        val url = "$mainUrl/api/search?keyword=$encoded&page=1&perPage=40"

        val response = runCatching {
            app.get(url, headers = defaultHeaders)
                .parsedSafe<ApiResponse<ListData>>()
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
                "$mainUrl/api/detail?id=$encoded",
                headers = defaultHeaders
            ).parsedSafe<ApiResponse<DetailData>>()
        }.getOrNull() ?: return null

        val detail = response.data ?: return null
        val subject = detail.subject ?: return null

        val title = subject.title ?: return null
        val poster = subject.cover?.url
        val year = subject.releaseDate?.take(4)?.toIntOrNull()
        val plot = subject.description

        val tags = subject.genre
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()

        // NEW SCORE API
        val score = Score.from10(subject.imdbRatingValue)

        val actors = detail.stars
            ?.mapNotNull { star ->

                val actorName = star.name
                    ?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null

                ActorData(
                    Actor(
                        actorName,
                        star.avatarUrl
                    ),
                    roleString = star.character
                )
            }
            ?.distinctBy { it.actor.name }

        // ---------------- RECOMMENDATIONS ----------------

        val recommendations = subject.subjectId?.let { sid ->

            val encodedSid = URLEncoder.encode(sid, "UTF-8")

            runCatching {
                app.get(
                    "$mainUrl/api/detail-rec?subjectId=$encodedSid",
                    headers = defaultHeaders
                ).parsedSafe<ApiResponse<ListData>>()
                    ?.data
                    ?.let {
                        (it.items ?: it.subjectList ?: emptyList())
                            .mapNotNull { item ->
                                item.toSearchResponse()
                            }
                            .distinctBy { it.url }
                    }
            }.getOrNull()
        }

        // ---------------- SEASONS ----------------

        val seasons = detail.resource?.seasons
            ?: emptyList()

        val isMovie = seasons.isEmpty() ||
            (
                seasons.size == 1 &&
                seasons[0].se == 0
            )

        val subjectId = subject.subjectId ?: ""
        val finalDetailPath = subject.detailPath ?: detailPath

        if (isMovie) {

            val playData = PlayLoadData(
                subjectId = subjectId,
                detailPath = finalDetailPath,
                se = 0,
                ep = 0
            ).toJson()

            return newMovieLoadResponse(
                title,
                url,
                TvType.Movie,
                playData
            ) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = score
                this.actors = actors
                this.recommendations = recommendations
            }
        }

        // ---------------- EPISODES ----------------

        val episodes = mutableListOf<Episode>()
        val usedEpisodes = mutableSetOf<String>()

        for (season in seasons) {

            val seasonNumber = season.se ?: continue

            val episodeNumbers = if (!season.allEp.isNullOrBlank()) {

                season.allEp
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }

            } else {

                val maxEpisode = season.maxEp ?: 0

                if (maxEpisode <= 0) {
                    emptyList()
                } else {
                    (1..maxEpisode).toList()
                }
            }

            for (episodeNumber in episodeNumbers.distinct().sorted()) {

                if (episodeNumber <= 0) continue

                val episodeKey = "$seasonNumber-$episodeNumber"

                if (!usedEpisodes.add(episodeKey)) continue

                val playData = PlayLoadData(
                    subjectId = subjectId,
                    detailPath = finalDetailPath,
                    se = seasonNumber,
                    ep = episodeNumber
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

        return newTvSeriesLoadResponse(
            title,
            url,
            TvType.TvSeries,
            episodes
        ) {
            this.posterUrl = poster
            this.year = year
            this.plot = plot
            this.tags = tags
            this.score = score
            this.actors = actors
            this.recommendations = recommendations
        }
    }

    // ---------------- AD TOKEN ----------------

    private suspend fun fetchAdToken(
        forceRefresh: Boolean = false
    ): String? {

        if (!forceRefresh && !cachedAdToken.isNullOrBlank()) {
            return cachedAdToken
        }

        // Existing token

        val existing = runCatching {
            app.get(
                "$mainUrl/api/ad-token",
                headers = defaultHeaders
            ).parsedSafe<AdTokenResponse>()
        }.getOrNull()

        if (
            existing?.code == 0 &&
            !existing.token.isNullOrBlank()
        ) {
            cachedAdToken = existing.token
            return cachedAdToken
        }

        // Challenge

        val challenge = runCatching {
            app.get(
                "$mainUrl/api/ad-challenge",
                headers = defaultHeaders
            ).parsedSafe<AdChallengeResponse>()
        }.getOrNull()

        val nonceQuery = challenge?.nonce
            ?.takeIf { it.isNotBlank() }
            ?.let {
                "?nonce=${URLEncoder.encode(it, "UTF-8")}"
            } ?: ""

        // Unlock POST

        val postResponse = runCatching {
            app.post(
                "$mainUrl/api/ad-unlock$nonceQuery",
                headers = defaultHeaders
            ).parsedSafe<AdTokenResponse>()
        }.getOrNull()

        var token = postResponse?.token
            ?.takeIf { it.isNotBlank() }

        // GET fallback

        if (token.isNullOrBlank()) {

            token = runCatching {
                app.get(
                    "$mainUrl/api/ad-unlock$nonceQuery",
                    headers = defaultHeaders
                ).parsedSafe<AdTokenResponse>()
                    ?.token
            }.getOrNull()
        }

        if (!token.isNullOrBlank()) {
            cachedAdToken = token
        }

        return cachedAdToken
    }

    // ---------------- LOAD LINKS ----------------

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
        if (playReq.detailPath.isBlank()) return false

        val encodedSid = URLEncoder.encode(
            playReq.subjectId,
            "UTF-8"
        )

        val encodedDp = URLEncoder.encode(
            playReq.detailPath,
            "UTF-8"
        )

        // ---------------- PLAY REQUEST ----------------

        suspend fun requestPlay(
            token: String?
        ): ApiResponse<PlayData>? {

            val tokenPart = token
                ?.takeIf { it.isNotBlank() }
                ?.let {
                    "&$tokenParamName=${URLEncoder.encode(it, "UTF-8")}"
                } ?: ""

            val playUrl =
                "$mainUrl/api/play" +
                "?subjectId=$encodedSid" +
                "&se=${playReq.se}" +
                "&ep=${playReq.ep}" +
                "&detailPath=$encodedDp" +
                tokenPart

            return runCatching {
                app.get(
                    playUrl,
                    headers = defaultHeaders
                ).parsedSafe<ApiResponse<PlayData>>()
            }.getOrNull()
        }

        // First request

        var token = fetchAdToken()
        var response = requestPlay(token)

        // Refresh on authorization error

        if (
            response == null ||
            response.code == 4030 ||
            response.code == 4031
        ) {

            cachedAdToken = null

            token = fetchAdToken(
                forceRefresh = true
            )

            response = requestPlay(token)
        }

        val playData = response?.data ?: return false

        // ---------------- STREAMS ----------------

        val streams = (
            (playData.streams ?: emptyList()) +
            (playData.hls ?: emptyList())
        )
            .filter {
                it.vipLocked != true &&
                !it.url.isNullOrBlank()
            }
            .distinctBy { it.url }

        if (streams.isEmpty()) return false

        val tokenPart = token
            ?.takeIf { it.isNotBlank() }
            ?.let {
                "&$tokenParamName=${URLEncoder.encode(it, "UTF-8")}"
            } ?: ""

        // ---------------- SUBTITLES ----------------

        val usedSubtitles = mutableSetOf<String>()

        for (stream in streams) {

            val streamId = stream.id
                ?.takeIf { it.isNotBlank() }
                ?: continue

            val captionUrl =
                "$mainUrl/api/caption" +
                "?id=${URLEncoder.encode(streamId, "UTF-8")}" +
                "&subjectId=$encodedSid" +
                "&detailPath=$encodedDp" +
                tokenPart

            val captionResponse = runCatching {
                app.get(
                    captionUrl,
                    headers = defaultHeaders
                ).parsedSafe<ApiResponse<CaptionData>>()
            }.getOrNull()

            captionResponse?.data?.captions
                ?.forEach { caption ->

                    val subtitleUrl = caption.url
                        ?.takeIf { it.isNotBlank() }
                        ?: return@forEach

                    if (!usedSubtitles.add(subtitleUrl)) {
                        return@forEach
                    }

                    subtitleCallback.invoke(
                        SubtitleFile(
                            lang = caption.lanName
                                ?: caption.lan
                                ?: "Subtitle",
                            url = subtitleUrl
                        )
                    )
                }
        }

        // ---------------- VIDEO LINKS ----------------

        var emitted = 0

        for (stream in streams) {

            val streamUrl = stream.url
                ?.takeIf { it.isNotBlank() }
                ?: continue

            val isM3u8 =
                stream.format.equals("HLS", ignoreCase = true) ||
                streamUrl.contains(".m3u8", ignoreCase = true)

            val quality = getQualityFromName(
                stream.resolutions
            )

            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name ${
                        stream.resolutions
                            ?.let { "${it}p" } ?: ""
                    }".trim(),
                    url = streamUrl,
                    type = if (isM3u8) {
                        ExtractorLinkType.M3U8
                    } else {
                        ExtractorLinkType.VIDEO
                    }
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = quality
                }
            )

            emitted++
        }

        return emitted > 0
    }

    // ---------------- SEARCH RESPONSE ----------------

    private fun Subject.toSearchResponse(): SearchResponse? {

        val dp = detailPath
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val title = title
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val href = "$mainUrl/movieDetail/$dp"

        val type = when (subjectType) {
            2 -> TvType.TvSeries
            1006 -> TvType.Anime
            else -> TvType.Movie
        }

        return newMovieSearchResponse(
            title,
            href,
            type
        ) {
            this.posterUrl = cover?.url
            this.year = releaseDate
                ?.take(4)
                ?.toIntOrNull()
        }
    }

    // ---------------- DATA CLASSES ----------------

    data class PlayLoadData(
        val subjectId: String,
        val detailPath: String,
        val se: Int,
        val ep: Int
    )

    data class AdChallengeResponse(
        @JsonProperty("nonce")
        val nonce: String? = null
    )

    data class AdTokenResponse(
        @JsonProperty("code")
        val code: Int? = null,

        @JsonProperty("token")
        val token: String? = null
    )

    data class ApiResponse<T>(
        @JsonProperty("code")
        val code: Int? = null,

        @JsonProperty("message")
        val message: String? = null,

        @JsonProperty("data")
        val data: T? = null
    )

    data class ListData(
        @JsonProperty("subjectList")
        val subjectList: List<Subject>? = null,

        @JsonProperty("items")
        val items: List<Subject>? = null,

        @JsonProperty("pager")
        val pager: Pager? = null
    )

    data class Pager(
        @JsonProperty("hasMore")
        val hasMore: Boolean? = null
    )

    data class Subject(
        @JsonProperty("subjectId")
        val subjectId: String? = null,

        @JsonProperty("detailPath")
        val detailPath: String? = null,

        @JsonProperty("title")
        val title: String? = null,

        @JsonProperty("cover")
        val cover: Cover? = null,

        @JsonProperty("releaseDate")
        val releaseDate: String? = null,

        @JsonProperty("countryName")
        val countryName: String? = null,

        @JsonProperty("genre")
        val genre: String? = null,

        @JsonProperty("imdbRatingValue")
        val imdbRatingValue: String? = null,

        @JsonProperty("description")
        val description: String? = null,

        @JsonProperty("subjectType")
        val subjectType: Int? = null
    )

    data class Cover(
        @JsonProperty("url")
        val url: String? = null
    )

    data class DetailData(
        @JsonProperty("subject")
        val subject: Subject? = null,

        @JsonProperty("stars")
        val stars: List<Star>? = null,

        @JsonProperty("resource")
        val resource: Resource? = null
    )

    data class Star(
        @JsonProperty("name")
        val name: String? = null,

        @JsonProperty("character")
        val character: String? = null,

        @JsonProperty("avatarUrl")
        val avatarUrl: String? = null
    )

    data class Resource(
        @JsonProperty("seasons")
        val seasons: List<Season>? = null
    )

    data class Season(
        @JsonProperty("se")
        val se: Int? = null,

        @JsonProperty("maxEp")
        val maxEp: Int? = null,

        @JsonProperty("allEp")
        val allEp: String? = null
    )

    data class PlayData(
        @JsonProperty("streams")
        val streams: List<StreamItem>? = null,

        @JsonProperty("hls")
        val hls: List<StreamItem>? = null
    )

    data class StreamItem(
        @JsonProperty("id")
        val id: String? = null,

        @JsonProperty("url")
        val url: String? = null,

        @JsonProperty("resolutions")
        val resolutions: String? = null,

        @JsonProperty("format")
        val format: String? = null,

        @JsonProperty("vipLocked")
        val vipLocked: Boolean? = null
    )

    data class CaptionData(
        @JsonProperty("captions")
        val captions: List<CaptionItem>? = null
    )

    data class CaptionItem(
        @JsonProperty("url")
        val url: String? = null,

        @JsonProperty("lanName")
        val lanName: String? = null,

        @JsonProperty("lan")
        val lan: String? = null
    )
}

