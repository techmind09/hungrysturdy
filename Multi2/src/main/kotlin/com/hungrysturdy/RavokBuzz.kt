package com.hungrysturdy

import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson

class RavokBuzz : ExtractorApi() {
    override val name = "RavokBuzz"
    override val mainUrl = "https://ravok.buzz"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val ref = referer ?: "https://animerulz.co.in/"
        val ua = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36"

        val pageHeaders = mapOf(
            "Referer" to ref,
            "User-Agent" to ua
        )

        val html = app.get(url, headers = pageHeaders).text.replace("\\/", "/")
        val foundStreams = linkedSetOf<String>()

        // 1. Direct .m3u8 / .mp4 check in page HTML/JS
        val streamRegex = Regex("""(https?://[^\s"'<>]+?\.(?:m3u8|mp4)[^\s"'<>]*)""")
        for (match in streamRegex.findAll(html)) {
            foundStreams.add(match.groupValues[1])
        }

        // 2. FirePlayer POST endpoint (/player/index.php?data={hash}&do=getVideo)
        val videoHash = url.substringAfter("/video/").substringBefore("?").trim('/')
        if (foundStreams.isEmpty() && videoHash.isNotBlank()) {
            val apiHeaders = mapOf(
                "Referer" to url,
                "Origin" to mainUrl,
                "User-Agent" to ua,
                "X-Requested-With" to "XMLHttpRequest"
            )
            val postRes = app.post(
                "$mainUrl/player/index.php?data=$videoHash&do=getVideo",
                headers = apiHeaders,
                data = mapOf(
                    "hash" to videoHash,
                    "r" to ref
                )
            ).text.replace("\\/", "/")

            val json = runCatching { parseJson<JsonNode>(postRes) }.getOrNull()
            if (json != null) {
                for (key in listOf("videoSource", "securedLink", "file", "url", "hls")) {
                    val v = json.path(key).asText("")
                    if (v.startsWith("http")) foundStreams.add(v)
                }
            }
            for (match in streamRegex.findAll(postRes)) {
                foundStreams.add(match.groupValues[1])
            }
        }

        for (streamUrl in foundStreams) {
            val isM3u8 = streamUrl.contains(".m3u8", ignoreCase = true)
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name (Multi)",
                    url = streamUrl,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = Qualities.Unknown.value
                }
            )
        }

        // Subtitles (.vtt / .srt)
        val subRegex = Regex("""(https?://[^\s"'<>]+?\.(?:vtt|srt)[^\s"'<>]*)""")
        val subLinks = subRegex.findAll(html).map { it.groupValues[1] }.distinct().toList()
        for ((idx, subUrl) in subLinks.withIndex()) {
            subtitleCallback.invoke(
                SubtitleFile(
                    lang = "English ${idx + 1}",
                    url = subUrl
                )
            )
        }
    }
}
