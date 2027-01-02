package com.hungrysturdy

import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.base64Decode
import com.lagradost.cloudstream3.extractors.DoodLaExtractor
import com.lagradost.cloudstream3.extractors.StreamTape
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject

class StreamTapeTo : StreamTape() {
    override var mainUrl = "https://streamtape.to"
}

class StreamTapeSite : StreamTape() {
    override var mainUrl = "https://streamtape.site"
}

class DoodLi : DoodLaExtractor() {
    override var mainUrl = "https://dood.li"
}

class GofileExtractor : ExtractorApi() {
    override val name = "Gofile"
    override val mainUrl = "https://gofile.io"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val contentId = url.substringAfter("/d/").substringBefore("?").substringBefore("/")
        if (contentId.isBlank()) return

        val accountRes = app.post("https://api.gofile.io/accounts").text
        val token = tryParseJson<GofileAccount>(accountRes)?.data?.token ?: return

        val headers = mapOf(
            "Authorization" to "Bearer $token",
            "User-Agent" to USER_AGENT,
            "Referer" to "$mainUrl/"
        )
        val contentJson = app.get(
            "https://api.gofile.io/contents/$contentId?wt=4fd6sg89d7s6",
            headers = headers
        ).text

        val root = JSONObject(contentJson)
        if (root.optString("status") != "ok") return
        val children = root.optJSONObject("data")?.optJSONObject("children") ?: return

        val keys = children.keys()
        while (keys.hasNext()) {
            val fileObj = children.optJSONObject(keys.next()) ?: continue
            val link = fileObj.optString("link")
            val fileName = fileObj.optString("name", "Gofile Video")
            if (link.isBlank()) continue

            val quality = getQualityFromName(fileName)
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name - $fileName",
                    url = link,
                    type = if (link.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = quality
                    this.headers = mapOf(
                        "Cookie" to "accountToken=$token",
                        "User-Agent" to USER_AGENT
                    )
                }
            )
        }
    }

    data class GofileAccount(
        @JsonProperty("status") val status: String? = null,
        @JsonProperty("data") val data: GofileAccountData? = null
    )

    data class GofileAccountData(
        @JsonProperty("token") val token: String? = null
    )
}

class VoeExtractor : ExtractorApi() {
    override val name = "VOE"
    override val mainUrl = "https://voe.sx"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val headers = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to (referer ?: "$mainUrl/")
        )
        var res = app.get(url, headers = headers).text

        val redirectUrl = Regex("""window\.location\.href\s*=\s*['"]([^'"]+)['"]""")
            .find(res)?.groupValues?.get(1)
        if (!redirectUrl.isNullOrBlank()) {
            res = app.get(redirectUrl, headers = headers).text
        }

        val hlsMatch = Regex("""['"]hls['"]\s*:\s*['"]([^'"]+)['"]""").find(res)?.groupValues?.get(1)
        val mp4Match = Regex("""['"]mp4['"]\s*:\s*['"]([^'"]+)['"]""").find(res)?.groupValues?.get(1)

        val streamUrl = when {
            !hlsMatch.isNullOrBlank() -> hlsMatch
            !mp4Match.isNullOrBlank() -> mp4Match
            else -> null
        }

        if (!streamUrl.isNullOrBlank()) {
            val decoded = if (streamUrl.startsWith("http")) streamUrl else base64Decode(streamUrl)
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = decoded,
                    type = if (decoded.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = Qualities.P720.value
                }
            )
            return
        }

        val downloadLink = Regex("""href=["'](https?://[^"']+/download)["']""")
            .find(res)?.groupValues?.get(1)
        if (!downloadLink.isNullOrBlank()) {
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name (Download)",
                    url = downloadLink,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = url
                    this.quality = Qualities.Unknown.value
                }
            )
        }
    }
}

class MegaUpExtractor : ExtractorApi() {
    override val name = "MegaUp"
    override val mainUrl = "https://megaup.net"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val headers = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to (referer ?: "$mainUrl/")
        )
        val html = app.get(url, headers = headers).text

        val directUrl = Regex("""https://download\.megaup\.net/\?url=[^'"\s>]+""")
            .find(html)?.value

        if (!directUrl.isNullOrBlank()) {
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = directUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = Qualities.P1080.value
                    this.headers = headers
                }
            )
        }
    }
}

