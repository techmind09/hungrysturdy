package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

class FMHYStreamExtractor : ExtractorApi() {
    override val name = "FMHYPlay"
    override val mainUrl = "https://bingr.one"
    override val requiresReferer = false

    companion object {
        // Sniffer.java style rules: filter promos, decode carried URLs, capture m3u8/mpd/flv & vtt/srt
        private val PROMO_REGEX = Regex("""/(promo|promos|preroll|pre-roll|bumper|bumpers)/""", RegexOption.IGNORE_CASE)
        private val CARRIED_REGEX = Regex("""[?&][^=&]+=(https?(?::|%3A)[^&]+)""", RegexOption.IGNORE_CASE)
        private val STREAM_URL_REGEX = Regex(
            """https?://[^\s"'<>\\]+\.(?:m3u8|mpd|flv)(?:\?[^\s"'<>\\]*)?""",
            RegexOption.IGNORE_CASE
        )
        private val SUBTITLE_URL_REGEX = Regex(
            """https?://[^\s"'<>\\]+\.(?:vtt|srt)(?:\?[^\s"'<>\\]*)?""",
            RegexOption.IGNORE_CASE
        )
        private val IFRAME_REGEX = Regex(
            """<iframe[^>]+src=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )

        val SUPPORTED_DOMAINS = setOf(
            "bingr.one", "bingr.st", "popcornmovies.st", "bingebox.ac",
            "atlantic.bz", "fprime.at", "shuttletv.pk", "shuttletv.me",
            "sweetfox.st", "sweetfox.app", "111flix.net", "flystream.net", "flystream.pk",
            "cinelite.xyz", "vivarium.st", "vivarium.cx",
            "arrowtv.net", "arrowtv.st", "cinezo.st", "flikhub.net",
            "cinejoy.pk", "movy.sx", "racz.to", "vumeto.live",
            "7movies.ws", "7movies.ac", "7shows.st", "catflix.mov",
            "rivestream.app", "rivestream.st", "rivestream.pro", "rivestream.cz",
            "watch.corsflix.net", "watch.corsflix.dpdns.org",
            "meowtv.ru", "flickystream.mov", "flixer.gd", "flixer.cx", "hexa.su",
            "ghostflix.st", "redflix.st", "redflix.ac", "dulo.mov",
            "spacedom.live", "bingebang.sx", "chillflix.lol", "toflix.co", "vuflix.co",
            "way2movies.vip", "way2movies.live", "moanatv.live", "lfmx.app",
            "reelix.ac", "coreflix.tv", "basement.rest",
            "aether.st", "aether.cx", "aether.ist",
            "cno.to", "beta.cno.to", "fli.cx", "nepu.io", "nepu.is", "nepu.app",
            "lemovie.site", "pressplayz.top", "arc018.stream",
            "1waves.gd", "1flex.org", "1tube.org", "anicine.live",
            "primeshows.org", "netshows.xyz", "youshows.org",
            "zetmoon.live", "fireflix4.pages.dev",
            "ntv.st", "ntvs.cx", "ntv.cx", "zlive.st", "streamsports99.is",
            "thedaddy.li", "daddylive.pk", "daddylive.mov", "daddylive.app",
            "famelack.com", "sportsbite.org", "tim-streams.com", "strmcrnr.st",
            "strmfree.pk", "strmfree.st", "ppv.st", "ppv.tj", "ppv.rw",
            "matchora.st", "matchora.pro", "crichd.at", "trend8.st"
        )

        private fun unwrapCarriedUrl(raw: String): String {
            var url = raw.replace("\\/", "/").replace("\\u0026", "&")
            val match = CARRIED_REGEX.find(url)
            if (!STREAM_URL_REGEX.containsMatchIn(url.substringBefore("?")) && match != null) {
                runCatching {
                    val decoded = URLDecoder.decode(match.groupValues[1], "UTF-8")
                    if (decoded.startsWith("http")) url = decoded
                }
            }
            return url
        }

        private fun isValidStream(url: String): Boolean {
            val cleanPath = url.substringBefore("?").substringBefore("#").lowercase(Locale.ROOT)
            return url.startsWith("http") && !PROMO_REGEX.containsMatchIn(cleanPath)
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (url.isBlank()) return
        val ref = referer ?: url
        val siteLabel = runCatching {
            URI(url).host?.removePrefix("www.") ?: name
        }.getOrDefault(name)

        // 1. Direct stream URL check
        val unwrappedInput = unwrapCarriedUrl(url)
        if (STREAM_URL_REGEX.containsMatchIn(unwrappedInput) && isValidStream(unwrappedInput)) {
            emitStream(unwrappedInput, ref, siteLabel, callback)
            return
        }

        // 2. Fetch HTML & scan for streams, subtitles, and nested iframes
        val html = runCatching {
            app.get(url, referer = ref, timeout = 10L).text
        }.getOrDefault("")

        // Subtitles (.vtt / .srt)
        SUBTITLE_URL_REGEX.findAll(html)
            .map { unwrapCarriedUrl(it.value) }
            .filter { it.startsWith("http") }
            .distinct()
            .take(6)
            .forEach { subUrl ->
                subtitleCallback.invoke(SubtitleFile("Sub", subUrl))
            }

        // Streams (.m3u8 / .mpd / .flv) sorted with "master" playlists first (Sniffer.best logic)
        val streams = STREAM_URL_REGEX.findAll(html)
            .map { unwrapCarriedUrl(it.value) }
            .filter { isValidStream(it) }
            .distinct()
            .sortedByDescending { it.substringBefore("?").contains("master", ignoreCase = true) }
            .take(5)
            .toList()

        if (streams.isNotEmpty()) {
            streams.forEach { streamUrl ->
                emitStream(streamUrl, ref, siteLabel, callback)
            }
            return
        }

        // 3. Nested <iframe> embeds
        val iframes = IFRAME_REGEX.findAll(html)
            .map { match ->
                val rawSrc = match.groupValues[1].replace("\\/", "/")
                when {
                    rawSrc.startsWith("//") -> "https:$rawSrc"
                    rawSrc.startsWith("/") -> {
                        val base = runCatching {
                            val u = URI(url)
                            "${u.scheme}://${u.host}"
                        }.getOrDefault(url)
                        "$base$rawSrc"
                    }
                    else -> rawSrc
                }
            }
            .filter { it.startsWith("http") }
            .distinct()
            .take(3)
            .toList()

        for (iframeUrl in iframes) {
            runCatching {
                loadExtractor(iframeUrl, url, subtitleCallback, callback)
            }
        }

        // 4. WebViewResolver fallback for SPA sites
        runCatching {
            withTimeoutOrNull(14_000L) {
                val resolver = WebViewResolver(
                    interceptUrl = STREAM_URL_REGEX,
                    timeout = 12_000L
                )
                val response = app.get(
                    url,
                    referer = ref,
                    interceptor = resolver,
                    timeout = 14L
                )
                val intercepted = unwrapCarriedUrl(response.url)
                if (STREAM_URL_REGEX.containsMatchIn(intercepted) && isValidStream(intercepted)) {
                    emitStream(intercepted, ref, siteLabel, callback)
                }
            }
        }
    }

    private suspend fun emitStream(
        streamUrl: String,
        refererUrl: String,
        sourceName: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val cleanPath = streamUrl.substringBefore("?").lowercase(Locale.ROOT)
        val linkType = when {
            cleanPath.endsWith(".mpd") -> ExtractorLinkType.DASH
            cleanPath.endsWith(".flv") -> ExtractorLinkType.VIDEO
            else -> ExtractorLinkType.M3U8
        }
        val label = if (cleanPath.contains("master")) "$sourceName (Auto)" else sourceName

        callback.invoke(
            newExtractorLink(
                source = sourceName,
                name = label,
                url = streamUrl,
                type = linkType
            ) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
            }
        )
    }
}

