package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.net.URLEncoder

class India4MoviesProvider : MainAPI() {
    override var mainUrl = "https://go4.india4movies.click"
    override var name = "India4Movies"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override val mainPage = mainPageOf(
        "" to "Latest Releases",
        "category/4k-movies/" to "4K Movies",
        "category/web-series/" to "Web Series",
        "category/bollywood-movies-download/" to "Bollywood",
        "category/hollywood-hindi-movies/" to "Hollywood Hindi Dubbed",
        "category/south-indian-hindi-dubbed-movies/" to "South Hindi Dubbed",
        "category/hollywood-movies/" to "Hollywood",
        "category/punjabi-movies-list/" to "Punjabi",
        "category/tamil-movies/" to "Tamil",
        "category/new-telugu-movies/" to "Telugu",
        "category/tv-show/" to "TV Shows",
        "category/dual-audio/" to "Dual Audio",
        "category/multi-audio/" to "Multi Audio"
    )

    private fun cleanPosterUrl(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        return if (rawUrl.contains("?img=")) {
            try {
                URLDecoder.decode(rawUrl.substringAfter("?img="), "UTF-8")
            } catch (_: Exception) {
                rawUrl
            }
        } else {
            fixUrlNull(rawUrl)
        }
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = selectFirst("h2.blog-entry-title a")
            ?: selectFirst("div.nv-post-thumbnail-wrap a")
            ?: return null
        val href = fixUrlNull(linkEl.attr("href")) ?: return null
        val fullTitle = linkEl.text().trim().ifBlank { linkEl.attr("aria-label").trim() }
        if (fullTitle.isBlank()) return null

        val poster = cleanPosterUrl(selectFirst("div.nv-post-thumbnail-wrap img")?.attr("src"))
        val qualityBadge = selectFirst("div.mpo-quality")?.text()?.trim() ?: ""
        val classes = attr("class")

        val isSeries = classes.contains("category-web-series") ||
            classes.contains("category-tv-show") ||
            classes.contains("category-webtv") ||
            classes.contains("movie_type-tv-series") ||
            fullTitle.contains("Season", ignoreCase = true) ||
            Regex("""\[EP\s*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(fullTitle)

        val cleanTitle = fullTitle.substringBefore("(").trim().ifBlank { fullTitle }

        return if (isSeries) {
            newTvSeriesSearchResponse(cleanTitle, href, TvType.TvSeries) {
                this.posterUrl = poster
                this.quality = getQualityFromString(qualityBadge.ifBlank { fullTitle })
            }
        } else {
            newMovieSearchResponse(cleanTitle, href, TvType.Movie) {
                this.posterUrl = poster
                this.quality = getQualityFromString(qualityBadge.ifBlank { fullTitle })
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page <= 1) {
            "$mainUrl/${request.data}"
        } else {
            "$mainUrl/${request.data}page/$page/"
        }
        val doc = app.get(url, referer = "$mainUrl/").document
        val items = doc.select("div.posts-wrapper article").mapNotNull { it.toSearchResult() }
        val hasNext = doc.selectFirst("nav.nv-posts-pagination a.next") != null
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()

        val pathEncoded = URLEncoder.encode(trimmed, "UTF-8").replace("+", "%20")
        val queryEncoded = URLEncoder.encode(trimmed, "UTF-8")

        // Primary: /search/<query>/
        val primaryDoc = runCatching {
            app.get("$mainUrl/search/$pathEncoded/", referer = "$mainUrl/").document
        }.getOrNull()

        val primaryResults = primaryDoc
            ?.select("div.posts-wrapper article, article.post")
            ?.mapNotNull { it.toSearchResult() }
            .orEmpty()

        if (primaryResults.isNotEmpty()) return primaryResults

        // Fallback: /?s=<query>
        val fallbackDoc = runCatching {
            app.get("$mainUrl/?s=$queryEncoded", referer = "$mainUrl/").document
        }.getOrNull()

        return fallbackDoc
            ?.select("div.posts-wrapper article, article.post")
            ?.mapNotNull { it.toSearchResult() }
            .orEmpty()
    }

    data class QualityLink(
        val url: String,
        val label: String
    )

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, referer = "$mainUrl/").document
        val rawTitle = doc.selectFirst("div.mp-title")?.text()?.trim()
            ?: doc.selectFirst("h1.entry-title")?.text()?.trim()
            ?: "Unknown"
        val title = rawTitle.substringBefore("(").trim().ifBlank { rawTitle }

        val poster = cleanPosterUrl(
            doc.selectFirst("div.mp-hero img")?.attr("src")
                ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
        )

        val year = Regex("""\((\d{4})\)""").find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex(""""dateCreated"\s*:\s*"(\d{4})"""").find(doc.html())?.groupValues?.get(1)?.toIntOrNull()

        val metaText = doc.selectFirst("div.mp-meta")?.text() ?: ""
        val rating = Regex("""(\d+(?:\.\d+)?)\s*/\s*10""").find(metaText)?.groupValues?.get(1)

        var plot: String? = null
        val genres = mutableListOf<String>()
        val actors = mutableListOf<String>()

        doc.select("div.mp-info div").forEach { row ->
            val label = row.selectFirst("b")?.text()?.lowercase() ?: return@forEach
            val valueText = row.text().substringAfter(":").trim()
            when {
                label.contains("genre") -> {
                    genres.addAll(valueText.split(",").map { it.trim() }.filter { it.isNotBlank() })
                }
                label.contains("cast") -> {
                    actors.addAll(valueText.split(",").map { it.trim() }.filter { it.isNotBlank() })
                }
                label.contains("plot") -> {
                    plot = valueText
                }
            }
        }

        val trailer = doc.selectFirst("div.mp-trailer iframe")?.attr("src")

        val recommendations = doc.select("div.code-block-1 a").mapNotNull { el ->
            val recHref = fixUrlNull(el.attr("href")) ?: return@mapNotNull null
            val img = el.selectFirst("img")
            val recTitle = img?.attr("title")?.substringBefore("(")?.trim()
                ?: el.parent()?.text()?.substringBefore("(")?.trim()
                ?: return@mapNotNull null
            newMovieSearchResponse(recTitle, recHref, TvType.Movie) {
                this.posterUrl = cleanPosterUrl(img?.attr("src"))
            }
        }

        val buttons = doc.select("div.mp-section a.mp-btn").mapNotNull { a ->
            val href = a.attr("href").trim()
            val text = a.text().trim()
            if (href.isBlank() || href == "#" || text.contains("Encoding Process", ignoreCase = true)) {
                null
            } else {
                QualityLink(fixUrl(href), text)
            }
        }

        val articleClass = doc.selectFirst("article.nv-single-post-wrap")?.attr("class") ?: ""
        val isSeries = articleClass.contains("category-web-series") ||
            articleClass.contains("category-tv-show") ||
            articleClass.contains("category-webtv") ||
            articleClass.contains("movie_type-tv-series") ||
            rawTitle.contains("Season", ignoreCase = true) ||
            Regex("""\[EP\s*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle)

        if (isSeries) {
            val seasonNum = Regex("""Season\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""\bS0*(\d+)\b""", RegexOption.IGNORE_CASE)
                    .find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()
                ?: 1

            // Map: episodeNumber -> Pair(episodeName, MutableList<QualityLink>)
            val episodeMap = linkedMapOf<Int, Pair<String, MutableList<QualityLink>>>()

            val viewButtons = buttons.filter {
                it.url.contains("multicloudlinks.com/view/", ignoreCase = true)
            }

            val fetchedViews = viewButtons.amap { btn ->
                val viewDoc = runCatching { app.get(btn.url, referer = url).document }.getOrNull()
                btn to viewDoc
            }

            fetchedViews.forEach { (btn, viewDoc) ->
                if (viewDoc == null) return@forEach

                // Format 1: Directory list UI (div.directory-list a.dir-item)
                val dirItems = viewDoc.select("div.directory-list a.dir-item")
                if (dirItems.isNotEmpty()) {
                    dirItems.forEachIndexed { idx, item ->
                        val epHref = item.absUrl("href").ifBlank { item.attr("href").trim() }
                        if (epHref.isBlank() || epHref == "#") return@forEachIndexed
                        val epName = item.selectFirst("span.dir-text, div.dir-name")?.text()?.trim()
                            ?.ifBlank { "Episode ${idx + 1}" } ?: "Episode ${idx + 1}"
                        val epNum = Regex("""(?:Episode|Ep|E)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                            .find(epName)?.groupValues?.get(1)?.toIntOrNull() ?: (idx + 1)

                        val entry = episodeMap.getOrPut(epNum) { epName to mutableListOf() }
                        entry.second.add(QualityLink(epHref, "${btn.label} - $epName"))
                    }
                    return@forEach
                }

                // Format 2: Premium buttons linking to episode /view/ pages
                val epBtns = viewDoc.select("a.premium-btn").filter { a ->
                    val href = a.absUrl("href").ifBlank { a.attr("href").trim() }
                    val text = a.selectFirst("div.btn-text-wrapper")?.text()?.trim() ?: a.text().trim()
                    href.contains("/view/", ignoreCase = true) ||
                        Regex("""(?:Episode|Ep)\s*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(text)
                }

                if (epBtns.isNotEmpty()) {
                    epBtns.forEachIndexed { idx, a ->
                        val epHref = a.absUrl("href").ifBlank { a.attr("href").trim() }
                        if (epHref.isBlank() || epHref == "#") return@forEachIndexed
                        val epName = a.selectFirst("div.btn-text-wrapper")?.text()?.trim()
                            ?.ifBlank { a.text().trim() }
                            ?.ifBlank { "Episode ${idx + 1}" } ?: "Episode ${idx + 1}"
                        val epNum = Regex("""(?:Episode|Ep|E)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                            .find(epName)?.groupValues?.get(1)?.toIntOrNull() ?: (idx + 1)

                        val entry = episodeMap.getOrPut(epNum) { epName to mutableListOf() }
                        entry.second.add(QualityLink(epHref, "${btn.label} - $epName"))
                    }
                }
            }

            // Format 3: Direct episode buttons on the post itself
            if (episodeMap.isEmpty()) {
                val directEpBtns = buttons.filter {
                    Regex("""(?:Episode|Ep)\s*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(it.label)
                }
                if (directEpBtns.isNotEmpty()) {
                    directEpBtns.forEachIndexed { idx, btn ->
                        val epNum = Regex("""(?:Episode|Ep)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                            .find(btn.label)?.groupValues?.get(1)?.toIntOrNull() ?: (idx + 1)
                        val entry = episodeMap.getOrPut(epNum) { "Episode $epNum" to mutableListOf() }
                        entry.second.add(btn)
                    }
                }
            }

            val episodes = if (episodeMap.isNotEmpty()) {
                episodeMap.entries.sortedBy { it.key }.map { (epNum, pair) ->
                    newEpisode(pair.second.toJson(), {
                        this.name = pair.first
                        this.season = seasonNum
                        this.episode = epNum
                    })
                }
            } else {
                listOf(
                    newEpisode(buttons.toJson(), {
                        this.name = rawTitle
                        this.season = seasonNum
                        this.episode = 1
                    })
                )
            }

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = genres
                this.score = Score.from10(rating)
                this.recommendations = recommendations
                addActors(actors)
                addTrailer(trailer)
            }
        }

        return newMovieLoadResponse(title, url, TvType.Movie, buttons.toJson()) {
            this.posterUrl = poster
            this.year = year
            this.plot = plot
            this.tags = genres
            this.score = Score.from10(rating)
            this.recommendations = recommendations
            addActors(actors)
            addTrailer(trailer)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val links = runCatching { parseJson<List<QualityLink>>(data) }.getOrNull()
            ?: listOf(QualityLink(data, ""))

        var foundLinks = false
        val emit: (ExtractorLink) -> Unit = {
            foundLinks = true
            callback(it)
        }

        links.amap { item ->
            when {
                item.url.contains("multicloudlinks.com", ignoreCase = true) -> {
                    MultiCloudLinksExtractor().getUrl(item.url, mainUrl, subtitleCallback, emit)
                }
                item.url.contains("dlinstant.xyz", ignoreCase = true) ||
                    item.url.contains("reqinstant.", ignoreCase = true) -> {
                    DlInstantExtractor().getUrl(item.url, mainUrl, subtitleCallback, emit)
                }
                item.url.substringBefore("?")
                    .matches(Regex(".*\\.(m3u8|mp4|mkv|webm)$", RegexOption.IGNORE_CASE)) -> {
                    val isM3u8 = item.url.contains(".m3u8", ignoreCase = true)
                    emit(
                        newExtractorLink(
                            source = name,
                            name = item.label.ifBlank { name },
                            url = item.url,
                            type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = mainUrl
                            this.quality = extractQuality(item.label)
                        }
                    )
                }
                else -> {
                    if (loadExtractor(item.url, mainUrl, subtitleCallback, emit)) {
                        foundLinks = true
                    }
                }
            }
        }
        return foundLinks
    }
}

