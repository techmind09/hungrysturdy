package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.net.URLEncoder

class India4Movies : MainAPI() {
    override var mainUrl = "https://go4.india4movies.click"
    override var name = "India4Movies"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries
    )

    companion object {
        private const val URLS_JSON = "https://raw.githubusercontent.com/Faisal0786/test/main/urls.json"

        private val baseMainUrl: String by lazy {
            runBlocking {
                // Implementation is in India4Movies$Companion$baseMainUrl$2$1.smali
                // Fetches and parses URLS_JSON to get the latest base URL
                mainUrlFallback()
            }
        }
        private fun mainUrlFallback(): String = "https://go4.india4movies.click"
    }

    init {
        runBlocking {
            // Implementation is in India4Movies$1.smali
            // Updates `mainUrl` from `baseMainUrl`
        }
    }

    override val mainPage = mainPageOf(
        "$mainUrl/page/" to "Latest Releases",
        "$mainUrl/category/bollywood-movies-download/page/" to "Bollywood Movies",
        "$mainUrl/category/south-indian-hindi-dubbed-movies/page/" to "South Hindi Dubbed",
        "$mainUrl/category/web-series/page/" to "Web Series"
    )

    data class CinemetaEpisode(
        val title: String?,
        val thumbnail: String?,
        val overview: String?
    )

    data class CinemetaData(
        val poster: String?,
        val background: String?,
        val plot: String?,
        val year: Int?,
        val rating: String?,
        val genres: List<String>,
        val cast: List<String>,
        val episodes: Map<String, CinemetaEpisode>
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = "${request.data}$page/"
        val document = app.get(url).document
        val home = document.select("div.posts-wrapper article").mapNotNull {
            it.toSearchResult()
        }
        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = home,
                isHorizontalImages = false
            ),
            hasNext = home.isNotEmpty()
        )
    }

    private fun decodeProxyImage(rawSrc: String?): String? {
        if (rawSrc.isNullOrBlank()) return null
        return if (rawSrc.contains("?img=")) {
            runCatching {
                URLDecoder.decode(rawSrc.substringAfter("?img="), "UTF-8")
            }.getOrNull() ?: fixUrlNull(rawSrc)
        } else {
            fixUrlNull(rawSrc)
        }
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val titleElement = this.selectFirst("h2.entry-title a") ?: return null
        val fullTitle = titleElement.text().trim()
        val href = fixUrl(titleElement.attr("href"))

        val posterUrl = decodeProxyImage(this.selectFirst("div.mpo-overlay-wrap img")?.attr("src"))
        val qualityText = this.selectFirst("div.mpo-quality")?.text()?.trim()
        val cleanTitle = fullTitle.substringBefore("(").trim().ifEmpty { fullTitle }

        val isSeries = this.hasClass("category-web-series") ||
                this.hasClass("category-tv-show") ||
                fullTitle.contains("Season", ignoreCase = true) ||
                fullTitle.contains("EP ", ignoreCase = true)

        return if (isSeries) {
            newTvSeriesSearchResponse(cleanTitle, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
                if (!qualityText.isNullOrBlank()) addQuality(qualityText)
            }
        } else {
            newMovieSearchResponse(cleanTitle, href, TvType.Movie) {
                this.posterUrl = posterUrl
                if (!qualityText.isNullOrBlank()) addQuality(qualityText)
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val searchUrl = "$mainUrl/?s=$encodedQuery"
        val document = app.get(searchUrl).document
        return document.select("div.posts-wrapper article").mapNotNull {
            it.toSearchResult()
        }
    }

    private suspend fun fetchCinemeta(
        title: String,
        year: Int?,
        isSeries: Boolean
    ): CinemetaData? {
        return runCatching {
            val type = if (isSeries) "series" else "movie"
            val cleanQuery = title.replace(Regex("(?i)\\b(Season|S)\\s*\\d+.*"), "").trim()
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")

            val searchJson = JSONObject(
                app.get("https://v3-cinemeta.strem.io/catalog/$type/top/search=$encoded.json").text
            )
            val metas = searchJson.optJSONArray("metas") ?: return null
            if (metas.length() == 0) return null

            var imdbId: String? = null
            for (i in 0 until metas.length()) {
                val item = metas.getJSONObject(i)
                val itemYear = item.optString("releaseInfo").take(4).toIntOrNull()
                if (year != null && itemYear == year) {
                    imdbId = item.optString("imdb_id").ifBlank { item.optString("id") }
                    break
                }
            }
            if (imdbId.isNullOrBlank()) {
                val first = metas.getJSONObject(0)
                imdbId = first.optString("imdb_id").ifBlank { first.optString("id") }
            }
            if (imdbId.isNullOrBlank()) return null

            val metaJson = JSONObject(
                app.get("https://v3-cinemeta.strem.io/meta/$type/$imdbId.json").text
            ).optJSONObject("meta") ?: return null

            val poster = metaJson.optString("poster").takeIf { it.startsWith("http") }
            val background = metaJson.optString("background").takeIf { it.startsWith("http") }
            val plot = metaJson.optString("description").takeIf { it.isNotBlank() }
            val metaYear = metaJson.optString("releaseInfo").take(4).toIntOrNull()
            val rating = metaJson.optString("imdbRating").takeIf { it.isNotBlank() }

            val genresList = mutableListOf<String>()
            metaJson.optJSONArray("genres")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let { genresList.add(it) }
                }
            }

            val castList = mutableListOf<String>()
            metaJson.optJSONArray("cast")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotBlank() }?.let { castList.add(it) }
                }
            }

            val epMap = mutableMapOf<String, CinemetaEpisode>()
            if (isSeries) {
                metaJson.optJSONArray("videos")?.let { videos ->
                    for (i in 0 until videos.length()) {
                        val v = videos.getJSONObject(i)
                        val s = v.optInt("season", 1)
                        val e = v.optInt("episode", 0)
                        if (e > 0) {
                            val epTitle = v.optString("name").ifBlank { v.optString("title") }.takeIf { it.isNotBlank() }
                            val epThumb = v.optString("thumbnail").takeIf { it.startsWith("http") }
                            val epDesc = v.optString("overview").takeIf { it.isNotBlank() }
                            epMap["$s:$e"] = CinemetaEpisode(epTitle, epThumb, epDesc)
                        }
                    }
                }
            }

            CinemetaData(poster, background, plot, metaYear, rating, genresList, castList, epMap)
        }.getOrNull()
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document

        val fullHeading = document.selectFirst("h1.entry-title")?.text()?.trim() ?: ""
        val title = document.selectFirst("div.mp-overlay div.mp-title")
            ?.text()?.substringBefore("(")?.trim()
            ?: fullHeading.substringBefore("(").trim().ifEmpty { return null }

        var poster = decodeProxyImage(document.selectFirst("div.mp-img-wrap img")?.attr("src"))

        val ratingText = document.selectFirst("div.mp-meta")?.text() ?: ""
        var scoreValue = Regex("(\\d+(\\.\\d+)?)/10").find(ratingText)?.groupValues?.get(1)

        var plot: String? = null
        var year: Int? = null
        var actors: List<String> = emptyList()
        var genres: List<String> = emptyList()

        document.select("div.mp-info div").forEach { row ->
            val text = row.text().trim()
            when {
                text.startsWith("Plot:", ignoreCase = true) -> {
                    plot = text.substringAfter(":").trim()
                }
                text.startsWith("Released Date:", ignoreCase = true) -> {
                    year = Regex("\\d{4}").find(text)?.value?.toIntOrNull()
                }
                text.startsWith("Cast:", ignoreCase = true) -> {
                    val castStr = text.substringAfter(":").trim()
                    if (!castStr.equals("N/A", ignoreCase = true)) {
                        actors = castStr.split(",").map { it.trim() }
                    }
                }
                text.startsWith("All Genres:", ignoreCase = true) -> {
                    val genreStr = text.substringAfter(":").trim()
                    if (!genreStr.equals("N/A", ignoreCase = true)) {
                        genres = genreStr.split(",").map { it.trim() }
                    }
                }
            }
        }

        if (year == null) {
            year = Regex("\\((\\d{4})\\)").find(fullHeading)?.groupValues?.get(1)?.toIntOrNull()
        }
        if (plot.isNullOrBlank()) {
            plot = document.selectFirst("div.mat-ai-seo-block p:nth-of-type(2)")?.text()?.trim()
        }

        val isSeries = fullHeading.contains("Season", ignoreCase = true) ||
                fullHeading.contains("EP ", ignoreCase = true)

        val seasonNum = Regex("(?:Season|S)\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(fullHeading)?.groupValues?.get(1)?.toIntOrNull() ?: 1

        val needsCinemeta = isSeries ||
                poster.isNullOrBlank() ||
                plot.isNullOrBlank() ||
                year == null ||
                scoreValue.isNullOrBlank() ||
                actors.isEmpty() ||
                genres.isEmpty()

        val cinemeta = if (needsCinemeta) fetchCinemeta(title, year, isSeries) else null

        if (poster.isNullOrBlank()) poster = cinemeta?.poster
        if (plot.isNullOrBlank()) plot = cinemeta?.plot
        if (year == null) year = cinemeta?.year
        if (scoreValue.isNullOrBlank()) scoreValue = cinemeta?.rating
        if (actors.isEmpty() && cinemeta != null) actors = cinemeta.cast
        if (genres.isEmpty() && cinemeta != null) genres = cinemeta.genres

        val buttonEntries = document.select("div.mp-section a.mp-btn").mapNotNull { btn ->
            val btnHref = btn.attr("href").trim()
            val btnLabel = btn.text()
                .replace("📥", "")
                .replace("▶️", "")
                .trim()
            if (btnHref.startsWith("http")) "$btnLabel|$btnHref" else null
        }.distinct()

        return if (isSeries) {
            val episodeMap = sortedMapOf<Int, MutableList<Pair<String, String>>>()

            buttonEntries.amap { entry ->
                // Implementation is in India4Movies$load$3.smali
                // Fetches each button page and populates episodeMap[epNum]
            }

            val episodes = episodeMap.map { (epNum, linksList) ->
                val encodedEpData = linksList.distinctBy { it.second }
                    .joinToString(";;") { "${it.first}|${it.second}" }
                val cmEp = cinemeta?.episodes?.get("$seasonNum:$epNum")
                newEpisode(encodedEpData) {
                    this.name = cmEp?.title ?: "Episode $epNum"
                    this.season = seasonNum
                    this.episode = epNum
                    this.posterUrl = cmEp?.thumbnail
                    this.description = cmEp?.overview
                }
            }

            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                // Implementation is in India4Movies$load$4.smali
                this.posterUrl = poster
                this.backgroundPosterUrl = cinemeta?.background
                this.year = year
                this.plot = plot
                this.tags = genres
                this.score = Score.from10(scoreValue)
                this.actors = actors.map { ActorData(Actor(it)) }
            }
        } else {
            val encodedData = buttonEntries.joinToString(";;")
            newMovieLoadResponse(title, url, TvType.Movie, encodedData) {
                // Implementation is in India4Movies$load$5.smali
                this.posterUrl = poster
                this.backgroundPosterUrl = cinemeta?.background
                this.year = year
                this.plot = plot
                this.tags = genres
                this.score = Score.from10(scoreValue)
                this.actors = actors.map { ActorData(Actor(it)) }
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val entries = data.split(";;").filter { it.isNotBlank() }

        entries.amap { entry ->
            // Implementation is in India4Movies$loadLinks$2.smali
            // Resolves each entry through the registered extractors
        }

        return true
    }
}
