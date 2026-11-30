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
    // Agar /api/play par "token" kaam na kare toh Network tab se exact param name (e.g. "adToken") yahan update karna
    private val tokenParamName = "token"

    private val defaultHeaders = mapOf(
        "Referer" to "$mainUrl/",
        "Origin" to mainUrl,
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    )

    override val mainPage = mainPageOf(
        "trending" to "Trending Now",
        "filter?channelId=1&sort=Latest" to "Latest Movies",
        "filter?channelId=1&sort=Hottest" to "Popular Movies",
        "filter?channelId=1&classify=Hindi+dub&country=India&sort=Hottest" to "Bollywood",
        "filter?channelId=1&classify=Tamil+dub,Telugu+dub,Malayalam+dub,Kannada+dub&sort=Hottest" to "South Indian",
        "filter?channelId=2&sort=Latest" to "Latest TV Shows",
        "filter?channelId=2&country=Korea&sort=Hottest" to "K-Drama",
        "filter?channelId=1006&genre=Anime&sort=Hottest" to "Anime"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (request.data == "trending") {
            "$mainUrl/api/trending?page=$page&perPage=30"
        } else {
            "$mainUrl/api/${request.data}&page=$page&perPage=30"
        }

        val res = app.get(url, headers = defaultHeaders).parsedSafe<ApiResponse<ListData>>()
            ?: return newHomePageResponse(request.name, emptyList())

        val subjects = res.data?.subjectList ?: res.data?.items ?: emptyList()
        val items = subjects.mapNotNull { it.toSearchResponse() }
        val hasNext = res.data?.pager?.hasMore ?: (items.size >= 20)

        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$mainUrl/api/search?keyword=$encoded&page=1&perPage=40"
        val res = app.get(url, headers = defaultHeaders).parsedSafe<ApiResponse<ListData>>()
            ?: return emptyList()

        return res.data?.items?.mapNotNull { it.toSearchResponse() } ?: emptyList()
    }

    override suspend fun load(url: String): LoadResponse? {
        val detailPath = url.substringAfter("/movieDetail/").trim('/')
        val encoded = URLEncoder.encode(detailPath, "UTF-8")
        val res = app.get("$mainUrl/api/detail?id=$encoded", headers = defaultHeaders)
            .parsedSafe<ApiResponse<DetailData>>() ?: return null

        val subject = res.data?.subject ?: return null
        val title = subject.title ?: return null
        val poster = subject.cover?.url
        val year = subject.releaseDate?.take(4)?.toIntOrNull()
        val plot = subject.description
        val tags = subject.genre?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
        val rating = subject.imdbRatingValue?.toRatingInt()

        val actors = res.data.stars?.mapNotNull { star ->
            val actorName = star.name ?: return@mapNotNull null
            ActorData(
                Actor(actorName, star.avatarUrl),
                roleString = star.character
            )
        }?.distinctBy { it.actor.name }

        val recommendations = subject.subjectId?.let { sid ->
            app.get(
                "$mainUrl/api/detail-rec?subjectId=${URLEncoder.encode(sid, "UTF-8")}",
                headers = defaultHeaders
            ).parsedSafe<ApiResponse<ListData>>()?.data?.items?.mapNotNull { it.toSearchResponse() }
        }

        val seasons = res.data.resource?.seasons ?: emptyList()
        val isMovie = seasons.isEmpty() || (seasons.size == 1 && (seasons[0].se ?: 0) == 0)

        return if (isMovie) {
            val playData = PlayLoadData(
                subjectId = subject.subjectId ?: "",
                detailPath = subject.detailPath ?: detailPath,
                se = 0,
                ep = 0
            ).toJson()

            newMovieLoadResponse(title, url, TvType.Movie, playData) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.rating = rating
                this.actors = actors
                this.recommendations = recommendations
            }
        } else {
            val episodes = mutableListOf<Episode>()
            for (season in seasons) {
                val seNum = season.se ?: continue
                val epNumbers = if (!season.allEp.isNullOrBlank()) {
                    season.allEp.split(",").mapNotNull { it.trim().toIntOrNull() }
                } else {
                    (1..(season.maxEp ?: 0)).toList()
                }

                for (epNum in epNumbers) {
                    val playData = PlayLoadData(
                        subjectId = subject.subjectId ?: "",
                        detailPath = subject.detailPath ?: detailPath,
                        se = seNum,
                        ep = epNum
                    ).toJson()

                    episodes.add(
                        newEpisode(playData) {
                            this.name = "Episode $epNum"
                            this.season = seNum
                            this.episode = epNum
                        }
                    )
                }
            }

            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.rating = rating
                this.actors = actors
                this.recommendations = recommendations
            }
        }
    }

    private suspend fun fetchAdToken(forceRefresh: Boolean = false): String? {
        if (!forceRefresh && !cachedAdToken.isNullOrBlank()) return cachedAdToken

        // 1. Existing session token check
        val existing = runCatching {
            app.get("$mainUrl/api/ad-token", headers = defaultHeaders)
                .parsedSafe<AdTokenResponse>()
        }.getOrNull()

        if (existing?.code == 0 && !existing.token.isNullOrBlank()) {
            cachedAdToken = existing.token
            return cachedAdToken
        }

        // 2. Naya challenge nonce fetch
        val challenge = runCatching {
            app.get("$mainUrl/api/ad-challenge", headers = defaultHeaders)
                .parsedSafe<AdChallengeResponse>()
        }.getOrNull()

        val nonceQuery = challenge?.nonce?.takeIf { it.isNotBlank() }?.let {
            "?nonce=${URLEncoder.encode(it, "UTF-8")}"
        } ?: ""

        // 3. POST /api/ad-unlock (fail hone par GET fallback)
        val unlockPost = runCatching {
            app.post("$mainUrl/api/ad-unlock$nonceQuery", headers = defaultHeaders)
                .parsedSafe<AdTokenResponse>()
        }.getOrNull()

        val token = unlockPost?.token?.takeIf { it.isNotBlank() } ?: runCatching {
            app.get("$mainUrl/api/ad-unlock$nonceQuery", headers = defaultHeaders)
                .parsedSafe<AdTokenResponse>()?.token
        }.getOrNull()

        if (!token.isNullOrBlank()) {
            cachedAdToken = token
        }
        return cachedAdToken
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val playReq = parseJson<PlayLoadData>(data)
        val encodedSid = URLEncoder.encode(playReq.subjectId, "UTF-8")
        val encodedDp = URLEncoder.encode(playReq.detailPath, "UTF-8")

        suspend fun requestPlay(token: String?): ApiResponse<PlayData>? {
            val tokenPart = token?.takeIf { it.isNotBlank() }
                ?.let { "&$tokenParamName=${URLEncoder.encode(it, "UTF-8")}" } ?: ""
            val playUrl = "$mainUrl/api/play?subjectId=$encodedSid&se=${playReq.se}&ep=${playReq.ep}&detailPath=$encodedDp$tokenPart"
            return app.get(playUrl, headers = defaultHeaders).parsedSafe<ApiResponse<PlayData>>()
        }

        var token = fetchAdToken(forceRefresh = false)
        var res = requestPlay(token)

        // 4030 ya 4031 aaye toh token refresh karke retry karo
        if (res == null || res.code == 4030 || res.code == 4031) {
            cachedAdToken = null
            token = fetchAdToken(forceRefresh = true)
            res = requestPlay(token)
        }

        val streams = (res?.data?.streams?.takeIf { it.isNotEmpty() } ?: res?.data?.hls ?: emptyList())
            .filter { it.vipLocked != true && !it.url.isNullOrBlank() }

        if (streams.isEmpty()) return false

        val tokenPart = token?.takeIf { it.isNotBlank() }
            ?.let { "&$tokenParamName=${URLEncoder.encode(it, "UTF-8")}" } ?: ""

        // Subtitles fetch
        streams.firstOrNull()?.id?.let { streamId ->
            val capUrl = "$mainUrl/api/caption?id=${URLEncoder.encode(streamId, "UTF-8")}&subjectId=$encodedSid&detailPath=$encodedDp$tokenPart"
            val capRes = runCatching {
                app.get(capUrl, headers = defaultHeaders).parsedSafe<ApiResponse<CaptionData>>()
            }.getOrNull()

            capRes?.data?.captions?.forEach { cap ->
                if (!cap.url.isNullOrBlank()) {
                    subtitleCallback.invoke(
                        SubtitleFile(
                            lang = cap.lanName ?: cap.lan ?: "Subtitle",
                            url = cap.url
                        )
                    )
                }
            }
        }

        // Video streams emit
        streams.forEach { stream ->
            val streamUrl = stream.url ?: return@forEach
            val isM3u8 = stream.format.equals("HLS", ignoreCase = true) || streamUrl.contains(".m3u8")
            val quality = getQualityFromName(stream.resolutions)

            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name ${stream.resolutions?.let { "${it}p" } ?: ""}".trim(),
                    url = streamUrl,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = quality
                }
            )
        }

        return true
    }

    private fun Subject.toSearchResponse(): SearchResponse? {
        val dp = detailPath ?: return null
        val t = title ?: return null
        val href = "$mainUrl/movieDetail/$dp"
        val type = if (subjectType == 2) TvType.TvSeries else TvType.Movie

        return newMovieSearchResponse(t, href, type) {
            this.posterUrl = cover?.url
            this.year = releaseDate?.take(4)?.toIntOrNull()
        }
    }

    // ---------------- Data Classes ----------------

    data class PlayLoadData(
        val subjectId: String,
        val detailPath: String,
        val se: Int,
        val ep: Int
    )

    data class AdChallengeResponse(
        @JsonProperty("nonce") val nonce: String? = null
    )

    data class AdTokenResponse(
        @JsonProperty("code") val code: Int? = null,
        @JsonProperty("token") val token: String? = null
    )

    data class ApiResponse<T>(
        @JsonProperty("code") val code: Int? = null,
        @JsonProperty("message") val message: String? = null,
        @JsonProperty("data") val data: T? = null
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
        @JsonProperty("subjectType") val subjectType: Int? = null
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
