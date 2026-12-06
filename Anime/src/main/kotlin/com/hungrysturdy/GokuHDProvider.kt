package com.hungrysturdy

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.net.URLEncoder

class GokuHDProvider : MainAPI() {
    override var mainUrl = "https://gokuhd.nl"
    override var name = "GokuHD"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA,
        TvType.Movie,
        TvType.TvSeries,
        TvType.Cartoon
    )

    // ToonPlay / StreamIndia secondary backend
    private val toonPlayMainUrl = "https://toonplay.in"
    private val infoApiBase = "https://animesalt.streamindia.co.in/api"
    private val extractApiBases = listOf(
        "https://anime.streamindia.co.in/api",
        "https://animesalt.streamindia.co.in/api"
    )

    override val mainPage = mainPageOf(
        // GokuHD Categories
        "$mainUrl/" to "Home / Latest",
        "$mainUrl/series/" to "Series",
        "$mainUrl/series/hindi-dubbed-series/" to "Hindi Dubbed Series",
        "$mainUrl/series/english-dubbed-subbed-series/" to "English Dubbed & Subbed",
        "$mainUrl/series/hindi-subbed-series/" to "Hindi Subbed Series",
        "$mainUrl/movies/" to "Movies",
        "$mainUrl/movies/hindi-dubbed-movies/" to "Hindi Dubbed Movies",
        "$mainUrl/movies/english-dubbed-subbed-movies/" to "English Dubbed & Subbed Movies",
        "$mainUrl/movies/hindi-subbed-movies/" to "Hindi Subbed Movies",
        "$mainUrl/ongoing-series/" to "Ongoing Series",
        "$mainUrl/trending/" to "Trending",

        // ToonPlay Unique Categories (Duplicates skipped)
        "toon:global_latest_releases" to "Global Latest Releases",
        "toon:popular_series" to "Most Popular TV Series",
        "toon:popular_movies" to "Blockbuster Anime Movies",
        "toon:hero" to "Featured Spotlight",

        // Languages (Merged without duplicates)
        "$mainUrl/language/hindi/" to "Language: Hindi",
        "$mainUrl/language/english/" to "Language: English",
        "$mainUrl/language/japanese/" to "Language: Japanese",
        "toon:lang:tel" to "Language: Telugu",
        "toon:lang:tam" to "Language: Tamil",
        "toon:lang:mal" to "Language: Malayalam",
        "toon:lang:kan" to "Language: Kannada",
        "toon:lang:ben" to "Language: Bengali",

        // Genres
        "$mainUrl/genres/action/" to "Genre: Action",
        "$mainUrl/genres/adventure/" to "Genre: Adventure",
        "$mainUrl/genres/comedy/" to "Genre: Comedy",
        "$mainUrl/genres/dark-fantasy/" to "Genre: Dark Fantasy",
        "$mainUrl/genres/drama/" to "Genre: Drama",
        "$mainUrl/genres/ecchi/" to "Genre: Ecchi",
        "$mainUrl/genres/fantasy/" to "Genre: Fantasy",
        "$mainUrl/genres/harem/" to "Genre: Harem",
        "$mainUrl/genres/historical/" to "Genre: Historical",
        "$mainUrl/genres/horror/" to "Genre: Horror",
        "$mainUrl/genres/isekai/" to "Genre: Isekai",
        "$mainUrl/genres/magic/" to "Genre: Magic",
        "$mainUrl/genres/mystery/" to "Genre: Mystery",
        "$mainUrl/genres/psychological/" to "Genre: Psychological",
        "$mainUrl/genres/romance/" to "Genre: Romance",
        "$mainUrl/genres/school/" to "Genre: School",
        "$mainUrl/genres/sci-fi/" to "Genre: Sci-Fi"
    )

    private fun toonApiHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "Referer" to "$toonPlayMainUrl/",
        "Origin" to toonPlayMainUrl
    )

    private fun createSlug(title: String): String {
        return title.lowercase()
            .replace(Regex("[^a-z0-9\\s-]"), "")
            .trim()
            .replace(Regex("\\s+"), "-")
    }

    private fun extractSeasonFromTitle(title: String): Int {
        return Regex("""(?i)(?:season|s)\s*0*(\d+)""").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 1
    }

    private fun cleanTitleForMatch(rawTitle: String): String {
        val cleaned = rawTitle
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(
                Regex("""(?i)\b(hindi|english|japanese|tamil|telugu|malayalam|kannada|bengali|dubbed|subbed|dub|sub|dual\s*audio|multi\s*audio|season\s*\d+|s\d+|complete|all\s*episodes|full\s*movie|movie|hd|480p|720p|1080p|4k)\b"""),
                " "
            )
            .replace(Regex("""[:\-–|]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.ifBlank { rawTitle.trim() }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (request.data.startsWith("toon:")) {
            val sectionKey = request.data.removePrefix("toon:")
            val results = mutableListOf<SearchResponse>()

            if (page == 1 && !sectionKey.startsWith("lang:")) {
                try {
                    val res = app.get("$infoApiBase/home", headers = toonApiHeaders()).text
                    val dataObj = JSONObject(res).optJSONObject("data")
                    val arr = dataObj?.optJSONArray(sectionKey)

                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            parseToonApiItem(obj)?.let { results.add(it) }
                        }
                    }
                } catch (_: Exception) {}
            }

            if (results.isEmpty() || page > 1 || sectionKey.startsWith("lang:")) {
                results.addAll(fetchAniListFallback(sectionKey, page))
            }

            val unique = results.distinctBy { it.url }
            return newHomePageResponse(request.name, unique, hasNext = unique.isNotEmpty())
        }

        val pageUrl = if (page <= 1) {
            request.data
        } else {
            val trimmed = request.data.removeSuffix("/")
            "$trimmed/page/$page/"
        }

        val html = VegaNet.fetchWithCf(pageUrl, referer = mainUrl)?.text
            ?: return newHomePageResponse(emptyList(), hasNext = false)
        val doc = Jsoup.parse(html)

        val home = doc.select("a:has(p.poster-title), article, div.post, div.item")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(request.name, home, hasNext = home.isNotEmpty())
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val titleEl = this.selectFirst("p.poster-title, .poster-title, .entry-title a, h2.entry-title a, h3.entry-title a, h2 a, h3 a, .post-title a, a[title]")
            ?: (if (this.tagName() == "a") this else this.selectFirst("a[href]"))
            ?: return null

        val rawTitle = titleEl.attr("title").takeIf { it.isNotBlank() }
            ?: titleEl.text().trim()
                .ifBlank { this.selectFirst("img")?.attr("alt")?.trim().orEmpty() }

        val title = rawTitle.replace("Permalink to ", "", ignoreCase = true).trim()
        if (title.isBlank()) return null

        val hrefTag = if (this.tagName() == "a") this else (titleEl.takeIf { it.tagName() == "a" } ?: this.selectFirst("a[href]"))
        val href = fixUrl(hrefTag?.attr("href").orEmpty())
        if (href.isBlank() || href == mainUrl || href == "$mainUrl/") return null

        val img = this.selectFirst("img")
        val posterUrl = fixUrl(
            img?.attr("data-lazy-src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("srcset")?.substringBefore(" ")?.takeIf { it.isNotBlank() }
                ?: img?.attr("src").orEmpty()
        )

        val isDub = title.contains("Hindi", true) || title.contains("Dub", true)
        val isSub = title.contains("Sub", true)

        return newAnimeSearchResponse(title, href, TvType.Anime) {
            this.posterUrl = posterUrl
            this.addDubStatus(isDub, isSub)
        }
    }

    private fun parseToonApiItem(item: JSONObject): SearchResponse? {
        val title = item.optString("title").trim()
        val id = item.optString("id").trim()
        if (title.isBlank() || id.isBlank()) return null

        val typeStr = item.optString("type").lowercase()
        val isMovie = typeStr.contains("movie") || id.startsWith("movies-") || id.startsWith("movie-")

        val poster = item.optString("image").ifBlank {
            item.optString("poster_image").ifBlank {
                item.optString("image_url").ifBlank {
                    item.optString("backdrop")
                }
            }
        }.trim()

        val epCount = item.optInt("latest_episode", 0).takeIf { it > 0 }
            ?: Regex("""EP:(\d+)""").find(item.optString("episodes"))?.groupValues?.get(1)?.toIntOrNull()

        val itemUrl = "$toonPlayMainUrl/watch/$id"

        return newAnimeSearchResponse(title, itemUrl, if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = fixUrlNull(poster)
            this.addDubStatus(DubStatus.Dubbed, epCount)
            this.addDubStatus(DubStatus.Subbed, epCount)
        }
    }

    private suspend fun fetchAniListFallback(section: String, page: Int): List<SearchResponse> {
        val sort = when (section) {
            "trending", "hero" -> "TRENDING_DESC"
            "latest_releases", "global_latest_releases" -> "UPDATED_AT_DESC"
            else -> "POPULARITY_DESC"
        }
        val format = if (section == "popular_movies") "MOVIE" else "TV"

        val query = """
            query {
              Page(page: $page, perPage: 30) {
                media(type: ANIME, format: $format, sort: [$sort]) {
                  id
                  title { english romaji }
                  coverImage { extraLarge large }
                  format
                  episodes
                }
              }
            }
        """.trimIndent()

        return try {
            val res = app.post(
                "https://graphql.anilist.co",
                headers = mapOf("Content-Type" to "application/json"),
                json = mapOf("query" to query)
            ).text

            val mediaArray = JSONObject(res)
                .optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()

            val list = mutableListOf<SearchResponse>()
            for (i in 0 until mediaArray.length()) {
                val item = mediaArray.optJSONObject(i) ?: continue
                val titleObj = item.optJSONObject("title")
                val title = titleObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: titleObj?.optString("romaji").orEmpty()
                if (title.isBlank()) continue

                val poster = item.optJSONObject("coverImage")?.let {
                    it.optString("extraLarge").ifBlank { it.optString("large") }
                }.orEmpty()

                val isMovie = item.optString("format") == "MOVIE"
                val slug = createSlug(title)
                val prefix = if (isMovie) "movies" else "series"
                val epCount = item.optInt("episodes", 0).takeIf { it > 0 }

                list.add(
                    newAnimeSearchResponse(title, "$toonPlayMainUrl/watch/$prefix-$slug", if (isMovie) TvType.AnimeMovie else TvType.Anime) {
                        this.posterUrl = poster
                        this.addDubStatus(DubStatus.Dubbed, epCount)
                        this.addDubStatus(DubStatus.Subbed, epCount)
                    }
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun searchGokuHDOnly(cleanQuery: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
        val searchUrl = "$mainUrl/search.php?q=$encodedQuery&page=1"
        val out = mutableListOf<SearchResponse>()

        val text = VegaNet.retry(attempts = 3, gapMs = 800L) {
            try {
                val res = VegaNet.fetchWithCf(searchUrl, referer = "$mainUrl/")
                if (res?.code == 200) res.text else null
            } catch (_: Exception) {
                null
            }
        } ?: return emptyList()

        try {
            val hits = JSONObject(text).optJSONArray("hits") ?: return emptyList()
            for (i in 0 until hits.length()) {
                val d = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                val title = d.optString("post_title")
                val permalink = d.optString("permalink")
                val poster = d.optString("post_thumbnail").takeIf { it.startsWith("http") }
                    ?: d.optString("poster").takeIf { it.startsWith("http") }
                    ?: ""

                if (title.isBlank() || permalink.isBlank()) continue

                val absUrl = fixUrl(permalink)
                val isDub = title.contains("Hindi", true) || title.contains("Dub", true)
                val isSub = title.contains("Sub", true)

                out.add(
                    newAnimeSearchResponse(title, absUrl, TvType.Anime) {
                        this.posterUrl = fixUrl(poster)
                        this.addDubStatus(isDub, isSub)
                    }
                )
            }
        } catch (_: Exception) {}

        return out.distinctBy { it.url }
    }

    private suspend fun searchToonPlayOnly(cleanQuery: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
        val out = mutableListOf<SearchResponse>()

        try {
            val res = app.get("$infoApiBase/search?q=$encodedQuery", headers = toonApiHeaders()).text
            val root = JSONObject(res)
            val arr = root.optJSONArray("results")
                ?: root.optJSONArray("data")
                ?: root.optJSONObject("data")?.optJSONArray("results")
                ?: root.optJSONObject("data")?.optJSONArray("anime")

            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseToonApiItem(obj)?.let { out.add(it) }
                }
            }
        } catch (_: Exception) {}

        if (out.isEmpty()) {
            try {
                val homeRes = app.get("$infoApiBase/home", headers = toonApiHeaders()).text
                val dataObj = JSONObject(homeRes).optJSONObject("data")
                val sections = listOf("trending", "popular_series", "popular_movies", "latest_releases", "global_latest_releases")
                for (sec in sections) {
                    val arr = dataObj?.optJSONArray(sec) ?: continue
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (obj.optString("title").contains(cleanQuery, ignoreCase = true)) {
                            parseToonApiItem(obj)?.let { out.add(it) }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        return out.distinctBy { it.url }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        return coroutineScope {
            val gokuDeferred = async { searchGokuHDOnly(cleanQuery) }
            val toonDeferred = async { searchToonPlayOnly(cleanQuery) }
            (gokuDeferred.await() + toonDeferred.await()).distinctBy { it.url }
        }
    }

    private data class GokuParsedPage(
        val title: String,
        val poster: String,
        val description: String,
        val isMovie: Boolean,
        val allMovieLinks: List<EpisodeLink>,
        val episodeMap: Map<Int, List<EpisodeLink>>
    )

    private suspend fun parseGokuHDPage(url: String): GokuParsedPage? {
        val html = VegaNet.fetchWithCf(url, referer = mainUrl)?.text ?: return null
        val doc = Jsoup.parse(html)

        val title = doc.selectFirst(".single-post-title")?.text()
            ?: doc.selectFirst("h1.entry-title")?.text()
            ?: doc.selectFirst("h2.entry-title")?.text()
            ?: "Anime"

        val poster = fixUrl(
            doc.selectFirst("meta[property='og:image']")?.attr("content")
                ?: doc.selectFirst(".single-entry-body img")?.attr("src")
                ?: doc.selectFirst(".post-image img")?.attr("src")
                ?: doc.selectFirst("div.post-thumbnail img")?.attr("src")
                ?: ""
        )

        val description = doc.selectFirst(".xp-plot-box")?.text()
            ?: doc.selectFirst(".entry-content")?.text()
            ?: doc.selectFirst("div.entry-summary")?.text()
            ?: "No Plot Found"

        val isMovie = title.contains("Movie", true)
        val episodeMap = LinkedHashMap<Int, MutableList<EpisodeLink>>()
        val allLinksForMovie = mutableListOf<EpisodeLink>()

        doc.select("a.wp-download-btn, a.xp-download-btn, a.btn-download, a.btn, .single-entry-body a, .entry-content a, div.btn-danger, button.btn").forEach { element ->
            val epLink = element.attr("href").takeIf { it.isNotBlank() }
                ?: element.attr("onclick").let { onclick ->
                    Regex("""openInNewTab\(['"]([^'"]+)['"]\)""").find(onclick)?.groupValues?.get(1)
                } ?: ""

            val epName = element.text().trim()
            val parentText = element.parent()?.previousElementSibling()?.text().orEmpty()

            if (epLink.startsWith("http") && GokuHDSources.isServerLink(epLink)) {
                allLinksForMovie.add(EpisodeLink(epLink, null))

                val epNum = Regex("""(?i)ep(?:isode)?\.?\s*0*(\d{1,3})""").find(epName)?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex("""(?i)ep(?:isode)?\.?\s*0*(\d{1,3})""").find(parentText)?.groupValues?.get(1)?.toIntOrNull()
                    ?: 1

                episodeMap.getOrPut(epNum) { mutableListOf() }.add(EpisodeLink(epLink, epNum))
            }
        }

        val finalEpisodeMap = LinkedHashMap<Int, List<EpisodeLink>>()
        if (episodeMap.size <= 1 && episodeMap[1]?.any { it.source.contains("nexdrive", true) } == true) {
            val nexLinks = episodeMap[1].orEmpty()
            val detectedEps = mutableSetOf<Int>()
            nexLinks.forEach { linkObj ->
                GokuHDSources.fetchDrivePage(linkObj.source)?.episodes?.keys?.let { detectedEps.addAll(it) }
            }
            if (detectedEps.isNotEmpty()) {
                detectedEps.sorted().forEach { epNum ->
                    finalEpisodeMap[epNum] = nexLinks.map { EpisodeLink(it.source, epNum) }
                }
            } else {
                finalEpisodeMap[1] = nexLinks
            }
        } else {
            episodeMap.forEach { (epNum, links) ->
                finalEpisodeMap[epNum] = links.distinctBy { it.source }
            }
        }

        return GokuParsedPage(
            title = title,
            poster = poster,
            description = description,
            isMovie = isMovie,
            allMovieLinks = allLinksForMovie.distinctBy { it.source },
            episodeMap = finalEpisodeMap
        )
    }

    override suspend fun load(url: String): LoadResponse {
        if (url.contains("toonplay.in", ignoreCase = true) || url.contains("animesalt", ignoreCase = true)) {
            return loadToonPlay(url)
        }

        val parsed = parseGokuHDPage(url) ?: throw ErrorLoadingException("Failed to load page")
        val seasonNum = extractSeasonFromTitle(parsed.title)

        return if (parsed.isMovie) {
            val movieData = CombinedEpisodeData(
                title = parsed.title,
                season = 1,
                episode = 1,
                isMovie = true,
                gokuLinks = parsed.allMovieLinks
            ).toJson()

            newMovieLoadResponse(parsed.title, url, TvType.AnimeMovie, movieData) {
                this.posterUrl = parsed.poster
                this.plot = parsed.description
            }
        } else {
            val episodes = parsed.episodeMap.map { (epNum, links) ->
                val epData = CombinedEpisodeData(
                    title = parsed.title,
                    season = seasonNum,
                    episode = epNum,
                    isMovie = false,
                    gokuLinks = links
                ).toJson()

                newEpisode(epData) {
                    this.name = "Episode $epNum"
                    this.season = seasonNum
                    this.episode = epNum
                }
            }

            newTvSeriesLoadResponse(parsed.title, url, TvType.Anime, episodes) {
                this.posterUrl = parsed.poster
                this.plot = parsed.description
            }
        }
    }

    private suspend fun loadToonPlay(url: String): LoadResponse {
        val slugId = url.substringAfter("id=")
            .substringAfter("/watch/")
            .substringAfter("/info/")
            .substringBefore("?")
            .substringBefore("&")
            .trim('/')

        var title = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
            .replace("-", " ")
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        var poster = ""
        var backdrop = ""
        var plot = ""
        var year: Int? = null
        val tags = mutableListOf<String>()
        var isMovie = slugId.startsWith("movies-") || slugId.startsWith("movie-")
        val episodes = mutableListOf<Episode>()
        val recommendations = mutableListOf<SearchResponse>()

        try {
            val res = app.get("$infoApiBase/info?id=$slugId", headers = toonApiHeaders()).text
            val root = JSONObject(res)
            val anime = root.optJSONObject("anime") ?: root.optJSONObject("data")

            if (anime != null) {
                title = anime.optString("title").ifBlank { title }
                poster = anime.optString("image").ifBlank { poster }
                backdrop = anime.optString("backdrop").ifBlank { poster }
                plot = anime.optString("overview").ifBlank { plot }
                year = anime.optString("year").toIntOrNull()

                val typeStr = anime.optString("type").lowercase()
                if (typeStr.contains("movie")) isMovie = true

                val genresArr = anime.optJSONArray("genres")
                if (genresArr != null) {
                    for (i in 0 until genresArr.length()) {
                        val g = genresArr.optString(i).trim()
                        if (g.isNotBlank()) tags.add(g)
                    }
                }

                val recsArr = anime.optJSONArray("recommendations")
                if (recsArr != null) {
                    for (i in 0 until recsArr.length()) {
                        val rObj = recsArr.optJSONObject(i) ?: continue
                        parseToonApiItem(rObj)?.let { recommendations.add(it) }
                    }
                }

                val seasonsList = anime.optJSONArray("seasonsList")
                if (seasonsList != null && seasonsList.length() > 0) {
                    for (sIdx in 0 until seasonsList.length()) {
                        val sObj = seasonsList.optJSONObject(sIdx) ?: continue
                        val seasonNum = sObj.optString("season").toIntOrNull() ?: (sIdx + 1)
                        val epsArr = sObj.optJSONArray("episodes") ?: continue

                        for (eIdx in 0 until epsArr.length()) {
                            val epObj = epsArr.optJSONObject(eIdx) ?: continue
                            val epNum = epObj.optInt("number", eIdx + 1)
                            val epTitle = epObj.optString("title").ifBlank { "Episode $epNum" }
                            val epId = epObj.optString("id").trim('/')
                            val epThumb = epObj.optString("image").trim()

                            val episodeUrl = when {
                                epId.startsWith("http") -> epId
                                epId.isNotBlank() -> "https://animesalt.cx/$epId/"
                                else -> "https://animesalt.cx/episode/${slugId.removePrefix("series-")}-${seasonNum}x$epNum/"
                            }

                            val epData = CombinedEpisodeData(
                                title = title,
                                season = seasonNum,
                                episode = epNum,
                                isMovie = isMovie,
                                toonEpisodeUrl = episodeUrl,
                                toonSlugId = slugId
                            ).toJson()

                            episodes.add(
                                newEpisode(epData) {
                                    this.name = epTitle
                                    this.season = seasonNum
                                    this.episode = epNum
                                    this.posterUrl = fixUrlNull(epThumb)
                                }
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")

        return if (isMovie) {
            val movieEpisodeUrl = if (episodes.isNotEmpty()) {
                tryParseJson<CombinedEpisodeData>(episodes.first().data)?.toonEpisodeUrl
                    ?: "https://animesalt.cx/movies/$cleanSlug/"
            } else {
                "https://animesalt.cx/movies/$cleanSlug/"
            }

            val movieData = CombinedEpisodeData(
                title = title,
                season = 1,
                episode = 1,
                isMovie = true,
                toonEpisodeUrl = movieEpisodeUrl,
                toonSlugId = slugId
            ).toJson()

            newMovieLoadResponse(title, url, TvType.AnimeMovie, movieData) {
                this.posterUrl = fixUrlNull(poster)
                this.backgroundPosterUrl = fixUrlNull(backdrop)
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        } else {
            if (episodes.isEmpty()) {
                val epData = CombinedEpisodeData(
                    title = title,
                    season = 1,
                    episode = 1,
                    isMovie = false,
                    toonEpisodeUrl = "https://animesalt.cx/episode/$cleanSlug-1x1/",
                    toonSlugId = slugId
                ).toJson()
                episodes.add(
                    newEpisode(epData) {
                        this.name = "Episode 1"
                        this.season = 1
                        this.episode = 1
                    }
                )
            }

            newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
                this.posterUrl = fixUrlNull(poster)
                this.backgroundPosterUrl = fixUrlNull(backdrop)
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
        val combined = tryParseJson<CombinedEpisodeData>(data)

        // Legacy fallback if raw URL or old payload is passed
        if (combined == null) {
            if (data.contains("animesalt.cx", ignoreCase = true)) {
                return resolveToonPlayFromUrl(data, "", subtitleCallback, callback)
            }
            if (data.startsWith("http")) {
                return resolveGokuLinks(listOf(EpisodeLink(data, null)), callback)
            }
            return false
        }

        // Run BOTH GokuHD and ToonPlay server resolution in parallel!
        return coroutineScope {
            val gokuJob = async {
                try {
                    val linksToResolve = if (combined.gokuLinks.isNotEmpty()) {
                        combined.gokuLinks
                    } else if (combined.title.isNotBlank()) {
                        findMatchingGokuLinks(combined)
                    } else {
                        emptyList()
                    }
                    if (linksToResolve.isNotEmpty()) {
                        resolveGokuLinks(linksToResolve, callback)
                    } else {
                        false
                    }
                } catch (_: Exception) {
                    false
                }
            }

            val toonJob = async {
                try {
                    if (!combined.toonEpisodeUrl.isNullOrBlank()) {
                        resolveToonPlayFromUrl(combined.toonEpisodeUrl, combined.toonSlugId, subtitleCallback, callback)
                    } else if (combined.title.isNotBlank()) {
                        findAndResolveToonPlay(combined, subtitleCallback, callback)
                    } else {
                        false
                    }
                } catch (_: Exception) {
                    false
                }
            }

            val gokuFound = gokuJob.await()
            val toonFound = toonJob.await()
            gokuFound || toonFound
        }
    }

    private suspend fun findMatchingGokuLinks(combined: CombinedEpisodeData): List<EpisodeLink> {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return emptyList()

        val searchResults = searchGokuHDOnly(query)
        if (searchResults.isEmpty()) return emptyList()

        val bestMatch = searchResults.firstOrNull {
            !combined.isMovie && combined.season > 1 && extractSeasonFromTitle(it.name) == combined.season
        } ?: searchResults.firstOrNull {
            it.name.contains(query, ignoreCase = true)
        } ?: searchResults.first()

        val parsed = parseGokuHDPage(bestMatch.url) ?: return emptyList()
        return if (combined.isMovie || parsed.isMovie) {
            parsed.allMovieLinks
        } else {
            parsed.episodeMap[combined.episode] ?: parsed.episodeMap[1].orEmpty()
        }
    }

    private suspend fun findAndResolveToonPlay(
        combined: CombinedEpisodeData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return false

        val searchResults = searchToonPlayOnly(query)
        if (searchResults.isEmpty()) return false

        val bestMatch = searchResults.firstOrNull {
            it.name.equals(query, ignoreCase = true)
        } ?: searchResults.firstOrNull {
            it.name.contains(query, ignoreCase = true)
        } ?: searchResults.first()

        val slugId = bestMatch.url.substringAfter("/watch/").substringBefore("?").trim('/')
        if (slugId.isBlank()) return false

        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
        var targetEpUrl: String? = null

        try {
            val res = app.get("$infoApiBase/info?id=$slugId", headers = toonApiHeaders()).text
            val root = JSONObject(res)
            val anime = root.optJSONObject("anime") ?: root.optJSONObject("data")
            val seasonsList = anime?.optJSONArray("seasonsList")

            if (seasonsList != null && seasonsList.length() > 0) {
                for (sIdx in 0 until seasonsList.length()) {
                    val sObj = seasonsList.optJSONObject(sIdx) ?: continue
                    val sNum = sObj.optString("season").toIntOrNull() ?: (sIdx + 1)
                    if (!combined.isMovie && sNum != combined.season) continue

                    val epsArr = sObj.optJSONArray("episodes") ?: continue
                    for (eIdx in 0 until epsArr.length()) {
                        val epObj = epsArr.optJSONObject(eIdx) ?: continue
                        val eNum = epObj.optInt("number", eIdx + 1)
                        if (combined.isMovie || eNum == combined.episode) {
                            val epId = epObj.optString("id").trim('/')
                            targetEpUrl = when {
                                epId.startsWith("http") -> epId
                                epId.isNotBlank() -> "https://animesalt.cx/$epId/"
                                else -> "https://animesalt.cx/episode/$cleanSlug-${combined.season}x${combined.episode}/"
                            }
                            break
                        }
                    }
                    if (targetEpUrl != null) break
                }
            }
        } catch (_: Exception) {}

        val finalUrl = targetEpUrl ?: if (combined.isMovie) {
            "https://animesalt.cx/movies/$cleanSlug/"
        } else {
            "https://animesalt.cx/episode/$cleanSlug-${combined.season}x${combined.episode}/"
        }

        return resolveToonPlayFromUrl(finalUrl, slugId, subtitleCallback, callback)
    }

    private suspend fun resolveGokuLinks(
        sources: List<EpisodeLink>,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        sources.amap { sourceObj ->
            val servers = GokuHDSources.resolve(sourceObj.source, sourceObj.episode)
            for (server in servers) {
                found = true
                callback.invoke(
                    newExtractorLink(
                        source = "GokuHD",
                        name = "GokuHD - ${server.name}",
                        url = server.url,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = VegaNet.qualityOf(server.name)
                        this.headers = server.headers
                        this.referer = mainUrl
                    }
                )
            }
        }
        return found
    }

    private suspend fun resolveToonPlayFromUrl(
        episodeUrl: String,
        slugId: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val candidateEpisodeUrls = mutableListOf(episodeUrl)
        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
        if (episodeUrl.contains("/movies/") && cleanSlug.isNotBlank()) {
            candidateEpisodeUrls.add("https://animesalt.cx/episode/$cleanSlug-1x1/")
        }

        val serverPlayers = mutableListOf<Pair<String, String>>()

        for (epUrl in candidateEpisodeUrls.distinct()) {
            val encodedUrl = URLEncoder.encode(epUrl, "UTF-8")
            for (apiBase in extractApiBases) {
                try {
                    val res = app.get("$apiBase/extract?url=$encodedUrl", headers = toonApiHeaders()).text
                    val root = JSONObject(res)
                    val dataObj = root.optJSONObject("data") ?: continue

                    val watchServers = dataObj.optJSONArray("watchServers")
                    if (watchServers != null) {
                        for (i in 0 until watchServers.length()) {
                            val srv = watchServers.optJSONObject(i) ?: continue
                            val sName = srv.optString("name", "Server ${i + 1}")
                            val sUrl = srv.optString("url").trim()
                            if (sUrl.isNotBlank()) {
                                serverPlayers.add(sName to sUrl)
                            }
                        }
                    }

                    val playerUrls = dataObj.optJSONArray("videoPlayerUrls")
                    if (playerUrls != null) {
                        for (i in 0 until playerUrls.length()) {
                            val pUrl = playerUrls.optString(i).trim()
                            if (pUrl.isNotBlank()) {
                                serverPlayers.add("Server ${i + 1}" to pUrl)
                            }
                        }
                    }

                    val singleUrl = dataObj.optString("videoPlayerUrl").trim()
                    if (singleUrl.isNotBlank()) {
                        serverPlayers.add("Primary" to singleUrl)
                    }
                } catch (_: Exception) {}
            }
            if (serverPlayers.isNotEmpty()) break
        }

        val distinctPlayers = serverPlayers.distinctBy { it.second }
        if (distinctPlayers.isEmpty()) return false

        var foundLinks = false

        for ((serverName, playerUrl) in distinctPlayers) {
            if (playerUrl.contains("data=")) {
                try {
                    var decodedUrl = URLDecoder.decode(playerUrl, "UTF-8")
                    if (decodedUrl.contains("%3D") || decodedUrl.contains("%2F")) {
                        decodedUrl = URLDecoder.decode(decodedUrl, "UTF-8")
                    }
                    val rawBase64 = decodedUrl.substringAfter("data=").substringBefore("&").replace(" ", "+")
                    val jsonStr = String(Base64.decode(rawBase64, Base64.DEFAULT))
                    val jsonArray = JSONArray(jsonStr)

                    for (i in 0 until jsonArray.length()) {
                        val obj = jsonArray.optJSONObject(i) ?: continue
                        val langName = obj.optString("language", "Multi")
                        val innerLink = obj.optString("link").replace("\\/", "/").trim()
                        if (innerLink.isNotBlank()) {
                            val collected = mutableListOf<ExtractorLink>()
                            if (innerLink.contains("flixcloud", true)) {
                                FlixCloudExtractor().getUrl(innerLink, "https://animesalt.streamindia.co.in/", subtitleCallback) { link ->
                                    collected.add(link)
                                }
                            } else {
                                AbyssPlayerExtractor().getUrl(innerLink, "https://animesalt.streamindia.co.in/", subtitleCallback) { link ->
                                    collected.add(link)
                                }
                            }
                            for (link in collected) {
                                foundLinks = true
                                callback.invoke(
                                    newExtractorLink(
                                        source = "ToonPlay",
                                        name = "ToonPlay ($langName - $serverName)",
                                        url = link.url,
                                        type = link.type
                                    ) {
                                        this.referer = link.referer
                                        this.quality = link.quality
                                        this.headers = link.headers
                                    }
                                )
                            }
                        }
                    }
                } catch (_: Exception) {}
            } else {
                val collected = mutableListOf<ExtractorLink>()
                when {
                    playerUrl.contains("ravok", true) -> {
                        RavokExtractor().getUrl(playerUrl, "$toonPlayMainUrl/", subtitleCallback) { link ->
                            collected.add(link)
                        }
                    }
                    playerUrl.contains("flixcloud", true) -> {
                        FlixCloudExtractor().getUrl(playerUrl, "$toonPlayMainUrl/", subtitleCallback) { link ->
                            collected.add(link)
                        }
                    }
                    playerUrl.contains("abyss", true) -> {
                        AbyssPlayerExtractor().getUrl(playerUrl, "$toonPlayMainUrl/", subtitleCallback) { link ->
                            collected.add(link)
                        }
                    }
                    else -> {
                        loadExtractor(playerUrl, "$toonPlayMainUrl/", subtitleCallback) { link ->
                            collected.add(link)
                        }
                    }
                }

                for (link in collected) {
                    foundLinks = true
                    callback.invoke(
                        newExtractorLink(
                            source = "ToonPlay",
                            name = "ToonPlay - ${link.name} ($serverName)",
                            url = link.url,
                            type = link.type
                        ) {
                            this.referer = link.referer
                            this.quality = link.quality
                            this.headers = link.headers
                        }
                    )
                }
            }
        }

        return foundLinks
    }

    data class EpisodeLink(
        val source: String,
        val episode: Int? = null
    )

    data class CombinedEpisodeData(
        val title: String = "",
        val season: Int = 1,
        val episode: Int = 1,
        val isMovie: Boolean = false,
        val gokuLinks: List<EpisodeLink> = emptyList(),
        val toonEpisodeUrl: String? = null,
        val toonSlugId: String = ""
    )
}

