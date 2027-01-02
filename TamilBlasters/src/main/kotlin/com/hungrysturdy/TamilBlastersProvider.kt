package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.utils.*
import java.net.URLEncoder
import org.jsoup.nodes.Element

class TamilBlastersProvider : MainAPI() {
    override var mainUrl = "https://tamilblasters.business"
    override var name = "TamilBlasters"
    override val hasMainPage = true
    override var lang = "ta"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.AsianDrama
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest Movies",
        "$mainUrl/section/movies/" to "Movies",
        "$mainUrl/section/web-series/" to "Web Series",
        "$mainUrl/section/animes/" to "Animes",
        "$mainUrl/section/asian-dramas/" to "Asian Dramas"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = if (page <= 1) request.data else "${request.data.trimEnd('/')}/page/$page/"
        val doc = app.get(url).document

        val sections = doc.select("section.tb-section")
        val homeLists = mutableListOf<HomePageList>()

        if (request.data.endsWith("/") && sections.isNotEmpty()) {
            for (sec in sections) {
                val heading = sec.selectFirst(".tb-sec-title span:not(.tb-sec-bar)")?.text()?.trim()
                    ?: continue
                val items = sec.select("article.tb-card").mapNotNull { it.toSearchResult() }
                if (items.isNotEmpty()) {
                    homeLists.add(HomePageList(heading, items))
                }
            }
        } else {
            val items = doc.select("article.tb-card").mapNotNull { it.toSearchResult() }
            if (items.isNotEmpty()) {
                homeLists.add(HomePageList(request.name, items))
            }
        }

        return newHomePageResponse(homeLists, hasNext = homeLists.isNotEmpty())
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = selectFirst(".tb-card-poster a[href]")
            ?: selectFirst("h3.tb-card-title a[href]")
            ?: return null
        val href = fixUrl(linkEl.attr("href"))
        val title = linkEl.attr("aria-label").ifBlank {
            selectFirst("h3.tb-card-title")?.text()?.trim().orEmpty()
        }
        if (title.isBlank()) return null

        val posterEl = selectFirst(".tb-card-poster img")
        val posterUrl = posterEl?.attr("src")?.ifBlank {
            posterEl.attr("data-src")
        }

        val quality = selectFirst(".tb-badge-q")?.text()?.trim()
        val rating = selectFirst(".tb-card-rate")?.text()?.trim()?.toDoubleOrNull()
        val metaText = selectFirst(".tb-card-meta")?.text().orEmpty()
        val year = Regex("""\b(19|20)\d{2}\b""").find(metaText)?.value?.toIntOrNull()

