package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URI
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

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    private val defaultCookies = mapOf(
        "_ga" to "GA1.1.1207315733.1796399968"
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

        val doc = app.get(url, headers = defaultHeaders, cookies = defaultCookies).document
        val items = doc.select(".movie-grid > article").mapNotNull { it.toSearchResult() }
        val hasNext = doc.selectFirst(".pagination a[rel=next]") != null

        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/search?q=${query.trim().replace(" ", "+")}"
        val doc = app.get(searchUrl, headers = defaultHeaders, cookies = defaultCookies).document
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
        val ratingNum = selectFirst(".rating-badge")?.text()
            ?.replace("⭐", "")
            ?.substringBefore("/")
            ?.trim()
            ?.toDoubleOrNull()

        val itemType = attr("itemtype")
        val badgeText = selectFirst(".content-type-badge")?.text().orEmpty()
        val isSeries = itemType.contains("TVSeries", ignoreCase = true) ||
            href.contains("/webseries/", ignoreCase = true) ||
            badgeText.contains("SERIES", ignoreCase = true)

        return if (isSeries) {
            newTvSeriesSearchResponse(cleanTitle, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
                this.score = ratingNum?.let { Score.from10(it) }
            }
        } else {
            newMovieSearchResponse(cleanTitle, href, TvType.Movie) {
                this.posterUrl = poster
                this.year = year
                this.score = ratingNum?.let { Score.from10(it) }
            }
        }
    }

    private fun decodeTargetUrl(rawHref: String): String {
        val fixed = fixUrl(rawHref.replace("&amp;", "&").trim())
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
        return decoded.replace("&amp;", "&").trim()
    }

    private fun extractQualityLabel(rawHref: String, fallbackText: String): String {
        val fixed = fixUrl(rawHref.replace("&amp;", "&").trim())
        val qParam = Regex("""[?&]quality=([^&]+)""").find(fixed)?.groupValues?.getOrNull(1)
        val decodedQ = qParam?.let {
            try {
                URLDecoder.decode(URLDecoder.decode(it, "UTF-8"), "UTF-8")
            } catch (_: Exception) {
                it
            }
        }?.replace("+", " ")?.trim()

        return if (!decodedQ.isNullOrBlank()) decodedQ else fallbackText.replace(Regex("""\s+"""), " ").trim()
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, headers = defaultHeaders, cookies = defaultCookies).document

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

        // Sirf download / pack / episode buttons ya links nikaalein (recommended/other cards ignore karein)
        val downloadSection = doc.selectFirst("#downloadSection, .download-section, .quality-list, .downloads") ?: root
        val packLinks = downloadSection.select("a[href]").mapNotNull { a ->
            val rawHref = a.attr("href").trim()
            val txt = a.text().replace(Regex("""\s+"""), " ").trim()
            if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) {
                return@mapNotNull null
            }

            val isPackOrDownload = rawHref.contains("/download-prepare", ignoreCase = true) ||
                a.hasClass("quality-option") ||
                a.hasClass("quality-download-btn") ||
                rawHref.contains("hubdrive", ignoreCase = true) ||
                rawHref.contains("hubcloud", ignoreCase = true) ||
                rawHref.contains("thedailysamachar", ignoreCase = true) ||
                txt.contains(Regex("""(?i)\b(pack|ep|episode|download|480p|720p|1080p|2160p|4k)\b"""))

            if (!isPackOrDownload) return@mapNotNull null

            val targetUrl = decodeTargetUrl(rawHref)
            val label = extractQualityLabel(rawHref, txt)
            if (targetUrl.isBlank() || targetUrl == url) return@mapNotNull null
            targetUrl to label
        }.distinctBy { it.first }

        for ((packUrl, label) in packLinks) {
            val seasonNo = Regex("""(?i)(?:season|s)\s*0?(\d{1,2})""")
                .find("$cleanTitle $label")?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1

            if (packUrl.contains("hubdrive", ignoreCase = true) || packUrl.contains("/packs/", ignoreCase = true)) {
                val packEpisodes = mutableListOf<Episode>()
                try {
                    val packDoc = app.get(
                        packUrl,
                        referer = mainUrl,
                        headers = defaultHeaders,
                        cookies = defaultCookies
                    ).document
                    collectEpisodesFromPackDoc(
                        root = packDoc.body(),
                        basePageUrl = packUrl,
                        defaultSeason = seasonNo,
                        qualityHint = label,
                        out = packEpisodes
                    )
                } catch (_: Exception) {
                }

                if (packEpisodes.isNotEmpty()) {
                    episodes.addAll(packEpisodes)
                } else {
                    val epNo = episodes.size + 1
                    episodes.add(
                        newEpisode(packUrl) {
                            this.name = if (label.isNotBlank()) "$label (Ep $epNo)" else "Episode $epNo"
                            this.season = seasonNo
                            this.episode = epNo
                        }
                    )
                }
            } else {
                val epNo = episodes.size + 1
                episodes.add(
                    newEpisode(packUrl) {
                        this.name = if (label.isNotBlank()) label else "Episode $epNo"
                        this.season = seasonNo
                        this.episode = epNo
                    }
                )
            }
        }

        // Agar pack links se kuch nahi mila tabhi series page ke actual episode items dekhein
        if (episodes.isEmpty()) {
            collectEpisodesFromPackDoc(
                root = downloadSection,
                basePageUrl = url,
                defaultSeason = 1,
                qualityHint = "",
                out = episodes
            )
        }

        val finalEpisodes = episodes
            .distinctBy { "${it.season ?: 1}-${it.episode ?: 0}-${it.name}-${it.data}" }
            .sortedWith(compareBy({ it.season ?: 1 }, { it.episode ?: 0 }, { it.name }))

        return newTvSeriesLoadResponse(cleanTitle, url, TvType.TvSeries, finalEpisodes) {
            this.posterUrl = poster
            this.plot = plot
            this.tags = tags
        }
    }

    private fun collectEpisodesFromPackDoc(
        root: Element,
        basePageUrl: String,
        defaultSeason: Int,
        qualityHint: String,
        out: MutableList<Episode>
    ) {
        val seRegex = Regex("""(?i)\bs(\d{1,2})e(\d{1,3})\b""")
        val epOnlyRegex = Regex("""(?i)\b(?:episode|ep|e)[\s._-]*0?(\d{1,3})\b""")

        // Sirf `.pack-clean-title` items parse karein taaki doosri series/recommendations na aayein
        val cleanTitles = root.select(".pack-clean-title")
        if (cleanTitles.isNotEmpty()) {
            for ((idx, titleEl) in cleanTitles.withIndex()) {
                val cleanFileName = titleEl.text().trim()
                if (cleanFileName.isBlank()) continue

                val row = titleEl.parents().firstOrNull { p ->
                    p.hasClass("pack-clean-file") ||
                        p.selectFirst("a.manual-download-btn, a[href*='thedailysamachar'], a[href*='hubcloud'], a[href*='hubdrive']") != null
                } ?: titleEl.parent()

                val btnHref = row?.selectFirst(
                    "a.manual-download-btn, a[href*='thedailysamachar'], a[href*='hubcloud'], a[href*='hubdrive'], a[href]"
                )?.attr("href")?.trim().orEmpty()

                val targetData = if (btnHref.isNotBlank() && !btnHref.startsWith("#")) {
                    resolveRelative(basePageUrl, decodeTargetUrl(btnHref))
                } else {
                    basePageUrl
                }

                val seMatch = seRegex.find(cleanFileName)
                val seasonNo = seMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: defaultSeason
                val epNo = seMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
                    ?: epOnlyRegex.find(cleanFileName)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: (idx + 1)

                val resTag = Regex("""(?i)\b(480p|720p|1080p|2160p|4k)\b""")
                    .find(cleanFileName)?.value
                    ?.let { " [$it]" }
                    ?: qualityHint.takeIf { it.isNotBlank() }?.let { " [$it]" }
                    ?: ""

                out.add(
                    newEpisode(targetData) {
                        this.name = "Episode $epNo$resTag"
                        this.season = seasonNo
                        this.episode = epNo
                    }
                )
            }
            return
        }

        // Fallback: sirf explicit episode anchors (S01E01 / Episode 1)
        root.select("a[href]").forEachIndexed { idx, a ->
            val rawHref = a.attr("href").trim()
            val text = a.text().replace(Regex("""\s+"""), " ").trim()
            if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) {
                return@forEachIndexed
            }
            val seMatch = seRegex.find(text) ?: seRegex.find(rawHref)
            val epMatch = epOnlyRegex.find(text)
            if (seMatch != null || epMatch != null) {
                val sNo = seMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: defaultSeason
                val epNo = seMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
                    ?: epMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: (idx + 1)
                val href = resolveRelative(basePageUrl, decodeTargetUrl(rawHref))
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

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val startUrl = decodeTargetUrl(data)
        if (startUrl.isBlank()) return false

        var emittedAny = false
        val trackedCallback: (ExtractorLink) -> Unit = { link ->
            emittedAny = true
            callback.invoke(link)
        }

        val hdExtractor = HDMovieWorldExtractor()
        val lower = startUrl.lowercase()

        when {
            lower.contains("thedailysamachar") ||
                lower.contains("hubcloud") ||
                lower.contains("hubcdn") ||
                lower.contains("gamerxyt") ||
                lower.contains("hubdrive") -> {
                hdExtractor.getUrl(startUrl, mainUrl, subtitleCallback, trackedCallback)
            }
            else -> {
                loadExtractor(startUrl, mainUrl, subtitleCallback, trackedCallback)
            }
        }

        // Agar pehle step se link emit nahi hua toh page ke andar ke host/next links ko HDMovieWorldExtractor / loadExtractor se try karein
        if (!emittedAny) {
            runCatching {
                val resp = app.get(startUrl, referer = mainUrl, headers = defaultHeaders, cookies = defaultCookies)
                val base = resp.url.ifBlank { startUrl }
                val candidates = resp.document.select("a[href], iframe[src]")
                    .mapNotNull { el ->
                        val raw = el.attr("href").ifBlank { el.attr("src") }.trim()
                        if (raw.isBlank() || raw.startsWith("#") || raw.startsWith("javascript:", true)) {
                            return@mapNotNull null
                        }
                        val resolved = resolveRelative(base, decodeTargetUrl(raw))
                        val l = resolved.lowercase()
                        if (l.contains("directyp.org") ||
                            l.contains("hai8g.com") ||
                            l.contains("aarems.org") ||
                            l.contains("llvpn.com") ||
                            l.contains("t.me/") ||
                            l.contains("telegram")
                        ) {
                            null
                        } else {
                            resolved
                        }
                    }
                    .distinct()

                for (cand in candidates) {
                    if (emittedAny) break
                    val cl = cand.lowercase()
                    if (cl.contains("thedailysamachar") ||
                        cl.contains("hubcloud") ||
                        cl.contains("hubcdn") ||
                        cl.contains("gamerxyt") ||
                        cl.contains("hubdrive")
                    ) {
                        hdExtractor.getUrl(cand, base, subtitleCallback, trackedCallback)
                    } else {
                        loadExtractor(cand, base, subtitleCallback, trackedCallback)
                    }
                }
            }
        }

        return emittedAny
    }

    private fun resolveRelative(base: String, target: String): String {
        val cleaned = target.replace("&amp;", "&").trim()
        if (cleaned.startsWith("http://", true) || cleaned.startsWith("https://", true)) {
            return cleaned
        }
        val baseUri = try {
            URI(base)
        } catch (_: Exception) {
            null
        }
        return if (baseUri != null) {
            try {
                baseUri.resolve(cleaned).toString()
            } catch (_: Exception) {
                fixUrl(cleaned)
            }
        } else {
            fixUrl(cleaned)
        }
    }

    private fun cleanReleaseTitle(raw: String): String {
        return raw
            .replace(Regex("""(?i)^download\s+"""), "")
            .replace(Regex("""(?i)\s+all\s+seasons?\s+in.*$"""), "")
            .replace(Regex("""(?i)\b(full\s+movie|complete|dual\s+audio.*|hindi.*|480p.*|720p.*|1080p.*|2160p.*|web-dl.*|bluray.*|hdtc.*)"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
            .ifBlank { raw }
    }
}

