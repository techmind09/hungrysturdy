package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class Mp4MoviezProvider : MainAPI() {
    override var mainUrl = "https://mp4moviez.blog"
    override var name = "Mp4Moviez"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama
    )

    // Exact categories from mp4moviez.blog HTML
    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest Movies",
        "$mainUrl/category/bollywood-movies/" to "Bollywood Movies",
        "$mainUrl/category/hollywood-movies/" to "Hollywood Movies",
        "$mainUrl/category/south-indian-movies/" to "South Indian Movies",
        "$mainUrl/category/netflix-series/" to "Netflix Series",
        "$mainUrl/category/web-sereis/" to "Web Series" // site slug mein 'web-sereis' typo hai
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page <= 1) request.data else "${request.data}page/$page/"
        val doc = app.get(url).document

        // Elementor homepage & WordPress archive dono ke selectors cover kiye hain
        val items = doc.select("article.elementor-post, article.post")
            .mapNotNull { it.toSearchResult() }

        val hasNext = doc.selectFirst("a.next.page-numbers, nav.navigation .nav-next a") != null
        return newHomePageResponse(request.name, items, hasNext)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val titleEl = selectFirst("h4.elementor-post__title a, h2.entry-title a") ?: return null
        val title = titleEl.text().trim()
        val href = fixUrlNull(titleEl.attr("href")) ?: return null

        val posterUrl = fixUrlNull(
            selectFirst("div.elementor-post__thumbnail img, img")?.let { img ->
                img.attr("src").ifBlank { img.attr("data-src") }
            }
        )

        val type = if (title.contains("Season", ignoreCase = true) ||
            title.contains("Series", ignoreCase = true) ||
            title.contains("Drama", ignoreCase = true)
        ) {
            TvType.TvSeries
        } else {
            TvType.Movie
        }

        return newMovieSearchResponse(title, href, type) {
            this.posterUrl = posterUrl
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val doc = app.get("$mainUrl/?s=${query.replace(" ", "+")}").document
        return doc.select("article.post, article.elementor-post")
            .mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse? {
        val doc = app.get(url).document

        val rawTitle = doc.selectFirst("h1.entry-title")?.text()?.trim() ?: return null
        val poster = fixUrlNull(
            doc.selectFirst("div.entry-content figure.wp-block-image img")?.attr("src")
        )

        // Information table se metadata nikalna (mp4 (1).html ke structure ke hisaab se)
        val infoMap = mutableMapOf<String, String>()
        doc.select("figure.wp-block-table table tr").forEach { row ->
            val tds = row.select("td")
            if (tds.size >= 2) {
                val key = tds[0].text().trim().lowercase()
                val value = tds[1].text().trim()
                if (key.isNotBlank() && value.isNotBlank()) {
                    infoMap[key] = value
                }
            }
        }

        val title = infoMap["title"] ?: rawTitle
        val tags = infoMap["genre"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }

        val cast = infoMap["star cast"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }

        // Story line heading ke baad wala paragraph
        val plot = doc.select("h2.wp-block-heading")
            .firstOrNull { it.text().contains("Story Line", ignoreCase = true) }
            ?.nextElementSibling()
            ?.text()
            ?.trim()
            ?: doc.selectFirst("meta[name=description]")?.attr("content")

        val year = Regex("""\b(19|20)\d{2}\b""").find(rawTitle)?.value?.toIntOrNull()

        // Server buttons collect karna
        val serverLinks = doc.select("div.wp-block-button a.wp-block-button__link")
            .filter {
                val href = it.attr("href")
                href.startsWith("http") && !href.contains(mainUrl)
            }
            .map { it.attr("href") }

        val isSeries = rawTitle.contains("Season", ignoreCase = true) ||
            rawTitle.contains("Series", ignoreCase = true)

        return if (isSeries) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, emptyList()) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                if (!cast.isNullOrEmpty()) addActors(cast)
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, serverLinks.joinToString("||")) {
                this.posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                if (!cast.isNullOrEmpty()) addActors(cast)
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        data.split("||").filter { it.isNotBlank() }.forEach { link ->
            // Agar future mein koi supported host link (e.g. hubcloud/filepress/etc.) aaye toh extract karega
            if (loadExtractor(link, mainUrl, subtitleCallback, callback)) {
                found = true
            }
        }
        return found
    }
}

