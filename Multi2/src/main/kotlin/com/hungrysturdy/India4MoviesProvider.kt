package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import org.jsoup.nodes.Element
import java.net.URLDecoder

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
        val doc = app.get(url).document
        val items = doc.select("div.posts-wrapper article").mapNotNull { it.toSearchResult() }
        val hasNext = doc.selectFirst("nav.nv-posts-pagination a.next") != null
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val doc = app.get("$mainUrl/?s=${query.trim().replace(" ", "+")}").document
        return doc.select("div.posts-wrapper article").mapNotNull { it.toSearchResult() }
    }

    data class QualityLink(
        val url: String,
        val label: String
    )

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document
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
                articleClass.contains("movie_type-tv-series") ||
                rawTitle.contains("Season", ignoreCase = true)

        if (isSeries) {
            val episodes = mutableListOf<Episode>()
            val seasonNum = Regex("""Season\s*(\d+)""", RegexOption.IGNORE_CASE)
                .find(rawTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 1

            val dirEpisodes = mutableListOf<Pair<String, MutableList<QualityLink>>>()
            for (btn in buttons) {
                if (btn.url.contains("multicloudlinks.com/view/")) {
                    val viewDoc = runCatching { app.get(btn.url).document }.getOrNull()
                    val dirItems = viewDoc?.select("div.directory-list a.dir-item")
                    if (!dirItems.isNullOrEmpty()) {
                        dirItems.forEach { item ->
                            val epHref = fixUrlNull(item.attr("href")) ?: return@forEach
                            val epName = item.selectFirst("span.dir-text, div.dir-name")?.text()?.trim()
                                ?: "Episode"
                            val existing = dirEpisodes.find { it.first == epName }
                            if (existing != null) {
                                existing.second.add(QualityLink(epHref, "${btn.label} - $epName"))
                            } else {
                                dirEpisodes.add(epName to mutableListOf(QualityLink(epHref, "${btn.label} - $epName")))
                            }
                        }
                    }
                }
            }

            if (dirEpisodes.isNotEmpty()) {
                dirEpisodes.forEachIndexed { idx, (epName, epLinks) ->
                    val epNum = Regex("""(?:E|Ep|Episode)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                        .find(epName)?.groupValues?.get(1)?.toIntOrNull() ?: (idx + 1)
                    episodes.add(
                        newEpisode(epLinks.toJson(), {
                            this.name = epName
                            this.season = seasonNum
                            this.episode = epNum
                        })
                    )
                }
            } else {
                episodes.add(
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

        links.amap { item ->
            loadExtractor(item.url, mainUrl, subtitleCallback, callback)
        }
        return true
    }
}

