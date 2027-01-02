package com.hungrysturdy

import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.fixUrlNull
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Element
import java.net.URLEncoder

class Mp4MoviezProvider : MainAPI() {
    override var mainUrl = "https://www.mp4moviez.capital"
    override var name = "Mp4Moviez"
    override var lang = "hi"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.NSFW)

    override val mainPage = mainPageOf(
        "" to "Latest Updates",
        "/353/latest-bollywood-movies-(2026).html" to "Latest Bollywood Movies (2026)",
        "/360/latest-south-indian-hindi-dubbed-movies-(2026).html" to "Latest South Hindi Dubbed (2026)",
        "/359/latest-hollywood-hindi-dubbed-movies-(2026).html" to "Hollywood Hindi Dubbed (2026)",
        "/185/latest-hindi-complete-web-series.html" to "Latest Hindi Complete Web Series",
        "/88/hot-web-series.html" to "Latest Hindi Hot Web Series",
        "/22/bollywwood-old-movies.html" to "Old Bollywood Movies",
        "/49/hollywood-all-movies.html" to "Hollywood Movies",
        "/42/punjabi-movies-collection.html" to "Punjabi Movies",
        "/74/latest-kannada-movies.html" to "Kannada Movies",
        "/189/netflix-series-hindi-dubbed.html" to "New Hindi Dubbed Series",
        "/167/tagalog-movies.html" to "Tagalog Hot Movies Hot",
        "/267/filipino-movies.html" to "Filipino Hot Movies Hot",
        "/296/latest-hindi-short-films-(2024).html" to "New Hindi Short Films Hot",
        "/245/ullu-web-series.html" to "ULLU Web series",
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val doc = if (request.data.isBlank()) {
            app.get(mainUrl, allowRedirects = true, timeout = 30).document
        } else {
            val url = if (page <= 1) "$mainUrl${request.data}" else "$mainUrl${request.data}&p=$page"
            app.get(url, allowRedirects = true, timeout = 30).document
        }

        val home = doc.select(".fl").mapNotNull { toResult(it) }
        val hasNext = doc.select("a.next, a.pagess").isNotEmpty()
        return newHomePageResponse(request.name, home, hasNext = hasNext)
    }

    private fun toResult(post: Element): SearchResponse? {
        val href = post.selectFirst("a")?.attr("href")?.trim() ?: return null
        val url = fixUrlNull(href) ?: return null
        val title = post.selectFirst("span.moviename")?.text()?.removeSuffix("Added")?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: post.selectFirst("img")?.attr("alt")?.trim()
            ?: return null
        val imageUrl = fixUrlNull(post.selectFirst("img")?.attr("src"))

        return newMovieSearchResponse(title, url, TvType.Movie) {
            this.posterUrl = imageUrl
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val doc = app.get("$mainUrl/search/$encoded.html", allowRedirects = true, timeout = 30).document
        return doc.select(".fl").mapNotNull { toResult(it) }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url, allowRedirects = true, timeout = 30).document
        val title = doc.selectFirst(".moviename")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".update")?.text()?.trim()
            ?: "Unknown"
        val imageUrl = fixUrlNull(doc.selectFirst(".posterss")?.attr("src"))
        val plot = doc.selectFirst(".description")?.text()?.trim()
        val releasedDate = "(\\d{4})".toRegex()
            .find(doc.selectFirst(".releasedate")?.text().orEmpty())
            ?.groups?.get(1)?.value
        val rating = doc.selectFirst(".duration")?.text()?.trim().orEmpty()

        val rawLink = doc.selectFirst("div[style=\"text-align:left;\"] a")?.attr("href")?.trim()
        val link = fixUrlNull(rawLink) ?: url

        return newMovieLoadResponse(title, url, TvType.Movie, link) {
            this.posterUrl = imageUrl
            this.plot = plot
            if (rating.isNotBlank() && !rating.contains("N/A", ignoreCase = true)) {
                this.score = Score.from(rating, 10)
            }
            this.year = releasedDate?.toIntOrNull()
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val doc = app.get(data, allowRedirects = true, timeout = 30).document
        val links = doc.select("div[style=\"text-align:left;\"] a, div.mast a")
        var found = false

        for (anchor in links) {
            val rawLink = anchor.attr("href").trim()
            if (rawLink.isBlank()) continue
            val link = fixUrlNull(rawLink) ?: rawLink
            val label = anchor.text().trim()

            when {
                link.contains("mp4moviez4k.com/drive/", ignoreCase = true) -> {
                    if (extractDriveLinks(link, callback)) {
                        found = true
                    }
                }
                link.contains("links4mad.online", ignoreCase = true) -> {
                    val sDoc = app.post(link).document
                    val links1 = sDoc.select(".col-sm-8.col-sm-offset-2.well.view-well a")
                    links1.forEach {
                        loadExtractor(it.attr("href"), subtitleCallback, callback)
                        found = true
                    }
                }
                link.contains("dl.php", ignoreCase = true) -> {
                    callback.invoke(
                        newExtractorLink(
                            source = "FastxMp4",
                            name = label.ifBlank { "FastxMp4" },
                            url = link,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.referer = data
                            this.quality = getVideoQuality("$label $link")
                        }
                    )
                    found = true
                }
                else -> {
                    loadExtractor(link, data, subtitleCallback, callback)
                    found = true
                }
            }
        }

        return found
    }

    private suspend fun extractDriveLinks(
        driveUrl: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val driveBase = driveUrl.substringBefore("/drive/")
        val initialResponse = app.get(driveUrl, referer = mainUrl)
        var doc = initialResponse.document

        var dlAnchors = doc.select("a[href*='/dl/']")
        if (dlAnchors.isEmpty()) {
            val formAction = doc.selectFirst("form[action*='/generate']")?.attr("action")
                ?: "${driveUrl.trimEnd('/')}/generate"
            val postUrl = if (formAction.startsWith("http")) formAction else "$driveBase$formAction"

            doc = app.post(
                url = postUrl,
                referer = driveUrl,
                cookies = initialResponse.cookies
            ).document
            dlAnchors = doc.select("a[href*='/dl/']")
        }

        val headerTitle = doc.selectFirst("div.file-header")?.text()?.trim().orEmpty()
        val quality = getVideoQuality(headerTitle)

        var emitted = false
        val seenUrls = mutableSetOf<String>()

        for (a in dlAnchors) {
            val href = a.attr("href").trim()
            if (href.isBlank()) continue
            val fullUrl = if (href.startsWith("http")) href else "$driveBase$href"
            if (!seenUrls.add(fullUrl)) continue

            val serverLabel = a.text().replace(Regex("\\s+"), " ").trim()
                .ifBlank { "Direct Server" }

            callback.invoke(
                newExtractorLink(
                    source = "Mp4MoviezHD",
                    name = "$serverLabel (${Qualities.getStringByInt(quality)})",
                    url = fullUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = driveUrl
                    this.quality = quality
                }
            )
            emitted = true
        }

        return emitted
    }

    private fun getVideoQuality(string: String?): Int {
        val text = string.orEmpty()
        return when {
            text.contains("2160", true) || text.contains("4k", true) -> Qualities.P2160.value
            text.contains("1080", true) -> Qualities.P1080.value
            text.contains("720", true) -> Qualities.P720.value
            text.contains("480", true) -> Qualities.P480.value
            text.contains("360", true) -> Qualities.P360.value
            text.contains("240", true) -> Qualities.P240.value
            else -> Regex("(\\d{3,4})[pP]").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: Qualities.Unknown.value
        }
    }
}

