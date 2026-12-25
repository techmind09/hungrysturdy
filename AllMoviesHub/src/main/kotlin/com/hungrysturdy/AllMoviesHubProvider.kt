package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.util.Collections
import org.jsoup.nodes.Element

class AllMoviesHubProvider(
    private val context: Context? = null
) : MainAPI() {

    override var mainUrl = activeMirror
    override var name = "AllMoviesHub"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime
    )

    companion object {
        @Volatile
        private var activeMirror: String = AllMoviesHubSettingsDialog.DEFAULT_MIRROR_URL

        private val seenUrls = Collections.synchronizedSet(mutableSetOf<String>())
        private val seenTitles = Collections.synchronizedSet(mutableSetOf<String>())

        fun applySettings(context: Context) {
            activeMirror = AllMoviesHubSettingsDialog.getMirrorUrl(context)
        }

        fun clearCache() {
            seenUrls.clear()
            seenTitles.clear()
        }
    }

    private val defaultHeaders
        get() = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
            "Referer" to "$mainUrl/"
        )

    fun refreshFromPrefs(ctx: Context? = context) {
        if (ctx != null) {
            applySettings(ctx)
        }
        mainUrl = activeMirror
    }

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest Releases",
        "$mainUrl/bollywood-movies/" to "Bollywood Movies",
        "$mainUrl/hollywood-hindi-movies/" to "Hollywood Hindi Dubbed",
        "$mainUrl/south-hindi-dubbed/" to "South Hindi Dubbed",
        "$mainUrl/dual-audio-movies/" to "Dual Audio Movies",
        "$mainUrl/dual-audio-series/" to "Dual Audio Series",
        "$mainUrl/hindi-dubbed-web-series/" to "Hindi Dubbed Web Series",
        "$mainUrl/netflix/" to "Netflix",
        "$mainUrl/amazon-prime/" to "Amazon Prime",
        "$mainUrl/jiohotstar/" to "JioHotstar",
        "$mainUrl/zee5/" to "Zee5",
        "$mainUrl/sonyliv/" to "SonyLIV",
        "$mainUrl/mx-player/" to "MX Player",
        "$mainUrl/480p/" to "480p Movies",
        "$mainUrl/720p/" to "720p Movies",
        "$mainUrl/1080p/" to "1080p Movies",
        "$mainUrl/action/" to "Action",
        "$mainUrl/drama/" to "Drama",
        "$mainUrl/thriller/" to "Thriller",
        "$mainUrl/comedy/" to "Comedy",
        "$mainUrl/romance/" to "Romance",
        "$mainUrl/crime/" to "Crime",
        "$mainUrl/animation-movies/" to "Animation Movies",
        "$mainUrl/chinese-drama-hindi/" to "CDrama Hindi",
        "$mainUrl/korean-drama-hindi/" to "KDrama Hindi"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        refreshFromPrefs()
        if (page <= 1 && request.name == "Latest Releases") {
            clearCache()
        }

        val dedupeEnabled = context?.let { AllMoviesHubSettingsDialog.isDedupePostersEnabled(it) } ?: true
        val base = request.data.trimEnd('/')
        val url = if (page <= 1) "$base/" else "$base/page/$page/"
        val doc = app.get(url, headers = defaultHeaders).document

        val rawElements = doc.select(
            "div.blog-items article.post-item, article.quality-check-post, div.result-item, article.item"
        )

        val localSeenUrls = mutableSetOf<String>()
        val localSeenPosters = mutableSetOf<String>()
        val items = mutableListOf<SearchResponse>()

        for (el in rawElements) {
            val item = el.toSearchResult() ?: continue
            val normalizedUrl = item.url.trim().trimEnd('/').lowercase()
            val normalizedTitle = normalizeDedupKey(item.name)
            val normalizedPoster = item.posterUrl?.trim()?.lowercase().orEmpty()

            if (!localSeenUrls.add(normalizedUrl)) continue

            if (dedupeEnabled) {
                val duplicatePosterInRow = normalizedPoster.isNotBlank() &&
                    !normalizedPoster.endsWith("/favicon.ico") &&
                    !localSeenPosters.add(normalizedPoster)
                val duplicateGlobal = !seenUrls.add(normalizedUrl) ||
                    (normalizedTitle.isNotBlank() && !seenTitles.add(normalizedTitle))

                if (duplicatePosterInRow || duplicateGlobal) continue
            }

            items.add(item)
        }

        val hasNext = doc.select("div.blog-pagination .wp-pagenavi a").any { el ->
            val txt = el.text().trim()
            txt == (page + 1).toString() || txt.contains("Next", ignoreCase = true)
        }

        return newHomePageResponse(
            list = HomePageList(request.name, items),
            hasNext = hasNext
        )
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = selectFirst("h3.entry-title a, h2.entry-title a, a.blog-img, a[href]") ?: return null
        val href = fixUrl(linkEl.attr("href"))
        if (href.isBlank() || href == "$mainUrl/") return null

        val rawTitle = (attr("data-title").ifBlank { linkEl.attr("title") }.ifBlank { linkEl.text() }).trim()
        val cleanTitle = cleanTitle(rawTitle)
        if (cleanTitle.isBlank()) return null

        val imgEl = selectFirst(
            "img.featured-image, .blog-pic-wrap img, img[data-src], img[data-lazy-src], img"
        )
        val rawPoster = imgEl?.let { img ->
            img.attr("data-lazy-src")
                .ifBlank { img.attr("data-src") }
                .ifBlank { img.attr("data-original") }
                .ifBlank { img.attr("src") }
                .ifBlank {
                    img.attr("srcset")
                        .split(",")
                        .firstOrNull()
                        ?.trim()
                        ?.substringBefore(" ")
                        .orEmpty()
                }
        }
        val poster = fixUrlNull(rawPoster)
            ?.takeIf { !it.contains("data:image", ignoreCase = true) && !it.contains("blank.gif", ignoreCase = true) }
            ?: "$mainUrl/favicon.ico"

        val qualityText = (selectFirst(".poster-quality")?.text() ?: rawTitle).uppercase()
        val autoQuality = context?.let { AllMoviesHubSettingsDialog.isAutoQualityEnabled(it) } ?: true
        val quality = if (!autoQuality) null else when {
            qualityText.contains("4K") -> SearchQuality.UHD
            qualityText.contains("IMAX") || qualityText.contains("FHD") || qualityText.contains("1080P") -> SearchQuality.HD
            qualityText.contains("WEB-DL") || qualityText.contains("WEBRIP") -> SearchQuality.WebRip
            qualityText.contains("BLU-RAY") || qualityText.contains("BLURAY") -> SearchQuality.BlueRay
            qualityText.contains("HDTC") -> SearchQuality.HdCam
            qualityText.contains("CAM") -> SearchQuality.CamRip
            else -> null
        }

        val isSeries = isSeriesTitle(rawTitle)
        return if (isSeries) {
            newTvSeriesSearchResponse(cleanTitle, href, TvType.TvSeries) {
                posterUrl = poster
                this.quality = quality
            }
        } else {
            newMovieSearchResponse(cleanTitle, href, TvType.Movie) {
                posterUrl = poster
                this.quality = quality
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        refreshFromPrefs()
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val searchUrl = "$mainUrl/index.php?do=search&subaction=search&titleonly=3&story=$encoded"
        val doc = app.get(searchUrl, headers = defaultHeaders).document

        val results = doc.select("div.blog-items article.post-item, article.quality-check-post")
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url.trim().trimEnd('/').lowercase() }

        if (results.isNotEmpty()) return results

        return doc.select("a[href*='.html']")
            .filter { el ->
                val text = el.text().trim()
                text.contains(query, ignoreCase = true) && text.length > 6
            }
            .distinctBy { fixUrl(it.attr("href")) }
            .map { el ->
                val href = fixUrl(el.attr("href"))
                val title = cleanTitle(el.text().trim())
                val poster = fixUrlNull(el.selectFirst("img")?.attr("data-src") ?: el.selectFirst("img")?.attr("src"))
                if (isSeriesTitle(el.text())) {
                    newTvSeriesSearchResponse(title, href, TvType.TvSeries) { posterUrl = poster }
                } else {
                    newMovieSearchResponse(title, href, TvType.Movie) { posterUrl = poster }
                }
            }
    }

    override suspend fun load(url: String): LoadResponse {
        refreshFromPrefs()
        val fixedUrl = fixUrl(url)
        val doc = app.get(fixedUrl, headers = defaultHeaders).document

        val rawTitle = (
            doc.selectFirst("h1.entry-title")?.text()
                ?: doc.selectFirst("meta[property=og:title]")?.attr("content")
                ?: doc.title()
            ).trim()
        val title = cleanTitle(rawTitle)

        val poster = fixUrlNull(
            doc.selectFirst("meta[property=og:image]")?.attr("content")
                ?: doc.selectFirst(".entry-content img")?.attr("data-src")
                ?: doc.selectFirst(".entry-content img")?.attr("src")
        )

        val synopsis = doc.select(".entry-content div, .entry-content p")
            .firstOrNull { el ->
                val t = el.text().trim()
                t.length > 50 && !t.startsWith("Download ", ignoreCase = true) && !t.contains("IMDb Rating", ignoreCase = true)
            }?.text()?.trim()

        val year = Regex("""\((\d{4})\)""").find(rawTitle)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val ratingText = Regex("""IMDb Rating[^0-9]*([0-9]+(?:\.[0-9]+)?)""")
            .find(doc.selectFirst(".entry-content")?.text().orEmpty())
            ?.groupValues?.getOrNull(1)
        val imdbScore = ratingText?.toDoubleOrNull()?.let { Score.from10(it) }

        val tags = doc.select("a[href*='/category/']")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && !it.matches(Regex("""\d+p""", RegexOption.IGNORE_CASE)) }
            .distinct()

        val embedIframe = doc.selectFirst("#bd-indstream-container iframe[src], iframe[src*='/play/']")
            ?.attr("src")
            ?.let { fixUrl(it) }

        val downloadLinks = doc.select("a[data-bd-href], a.movie-btn[href], a[href*='bollydrive'], a[href*='gdflix'], a[href*='filebee'], a[href*='filepress'], a[href*='xcloud']")
            .mapNotNull { el ->
                val href = (el.attr("data-bd-href").ifBlank { el.attr("href") }).trim()
                if (href.isBlank() || href == "#") return@mapNotNull null
                val label = el.text().trim().ifBlank { "Download" }
                "$label|$href"
            }
            .distinct()

        val isSeries = isSeriesTitle(rawTitle)
        val payload = buildString {
            append(fixedUrl)
            if (!embedIframe.isNullOrBlank()) append("||EMBED::$embedIframe")
            if (downloadLinks.isNotEmpty()) append("||LINKS::${downloadLinks.joinToString(";;")}")
        }

        return if (isSeries) {
            newTvSeriesLoadResponse(title, fixedUrl, TvType.TvSeries, emptyList()) {
                posterUrl = poster
                this.year = year
                plot = synopsis
                this.tags = tags
                score = imdbScore
                episodes = listOf(
                    newEpisode(payload) {
                        name = title
                        season = Regex("""Season\s*(\d+)""", RegexOption.IGNORE_CASE)
                            .find(rawTitle)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
                    }
                )
            }
        } else {
            newMovieLoadResponse(title, fixedUrl, TvType.Movie, payload) {
                posterUrl = poster
                this.year = year
                plot = synopsis
                this.tags = tags
                score = imdbScore
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        refreshFromPrefs()
        val resolveDirectMirrors = context?.let { AllMoviesHubSettingsDialog.isDirectMirrorsEnabled(it) } ?: true

        val parts = data.split("||")
        val pageUrl = parts.firstOrNull().orEmpty()
        var embedUrl: String? = null
        val linkEntries = mutableListOf<Pair<String, String>>()

        for (part in parts.drop(1)) {
            when {
                part.startsWith("EMBED::") -> embedUrl = part.removePrefix("EMBED::").trim()
                part.startsWith("LINKS::") -> {
                    part.removePrefix("LINKS::").split(";;").forEach { entry ->
                        val idx = entry.indexOf('|')
                        if (idx > 0) {
                            linkEntries.add(entry.substring(0, idx) to entry.substring(idx + 1))
                        }
                    }
                }
            }
        }

        if (linkEntries.isEmpty() && pageUrl.isNotBlank()) {
            val doc = app.get(pageUrl, headers = defaultHeaders).document
            embedUrl = embedUrl ?: doc.selectFirst("#bd-indstream-container iframe[src], iframe[src*='/play/']")
                ?.attr("src")
                ?.let { fixUrl(it) }
            doc.select("a[data-bd-href], a.movie-btn[href], a[href*='bollydrive'], a[href*='gdflix'], a[href*='filebee'], a[href*='filepress'], a[href*='xcloud']")
                .forEach { el ->
                    val href = (el.attr("data-bd-href").ifBlank { el.attr("href") }).trim()
                    if (href.isNotBlank() && href != "#") {
                        linkEntries.add(el.text().trim().ifBlank { "Download" } to href)
                    }
                }
        }

        var foundAny = false

        embedUrl?.takeIf { it.isNotBlank() }?.let { emb ->
            foundAny = loadExtractor(emb, pageUrl, subtitleCallback, callback) || foundAny
        }

        for ((label, rawUrl) in linkEntries.distinctBy { it.second }) {
            val url = fixUrl(rawUrl)
            val quality = extractQualityFromLabel("$label $url")

            if (!resolveDirectMirrors) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = label,
                        url = url,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = quality
                        referer = "$mainUrl/"
                    }
                )
                foundAny = true
                continue
            }

            when {
                url.contains("bollydrive", ignoreCase = true) -> {
                    if (resolveBollyDrive(url, label, quality, subtitleCallback, callback)) foundAny = true
                }
                url.contains("xcloud", ignoreCase = true) -> {
                    if (resolveXCloud(url, label, quality, callback)) foundAny = true
                }
                url.contains("gdflix", ignoreCase = true) -> {
                    if (resolveGdFlix(url, label, quality, callback)) foundAny = true
                }
                url.contains("filebee", ignoreCase = true) || url.contains("filepress", ignoreCase = true) -> {
                    callback.invoke(
                        newExtractorLink(
                            source = "FilePress",
                            name = "FilePress - $label",
                            url = url,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.quality = quality
                            referer = "$mainUrl/"
                        }
                    )
                    foundAny = true
                }
                else -> {
                    val extracted = loadExtractor(url, pageUrl, subtitleCallback, callback)
                    if (extracted) {
                        foundAny = true
                    } else {
                        callback.invoke(
                            newExtractorLink(
                                source = name,
                                name = label,
                                url = url,
                                type = ExtractorLinkType.VIDEO
                            ) {
                                this.quality = quality
                                referer = "$mainUrl/"
                            }
                        )
                        foundAny = true
                    }
                }
            }
        }

        return foundAny
    }

    private suspend fun resolveBollyDrive(
        url: String,
        label: String,
        quality: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val res = app.get(url, headers = mapOf("Referer" to "$mainUrl/"))
            val html = res.text
            val doc = res.document
            var emitted = false

            doc.selectFirst("button[data-dv]")?.attr("data-dv")?.takeIf { it.isNotBlank() }?.let { dv ->
                callback.invoke(
                    newExtractorLink(
                        source = "BollyDrive 10Gbps",
                        name = "BollyDrive 10Gbps - $label",
                        url = dv,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = quality
                        referer = url
                    }
                )
                emitted = true
            }

            doc.select("a.mirror-link[href], a[href*='xcloud'], a[href*='filebee'], a[href*='gdflix']").forEach { a ->
                val mirrorUrl = fixUrl(a.attr("href"))
                val mirrorName = a.text().trim().ifBlank { "Mirror" }
                if (mirrorUrl.isBlank()) return@forEach

                when {
                    mirrorUrl.contains("xcloud", ignoreCase = true) -> {
                        if (resolveXCloud(mirrorUrl, "$label ($mirrorName)", quality, callback)) emitted = true
                    }
                    mirrorUrl.contains("gdflix", ignoreCase = true) -> {
                        if (resolveGdFlix(mirrorUrl, "$label ($mirrorName)", quality, callback)) emitted = true
                    }
                    else -> {
                        if (loadExtractor(mirrorUrl, url, subtitleCallback, callback)) {
                            emitted = true
                        } else {
                            callback.invoke(
                                newExtractorLink(
                                    source = "BollyDrive",
                                    name = "$mirrorName - $label",
                                    url = mirrorUrl,
                                    type = ExtractorLinkType.VIDEO
                                ) {
                                    this.quality = quality
                                    referer = url
                                }
                            )
                            emitted = true
                        }
                    }
                }
            }

            if (!emitted) {
                Regex("""https?://[^\s"'<>]+(?:\.mp4|\.mkv|\.m3u8)(?:[^\s"'<>]*)""")
                    .findAll(html)
                    .map { it.value }
                    .distinct()
                    .forEach { mediaUrl ->
                        callback.invoke(
                            newExtractorLink(
                                source = "BollyDrive",
                                name = "BollyDrive - $label",
                                url = mediaUrl,
                                type = if (mediaUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                            ) {
                                this.quality = quality
                                referer = url
                            }
                        )
                        emitted = true
                    }
            }

            emitted
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolveXCloud(
        url: String,
        label: String,
        quality: Int,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val res = app.get(url, headers = mapOf("Referer" to "https://bollydrive.hair/"))
            val doc = res.document
            var emitted = false

            doc.select("a[href*='/redirect/'], a[href*='xcloud1.sbs']").forEach { a ->
                val href = fixUrl(a.attr("href"))
                val text = a.text().trim().ifBlank { "xCloud" }
                if (href.isBlank()) return@forEach

                if (href.contains("/redirect/cloud2/") || text.contains("20GBPS", true) || text.contains("15GBPS", true) || text.contains("GoFile", true)) {
                    callback.invoke(
                        newExtractorLink(
                            source = "xCloud",
                            name = "$text - $label",
                            url = href,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.quality = quality
                            referer = url
                        }
                    )
                    emitted = true
                } else {
                    try {
                        val step2 = app.get(href, headers = mapOf("Referer" to url)).document
                        step2.select("a[href*='/redirect/']").forEach { s ->
                            val dlHref = fixUrl(s.attr("href"))
                            val dlText = s.text().trim().ifBlank { "Direct" }
                            if (dlHref.isNotBlank()) {
                                callback.invoke(
                                    newExtractorLink(
                                        source = "xCloud",
                                        name = "$dlText - $label",
                                        url = dlHref,
                                        type = ExtractorLinkType.VIDEO
                                    ) {
                                        this.quality = quality
                                        referer = href
                                    }
                                )
                                emitted = true
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            emitted
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolveGdFlix(
        url: String,
        label: String,
        quality: Int,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val doc = app.get(url, headers = mapOf("Referer" to "https://bollydrive.hair/")).document
            var emitted = false

            doc.select("a[href*='workers.dev'], a[href*='goflix'], a[href*='filesgram'], a[href*='/cloud/']").forEach { a ->
                val href = fixUrl(a.attr("href"))
                val text = a.text().trim().ifBlank { "GDFlix" }
                if (href.isBlank()) return@forEach

                callback.invoke(
                    newExtractorLink(
                        source = "GDFlix",
                        name = "$text - $label",
                        url = href,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = quality
                        referer = url
                    }
                )
                emitted = true
            }

            emitted
        } catch (_: Exception) {
            false
        }
    }

    private fun normalizeDedupKey(title: String): String =
        title.lowercase()
            .replace(Regex("""\b(season|s)\s*\d+\b"""), "")
            .replace(Regex("""[^a-z0-9]"""), "")
            .trim()

    private fun cleanTitle(raw: String): String =
        raw
            .replace(Regex("""^Download\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*(480p|720p|1080p|2160p|4K).*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*\|\s*MoviesNation.*$""", RegexOption.IGNORE_CASE), "")
            .trim()

    private fun isSeriesTitle(title: String): Boolean =
        title.contains(Regex("""\b(Season|S\d+|Episode|EP-\d+|Web Series|Complete Season)\b""", RegexOption.IGNORE_CASE))

    private fun extractQualityFromLabel(text: String): Int {
        val upper = text.uppercase()
        return when {
            upper.contains("2160P") || upper.contains("4K") -> Qualities.P2160.value
            upper.contains("1080P") || upper.contains("FHD") -> Qualities.P1080.value
            upper.contains("720P") || upper.contains("HD") -> Qualities.P720.value
            upper.contains("480P") -> Qualities.P480.value
            else -> Qualities.Unknown.value
        }
    }
}

