package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

class FlixCloud : ExtractorApi() {
    override val name = "FlixCloud"
    override val mainUrl = "https://flixcloud.cc"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val embedHeaders = mapOf(
            "Referer" to (referer ?: "https://animerulz.co.in/"),
            "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36"
        )

        val response = app.get(url, headers = embedHeaders).text

        // 1. Direct .m3u8 master playlist URLs extract karna
        val m3u8Regex = Regex("""(https?://[^\s"'<>\\]+?\.m3u8[^\s"'<>\\]*)""")
        m3u8Regex.findAll(response).map { it.groupValues[1] }.distinct().forEach { m3u8Url ->
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = m3u8Url,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = Qualities.Unknown.value
                }
            )
        }

        // 2. .vtt / .srt subtitle tracks extract karna
        val subRegex = Regex("""(https?://[^\s"'<>\\]+?\.(?:vtt|srt)[^\s"'<>\\]*)""")
        subRegex.findAll(response).map { it.groupValues[1] }.distinct().forEachIndexed { idx, subUrl ->
            subtitleCallback.invoke(
                SubtitleFile(
                    lang = "English ${idx + 1}",
                    url = subUrl
                )
            )
        }
    }
}
