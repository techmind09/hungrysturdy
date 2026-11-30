package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.withTimeoutOrNull

class FMHYStreamExtractor : ExtractorApi() {
    override val name = "FMHYPlay"
    override val mainUrl = "https://fmhy.net"
    override val requiresReferer = false

    companion object {
        private val STREAM_REGEX = Regex(
            """https?://[^\s"'<>]+\.(?:m3u8|mpd)(?:\?[^\s"'<>]*)?""",
            RegexOption.IGNORE_CASE
        )
        private val ANY_MEDIA_REGEX = Regex(
            """https?://[^\s"'<>]+(?:\.m3u8|\.mpd|\.m3u|playlist\.m3u8|master\.m3u8|manifest\.mpd)[^\s"'<>]*""",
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

        // 1. Direct stream URL already
        if (STREAM_REGEX.containsMatchIn(url)) {
            emitStream(url, referer ?: url, name, callback)
            return
        }

        // 2. Fast HTML / script regex scan first
        val html = runCatching {
            app.get(url, referer = referer ?: url, timeout = 10L).text
        }.getOrDefault("")

        val foundInHtml = ANY_MEDIA_REGEX.findAll(html)
            .map { it.value.replace("\\/", "/") }
            .distinct()
            .take(5)
            .toList()

        if (foundInHtml.isNotEmpty()) {
            foundInHtml.forEach { streamUrl ->
                emitStream(streamUrl, referer ?: url, name, callback)
            }
            return
        }

        // 3. Fallback: WebViewResolver to sniff .m3u8 / .mpd requests
        runCatching {
            withTimeoutOrNull(14_000L) {
                val resolver = WebViewResolver(
                    interceptUrl = STREAM_REGEX,
                    timeout = 12_000L
                )
                val response = app.get(
                    url,
                    referer = referer ?: url,
                    interceptor = resolver,
                    timeout = 14L
                )
                val candidate = response.url
                if (STREAM_REGEX.containsMatchIn(candidate)) {
                    emitStream(candidate, referer ?: url, name, callback)
                }
            }
        }
    }

    private suspend fun emitStream(
        streamUrl: String,
        refererUrl: String,
        label: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val isDash = streamUrl.contains(".mpd", ignoreCase = true)
        callback.invoke(
            newExtractorLink(
                source = label,
                name = label,
                url = streamUrl,
                type = if (isDash) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
            ) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
            }
        )
    }
}
