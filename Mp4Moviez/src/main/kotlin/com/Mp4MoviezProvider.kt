package com.hungrysturdy

import com.lagradost.cloudstream3.HomePageList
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
        // Top Updates & Featured Tags
        "" to "Latest Updates",
        "/352/latest-hollywood-hindi-dubbed-tv-series-(2026).html" to "New Hollywood Series (Hindi Dubbed) (2026)",
        "/360/latest-south-indian-hindi-dubbed-movies-(2026).html" to "Latest South Hindi Dubbed Movies (2026)",
        "/359/latest-hollywood-hindi-dubbed-movies-(2026).html" to "New Hollywood Hindi Dubbed Movies (2026)",
        "/333/latest-hollywood-hindi-dubbed-movies-(2025).html" to "Latest Hollywood Hindi Dubbed (2025)",
        "/353/latest-bollywood-movies-(2026).html" to "Latest Bollywood Movies (2026)",
        "/357/latest-bengali-movies-(2026).html" to "New Bengali Movies (2026)",
        "/365/latest-hot-web-series-(2026).html" to "Latest Hot Web Series (2026)",
        "/185/latest-hindi-complete-web-series.html" to "Latest Hindi Complete Web Series",

        // Bollywood Movies (All Year-wise Sub-folders)
        "/1/bollywood-movies.html" to "Bollywood Movies (All Folders)",
        "/339/latest-bollywood-hindi-movies-(2025).html" to "Latest Bollywood Movies (2025)",
        "/323/new-hindi-bollywood-movies-(2024).html" to "New Hindi Bollywood Movies (2024)",
        "/236/latest-bollywood-movies-(2023).html" to "Latest Bollywood Movies (2023)",
        "/208/latest-bollywood-movies-(2022).html" to "Latest Bollywood Movies (2022)",
        "/136/latest-bollywood-movies-(2021).html" to "Latest Bollywood Movies (2021)",
        "/80/new-bollywood-hindi-movies-2020.html" to "New Bollywood Movies (2020)",
        "/62/latest-bollywood-movies-2019.html" to "Latest Bollywood Movies (2019)",
        "/2/new-bollywood-movies-2018.html" to "New Bollywood Movies (2018)",
        "/20/bollywwood-movies-2017.html" to "Bollywood Movies (2017)",
        "/21/bollywwood-movies-2016.html" to "Bollywood Movies (2016)",
        "/30/bollywood-movies-2015.html" to "Bollywood Movies (2015)",
        "/31/bollywood-movies-2014.html" to "Bollywood Movies (2014)",
        "/32/bollywood-movies-2013.html" to "Bollywood Movies (2013)",
        "/33/bollywood-movies-2012.html" to "Bollywood Movies (2012)",
        "/22/bollywwood-old-movies.html" to "Bollywood Old Movies",

        // Download Mobile Movies (All Main Categories)
        "/3/hollywood-hindi-movies.html" to "Hollywood Hindi Movies",
        "/4/south-indian-hindi-dubbed-movies.html" to "South Indian Hindi Dubbed Movies",
        "/5/hollywood-english-movies.html" to "Hollywood English Movies",
        "/6/punjabi-movies.html" to "Punjabi Movies",
        "/7/tamil-movies.html" to "Tamil Movies",
        "/8/telugu-movies.html" to "Telugu Movies",
        "/9/bengali-movies.html" to "Bengali Movies",
        "/10/gujarati-movies.html" to "Gujarati Movies",
        "/11/marathi-movies.html" to "Marathi Movies",
        "/12/wwe-shows.html" to "WWE Shows",
        "/13/tv-series-and-shows-hindi.html" to "TV Series and Shows Hindi",
        "/14/kannada-movies.html" to "Kannada Movies",
        "/15/malayalam-movies.html" to "Malayalam Movies",
        "/63/hindi-short-films.html" to "Hindi Short Films",
        "/72/hollywood-tv-shows-and-series.html" to "Hollywood TV Shows And Series",
        "/76/hollywood-hindi-dubbed-tv-series.html" to "Hollywood Hindi Dubbed TV Series",
        "/93/hollywood-series-box-hindi.html" to "Hollywood Series Box Hindi",
        "/102/bhojpuri-movies.html" to "Bhojpuri Movies",
        "/108/korean-movies.html" to "Korean Movies",
        "/165/others-movies.html" to "Others Movies",
        "/211/unofficial-dubbed-movies.html" to "Unofficial Dubbed Movies",
        "/218/hindi-web-series.html" to "Hindi Web Series",
        "/222/hollywood-franchises-and-film-series-hindi-dubbed-movies.html" to "Hollywood Franchises & Film Series (Hindi)",
        "/243/hot-hindi-web-series.html" to "Hot Hindi Web Series",
        "/276/bangladeshi-movies.html" to "Bangladeshi Movies",
        "/336/anime-series-and-movies.html" to "Anime Series And Movies",

        // TV Series and Shows Hindi (Sub-folders)
        "/205/latest-hindi-web-series-(2022).html" to "Latest Hindi Web Series (2022)",
        "/54/bollywood-hindi-tv-series-movies.html" to "Bollywood Hindi TV Series Movies",
        "/55/hindi-tv-shows.html" to "Hindi TV Shows",
        "/85/hindi-hot-short-films.html" to "Hindi Hot Short Films",
        "/90/hindi-complete-webseries.html" to "Hindi Complete WebSeries",
        "/135/awards-shows.html" to "Awards Shows",

        // Others Movies (All Categories)
        "/88/hot-web-series.html" to "Latest Hindi Hot Web Series",
        "/189/netflix-series-hindi-dubbed.html" to "New Hindi Dubbed Series",
        "/167/tagalog-movies.html" to "Tagalog Hot Movies",
        "/267/filipino-movies.html" to "Filipino Hot Movies",
        "/296/latest-hindi-short-films-(2024).html" to "New Hindi Short Films",
        "/245/ullu-web-series.html" to "ULLU Web Series",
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

        // 1. Direct movie/series cards (.fl)
        val home = doc.select(".fl").mapNotNull { toResult(it) }.toMutableList()

        // 2. Fallback: Folder listing pages (div.movies, div.movie)
        if (home.isEmpty()) {
            doc.select("div.movies, div.movie").forEach { item ->
                val a = item.selectFirst("a") ?: return@forEach
                val href = a.attr("href").trim()
                val title = a.text().trim()
                if (href.isBlank() || title.isBlank()) return@forEach

                val url = fixUrlNull(href) ?: return@forEach
                val imageUrl = fixUrlNull(item.selectFirst("img")?.attr("src"))
                home.add(
                    newMovieSearchResponse(title, url, TvType.Movie) {
                        this.posterUrl = imageUrl
                    }
                )
            }
        }

        val hasNext = doc.select("a.next, a.pagess").isNotEmpty()
        return newHomePageResponse(HomePageList(request.name, home), hasNext = hasNext)
    }

    private fun toResult(post: Element): SearchResponse? {
        val anchor = post.selectFirst("a") ?: return null
        val href = anchor.attr("href").trim()
        val url = fixUrlNull(href) ?: return null

        val title = post.selectFirst("span.moviename")?.text()?.removeSuffix("Added")?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: anchor.select("div > div").lastOrNull()?.text()?.trim()
                ?.takeIf { it.isNotBlank() }
            ?: post.selectFirst("img")?.attr("alt")
                ?.replace(" download full movie", "", ignoreCase = true)
                ?.trim()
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

