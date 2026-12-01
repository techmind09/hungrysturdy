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

        val unwrappedInput = unwrapCarriedUrl(url)
        if (STREAM_URL_REGEX.containsMatchIn(unwrappedInput) && isValidStream(unwrappedInput)) {
            emitStream(unwrappedInput, ref, siteLabel, callback)
            return
        }

        val html = runCatching {
            app.get(url, referer = ref, timeout = 10L).text
        }.getOrDefault("")

        SUBTITLE_URL_REGEX.findAll(html)
            .map { unwrapCarriedUrl(it.value) }
            .filter { it.startsWith("http") }
            .distinct()
            .take(6)
            .forEach { subUrl ->
                subtitleCallback.invoke(SubtitleFile("Sub", subUrl))
            }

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

        runCatching {
            withTimeoutOrNull(12_000L) {
                val resolver = WebViewResolver(
                    interceptUrl = STREAM_URL_REGEX,
                    timeout = 10_000L
                )
                val response = app.get(
                    url,
                    referer = ref,
                    interceptor = resolver,
                    timeout = 12L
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

