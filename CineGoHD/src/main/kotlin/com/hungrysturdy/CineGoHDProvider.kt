package com.hungrysturdy

import android.util.Base64
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uSearchPage(
    val ok: Boolean? = false,
    val items: List<P4uSearchItem> = emptyList(),
    val page: Int? = 1,
    val pages: Int? = 1
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uSearchItem(
    val title: String? = null,
    val year: String? = null,
    val poster_url: String? = null,
    val media_type: String? = null,
    val watch: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uEpisodeRef(
    val u: String? = null,
    val q: String? = null,
    val a: String? = null,
    val p: String? = null,
    val s: Int? = null,
    val e: Int? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uAudioLang(val code: String? = null, val name: String? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uQuality(val slug: String? = null, val label: String? = null, val height: Int? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uPerson(val name: String? = null, val character: String? = null, val profile: String? = null)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uPlayItem(
    val title: String? = null,
    val overview: String? = null,
    val release_date: String? = null,
    val runtime_minutes: Int? = null,
    val poster_url: String? = null,
    val cover_url: String? = null,
    val video_url: String? = null,
    val tags: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val cast: List<P4uPerson>? = null,
    val trailer_key: String? = null
) {
    fun year(): Int? = release_date?.take(4)?.toIntOrNull()
}

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uStream(
    val label: String? = null,
    val m3u8_url: String? = null,
    val m3u8_path: String? = null,
    val domain_name: String? = null,
    val languages: List<P4uAudioLang>? = null,
    val qualities: List<P4uQuality>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uPlayPayload(
    val ok: Boolean? = false,
    val item: P4uPlayItem? = null,
    val streams: List<P4uStream> = emptyList(),
    val rv: List<String> = emptyList()
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uEpisodeInfo(
    val number: Int? = null,
    val title: String? = null,
    val runtime: Int? = null,
    val overview: String? = null,
    val still: String? = null,
    val hls: String? = null,
    val languages: List<P4uAudioLang>? = null,
    val qualities: List<P4uQuality>? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uSeasonInfo(
    val number: Int? = null,
    val completed: Boolean? = null,
    val episodes: Map<String, P4uEpisodeInfo> = emptyMap()
)

@JsonIgnoreProperties(ignoreUnknown = true)
private data class P4uSeriesPayload(
    val key: String? = null,
    val slug: String? = null,
    val imdb_id: String? = null,
    val title: String? = null,
    val overview: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val root: String? = null,
    val path_style: String? = null,
    val seasons: Map<String, P4uSeasonInfo> = emptyMap()
) {
    fun running(): Boolean = seasons.values.any { it.completed != true }
    fun episodePath(season: Int, episode: Int): String? {
        val id = slug ?: imdb_id ?: key ?: return null
        return if (path_style == "tt") "/$id?s=$season&ep=$episode"
        else "${root?.trimEnd('/') ?: "/series"}/$id/s-${season.toString().padStart(2, '0')}/ep-${episode.toString().padStart(2, '0')}"
    }
}

private data class HdhubCard(
    val name: String,
    val url: String,
    val poster: String?,
    val series: Boolean,
    val season: Int?
)

private data class HdhubEntry(
    val episode: Int?,
    val quality: String,
    val qualityInt: Int,
    val server: String,
    val url: String,
    val watch: Boolean
)

private data class HdhubDetail(
    val title: String,
    val poster: String?,
    val year: Int?,
    val plot: String,
    val score: Float?,
    val tags: List<String>,
    val entries: List<HdhubEntry>,
    val packEntries: List<HdhubEntry>,
    val series: Boolean,
    val season: Int?
)

private data class HdhubResolved(
    val name: String,
    val url: String,
    val headers: Map<String, String>,
    val isM3u8: Boolean,
    val subtitle: String? = null
)

private object CineGoDomainHelper {
    private val URLS = listOf(
        "https://kshitij8473.github.io/plugin-domains/domains.json",
        "https://raw.githubusercontent.com/KSHITIJ8473/plugin-domains/main/domains.json",
        "https://cdn.jsdelivr.net/gh/KSHITIJ8473/plugin-domains@main/domains.json"
    )
    @Volatile private var domains: Map<String, String> = emptyMap()
    @Volatile private var lastLoad = 0L

    suspend fun get(key: String): String? {
        val now = System.currentTimeMillis()
        if (domains.isEmpty() || now - lastLoad > 5 * 60_000L) {
            for (u in URLS) {
                try {
                    val rawText = app.get(u, timeout = 5L).text
                    val parsed: Map<String, String> = parseJson(rawText)
                    val cleaned = mutableMapOf<String, String>()
                    for ((k, v) in parsed) {
                        val trimmed = v.trim().trim('"', '\'').trimEnd('/')
                        if (k.isNotBlank() && trimmed.isNotBlank()) {
                            cleaned[k] = trimmed
                        }
                    }
                    if (cleaned.isNotEmpty()) {
                        domains = cleaned
                        lastLoad = now
                        break
                    }
                } catch (_: Exception) {
                }
            }
        }
        return domains[key] ?: domains["${key}_url"] ?: domains["justplay_$key"]
    }
}

private object CineGoPlay4u {
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36"
    @Volatile var mainUrl = "https://play4u.org"
        private set

    val streamHeaders: Map<String, String>
        get() = mapOf("Referer" to "$mainUrl/", "Origin" to mainUrl)

    suspend fun refreshDomain() {
        CineGoDomainHelper.get("play4u")?.takeIf { it.contains("play4u") }?.let { mainUrl = it }
    }

    fun unseal(value: String?, key: String = "pa4u-stream-seal-v1"): String {
        if (value.isNullOrBlank() || !value.startsWith("pa!~")) return value.orEmpty()
        var b64 = value.substring(4).replace('-', '+').replace('_', '/')
        when (b64.length % 4) {
            1 -> return ""
            2 -> b64 += "=="
            3 -> b64 += "="
        }
        return try {
            val raw = Base64.decode(b64, Base64.NO_WRAP)
            val kb = key.toByteArray(Charsets.UTF_8)
            val sb = StringBuilder(raw.size)
            for (i in raw.indices) sb.append(((raw[i].toInt() and 0xFF) xor (kb[i % kb.size].toInt() and 0xFF)).toChar())
            val out = sb.toString()
            if (out.any { it.code < 0x20 || it.code > 0x7E }) "" else out
        } catch (_: Exception) {
            ""
        }
    }

    fun sealKeyOf(html: String): String =
        Regex("""window\.__PA_SEAL_KEY__\s*=\s*"([^"]*)"""").find(html)?.groupValues?.get(1)
            ?.takeIf { it.isNotBlank() } ?: "pa4u-stream-seal-v1"

    fun extractVar(html: String, name: String): String? {
        val marker = "window.$name = "
        val at = html.indexOf(marker)
        if (at < 0) return null
        var start = html.indexOf('=', at) + 1
        while (start < html.length && html[start].isWhitespace()) start++
        if (start >= html.length || html[start] != '{') return null
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until html.length) {
            val c = html[i]
            if (esc) { esc = false; continue }
            when (c) {
                '\\' -> esc = true
                '"' -> inStr = !inStr
                '{', '[' -> if (!inStr) depth++
                '}', ']' -> if (!inStr && --depth == 0) return html.substring(start, i + 1)
            }
        }
        return null
    }

    suspend fun page(path: String): String? {
        val target = if (path.startsWith("http")) path else "$mainUrl$path"
        return try {
            val res = app.get(
                target,
                headers = mapOf("User-Agent" to UA, "Referer" to "$mainUrl/"),
                timeout = 25L
            )
            if (res.isSuccessful) res.text else null
        } catch (_: Exception) {
            null
        }
    }

    suspend fun search(query: String?, page: Int, type: String? = null, genre: String? = null, industry: String? = null): P4uSearchPage? {
        val url = buildString {
            append("$mainUrl/api/search.php?q=").append(URLEncoder.encode(query ?: "", "UTF-8"))
            append("&page=").append(page.coerceAtLeast(1)).append("&per_page=24")
            type?.let { append("&type=").append(it) }
            genre?.let { append("&genre=").append(it) }
            industry?.let { append("&industry=").append(it) }
        }
        return try {
            val res = app.get(url, headers = mapOf("User-Agent" to UA, "Referer" to "$mainUrl/"), timeout = 20L)
            if (res.isSuccessful) parseJson<P4uSearchPage>(res.text) else null
        } catch (_: Exception) {
            null
        }
    }
}

private object CineGoHdhub {
    const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val FALLBACK = "https://new17.hdhub4u.cl"
    private val statusHosts = listOf(
        "https://h4.suncdn.org/host/",
        "https://points.topapii.com/host/",
        "https://ml.theapii.org/host/",
        "https://dns.pingora.fyi/v2/host",
        "https://cdn.hub4u.cloud/host/"
    )
    private val watchHosts = listOf("playdrive", "play4u", "hdstream4u", "vidaraa", "hubstream", "turboembed")
    private val downloadHosts = listOf("hubcdn", "hubdrive", "hubcloud", "greenmotors", "hblinks", "4khdhub")
    private val junkRegex = Regex(
        """(?i)sugarke|parklogic|linkrit|telegram|t\.me|whatsapp|imdb\.com|youtube\.com|image\.tmdb|hubcloud\.fans"""
    )

    fun headers(referer: String? = null): Map<String, String> = buildMap {
        put("User-Agent", UA)
        put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        if (referer != null) put("Referer", referer)
    }

    suspend fun domain(): String {
        CineGoDomainHelper.get("hdhub4u")?.let { return it }
        for (host in statusHosts) {
            try {
                val res = app.get(host, headers = headers("https://hdhub4u.hot/"), timeout = 8_000L)
                val enc = JSONObject(res.text).optString("c")
                if (enc.isNotBlank()) {
                    val decoded = String(Base64.decode(enc, Base64.DEFAULT), Charsets.UTF_8).substringBefore("?").trim()
                    if (decoded.startsWith("http")) return decoded.trimEnd('/')
                }
            } catch (_: Exception) {
            }
        }
        return FALLBACK
    }

    suspend fun page(url: String, referer: String? = null): String? = try {
        val res = app.get(url, headers = headers(referer), timeout = 30_000L)
        if (res.isSuccessful) res.text else null
    } catch (_: Exception) {
        null
    }

    private fun hostOf(url: String): String = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")

    fun looksLikeSeries(raw: String): Boolean = Regex(
        """(?i)\bseason\s*\d|\bS\d{1,2}\s*[- ]?[xE]|\bepisodes?\b|\bweb[- ]series\b|\bfull series\b"""
    ).containsMatchIn(raw)

    fun seasonOf(raw: String): Int? =
        Regex("""(?i)season\s*[-]?\s*0*(\d{1,2})""").find(raw)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""(?i)\bS(\d{1,2})\s*[- ]?E""").find(raw)?.groupValues?.get(1)?.toIntOrNull()

    private fun episodeOf(raw: String): Int? =
        Regex("""(?i)\b(?:episode|ep|E)\s*[-]?\s*0*(\d{1,3})\b""").find(raw)?.groupValues?.get(1)?.toIntOrNull()

    fun qualityOf(label: String?): Int {
        if (label.isNullOrBlank()) return 0
        Regex("""(\d{3,4})\s*[pP]""").find(label)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        val low = label.lowercase()
        return when {
            "2160" in low || "4k" in low -> 2160
            "1080" in low -> 1080
            "720" in low -> 720
            "480" in low -> 480
            else -> 0
        }
    }

    fun titleOf(raw: String): String = raw
        .replace(Regex("""^\s*\[[^\]]{0,40}\]\s*"""), "")
        .split("|").first().split("[").first()
        .replace(Regex("""(?i)\s+(?:web-?dl|blu-?ray|1080p|720p|480p|4k|hindi|dual audio)\b.*$"""), "")
        .replace(Regex("""\s+"""), " ").trim()

    fun parseCards(doc: Document, base: String): List<HdhubCard> = doc.select("ul.recent-movies li.thumb").mapNotNull { li ->
        val link = li.selectFirst("figure a[href]") ?: return@mapNotNull null
        val href = link.absUrl("href").ifBlank { link.attr("href") }.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val img = li.selectFirst("img.nx-poster")
        val rawTitle = img?.attr("alt")?.trim().orEmpty().ifBlank { li.selectFirst("figcaption p")?.text()?.trim().orEmpty() }
        if (rawTitle.isBlank()) return@mapNotNull null
        val poster = img?.attr("src")?.takeIf { it.startsWith("http") }
        val absUrl = if (href.startsWith("http")) href else runCatching { URI(base).resolve(href).toString() }.getOrDefault(href)
        HdhubCard(titleOf(rawTitle), absUrl, poster, looksLikeSeries(rawTitle), seasonOf(rawTitle))
    }.distinctBy { it.url }

    fun parseDetail(doc: Document, pageUrl: String): HdhubDetail? {
        val rawTitle = doc.selectFirst("h1")?.text()?.trim() ?: return null
        val title = titleOf(rawTitle).ifBlank { return null }
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.startsWith("http") }
        val year = Regex("""\(((?:19|20)\d{2})\)""").find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()
        val plot = doc.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty()
        val score = Regex("""(?i)imdb\s*[:\-]?\s*(\d(?:\.\d)?)""").find(doc.text())?.groupValues?.get(1)?.toFloatOrNull()
        val tags = doc.select("a[rel=category tag]").map { it.text().trim() }.filter { it.isNotBlank() }.take(5)
        val content = doc.selectFirst("section.left-wrapper") ?: doc.selectFirst(".entry-content") ?: doc.body()
        var section = "pack"
        var curEp: Int? = null
        val entries = mutableListOf<HdhubEntry>()

        for (el in content.select("h2, h3, h4, h5, a[href]")) {
            if (el.tagName().startsWith("h")) {
                val low = el.text().lowercase()
                if ("episode" in low) {
                    section = "episode"
                    curEp = episodeOf(low)
                } else if ("download" in low) {
                    section = "pack"
                    curEp = null
                }
            } else {
                val href = (el as Element).absUrl("href").ifBlank { el.attr("href") }
                val txt = el.text().trim()
                if (!href.startsWith("http") || junkRegex.containsMatchIn(href) || txt.isBlank()) continue
                val h = hostOf(href)
                val isWatch = watchHosts.any { it in h } || "watch" in txt.lowercase()
                val isDl = downloadHosts.any { it in h }
                if (!isWatch && !isDl) continue
                val ep = if (section == "episode") (episodeOf(txt) ?: curEp) else null
                val q = qualityOf(txt).takeIf { it > 0 } ?: qualityOf(rawTitle).takeIf { it > 0 } ?: 1080
                entries.add(HdhubEntry(ep, "${q}p", q, h.substringBefore('.'), href, isWatch))
            }
        }
        val epEntries = entries.filter { it.episode != null }.distinctBy { "${it.url}|${it.episode}" }
        val packEntries = entries.filter { it.episode == null }.distinctBy { it.url }
        val series = looksLikeSeries(rawTitle) || seasonOf(rawTitle) != null || epEntries.isNotEmpty()
        return HdhubDetail(title, poster, year, plot, score, tags, epEntries, packEntries, series, seasonOf(rawTitle) ?: if (series) 1 else null)
    }

    suspend fun resolveEntry(entry: HdhubEntry, base: String): List<HdhubResolved> {
        val h = hostOf(entry.url)
        return when {
            "vidaraa" in h -> {
                val code = entry.url.substringBefore("?").trimEnd('/').substringAfterLast('/')
                if (code.isBlank()) emptyList() else try {
                    val body = JSONObject().put("filecode", code).put("device", "android").toString()
                        .toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
                    val res = app.post("https://vidaraa.cc/api/stream", headers = headers(entry.url), requestBody = body, timeout = 20_000L)
                    val stream = JSONObject(res.text).optString("streaming_url")
                    if (stream.startsWith("http")) listOf(HdhubResolved("Vidaraa", stream, mapOf("Referer" to "https://vidaraa.cc/"), true)) else emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
            }
            "hubstream" in h -> {
                val hash = entry.url.substringAfter("#", "").substringBefore("&")
                if (hash.isBlank()) emptyList() else try {
                    val res = app.get("https://hubstream.art/api/public/resolve?file1=" + URLEncoder.encode(hash, "UTF-8"), timeout = 20_000L)
                    val target = JSONObject(res.text).optString("url")
                    if (target.startsWith("http")) listOf(HdhubResolved("HubStream", target, mapOf("Referer" to base), target.contains(".m3u8"))) else emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
            }
            else -> listOf(
                HdhubResolved(
                    entry.server.ifBlank { "Server" },
                    entry.url,
                    mapOf("Referer" to base),
                    entry.url.contains(".m3u8", true)
                )
            )
        }
    }
}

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
        "p4u:genre=action" to "Action",
        "p4u:genre=thriller" to "Thriller",
        "hdhub:trending" to "Trending (HDHub4u)",
        "hdhub:/category/hindi-dubbed/" to "Hindi Dubbed",
        "hdhub:/category/south-hindi-movies/" to "South Hindi",
        "hdhub:/category/web-series/" to "Web Series"
    )

    private val playCache = ConcurrentHashMap<String, P4uPlayPayload?>()
    private val seriesCache = ConcurrentHashMap<String, P4uSeriesPayload?>()

    private fun parsePlay(url: String, html: String): P4uPlayPayload? {
        playCache[url]?.let { return it }
        val json = CineGoPlay4u.extractVar(html, "__PA_PLAY__")
        val parsed = json?.let { runCatching { parseJson<P4uPlayPayload>(it) }.getOrNull() }
        playCache[url] = parsed
        return parsed
    }

    private fun parseSeries(url: String, html: String): P4uSeriesPayload? {
        seriesCache[url]?.let { return it }
        val json = CineGoPlay4u.extractVar(html, "__PA_SERIES__")
        val parsed = json?.let { runCatching { parseJson<P4uSeriesPayload>(it) }.getOrNull() }
        seriesCache[url] = parsed
        return parsed
    }

    private fun toP4uCard(item: P4uSearchItem): SearchResponse? {
        val watch = item.watch?.takeIf { it.startsWith("/") } ?: return null
        val poster = item.poster_url?.takeIf { it.startsWith("http") }
        val year = item.year?.take(4)?.toIntOrNull()
        return if (item.media_type == "series") {
            newTvSeriesSearchResponse(item.title ?: "Unknown", "p4u:$watch", TvType.TvSeries) {
                posterUrl = poster; this.year = year
            }
        } else {
            newMovieSearchResponse(item.title ?: "Unknown", "p4u:$watch", TvType.Movie) {
                posterUrl = poster; this.year = year
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        if (request.data.startsWith("hdhub:")) {
            val sub = request.data.removePrefix("hdhub:")
            val base = CineGoHdhub.domain()
            if (sub == "trending") {
                val res = runCatching { app.get("https://dns.pingora.fyi/v2/ping", timeout = 20_000L).text }.getOrNull() ?: return newHomePageResponse(request.name, emptyList(), false)
                val arr = runCatching { JSONObject(res).optJSONArray("tr") }.getOrNull() ?: return newHomePageResponse(request.name, emptyList(), false)
                val list = mutableListOf<SearchResponse>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val slug = obj.optString("slug")
                    val path = runCatching { URI(slug).path }.getOrNull()
                    val url = if (!path.isNullOrBlank()) "$base$path" else slug
                    val title = CineGoHdhub.titleOf(obj.optString("name"))
                    if (title.isBlank() || !url.startsWith("http")) continue
                    val poster = obj.optString("image").takeIf { it.startsWith("http") }
                    val isSeries = obj.optBoolean("is_show", false) || CineGoHdhub.looksLikeSeries(obj.optString("name"))
                    list.add(if (isSeries) newTvSeriesSearchResponse(title, "hdhub:$url", TvType.TvSeries) { posterUrl = poster } else newMovieSearchResponse(title, "hdhub:$url", TvType.Movie) { posterUrl = poster })
                }
                return newHomePageResponse(request.name, list, false)
            }
            val clean = sub.trimEnd('/')
            val url = if (page <= 1) "$base$clean/" else "$base$clean/page/$page/"
            val doc = CineGoHdhub.page(url, "$base/")?.let { Jsoup.parse(it, url) } ?: return newHomePageResponse(request.name, emptyList(), false)
            val items = CineGoHdhub.parseCards(doc, base).map { card ->
                if (card.series) newTvSeriesSearchResponse(card.name, "hdhub:${card.url}", TvType.TvSeries) { posterUrl = card.poster }
                else newMovieSearchResponse(card.name, "hdhub:${card.url}", TvType.Movie) { posterUrl = card.poster }
            }
            return newHomePageResponse(request.name, items, items.size >= 10)
        }

        CineGoPlay4u.refreshDomain()
        mainUrl = CineGoPlay4u.mainUrl
        val raw = request.data.removePrefix("p4u:")
        val map = raw.split('&').mapNotNull {
            val idx = it.indexOf('=')
            if (idx > 0) it.substring(0, idx) to it.substring(idx + 1) else null
        }.toMap()
        val res = CineGoPlay4u.search(null, page, map["type"], map["genre"], map["industry"]) ?: return null
        val items = res.items.mapNotNull(::toP4uCard)
        return newHomePageResponse(request.name, items, items.isNotEmpty() && (res.page ?: page) < (res.pages ?: 1))
    }

    override suspend fun search(query: String): List<SearchResponse> = coroutineScope {
        val p4u = async {
            runCatching {
                CineGoPlay4u.refreshDomain()
                CineGoPlay4u.search(query, 1)?.items?.mapNotNull(::toP4uCard).orEmpty()
            }.getOrDefault(emptyList())
        }
        val hdhub = async {
            runCatching {
                val base = CineGoHdhub.domain()
                val enc = URLEncoder.encode(query, "UTF-8")
                val url = "https://search.pingora.fyi/collections/post/documents/search?q=$enc&query_by=post_title,category,stars,director,imdb_id&limit=20"
                val text = app.get(url, headers = CineGoHdhub.headers("$base/"), timeout = 20_000L).text
                val hits = JSONObject(text).optJSONArray("hits") ?: return@runCatching emptyList()
                val out = mutableListOf<SearchResponse>()
                for (i in 0 until hits.length()) {
                    val doc = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                    val rawTitle = doc.optString("post_title")
                    val permalink = doc.optString("permalink")
                    if (rawTitle.isBlank() || permalink.isBlank()) continue
                    val path = runCatching { URI(permalink).path }.getOrNull()
                    val postUrl = if (!path.isNullOrBlank()) "$base$path" else permalink
                    val title = CineGoHdhub.titleOf(rawTitle).ifBlank { continue }
                    val poster = doc.optString("post_thumbnail").takeIf { it.startsWith("http") }
                    out.add(
                        if (CineGoHdhub.looksLikeSeries(rawTitle)) newTvSeriesSearchResponse(title, "hdhub:$postUrl", TvType.TvSeries) { posterUrl = poster }
                        else newMovieSearchResponse(title, "hdhub:$postUrl", TvType.Movie) { posterUrl = poster }
                    )
                }
                out
            }.getOrDefault(emptyList())
        }
        p4u.await() + hdhub.await()
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun load(url: String): LoadResponse? {
        if (url.startsWith("hdhub:")) {
            val realUrl = url.removePrefix("hdhub:")
            val base = CineGoHdhub.domain()
            val html = CineGoHdhub.page(realUrl, "$base/") ?: return null
            val detail = CineGoHdhub.parseDetail(Jsoup.parse(html, realUrl), realUrl) ?: return null
            if (detail.series) {
                val episodes = mutableListOf<Episode>()
                for ((ep, _) in detail.entries.groupBy { it.episode ?: 0 }) {
                    episodes.add(newEpisode("hdhub:$realUrl#hdhubep=$ep") {
                        name = if (ep == 0) "Special" else "Episode $ep"
                        season = detail.season ?: 1
                        episode = ep
                    })
                }
                if (detail.packEntries.isNotEmpty()) {
                    episodes.add(newEpisode("hdhub:$realUrl#hdhubep=pack") {
                        name = "Season Pack"
                        season = detail.season ?: 1
                        episode = if (detail.entries.isEmpty()) 1 else 0
                    })
                }
                if (episodes.isEmpty()) return null
                return newTvSeriesLoadResponse(detail.title, url, TvType.TvSeries, episodes) {
                    posterUrl = detail.poster; plot = detail.plot; year = detail.year; tags = detail.tags
                    detail.score?.let { score = Score.from10(it.toString()) }
                }
            }
            return newMovieLoadResponse(detail.title, url, TvType.Movie, url) {
                posterUrl = detail.poster; plot = detail.plot; year = detail.year; tags = detail.tags
                detail.score?.let { score = Score.from10(it.toString()) }
            }
        }

        val realUrl = url.removePrefix("p4u:")
        CineGoPlay4u.refreshDomain()
        mainUrl = CineGoPlay4u.mainUrl
        val html = CineGoPlay4u.page(realUrl) ?: return null
        val sealKey = CineGoPlay4u.sealKeyOf(html)

        if (realUrl.contains("/watch/")) {
            val play = parsePlay(realUrl, html) ?: return null
            val item = play.item ?: return null
            val response = newMovieLoadResponse(item.title ?: "Unknown", url, TvType.Movie, url) {
                posterUrl = item.poster_url?.takeIf { it.startsWith("http") }
                backgroundPosterUrl = item.cover_url?.takeIf { it.startsWith("http") }
                plot = item.overview?.takeIf { it.isNotBlank() }
                year = item.year()
                duration = item.runtime_minutes?.takeIf { it > 0 }
                tags = (item.categories + item.tags).filter { it.isNotBlank() }.distinct()
            }
            val actors = item.cast.orEmpty().mapNotNull { p ->
                p.name?.takeIf { it.isNotBlank() }?.let { Actor(it, p.profile ?: "") to (p.character ?: "") }
            }
            if (actors.isNotEmpty()) response.addActors(actors)
            item.trailer_key?.takeIf { it.isNotBlank() }?.let { key ->
                runCatching { response.addTrailer("https://www.youtube.com/watch?v=$key") }
            }
            return response
        }

        val series = parseSeries(realUrl, html) ?: return null
        val episodes = mutableListOf<Episode>()
        for ((key, s) in series.seasons) {
            val sNo = s.number ?: key.toIntOrNull() ?: continue
            for (ep in s.episodes.values) {
                val eNo = ep.number ?: continue
                val streamUrl = CineGoPlay4u.unseal(ep.hls, sealKey).takeIf { it.startsWith("http") }
                val pagePath = if (streamUrl == null) series.episodePath(sNo, eNo) else null
                if (streamUrl == null && pagePath == null) continue
                val topQ = ep.qualities.orEmpty().mapNotNull { it.height ?: it.slug?.removeSuffix("p")?.toIntOrNull() }.maxOrNull()
                val audio = ep.languages.orEmpty().mapNotNull { it.name?.takeIf(String::isNotBlank) }.joinToString("/").takeIf { it.isNotBlank() }
                val ref = P4uEpisodeRef(streamUrl, topQ?.toString(), audio, pagePath, sNo, eNo).toJson()
                episodes.add(newEpisode("p4u:$ref") {
                    season = sNo; episode = eNo
                    name = ep.title?.takeIf { it.isNotBlank() } ?: "Episode $eNo"
                    posterUrl = ep.still?.takeIf { it.startsWith("http") }
                    description = ep.overview?.takeIf { it.isNotBlank() && it != "TBD" }
                    runTime = ep.runtime?.takeIf { it > 0 }
                })
            }
        }
        if (episodes.isEmpty()) return null
        return newTvSeriesLoadResponse(series.title ?: "Unknown", url, TvType.TvSeries, episodes) {
            posterUrl = series.poster?.takeIf { it.startsWith("http") }
            backgroundPosterUrl = series.backdrop?.takeIf { it.startsWith("http") }
            plot = series.overview?.takeIf { it.isNotBlank() }
            showStatus = if (series.running()) ShowStatus.Ongoing else ShowStatus.Completed
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (data.startsWith("hdhub:")) {
            val raw = data.removePrefix("hdhub:")
            val marker = "#hdhubep="
            val postUrl = if (marker in raw) raw.substringBefore(marker) else raw
            val markerVal = if (marker in raw) raw.substringAfter(marker) else null
            val base = CineGoHdhub.domain()
            val html = CineGoHdhub.page(postUrl, "$base/") ?: return false
            val detail = CineGoHdhub.parseDetail(Jsoup.parse(html, postUrl), postUrl) ?: return false
            val entries = when (markerVal) {
                null, "pack" -> detail.packEntries
                else -> detail.entries.filter { it.episode == markerVal.toIntOrNull() }.ifEmpty { detail.packEntries }
            }
            if (entries.isEmpty()) return false
            val seen = Collections.synchronizedSet(mutableSetOf<String>())
            val emitted = AtomicInteger(0)
            val lock = Any()
            coroutineScope {
                val gate = Semaphore(8)
                entries.map { entry ->
                    async {
                        gate.withPermit {
                            try {
                                for (resolved in CineGoHdhub.resolveEntry(entry, base)) {
                                    if (!seen.add(resolved.url)) continue
                                    val link = newExtractorLink(
                                        source = name,
                                        name = "${entry.quality} ${resolved.name}".trim(),
                                        url = resolved.url,
                                        type = if (resolved.isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                                    ) {
                                        quality = entry.qualityInt
                                        headers = resolved.headers + ("User-Agent" to CineGoHdhub.UA)
                                        referer = resolved.headers["Referer"] ?: "$base/"
                                    }
                                    synchronized(lock) { callback(link) }
                                    emitted.incrementAndGet()
                                    resolved.subtitle?.let { sub ->
                                        val subFile = newSubtitleFile("English", sub)
                                        synchronized(lock) { subtitleCallback(subFile) }
                                    }
                                }
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                Log.d(name, "hdhub: ${e.message}")
                            }
                        }
                    }
                }.awaitAll()
            }
            return emitted.get() > 0
        }

        val raw = data.removePrefix("p4u:")
        val ref = runCatching { parseJson<P4uEpisodeRef>(raw) }.getOrNull()
        if (ref?.u != null) {
            emitP4u("CineGoHD", ref.u, ref.q, ref.a, callback)
            return true
        }
        val targetUrl = ref?.p ?: raw
        val html = CineGoPlay4u.page(targetUrl) ?: return false
        val sealKey = CineGoPlay4u.sealKeyOf(html)
        val play = parsePlay(targetUrl, html)
        var emitted = false
        for (st in play?.streams.orEmpty()) {
            val link = CineGoPlay4u.unseal(st.m3u8_url, sealKey).takeIf { it.startsWith("http") }
                ?: st.domain_name?.takeIf { it.isNotBlank() }?.let { d ->
                    st.m3u8_path?.takeIf { it.startsWith("/") }?.let { p -> "https://$d$p" }
                } ?: continue
            val audio = st.languages.orEmpty().mapNotNull { it.name?.takeIf(String::isNotBlank) }.joinToString("/").takeIf { it.isNotBlank() }
            val q = st.qualities.orEmpty().mapNotNull { it.height ?: it.slug?.removeSuffix("p")?.toIntOrNull() }.maxOrNull()?.toString()
            emitP4u(st.label?.ifBlank { "CineGoHD" } ?: "CineGoHD", link, q, audio, callback)
            emitted = true
        }
        if (!emitted) {
            val fallback = play?.item?.video_url?.takeIf { it.startsWith("http") } ?: return false
            emitP4u("CineGoHD", fallback, null, null, callback)
            emitted = true
        }
        return emitted
    }

    private suspend fun emitP4u(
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
        callback(
            newExtractorLink(
                source = name,
                name = linkName,
                url = url,
                type = if (url.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.quality = quality?.toIntOrNull() ?: Qualities.Unknown.value
                headers = CineGoPlay4u.streamHeaders
            }
        )
    }
}

