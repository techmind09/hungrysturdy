package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element

class FilmSooProvider : MainAPI() {
    override var mainUrl = "https://filmsoo.vip"
    override var name = "FilmSoo"
    override val hasMainPage = true
    override var lang = "hi"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.NSFW
    )

    override val mainPage = mainPageOf(
        // Featured & Main Sections
        "$mainUrl/#trending" to "Trending on FilmSoo",
        "$mainUrl/genre/top-movie-series/page/" to "Latest Movies & Series",
        "$mainUrl/movies/page/" to "All Movies",
        "$mainUrl/tvshows/page/" to "TV Shows & Web Series",

        // Active OTT Platforms (0-item DeeptoPlay & Binge removed)
        "$mainUrl/genre/netflix/page/" to "OTT - Netflix",
        "$mainUrl/genre/amazon-prime/page/" to "OTT - Amazon Prime",
        "$mainUrl/genre/jiohotstar/page/" to "OTT - JioHotstar",
        "$mainUrl/genre/hotstar-specials/page/" to "OTT - Hotstar Specials",
        "$mainUrl/genre/zee5/page/" to "OTT - Zee5",
        "$mainUrl/genre/sonyliv/page/" to "OTT - SonyLiv",
        "$mainUrl/genre/hoichoi/page/" to "OTT - Hoichoi",
        "$mainUrl/genre/bongo-original/page/" to "OTT - BongoBD",
        "$mainUrl/genre/chorki-originals/page/" to "OTT - Chorki",
        "$mainUrl/genre/iscreen-originals/page/" to "OTT - iScreen",
        "$mainUrl/genre/fridaay/page/" to "OTT - Fridaay",
        "$mainUrl/genre/utshob-originals/page/" to "OTT - Utshob Originals",
        "$mainUrl/genre/klikk/page/" to "OTT - Klikk",
        "$mainUrl/genre/ullu/page/" to "OTT - Ullu",
        "$mainUrl/genre/atrangii/page/" to "OTT - Atrangii",
        "$mainUrl/genre/addatimes-originals/page/" to "OTT - Addatimes",
        "$mainUrl/genre/bioscope-originals/page/" to "OTT - Bioscope+",

        // Languages & Dubbed Categories
        "$mainUrl/genre/hindi/page/" to "Language - Hindi",
        "$mainUrl/genre/hindi-dubbed/page/" to "Language - Hindi Dubbed",
        "$mainUrl/genre/dual-audio/page/" to "Language - Dual Audio",
        "$mainUrl/genre/bangla/page/" to "Language - Bangla",
        "$mainUrl/genre/bangla-dubbed/page/" to "Language - Bangla Dubbed",
        "$mainUrl/genre/bangla-movie/page/" to "Bangla Movie",
        "$mainUrl/genre/bangla-web-series/page/" to "Bangla Web Series",
        "$mainUrl/genre/natok-teleflim/page/" to "Natok & Telefilm",
        "$mainUrl/genre/english-hollywood/page/" to "Language - English (Hollywood)",
        "$mainUrl/genre/south-indian/page/" to "Language - South Indian",
        "$mainUrl/genre/tamil/page/" to "Language - Tamil",
        "$mainUrl/genre/telugu/page/" to "Language - Telugu",
        "$mainUrl/genre/telgu/page/" to "Language - Telgu",
        "$mainUrl/genre/malayalam/page/" to "Language - Malayalam",
        "$mainUrl/genre/kannada/page/" to "Language - Kannada",
        "$mainUrl/genre/marathi/page/" to "Language - Marathi",
        "$mainUrl/genre/punjabi/page/" to "Language - Punjabi",
        "$mainUrl/genre/korean/page/" to "Language - Korean",
        "$mainUrl/genre/japanese/page/" to "Language - Japanese",
        "$mainUrl/genre/chinese/page/" to "Language - Chinese",
        "$mainUrl/genre/indonesia/page/" to "Language - Indonesian",
        "$mainUrl/genre/turkish/page/" to "Language - Turkish",
        "$mainUrl/genre/thailend/page/" to "Language - Thailand",
        "$mainUrl/genre/philippines/page/" to "Language - Philippines",
        "$mainUrl/genre/vietnam/page/" to "Language - Vietnam",
        "$mainUrl/genre/russian/page/" to "Language - Russian",
        "$mainUrl/genre/spanish/page/" to "Language - Spanish",
        "$mainUrl/genre/german/page/" to "Language - German",
        "$mainUrl/genre/italian/page/" to "Language - Italian",
        "$mainUrl/genre/arabic/page/" to "Language - Arabic",

        // Active Genres & Special Categories (0-item Kids, War & Politics, Adult removed)
        "$mainUrl/genre/action/page/" to "Genre - Action",
        "$mainUrl/genre/action-adventure/page/" to "Genre - Action & Adventure",
        "$mainUrl/genre/adventure/page/" to "Genre - Adventure",
        "$mainUrl/genre/animation/page/" to "Genre - Animation",
        "$mainUrl/genre/biography/page/" to "Genre - Biography",
        "$mainUrl/genre/comedy/page/" to "Genre - Comedy",
        "$mainUrl/genre/crime/page/" to "Genre - Crime",
        "$mainUrl/genre/documentary/page/" to "Genre - Documentary",
        "$mainUrl/genre/drama/page/" to "Genre - Drama",
        "$mainUrl/genre/family/page/" to "Genre - Family",
        "$mainUrl/genre/fantasy/page/" to "Genre - Fantasy",
        "$mainUrl/genre/history/page/" to "Genre - History",
        "$mainUrl/genre/horror/page/" to "Genre - Horror",
        "$mainUrl/genre/music/page/" to "Genre - Music",
        "$mainUrl/genre/mystery/page/" to "Genre - Mystery",
        "$mainUrl/genre/reality/page/" to "Genre - Reality",
        "$mainUrl/genre/romance/page/" to "Genre - Romance",
        "$mainUrl/genre/sci-fi/page/" to "Genre - Sci-Fi",
        "$mainUrl/genre/sci-fi-fantasy/page/" to "Genre - Sci-Fi & Fantasy",
        "$mainUrl/genre/science-fiction/page/" to "Genre - Science Fiction",
        "$mainUrl/genre/sports/page/" to "Genre - Sports",
        "$mainUrl/genre/survival/page/" to "Genre - Survival",
        "$mainUrl/genre/talk/page/" to "Genre - Talk",
        "$mainUrl/genre/thriller/page/" to "Genre - Thriller",
        "$mainUrl/genre/tv-movie/page/" to "Genre - TV Movie",
        "$mainUrl/genre/war/page/" to "Genre - War",
        "$mainUrl/genre/western/page/" to "Genre - Western",
        "$mainUrl/genre/18-adult/page/" to "18+ [Adult]",
        "$mainUrl/genre/erotic/page/" to "Erotic"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val isTrending = request.data.endsWith("#trending")
        val url = when {
            isTrending -> {
                if (page > 1) return newHomePageResponse(request.name, emptyList(), false)
                mainUrl
            }
            page == 1 -> request.data.removeSuffix("page/")
            else -> "${request.data}$page/"
        }

        val document = app.get(url).document
        val elements = if (isTrending) {
            document.select("#featured-titles article.item")
        } else {
            document.select("div.items article.item, div.content article.item")
        }

        val items = elements
            .mapNotNull { it.toSearchResult() }
            .distinctBy { it.url }

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = items,
                isHorizontalImages = false
            ),
            hasNext = !isTrending && items.isNotEmpty()
        )
    }

    private fun Element.extractPoster(): String? {
        val img = this.selectFirst("div.poster img, div.image img, img") ?: return null
        val raw = img.attr("src")
            .ifBlank { img.attr("data-src") }
            .ifBlank { img.attr("data-lazy-src") }
            .ifBlank { img.attr("data-original") }
        return fixUrlNull(raw)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val titleElement = this.selectFirst("div.data h3 a, h3 a") ?: return null
        val title = titleElement.text().trim()
        val href = fixUrlNull(titleElement.attr("href")) ?: return null
        val posterUrl = this.extractPoster()
        val qualityText = this.selectFirst("div.mepo span.quality")?.text()?.trim()
        val typeText = this.selectFirst("span.ttype2")?.text()?.trim().orEmpty()

        val isSeries = href.contains("/tvshows/") || typeText.equals("Series", ignoreCase = true)

        return if (isSeries) {
            newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                this.posterUrl = posterUrl
                if (!qualityText.isNullOrBlank()) {
                    addQuality(qualityText)
                }
            }
        } else {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                if (!qualityText.isNullOrBlank()) {
                    addQuality(qualityText)
                }
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val document = app.get("$mainUrl/?s=$query").document
        return document.select("div.result-item article, div.items article.item").mapNotNull { element ->
            val linkEl = element.selectFirst("div.details div.title a, div.data h3 a") ?: return@mapNotNull null
            val title = linkEl.text().trim()
            val href = fixUrlNull(linkEl.attr("href")) ?: return@mapNotNull null
            val poster = element.extractPoster()
            val isSeries = href.contains("/tvshows/")

            if (isSeries) {
                newTvSeriesSearchResponse(title, href, TvType.TvSeries) {
                    this.posterUrl = poster
                }
            } else {
                newMovieSearchResponse(title, href, TvType.Movie) {
                    this.posterUrl = poster
                }
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document
        val title = document.selectFirst("div.sheader div.data h1")?.text()?.trim() ?: return null
        val poster = fixUrlNull(document.selectFirst("div.sheader div.poster img")?.attr("src"))
        val yearText = document.selectFirst("div.sheader div.extra span.date")?.text()
        val year = Regex("""\b(19|20)\d{2}\b""").find(yearText.orEmpty())?.value?.toIntOrNull()
            ?: Regex("""\((\d{4})\)""").find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val tags = document.select("div.sgeneros a").map { it.text().trim() }
        val duration = document.selectFirst("div.sheader div.extra span.runtime")?.text()
            ?.replace(Regex("[^0-9]"), "")?.toIntOrNull()

        val recommendations = document.select("div#single_relacionados article").mapNotNull { rel ->
            val a = rel.selectFirst("a") ?: return@mapNotNull null
            val relHref = fixUrlNull(a.attr("href")) ?: return@mapNotNull null
            val img = rel.selectFirst("img")
            val relTitle = img?.attr("alt")?.trim().takeUnless { it.isNullOrBlank() } ?: "Related"
            val relPoster = fixUrlNull(img?.attr("src"))
            newMovieSearchResponse(relTitle, relHref, TvType.Movie) {
                this.posterUrl = relPoster
            }
        }

        val episodeRows = document.select("div#seasons div.se-c ul.episodios li")
        if (url.contains("/tvshows/") && episodeRows.isNotEmpty()) {
            val episodes = episodeRows.mapNotNull { epEl ->
                val epLink = epEl.selectFirst("div.episodiotitle a") ?: return@mapNotNull null
                val epUrl = fixUrlNull(epLink.attr("href")) ?: return@mapNotNull null
                val epName = epLink.text().trim()
                val epNumText = epEl.selectFirst("div.numerando")?.text().orEmpty()
                val nums = Regex("""(\d+)\s*-\s*(\d+)""").find(epNumText)
                val seasonNum = nums?.groupValues?.getOrNull(1)?.toIntOrNull()
                val episodeNum = nums?.groupValues?.getOrNull(2)?.toIntOrNull()
                val epPoster = fixUrlNull(epEl.selectFirst("div.imagen img")?.attr("src"))

                newEpisode(epUrl) {
                    this.name = epName
                    this.season = seasonNum
                    this.episode = episodeNum
                    this.posterUrl = epPoster
                }
            }

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.year = year
                this.tags = tags
                this.duration = duration
                this.recommendations = recommendations
            }
        }

        val downloadLinks = document.select("div#download td.download-action").mapNotNull { td ->
            val href = fixUrlNull(td.selectFirst("a")?.attr("href")) ?: return@mapNotNull null
            val langTag = td.selectFirst("strong.lan")?.text()?.trim().orEmpty()
            val qualTag = td.selectFirst("strong.qua")?.text()?.trim().orEmpty()
            val sizeTag = td.selectFirst("strong.siz")?.text()?.trim().orEmpty()
            val label = listOf(qualTag, langTag, sizeTag).filter { it.isNotBlank() }.joinToString(" ")
            "$label|$href"
        }

        val playerIframe = fixUrlNull(document.selectFirst("div.dldokan-player-frame iframe")?.attr("src"))
        val dataPayload = (downloadLinks + listOfNotNull(playerIframe?.let { "Watch Online|$it" }))
            .joinToString("||")

        return newMovieLoadResponse(title, url, TvType.Movie, dataPayload) {
            this.posterUrl = poster
            this.year = year
            this.tags = tags
            this.duration = duration
            this.recommendations = recommendations
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val entries = data.split("||").filter { it.isNotBlank() }

        for (entry in entries) {
            val parts = entry.split("|", limit = 2)
            val label = if (parts.size == 2) parts[0] else "Server"
            val rawUrl = if (parts.size == 2) parts[1] else parts[0]

            val qualityInt = when {
                label.contains("1080") -> Qualities.P1080.value
                label.contains("720") -> Qualities.P720.value
                label.contains("480") -> Qualities.P480.value
                else -> Qualities.Unknown.value
            }

            try {
                val step1Resp = app.get(rawUrl, referer = mainUrl, allowRedirects = true)
                val step1Doc = step1Resp.document

                val sbsLinks = step1Doc.select("div.filmsoo-dl-item a.filmsoo-dl-action, a[href*='mlhbd.sbs/d/']")
                    .mapNotNull { fixUrlNull(it.attr("href")) }
                    .distinct()

                val targetsToProcess = if (sbsLinks.isNotEmpty()) sbsLinks else listOf(step1Resp.url)

                for (sbsUrl in targetsToProcess) {
                    val sbsDoc = if (sbsUrl == step1Resp.url) step1Doc else app.get(sbsUrl, referer = step1Resp.url).document
                    val html = sbsDoc.html()

                    val encodedId = Regex("""encodedDriveId\s*=\s*["']([^"']+)["']""")
                        .find(html)?.groupValues?.getOrNull(1)

                    if (!encodedId.isNullOrBlank()) {
                        val directPhpUrl = "https://dl.mlhbd.sbs/direct.php/$encodedId"
                        val directResp = app.get(directPhpUrl, referer = sbsUrl, allowRedirects = true)
                        val finalVideoUrl = Regex("""https://pub-[a-z0-9]+\.r2\.dev/[^"'\s<>]+""")
                            .find(directResp.text)?.value ?: directResp.url

                        if (finalVideoUrl.startsWith("http") && !finalVideoUrl.contains("direct.php")) {
                            callback.invoke(
                                newExtractorLink(
                                    source = name,
                                    name = "$name Direct ($label)",
                                    url = finalVideoUrl,
                                    type = INFER_TYPE
                                ) {
                                    this.referer = "https://dl.mlhbd.sbs/"
                                    this.quality = qualityInt
                                }
                            )
                        }
                    }

                    val directR2Match = Regex("""https://pub-[a-z0-9]+\.r2\.dev/[^"'\s<>]+""")
                        .find(html)?.value
                    if (!directR2Match.isNullOrBlank()) {
                        callback.invoke(
                            newExtractorLink(
                                source = name,
                                name = "$name R2 ($label)",
                                url = directR2Match,
                                type = INFER_TYPE
                            ) {
                                this.referer = "https://dl.mlhbd.sbs/"
                                this.quality = qualityInt
                            }
                        )
                    }

                    val driveId = Regex("""driveId\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.getOrNull(1)
                    val apiKey = Regex("""apiKey\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.getOrNull(1)
                    val apiEndpoint = Regex("""apiEndpoint\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.getOrNull(1)

                    if (!driveId.isNullOrBlank() && !apiKey.isNullOrBlank() && !apiEndpoint.isNullOrBlank()) {
                        val apiResp = app.post(
                            url = apiEndpoint,
                            headers = mapOf(
                                "Content-Type" to "application/json",
                                "X-API-Key" to apiKey,
                                "Referer" to sbsUrl
                            ),
                            json = mapOf("drive_id" to driveId)
                        ).text

                        val fastUrl = Regex(""""download_url"\s*:\s*"([^"]+)"""")
                            .find(apiResp)?.groupValues?.getOrNull(1)?.replace("\\/", "/")

                        if (!fastUrl.isNullOrBlank()) {
                            callback.invoke(
                                newExtractorLink(
                                    source = name,
                                    name = "$name Fast ($label)",
                                    url = fastUrl,
                                    type = INFER_TYPE
                                ) {
                                    this.referer = sbsUrl
                                    this.quality = qualityInt
                                }
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                // Skip failed link and continue
            }
        }

        return true
    }
}

