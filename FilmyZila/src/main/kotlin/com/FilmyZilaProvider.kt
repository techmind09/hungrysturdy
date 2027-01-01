package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URI
import java.net.URLEncoder
import java.util.Collections
import org.jsoup.nodes.Document
import org.jsoup.select.Elements

class FilmyZilaProvider : MainAPI() {
    override var mainUrl = "https://filmizila.pro"
    override var name = "FilmyZilla"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Anime
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Trending & Latest",
        "$mainUrl/bollywood-hindi-movies/" to "Bollywood Hindi Movies",
        "$mainUrl/south-hindi-dubbed-movie/" to "South Hindi Dubbed Movie",
        "$mainUrl/hollywood-hindi-movies/" to "Hollywood Hindi Movies",
        "$mainUrl/web-series/" to "Web Series",
        "$mainUrl/hq-dubbed-movies-uncut/" to "HQ Dubbed Movies UnCut",
        "$mainUrl/hq-hindi-dub-movie-with-ads/" to "HQ Hindi Dub Movie With ads",
        "$mainUrl/imdb-top-movies/" to "IMDb Top Movies",
        "$mainUrl/japanese-anime/" to "Japanese Anime",
        "$mainUrl/marvel-hollywood-movies/" to "Marvel Hollywood Movies",
        "$mainUrl/punjabi-movies/" to "Punjabi Movies",
        "$mainUrl/animation-movies/" to "Animation Movies",
        "$mainUrl/movies/" to "Movies",
        "$mainUrl/treding-movies/" to "Trending Movies"
    )

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9,hi;q=0.8"
    )

    private fun resolveAgainst(base: String, raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return runCatching {
            val baseUri = URI(if (base.startsWith("http")) base else "https://$base")
            baseUri.resolve(trimmed).toString()
        }.getOrElse { fixUrl(trimmed) }
    }

    private fun stripBracketedBlocks(text: String, openCh: Char, closeCh: Char): String {
        val sb = StringBuilder(text.length)
        var depth = 0
        for (ch in text) {
            when (ch) {
                openCh -> {
                    depth++
                    sb.append(' ')
                }
                closeCh -> {
                    if (depth > 0) depth--
                    sb.append(' ')
                }
                else -> if (depth == 0) sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun collapseSpaces(text: String): String {
        val sb = StringBuilder(text.length)
        var prevSpace = false
        for (ch in text.trim()) {
            if (ch.isWhitespace()) {
                if (!prevSpace) {
                    sb.append(' ')
                    prevSpace = true
                }
            } else {
                sb.append(ch)
                prevSpace = false
            }
        }
        return sb.toString()
    }

    private fun cleanTitle(raw: String): String {
        val noSquare = stripBracketedBlocks(raw, '[', ']')
        val noCurly = stripBracketedBlocks(noSquare, '{', '}')
        return collapseSpaces(noCurly)
    }

    private fun extractYear(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        var i = 0
        while (i + 3 < text.length) {
            if (text[i].isDigit() && text[i + 1].isDigit() && text[i + 2].isDigit() && text[i + 3].isDigit()) {
                val boundaryBefore = i == 0 || !text[i - 1].isDigit()
                val boundaryAfter = i + 4 == text.length || !text[i + 4].isDigit()
                if (boundaryBefore && boundaryAfter) {
                    val year = text.substring(i, i + 4).toIntOrNull()
                    if (year != null && year in 1900..2099) return year
                }
            }
            i++
        }
        return null
    }

    private fun parseDurationMinutes(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val lower = text.lowercase()
        var hours = 0
        var mins = 0

        val hIdx = lower.indexOf('h')
        if (hIdx > 0) {
            val start = (hIdx - 2).coerceAtLeast(0)
            hours = lower.substring(start, hIdx).filter { it.isDigit() }.toIntOrNull() ?: 0
        }

        val mIdx = lower.indexOf('m')
        if (mIdx > 0) {
            val start = (mIdx - 2).coerceAtLeast(0)
            mins = lower.substring(start, mIdx).filter { it.isDigit() }.toIntOrNull() ?: 0
        }

        val total = hours * 60 + mins
        return if (total > 0) total else null
    }

    private fun inferTvType(title: String, category: String): TvType {
        val combined = "$title $category".lowercase()
        return when {
            "anime" in combined -> TvType.Anime
            "web series" in combined || "s0" in combined || "episode" in combined -> TvType.TvSeries
            else -> TvType.Movie
        }
    }

    private fun parseRowElements(rows: Elements): List<SearchResponse> {
        return rows.mapNotNull { row ->
            val linkEl = row.selectFirst("a.fz-title-link, a.fz-poster-link, a[href]") ?: return@mapNotNull null
            val href = resolveAgainst(mainUrl, linkEl.attr("href")) ?: return@mapNotNull null
            val titleRaw = row.selectFirst("div.fz-title")?.text()?.trim()
                ?: row.selectFirst("img.fz-poster")?.attr("alt")?.trim()
                ?: linkEl.text().trim()
            if (titleRaw.isBlank()) return@mapNotNull null

            val poster = resolveAgainst(mainUrl, row.selectFirst("img.fz-poster")?.attr("src"))
            val category = row.selectFirst("div.fz-category")?.text()?.trim().orEmpty()
            val type = inferTvType(titleRaw, category)
            val year = extractYear(titleRaw)

            if (type == TvType.TvSeries || type == TvType.Anime) {
                newTvSeriesSearchResponse(cleanTitle(titleRaw), href, type) {
                    this.posterUrl = poster
                    this.year = year
                }
            } else {
                newMovieSearchResponse(cleanTitle(titleRaw), href, type) {
                    this.posterUrl = poster
                    this.year = year
                }
            }
        }.distinctBy { it.url }
    }

    private fun parseRows(doc: Document): List<SearchResponse> =
        parseRowElements(doc.select("div.fz-movie-row"))

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val targetUrl = if (page <= 1) {
            request.data
        } else {
            val base = request.data.trimEnd('/')
            "$base/page/$page/"
        }

        val doc = app.get(targetUrl, headers = defaultHeaders, referer = mainUrl).document
        val items = parseRows(doc)
        val hasNext = doc.selectFirst("div.fz-pagination a[href*='/page/']") != null

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, items)),
            hasNext = hasNext
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val candidates = listOf(
            "$mainUrl/index.php?do=search&subaction=search&story=$encoded",
            "$mainUrl/?do=search&subaction=search&story=$encoded"
        )

        for (url in candidates) {
            val res = runCatching {
                app.get(url, headers = defaultHeaders, referer = mainUrl).document
            }.getOrNull() ?: continue
            val parsed = parseRows(res)
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun fieldValue(doc: Document, label: String): String? {
        return doc.select("section.fz-classic-info .fz-classic-line").firstOrNull { el ->
            el.selectFirst("strong")?.text()?.contains(label, ignoreCase = true) == true
        }?.selectFirst("span")?.text()?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun looksLikeSeries(title: String, category: String = ""): Boolean {
        val lower = "$title $category".lowercase()
        if ("web series" in lower || "episode" in lower) return true
        val idx = lower.indexOf("s0")
        return idx >= 0 && idx + 2 < lower.length && lower[idx + 2].isDigit()
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, headers = defaultHeaders, referer = mainUrl).document

        val rawHeading = doc.selectFirst("div.head h1, h1#movie-heading, section.fz-classic-info .fz-classic-line:contains(Name:) span")
            ?.text()?.trim() ?: "Unknown"
        val nameField = fieldValue(doc, "Name") ?: rawHeading
        val title = cleanTitle(nameField)

        val poster = resolveAgainst(
            mainUrl,
            doc.selectFirst("section.fz-classic-info .fz-classic-poster img")?.attr("src")
                ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
        )
        val plot = fieldValue(doc, "Description")
            ?: doc.selectFirst("meta[name=description]")?.attr("content")?.trim()
        val genreText = fieldValue(doc, "Genre")
        val tags = genreText
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
        val duration = parseDurationMinutes(fieldValue(doc, "Duration"))
        val year = extractYear(fieldValue(doc, "Release Date") ?: nameField)
        val actors = fieldValue(doc, "Starcast")
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.map { ActorData(Actor(it)) }

        val qualityLinks = doc.select("div.download-area .dlink a[href]")
            .mapNotNull { resolveAgainst(mainUrl, it.attr("href")) }
            .distinct()

        val recommendations = parseRowElements(doc.select("div.fz-movie-row"))
        val inferredType = inferTvType(title, genreText.orEmpty())

        return if (looksLikeSeries(title, genreText.orEmpty()) || inferredType == TvType.Anime) {
            val tvType = if (inferredType == TvType.Anime) TvType.Anime else TvType.TvSeries
            newTvSeriesLoadResponse(title, url, tvType, emptyList()) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.duration = duration
                this.year = year
                this.actors = actors
                this.recommendations = recommendations
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, qualityLinks.ifEmpty { listOf(url) }) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.duration = duration
                this.year = year
                this.actors = actors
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
        val candidates = data.split("|", ",", "\n")
            .map { it.trim() }
            .filter { it.startsWith("http") }
            .distinct()

        if (candidates.isEmpty()) return false

        val collected = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val extractor = FilesDlExtractor()

        candidates.amap { link ->
            runCatching {
                val lower = link.lowercase()
                if ("/cloud/" in lower || "files-dl" in lower || "filesdl" in lower) {
                    extractor.getUrl(link, mainUrl, subtitleCallback) { collected.add(it) }
                } else {
                    loadExtractor(link, mainUrl, subtitleCallback) { collected.add(it) }
                }
            }
        }

        val unique = collected.distinctBy { it.url }
        unique.forEach { callback(it) }
        return unique.isNotEmpty()
    }
}

