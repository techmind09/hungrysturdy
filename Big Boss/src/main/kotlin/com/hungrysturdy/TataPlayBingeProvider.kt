package com.hungrysturdy

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.nodes.Element
import java.net.URLEncoder

class TataPlayBingeProvider : MainAPI() {
    override var mainUrl = "https://www.tataplaybinge.com"
    override var name = "Tata Play Binge"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Live,
        TvType.Anime,
        TvType.AsianDrama
    )

    private val rkServer = RKMoviesFallbackClient()

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

    override val mainPage = mainPageOf(
        // Bigg Boss multi-language categories
        "rk:search:0:Bigg Boss" to "Bigg Boss (All)",
        "rk:search:0:Bigg Boss Hindi" to "Bigg Boss - Hindi",
        "rk:search:0:Bigg Boss Kannada" to "Bigg Boss - Kannada",
        "rk:search:0:Bigg Boss Tamil" to "Bigg Boss - Tamil",
        "rk:search:0:Bigg Boss Telugu" to "Bigg Boss - Telugu",
        "rk:search:0:Bigg Boss Malayalam" to "Bigg Boss - Malayalam",

        // Home & Trending rails
        "rk:trending" to "Trending On Binge",
        """rk:filter:{"channelId":1,"sort":"Latest"}""" to "New On Binge - Movies",
        """rk:filter:{"channelId":2,"sort":"Latest"}""" to "New On Binge - Shows",
        """rk:filter:{"channelId":1,"country":"India","sort":"Hottest"}""" to "Popular Indian Movies",
        """rk:filter:{"channelId":2,"country":"India","sort":"Hottest"}""" to "Popular Indian Shows",

        // Top nav & categories overlay
        """rk:filter:{"channelId":1,"sort":"Hottest"}""" to "Movies",
        """rk:filter:{"channelId":2,"sort":"Hottest"}""" to "TV Shows",
        "rk:search:0:Sports" to "Sports",
        """rk:filter:{"channelId":1,"genre":"Family","sort":"Hottest"}""" to "Kids",
        "rk:search:0:News" to "News",
        "rk:search:2:Reality" to "Reality TV",
        "rk:search:0:Football" to "Football",
        "rk:search:0:Cricket" to "Cricket",
        """rk:filter:{"channelId":1,"genre":"Drama","sort":"Hottest"}""" to "Drama",
        """rk:filter:{"channelId":1006,"genre":"Anime","sort":"Hottest"}""" to "Anime",
        """rk:filter:{"channelId":1,"genre":"Action","sort":"Hottest"}""" to "Action",
        "rk:search:0:Formula 1" to "F1",
        """rk:filter:{"channelId":1,"genre":"Comedy","sort":"Hottest"}""" to "Comedy",
        """rk:filter:{"channelId":2,"country":"Korea","sort":"Hottest"}""" to "K-Dramas & More",
        "rk:search:1:Classic" to "Retro",
        "rk:search:0:Devotional" to "Devotional",

        // Movie genres
        """rk:filter:{"channelId":1,"genre":"Action","sort":"Latest"}""" to "Action Movies",
        """rk:filter:{"channelId":1,"genre":"Horror","sort":"Hottest"}""" to "Horror Movies",
        """rk:filter:{"channelId":1,"genre":"Comedy","sort":"Latest"}""" to "Comedy Movies",
        """rk:filter:{"channelId":1,"genre":"Romance","sort":"Hottest"}""" to "Romance Movies",
        """rk:filter:{"channelId":1,"genre":"Drama","sort":"Latest"}""" to "Drama Movies",
        """rk:filter:{"channelId":1,"genre":"Crime","sort":"Hottest"}""" to "Crime Movies",
        """rk:filter:{"channelId":1,"genre":"Thriller","sort":"Hottest"}""" to "Thriller",

        // Movie languages
        "rk:search:1:Telugu" to "Telugu Movies",
        "rk:search:1:Tamil" to "Tamil Movies",
        "rk:search:1:Hindi" to "Hindi Movies",
        """rk:filter:{"channelId":1,"country":"United States","sort":"Hottest"}""" to "English Movies",
        "rk:search:1:Punjabi" to "Punjabi Movies",
        "rk:search:1:Malayalam" to "Malayalam Movies",
        "rk:search:1:Kannada" to "Kannada Movies"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        if (request.data.startsWith("rk:")) {
            return rkServer.getCategoryPage(page, request)
        }

        val doc = app.get(request.data).document
        val items = doc.select("a.listing-block[href*='/watch/'], a[href*='/watch/']")
            .mapNotNull { it.toSearchResponse() }
            .distinctBy { it.url }

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = items,
                isHorizontalImages = false
            ),
            hasNext = false
        )
    }

    private fun Element.toSearchResponse(): SearchResponse? {
        val href = fixUrlNull(this.attr("href"))
            ?.takeIf { it.contains("/watch/") } ?: return null

        val mainImg = this.select("li.listing-item img").firstOrNull { img ->
            val parentCls = img.parent()?.attr("class").orEmpty()
            !parentCls.contains("card-provider-logo") && !img.hasClass("top-ten-image")
        } ?: this.selectFirst("img.card-image")

        val posterUrl = fixUrlNull(
            mainImg?.attr("src")?.takeIf { it.isNotBlank() && !it.startsWith("data:") }
                ?: mainImg?.attr("data-src")
        )

        val providerName = this.selectFirst(".card-provider-logo img")?.attr("alt")?.trim()
            ?.takeIf { it.isNotEmpty() }

        val rawTitle = this.attr("title").trim()
            .ifEmpty { this.selectFirst(".title-outside__text")?.text()?.trim().orEmpty() }
            .ifEmpty { mainImg?.attr("alt")?.trim().orEmpty() }
            .ifEmpty { slugToTitle(href) }

        if (rawTitle.isEmpty()) return null
        val displayTitle = if (providerName != null) "$rawTitle [$providerName]" else rawTitle

        return when {
            href.contains("/watch/live/") -> newLiveSearchResponse(displayTitle, href, TvType.Live) {
                this.posterUrl = posterUrl
            }
            href.contains("/watch/shows/") ||
                href.contains("/watch/series/") ||
                href.contains("/watch/custom-brand-detail/") ->
                newTvSeriesSearchResponse(displayTitle, href, TvType.TvSeries) {
                    this.posterUrl = posterUrl
                }
            else -> newMovieSearchResponse(displayTitle, href, TvType.Movie) {
                this.posterUrl = posterUrl
            }
        }
    }

    private fun slugToTitle(url: String): String {
        val path = url.substringBefore("?").trimEnd('/')
        val segments = path.substringAfter("/watch/").split("/")
        val slug = segments.getOrNull(1) ?: return ""
        return slug.split("-").joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val rkItems = rkServer.searchItems(query)
        if (rkItems.isNotEmpty()) return rkItems

        val searchUrl = "$mainUrl/search?q=${urlEncode(query)}"
        val doc = app.get(searchUrl).document
        return doc.select("a[href*='/watch/']")
            .mapNotNull { it.toSearchResponse() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        if (url.startsWith(rkServer.rkUrl) || url.contains("/movieDetail/")) {
            return rkServer.loadDetail(url)
        }

        val fullUrl = fixUrl(url)
        val doc = app.get(fullUrl).document

        val title = doc.selectFirst("h1.heading-title, h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("meta[property='og:title']")?.attr("content")
                ?.removePrefix("Watch ")?.substringBefore(" Online")?.trim()
            ?: slugToTitle(fullUrl).ifEmpty { name }

        val cleanTitle = title.replace(Regex("""\s*\[[^\]]+]$"""), "").trim()

        val poster = fixUrlNull(
            doc.selectFirst("meta[property='og:image']")?.attr("content")
                ?: doc.selectFirst(".detail-background img")?.attr("src")
        )

        val plot = doc.selectFirst("meta[name='description']")?.attr("content")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("#description")?.text()?.removeSuffix("+More")?.trim()

        val year = doc.selectFirst(".detail-list .year")?.text()?.trim()?.toIntOrNull()
        val tags = buildList {
            doc.selectFirst(".detail-list .genre")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            doc.select(".language-section-container .language-text").map { it.text().trim() }
                .filter { it.isNotEmpty() }.forEach { add(it) }
        }

        val episodes = doc.select(".seasons-listing .listing-block").mapIndexedNotNull { idx, epEl ->
            val epText = epEl.selectFirst(".overBottomContentLeft p")?.text()?.trim().orEmpty()
            val epPoster = fixUrlNull(epEl.selectFirst("img.season-img")?.attr("src"))
            val duration = epEl.selectFirst(".cardTime")?.text()?.trim()

            if (epText.isEmpty() && epPoster == null) return@mapIndexedNotNull null

            val epNumMatch = Regex("""Ep\.?\s*(\d+)""", RegexOption.IGNORE_CASE).find(epText)
            val episodeNum = epNumMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: (idx + 1)
            val cleanName = epText.replace(Regex("""^Ep\.?\s*\d+\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifEmpty { "Episode $episodeNum" }
                .let { if (duration != null) "$it ($duration)" else it }

            val epPayload = PlaybackRequest(
                bingeUrl = fullUrl,
                title = cleanTitle,
                season = 1,
                episode = episodeNum
            ).toJson()

            newEpisode(epPayload) {
                this.name = cleanName
                this.season = 1
                this.episode = episodeNum
                this.posterUrl = epPoster
            }
        }

        val recommendations = doc.select("a.listing-block[href*='/watch/']")
            .mapNotNull { it.toSearchResponse() }
            .distinctBy { it.url }

        return if (episodes.isNotEmpty() || fullUrl.contains("/watch/shows/") || fullUrl.contains("/watch/series/")) {
            newTvSeriesLoadResponse(cleanTitle, fullUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        } else {
            val moviePayload = PlaybackRequest(
                bingeUrl = fullUrl,
                title = cleanTitle,
                season = 0,
                episode = 0
            ).toJson()

            newMovieLoadResponse(cleanTitle, fullUrl, TvType.Movie, moviePayload) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val rkDirect = runCatching { parseJson<PlayLoadData>(data) }.getOrNull()
        if (rkDirect != null && rkDirect.subjectId.isNotBlank()) {
            return rkServer.fetchLinksForPlayData(rkDirect, subtitleCallback, callback)
        }

        val req = runCatching { parseJson<PlaybackRequest>(data) }.getOrNull()
            ?: PlaybackRequest(
                bingeUrl = data,
                title = slugToTitle(data),
                season = 0,
                episode = 0
            )

        val queryTitle = req.title.ifBlank { slugToTitle(req.bingeUrl) }
        if (queryTitle.isBlank()) return false

        return rkServer.resolveByTitle(
            title = queryTitle,
            season = req.season,
            episode = req.episode,
            subtitleCallback = subtitleCallback,
            callback = callback
        )
    }

    data class PlaybackRequest(
        val bingeUrl: String = "",
        val title: String = "",
        val season: Int = 0,
        val episode: Int = 0
    )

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

    inner class RKMoviesFallbackClient {
        val rkUrl = "https://h5-api.aoneroom.com"
        private val serverLabel = "RKMovies"
        private val apiBase = "$rkUrl/wefeed-h5api-bff"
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

        suspend fun getCategoryPage(
            page: Int,
            request: MainPageRequest
        ): HomePageResponse {
            val payload = request.data.removePrefix("rk:")
            val response = runCatching {
                when {
                    payload == "trending" -> {
                        app.get(
                            "$apiBase/subject/trending?page=$page&perPage=30",
                            headers = defaultHeaders
                        ).parsedSafe<ListApiResponse>()
                    }

                    payload.startsWith("search:") -> {
                        val parts = payload.split(":", limit = 3)
                        val subjectType = parts.getOrNull(1)?.toIntOrNull() ?: 0
                        val keyword = parts.getOrNull(2).orEmpty()
                        executeSearch(keyword, page, 30, subjectType)
                    }

                    payload.startsWith("filter:") -> {
                        val jsonStr = payload.removePrefix("filter:")
                        val baseMap = parseJson<MutableMap<String, Any>>(jsonStr)
                        baseMap["page"] = page
                        baseMap["perPage"] = 30
                        val body = baseMap.toJson().toRequestBody(jsonMediaType)
                        app.post(
                            "$apiBase/subject/filter",
                            headers = defaultHeaders,
                            requestBody = body
                        ).parsedSafe<ListApiResponse>()
                    }

                    else -> null
                }
            }.getOrNull()

            val data = response?.data
                ?: return newHomePageResponse(request.name, emptyList())

            val subjects = data.subjectList ?: data.items ?: emptyList()
            val items = subjects.mapNotNull {
                it.toSearchResponse(requirePoster = false)
            }.distinctBy { it.url }

            val hasNext = data.pager?.hasMore ?: (items.size >= 20)

            return newHomePageResponse(
                list = HomePageList(request.name, items),
                hasNext = hasNext
            )
        }

        private suspend fun executeSearch(
            keyword: String,
            page: Int = 1,
            perPage: Int = 24,
            subjectType: Int = 0
        ): ListApiResponse? {
            val cleanKw = keyword.trim()
            if (cleanKw.isBlank()) return null

            val body1 = mapOf(
                "keyword" to cleanKw,
                "page" to page,
                "perPage" to perPage,
                "subjectType" to subjectType
            )
            var res = runCatching {
                app.post(
                    "$apiBase/subject/search",
                    headers = defaultHeaders,
                    json = body1
                ).parsedSafe<ListApiResponse>()
            }.getOrNull()

            if (!res?.data?.items.isNullOrEmpty() || !res?.data?.subjectList.isNullOrEmpty()) {
                return res
            }

            val body2 = mapOf(
                "keyword" to cleanKw,
                "page" to page,
                "perPage" to perPage
            )
            res = runCatching {
                app.post(
                    "$apiBase/subject/search",
                    headers = defaultHeaders,
                    json = body2
                ).parsedSafe<ListApiResponse>()
            }.getOrNull()

            if (!res?.data?.items.isNullOrEmpty() || !res?.data?.subjectList.isNullOrEmpty()) {
                return res
            }

            val encoded = URLEncoder.encode(cleanKw, "UTF-8")
            return runCatching {
                app.get(
                    "$apiBase/subject/search?keyword=$encoded&page=$page&perPage=$perPage&subjectType=$subjectType",
                    headers = defaultHeaders
                ).parsedSafe<ListApiResponse>()
            }.getOrNull()
        }

        suspend fun searchItems(query: String): List<SearchResponse> {
            val response = executeSearch(query, page = 1, perPage = 28, subjectType = 0)
            val data = response?.data ?: return emptyList()
            return (data.items ?: data.subjectList ?: emptyList())
                .mapNotNull { it.toSearchResponse(requirePoster = false) }
                .distinctBy { it.url }
        }

        suspend fun resolveByTitle(
            title: String,
            season: Int,
            episode: Int,
            subtitleCallback: (SubtitleFile) -> Unit,
            callback: (ExtractorLink) -> Unit
        ): Boolean {
            val searchRes = executeSearch(title, page = 1, perPage = 10, subjectType = 0) ?: return false
            val candidates = searchRes.data?.items ?: searchRes.data?.subjectList ?: emptyList()
            if (candidates.isEmpty()) return false

            val bestMatch = candidates.firstOrNull {
                it.title?.equals(title, ignoreCase = true) == true
            } ?: candidates.firstOrNull {
                it.title?.contains(title, ignoreCase = true) == true
            } ?: candidates.first()

            val dp = bestMatch.detailPath?.takeIf { it.isNotBlank() } ?: return false
            val encodedDp = URLEncoder.encode(dp, "UTF-8")

            val detail = runCatching {
                app.get("$apiBase/detail?detailPath=$encodedDp", headers = defaultHeaders)
                    .parsedSafe<DetailApiResponse>()?.data
            }.getOrNull()

            val sid = detail?.subject?.subjectId ?: bestMatch.subjectId ?: return false
            val dubTargets = detail?.subject?.dubs
                ?.mapNotNull { dub ->
                    val dubDp = dub.detailPath?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    DubTarget(
                        subjectId = dub.subjectId?.takeIf { it.isNotBlank() },
                        detailPath = dubDp,
                        lanName = dub.lanName?.trim()?.takeIf { it.isNotBlank() } ?: "Audio"
                    )
                }
                ?.distinctBy { it.detailPath }
                ?: emptyList()

            val playPayload = PlayLoadData(
                subjectId = sid,
                detailPath = detail?.subject?.detailPath ?: dp,
                se = season,
                ep = episode,
                dubs = dubTargets
            )

            return fetchLinksForPlayData(playPayload, subtitleCallback, callback)
        }

        suspend fun loadDetail(url: String): LoadResponse? {
            val detailPath = url.substringAfter("/movieDetail/")
                .substringBefore("?")
                .trim('/')
            if (detailPath.isBlank()) return null

            val encoded = URLEncoder.encode(detailPath, "UTF-8")
            val detail = runCatching {
                app.get("$apiBase/detail?detailPath=$encoded", headers = defaultHeaders)
                    .parsedSafe<DetailApiResponse>()?.data
            }.getOrNull() ?: return null

            val subject = detail.subject ?: return null
            val title = subject.title ?: return null
            val poster = formatPosterUrl(subject.cover?.url, 600)
            val year = subject.releaseDate?.take(4)?.toIntOrNull()
            val plot = subject.description
            val tags = subject.genre?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
            val score = Score.from10(subject.imdbRatingValue)

            val actors = detail.stars?.mapNotNull { star ->
                val actorName = star.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ActorData(
                    Actor(actorName, formatPosterUrl(star.avatarUrl, 200)),
                    roleString = star.character
                )
            }?.distinctBy { it.actor.name }

            val recommendations = subject.subjectId?.let { sid ->
                val encodedSid = URLEncoder.encode(sid, "UTF-8")
                runCatching {
                    app.get("$apiBase/subject/detail-rec?subjectId=$encodedSid&page=1&perPage=12", headers = defaultHeaders)
                        .parsedSafe<ListApiResponse>()?.data
                        ?.let {
                            (it.items ?: it.subjectList ?: emptyList())
                                .mapNotNull { item -> item.toSearchResponse(requirePoster = true) }
                                .distinctBy { it.url }
                        }
                }.getOrNull()
            }

            val dubTargets = subject.dubs?.mapNotNull { dub ->
                val dp = dub.detailPath?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DubTarget(
                    subjectId = dub.subjectId?.takeIf { it.isNotBlank() },
                    detailPath = dp,
                    lanName = dub.lanName?.trim()?.takeIf { it.isNotBlank() } ?: "Audio"
                )
            }?.distinctBy { it.detailPath } ?: emptyList()

            val seasons = detail.resource?.seasons ?: emptyList()
            val isMovie = seasons.isEmpty() || (seasons.size == 1 && seasons[0].se == 0)
            val subjectId = subject.subjectId ?: ""
            val finalDetailPath = subject.detailPath ?: detailPath

            if (isMovie) {
                val playData = PlayLoadData(subjectId, finalDetailPath, 0, 0, dubTargets).toJson()
                return newMovieLoadResponse(title, url, TvType.Movie, playData) {
                    this.posterUrl = poster
                    this.posterHeaders = this@RKMoviesFallbackClient.posterHeaders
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
                    if (!usedEpisodes.add("$seasonNumber-$episodeNumber")) continue

                    val playData = PlayLoadData(subjectId, finalDetailPath, seasonNumber, episodeNumber, dubTargets).toJson()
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
                this.posterHeaders = this@RKMoviesFallbackClient.posterHeaders
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = score
                this.actors = actors
                this.recommendations = recommendations
            }
        }

        suspend fun fetchLinksForPlayData(
            playReq: PlayLoadData,
            subtitleCallback: (SubtitleFile) -> Unit,
            callback: (ExtractorLink) -> Unit
        ): Boolean {
            if (playReq.subjectId.isBlank()) return false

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
                val playData = runCatching {
                    app.get(playUrl, headers = playHeaders).parsedSafe<PlayApiResponse>()
                }.getOrNull()?.data ?: continue

                val streams = ((playData.streams ?: emptyList()) + (playData.hls ?: emptyList()))
                    .filter { it.vipLocked != true && !it.url.isNullOrBlank() }
                    .distinctBy { it.url }

                if (streams.isEmpty()) continue

                streams.firstOrNull()?.id?.takeIf { it.isNotBlank() }?.let { streamId ->
                    val captionUrl = "$apiBase/subject/caption?id=${URLEncoder.encode(streamId, "UTF-8")}&subjectId=$encodedSid&detailPath=$encodedDp"
                    val captionResponse = runCatching {
                        app.get(captionUrl, headers = playHeaders).parsedSafe<CaptionApiResponse>()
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

                for (stream in streams) {
                    val streamUrl = stream.url?.takeIf { it.isNotBlank() } ?: continue
                    if (!usedStreamUrls.add(streamUrl)) continue

                    val isM3u8 = stream.format.equals("HLS", ignoreCase = true) ||
                        streamUrl.contains(".m3u8", ignoreCase = true)

                    val quality = getQualityFromName(stream.resolutions)
                    val resLabel = stream.resolutions?.takeIf { it.isNotBlank() && it != "0" }?.let { "${it}p" } ?: ""

                    callback.invoke(
                        newExtractorLink(
                            source = "$serverLabel [${target.lanName}]",
                            name = "$serverLabel [${target.lanName}] $resLabel".trim(),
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

        private fun Subject.toSearchResponse(requirePoster: Boolean = true): SearchResponse? {
            val dp = detailPath?.takeIf { it.isNotBlank() } ?: return null
            val title = title?.takeIf { it.isNotBlank() } ?: return null
            val poster = formatPosterUrl(cover?.url, 350)
            if (requirePoster && poster == null) return null

            val href = "$rkUrl/movieDetail/$dp"
            val type = when (subjectType) {
                2 -> TvType.TvSeries
                1006 -> TvType.Anime
                else -> TvType.Movie
            }

            return newMovieSearchResponse(title, href, type) {
                this.posterUrl = poster
                this.posterHeaders = this@RKMoviesFallbackClient.posterHeaders
                this.year = releaseDate?.take(4)?.toIntOrNull()
            }
        }
    }
}

