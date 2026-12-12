package com.hungrysturdy

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import java.net.URLEncoder

class ArrowTvProvider : MainAPI() {

    override var mainUrl = "https://netmirror.show"
    override var name = "ArrowTV"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true

    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime
    )

    private val apiUrl = "https://api2.imdb3.shop/api"
    private val relatedApiUrl = "https://api2.imdb4.shop/api"

    private val apiHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Referer" to "$mainUrl/",
        "Origin" to mainUrl,
        "Accept" to "application/json, text/plain, */*"
    )

    override val mainPage = mainPageOf(
        "sort_by=created" to "Newly Added",
        "sort_by=date&dubbing=Hindi" to "Latest Hindi",
        "sort_by=rating&dubbing=Hindi" to "Top Rated Hindi",
        "sort_by=date&type=tv&dubbing=Hindi" to "Latest Hindi TV Shows",
        "sort_by=date&dubbing=Telugu" to "Latest Telugu",
        "sort_by=date&dubbing=Tamil" to "Latest Tamil",
        "sort_by=date&dubbing=Malayalam" to "Latest Malayalam",
        "sort_by=date&dubbing=Kannada" to "Latest Kannada",
        "sort_by=date&dubbing=English" to "Latest English",
        "sort_by=date&country=India" to "Indian Movies & Shows",
        "sort_by=date&country=Korea" to "Korean / K-Drama"
    )

    // =========================
    // MAIN PAGE
    // =========================

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {

        val apiPage = (page - 1).coerceAtLeast(0)

        val url = "$apiUrl/movies/filter?page=$apiPage&${request.data}&items_per_page=30"

        val response = app.get(
            url,
            headers = apiHeaders
        ).text

        val parsed = parseJson<FilterResponse>(response)

        val items = parsed.results.orEmpty().mapNotNull {
            it.toSearchResponse()
        }

        val currentPage = parsed.pager?.currentPage ?: apiPage
        val totalPages = parsed.pager?.totalPages ?: 1

        return newHomePageResponse(
            list = HomePageList(
                request.name,
                items
            ),
            hasNext = currentPage < totalPages - 1
        )
    }

    // =========================
    // SEARCH
    // =========================

    override suspend fun search(
        query: String
    ): List<SearchResponse> {

        val encoded = URLEncoder.encode(
            query.trim(),
            "UTF-8"
        )

        val url = "$relatedApiUrl/related/$encoded?page=0"

        val response = app.get(
            url,
            headers = apiHeaders
        ).text

        val parsed = parseJson<FilterResponse>(response)

        return parsed.results.orEmpty().mapNotNull {
            it.toSearchResponse()
        }
    }

    // =========================
    // LOAD DETAILS
    // =========================

    override suspend fun load(url: String): LoadResponse {

        val id = url.substringAfterLast("/")

        val isTv = "/tv/" in url

        val detailUrl = if (isTv) {
            "$apiUrl/tv/$id"
        } else {
            "$apiUrl/movie/$id"
        }

        val response = app.get(
            detailUrl,
            headers = apiHeaders
        ).text

        val detail = parseJson<MovieDetailResponse>(
            response
        ).results?.firstOrNull()
            ?: throw ErrorLoadingException(
                "Details not found: $id"
            )

        val title = detail.title?.trim() ?: "Unknown"
        val poster = detail.backdropPath
        val year = extractYear(detail.releaseDate)

        val actors = detail.staffList.orEmpty().mapNotNull { staff ->

            val actorName = staff.name
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null

            ActorData(
                actor = Actor(
                    name = actorName,
                    image = staff.avatarUrl
                ),
                roleString = staff.character
                    ?.takeIf { it.isNotBlank() }
            )
        }

        // =========================
        // TV SERIES
        // =========================

        if (isTv || detail.mediaType.equals("tv", true)) {

            val episodes = detail.season.orEmpty().flatMap { seasonInfo ->

                val seasonNumber = seasonInfo.season
                    ?: return@flatMap emptyList()

                val episodeCount = seasonInfo.episodes
                    ?: 0

                if (episodeCount <= 0) {
                    return@flatMap emptyList()
                }

                (1..episodeCount).map { episodeNumber ->

                    val payload = PlayPayload(
                        id = detail.id ?: id,
                        mediaType = "tv",
                        subjectId = detail.subjectId,
                        dp = detail.dp,
                        tmId = detail.tmId,
                        season = seasonNumber,
                        episode = episodeNumber
                    )

                    Episode(
                        data = payload.toJson(),
                        name = "Episode $episodeNumber",
                        season = seasonNumber,
                        episode = episodeNumber
                    )
                }
            }

            return newTvSeriesLoadResponse(
                title,
                url,
                TvType.TvSeries,
                episodes
            ) {
                this.posterUrl = poster
                this.year = year
                this.plot = detail.description
                this.score = Score.from10(detail.voteAverage)

                if (actors.isNotEmpty()) {
                    addActors(actors)
                }
            }
        }

        // =========================
        // MOVIE
        // =========================

        val payload = PlayPayload(
            id = detail.id ?: id,
            mediaType = "movie",
            subjectId = detail.subjectId,
            dp = detail.dp,
            tmId = detail.tmId,
            embed = detail.embed,
            embedJson = detail.embedJson
        )

        return newMovieLoadResponse(
            title,
            url,
            TvType.Movie,
            payload.toJson()
        ) {
            this.posterUrl = poster
            this.year = year
            this.plot = detail.description
            this.score = Score.from10(detail.voteAverage)

            if (actors.isNotEmpty()) {
                addActors(actors)
            }
        }
    }

    // =========================
    // LOAD LINKS
    // =========================

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {

        val payload = parseJson<PlayPayload>(data)

        // Playback API has not yet been confirmed.
        // Actual episode/movie playback needs its network response.

        return false
    }

    // =========================
    // SEARCH RESPONSE
    // =========================

    private fun MovieItem.toSearchResponse(): SearchResponse? {

        val itemId = id ?: return null

        val itemTitle = title
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        val isTv = mediaType.equals(
            "tv",
            ignoreCase = true
        )

        val itemUrl = if (isTv) {
            "$mainUrl/tv/$itemId"
        } else {
            "$mainUrl/movie/$itemId"
        }

        return if (isTv) {

            newTvSeriesSearchResponse(
                itemTitle,
                itemUrl,
                TvType.TvSeries
            ) {
                posterUrl = backdropPath
            }

        } else {

            newMovieSearchResponse(
                itemTitle,
                itemUrl,
                TvType.Movie
            ) {
                posterUrl = backdropPath
            }
        }
    }

    // =========================
    // YEAR
    // =========================

    private fun extractYear(
        dateStr: String?
    ): Int? {

        if (dateStr.isNullOrBlank()) return null

        return Regex("""\b(19|20)\d{2}\b""")
            .find(dateStr)
            ?.value
            ?.toIntOrNull()
    }

    // =========================
    // API MODELS
    // =========================

    data class FilterResponse(
        @JsonProperty("pager")
        val pager: Pager? = null,

        @JsonProperty("results")
        val results: List<MovieItem>? = null
    )

    data class Pager(
        @JsonProperty("current_page")
        val currentPage: Int? = null,

        @JsonProperty("items_per_page")
        val itemsPerPage: Int? = null,

        @JsonProperty("total_pages")
        val totalPages: Int? = null,

        @JsonProperty("total_results")
        val totalResults: Int? = null
    )

    data class MovieItem(
        @JsonProperty("id")
        val id: String? = null,

        @JsonProperty("title")
        val title: String? = null,

        @JsonProperty("backdrop_path")
        val backdropPath: String? = null,

        @JsonProperty("release_date")
        val releaseDate: String? = null,

        @JsonProperty("media_type")
        val mediaType: String? = null,

        @JsonProperty("vote_average")
        val voteAverage: String? = null,

        @JsonProperty("cn")
        val country: String? = null,

        @JsonProperty("field_genre_term")
        val genreTerm: String? = null
    )

    data class MovieDetailResponse(
        @JsonProperty("results")
        val results: List<MovieDetail>? = null
    )

    // =========================
    // SEASON MODEL
    // =========================

    data class SeasonInfo(

        @JsonProperty("se")
        val season: Int? = null,

        @JsonProperty("ep")
        val episodes: Int? = null,

        @JsonProperty("allEp")
        val allEpisodes: String? = null
    )

    // =========================
    // DETAIL MODEL
    // =========================

    data class MovieDetail(

        @JsonProperty("id")
        val id: String? = null,

        @JsonProperty("title")
        val title: String? = null,

        @JsonProperty("backdrop_path")
        val backdropPath: String? = null,

        @JsonProperty("release_date")
        val releaseDate: String? = null,

        @JsonProperty("media_type")
        val mediaType: String? = null,

        @JsonProperty("vote_average")
        val voteAverage: String? = null,

        @JsonProperty("season")
        val season: List<SeasonInfo>? = null,

        @JsonProperty("genre")
        val genre: List<String>? = null,

        @JsonProperty("subjectid")
        val subjectId: String? = null,

        @JsonProperty("stafflist")
        val staffList: List<StaffMember>? = null,

        @JsonProperty("duration")
        val duration: String? = null,

        @JsonProperty("country")
        val country: String? = null,

        @JsonProperty("embed")
        val embed: String? = null,

        @JsonProperty("dp")
        val dp: String? = null,

        @JsonProperty("field_embed_en")
        val embedEn: String? = null,

        @JsonProperty("dis")
        val description: String? = null,

        @JsonProperty("trailer")
        val trailer: String? = null,

        @JsonProperty("embed_json")
        val embedJson: String? = null,

        @JsonProperty("tm_id")
        val tmId: String? = null
    )

    // =========================
    // ACTOR MODEL
    // =========================

    data class StaffMember(

        @JsonProperty("staffId")
        val staffId: String? = null,

        @JsonProperty("staffType")
        val staffType: Int? = null,

        @JsonProperty("name")
        val name: String? = null,

        @JsonProperty("character")
        val character: String? = null,

        @JsonProperty("avatarUrl")
        val avatarUrl: String? = null
    )

    // =========================
    // PLAY PAYLOAD
    // =========================

    data class PlayPayload(

        @JsonProperty("id")
        val id: String,

        @JsonProperty("mediaType")
        val mediaType: String,

        @JsonProperty("subjectId")
        val subjectId: String? = null,

        @JsonProperty("dp")
        val dp: String? = null,

        @JsonProperty("tmId")
        val tmId: String? = null,

        @JsonProperty("embed")
        val embed: String? = null,

        @JsonProperty("embedJson")
        val embedJson: String? = null,

        @JsonProperty("season")
        val season: Int? = null,

        @JsonProperty("episode")
        val episode: Int? = null
    )
}

