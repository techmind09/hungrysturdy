package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

object AnantPlayStreamExtractor {

    private val cinemetaUrl = "https://v3-cinemeta.strem.io"

    private val defaultDomains = mapOf(
        "Movy" to listOf("https://movy.sx"),
        "Cinejoy" to listOf("https://cinejoy.pk"),
        "7movies" to listOf("https://7movies.to", "https://app7movies.ac"),
        "Bingr" to listOf("https://bingr.one")
    )

    private val promoRegex = Regex("""/(?:promo|promos|preroll|pre-roll|bumper|bumpers)/""")
    private val carriedRegex = Regex("""[?&][^=&]+=(https?(?::|%3A)[^&]+)""", RegexOption.IGNORE_CASE)
    private val streamRegex = Regex("""https?://[^\s"'<>\\]+\.(?:m3u8|mp4|mpd)(?:[^\s"'<>\\]*)""", RegexOption.IGNORE_CASE)
    private val subRegex = Regex("""https?://[^\s"'<>\\]+\.(?:vtt|srt)(?:[^\s"'<>\\]*)""", RegexOption.IGNORE_CASE)
    private val iframeSrcRegex = Regex("""<(?:iframe|source)\b[^>]*\bsrc=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val jsMediaFieldRegex = Regex("""["']?(?:file|src|url|hls|manifest)["']?\s*[:=]\s*["'](https?://[^"'\s\\]+(?:\.m3u8|\.mp4|\.mpd)[^"'\s\\]*)["']""", RegexOption.IGNORE_CASE)

    private val blockedHosts = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "youtu.be",
        "googlevideo.com",
        "doubleclick.net",
        "googlesyndication.com",
        "adservice.google.com"
    )

    suspend fun extractFromImdb(
        imdbId: String,
        season: Int?,
        episode: Int?,
        extraSites: List<Pair<String, List<String>>> = emptyList(),
        deeplinks: JSONObject? = null,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val cleanImdb = imdbId.trim()
        if (!Regex("""^tt\d+$""").matches(cleanImdb)) return false

        val isTv = season != null && episode != null
        val tmdbId = resolveTmdbId(cleanImdb, isTv)

        val servers = linkedMapOf<String, MutableList<String>>()
        for ((name, urls) in defaultDomains) {
            servers.getOrPut(name) { mutableListOf() }.addAll(urls)
        }
        for ((name, urls) in extraSites) {
            val cleanName = name.trim().ifBlank { "Server" }
            servers.getOrPut(cleanName) { mutableListOf() }.addAll(urls)
        }

        var anyFound = false

        for ((serverName, rawUrls) in servers.entries.take(12)) {
            val bases = rawUrls.map { it.trim().trimEnd('/') }.filter { it.startsWith("http") }.distinct()
            if (bases.isEmpty()) continue

            val candidates = buildCandidates(serverName, bases, deeplinks, cleanImdb, tmdbId, season, episode)
            val refererUrl = bases.first()

            for (targetUrl in candidates.take(3)) {
                if (fetchAndExtract(serverName, targetUrl, refererUrl, subtitleCallback, callback)) {
                    anyFound = true
                }
            }

            if (!anyFound && isPriorityServer(serverName)) {
                for (targetUrl in candidates.take(2)) {
                    if (resolveWithWebView(serverName, targetUrl, refererUrl, subtitleCallback, callback)) {
                        anyFound = true
                        break
                    }
                }
            }
        }

        return anyFound
    }

    private fun isPriorityServer(name: String): Boolean {
        val n = name.lowercase()
        return n.contains("movy") || n.contains("cinejoy") || n.contains("7movies") || n.contains("bingr")
    }

    private suspend fun fetchAndExtract(
        serverName: String,
        targetUrl: String,
        refererUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        runCatching {
            val res = app.get(targetUrl, referer = refererUrl, timeout = 8)
            if (res.code !in 200..299) return@runCatching
            val body = res.text
            if (body.isBlank()) return@runCatching

            subRegex.findAll(body)
                .map { unwrapCarried(it.value) }
                .filter { isValidHost(it) && isSubtitle(it) }
                .distinct()
                .forEach { subUrl ->
                    subtitleCallback.invoke(SubtitleFile(inferLang(subUrl), subUrl))
                }

            val foundStreams = mutableListOf<String>()
            foundStreams.addAll(streamRegex.findAll(body).map { it.value })
            foundStreams.addAll(jsMediaFieldRegex.findAll(body).map { it.groupValues[1] })

            val cleanStreams = foundStreams
                .map { unwrapCarried(it) }
                .filter { isValidHost(it) && !isPromo(it) && isStream(it) }
                .distinct()
                .sortedBy { streamPriority(it) }

            cleanStreams.forEachIndexed { idx, streamUrl ->
                val isHls = cleanPath(streamUrl).endsWith(".m3u8")
                callback.invoke(
                    newExtractorLink(
                        source = serverName,
                        name = if (cleanStreams.size > 1) "$serverName #${idx + 1}" else serverName,
                        url = streamUrl,
                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = refererUrl
                        this.headers = mapOf("Referer" to refererUrl)
                    }
                )
                found = true
            }

            val embedUrls = iframeSrcRegex.findAll(body)
                .map { unwrapCarried(it.groupValues[1]) }
                .filter { isValidHost(it) && !isPromo(it) }
                .distinct()
                .take(3)
                .toList()

            for (embedUrl in embedUrls) {
                runCatching {
                    if (loadExtractor(embedUrl, targetUrl, subtitleCallback, callback)) {
                        found = true
                    }
                }
            }
        }
        return found
    }

    private suspend fun resolveWithWebView(
        serverName: String,
        targetUrl: String,
        refererUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        runCatching {
            val resolver = WebViewResolver(
                interceptUrl = Regex("""\.(m3u8|mp4|mpd|vtt|srt)(\?|$)""", RegexOption.IGNORE_CASE),
                additionalUrls = listOf(
                    Regex("""playlist\.m3u8|index\.m3u8|master\.m3u8""", RegexOption.IGNORE_CASE)
                ),
                useOkhttp = false,
                timeout = 10_000L
            )

            val response = app.get(
                url = targetUrl,
                referer = refererUrl,
                interceptor = resolver,
                timeout = 12
            )

            val intercepted = unwrapCarried(response.url)
            if (intercepted != targetUrl && isValidHost(intercepted) && !isPromo(intercepted)) {
                if (isSubtitle(intercepted)) {
                    subtitleCallback.invoke(SubtitleFile(inferLang(intercepted), intercepted))
                } else if (isStream(intercepted)) {
                    val isHls = cleanPath(intercepted).endsWith(".m3u8")
                    callback.invoke(
                        newExtractorLink(
                            source = serverName,
                            name = serverName,
                            url = intercepted,
                            type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = refererUrl
                            this.headers = mapOf("Referer" to refererUrl)
                        }
                    )
                    found = true
                }
            }

            if (!found && response.text.isNotBlank()) {
                val streams = (streamRegex.findAll(response.text).map { it.value } +
                    jsMediaFieldRegex.findAll(response.text).map { it.groupValues[1] })
                    .map { unwrapCarried(it) }
                    .filter { isValidHost(it) && !isPromo(it) && isStream(it) }
                    .distinct()
                    .sortedBy { streamPriority(it) }
                    .toList()

                streams.forEachIndexed { idx, sUrl ->
                    val isHls = cleanPath(sUrl).endsWith(".m3u8")
                    callback.invoke(
                        newExtractorLink(
                            source = serverName,
                            name = if (streams.size > 1) "$serverName #${idx + 1}" else serverName,
                            url = sUrl,
                            type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = refererUrl
                            this.headers = mapOf("Referer" to refererUrl)
                        }
                    )
                    found = true
                }
            }
        }
        return found
    }

    private fun buildCandidates(
        serverName: String,
        bases: List<String>,
        deeplinks: JSONObject?,
        imdbId: String,
        tmdbId: String?,
        season: Int?,
        episode: Int?
    ): List<String> {
        val urls = mutableListOf<String>()
        val isTv = season != null && episode != null
        val kind = if (isTv) "tv" else "movie"

        for (base in bases) {
            val host = runCatching { URI(base).host?.removePrefix("www.") }.getOrNull()
            val rule = if (host != null && deeplinks != null) {
                deeplinks.optJSONObject(host)?.optString(kind)?.takeIf { it.isNotBlank() }
            } else null

            if (rule != null) {
                val resolved = rule
                    .replace("{imdb}", imdbId)
                    .replace("{tmdb}", tmdbId ?: imdbId)
                    .replace("{season}", season?.toString() ?: "")
                    .replace("{episode}", episode?.toString() ?: "")
                    .replace("{audio}", "sub")
                if (!resolved.contains("{")) {
                    val full = if (resolved.startsWith("http")) resolved else "$base/${resolved.trimStart('/')}"
                    urls.add(full)
                }
            }

            when (serverName.lowercase()) {
                "movy" -> {
                    if (tmdbId != null) {
                        urls.add(if (isTv) "$base/tv/$tmdbId/$season/$episode" else "$base/movie/$tmdbId")
                    }
                    urls.add(if (isTv) "$base/tv/$imdbId/$season/$episode" else "$base/movie/$imdbId")
                }
                "cinejoy" -> {
                    if (tmdbId != null) {
                        urls.add(if (isTv) "$base/watch/tv/$tmdbId/$season/$episode" else "$base/watch/movie/$tmdbId")
                    }
                    urls.add(if (isTv) "$base/watch/tv/$imdbId/$season/$episode" else "$base/watch/movie/$imdbId")
                }
                "7movies" -> {
                    urls.add(if (isTv) "$base/tv/$imdbId/$season/$episode" else "$base/movie/$imdbId")
                    if (tmdbId != null) {
                        urls.add(if (isTv) "$base/tv/$tmdbId/$season/$episode" else "$base/movie/$tmdbId")
                    }
                }
                else -> {
                    urls.add(if (isTv) "$base/tv/$imdbId/$season/$episode" else "$base/movie/$imdbId")
                }
            }
        }
        return urls.distinct()
    }

    private suspend fun resolveTmdbId(imdbId: String, isSeries: Boolean): String? {
        val primary = if (isSeries) "series" else "movie"
        val secondary = if (isSeries) "movie" else "series"
        return fetchTmdbId("$cinemetaUrl/meta/$primary/$imdbId.json")
            ?: fetchTmdbId("$cinemetaUrl/meta/$secondary/$imdbId.json")
    }

    private suspend fun fetchTmdbId(url: String): String? {
        return runCatching {
            val txt = app.get(url, timeout = 5).text
            val meta = JSONObject(txt).optJSONObject("meta") ?: return@runCatching null
            meta.optString("moviedb_id").takeIf { it.isNotBlank() }
                ?: meta.optString("tmdb").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun plainUrl(url: String): String {
        val q = url.indexOf('?')
        val h = url.indexOf('#')
        val cut = when {
            q >= 0 && h >= 0 -> minOf(q, h)
            q >= 0 -> q
            h >= 0 -> h
            else -> url.length
        }
        return url.substring(0, cut)
    }

    private fun unwrapCarried(url: String): String {
        val plain = plainUrl(url).lowercase()
        val alreadyMedia = plain.endsWith(".m3u8") ||
            plain.endsWith(".mp4") ||
            plain.endsWith(".mpd") ||
            plain.endsWith(".vtt") ||
            plain.endsWith(".srt")
        if (!alreadyMedia) {
            val match = carriedRegex.find(url)
            if (match != null) {
                val decoded = runCatching { URLDecoder.decode(match.groupValues[1], "UTF-8") }.getOrNull()
                if (decoded != null && decoded.startsWith("http", ignoreCase = true)) {
                    return decoded
                }
            }
        }
        return url
    }

    private fun cleanPath(url: String): String = plainUrl(unwrapCarried(url)).lowercase()

    private fun isPromo(url: String): Boolean = promoRegex.containsMatchIn(cleanPath(url))

    private fun isStream(url: String): Boolean {
        val p = cleanPath(url)
        return p.endsWith(".m3u8") || p.endsWith(".mp4") || p.endsWith(".mpd")
    }

    private fun isSubtitle(url: String): Boolean {
        val p = cleanPath(url)
        return p.endsWith(".vtt") || p.endsWith(".srt")
    }

    private fun isValidHost(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return false
        return blockedHosts.none { host == it || host.endsWith(".$it") }
    }

    private fun streamPriority(url: String): Int {
        val p = cleanPath(url)
        val file = p.substringAfterLast('/')
        return when {
            p.endsWith(".mpd") -> 2
            p.endsWith(".m3u8") && file.contains("master") -> 0
            else -> 1
        }
    }

    private fun inferLang(url: String): String {
        val p = cleanPath(url)
        return when {
            Regex("""(?:^|[^a-z])(hi|hin|hindi)(?:[^a-z]|$)""").containsMatchIn(p) -> "Hindi"
            Regex("""(?:^|[^a-z])(en|eng|english)(?:[^a-z]|$)""").containsMatchIn(p) -> "English"
            else -> "Subtitle"
        }
    }
}

