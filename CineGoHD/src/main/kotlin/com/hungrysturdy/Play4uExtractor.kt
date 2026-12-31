package com.hungrysturdy

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

private const val EXTRACTOR_TAG = "CineGoHDExtractor"

open class Play4uExtractor : ExtractorApi() {
    override val name = "Play4u"
    override val mainUrl = "https://play4u.top"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val effectiveReferer = referer ?: mainUrl
        val headers = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to effectiveReferer,
            "Origin" to effectiveReferer.trimEnd('/')
        )

        try {
            val res = app.get(
                url,
                referer = effectiveReferer,
                headers = headers,
                timeout = 15
            )
            val body = res.text

            val mediaRegex = Regex(
                """https?://[^\s"'<>\\]+\.(?:m3u8|mp4|mkv)(?:\?[^\s"'<>\\]*)?""",
                RegexOption.IGNORE_CASE
            )
            val foundUrls = mediaRegex.findAll(body)
                .map { it.value.replace("\\/", "/").replace("\\u0026", "&") }
                .distinct()
                .toList()

            for (mediaUrl in foundUrls) {
                val isHls = mediaUrl.contains(".m3u8", ignoreCase = true)
                val streamHeaders = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Referer" to url,
                    "Origin" to url.substringBefore("/", url)
                )
                callback(
                    newExtractorLink(
                        source = name,
                        name = if (isHls) "$name HLS" else "$name Direct",
                        url = mediaUrl,
                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = url
                        this.quality = Qualities.Unknown.value
                        this.headers = streamHeaders
                    }
                )
            }

            if (foundUrls.isEmpty()) {
                val doc = res.document
                val iframes = doc.select("iframe[src]")
                    .map { fixUrl(it.attr("src")) }
                    .filter { it.startsWith("http") && it != url }
                    .distinct()

                for (iframeUrl in iframes) {
                    loadExtractor(iframeUrl, url, subtitleCallback, callback)
                }
            }
        } catch (e: Exception) {
            Log.e(EXTRACTOR_TAG, "Play4uExtractor error for $url: ${e.message}")
        }
    }
}

class ElysianoraExtractor : ExtractorApi() {
    override val name = "Elysianora"
    override val mainUrl = "https://elysianora.top"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val effectiveReferer = referer ?: "https://bingeapi.st/"
        val streamHeaders = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to effectiveReferer,
            "Origin" to effectiveReferer.trimEnd('/')
        )

        try {
            callback(
                newExtractorLink(
                    source = name,
                    name = "$name Multi-Audio HLS",
                    url = url,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = effectiveReferer
                    this.quality = Qualities.Unknown.value
                    this.headers = streamHeaders
                }
            )
        } catch (e: Exception) {
            Log.e(EXTRACTOR_TAG, "ElysianoraExtractor error for $url: ${e.message}")
        }
    }
}
