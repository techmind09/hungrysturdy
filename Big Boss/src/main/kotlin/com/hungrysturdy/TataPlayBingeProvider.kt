package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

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

    private val biggBossLanguages = listOf(
        "Hindi",
        "Kannada",
        "Tamil",
        "Telugu",
        "Malayalam"
    )

    override val mainPage = mainPageOf(
        // Bigg Boss category + multi-language rows
        "$mainUrl/categories/bigg-boss" to "Bigg Boss (All)",
        "$mainUrl/search?q=${"Bigg Boss Hindi".encodeUri()}" to "Bigg Boss - Hindi",
        "$mainUrl/search?q=${"Bigg Boss Kannada".encodeUri()}" to "Bigg Boss - Kannada",
        "$mainUrl/search?q=${"Bigg Boss Tamil".encodeUri()}" to "Bigg Boss - Tamil",
        "$mainUrl/search?q=${"Bigg Boss Telugu".encodeUri()}" to "Bigg Boss - Telugu",
        "$mainUrl/search?q=${"Bigg Boss Malayalam".encodeUri()}" to "Bigg Boss - Malayalam",

        // Hydrated Home rails + main categories & lists
        "$mainUrl/" to "Home Feed",
        "$mainUrl/list/live-matches/19361" to "Live Matches",
        "$mainUrl/list/live-news/75524" to "Live News",
        "$mainUrl/list/best-of-prime-video/18418" to "Best Of Prime Video",
        "$mainUrl/list/new-on-binge/79667" to "New On Binge",
        "$mainUrl/list/binge-top-10/79535" to "Binge Top 10",
        "$mainUrl/list/doomsday-starter-kit/16411" to "Doomsday Starter Kit",
        "$mainUrl/list/your-kind-of-movies/4946" to "Your Kind Of Movies",
        "$mainUrl/list/recommended-shows/2246" to "Recommended Shows",
        "$mainUrl/list/more-from-jiohotstar/14967" to "More From JioHotstar",

        // Top nav & categories overlay
        "$mainUrl/movies" to "Movies",
        "$mainUrl/tv-shows" to "TV Shows",
        "$mainUrl/sports" to "Sports",
        "$mainUrl/categories/kids" to "Kids",
        "$mainUrl/categories/news" to "News",
        "$mainUrl/categories/reality-tv" to "Reality TV",
        "$mainUrl/categories/football" to "Football",
        "$mainUrl/categories/cricket" to "Cricket",
        "$mainUrl/genre/drama" to "Drama",
        "$mainUrl/categories/anime" to "Anime",
        "$mainUrl/genre/action" to "Action",
        "$mainUrl/categories/formula-1" to "F1",
        "$mainUrl/genre/comedy" to "Comedy",
        "$mainUrl/categories/k-drama" to "K-Dramas & More",
        "$mainUrl/categories/retro" to "Retro",
        "$mainUrl/categories/devotional" to "Devotional",

        // Movie genres & languages
        "$mainUrl/movies/genre/action" to "Action Movies",
        "$mainUrl/movies/genre/horror" to "Horror Movies",
        "$mainUrl/movies/genre/comedy" to "Comedy Movies",
        "$mainUrl/movies/genre/romance" to "Romance Movies",
        "$mainUrl/movies/genre/drama" to "Drama Movies",
        "$mainUrl/movies/genre/crime" to "Crime Movies",
        "$mainUrl/movies/genre/thriller" to "Thriller",
        "$mainUrl/movies/lang/telugu" to "Telugu Movies",
        "$mainUrl/movies/lang/tamil" to "Tamil Movies",
        "$mainUrl/movies/lang/hindi" to "Hindi Movies",
        "$mainUrl/movies/lang/english" to "English Movies",
        "$mainUrl/movies/lang/punjabi" to "Punjabi Movies",
        "$mainUrl/movies/lang/malayalam" to "Malayalam Movies",
        "$mainUrl/movies/lang/kannada" to "Kannada Movies",

        // Curated lists & OTT platforms
        "$mainUrl/list/premier-league-2026/27/14170" to "EPL 2026",
        "$mainUrl/list/formula-1/17262" to "Formula 1",
        "$mainUrl/list/laliga-2026-27/17236" to "LaLiga 2026-27",
        "$mainUrl/list/india-vs-west-indies/12651" to "India vs West Indies T20I",
        "$mainUrl/list/movies-from-jiohotstar/hotstar/14277" to "JioHotstar Movies",
        "$mainUrl/list/movies-from-zee5/11654" to "Zee5 Movies",
        "$mainUrl/list/movies-from-apple-tv/11630" to "Apple TV Movies",
        "$mainUrl/list/telugu-new-releases/aha/73278" to "Aha Movies",
        "$mainUrl/list/chaupal-movies/chaupal/74900" to "Chaupal Movies",
        "$mainUrl/list/latest-movies/71355" to "Latest Hindi Movies",
        "$mainUrl/list/hollywood-action-movies/72061" to "Latest English Movies",
        "$mainUrl/list/top-originals/74043" to "Latest Originals"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val doc = app.get(request.data).document

        if (request.data.trimEnd('/') == mainUrl) {
            val railContainers = doc.select("li.listing-vertical").filterNot { rail ->
                val cls = rail.attr("class")
                cls.contains("rail-16713") || cls.contains("rail-91876")
            }

            val homeList = railContainers.mapNotNull { rail ->
                val railTitle = rail.selectFirst("h2 .rail-title-block span, h2")?.text()?.trim()
                    ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null

                val items = rail.select("a.listing-block[href*='/watch/']")
                    .mapNotNull { it.toSearchResponse() }
                    .distinctBy { it.url }

                if (items.isEmpty()) return@mapNotNull null

                val isLandscape = rail.selectFirst("ul.listing-horizontal")?.hasClass("listing-landscape") == true
                HomePageList(
                    name = railTitle,
                    list = items,
                    isHorizontalImages = isLandscape
                )
            }
            return newHomePageResponse(homeList, hasNext = false)
        }

        val rawItems = doc.select("a.listing-block[href*='/watch/'], a[href*='/watch/']")
            .mapNotNull { it.toSearchResponse() }
            .distinctBy { it.url }

        // Filter results when a language-specific Bigg Boss row is requested
        val matchedLang = biggBossLanguages.firstOrNull { langName ->
            request.name.equals("Bigg Boss - $langName", ignoreCase = true)
        }
        val items = if (matchedLang != null) {
            val filtered = rawItems.filter { item ->
                item.name.contains("bigg boss", ignoreCase = true) &&
                    item.name.contains(matchedLang, ignoreCase = true)
            }
            filtered.ifEmpty { rawItems }
        } else {
            rawItems
        }

        val isLandscape = doc.selectFirst("ul.listing-horizontal")?.hasClass("listing-landscape") == true ||
            request.data.contains("/sports") ||
            request.data.contains("/live-matches") ||
            request.data.contains("/live-news") ||
            request.data.contains("/categories/cricket") ||
            request.data.contains("/categories/football") ||
            request.data.contains("/categories/formula-1")

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = items,
                isHorizontalImages = isLandscape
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
        val searchUrl = "$mainUrl/search?q=${query.encodeUri()}"
        val doc = app.get(searchUrl).document
        return doc.select("a[href*='/watch/']")
            .mapNotNull { it.toSearchResponse() }
            .distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val fullUrl = fixUrl(url)
        val doc = app.get(fullUrl).document

        val title = doc.selectFirst("h1.heading-title, h1")?.text()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("meta[property='og:title']")?.attr("content")
                ?.removePrefix("Watch ")?.substringBefore(" Online")?.trim()
            ?: slugToTitle(fullUrl).ifEmpty { name }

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

            newEpisode(fullUrl) {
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
            newTvSeriesLoadResponse(title, fullUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(title, fullUrl, TvType.Movie, fullUrl) {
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
        // Requires authenticated session/subscription & partner/DRM flow
        return false
    }
}

