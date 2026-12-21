package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class KatDramaProvider : MainAPI() {
    override var mainUrl = "https://katdrama.org"
    override var name = "KatDrama"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true

    override val supportedTypes = setOf(
        TvType.AsianDrama,
        TvType.TvSeries,
        TvType.Movie
    )

    private val cfKiller = CloudflareKiller()

    private val cookieHeader = "_ga=GA1.1.878454062.1794569904; pp_main_566600af372321e7774c451466cdc753=1; vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724; pp_sub_566600af372321e7774c451466cdc753=2; _ga_99XT71GGK6=GS2.1.s1794569904\$o1\$g1\$t1794569925\$j39\$l0\$h0; xla=s4t"

    private val customHeaders = mapOf(
        "Cookie" to cookieHeader,
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Referer" to "$mainUrl/"
    )

    override val mainPage = mainPageOf(
        "" to "Home",
        "category/korean-drama-hindi-dubbed" to "Korean Drama",
        "category/chinese-drama-hindi-dubbed" to "Chinese Drama",
        "category/movies" to "Movies",
        "category/japanese-drama" to "Japanese Drama",
        "category/japanese-drama-hindi-dubbed" to "Japanese Drama (Hindi)",
        "category/thai-drama-hindi-dubbed" to "Thai Drama",
        "category/turkish-drama-hindi-dubbed" to "Turkish Drama",
        "category/colombian-drama" to "Colombian Drama",
        "category/philippines-drama" to "Philippines Drama"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (request.data.isEmpty()) {
            if (page == 1) mainUrl else "$mainUrl/page/$page/"
        } else {
            if (page == 1) "$mainUrl/${request.data}/" else "$mainUrl/${request.data}/page/$page/"
        }

        val document = app.get(url, headers = customHeaders).document
        val homePageLists = mutableListOf<HomePageList>()

        if (request.data.isEmpty() && page == 1) {
            val heroItems = document.select("div.hero-slide").mapNotNull { it.toHeroSearchResult() }
            if (heroItems.isNotEmpty()) {
                homePageLists.add(HomePageList("Featured", heroItems, isHorizontalImages = true))
            }

            val trendingItems = document.select("div.trending-slide").mapNotNull { it.toTrendingSearchResult() }
            if (trendingItems.isNotEmpty()) {
                homePageLists.add(HomePageList("Top 10 Trending", trendingItems))
            }
        }

        val latestItems = document.select("article.latest-card").mapNotNull { it.toLatestSearchResult() }
        if (latestItems.isNotEmpty()) {
            val sectionTitle = if (request.data.isEmpty()) "Latest / Popular" else request.name
            homePageLists.add(HomePageList(sectionTitle, latestItems))
        }

        val hasNext = document.select("div.pagination a.next, a.next.page-numbers").isNotEmpty()
        return newHomePageResponse(homePageLists, hasNext)
    }

    private fun Element.toHeroSearchResult(): SearchResponse? {
        val title = this.selectFirst("h2.hero-title")?.text()?.trim() ?: return null
        val watchBtn = this.selectFirst("a.btn-watch, a.btn-primary") ?: return null
        val href = fixUrlNull(watchBtn.attr("href")) ?: return null

        val style = this.attr("style")
        val posterUrl = Regex("""url\(['"]?(.*?)['"]?\)""").find(style)?.groupValues?.get(1)

        val isMovie = href.contains("movie", ignoreCase = true)
        return newTvSeriesSearchResponse(title, href, if (isMovie) TvType.Movie else TvType.AsianDrama) {
            this.posterUrl = posterUrl
        }
    }

    private fun Element.toTrendingSearchResult(): SearchResponse? {
        val linkElement = this.selectFirst("a.trending-poster-link") ?: return null
        val href = fixUrlNull(linkElement.attr("href")) ?: return null
        val imgElement = this.selectFirst("div.trending-poster img")
        val rawTitle = imgElement?.attr("alt")?.trim() ?: return null
        val title = cleanTitle(rawTitle)
        val posterUrl = fixUrlNull(imgElement.attr("src"))

        val isMovie = rawTitle.contains("Movie", ignoreCase = true) || href.contains("movie", ignoreCase = true)
        return newTvSeriesSearchResponse(title, href, if (isMovie) TvType.Movie else TvType.AsianDrama) {
            this.posterUrl = posterUrl
        }
    }

    private fun Element.toLatestSearchResult(): SearchResponse? {
        val titleElement = this.selectFirst("h3.latest-title a") ?: return null
        val rawTitle = titleElement.text().trim()
        val title = cleanTitle(rawTitle)
        val href = fixUrlNull(titleElement.attr("href")) ?: return null

        val imgElement = this.selectFirst("div.latest-poster img")
        val posterUrl = fixUrlNull(imgElement?.attr("src") ?: imgElement?.attr("data-src"))

        val isMovie = rawTitle.contains("Movie", ignoreCase = true) || href.contains("movie", ignoreCase = true)
        return newTvSeriesSearchResponse(title, href, if (isMovie) TvType.Movie else TvType.AsianDrama) {
            this.posterUrl = posterUrl
        }
    }

    private fun cleanTitle(title: String): String {
        return title.replace(Regex("""\[.*?\]"""), "")
            .replace(Regex("""\(.*?Dubbed.*?\)""", RegexOption.IGNORE_CASE), "")
            .replace("| Complete", "", ignoreCase = true)
            .replace("– All Episodes", "", ignoreCase = true)
            .trim()
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/?s=$query"
        val document = app.get(searchUrl, headers = customHeaders).document
        return document.select("article.latest-card, article.post").mapNotNull {
            it.toLatestSearchResult()
        }
    }

    private fun isSupportedHost(href: String): Boolean {
        val lower = href.lowercase()
        return lower.contains("hubcloud") ||
                lower.contains("gamerxyt") ||
                lower.contains("gdflix") ||
                lower.contains("filebee") ||
                lower.contains("goflix") ||
                lower.contains("pixeldrain") ||
                lower.contains("hbplay.pages.dev") ||
                lower.contains("fuckingfast.net") ||
                lower.contains("drive.google.com") ||
                lower.substringBefore("?").substringBefore("#")
                    .matches(Regex(".*\\.(m3u8|mp4|mkv|webm)$"))
    }

    private fun extractCandidateUrl(el: Element): String {
        val raw = el.attr("href").ifEmpty {
            el.attr("data-href").ifEmpty {
                el.attr("data-url").ifEmpty {
                    Regex("""https?://[^\s"'<>]+""").find(el.attr("onclick"))?.value.orEmpty()
                }
            }
        }
        return raw.replace("&amp;", "&").trim()
    }

    private fun parseArchiveDocument(
        doc: Document,
        fallbackQuality: String,
        episodeMap: MutableMap<Int, MutableList<String>>
    ) {
        val contentRoot = doc.selectFirst("div.entry-content, article, main") ?: doc.body()
        var currentEp = 1
        var currentQuality = fallbackQuality

        val epRegex = Regex("""(?i)\b(?:episode|ep|e)\s*0*(\d+)\b""")
        val qualRegex = Regex("""(?i)\b(480p|720p|1080p|2160p)\b""")

        for (el in contentRoot.select("*")) {
            val ownText = el.ownText().trim()
            if (ownText.isNotEmpty() && ownText.length < 120 && el.tagName() != "a" && el.tagName() != "button") {
                val epMatch = epRegex.find(ownText)
                if (epMatch != null) {
                    val parsedEp = epMatch.groupValues[1].toIntOrNull()
                    if (parsedEp != null && parsedEp in 1..500) {
                        currentEp = parsedEp
                    }
                }
                val qMatch = qualRegex.find(ownText)
                if (qMatch != null) {
                    currentQuality = qMatch.groupValues[1]
                }
            }

            if (el.tagName() == "a" || el.tagName() == "button" || el.hasAttr("data-href") || el.hasAttr("data-url")) {
                val href = extractCandidateUrl(el)
                if (href.startsWith("http") && isSupportedHost(href)) {
                    val linkText = el.text().trim()
                    val epFromLink = epRegex.find(linkText)?.groupValues?.get(1)?.toIntOrNull() ?: currentEp
                    val qualFromLink = qualRegex.find(linkText)?.groupValues?.get(1) ?: currentQuality

                    episodeMap.getOrPut(epFromLink) { mutableListOf() }.add("$qualFromLink|$href")
                }
            }
        }

        if (episodeMap.isEmpty()) {
            Regex("""https?://[^\s"'<>\\]+(?:hubcloud|gamerxyt|gdflix|pixeldrain|goflix|hbplay\.pages\.dev|fuckingfast\.net)[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
                .findAll(contentRoot.html())
                .forEach { m ->
                    val clean = m.value.replace("&amp;", "&").replace("\\/", "/")
                    episodeMap.getOrPut(1) { mutableListOf() }.add("$fallbackQuality|$clean")
                }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url, headers = customHeaders).document

        val mainArticle = document.selectFirst("article.post, article, main, div.site-main, div.entry-content") ?: document

        val rawTitle = mainArticle.selectFirst("h1.entry-title, h1.post-title, h1")?.text()?.trim()
            ?: document.selectFirst("h1.entry-title, h1.post-title, h1")?.text()?.trim()
            ?: return null
        val title = cleanTitle(rawTitle)

        val poster = fixUrlNull(
            document.selectFirst("meta[property=og:image]")?.attr("content")
                ?: mainArticle.selectFirst("img.poster-img")?.attr("src")
                ?: mainArticle.selectFirst("div.entry-content img")?.let { it.attr("src").ifEmpty { it.attr("data-src") } }
                ?: mainArticle.selectFirst("div.post-featured-image img, div.single-featured img, div.post-thumbnail img, .featured-image img, img.wp-post-image")?.attr("src")
        )

        val plot = mainArticle.selectFirst("div.entry-content p")?.text()?.trim()
            ?: document.selectFirst("meta[property=og:description]")?.attr("content")?.trim()

        val tags = document.select("div.tags a, a[rel=tag]").map { it.text().trim() }

        val episodeMap = mutableMapOf<Int, MutableList<String>>()
        val visitedArchives = mutableSetOf<String>()

        val archiveLinks = mainArticle.select("a[href], button[data-href], a[data-href]")
            .mapNotNull { el ->
                val href = extractCandidateUrl(el)
                val text = el.text().trim()
                if (href.startsWith("http") &&
                    !href.contains("t.me") &&
                    !href.contains("telegram") &&
                    !href.contains("whatsapp") &&
                    !href.contains("/category/") &&
                    !href.contains("/tag/") &&
                    !isSupportedHost(href) &&
                    (href.contains("dramashindi", true) ||
                            href.contains("/archives/", true) ||
                            href.contains("katworld", true) ||
                            text.contains("480p", true) ||
                            text.contains("720p", true) ||
                            text.contains("1080p", true) ||
                            text.contains("Download", true) ||
                            text.contains("Episode", true))
                ) {
                    href to text
                } else {
                    null
                }
            }

        if (archiveLinks.isNotEmpty()) {
            for ((archiveUrl, btnText) in archiveLinks) {
                if (!visitedArchives.add(archiveUrl)) continue
                val qualityLabel = Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE).find(btnText)?.groupValues?.get(1) ?: "HD"

                try {
                    val archiveDoc = app.get(archiveUrl, headers = customHeaders, interceptor = cfKiller).document
                    parseArchiveDocument(archiveDoc, qualityLabel, episodeMap)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }

        if (episodeMap.isEmpty()) {
            parseArchiveDocument(document, "HD", episodeMap)
        }

        val episodes = episodeMap.entries.sortedBy { it.key }.map { (epNum, linkList) ->
            val uniqueLinks = linkList.distinct()
            val qualities = uniqueLinks.map { it.substringBefore("|") }.distinct().joinToString(" • ")
            newEpisode(uniqueLinks.joinToString(";;;")) {
                this.name = "Episode $epNum [$qualities]"
                this.episode = epNum
            }
        }

        val isMovie = rawTitle.contains("Movie", ignoreCase = true) && episodes.size <= 1

        return if (isMovie && episodes.isNotEmpty()) {
            newMovieLoadResponse(title, url, TvType.Movie, episodes.first().data) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
            }
        } else {
            newTvSeriesLoadResponse(title, url, TvType.AsianDrama, episodes) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
            }
        }
    }

    private suspend fun dispatchSingleServer(
        url: String,
        qualityStr: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val quality = getQualityFromName(qualityStr)
        val mediaPath = url.substringBefore("?").substringBefore("#")
        if (mediaPath.matches(Regex(".*\\.(m3u8|mp4|mkv|webm)$", RegexOption.IGNORE_CASE))) {
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "KatDrama [Direct]",
                    url = url,
                    type = if (mediaPath.endsWith(".m3u8", ignoreCase = true)) {
                        ExtractorLinkType.M3U8
                    } else {
                        ExtractorLinkType.VIDEO
                    }
                ) {
                    this.quality = quality
                    this.referer = mainUrl
                }
            )
            return
        }
        when {
            url.contains("hubcloud", ignoreCase = true) || url.contains("gamerxyt", ignoreCase = true) -> {
                KatServerLogic.extractHubCloudServers(url, qualityStr, callback)
            }
            url.contains("gdflix", ignoreCase = true) -> {
                KatServerLogic.extractGdFlixServers("GDFlix", url, qualityStr, subtitleCallback, callback)
            }
            url.contains("pixeldrain", ignoreCase = true) -> {
                KatServerLogic.extractPixelDrain(url, quality, callback)
            }
            url.contains("hbplay.pages.dev", ignoreCase = true) -> {
                KatServerLogic.extractHbPlay(url, quality, callback)
            }
            url.contains("fuckingfast.net", ignoreCase = true) -> {
                KatServerLogic.extractFuckingFast(url, quality, callback)
            }
            url.contains("goflix.sbs", ignoreCase = true) -> {
                KatServerLogic.extractGoFlixMirror(url, quality, subtitleCallback, callback)
            }
            else -> {
                loadExtractor(url, qualityStr, subtitleCallback, callback)
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val items = data.split(";;;").filter { it.isNotBlank() }
        var foundLinks = false
        val emit: (ExtractorLink) -> Unit = {
            foundLinks = true
            callback(it)
        }

        items.amap { item ->
            val parts = item.split("|", limit = 2)
            val qualityStr = if (parts.size == 2) parts[0] else ""
            val rawUrl = if (parts.size == 2) parts[1] else parts[0]
            val url = rawUrl.replace("&amp;", "&").trim()

            val mediaPath = url.substringBefore("?").substringBefore("#")
            if (isSupportedHost(url) || mediaPath.matches(Regex(".*\\.(m3u8|mp4|mkv|webm)$", RegexOption.IGNORE_CASE))) {
                dispatchSingleServer(url, qualityStr, subtitleCallback, emit)
            } else if (url.startsWith("http")) {
                try {
                    val subDoc = app.get(url, headers = customHeaders, interceptor = cfKiller).document
                    val discoveredLinks = linkedSetOf<String>()

                    subDoc.select("a[href], button[data-href], a[data-href]").forEach { el ->
                        val candidate = extractCandidateUrl(el)
                        if (candidate.startsWith("http") && isSupportedHost(candidate)) {
                            discoveredLinks.add(candidate)
                        }
                    }

                    if (discoveredLinks.isEmpty()) {
                        Regex("""https?://[^\s"'<>\\]+(?:hubcloud|gamerxyt|gdflix|pixeldrain|goflix|hbplay\.pages\.dev|fuckingfast\.net)[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
                            .findAll(subDoc.html())
                            .forEach { m ->
                                discoveredLinks.add(m.value.replace("&amp;", "&").replace("\\/", "/"))
                            }
                    }

                    if (discoveredLinks.isNotEmpty()) {
                        discoveredLinks.toList().amap { serverUrl ->
                            dispatchSingleServer(serverUrl, qualityStr, subtitleCallback, emit)
                        }
                    } else {
                        if (loadExtractor(url, qualityStr, subtitleCallback, emit)) foundLinks = true
                    }
                } catch (_: Exception) {
                    if (loadExtractor(url, qualityStr, subtitleCallback, emit)) foundLinks = true
                }
            }
        }
        return foundLinks
    }
}
