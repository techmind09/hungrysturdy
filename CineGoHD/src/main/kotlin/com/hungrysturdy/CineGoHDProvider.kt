package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class CineGoHDProvider : MainAPI() {
    override var mainUrl = "https://cinegohd.top"
    override var name = "CineGoHD"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AsianDrama
    )

    override val mainPage = mainPageOf(
        // Main Sections
        "$mainUrl/" to "Trending & Latest",
        "$mainUrl/movies/" to "All Movies",
        "$mainUrl/series/" to "TV & Web Series",
        "$mainUrl/trending/" to "Trending Now",

        // Languages
        "$mainUrl/movies/language/hi/" to "Hindi Movies",
        "$mainUrl/movies/language/en/" to "English Movies",
        "$mainUrl/movies/language/bn/" to "Bangla Movies",
        "$mainUrl/movies/country/IN/language/hi/" to "Bollywood",
        "$mainUrl/movies/country/US/language/en/" to "Hollywood",
        "$mainUrl/movies/country/BD/language/bn/" to "Dhallywood",

        // Genres / Categories
        "$mainUrl/genre/action/" to "Action",
        "$mainUrl/genre/adventure/" to "Adventure",
        "$mainUrl/genre/sci-fi/" to "Sci-Fi",
        "$mainUrl/genre/horror/" to "Horror",
        "$mainUrl/genre/thriller/" to "Thriller",
        "$mainUrl/genre/drama/" to "Drama",
        "$mainUrl/genre/romance/" to "Romance",
        "$mainUrl/genre/animation/" to "Animation",
        "$mainUrl/genre/comedy/" to "Comedy",
        "$mainUrl/genre/crime/" to "Crime",
        "$mainUrl/genre/fantasy/" to "Fantasy",
        "$mainUrl/genre/mystery/" to "Mystery",
        "$mainUrl/genre/history/" to "History",
        "$mainUrl/genre/family/" to "Family",
        "$mainUrl/genre/documentary/" to "Documentary",

        // OTT Platforms
        "$mainUrl/ott/netflix-8/" to "Netflix",
        "$mainUrl/ott/amazon-prime-video-119/" to "Amazon Prime Video",
        "$mainUrl/ott/disney-plus-337/" to "Disney Plus",
        "$mainUrl/ott/hbo-max-1899/" to "HBO Max",
        "$mainUrl/ott/apple-tv-350/" to "Apple TV+",
        "$mainUrl/ott/hulu-15/" to "Hulu",
        "$mainUrl/ott/paramount-plus-531/" to "Paramount Plus",
        "$mainUrl/ott/crunchyroll-283/" to "Crunchyroll",
        "$mainUrl/ott/zee5-232/" to "Zee5",
        "$mainUrl/ott/sony-liv-237/" to "Sony Liv",
        "$mainUrl/ott/jiohotstar-2336/" to "JioHotstar",
        "$mainUrl/ott/hoichoi-315/" to "Hoichoi",
        "$mainUrl/ott/peacock-premium-386/" to "Peacock Premium",
        "$mainUrl/ott/mubi-11/" to "MUBI",
        "$mainUrl/ott/rakuten-viki-344/" to "Rakuten Viki",
        "$mainUrl/ott/tubi-tv-73/" to "Tubi TV",
        "$mainUrl/ott/pluto-tv-300/" to "Pluto TV",
        "$mainUrl/ott/discovery-524/" to "Discovery+",
        "$mainUrl/ott/shahid-vip-1715/" to "Shahid VIP",
        "$mainUrl/ott/viu-158/" to "Viu",
        "$mainUrl/ott/iqiyi-581/" to "iQIYI",
        "$mainUrl/ott/aha-532/" to "aha"
    )

    private fun parseScore(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace("★", "")
            .replace("Rating", "", ignoreCase = true)
            .trim()
        return Regex("""\d+(?:\.\d+)?""").find(cleaned)?.value?.toDoubleOrNull()
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = if (page == 1) request.data else "${request.data}page/$page/"
        val document = app.get(url).document

        val items = document.select("a.card, article.card, .cgTrack .card").mapNotNull {
            it.toSearchResult()
        }.distinctBy { it.url }

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = items,
                isHorizontalImages = false
            ),
            hasNext = items.isNotEmpty()
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = if (tagName() == "a") this else selectFirst("a[href]")
        val href = linkEl?.attr("href")?.let { fixUrl(it) } ?: return null

        val title = selectFirst("h3")?.text()?.trim()
            ?: attr("title").trim().ifBlank { null }
            ?: return null

        val posterUrl = selectFirst("img")?.let {
            it.attr("src").ifBlank { it.attr("data-src") }
        }?.let { fixUrlNull(it) }

        val yearText = selectFirst(".c-meta span")?.text()
        val year = Regex("""\b(19|20)\d{2}\b""").find(yearText ?: "")?.value?.toIntOrNull()
        val scoreVal = parseScore(selectFirst(".imdb")?.text())

        val isSeries = href.contains("/series/") ||
                yearText?.contains("Series", ignoreCase = true) == true ||
                yearText?.contains("TV", ignoreCase = true) == true

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
                this.year = year
                score = scoreVal?.let { Score.from10(it) }
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.year = year
                score = scoreVal?.let { Score.from10(it) }
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val url = "$mainUrl/search/?q=${java.net.URLEncoder.encode(query, "UTF-8")}"
        val document = app.get(url).document
        return document.select("a.card, article.card, .title-result").mapNotNull {
            it.toSearchResult()
        }.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document

        val title = document.selectFirst("#mTitle, h1")?.text()?.trim() ?: return null
        val poster = document.selectFirst("#mPoster, .poster img")?.attr("src")?.let { fixUrlNull(it) }
        val backdrop = document.selectFirst("#mBackdrop, .bgimg")?.attr("src")?.let { fixUrlNull(it) }
        val description = document.selectFirst("#mSyn, p.syn")?.text()?.trim()

        val metaText = document.select("#mMeta, .meta-row").text()
        val year = Regex("""\b(19|20)\d{2}\b""").find(metaText)?.value?.toIntOrNull()
        val scoreVal = parseScore(document.selectFirst(".imdb")?.text())

        val isSeries = url.contains("/series/") ||
                document.select("#epBox").isNotEmpty() ||
                metaText.contains("TV Series", ignoreCase = true)

        val recommendations = document.select("#relGrid .card, #relGrid article").mapNotNull {
            it.toSearchResult()
        }

        if (isSeries) {
            val episodes = mutableListOf<Episode>()
            val seriesId = Regex("""/series/(\d+)""").find(url)?.groupValues?.getOrNull(1)

            document.select("#epGrid button[data-ep]").forEach { btn ->
                val epNum = btn.attr("data-ep").toIntOrNull() ?: return@forEach
                val epName = btn.selectFirst("b")?.text()?.trim() ?: "Episode $epNum"
                val epThumb = btn.selectFirst("img")?.attr("src")?.let { fixUrlNull(it) }
                val seasonNum = document.selectFirst("#seasonSelect")?.`val`()?.toIntOrNull() ?: 1
                val epUrl = if (seriesId != null) {
                    "$mainUrl/series/$seriesId/season/$seasonNum/episode/$epNum/"
                } else {
                    url
                }

                episodes.add(
                    newEpisode(epUrl) {
                        this.name = epName
                        this.season = seasonNum
                        this.episode = epNum
                        this.posterUrl = epThumb
                    }
                )
            }

            if (episodes.isEmpty()) {
                episodes.add(
                    newEpisode(url) {
                        this.name = "Watch Series"
                        this.season = 1
                        this.episode = 1
                    }
                )
            }

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = description
                this.year = year
                score = scoreVal?.let { Score.from10(it) }
                this.recommendations = recommendations
            }
        } else {
            return newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = description
                this.year = year
                score = scoreVal?.let { Score.from10(it) }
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
        val document = app.get(data).document

        val servers = linkedMapOf<String, String>()
        document.select("button.cgPick[data-server]").forEach { btn ->
            val key = btn.attr("data-server").trim().lowercase()
            val label = btn.text().trim().ifBlank { key }
            if (key.isNotEmpty()) {
                servers[key] = label
            }
        }

        val iframeSrc = document.selectFirst("iframe[src]")
            ?.attr("src")
            ?.let { fixUrlNull(it) }
            ?.takeIf { !it.contains("about:blank") }

        if (iframeSrc != null) {
            dispatchEmbed(iframeSrc, data, subtitleCallback, callback)
        }

        val imdbId = Regex("""(tt\d{5,})""")
            .find(iframeSrc ?: "")?.groupValues?.getOrNull(1)
            ?: Regex("""(tt\d{5,})""").find(data)?.groupValues?.getOrNull(1)
            ?: Regex("""(tt\d{5,})""").find(document.html())?.groupValues?.getOrNull(1)

        val epMatch = Regex("""/season/(\d+)/episode/(\d+)""").find(data)
        val season = epMatch?.groupValues?.getOrNull(1)
        val episode = epMatch?.groupValues?.getOrNull(2)

        if (imdbId != null) {
            val candidates = mutableListOf<String>()

            if (servers.containsKey("play4u") || iframeSrc?.contains("play4u") == true) {
                val play4uUrl = if (season != null && episode != null) {
                    "https://play4u.org/$imdbId-$season-$episode"
                } else {
                    "https://play4u.org/$imdbId"
                }
                candidates.add(play4uUrl)
            }

            if (servers.containsKey("binge")) {
                val bingeUrl = if (season != null && episode != null) {
                    "$mainUrl/embed/binge/$imdbId/$season/$episode"
                } else {
                    "$mainUrl/embed/binge/$imdbId"
                }
                candidates.add(bingeUrl)
            }

            candidates.distinct().forEach { embedUrl ->
                if (embedUrl != iframeSrc) {
                    dispatchEmbed(embedUrl, "$mainUrl/", subtitleCallback, callback)
                }
            }
        }

        val tmdbMatch = Regex("""/(movie|tv|series)/(\d+)""").find(data)
        if (tmdbMatch != null) {
            val type = if (tmdbMatch.groupValues[1] == "movie") "movie" else "tv"
            val tmdbId = tmdbMatch.groupValues[2]
            val apiUrl = "$mainUrl/wp-json/cinego/v1/availability?type=$type&id=$tmdbId"
            val res = runCatching { app.get(apiUrl, referer = data).text }.getOrDefault("")
            Regex("""https?://[^"'\s\\]+\.(?:m3u8|mp4)[^"'\s\\]*""").findAll(res).forEach { match ->
                val streamUrl = match.value.replace("\\/", "/")
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name Direct",
                        url = streamUrl,
                        type = if (streamUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "$mainUrl/"
                    }
                )
            }
        }

        return true
    }

    private suspend fun dispatchEmbed(
        embedUrl: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (embedUrl.contains("play4u.org", ignoreCase = true)) {
            Play4uExtractor().getUrl(embedUrl, referer, subtitleCallback, callback)
            return
        }

        val loaded = loadExtractor(embedUrl, referer, subtitleCallback, callback)
        if (!loaded) {
            val subDoc = runCatching { app.get(embedUrl, referer = referer).document }.getOrNull()
            val nestedIframe = subDoc?.selectFirst("iframe[src]")?.attr("src")?.let { fixUrlNull(it) }
            if (nestedIframe != null && nestedIframe != embedUrl) {
                dispatchEmbed(nestedIframe, embedUrl, subtitleCallback, callback)
            }
        }
    }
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

