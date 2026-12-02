package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

object AnantPlayStreamExtractor {

    private val cinemetaUrl = "https://v3-cinemeta.strem.io"

    private val siteDomains = mapOf(
        "Movy" to listOf("https://movy.sx"),
        "Cinejoy" to listOf("https://cinejoy.pk"),
        "7movies" to listOf("https://7movies.to", "https://app7movies.ac"),
        "Bingr" to listOf("https://bingr.one")
    )

    private val promoRegex = Regex("""/(?:promo|promos|preroll|pre-roll|bumper|bumpers)/""")
    private val carriedRegex = Regex("""[?&][^=&]+=(https?(?::|%3A)[^&]+)""", RegexOption.IGNORE_CASE)
    private val blockedHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "adservice.google.com"
    )

    suspend fun extractFromImdb(
        imdbId: String,
        season: Int?,
        episode: Int?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val cleanImdb = imdbId.trim()
        if (!cleanImdb.startsWith("tt")) return false

        val tmdbId = resolveTmdbId(cleanImdb, season != null && episode != null)
        var foundAny = false

        for ((serverName, bases) in siteDomains) {
            val candidates = buildCandidates(serverName, bases, cleanImdb, tmdbId, season, episode)
            val refererUrl = bases.firstOrNull() ?: continue

            for (targetUrl in candidates) {
                runCatching {
                    val pageText = app.get(targetUrl, referer = refererUrl, timeout = 8).text
                    if (pageText.isBlank()) return@runCatching

                    // 1. Subtitles (.vtt / .srt)
                    extractUrls(pageText)
                        .filter { isValidHost(it) && isSubtitle(it) }
                        .distinct()
                        .forEach { subUrl ->
                            subtitleCallback.invoke(
                                SubtitleFile(
                                    lang = inferLang(subUrl),
                                    url = subUrl
                                )
                            )
                        }

                    // 2. Direct streams (.m3u8 / .mp4 / .mpd / .flv)
                    val directStreams = extractUrls(pageText)
                        .map { unwrapCarried(it) }
                        .filter { isValidHost(it) && !isPromo(it) && isStream(it) }
                        .distinct()
                        .sortedBy { streamPriority(it) }

                    directStreams.forEachIndexed { idx, streamUrl ->
                        val lower = cleanPath(streamUrl)
                        val isHls = lower.endsWith(".m3u8")
                        callback.invoke(
                            newExtractorLink(
                                source = serverName,
                                name = if (directStreams.size > 1) "$serverName #${idx + 1}" else serverName,
                                url = streamUrl,
                                type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                            ) {
                                this.referer = refererUrl
                                this.headers = mapOf("Referer" to refererUrl)
                            }
                        )
                        foundAny = true
                    }

                    // 3. Embed / iframe players via CloudStream extractors
                    val embeds = extractUrls(pageText)
                        .filter { isValidHost(it) && !isPromo(it) }
                        .filter {
                            val low = it.lowercase()
                            low.contains("/embed") ||
                                low.contains("/e/") ||
                                low.contains("/player") ||
                                low.contains("youtube.com") ||
                                low.contains("youtu.be")
                        }
                        .distinct()
                        .take(3)

                    for (embedUrl in embeds) {
                        runCatching {
                            if (loadExtractor(embedUrl, refererUrl, subtitleCallback, callback)) {
                                foundAny = true
                            }
                        }
                    }

                    if (!foundAny && (targetUrl.contains("/embed") || targetUrl.contains("/e/") || targetUrl.contains("/watch"))) {
                        runCatching {
                            if (loadExtractor(targetUrl, refererUrl, subtitleCallback, callback)) {
                                foundAny = true
                            }
                        }
                    }
                }
            }
        }

        return foundAny
    }

    private suspend fun resolveTmdbId(imdbId: String, isSeries: Boolean): String? {
        val primaryType = if (isSeries) "series" else "movie"
        val secondaryType = if (isSeries) "movie" else "series"
        return fetchTmdbIdFromMeta("$cinemetaUrl/meta/$primaryType/$imdbId.json")
            ?: fetchTmdbIdFromMeta("$cinemetaUrl/meta/$secondaryType/$imdbId.json")
    }

    private suspend fun fetchTmdbIdFromMeta(url: String): String? {
        return runCatching {
            val txt = app.get(url, timeout = 5).text
            val meta = JSONObject(txt).optJSONObject("meta") ?: return@runCatching null
            meta.optString("moviedb_id").takeIf { it.isNotBlank() }
                ?: meta.optString("tmdb").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun buildCandidates(
        serverName: String,
        bases: List<String>,
        imdbId: String,
        tmdbId: String?,
        season: Int?,
        episode: Int?
    ): List<String> {
        val urls = mutableListOf<String>()
        val isTv = season != null && episode != null

        for (base in bases) {
            val b = base.trim().trimEnd('/')
            if (!b.startsWith("http")) continue

            when (serverName.lowercase()) {
                "movy" -> {
                    if (tmdbId != null) {
                        if (isTv) {
                            urls.add("$b/tv/$tmdbId/$season/$episode")
                            urls.add("$b/watch/tv/$tmdbId/$season/$episode")
                        } else {
                            urls.add("$b/movie/$tmdbId")
                            urls.add("$b/watch/movie/$tmdbId")
                        }
                    }
                    urls.add(if (isTv) "$b/tv/$imdbId/$season/$episode" else "$b/movie/$imdbId")
                }
                "cinejoy" -> {
                    if (tmdbId != null) {
                        if (isTv) {
                            urls.add("$b/watch/tv/$tmdbId/$season/$episode")
                            urls.add("$b/tv/$tmdbId/$season/$episode")
                        } else {
                            urls.add("$b/watch/movie/$tmdbId")
                            urls.add("$b/movie/$tmdbId")
                        }
                    }
                    urls.add(if (isTv) "$b/watch/tv/$imdbId/$season/$episode" else "$b/watch/movie/$imdbId")
                }
                "7movies" -> {
                    if (isTv) {
                        urls.add("$b/tv/$imdbId/$season/$episode")
                        urls.add("$b/embed/tv/$imdbId/$season/$episode")
                        if (tmdbId != null) urls.add("$b/tv/$tmdbId/$season/$episode")
                    } else {
                        urls.add("$b/movie/$imdbId")
                        urls.add("$b/embed/movie/$imdbId")
                        if (tmdbId != null) urls.add("$b/movie/$tmdbId")
                    }
                }
                else -> {
                    urls.add(if (isTv) "$b/tv/$imdbId/$season/$episode" else "$b/movie/$imdbId")
                    if (tmdbId != null) {
                        urls.add(if (isTv) "$b/tv/$tmdbId/$season/$episode" else "$b/movie/$tmdbId")
                    }
                }
            }
        }
        return urls.distinct()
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
            plain.endsWith(".flv") ||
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
        return p.endsWith(".m3u8") || p.endsWith(".mp4") || p.endsWith(".mpd") || p.endsWith(".flv")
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

    private fun extractUrls(text: String): List<String> =
        Regex("""https?://[^\s"'<>\\]+""").findAll(text).map { it.value }.toList()
}
