package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.withTimeoutOrNull

class FMHYStreamExtractor : ExtractorApi() {
    override val name = "FMHYPlay"
    override val mainUrl = "https://v3-cinemeta.strem.io"
    override val requiresReferer = false

    companion object {
        private val STREAM_URL_REGEX = Regex(
            """https?://[^\s"'<>\\]+\.(?:m3u8|mpd)(?:\?[^\s"'<>\\]*)?""",
            RegexOption.IGNORE_CASE
        )
        private val IFRAME_REGEX = Regex(
            """<iframe[^>]+src=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (url.isBlank()) return
        val ref = referer ?: url

        // 1. Direct .m3u8 / .mpd URL
        if (STREAM_URL_REGEX.containsMatchIn(url)) {
            emitStream(url, ref, name, callback)
            return
        }

        // 2. HTML / JS source se direct stream URLs nikalna
        val html = runCatching {
            app.get(url, referer = ref, timeout = 10L).text
        }.getOrDefault("")

        val streams = STREAM_URL_REGEX.findAll(html)
            .map {
                it.value
                    .replace("\\/", "/")
                    .replace("\\u0026", "&")
            }
            .filter { it.startsWith("http") }
            .distinct()
            .take(5)
            .toList()

        if (streams.isNotEmpty()) {
            streams.forEach { streamUrl ->
                emitStream(streamUrl, ref, name, callback)
            }
            return
        }

        // 3. Nested <iframe> embeds ko built-in extractors me pass karna
        val iframes = IFRAME_REGEX.findAll(html)
            .map { match ->
                val rawSrc = match.groupValues[1].replace("\\/", "/")
                when {
                    rawSrc.startsWith("//") -> "https:$rawSrc"
                    rawSrc.startsWith("/") -> {
                        val base = runCatching {
                            val u = java.net.URI(url)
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

        // 4. WebViewResolver fallback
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
                val intercepted = response.url
                if (STREAM_URL_REGEX.containsMatchIn(intercepted)) {
                    emitStream(intercepted, ref, name, callback)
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
        val isDash = streamUrl.contains(".mpd", ignoreCase = true)
        callback.invoke(
            newExtractorLink(
                source = sourceName,
                name = sourceName,
                url = streamUrl,
                type = if (isDash) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
            ) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
            }
        )
    }
}

