package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class HDMovieWorldProvider : MainAPI() {
    override var mainUrl = "https://hdmovieworld.example" // Apni actual base URL yahan rakhein
    override var name = "HDMovieWorld"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest",
        "$mainUrl/category/web-series/" to "Web Series",
        "$mainUrl/category/dual-audio/" to "Dual Audio"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = if (page <= 1) request.data else "${request.data.trimEnd('/')}/page/$page/"
        val doc = app.get(url).document

        val items = doc.select("article, .post, .movie-item, .result-item, .item").mapNotNull { el ->
            val linkEl = el.selectFirst("a[href]") ?: return@mapNotNull null
            val href = fixUrl(linkEl.attr("href"))
            val title = el.selectFirst("h2, h3, .title, .entry-title")?.text()?.trim()
                ?: linkEl.attr("title").trim()
                ?: linkEl.text().trim()
            if (title.isBlank()) return@mapNotNull null

            val poster = el.selectFirst("img")?.let { img ->
                img.attr("data-src").ifBlank { img.attr("src") }
            }?.let { fixUrl(it) }

            val isSeries = title.contains(Regex("""(?i)\b(season|s\d+|episode|ep\s*\d+|series)\b""")) ||
                href.contains(Regex("""(?i)/(series|show|web-series)/"""))

            if (isSeries) {
                newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                    this.posterUrl = poster
                }
            } else {
                newMovieSearchResponse(title, href, TvType.Movie) {
                    this.posterUrl = poster
                }
            }
        }.distinctBy { it.url }

        return newHomePageResponse(request.name, items)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/?s=${query.trim().replace(" ", "+")}"
        val doc = app.get(searchUrl).document

        return doc.select("article, .post, .movie-item, .result-item, .item").mapNotNull { el ->
            val linkEl = el.selectFirst("a[href]") ?: return@mapNotNull null
            val href = fixUrl(linkEl.attr("href"))
            val title = el.selectFirst("h2, h3, .title, .entry-title")?.text()?.trim()
                ?: linkEl.text().trim()
            if (title.isBlank()) return@mapNotNull null

            val poster = el.selectFirst("img")?.let { img ->
                img.attr("data-src").ifBlank { img.attr("src") }
            }?.let { fixUrl(it) }

            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = poster
            }
        }.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document

        val rawTitle = doc.selectFirst("h1, .entry-title, .post-title")?.text()?.trim()
            ?: doc.title().trim()
        val cleanTitle = rawTitle
            .replace(Regex("""(?i)\b(download|watch\s+online|full\s+series|complete|dual\s+audio.*|hindi.*|\[\d+p.*\]|\(\d{4}\))"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .ifBlank { rawTitle }

        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")?.ifBlank { null }
            ?: doc.selectFirst(".poster img, .entry-content img, article img")?.attr("src")
                ?.let { fixUrl(it) }

        val plot = doc.selectFirst(".entry-content p, .plot, .synopsis, .description")?.text()?.trim()

        val tags = doc.select(".genres a, .tags a, .category a, .post-tags a")
            .map { it.text().trim() }
            .filter { it.isNotBlank() }
            .distinct()

        val episodes = mutableListOf<Episode>()
        val contentRoot = doc.selectFirst(".entry-content, .post-body, article, #content") ?: doc.body()

        // 1. Direct episode links / headings / buttons nikaalo
        collectEpisodesFromContainer(contentRoot, defaultSeason = 1, out = episodes)

        // 2. Agar series page par direct episodes nahi mile ya intermediate download/episode links hain,
        //    toh andar ke pages ko scan karke episodes nikaalo
        if (episodes.size <= 1) {
            val candidateSubPages = contentRoot.select("a[href]")
                .mapNotNull { a ->
                    val href = fixUrl(a.attr("href"))
                    val text = a.text().trim()
                    if (href.isBlank() || href == url || href.startsWith("#")) return@mapNotNull null
                    val looksLikeEpPage = text.contains(
                        Regex("""(?i)(episode|ep\s*\d+|season|s\d+|pack|download|watch|links?|batch)""")
                    ) || href.contains(Regex("""(?i)(episode|season|drive|hubcloud|gdflix|link)"""))
                    if (looksLikeEpPage) href to text else null
                }
                .distinctBy { it.first }
                .take(15)

            for ((subUrl, subText) in candidateSubPages) {
                val subSeason = Regex("""(?i)(?:season|s)\s*0?(\d{1,2})""")
                    .find(subText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1

                if (subUrl.contains("hubcloud", ignoreCase = true) ||
                    subUrl.contains("gdflix", ignoreCase = true) ||
                    subUrl.endsWith(".zip", ignoreCase = true) ||
                    subText.contains("PACK", ignoreCase = true)
                ) {
                    // Agar yeh direct host/pack link hai aur alag episodes nahi mile, toh fallback entry
                    if (episodes.isEmpty()) {
                        val epNum = Regex("""(?i)(?:E|Ep(?:isode)?[\s._-]?)\s*0?(\d{1,2})""")
                            .find(subText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
                        episodes.add(
                            newEpisode(subUrl) {
                                this.name = subText.ifBlank { "Episode $epNum" }
                                this.season = subSeason
                                this.episode = epNum
                            }
                        )
                    }
                    continue
                }

                try {
                    val subDoc = app.get(subUrl).document
                    val beforeCount = episodes.size
                    collectEpisodesFromContainer(subDoc, defaultSeason = subSeason, out = episodes)

                    // Agar sub-page mein alag episode labels nahi mile par playable/host links mile
                    if (episodes.size == beforeCount) {
                        val hostLinks = subDoc.select("a[href]").map { it.attr("href") }.filter { link ->
                            link.contains("hubcloud", true) ||
                                link.contains("gdflix", true) ||
                                link.contains("streamtape", true) ||
                                link.contains("filemoon", true) ||
                                link.contains("voe", true)
                        }
                        if (hostLinks.isNotEmpty()) {
                            val epNum = episodes.size + 1
                            episodes.add(
                                newEpisode(subUrl) {
                                    this.name = subText.ifBlank { "Episode $epNum" }
                                    this.season = subSeason
                                    this.episode = epNum
                                }
                            )
                        }
                    }
                } catch (_: Exception) {
                    // Ignore unreachable sub-page
                }
            }
        }

        // Duplicate episode URLs hatayein aur clean list banayein
        val finalEpisodes = episodes
            .distinctBy { "${it.season ?: 1}-${it.episode ?: 0}-${it.data}" }
            .mapIndexed { idx, ep ->
                val epNo = ep.episode ?: (idx + 1)
                val sNo = ep.season ?: 1
                ep.apply {
                    this.season = sNo
                    this.episode = epNo
                    if (this.name.isNullOrBlank()) {
                        this.name = "Episode $epNo"
                    }
                }
            }

        // Agar episodes mil gaye hain toh TvSeries return karo, warna Movie
        return if (finalEpisodes.isNotEmpty()) {
            newTvSeriesLoadResponse(cleanTitle, url, TvType.TvSeries, finalEpisodes) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
            }
        } else {
            newMovieLoadResponse(cleanTitle, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
            }
        }
    }

    private fun collectEpisodesFromContainer(
        root: Element,
        defaultSeason: Int,
        out: MutableList<Episode>
    ) {
        var currentSeason = defaultSeason

        // Season headings track karein agar page par Season 1 / Season 2 headings hon
        root.select("h1, h2, h3, h4, p, div, a").forEach { el ->
            val text = el.text().trim()
            val seasonMatch = Regex("""(?i)\b(?:season|s)\s*0?(\d{1,2})\b""").find(text)
            if (seasonMatch != null && !text.contains(Regex("""(?i)\b(?:e|ep|episode)\s*0?\d{1,2}\b"""))) {
                seasonMatch.groupValues.getOrNull(1)?.toIntOrNull()?.let { s ->
                    currentSeason = s
                }
            }

            if (el.tagName() == "a") {
                val href = fixUrl(el.attr("href"))
                if (href.isBlank() || href.startsWith("#") || href.startsWith("javascript:", true)) return@forEach

                val epMatch = Regex("""(?i)(?:\b(?:ep(?:isode)?|e)\s*0?(\d{1,3})\b|\b0?(\d{1,2})\s*(?:st|nd|rd|th)?\s*episode\b)""")
                    .find(text)
                    ?: Regex("""(?i)[._-]?s(\d{1,2})e(\d{1,3})""").find(href)
                    ?: Regex("""(?i)[._-]?e(\d{1,3})""").find(href)

                if (epMatch != null) {
                    val groups = epMatch.groupValues.drop(1).filter { it.isNotBlank() }
                    val parsedSeason = if (groups.size >= 2) {
                        groups[0].toIntOrNull() ?: currentSeason
                    } else {
                        currentSeason
                    }
                    val parsedEp = groups.lastOrNull()?.toIntOrNull() ?: (out.size + 1)

                    out.add(
                        newEpisode(href) {
                            this.name = text.ifBlank { "Episode $parsedEp" }
                            this.season = parsedSeason
                            this.episode = parsedEp
                        }
                    )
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
        val targetUrl = fixUrl(data)

        // Direct known host extractors call karein
        loadExtractor(targetUrl, mainUrl, subtitleCallback, callback)

        // Agar targetUrl ek intermediate page hai jisme multiple mirror/host links hain
        try {
            val doc = app.get(targetUrl).document
            val links = doc.select("a[href], iframe[src]").mapNotNull { el ->
                val raw = el.attr("href").ifBlank { el.attr("src") }
                if (raw.isBlank()) null else fixUrl(raw)
            }.distinct()

            for (link in links) {
                loadExtractor(link, targetUrl, subtitleCallback, callback)
            }
        } catch (_: Exception) {
            // Ignore if direct URL is already handled by loadExtractor
        }

        return true
    }
}

