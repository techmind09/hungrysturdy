package com.hungrysturdy

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

@JsonIgnoreProperties(ignoreUnknown = true)
data class VegaLinkData(
    val groups: List<VegaGroup> = emptyList(),
    val season: Int? = null,
    val episode: Int? = null
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class VegaGroup(
        val label: String = "",
        val urls: List<String> = emptyList()
    )
}

class VegaMovies : MainAPI() {
    override var mainUrl = "https://vegamovies.lease"
    override var name = "VegaMovies"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)
    override var lang = "en"

    override var sequentialMainPage = true
    override var sequentialMainPageDelay = 120L

    private val pageRows by lazy { VegaSites.rows() }

    override val mainPage: List<MainPageData>
        get() = pageRows.map { MainPageData(it.title, "${it.site.id}:${it.path}") }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val (siteId, path) = request.data.split(":", limit = 2).let {
            it[0] to it.getOrElse(1) { "" }
        }
        val site = VegaSites.ALL.firstOrNull { it.id == siteId } ?: return emptyPage(request.name)
        val cards = VegaSites.catalogPage(this, site, path, page)
            ?: return emptyPage(request.name)
        return newHomePageResponse(request.name, cards, hasNext = cards.isNotEmpty())
    }

    private fun emptyPage(name: String): HomePageResponse =
        newHomePageResponse(name, emptyList<SearchResponse>(), hasNext = false)

    override suspend fun search(query: String): List<SearchResponse>? {
        if (query.isBlank()) return null
        val api = this
        val merged = coroutineScope {
            VegaSites.ALL.map { site ->
                async(Dispatchers.IO) { VegaSites.tsSearch(api, site, query, 1) }
            }.flatMap { it.await() }
        }
        return merged.distinctBy { it.url }.ifEmpty { null }
    }

    override suspend fun load(url: String): LoadResponse? {
        val site = VegaSites.siteOf(url) ?: return null
        val liveUrl = site.knownHosts.filter { it != site.host }
            .fold(url) { u, old -> u.replace(old, site.host, ignoreCase = true) }
        val res = VegaNet.retry(attempts = 2) {
            try {
                val r = app.get(
                    liveUrl,
                    headers = VegaNet.browserHeaders("${site.base}/"),
                    timeout = 25L
                )
                if (r.code == 200) r.text else null
            } catch (_: Exception) {
                null
            }
        } ?: return null
        val detail = VegaSites.parseDetail(res, liveUrl) ?: return null

        val score = detail.imdbScore?.let { Score.from10(it) }

        if (detail.isSeries && (detail.seasons.isNotEmpty() || looksSeries(liveUrl, detail.title))) {
            val episodes = buildEpisodes(detail, urlSeason(liveUrl))
            if (episodes.isNotEmpty()) {
                return newTvSeriesLoadResponse(detail.title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = detail.poster
                    this.year = detail.year
                    this.plot = detail.plot
                    this.score = score
                    this.tags = detail.infoTags
                }
            }
            if (detail.movieGroups.isEmpty()) return null
        }

        val groups = detail.movieGroups.map { g ->
            VegaLinkData.VegaGroup(g.label, g.links.map { it.second })
        }
        if (groups.isEmpty()) return null
        return newMovieLoadResponse(detail.title, url, TvType.Movie, VegaLinkData(groups).toJson()) {
            this.posterUrl = detail.poster
            this.year = detail.year
            this.plot = detail.plot
            this.score = score
            this.tags = detail.infoTags
        }
    }

    private fun looksSeries(url: String, title: String): Boolean {
        return url.contains("season", true) || VegaSites.looksLikeSeries(title)
    }

    private fun urlSeason(url: String): Int? {
        return Regex("""(?i)season\s*-?\s*0*(\d{1,2})""").find(url)?.groupValues?.get(1)?.toIntOrNull()
    }

    private suspend fun buildEpisodes(
        detail: VegaSites.Detail,
        fallbackSeason: Int? = null
    ): List<com.lagradost.cloudstream3.Episode> {
        val seasons = detail.seasons.ifEmpty {
            listOf(
                VegaSites.SeasonBlock(detail.title, fallbackSeason ?: 1, detail.movieGroups.map {
                    VegaSites.QualityGroup(it.label, it.links.toMutableList())
                }.toMutableList())
            )
        }
        return coroutineScope {
            val gate = Semaphore(3)
            seasons.map { season ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val groups = season.groups.map { g ->
                            VegaLinkData.VegaGroup(g.label, g.links.map { it.second })
                        }
                        if (groups.isEmpty()) return@withPermit emptyList()

                        val probeUrl = groups.asSequence()
                            .flatMap { it.urls.asSequence() }
                            .firstOrNull()
                        val probe = probeUrl?.let {
                            kotlinx.coroutines.withTimeoutOrNull(12_000L) { GokuHDSources.fetchDrivePage(it) }
                        }
                        val numbers = probe?.episodes?.keys?.sorted()

                        if (numbers.isNullOrEmpty()) {
                            val data = VegaLinkData(groups, season.number, null)
                            listOf(
                                newEpisode(data.toJson()) {
                                    this.season = season.number
                                    this.episode = 1
                                    this.name = "Season ${season.number} Pack"
                                }
                            )
                        } else {
                            numbers.map { n ->
                                val data = VegaLinkData(groups, season.number, n)
                                newEpisode(data.toJson()) {
                                    this.season = season.number
                                    this.episode = n
                                    this.name = "Episode $n"
                                }
                            }
                        }
                    }
                }
            }.flatMap { it.await() }
        }
    }

    private fun langTagOf(label: String): String =
        if (Regex("""(?i)english with subtitles""").containsMatchIn(label)) "English" else ""

    private fun dvEncode(label: String): Boolean =
        Regex("""(?i)\bDV\b|dolby|hybrid""").containsMatchIn(label)

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val rawData = data.trim()
        val rawPath = rawData.substringBefore("?").substringBefore("#")
        if (rawData.startsWith("http", true) &&
            rawPath.matches(Regex(".*\\.(m3u8|mpd|mp4|mkv|webm|m4v)$", RegexOption.IGNORE_CASE))) {
            val directType = when {
                rawPath.endsWith(".m3u8", true) -> ExtractorLinkType.M3U8
                rawPath.endsWith(".mpd", true) -> ExtractorLinkType.DASH
                else -> ExtractorLinkType.VIDEO
            }
            callback(
                newExtractorLink(
                    source = name,
                    name = "$name Direct",
                    url = rawData,
                    type = directType
                ) {
                    this.referer = mainUrl
                    this.quality = VegaNet.qualityOf(rawData)
                }
            )
            return true
        }
        val parsed = try {
            AppUtils.parseJson<VegaLinkData>(data)
        } catch (_: Exception) {
            return false
        }
        val groups = parsed.groups
        if (groups.isEmpty()) return false

        val claimed = ConcurrentHashMap.newKeySet<String>()
        val seenUrls = ConcurrentHashMap.newKeySet<String>()
        val foundLinks = ConcurrentHashMap.newKeySet<String>()

        fun targetsOf(page: GokuHDSources.DrivePage): List<Pair<String, String>> {
            return if (parsed.episode != null) {
                page.episodes[parsed.episode]
                    ?: page.servers.takeIf { page.episodes.isEmpty() }
            } else {
                page.servers
            }.orEmpty()
        }

        suspend fun offer(server: GokuHDSources.Server, tier: Int, lang: String, dv: Boolean) {
            if (!seenUrls.add(server.url)) return
            val key = "${server.name}|$tier|$lang|${if (dv) "dv" else ""}"
            if (key in claimed) return
            if (claimed.add(key)) {
                val extras = buildString {
                    if (lang.isNotBlank()) append(" [").append(lang).append("]")
                    if (dv) append(" [DV]")
                }
                val linkName = if (tier > 0) {
                    "${server.name} ${tier}p$extras"
                } else {
                    server.name + extras
                }
                callback(
                    newExtractorLink(
                        source = name,
                        name = linkName,
                        url = server.url,
                        type = when {
                            server.url.contains(".m3u8", ignoreCase = true) -> ExtractorLinkType.M3U8
                            server.url.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
                            else -> ExtractorLinkType.VIDEO
                        }
                    ) {
                        this.quality = tier
                        this.headers = server.headers
                        this.referer = mainUrl
                    }
                )
                foundLinks.add(server.url)
            }
        }

        coroutineScope {
            val gate = Semaphore(4)
            groups.forEach { group ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val tier = VegaNet.qualityOf(group.label)
                        val lang = langTagOf(group.label)
                        val dv = dvEncode(group.label)
                        for (url in group.urls.distinct()) {
                            val page = try {
                                GokuHDSources.fetchDrivePage(url)
                            } catch (_: Exception) {
                                null
                            } ?: continue
                            val targets = targetsOf(page)
                            for ((_, href) in targets) {
                                if (href.contains("nexdrive", true)) {
                                    val nested = try {
                                        GokuHDSources.fetchDrivePage(href)
                                    } catch (_: Exception) {
                                        null
                                    } ?: continue
                                    val nestedTargets = if (parsed.episode != null) {
                                        nested.episodes[parsed.episode] ?: nested.servers
                                    } else {
                                        nested.servers
                                    }
                                    for ((_, innerHref) in nestedTargets) {
                                        for (server in GokuHDSources.resolve(innerHref)) {
                                            offer(server, tier, lang, dv)
                                        }
                                    }
                                } else {
                                    for (server in GokuHDSources.resolve(href)) {
                                        offer(server, tier, lang, dv)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return foundLinks.isNotEmpty()
    }
}
