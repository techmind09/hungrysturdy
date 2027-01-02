package com.hungrysturdy

import com.hdhub4u.HdhubPages
import com.hdhub4u.HdhubSources
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.play4u.EpisodeRef
import com.play4u.Play4uApi
import com.play4u.SearchItem
import com.play4u.StreamQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class CineGoHDProvider : MainAPI() {

    override var mainUrl = "https://play4u.org"
    override var name = "CineGoHD"
    override var lang = "hi"
    override val hasMainPage = true
    override val hasDownloadSupport = true
    override val instantLinkLoading = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)
    override val loadLinksTimeoutMs: Long? = 3 * 60_000L

    override val mainPage = mainPageOf(
        "p4u:all" to "Latest",
        "p4u:type=movie" to "Movies",
        "p4u:type=series" to "Series",
        "p4u:industry=bollywood" to "Bollywood",
        "p4u:industry=hollywood" to "Hollywood",
        "p4u:industry=kollywood" to "Kollywood",
        "p4u:industry=tollywood" to "Tollywood",
        "p4u:industry=mollywood" to "Mollywood",
        "p4u:genre=action" to "Action",
        "p4u:genre=adventure" to "Adventure",
        "p4u:genre=animation" to "Animation",
        "p4u:genre=comedy" to "Comedy",
        "p4u:genre=crime" to "Crime",
        "p4u:genre=drama" to "Drama",
        "p4u:genre=horror" to "Horror",
        "p4u:genre=romance" to "Romance",
        "p4u:genre=science-fiction" to "Sci-Fi",
        "p4u:genre=thriller" to "Thriller",
        "hdhub:trending" to "Trending (HDHub4u)",
        "hdhub:/category/hindi-dubbed/" to "Hindi Dubbed",
        "hdhub:/category/south-hindi-movies/" to "South Hindi",
        "hdhub:/category/web-series/" to "Web Series",
        "hdhub:/category/dual-audio/" to "Dual Audio",
        "hdhub:/category/netflix/" to "Netflix",
        "hdhub:/category/amazon-prime-video/" to "Prime Video"
    )

    private val unlockedPages = ConcurrentHashMap<String, Play4uApi.Unlocked>()

    private fun unlockCached(url: String, html: String): Play4uApi.Unlocked {
        unlockedPages[url]?.let { return it }
        val vars = Play4uApi.unlockedVars(html)
        if (unlockedPages.size > 64) unlockedPages.clear()
        unlockedPages[url] = vars
        return vars
    }

    private fun mirrors(url: String, hosts: List<String>): List<String> {
        if (hosts.isEmpty()) return emptyList()
        val rest = url.removePrefix("https://").removePrefix("http://")
        val host = rest.substringBefore('/')
        val path = rest.substringAfter('/', "")
        if (host.isEmpty() || path.isEmpty()) return emptyList()
        return hosts.mapNotNull { raw ->
            val alt = raw.removePrefix("https://").removePrefix("http://").trimEnd('/')
            if (alt.isEmpty() || alt == host) null else "https://$alt/$path"
        }.distinct()
    }

    private fun parseFilters(data: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (pair in data.split('&')) {
            if (pair.isBlank()) continue
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            out[pair.substring(0, idx)] = pair.substring(idx + 1)
        }
        return out
    }

    private fun toPlay4uSearchResponse(item: SearchItem): SearchResponse? {
        val url = item.watch?.takeIf { it.startsWith("/") } ?: return null
        val poster = item.poster_url?.takeIf { it.startsWith("http") }
        val year = item.year?.take(4)?.toIntOrNull()
        return when (item.media_type) {
            "series" -> newTvSeriesSearchResponse(item.title ?: "Unknown", "p4u:$url", TvType.TvSeries) {
                this.posterUrl = poster
                this.year = year
            }
            else -> newMovieSearchResponse(item.title ?: "Unknown", "p4u:$url", TvType.Movie) {
                this.posterUrl = poster
                this.year = year
            }
        }
    }

    private suspend fun hdhubDomain(): String {
        return try {
            HdhubSources.domain()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            "https://new17.hdhub4u.cl"
        }
    }

    private fun displayName(title: String, season: Int?): String {
        return if (season != null && !title.contains("season", ignoreCase = true)) {
            "$title (Season $season)"
        } else title
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        if (request.data.startsWith("hdhub:")) {
            val sub = request.data.removePrefix("hdhub:")
            if (sub == "trending") {
                return newHomePageResponse(request.name, hdhubTrending(), hasNext = false)
            }
            val base = hdhubDomain()
            val cleanPath = if (sub == "/") "" else sub.trimEnd('/')
            val url = if (page <= 1) "$base$cleanPath/" else "$base$cleanPath/page/$page/"
            val doc = try {
                app.get(url, headers = HdhubSources.headers("$base/"), timeout = 30_000L).document
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                return newHomePageResponse(request.name, emptyList(), hasNext = false)
            }
            val items = HdhubPages.parseCards(doc, base).map { card ->
                val title = displayName(card.name, card.season)
                if (card.series) {
                    newTvSeriesSearchResponse(title, "hdhub:${card.url}", TvType.TvSeries) {
                        this.posterUrl = card.poster
                    }
                } else {
                    newMovieSearchResponse(title, "hdhub:${card.url}", TvType.Movie) {
                        this.posterUrl = card.poster
                    }
                }
            }
            return newHomePageResponse(request.name, items, hasNext = items.size >= 10)
        }

        Play4uApi.refreshDomain()
        mainUrl = Play4uApi.MAIN_URL
        val raw = request.data.removePrefix("p4u:")
        val filters = parseFilters(raw)
        if (filters.isEmpty()) return mixedPlay4uPage(page)
        val result = Play4uApi.search(
            query = null,
            page = page,
            type = filters["type"],
            genre = filters["genre"],
            industry = filters["industry"],
            lang = filters["lang"]
        ) ?: return null
        val items = result.items.mapNotNull(::toPlay4uSearchResponse)
        val hasNext = items.isNotEmpty() && (result.page ?: page) < (result.pages ?: 1)
        return newHomePageResponse(request.name, items, hasNext = hasNext)
    }

    private suspend fun mixedPlay4uPage(page: Int): HomePageResponse? {
        val movies = Play4uApi.search(null, page, type = "movie") ?: return null
        val series = Play4uApi.search(null, page, type = "series")
        val merged = mutableListOf<SearchItem>()
        val mi = movies.items.iterator()
        val si = (series?.items ?: emptyList()).iterator()
        while (mi.hasNext() || si.hasNext()) {
            if (mi.hasNext()) merged.add(mi.next())
            if (si.hasNext()) merged.add(si.next())
        }
        val items = merged.mapNotNull(::toPlay4uSearchResponse)
        val hasNext = items.isNotEmpty() &&
            ((movies.page ?: page) < (movies.pages ?: 1) ||
                ((series?.page ?: page) < (series?.pages ?: 1)))
        return newHomePageResponse("Latest", items, hasNext = hasNext)
    }

    private suspend fun hdhubTrending(): List<SearchResponse> {
        val base = hdhubDomain()
        val text = try {
            val res = app.get(
                "https://dns.pingora.fyi/v2/ping",
                headers = mapOf("User-Agent" to HdhubSources.UA),
                timeout = 20_000L
            )
            if (res.isSuccessful) res.text else return emptyList()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return emptyList()
        }
        val items = runCatching { JSONObject(text).optJSONArray("tr") }.getOrNull() ?: return emptyList()
        val out = mutableListOf<SearchResponse>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val slug = item.optString("slug")
            val path = runCatching { URI(slug).path }.getOrNull()
            val url = if (!path.isNullOrBlank()) "$base$path" else slug
            val title = HdhubPages.titleOf(item.optString("name"))
            if (title.isBlank() || !url.startsWith("http")) continue
            val display = displayName(title, HdhubPages.seasonOf(item.optString("name")))
            val poster = item.optString("image").takeIf { it.startsWith("http") }
            val series = item.optBoolean("is_show", false) ||
                HdhubPages.looksLikeSeries(item.optString("name")) ||
                item.optString("caption").startsWith("S", ignoreCase = true)
            out.add(
                if (series) newTvSeriesSearchResponse(display, "hdhub:$url", TvType.TvSeries) { posterUrl = poster }
                else newMovieSearchResponse(display, "hdhub:$url", TvType.Movie) { posterUrl = poster }
            )
        }
        return out
    }

    override suspend fun search(query: String): List<SearchResponse> = coroutineScope {
        val p4uDeferred = async {
            runCatching {
                Play4uApi.refreshDomain()
                Play4uApi.search(query, page = 1)?.items?.mapNotNull(::toPlay4uSearchResponse).orEmpty()
            }.getOrDefault(emptyList())
        }
        val hdhubDeferred = async {
            runCatching {
                val base = hdhubDomain()
                val encoded = URLEncoder.encode(query, "UTF-8")
                val url = "https://search.pingora.fyi/collections/post/documents/search?q=$encoded" +
                    "&query_by=post_title,category,stars,director,imdb_id" +
                    "&query_by_weights=4,2,2,2,4&sort_by=sort_by_date:desc" +
                    "&limit=20&highlight_fields=none&use_cache=true&page=1"
                val res = app.get(
                    url,
                    headers = mapOf("User-Agent" to HdhubSources.UA, "Referer" to "$base/"),
                    timeout = 20_000L
                )
                val hits = JSONObject(res.text).optJSONArray("hits") ?: return@runCatching emptyList()
                val list = mutableListOf<SearchResponse>()
                for (i in 0 until hits.length()) {
                    val doc = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                    val rawTitle = doc.optString("post_title")
                    val permalink = doc.optString("permalink")
                    if (rawTitle.isBlank() || permalink.isBlank()) continue
                    val path = runCatching { URI(permalink).path }.getOrNull()
                    val postUrl = if (!path.isNullOrBlank()) "$base$path" else permalink
                    val title = HdhubPages.titleOf(rawTitle)
                    if (title.isBlank()) continue
                    val display = displayName(title, HdhubPages.seasonOf(rawTitle))
                    val poster = doc.optString("post_thumbnail").takeIf { it.startsWith("http") }
                    list.add(
                        if (HdhubPages.looksLikeSeries(rawTitle))
                            newTvSeriesSearchResponse(display, "hdhub:$postUrl", TvType.TvSeries) { posterUrl = poster }
                        else
                            newMovieSearchResponse(display, "hdhub:$postUrl", TvType.Movie) { posterUrl = poster }
                    )
                }
                list
            }.getOrDefault(emptyList())
        }
        p4uDeferred.await() + hdhubDeferred.await()
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    private fun maxHeight(list: List<StreamQuality>?): Int? {
        return list.orEmpty()
            .mapNotNull { q ->
                q.height ?: q.slug?.removeSuffix("p")?.takeIf { it.all(Char::isDigit) }?.toIntOrNull()
            }.maxOrNull()
    }

    private fun usableLink(raw: String): String? = when {
        raw.startsWith("https://") || raw.startsWith("http://") -> raw
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("/") -> "${Play4uApi.MAIN_URL}$raw"
        else -> null
    }

    override suspend fun load(url: String): LoadResponse? {
        if (url.startsWith("hdhub:")) {
            val realUrl = url.removePrefix("hdhub:")
            val base = hdhubDomain()
            val html = HdhubSources.page(realUrl, "$base/") ?: return null
            val detail = HdhubPages.parseDetail(Jsoup.parse(html, realUrl), realUrl) ?: return null
            if (detail.series) {
                val episodes = mutableListOf<Episode>()
                for ((episode, _) in detail.entries.groupBy { it.episode ?: 0 }) {
                    episodes.add(
                        newEpisode("hdhub:$realUrl#hdhubep=$episode") {
                            this.name = if (episode == 0) "Special" else "Episode $episode"
                            this.season = detail.season ?: 1
                            this.episode = episode
                        }
                    )
                }
                if (detail.packEntries.isNotEmpty()) {
                    episodes.add(
                        newEpisode("hdhub:$realUrl#hdhubep=pack") {
                            this.name = "Season Pack"
                            this.season = detail.season ?: 1
                            this.episode = if (detail.entries.isEmpty()) 1 else 0
                        }
                    )
                }
                if (episodes.isEmpty()) return null
                return newTvSeriesLoadResponse(detail.title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = detail.poster
                    this.plot = detail.plot
                    this.year = detail.year
                    this.tags = detail.tags
                    detail.score?.let { this.score = Score.from10(it.toString()) }
                }
            }
            return newMovieLoadResponse(detail.title, url, TvType.Movie, url) {
                this.posterUrl = detail.poster
                this.plot = detail.plot
                this.year = detail.year
                this.tags = detail.tags
                detail.score?.let { this.score = Score.from10(it.toString()) }
            }
        }

        val realUrl = url.removePrefix("p4u:")
        Play4uApi.refreshDomain()
        mainUrl = Play4uApi.MAIN_URL
        val html = Play4uApi.page(realUrl) ?: return null
        val vars = unlockCached(realUrl, html)
        val sealKey = Play4uApi.sealKeyOf(html)

        if (realUrl.contains("/watch/")) {
            val play = vars.play ?: return null
            val item = play.item ?: return null
            if (play.ok != true) return null
            val response = newMovieLoadResponse(item.title ?: "Unknown", url, TvType.Movie, url) {
                this.posterUrl = item.poster_url?.takeIf { it.startsWith("http") }
                this.backgroundPosterUrl = item.cover_url?.takeIf { it.startsWith("http") }
                this.plot = item.overview?.takeIf { it.isNotBlank() }
                this.year = item.year()
                this.duration = item.runtime_minutes?.takeIf { it > 0 }
                this.tags = (item.categories + item.tags).filter { it.isNotBlank() }.distinct()
            }
            val actors = item.cast.orEmpty()
                .mapNotNull { p -> p.name?.takeIf { it.isNotBlank() }?.let { Actor(it, p.profile ?: "") to (p.character ?: "") } }
            if (actors.isNotEmpty()) response.addActors(actors)
            item.trailer_key?.takeIf { it.isNotBlank() }?.let { key ->
                runCatching { response.addTrailer("https://www.youtube.com/watch?v=$key") }
            }
            return response
        }

        val series = vars.series ?: return null
        val episodes = mutableListOf<Episode>()
        for ((key, season) in series.seasons) {
            val seasonNo = season.number ?: key.toIntOrNull() ?: continue
            for (info in season.episodes.values) {
                val number = info.number ?: continue
                val streamUrl = usableLink(Play4uApi.unseal(info.hls, sealKey))
                val pagePath = if (streamUrl == null) series.episodePath(seasonNo, number) else null
                if (streamUrl == null && pagePath == null) continue
                val ref = EpisodeRef(
                    u = streamUrl,
                    q = maxHeight(info.qualities)?.toString(),
                    a = info.languages.orEmpty().mapNotNull { it.name?.takeIf(String::isNotBlank) }
                        .joinToString("/").takeIf { it.isNotBlank() },
                    p = pagePath,
                    s = seasonNo,
                    e = number
                ).toJson()
                episodes.add(
                    newEpisode("p4u:$ref") {
                        this.season = seasonNo
                        this.episode = number
                        this.name = info.title?.takeIf { it.isNotBlank() } ?: "Episode $number"
                        this.posterUrl = info.still?.takeIf { it.startsWith("http") }
                        this.description = info.overview?.takeIf { it.isNotBlank() && it != "TBD" }
                        this.runTime = info.runtime?.takeIf { it > 0 }
                    }
                )
            }
        }
        if (episodes.isEmpty()) return null
        return newTvSeriesLoadResponse(series.title ?: "Unknown", url, TvType.TvSeries, episodes) {
            this.posterUrl = series.poster?.takeIf { it.startsWith("http") }
            this.backgroundPosterUrl = series.backdrop?.takeIf { it.startsWith("http") }
            this.plot = series.overview?.takeIf { it.isNotBlank() }
            this.year = series.year()
            this.showStatus = if (series.running()) ShowStatus.Ongoing else ShowStatus.Completed
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.startsWith("hdhub:")) {
            return loadHdhubLinks(data.removePrefix("hdhub:"), subtitleCallback, callback)
        }
        return loadPlay4uLinks(data.removePrefix("p4u:"), callback)
    }

    private suspend fun loadHdhubLinks(
        rawData: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val marker = "#hdhubep="
        val postUrl = if (marker in rawData) rawData.substringBefore(marker) else rawData
        val markerValue = if (marker in rawData) rawData.substringAfter(marker) else null
        val base = hdhubDomain()
        val html = HdhubSources.page(postUrl, "$base/") ?: return false
        val detail = HdhubPages.parseDetail(Jsoup.parse(html, postUrl), postUrl) ?: return false
        val entries = when (markerValue) {
            null, "pack" -> detail.packEntries
            else -> {
                val ep = markerValue.toIntOrNull()
                detail.entries.filter { it.episode == ep }.ifEmpty { detail.packEntries }
            }
        }
        if (entries.isEmpty()) return false

        val seen = Collections.synchronizedSet(mutableSetOf<String>())
        val subtitles = Collections.synchronizedSet(mutableSetOf<String>())
        val emitted = AtomicInteger(0)
        val lock = Any()

        coroutineScope {
            val gate = Semaphore(8)
            entries.map { entry ->
                async {
                    gate.withPermit {
                        try {
                            for (resolved in HdhubSources.resolveEntry(entry, base)) {
                                if (!seen.add(resolved.url)) continue
                                val resolvedHeaders: Map<String, String> =
                                    resolved.headers + ("User-Agent" to HdhubSources.UA)
                                val resolvedReferer: String =
                                    resolved.headers["Referer"] ?: "$base/"
                                val urlQ = HdhubPages.qualityOf(resolved.url)
                                val resolvedQuality = if (urlQ > 0) urlQ else entry.qualityInt
                                val link = newExtractorLink(
                                    source = name,
                                    name = "${entry.quality} ${resolved.name}".trim(),
                                    url = resolved.url,
                                    type = if (resolved.isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                                ) {
                                    this.quality = resolvedQuality
                                    this.headers = resolvedHeaders
                                    this.referer = resolvedReferer
                                }
                                synchronized(lock) { callback.invoke(link) }
                                emitted.incrementAndGet()
                                resolved.subtitle?.let { sub ->
                                    if (subtitles.add(sub)) {
                                        synchronized(lock) { subtitleCallback.invoke(newSubtitleFile("English", sub)) }
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Log.d(name, "hdhub resolve: ${e.message}")
                        }
                    }
                }
            }.awaitAll()
        }
        return emitted.get() > 0
    }

    private suspend fun loadPlay4uLinks(
        data: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val ref: EpisodeRef? = runCatching { parseJson<EpisodeRef>(data) }.getOrNull()
        val refUrl = ref?.u
        if (refUrl != null) {
            emitPlay4uLink("CineGoHD", refUrl, ref.q, ref.a, callback)
            return true
        }
        val refPath = ref?.p
        if (refPath != null) {
            val html = Play4uApi.page(refPath) ?: return false
            val vars = unlockCached(refPath, html)
            val sealKey = Play4uApi.sealKeyOf(html)
            val seasonKey = ref.s?.toString()
            val episodeKey = ref.e?.toString()
            val episodeInfo = seasonKey?.let { vars.series?.seasons?.get(it) }
                ?.episodes?.get(episodeKey)
            val link = usableLink(Play4uApi.unseal(episodeInfo?.hls, sealKey))
                ?: usableLink(Play4uApi.unseal(vars.play?.streams?.firstOrNull()?.m3u8_url, sealKey))
                ?: usableLink(vars.play?.item?.video_url.orEmpty())
                ?: return false
            val audio = episodeInfo?.languages.orEmpty()
                .mapNotNull { lang -> lang.name?.takeIf(String::isNotBlank) }
                .joinToString("/")
                .takeIf { it.isNotBlank() }
            emitPlay4uLink("CineGoHD", link, maxHeight(episodeInfo?.qualities)?.toString(), audio, callback)
            return true
        }

        val html = Play4uApi.page(data) ?: return false
        val vars = unlockCached(data, html)
        val playPayload = vars.play ?: return false
        if (playPayload.ok != true) return false
        val sealKey = Play4uApi.sealKeyOf(html)
        var emitted = false
        for (stream in playPayload.streams) {
            val link = usableLink(Play4uApi.unseal(stream.m3u8_url, sealKey))
                ?: stream.let {
                    val host = it.domain_name?.takeIf(String::isNotBlank)
                    val path = it.m3u8_path?.takeIf { p -> p.startsWith("/") }
                    if (host != null && path != null) "https://$host$path" else null
                } ?: continue
            val label = stream.label?.takeIf(String::isNotBlank) ?: "CineGoHD"
            val audio = stream.languages.orEmpty()
                .mapNotNull { lang -> lang.name?.takeIf(String::isNotBlank) }
                .joinToString("/")
                .takeIf { it.isNotBlank() }
            val quality = maxHeight(stream.qualities)?.toString()
            emitPlay4uLink(label, link, quality, audio, callback)
            val mirrorUrls: List<String> = mirrors(link, playPayload.rv)
            for (idx in mirrorUrls.indices) {
                emitPlay4uLink("$label Mirror ${idx + 2}", mirrorUrls[idx], quality, audio, callback)
            }
            emitted = true
        }
        if (!emitted) {
            val link = usableLink(playPayload.item?.video_url.orEmpty()) ?: return false
            emitPlay4uLink("CineGoHD", link, null, null, callback)
            val mirrorUrls: List<String> = mirrors(link, playPayload.rv)
            for (idx in mirrorUrls.indices) {
                emitPlay4uLink("CineGoHD Mirror ${idx + 2}", mirrorUrls[idx], null, null, callback)
            }
            emitted = true
        }
        return emitted
    }

    private suspend fun emitPlay4uLink(
        label: String,
        url: String,
        quality: String?,
        audio: String?,
        callback: (ExtractorLink) -> Unit
    ) {
        val linkName = buildString {
            append(label)
            quality?.let { append(" ${it}p") }
            audio?.let { append(" · $it") }
        }
        val qInt = quality?.toIntOrNull() ?: Qualities.Unknown.value
        val hdrs = Play4uApi.streamHeaders
        callback.invoke(
            newExtractorLink(
                source = name,
                name = linkName,
                url = url,
                type = ExtractorLinkType.M3U8
            ) {
                this.quality = qInt
                this.headers = hdrs
            }
        )
    }
}

