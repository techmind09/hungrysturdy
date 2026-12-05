package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URLDecoder
import org.jsoup.nodes.Element

class HDMovieWorldProvider : MainAPI() {
    override var mainUrl = "https://hdmovieworld.pro"
    override var name = "HDMovieWorld"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama
    )

    override val mainPage = mainPageOf(
        "$mainUrl/?sort=latest&type=all" to "Latest",
        "$mainUrl/webseries" to "Web Series",
        "$mainUrl/dual-audio-movies" to "Dual Audio",
        "$mainUrl/bollywood-movies" to "Bollywood",
        "$mainUrl/hollywood-movies" to "Hollywood Dubbed",
        "$mainUrl/300mb-movies" to "300MB Movies"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = if (page <= 1) {
            request.data
        } else {
            val sep = if (request.data.contains("?")) "&" else "?"
            "${request.data}${sep}page=$page"
        }

        val doc = app.get(url).document
        val items = doc.select(".movie-grid > article").mapNotNull { it.toSearchResult() }
        val hasNext = doc.selectFirst(".pagination a[rel=next]") != null

        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/search?q=${query.trim().replace(" ", "+")}"
        val doc = app.get(searchUrl).document
        return doc.select(".movie-grid > article").mapNotNull { it.toSearchResult() }
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val anchor = selectFirst("a[href]") ?: return null
        val href = fixUrl(anchor.attr("href"))

        val rawTitle = selectFirst(".movie-title")?.text()?.trim()
            ?: anchor.attr("title").trim()
        if (rawTitle.isBlank()) return null

        val cleanTitle = cleanReleaseTitle(rawTitle)

        val poster = selectFirst(".movie-poster-container img")?.let { img ->
            img.attr("data-src").ifBlank { img.attr("src") }
        }?.let { fixUrl(it) }

        val year = selectFirst("meta[itemprop=dateCreated]")?.attr("content")?.toIntOrNull()
        val rating = selectFirst(".rating-badge")?.text()
            ?.replace("⭐", "")
            ?.substringBefore("/")
            ?.trim()
            ?.toRatingInt()

        val itemType = attr("itemtype")
        val badgeText = selectFirst(".content-type-badge")?.text().orEmpty()
        val isSeries = itemType.contains("TVSeries", ignoreCase = true) ||
            href.contains("/webseries/", ignoreCase = true) ||
            badgeText.contains("SERIES", ignoreCase = true)

        return if (isSeries) {
            newTvSeriesSearchResponse(cleanTitle, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
                this.score = rating?.let { Score.from10(it / 10.0) }
            }
        } else {
            newMovieSearchResponse(cleanTitle, href, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                this.score = rating?.let { Score.from10(it / 10.0) }
            }
        }
    }

    private fun decodeTargetUrl(rawHref: String): String {
        val fixed = fixUrl(rawHref)
        val urlParam = Regex("""[?&]url=([^&]+)""").find(fixed)?.groupValues?.getOrNull(1)
            ?: return fixed

        var decoded = urlParam
        repeat(3) {
            val next = try {
                URLDecoder.decode(decoded, "UTF-8")
            } catch (_: Exception) {
                decoded
            }
            if (next == decoded) return@repeat
            decoded = next
        }
        return decoded
    }

    private fun extractQualityLabel(rawHref: String, fallbackText: String): String {
        val fixed = fixUrl(rawHref)
        val qParam = Regex("""[?&]quality=([^&]+)""").find(fixed)?.groupValues?.getOrNull(1)
        val decodedQ = qParam?.let {
            try {
                URLDecoder.decode(URLDecoder.decode(it, "UTF-8"), "UTF-8")
            } catch (_: Exception) {
                it
            }
        }?.replace("+", " ")?.trim()

        return if (!decodedQ.isNullOrBlank()) decodedQ else fallbackText.trim()
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document

        val rawTitle = doc.selectFirst("h1, .movie-title, meta[property=og:title]")?.let { el ->
            if (el.tagName() == "meta") el.attr("content") else el.text()
        }?.trim().orEmpty().ifBlank { doc.title() }

        val cleanTitle = cleanReleaseTitle(rawTitle)

        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }
            ?: doc.selectFirst(".movie-poster-container img, img[itemprop=image]")?.attr("src")
                ?.let { fixUrl(it) }

        val plot = doc.selectFirst("meta[itemprop=description]")?.attr("content")?.trim()
            ?: doc.selectFirst(".synopsis, .plot, .description, main p")?.text()?.trim()

        val tags = doc.select(".genre-badge, .season-badge, a[href*='genre=']")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val isSeriesPage = url.contains("/webseries/", ignoreCase = true) ||
            doc.selectFirst("[itemtype*=TVSeries]") != null ||
            rawTitle.contains(Regex("""(?i)\b(season|s\d+|episode|ep\s*\d+)\b"""))

        if (!isSeriesPage) {
            return newMovieLoadResponse(cleanTitle, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
            }
        }

        val episodes = mutableListOf<Episode>()
        val root = doc.selectFirst("main") ?: doc.body()

        // 1. Series page par direct .pack-clean-title ya episode links hon toh nikaalo
        collectPackEpisodes(root, basePageUrl = url, defaultSeason = 1, out = episodes)

        // 2. /download-prepare ya pack links (hubdrive.blog/packs/...) nikaalo
        val packLinks = root.select("a[href]").mapNotNull { a ->
            val rawHref = a.attr("href").trim()
            if (rawHref.isBlank() || rawHref.startsWith("#")) return@mapNotNull null

            val isPrepareOrPack = rawHref.contains("/download-prepare", ignoreCase = true) ||
                a.hasClass("quality-option") ||
                rawHref.contains("hubdrive", ignoreCase = true) ||
                rawHref.contains("hubcloud", ignoreCase = true) ||
                a.text().contains("PACK", ignoreCase = true) ||
                a.text().contains("EP", ignoreCase = true)

            if (!isPrepareOrPack) return@mapNotNull null

            val targetUrl = decodeTargetUrl(rawHref)
            val label = extractQualityLabel(rawHref, a.text())
            if (targetUrl.isBlank() || targetUrl == url) return@mapNotNull null
            targetUrl to label
        }.distinctBy { it.first }

        for ((packUrl, label) in packLinks) {
            val seasonNo = Regex("""(?i)(?:season|s)\s*0?(\d{1,2})""")
                .find(label)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1

            if (packUrl.contains("hubdrive", ignoreCase = true) || packUrl.contains("/packs/", ignoreCase = true)) {
                try {
                    val packDoc = app.get(packUrl, referer = mainUrl).document
                    val beforeSize = episodes.size
                    collectPackEpisodes(
                        root = packDoc.body(),
                        basePageUrl = packUrl,
                        defaultSeason = seasonNo,
                        out = episodes
                    )

                    if (episodes.size == beforeSize) {
                        val epNo = episodes.size + 1
                        episodes.add(
                            newEpisode(packUrl) {
                                this.name = "$label — Episode $epNo".trim()
                                this.season = seasonNo
                                this.episode = epNo
                            }
                        )
                    }
                } catch (_: Exception) {
                    val epNo = episodes.size + 1
                    episodes.add(
                        newEpisode(packUrl) {
                            this.name = label.ifBlank { "Episode $epNo" }
                            this.season = seasonNo
                            this.episode = epNo
                        }
                    )
                }
            } else {
                val epNo = episodes.size + 1
                episodes.add(
                    newEpisode(packUrl) {
                        this.name = label.ifBlank { "Pack $epNo" }
                        this.season = seasonNo
                        this.episode = epNo
                    }
                )
            }
        }

        val finalEpisodes = episodes
            .distinctBy { "${it.season ?: 1}-${it.episode ?: 0}-${it.data}" }
            .sortedWith(compareBy({ it.season ?: 1 }, { it.episode ?: 0 }))

        return newTvSeriesLoadResponse(cleanTitle, url, TvType.TvSeries, finalEpisodes) {
            this.posterUrl = poster
            this.plot = plot
            this.tags = tags
        }
    }

    private fun collectPackEpisodes(
        root: Element,
        basePageUrl: String,
        defaultSeason: Int,
        out: MutableList<Episode>
    ) {
        val epRegex = Regex("""(?i)s(\d{1,2})e(\d{1,3})""")

        // Pattern A: .pack-clean-title ke saath associated download link (.manual-download-btn ya sibling/parent anchor)
        val cleanTitles = root.select(".pack-clean-title")
        for (titleEl in cleanTitles) {
            val cleanFileName = titleEl.text().trim()
            if (cleanFileName.isBlank()) continue

            val container = titleEl.parents().firstOrNull { p ->
                p.selectFirst("a.manual-download-btn, a[href*='thedailysamachar'], a[href*='hubcloud'], a[href*='hubdrive']") != null
            } ?: titleEl.parent()

            val btnHref = container?.selectFirst("a.manual-download-btn, a[href*='thedailysamachar'], a[href*='hubcloud'], a[href*='hubdrive'], a[href]")
                ?.attr("href")
                ?.trim()
                .orEmpty()

            if (btnHref.isBlank() || btnHref.startsWith("#")) continue

            val resolvedHref = resolveRelative(basePageUrl, decodeTargetUrl(btnHref))
            val match = epRegex.find(cleanFileName) ?: epRegex.find(resolvedHref)

            val seasonNo = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: defaultSeason
            val epNo = match?.groupValues?.getOrNull(2)?.toIntOrNull()
                ?: Regex("""(?i)(?:\b(?:ep(?:isode)?|e)\s*0?(\d{1,3})\b)""")
                    .find(cleanFileName)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: (out.size + 1)

            val resTag = Regex("""(?i)\b(480p|720p|1080p|2160p|4k)\b""")
                .find(cleanFileName)?.value?.let { " [$it]" }.orEmpty()

            out.add(
                newEpisode(resolvedHref) {
                    this.name = "Episode $epNo$resTag"
                    this.season = seasonNo
                    this.episode = epNo
                }
            )
        }

        // Pattern B: Agar .pack-clean-title nahi mila toh direct episode links scan karein
        if (out.isEmpty()) {
            var currentSeason = defaultSeason
            root.select("h1, h2, h3, h4, p, div, tr, li, a").forEach { el ->
                val text = el.text().trim()
                val sMatch = Regex("""(?i)\b(?:season|s)\s*0?(\d{1,2})\b""").find(text)
                if (sMatch != null && !text.contains(Regex("""(?i)\b(?:e|ep|episode)\s*0?\d{1,2}\b"""))) {
                    sMatch.groupValues.getOrNull(1)?.toIntOrNull()?.let { currentSeason = it }
                }

                if (el.tagName() == "a") {
                    val rawHref = el.attr("href").trim()
                    if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) {
                        return@forEach
                    }
                    val href = resolveRelative(basePageUrl, decodeTargetUrl(rawHref))
                    val m = epRegex.find(text) ?: epRegex.find(href)
                    if (m != null) {
                        val sNo = m.groupValues.getOrNull(1)?.toIntOrNull() ?: currentSeason
                        val epNo = m.groupValues.getOrNull(2)?.toIntOrNull() ?: (out.size + 1)
                        out.add(
                            newEpisode(href) {
                                this.name = text.ifBlank { "Episode $epNo" }
                                this.season = sNo
                                this.episode = epNo
                            }
                        )
                    }
                }
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var currentUrl = decodeTargetUrl(data)
        val visited = mutableSetOf<String>()

        repeat(5) {
            if (currentUrl.isBlank() || !visited.add(currentUrl)) return@repeat
            loadExtractor(currentUrl, mainUrl, subtitleCallback, callback)

            try {
                val resp = app.get(currentUrl, referer = mainUrl)
                val finalUrl = resp.url
                if (finalUrl.isNotBlank() && finalUrl != currentUrl && visited.add(finalUrl)) {
                    loadExtractor(finalUrl, currentUrl, subtitleCallback, callback)
                }

                val doc = resp.document
                val candidateLinks = doc.select("a[href], iframe[src]")
                    .mapNotNull { el ->
                        val raw = el.attr("href").ifBlank { el.attr("src") }.trim()
                        if (raw.isBlank() || raw.startsWith("#")) return@mapNotNull null
                        resolveRelative(finalUrl.ifBlank { currentUrl }, decodeTargetUrl(raw))
                    }
                    .distinct()

                for (link in candidateLinks) {
                    loadExtractor(link, finalUrl.ifBlank { currentUrl }, subtitleCallback, callback)
                }

                // Agar /MLUppQ/2 -> /MLUppQ/3 jaisa next step link hai toh agla step follow karo
                val nextStep = candidateLinks.firstOrNull { l ->
                    l.contains(Regex("""/[A-Za-z0-9_-]+/(2|3)$""")) ||
                        l.contains("thedailysamachar", ignoreCase = true)
                }
                if (nextStep != null && !visited.contains(nextStep)) {
                    currentUrl = nextStep
                } else {
                    return@repeat
                }
            } catch (_: Exception) {
                return@repeat
            }
        }

        return true
    }

    private fun resolveRelative(base: String, target: String): String {
        if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
            return target
        }
        val baseUri = try {
            java.net.URI(base)
        } catch (_: Exception) {
            null
        }
        return if (baseUri != null) {
            try {
                baseUri.resolve(target).toString()
            } catch (_: Exception) {
                fixUrl(target)
            }
        } else {
            fixUrl(target)
        }
    }

    private fun cleanReleaseTitle(raw: String): String {
        return raw
            .replace(Regex("""(?i)^download\s+"""), "")
            .replace(Regex("""(?i)\b(full\s+movie|complete|dual\s+audio.*|hindi.*|480p.*|720p.*|1080p.*|web-dl.*|bluray.*|hdtc.*)"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .ifBlank { raw }
    }
}

