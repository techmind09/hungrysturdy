package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class Mp4MoviezProvider : MainAPI() {
    override var mainUrl = "https://www.mp4moviez.capital"
    override var name = "Mp4Moviez"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.NSFW
    )

    override val mainPage = mainPageOf(
        "$mainUrl/cat/bollywood-movies.html" to "Bollywood Movies",
        "$mainUrl/cat/hollywood-movies.html" to "Hollywood Movies",
        "$mainUrl/cat/telugu-movies.html" to "Telugu Movies",
        "$mainUrl/cat/tamil-movies.html" to "Tamil Movies",
        "$mainUrl/cat/south-indian-movies.html" to "South Indian Movies",
        "$mainUrl/cat/web-series.html" to "Web Series",
        "$mainUrl/cat/hindi-web-series.html" to "Hindi Web Series",
        "$mainUrl/cat/korean-drama.html" to "Korean Drama",
        "$mainUrl/cat/18-movies.html" to "18+ Movies",
        "$mainUrl/cat/hot-hindi-web-series.html" to "Hot Hindi Web Series"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page == 1) request.data else "${request.data}?page=$page"
        val doc = app.get(url).document
        val items = doc.select("div.fl, div.movie-box, article").mapNotNull { it.toSearchResult() }
        return newHomePageResponse(request.name, items)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = this.selectFirst("a") ?: return null
        val href = fixUrl(linkEl.attr("href"))
        val title = linkEl.attr("title").ifBlank { this.text() }.trim()
        val poster = this.selectFirst("img")?.attr("src")?.let { fixUrl(it) }
        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = poster
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val doc = app.get("$mainUrl/search/$query.html").document
        return doc.select("div.fl, div.movie-box, article").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document
        val title = doc.selectFirst("h1, h2.title")?.text()?.trim() ?: "Unknown"
        val poster = doc.selectFirst("img.poster, div.thumb img")?.attr("src")?.let { fixUrl(it) }
        val plot = doc.selectFirst("div.description, p.plot")?.text()?.trim()

        val downloadLinks = doc.select("a[href]")
            .mapNotNull { it.attr("abs:href") }
            .filter {
                it.contains("gofile.io") ||
                it.contains("voe.sx") ||
                it.contains("brittanytotalunder.com") ||
                it.contains("megaup.net") ||
                it.contains("links4mad.online") ||
                it.contains("download")
            }
            .distinct()

        return newMovieLoadResponse(title, url, TvType.Movie, downloadLinks.joinToString("||")) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val links = data.split("||").filter { it.isNotBlank() }

        links.amap { rawLink ->
            when {
                rawLink.contains("gofile.io", ignoreCase = true) -> {
                    GofileExtractor().getUrl(rawLink, mainUrl, subtitleCallback, callback)
                }
                rawLink.contains("voe.sx", ignoreCase = true) ||
                rawLink.contains("brittanytotalunder.com", ignoreCase = true) -> {
                    VoeExtractor().getUrl(rawLink, mainUrl, subtitleCallback, callback)
                }
                rawLink.contains("megaup.net", ignoreCase = true) -> {
                    MegaUpExtractor().getUrl(rawLink, mainUrl, subtitleCallback, callback)
                }
                else -> {
                    loadExtractor(rawLink, mainUrl, subtitleCallback, callback)
                }
            }
        }
        return true
    }
}

