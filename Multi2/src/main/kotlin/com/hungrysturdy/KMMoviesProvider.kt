package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addImdbUrl
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class KMMoviesProvider : MainAPI() {
    override var mainUrl = "https://kmmovies.casa"
    override var name = "KMMovies"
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
        "" to "Recently Added",
        "trending" to "Trending",
        "category/movies" to "Movies",
        "category/tv-series" to "TV Series",
        "category/bollywood" to "Bollywood",
        "category/hollywood" to "Hollywood",
        "category/south" to "South",
        "category/dual-audio" to "Dual Audio",
        "category/kdrama" to "KDrama",
        "category/anime" to "Anime",
        "category/4k" to "4K"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = when {
            request.data.isEmpty() -> if (page == 1) "$mainUrl/" else "$mainUrl/page/$page/"
            else -> if (page == 1) "$mainUrl/${request.data}/" else "$mainUrl/${request.data}/page/$page/"
        }

        val doc = app.get(url).document
        val items = doc.select("div.recent-grid article.movie-card").mapNotNull { it.toSearchResult() }
        val hasNext = doc.selectFirst("nav.pager a.next") != null

        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val doc = app.get("$mainUrl/?s=${query.trim().replace(" ", "+")}").document
        return doc.select("article.movie-card").mapNotNull { it.toSearchResult() }
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val anchor = selectFirst("a[href]") ?: return null
        val href = fixUrl(anchor.attr("href"))
        val title = selectFirst("h3.movie-title")?.text()?.trim()
            ?: attr("aria-label").trim()
        if (title.isBlank()) return null

        val poster = selectFirst("img.poster")?.let {
            it.attr("src").ifBlank { it.attr("data-src") }
        }?.let { fixUrlNull(it) }

        val typeText = selectFirst("div.meta-row span")?.text()?.trim().orEmpty()
        val isSeries = typeText.equals("Series", ignoreCase = true) ||
            selectFirst("div.badge-episodes") != null ||
            Regex("""\bS\d{1,2}\b""", RegexOption.IGNORE_CASE).containsMatchIn(title)

        val qualityText = selectFirst("div.badge-left")?.text()?.trim().orEmpty()
        val quality = getQualityFromString(qualityText)

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.quality = quality
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = poster
                this.quality = quality
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url).document

        val title = doc.selectFirst("h1.hero-title")?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore(" - ")?.trim()
            ?: return null

        val poster = doc.selectFirst("img.hero-poster")?.attr("src")?.let { fixUrlNull(it) }
        val background = doc.selectFirst("meta[property=og:image]")?.attr("content")?.let { fixUrlNull(it) }
            ?: doc.selectFirst("div.hero-backdrop")?.attr("style")
                ?.let { Regex("""url\(['"]?(.*?)['"]?\)""").find(it)?.groupValues?.getOrNull(1) }
                ?.let { fixUrlNull(it) }

        val plot = doc.selectFirst("div.hero-description")?.text()?.trim()

        val ratingText = doc.selectFirst("span.meta-pill.rating-star")?.text()
            ?.replace("★", "")?.trim()

        val year = doc.selectFirst("div.about-meta-box a[href*=/year/]")?.text()
            ?.let { Regex("""\b(19|20)\d{2}\b""").find(it)?.value?.toIntOrNull() }
            ?: doc.select("div.hero-meta-row span.meta-pill")
                .firstNotNullOfOrNull { Regex("""\b(19|20)\d{2}\b""").find(it.text())?.value?.toIntOrNull() }
            ?: Regex("""\((19|20)\d{2}\)""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val duration = doc.select("div.hero-meta-row span.meta-pill")
            .firstNotNullOfOrNull { parseDurationMinutes(it.text()) }

        val genres = doc.select("div.about-meta-box a[href*=/genre/]")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }

        val actors = doc.select("div.about-cast-list a.about-cast-chip span:last-child")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }

        val imdbUrl = doc.selectFirst("div.hero-actions a[href*=imdb.com]")?.attr("href")

        val recommendations = doc.select("section.related-movies article.movie-card")
            .mapNotNull { it.toSearchResult() }

        val seasonBlocks = doc.select("div.downloads-section div.season-block")
        val aboutType = doc.select("div.about-highlight-pill")
            .firstOrNull { it.selectFirst("span.about-highlight-label")?.text()?.equals("Type", ignoreCase = true) == true }
            ?.selectFirst("span.about-highlight-value")?.text()?.trim().orEmpty()

        val isSeries = seasonBlocks.isNotEmpty() ||
            doc.selectFirst("div.download-category.tv-series") != null ||
            aboutType.equals("Series", ignoreCase = true) ||
            doc.select("nav.breadcrumb a").any { it.attr("href").contains("/tv-series") }

        if (isSeries) {
            val episodes = parseSeriesEpisodes(seasonBlocks, doc)
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = background
                this.year = year
                this.plot = plot
                this.tags = genres
                this.duration = duration
                this.recommendations = recommendations
                this.score = Score.from10(ratingText)
                addActors(actors)
                addImdbUrl(imdbUrl)
            }
        }

        // Movie links
        val rawLinks = mutableListOf<Pair<String, String>>()

        doc.select("div.downloads-section div.download-category").forEach { cat ->
            val catTitle = cat.selectFirst("span.category-title")?.text()?.trim().orEmpty()
            cat.select("div.download-buttons a.dl-btn[href]").forEach { btn ->
                val link = btn.attr("href").trim()
                if (link.isNotBlank() && !link.startsWith("#")) {
                    val res = btn.selectFirst("span.dl-res")?.text()?.trim().orEmpty()
                    val quality = btn.selectFirst("span.dl-quality")?.text()?.trim().orEmpty()
                    val size = btn.selectFirst("span.dl-size")?.text()?.trim().orEmpty()
                    val label = listOf(catTitle, quality.ifBlank { res }, size)
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    rawLinks.add(fixUrl(link) to label)
                }
            }
        }

        if (rawLinks.isEmpty()) {
            doc.select("div.downloads-section a[href], a.dl-btn[href]")
                .forEach { a ->
                    val link = a.attr("href").trim()
                    if (link.isNotBlank() && !link.startsWith("#") && !link.contains("t.me")) {
                        val label = a.text().trim().ifBlank { "Download" }
                        rawLinks.add(fixUrl(link) to label)
                    }
                }
        }

        val encodedData = rawLinks.distinctBy { it.first }
            .joinToString("\n") { "${it.first}|||${it.second}" }

        return newMovieLoadResponse(title, url, TvType.Movie, encodedData) {
            this.posterUrl = poster
            this.backgroundPosterUrl = background
            this.year = year
            this.plot = plot
            this.tags = genres
            this.duration = duration
            this.recommendations = recommendations
            this.score = Score.from10(ratingText)
            addActors(actors)
            addImdbUrl(imdbUrl)
        }
    }

    private suspend fun parseSeriesEpisodes(
        seasonBlocks: List<Element>,
        doc: Document
    ): List<Episode> {
        val allEpisodes = mutableListOf<Episode>()

        val sortedBlocks = seasonBlocks.mapIndexed { idx, block ->
            val titleText = block.selectFirst("span.season-block-title")?.text().orEmpty()
            val seasonNum = Regex("""Season\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(titleText)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: (seasonBlocks.size - idx)
            seasonNum to block
        }.sortedBy { it.first }

        for ((seasonNum, block) in sortedBlocks) {
            val epTabLinks = block.select("div.type-content[data-type^=episodes-] a.dl-btn[href]")
                .mapNotNull { btn ->
                    val href = btn.attr("href").trim().takeIf { it.isNotBlank() && !it.startsWith("#") }
                        ?: return@mapNotNull null
                    val res = btn.selectFirst("span.dl-res")?.text()?.trim().orEmpty()
                    val size = btn.selectFirst("span.dl-size")?.text()?.trim().orEmpty()
                    val label = listOf(res, size).filter { it.isNotBlank() }.joinToString(" • ")
                    fixUrl(href) to label
                }

            val combinedTabLinks = block.select("div.type-content[data-type^=combined-] a.dl-btn[href]")
                .mapNotNull { btn ->
                    val href = btn.attr("href").trim().takeIf { it.isNotBlank() && !it.startsWith("#") }
                        ?: return@mapNotNull null
                    val res = btn.selectFirst("span.dl-res")?.text()?.trim().orEmpty()
                    val size = btn.selectFirst("span.dl-size")?.text()?.trim().orEmpty()
                    val label = listOf("S%02d Combined".format(seasonNum), res, size)
                        .filter { it.isNotBlank() }
                        .joinToString(" • ")
                    fixUrl(href) to label
                }

            // 1. Episode-wise pages (episodes.magiclinks.lol) fetch karo
            val epMap = sortedMapOf<Int, MutableList<Pair<String, String>>>()

            if (epTabLinks.isNotEmpty()) {
                val fetchedLists = epTabLinks.amap { (epPageUrl, qualityLabel) ->
                    runCatching {
                        val epDoc = app.get(epPageUrl, referer = mainUrl).document
                        val found = mutableListOf<Triple<Int, String, String>>()

                        // Primary selector: <div class="ep-row"><span class="ep-name">Episode 1</span><a class="dl-btn" href="...">
                        val epRows = epDoc.select("div.ep-row")
                        if (epRows.isNotEmpty()) {
                            epRows.forEachIndexed { rowIdx, row ->
                                val epName = row.selectFirst("span.ep-name")?.text()?.trim().orEmpty()
                                val epNum = Regex("""(\d+)""").find(epName)?.groupValues?.getOrNull(1)?.toIntOrNull()
                                    ?: (rowIdx + 1)
                                row.select("a.dl-btn[href], a[href]").forEach { a ->
                                    val href = a.attr("href").trim()
                                    if (href.startsWith("http") && !href.contains("t.me")) {
                                        found.add(Triple(epNum, href, qualityLabel))
                                    }
                                }
                            }
                        } else {
                            // Fallback selector agar layout alag ho
                            epDoc.select("a[href]").forEach { a ->
                                val href = a.attr("href").trim()
                                val text = a.text().trim()
                                if (!href.startsWith("http") || href.contains("t.me")) return@forEach

                                val isHostLink = href.contains("skydrop", true) ||
                                    href.contains("kmcloud", true) ||
                                    href.contains("magiclinks", true) ||
                                    href.contains("vikingfile", true) ||
                                    href.contains("gofile", true) ||
                                    href.contains("buzzheavier", true) ||
                                    href.contains("bzzhr.co", true) ||
                                    href.contains("hubcloud", true) ||
                                    href.contains("gdflix", true) ||
                                    href.contains("pixeldrain", true)

                                if (!isHostLink) return@forEach

                                val epNum = Regex("""(?:Episode|Ep\.?|E)\s*0*(\d+)""", RegexOption.IGNORE_CASE)
                                    .find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
                                    ?: Regex("""(?:Episode|Ep\.?|E)\s*0*(\d+)""", RegexOption.IGNORE_CASE)
                                        .find(a.parent()?.text().orEmpty())?.groupValues?.getOrNull(1)?.toIntOrNull()

                                if (epNum != null) {
                                    val label = listOf(qualityLabel, text).filter { it.isNotBlank() }.joinToString(" • ")
                                    found.add(Triple(epNum, href, label))
                                }
                            }
                        }
                        found
                    }.getOrDefault(emptyList())
                }

                fetchedLists.flatten().forEach { (epNum, link, label) ->
                    epMap.getOrPut(epNum) { mutableListOf() }.add(link to label)
                }
            }

            if (epMap.isNotEmpty()) {
                epMap.forEach { (epNum, links) ->
                    val data = links.distinctBy { it.first }
                        .joinToString("\n") { "${it.first}|||${it.second}" }
                    allEpisodes.add(
                        newEpisode(data) {
                            this.name = "Episode $epNum"
                            this.season = seasonNum
                            this.episode = epNum
                        }
                    )
                }
            } else if (combinedTabLinks.isNotEmpty()) {
                val data = combinedTabLinks.distinctBy { it.first }
                    .joinToString("\n") { "${it.first}|||${it.second}" }
                allEpisodes.add(
                    newEpisode(data) {
                        this.name = "Season $seasonNum (Complete / Combined)"
                        this.season = seasonNum
                        this.episode = 1
                    }
                )
            } else if (epTabLinks.isNotEmpty()) {
                val data = epTabLinks.distinctBy { it.first }
                    .joinToString("\n") { "${it.first}|||${it.second}" }
                allEpisodes.add(
                    newEpisode(data) {
                        this.name = "Season $seasonNum Episodes"
                        this.season = seasonNum
                        this.episode = 1
                    }
                )
            }
        }

        if (allEpisodes.isEmpty()) {
            doc.select("div.downloads-section a.dl-btn[href]").forEachIndexed { index, btn ->
                val href = btn.attr("href").trim()
                if (href.isNotBlank() && !href.startsWith("#")) {
                    val label = btn.text().trim().ifBlank { "Episode ${index + 1}" }
                    allEpisodes.add(
                        newEpisode("${fixUrl(href)}|||$label") {
                            this.name = label
                            this.season = 1
                            this.episode = index + 1
                        }
                    )
                }
            }
        }

        return allEpisodes
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val entries = data.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { line ->
                val parts = line.split("|||", limit = 2)
                parts[0] to parts.getOrElse(1) { "" }
            }

        if (entries.isEmpty()) return false

        var foundLinks = false
        val emit: (ExtractorLink) -> Unit = {
            foundLinks = true
            callback(it)
        }

        entries.amap { (link, label) ->
            runCatching {
                when {
                    link.contains("magiclinks", true) -> {
                        KMCloudExtractor().extractMagicLinks(link, mainUrl, label, subtitleCallback, emit)
                    }

                    link.contains("kmcloud", true) ||
                        link.contains("skydrop", true) ||
                        link.contains("skytech", true) ||
                        link.contains("flexplayer", true) -> {
                        KMCloudExtractor().extractWithLabel(link, mainUrl, label, subtitleCallback, emit)
                    }

                    link.contains("send.now", true) ||
                        link.contains("gofile.io", true) ||
                        link.contains("vikingfile.com", true) ||
                        link.contains("buzzheavier.com", true) ||
                        link.contains("bzzhr.co", true) -> {
                        KMCloudExtractor().extractServer(link, mainUrl, label, subtitleCallback, emit)
                    }

                    else -> {
                        if (loadExtractor(link, mainUrl, subtitleCallback, emit)) {
                            foundLinks = true
                        }
                    }
                }
            }
        }

        return foundLinks
    }

    private fun parseDurationMinutes(text: String): Int? {
        val hours = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull()
        val mins = Regex("""(\d+)\s*m""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull()
        if (hours == null && mins == null) return null
        return (hours ?: 0) * 60 + (mins ?: 0)
    }
}