        val isSeries = href.contains("/show/") || metaText.contains("Eps", ignoreCase = true)
        val tvType = if (isSeries) TvType.TvSeries else TvType.Movie

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                this.score = rating?.let { Score.from10(it) }
                addQuality(quality.orEmpty())
            }
        } else {
            newMovieSearchResponse(title, href, tvType) {
                this.posterUrl = posterUrl
                this.year = year
                this.score = rating?.let { Score.from10(it) }
                addQuality(quality.orEmpty())
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "$mainUrl/?s=$encoded"
        val doc = app.get(url).document
        return doc.select("article.tb-card").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url).document

        val title = doc.selectFirst("h1.tb-single-h1")?.text()?.trim()
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.substringBefore(" - ")?.trim()
            ?: return null

        val poster = doc.selectFirst(".tb-info-poster img")?.attr("src")
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content")

        val ratingText = doc.selectFirst(".tb-rating-pill")?.text().orEmpty()
        val rating = Regex("""([0-9]+(?:\.[0-9]+)?)""").find(ratingText)?.value?.toDoubleOrNull()

        val metaLines = doc.select(".tb-meta-lines span").text()
        val year = Regex("""\b(19|20)\d{2}\b""").find(metaLines)?.value?.toIntOrNull()
        val duration = parseRuntimeMinutes(metaLines)

        val director = doc.select(".tb-meta-lines span")
            .firstOrNull { it.text().contains("Director:", ignoreCase = true) }
            ?.text()?.substringAfter(":")?.trim()

        val plot = doc.selectFirst(".tb-synopsis")?.text()?.trim()
        val tags = doc.select(".tb-tags .tb-tag").map { it.text().trim() }

        val embedServers = doc.select(".tb-servers .tb-srv-btn[data-embed-url]").mapNotNull { btn ->
            val embedUrl = btn.attr("data-embed-url").trim()
            if (embedUrl.isBlank()) return@mapNotNull null
            val label = btn.text().trim().ifBlank { "Server" }
            "$label|$embedUrl"
        }.distinct()

        val downloadLinks = doc.select(".tb-dl-table tbody tr").mapNotNull { row ->
            val cols = row.select("td")
            if (cols.size < 5) return@mapNotNull null
            val quality = cols[0].text().trim()
            val codec = cols[1].text().trim()
            val size = cols[2].text().trim()
            val audio = cols[3].text().trim()
            val href = cols[4].selectFirst("a[href]")?.attr("href")?.trim().orEmpty()
            if (href.isBlank()) return@mapNotNull null
            val label = listOfNotNull(
                quality.takeIf { it.isNotBlank() },
                audio.takeIf { it.isNotBlank() },
                codec.takeIf { it.isNotBlank() },
                size.takeIf { it.isNotBlank() }
            ).joinToString(" ")
            "DL: $label|$href"
        }

        val combinedData = (embedServers + downloadLinks).joinToString("\n")

        val recommendations = doc.select("section.tb-section article.tb-card")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        val isSeries = url.contains("/show/") || doc.selectFirst(".tb-ep-list") != null
        val actors = listOfNotNull(director).map { Actor(it) }

        return if (isSeries) {
            val episodes = doc.select(".tb-ep-btn").mapIndexed { index, btn ->
                val epTitle = btn.selectFirst(".tb-ep-title")?.text()?.trim() ?: "Episode ${index + 1}"
                val epUrl = btn.attr("data-embed-url").ifBlank { url }
                newEpisode(epUrl) {
                    name = epTitle
                    episode = index + 1
                }
            }
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                score = rating?.let { Score.from10(it) }
                this.recommendations = recommendations
                addActors(actors)
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, combinedData) {
                posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.duration = duration
                score = rating?.let { Score.from10(it) }
                this.recommendations = recommendations
                addActors(actors)
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val entries = data.split("\n").map { it.trim() }.filter { it.isNotBlank() }
        if (entries.isEmpty()) return false

        var foundAny = false

        for (entry in entries) {
            val parts = entry.split("|", limit = 2)
            val label = parts.getOrNull(0)?.trim().orEmpty()
            val targetUrl = parts.getOrNull(1)?.trim().orEmpty()
            if (targetUrl.isBlank()) continue

            if (label.startsWith("DL:")) {
                val cleanName = label.removePrefix("DL:").trim()
                val quality = extractQualityFromLabel(cleanName)
                callback.invoke(
                    newExtractorLink(
                        source = "$name ($cleanName)",
                        name = cleanName,
                        url = targetUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = quality
                        this.referer = "$mainUrl/"
                    }
                )
                foundAny = true
            } else {
                val extractorLoaded = loadExtractor(
                    url = targetUrl,
                    referer = "$mainUrl/",
                    subtitleCallback = subtitleCallback,
                    callback = callback
                )
                if (extractorLoaded) {
                    foundAny = true
                } else {
                    val quality = extractQualityFromLabel(label)
                    callback.invoke(
                        newExtractorLink(
                            source = label.ifBlank { name },
                            name = label.ifBlank { name },
                            url = targetUrl,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.quality = quality
                            this.referer = "$mainUrl/"
                        }
                    )
                    foundAny = true
                }
            }
        }

        return foundAny
    }

    private fun parseRuntimeMinutes(text: String): Int? {
        val hours = Regex("""(\d+)\s*h""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val mins = Regex("""(\d+)\s*m""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val total = hours * 60 + mins
        return if (total > 0) total else null
    }

    private fun extractQualityFromLabel(label: String): Int {
        return when {
            label.contains("2160p", true) || label.contains("4k", true) -> Qualities.P2160.value
            label.contains("1080p", true) -> Qualities.P1080.value
            label.contains("720p", true) -> Qualities.P720.value
            label.contains("480p", true) -> Qualities.P480.value
            else -> Qualities.Unknown.value
        }
    }
}

