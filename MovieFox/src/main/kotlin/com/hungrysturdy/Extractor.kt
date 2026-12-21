package com.hungrysturdy

import android.content.Context
import android.util.Base64
import android.util.Log
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.extractors.DoodLaExtractor
import com.lagradost.cloudstream3.extractors.GDMirrorbot
import com.lagradost.cloudstream3.extractors.VidHidePro
import com.lagradost.cloudstream3.extractors.VidStack
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.JsUnpacker
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.M3u8Helper.Companion.generateM3u8
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val CS_EXT_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"

private const val CS_MULTI_DECRYPT_API = "https://enc-dec.app/api"

private fun extContext(): Context? =
    MovieFoxSettingsDialog.currentContext() ?: CloudStreamApp.context

private fun isExtractorAllowed(key: String): Boolean {
    val ctx = extContext() ?: return true
    return MovieFoxSettingsDialog.isExtractorEnabled(ctx, key)
}

private fun buildExtractorHeaders(
    url: String,
    referer: String?,
    origin: String? = null,
    extra: Map<String, String> = emptyMap()
): Map<String, String> {
    val headers = mutableMapOf<String, String>()
    headers["User-Agent"] = MovieFoxSettingsDialog.CF_BYPASS_UA
    headers["Accept"] = "*/*"
    referer?.takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }
    origin?.takeIf { it.isNotBlank() }?.let { headers["Origin"] = it }
    MovieFoxSettingsDialog.getCookieForDomain(extContext(), url)?.takeIf { it.isNotBlank() }?.let {
        headers["Cookie"] = it
    }
    headers.putAll(extra)
    return headers
}

private fun logExtractorError(source: String, url: String, err: Throwable, extra: String = "") {
    MovieFoxSettingsDialog.logSiteError(source, url, err, extra)
}

open class BaseJWPExtractor : ExtractorApi() {
    override var name = "BaseJWP"
    override var mainUrl = "https://example.com"
    override val requiresReferer = true

    protected open val prefKey: String = "basejwp"

    protected val defaultUserAgent: String
        get() = MovieFoxSettingsDialog.CF_BYPASS_UA

    protected fun getOrigin(targetUrl: String): String {
        return try {
            val uri = URI(targetUrl)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            mainUrl
        }
    }

    protected fun isIgnoredUrl(url: String): Boolean {
        return url.contains("preview", true) ||
            url.contains("thumb", true) ||
            url.contains("backhoemoya", true) ||
            url.contains("/cx/", true) ||
            url.contains("tiktokcdn.com", true)
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed(prefKey) || !isExtractorAllowed("basejwp")) return

        val pageReferer = referer ?: "$mainUrl/"
        val embedOrigin = getOrigin(url)
        val emittedUrls = mutableSetOf<String>()

        try {
            val pageHeaders = buildExtractorHeaders(url = url, referer = pageReferer, origin = embedOrigin)
            val responseObj = app.get(url, referer = pageReferer, headers = pageHeaders)
            val response = responseObj.text

            val streamHeaders = buildExtractorHeaders(url = url, referer = url, origin = embedOrigin)

            val contentType = responseObj.headers["Content-Type"].orEmpty()
            if (contentType.contains("mpegurl", true) || response.trimStart().startsWith("#EXTM3U")) {
                if (emittedUrls.add(url)) {
                    callback.invoke(
                        newExtractorLink(
                            source = this.name,
                            name = "${this.name} HLS",
                            url = url,
                            type = ExtractorLinkType.M3U8
                        ) {
                            this.referer = url
                            this.quality = Qualities.P1080.value
                            this.headers = streamHeaders
                        }
                    )
                }
                return
            }

            val unpacked = JsUnpacker(response).unpack() ?: response
            val combinedBuilder = StringBuilder("$response\n$unpacked")

            Regex("""["']([A-Za-z0-9+/=]{40,})["']""").findAll(response).forEach { match ->
                try {
                    val decoded = String(Base64.decode(match.groupValues[1], Base64.DEFAULT))
                    if (decoded.contains("http")) {
                        combinedBuilder.append("\n").append(decoded)
                    }
                } catch (_: Exception) {
                }
            }
            val combinedHtml = combinedBuilder.toString()

            val streamRegex = Regex(
                """["']((?:https?://|/stream_proxy\.php\?)[^"'\s<>]+?(?:\.(?:m3u8|mp4|mkv)|workers\.dev/[^"'\s<>]+|itsnitrox\.tech/[^"'\s<>]+|vibuxer\.com[^"'\s<>]*|type=hls)[^"'\s<>]*)["']""",
                RegexOption.IGNORE_CASE
            )

            val foundUrls = streamRegex.findAll(combinedHtml)
                .map { raw ->
                    val cleaned = raw.groupValues[1].replace("\\/", "/").trim()
                    if (cleaned.startsWith("/")) "$embedOrigin$cleaned" else cleaned
                }
                .distinct()
                .toList()

            for (streamUrl in foundUrls) {
                if (isIgnoredUrl(streamUrl) || !emittedUrls.add(streamUrl)) continue

                val isHls = streamUrl.contains(".m3u8", true) ||
                    streamUrl.contains("type=hls", true) ||
                    streamUrl.contains("workers.dev", true) ||
                    streamUrl.contains("itsnitrox.tech", true) ||
                    streamUrl.contains("vibuxer.com", true) ||
                    streamUrl.contains("stream_proxy.php", true)

                callback.invoke(
                    newExtractorLink(
                        source = this.name,
                        name = if (isHls) "${this.name} HLS" else this.name,
                        url = streamUrl,
                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = url
                        this.quality = Qualities.P1080.value
                        this.headers = streamHeaders
                    }
                )
            }

            val emittedSubs = mutableSetOf<String>()
            val subRegex = Regex("""["'](https?://[^"'\s<>]+\.(?:vtt|srt)(?:\?[^"'\s<>]*)?)["']""", RegexOption.IGNORE_CASE)
            subRegex.findAll(combinedHtml)
                .map { it.groupValues[1].replace("\\/", "/").trim() }
                .filter { emittedSubs.add(it) }
                .forEach { subUrl ->
                    subtitleCallback.invoke(newSubtitleFile(lang = "Hindi / English", url = subUrl))
                }
        } catch (e: Exception) {
            logExtractorError(this.name, url, e, "BaseJWP getUrl failed")
        }
    }
}

// ==========================================
// Google Drive (GDrive) Extractor
// ==========================================
open class GDriveExtractor : ExtractorApi() {
    override var name = "GDrive"
    override var mainUrl = "https://drive.google.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("gdrive")) return
        try {
            val fileId = Regex("""(?:id=|/d/|/file/d/)([a-zA-Z0-9_-]{15,})""")
                .find(url)?.groupValues?.get(1) ?: return

            val directDownloadUrl = "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = "GDrive Direct",
                    url = directDownloadUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = "https://drive.google.com/"
                    this.quality = Qualities.P1080.value
                }
            )
        } catch (e: Exception) {
            logExtractorError(this.name, url, e, "GDrive getUrl failed")
        }
    }
}

// ==========================================
// StreamTape (All Unique Mirrors)
// ==========================================
open class StreamTapeExtractor : ExtractorApi() {
    override var name = "StreamTape"
    override var mainUrl = "https://streamtape.com"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("streamtape")) return
        try {
            val normalizedUrl = url
                .replace(mainUrl, "https://streamtape.com", ignoreCase = true)
                .replace("/v/", "/e/", ignoreCase = true)
            val pageReferer = referer ?: "https://hindidrama.net/"

            val html = app.get(
                normalizedUrl,
                referer = pageReferer,
                headers = buildExtractorHeaders(normalizedUrl, pageReferer)
            ).text

            val linkRegex = Regex(
                """document\.getElementById\(['"](?:no)?robotlink['"]\)\.innerHTML\s*=\s*["']([^"']+)["']\s*\+\s*\(?["']([^"']+)["']\)?\.substring\((\d+)\)(?:\.substring\((\d+)\))?"""
            )
            val match = linkRegex.find(html)
            if (match != null) {
                val part1 = match.groupValues[1]
                var part2 = match.groupValues[2]
                val sub1 = match.groupValues[3].toIntOrNull() ?: 0
                val sub2 = match.groupValues[4].toIntOrNull() ?: 0

                if (sub1 > 0 && part2.length > sub1) part2 = part2.substring(sub1)
                if (sub2 > 0 && part2.length > sub2) part2 = part2.substring(sub2)

                var finalUrl = "$part1$part2"
                if (finalUrl.startsWith("//")) finalUrl = "https:$finalUrl"
                else if (finalUrl.startsWith("/")) finalUrl = "https:/$finalUrl"

                if (!finalUrl.contains("stream=1")) {
                    finalUrl += if (finalUrl.contains("?")) "&stream=1" else "?stream=1"
                }

                callback.invoke(
                    newExtractorLink(
                        source = this.name,
                        name = this.name,
                        url = finalUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = normalizedUrl
                        this.quality = Qualities.P1080.value
                        this.headers = buildExtractorHeaders(finalUrl, normalizedUrl)
                    }
                )
            }
        } catch (e: Exception) {
            logExtractorError(this.name, url, e, "StreamTape getUrl failed")
        }
    }
}

class StreamTapeToExtractor : StreamTapeExtractor() {
    override var mainUrl = "https://streamtape.to"
}
class StreamTapeNetExtractor : StreamTapeExtractor() {
    override var mainUrl = "https://streamtape.net"
}
class StreamTapeXyzExtractor : StreamTapeExtractor() {
    override var mainUrl = "https://streamtape.xyz"
}
class ShaveTapeExtractor : StreamTapeExtractor() {
    override var mainUrl = "https://shavetape.cash"
}
class StrCloudExtractor : StreamTapeExtractor() {
    override var mainUrl = "https://strcloud.link"
}
class StrTapeTechExtractor : StreamTapeExtractor() {
    override var mainUrl = "https://strtape.tech"
}
class StapeFunExtractor : StreamTapeExtractor() {
    override var mainUrl = "https://stape.fun"
}

// ==========================================
// Voe (All Unique Mirrors)
// ==========================================
open class VoeExtractor : BaseJWPExtractor() {
    override var name = "Voe"
    override var mainUrl = "https://voe.sx"
    override val prefKey = "voe"

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("voe")) return
        val pageReferer = referer ?: "$mainUrl/"
        try {
            val response = app.get(url, referer = pageReferer, headers = buildExtractorHeaders(url, pageReferer)).text
            val redirectUrl = Regex("""window\.location\.href\s*=\s*['"](https?://[^'"]+)['"]""")
                .find(response)?.groupValues?.get(1)
            val html = if (!redirectUrl.isNullOrBlank()) {
                app.get(redirectUrl, referer = url, headers = buildExtractorHeaders(redirectUrl, url)).text
            } else {
                response
            }

            val activeUrl = redirectUrl ?: url
            val streamHeaders = buildExtractorHeaders(url = activeUrl, referer = activeUrl, origin = getOrigin(activeUrl))

            var extractedAny = false
            val hlsB64 = Regex("""['"]hls['"]\s*:\s*['"]([A-Za-z0-9+/=]+)['"]""").find(html)?.groupValues?.get(1)
            val mp4B64 = Regex("""['"]mp4['"]\s*:\s*['"]([A-Za-z0-9+/=]+)['"]""").find(html)?.groupValues?.get(1)

            if (!hlsB64.isNullOrBlank()) {
                runCatching {
                    val decoded = String(Base64.decode(hlsB64, Base64.DEFAULT)).trim()
                    if (decoded.startsWith("http")) {
                        callback.invoke(
                            newExtractorLink(this.name, "${this.name} HLS", decoded, ExtractorLinkType.M3U8) {
                                this.referer = activeUrl
                                this.quality = Qualities.P1080.value
                                this.headers = streamHeaders
                            }
                        )
                        extractedAny = true
                    }
                }
            }

            if (!mp4B64.isNullOrBlank()) {
                runCatching {
                    val decoded = String(Base64.decode(mp4B64, Base64.DEFAULT)).trim()
                    if (decoded.startsWith("http")) {
                        callback.invoke(
                            newExtractorLink(this.name, "${this.name} MP4", decoded, ExtractorLinkType.VIDEO) {
                                this.referer = activeUrl
                                this.quality = Qualities.P1080.value
                                this.headers = streamHeaders
                            }
                        )
                        extractedAny = true
                    }
                }
            }

            if (!extractedAny) {
                super.getUrl(activeUrl, pageReferer, subtitleCallback, callback)
            }
        } catch (e: Exception) {
            logExtractorError(this.name, url, e, "Voe getUrl failed")
        }
    }
}

class VoeToExtractor : VoeExtractor() {
    override var mainUrl = "https://voe.to"
}
class VoeCoExtractor : VoeExtractor() {
    override var mainUrl = "https://voe.co"
}

// ==========================================
// Pixeldrain (.com & .dev)
// ==========================================
open class PixeldrainExtractor : ExtractorApi() {
    override var name = "Pixeldrain"
    override var mainUrl = "https://pixeldrain.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("pixeldrain")) return
        try {
            val fileId = Regex("""pixeldrain\.[a-z]+/(?:u|api/file|l)/([a-zA-Z0-9_-]+)""", RegexOption.IGNORE_CASE)
                .find(url)?.groupValues?.get(1) ?: return

            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = this.name,
                    url = "https://pixeldrain.com/api/file/$fileId?download",
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = "https://pixeldrain.com/"
                    this.quality = Qualities.P1080.value
                }
            )
        } catch (e: Exception) {
            logExtractorError(this.name, url, e, "Pixeldrain getUrl failed")
        }
    }
}

class PixeldrainDevExtractor : PixeldrainExtractor() {
    override var mainUrl = "https://pixeldrain.dev"
}

// ==========================================
// VidPrime, Nitrox, NxStreamHub, Vibuxer & Embeds
// ==========================================
class VidPrimeExtractor : BaseJWPExtractor() {
    override var name = "VidPrime"; override var mainUrl = "https://vidprime.top"; override val prefKey = "jwp_hosts"
}
class NitroxExtractor : BaseJWPExtractor() {
    override var name = "Nitrox"; override var mainUrl = "https://wts.itsnitrox.tech"; override val prefKey = "itsnitrox"
}
class NxStreamHubExtractor : BaseJWPExtractor() {
    override var name = "NxStreamHub"; override var mainUrl = "https://proxy.nxstreamhub.workers.dev"; override val prefKey = "nxstreamhub"
}
class VibuxerExtractor : BaseJWPExtractor() {
    override var name = "Vibuxer"; override var mainUrl = "https://vibuxer.com"; override val prefKey = "vibuxer"
}

class LuluVidExtractor : BaseJWPExtractor() {
    override var name = "LuluStream"; override var mainUrl = "https://luluvid.com"; override val prefKey = "jwp_embeds"
}
class LuluStreamAltExtractor : BaseJWPExtractor() {
    override var name = "LuluStream"; override var mainUrl = "https://lulustream.com"; override val prefKey = "jwp_embeds"
}
class LuluVdoExtractor : BaseJWPExtractor() {
    override var name = "LuluStream"; override var mainUrl = "https://luluvdo.com"; override val prefKey = "jwp_embeds"
}
class VidaraExtractor : BaseJWPExtractor() {
    override var name = "Vidara"; override var mainUrl = "https://vidara.to"; override val prefKey = "jwp_embeds"
}
class VidaraAltExtractor : BaseJWPExtractor() {
    override var name = "Vidara"; override var mainUrl = "https://vidara.so"; override val prefKey = "jwp_embeds"
}
class RabbitstreamExtractor : BaseJWPExtractor() {
    override var name = "Rabbitstream"; override var mainUrl = "https://rabbitstream.net"; override val prefKey = "jwp_embeds"
}
class UpCloudExtractor : BaseJWPExtractor() {
    override var name = "UpCloud"; override var mainUrl = "https://upcloud.to"; override val prefKey = "jwp_embeds"
}
class MegaCloudExtractor : BaseJWPExtractor() {
    override var name = "MegaCloud"; override var mainUrl = "https://megacloud.tv"; override val prefKey = "jwp_embeds"
}
class MegaCloudClubExtractor : BaseJWPExtractor() {
    override var name = "MegaCloud"; override var mainUrl = "https://megacloud.club"; override val prefKey = "jwp_embeds"
}
class StreamWishExtractor : BaseJWPExtractor() {
    override var name = "StreamWish"; override var mainUrl = "https://streamwish.to"; override val prefKey = "jwp_embeds"
}
class FilemoonExtractor : BaseJWPExtractor() {
    override var name = "Filemoon"; override var mainUrl = "https://filemoon.sx"; override val prefKey = "jwp_embeds"
}
class EarnVidsExtractor : BaseJWPExtractor() {
    override var name = "EarnVids"; override var mainUrl = "https://earnvids.com"; override val prefKey = "jwp_embeds"
}
class EarnVidsProExtractor : BaseJWPExtractor() {
    override var name = "EarnVids"; override var mainUrl = "https://dingtezuni.com"; override val prefKey = "jwp_embeds"
}
class UpBoltExtractor : BaseJWPExtractor() {
    override var name = "UpBolt"; override var mainUrl = "https://upbolt.to"; override val prefKey = "jwp_embeds"
}
class UpBoltTvExtractor : BaseJWPExtractor() {
    override var name = "UpBolt"; override var mainUrl = "https://upbolt.tv"; override val prefKey = "jwp_embeds"
}
class AbyssExtractor : BaseJWPExtractor() {
    override var name = "Abyss"; override var mainUrl = "https://player.abyssplayer.com"; override val prefKey = "jwp_embeds"
}
class AbyssCdnExtractor : BaseJWPExtractor() {
    override var name = "Abyss"; override var mainUrl = "https://abysscdn.com"; override val prefKey = "jwp_embeds"
}
class ShortIcuExtractor : BaseJWPExtractor() {
    override var name = "Abyss"; override var mainUrl = "https://short.icu"; override val prefKey = "jwp_embeds"
}
class LPlayGoExtractor : BaseJWPExtractor() {
    override var name = "LPlayGo"; override var mainUrl = "https://lplaygo.com"; override val prefKey = "jwp_embeds"
}
class VidMolyExtractor : BaseJWPExtractor() {
    override var name = "VidMoly"; override var mainUrl = "https://vidmoly.me"; override val prefKey = "jwp_embeds"
}
class SwVidMolyExtractor : BaseJWPExtractor() {
    override var name = "VidMoly"; override var mainUrl = "https://sw.vidmoly.me"; override val prefKey = "jwp_embeds"
}
class VidMolyToExtractor : BaseJWPExtractor() {
    override var name = "VidMoly"; override var mainUrl = "https://vidmoly.to"; override val prefKey = "jwp_embeds"
}

// =========================================================================
// HubCloud / VCloud / GDFlix / FastDL / BuzzServer / HBPlay / GoFlix
// =========================================================================
private val katCfKiller by lazy { CloudflareKiller() }

private val katBrowserHeaders = mapOf(
    "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8",
    "Accept-Language" to "en-US,en;q=0.9",
    "Cookie" to "xla=s4t"
)

private fun katGetBaseUrl(url: String): String {
    return try {
        URI(url).let { "${it.scheme}://${it.host}" }
    } catch (_: Exception) {
        url
    }
}

private fun katGetIndexQuality(str: String?): Int {
    if (str.isNullOrBlank()) return Qualities.Unknown.value
    Regex("""(\d{3,4})[pP]""").find(str)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
    val lowerStr = str.lowercase()
    return when {
        lowerStr.contains("8k") -> 4320
        lowerStr.contains("4k") -> 2160
        lowerStr.contains("2k") -> 1440
        else -> Qualities.Unknown.value
    }
}

private suspend fun katGetLatestBaseUrl(baseUrl: String, source: String): String {
    return try {
        val rawJson = app.get("https://raw.githubusercontent.com/SaurabhKaperwan/Utils/refs/heads/main/urls.json").text.trim()
        if (rawJson.startsWith("{")) {
            val mappedUrl = JSONObject(rawJson).optString(source, "")
            if (mappedUrl.isNotBlank()) return mappedUrl
        }
        baseUrl
    } catch (_: Exception) {
        baseUrl
    }
}

open class KatFastDlServer : ExtractorApi() {
    override val name = "fastdlserver"
    override var mainUrl = "https://fastdlserver.*"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val location = app.get(url, allowRedirects = false).headers["location"]
        if (location != null) {
            val unwrapped = if (location.contains("url=")) {
                runCatching { URLDecoder.decode(location.substringAfter("url=").substringBefore("&"), "UTF-8") }
                    .getOrDefault(location.substringAfter("url=").substringBefore("&"))
            } else location
            loadExtractor(unwrapped, "", subtitleCallback, callback)
        }
    }
}

open class KatHubCloudExtractor : ExtractorApi() {
    override val name = "HubCloud"
    override val mainUrl = "https://hubcloud.pw"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("hubcloud")) return
        KatServerLogic.extractHubCloudServers(url, referer, callback)
    }
}

open class VCloud : ExtractorApi() {
    override val name: String = "V-Cloud"
    override val mainUrl: String = "https://vcloud.*"
    override val requiresReferer = false

    private fun extractPxlUrl(html: String): String? {
        return Regex("""var\s+pxl\s*=\s*["']([^"']+)["']""").find(html)?.groupValues?.get(1)
    }

    private fun extractDoubleAtob(html: String): String? {
        val b64 = Regex("""var\s+url\s*=\s*atob\s*\(\s*atob\s*\(\s*['"]([^'"]+)['"]\s*\)\s*\)""")
            .find(html)?.groupValues?.get(1) ?: return null
        return runCatching {
            val first = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            String(Base64.decode(first, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull()
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val group = if (MovieFoxMaster.family(url, "vcloud")) "vcloud" else "hubcloud"
        if (!isExtractorAllowed(group)) return
        try {
            var baseUrl = katGetBaseUrl(url)
            val latestBaseUrl = if (url.contains("hubcloud", true)) {
                katGetLatestBaseUrl(baseUrl, "hubcloud")
            } else if (MovieFoxMaster.family(url, "vcloud")) {
                katGetLatestBaseUrl(baseUrl, "vcloud")
            } else baseUrl

            var newUrl = url
            if (baseUrl != latestBaseUrl && latestBaseUrl.startsWith("http")) {
                newUrl = url.replace(baseUrl, latestBaseUrl)
                baseUrl = latestBaseUrl
            }

            val doc = app.get(newUrl, headers = katBrowserHeaders, interceptor = katCfKiller).document

            var nextLink = if (newUrl.contains("/video/", true)) {
                doc.selectFirst("div.vd > center > a")?.attr("href").orEmpty()
            } else {
                val scriptTag = doc.selectFirst("script:containsData(url)")?.toString().orEmpty()
                extractDoubleAtob(scriptTag)
                    ?: Regex("""var\s+url\s*=\s*['"]([^'"]*)['"]""").find(scriptTag)?.groupValues?.get(1).orEmpty()
            }

            if (nextLink.isBlank()) return
            if (!nextLink.startsWith("http")) {
                nextLink = "${baseUrl.trimEnd('/')}/${nextLink.trimStart('/')}"
            }

            val finalResp = app.get(nextLink, headers = katBrowserHeaders, referer = newUrl, interceptor = katCfKiller)
            val document = finalResp.document
            val htmlStr = finalResp.text
            val header = document.select("div.card-header").text().trim()
            val size = document.select("i#size").text().trim()
            val quality = katGetIndexQuality(header)
            val suffix = if (header.isNotBlank() || size.isNotBlank()) " $header [$size]".trimEnd() else ""

            suspend fun emitLink(finalUrl: String, tag: String) {
                if (!finalUrl.startsWith("http")) return
                callback.invoke(
                    newExtractorLink(
                        source = "${name}$tag",
                        name = "${name}$tag$suffix",
                        url = finalUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = quality
                        this.referer = if (finalUrl.contains("pixeldrain", true)) "${katGetBaseUrl(finalUrl)}/" else ""
                    }
                )
            }

            val seen = mutableSetOf<String>()
            for (btn in document.select("h2 a.btn, div.card-body a.btn, a.btn")) {
                val href = btn.attr("href").trim()
                val text = btn.text().trim()
                if (href.isBlank()) continue

                when {
                    text.contains("FSL Server", true) && isExtractorAllowed("hubcloud") -> {
                        if (seen.add(href)) emitLink(href, " [FSL Server]")
                    }
                    text.contains("FSLv2", true) && isExtractorAllowed("hubcloud") -> {
                        if (seen.add(href)) emitLink(href, " [FSLv2 Server]")
                    }
                    (href.contains("pixeldra", true) || text.contains("PixelServer", true) || text.contains("Pixeldrain", true)) && isExtractorAllowed("pixeldrain") -> {
                        val pixelRaw = extractPxlUrl(htmlStr)?.takeIf { it.startsWith("http") } ?: href
                        if (pixelRaw.startsWith("http")) {
                            val pBase = katGetBaseUrl(pixelRaw)
                            val pId = pixelRaw.substringBefore("?").substringAfterLast("/")
                            val finalUrl = if (pixelRaw.contains("download", true) || pixelRaw.contains("/api/file/", true)) {
                                pixelRaw
                            } else {
                                "$pBase/api/file/$pId?download"
                            }
                            if (seen.add(finalUrl)) emitLink(finalUrl, " [Pixeldrain]")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            logExtractorError(name, url, e, "VCloud getUrl failed")
        }
    }
}

class HubCloudDrive : KatHubCloudExtractor() {
    override val mainUrl = "https://hubcloud.dad"
}
class HubCloudClub : KatHubCloudExtractor() {
    override val mainUrl = "https://hubcloud.club"
}
class HubCloudOne : KatHubCloudExtractor() {
    override val mainUrl = "https://hubcloud.one"
}
class GamerXYTExtractor : KatHubCloudExtractor() {
    override val name = "GamerXYT"; override val mainUrl = "https://gamerxyt.com"
}

open class KatGDFlixExtractor : ExtractorApi() {
    override val name = "GDFlix"
    override val mainUrl = "https://gdflix.*"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("gdflix")) return
        KatServerLogic.extractGdFlixServers(name, url, referer, subtitleCallback, callback)
    }
}

class GDLink : KatGDFlixExtractor() {
    override var mainUrl = "https://gdlink.*"
}
class GDFlixApp : KatGDFlixExtractor() {
    override var mainUrl = "https://new.gdflix.*"
}
class GdFlix1 : KatGDFlixExtractor() {
    override var mainUrl = "https://new1.gdflix.*"
}
class GdFlix2 : KatGDFlixExtractor() {
    override var mainUrl = "https://*.gdflix.*"
}
class GDFlixNet : KatGDFlixExtractor() {
    override var mainUrl = "https://new15.gdflix.*"
}
class GDFlixCfd : KatGDFlixExtractor() {
    override var mainUrl = "https://gdflix.cfd"
}
class GDFlixdad : KatGDFlixExtractor() {
    override var mainUrl = "https://gdflix.dad"
}
class GDFlixNew9 : KatGDFlixExtractor() {
    override var mainUrl = "https://new9.gdflix.io"
}
class GDFlixNew10 : KatGDFlixExtractor() {
    override var mainUrl = "https://new10.gdflix.io"
}

class KatPixelDrainExtractor : ExtractorApi() {
    override val name = "PixelServer"
    override val mainUrl = "https://pixeldrain.dev"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("pixeldrain")) return
        KatServerLogic.extractPixelDrain(url, getQualityFromName(referer.orEmpty()), callback)
    }
}

class KatHBPlayExtractor : ExtractorApi() {
    override val name = "HBPlay"
    override val mainUrl = "https://hbplay.pages.dev"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("buzz_hb_go")) return
        KatServerLogic.extractHbPlay(url, getQualityFromName(referer.orEmpty()), callback)
    }
}

class KatFuckingFastExtractor : ExtractorApi() {
    override val name = "BuzzServer"
    override val mainUrl = "https://fuckingfast.net"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("buzz_hb_go")) return
        KatServerLogic.extractFuckingFast(url, getQualityFromName(referer.orEmpty()), callback)
    }
}

class KatGoFlixExtractor : ExtractorApi() {
    override val name = "GoFlix"
    override val mainUrl = "https://goflix.sbs"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("buzz_hb_go")) return
        KatServerLogic.extractGoFlixMirror(url, getQualityFromName(referer.orEmpty()), subtitleCallback, callback)
    }
}

object KatServerLogic {

    private fun cleanUrl(raw: String): String {
        var cleaned = raw.replace("&amp;", "&").replace("\\/", "/").trim()
        if (cleaned.contains("fastdl-one.pages.dev") && cleaned.contains("url=")) {
            cleaned = cleaned.substringAfter("url=").substringBefore("&")
            runCatching { cleaned = URLDecoder.decode(cleaned, "UTF-8") }
        }
        return cleaned
    }

    private suspend fun parseJsonResponse(
        respText: String,
        quality: Int,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (!respText.startsWith("{") && !respText.startsWith("[")) return false
        try {
            val uFieldMatch = Regex(""""(?:u|url|download_url|link)"\s*:\s*"(https?://[^"]+)"""").find(respText)
            if (uFieldMatch != null) {
                val foundUrl = cleanUrl(uFieldMatch.groupValues[1])
                when {
                    foundUrl.contains("pixeldrain") -> extractPixelDrain(foundUrl, quality, callback)
                    foundUrl.contains("hbplay.pages.dev") -> extractHbPlay(foundUrl, quality, callback)
                    foundUrl.contains("fuckingfast.net") -> extractFuckingFast(foundUrl, quality, callback)
                    else -> {
                        callback.invoke(
                            newExtractorLink("GDFlix", "GDFlix [JSON Direct]", foundUrl, ExtractorLinkType.VIDEO) {
                                this.referer = ""
                                this.quality = quality
                            }
                        )
                    }
                }
                return true
            }

            val urlMatches = Regex("https?://[^\\s\"'<>]+").findAll(respText)
            var extracted = false
            for (m in urlMatches) {
                val foundUrl = cleanUrl(m.value)
                if (foundUrl.startsWith("http") && !foundUrl.contains("gdflix") && !foundUrl.contains("cryptonewz.online") && !foundUrl.contains("t.me")) {
                    when {
                        foundUrl.contains("pixeldrain") -> { extractPixelDrain(foundUrl, quality, callback); extracted = true }
                        foundUrl.contains("fuckingfast") -> { extractFuckingFast(foundUrl, quality, callback); extracted = true }
                        else -> {
                            callback.invoke(
                                newExtractorLink("GDFlix", "GDFlix [Task Direct]", foundUrl, ExtractorLinkType.VIDEO) {
                                    this.referer = ""
                                    this.quality = quality
                                }
                            )
                            extracted = true
                        }
                    }
                }
            }
            return extracted
        } catch (_: Exception) {
            return false
        }
    }

    suspend fun extractHubCloudServers(
        url: String,
        referer: String?,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            val cleanedInputUrl = cleanUrl(url)
            val response = app.get(cleanedInputUrl, headers = katBrowserHeaders, referer = referer, interceptor = katCfKiller)
            val respText = response.text.trim()
            if (parseJsonResponse(respText, Qualities.Unknown.value, callback)) return

            val doc = response.document
            val currentUrl = response.url.ifEmpty { cleanedInputUrl }

            val headerText = "${doc.title()} ${doc.selectFirst("div.card-header, h5, h6")?.text().orEmpty()} ${referer.orEmpty()}"
            val detectedQuality = Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE).find(headerText)?.groupValues?.get(1)
                ?.let { getQualityFromName(it) } ?: Qualities.Unknown.value

            val gamerLinkRaw = if (currentUrl.contains("hubcloud.php")) {
                currentUrl
            } else {
                doc.selectFirst("a#download, a[href*='hubcloud.php']")?.attr("href")
                    ?: Regex("""(?:href|url)\s*=\s*['"](https?://[^'"]*hubcloud\.php[^'"]*)['"]""")
                        .find(respText)?.groupValues?.get(1)
            }

            val gamerDoc = if (!gamerLinkRaw.isNullOrBlank()) {
                val finalGamerUrl = cleanUrl(gamerLinkRaw)
                val gResp = app.get(finalGamerUrl, headers = katBrowserHeaders, referer = currentUrl, interceptor = katCfKiller)
                if (parseJsonResponse(gResp.text.trim(), detectedQuality, callback)) return
                gResp.document
            } else {
                doc
            }

            val gamerRef = cleanUrl(gamerLinkRaw ?: currentUrl)

            gamerDoc.select("a#fsl, a:contains(FSL Server), a[href*='r2.cloudflarestorage.com']").forEach { a ->
                val fslUrl = cleanUrl(a.attr("href"))
                if (fslUrl.startsWith("http")) {
                    val q = if (detectedQuality != Qualities.Unknown.value) detectedQuality else getQualityFromName(fslUrl)
                    callback.invoke(
                        newExtractorLink("HubCloud", "HubCloud [FSL Server]", fslUrl, ExtractorLinkType.VIDEO) {
                            this.referer = ""
                            this.quality = q
                        }
                    )
                }
            }

            gamerDoc.select("a[href*='hbplay.pages.dev']").forEach { a ->
                extractHbPlay(cleanUrl(a.attr("href")), detectedQuality, callback)
            }

            gamerDoc.select("a#pxl-1, a[href*='pixeldrain']").forEach { a ->
                extractPixelDrain(cleanUrl(a.attr("href")), detectedQuality, callback)
            }

            gamerDoc.select("a[href*='pixel.hubcloud'], a:contains(10Gbps)").forEach { a ->
                val tenUrl = cleanUrl(a.attr("href"))
                if (tenUrl.startsWith("http")) {
                    callback.invoke(
                        newExtractorLink("HubCloud", "HubCloud [Server : 10Gbps]", tenUrl, ExtractorLinkType.VIDEO) {
                            this.referer = gamerRef
                            this.quality = detectedQuality
                        }
                    )
                }
            }

            gamerDoc.select("a#fuckingfast, a[href*='fuckingfast.net'], a:contains(Buzz Server)").forEach { a ->
                val buzzUrl = cleanUrl(a.attr("href"))
                if (buzzUrl.startsWith("http")) {
                    extractFuckingFast(buzzUrl, detectedQuality, callback)
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun extractGdFlixServers(
        sourceName: String = "GDFlix",
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            var baseUrl = katGetBaseUrl(cleanUrl(url))
            val latestBaseUrl = katGetLatestBaseUrl(baseUrl, "gdflix")

            var newUrl = cleanUrl(url)
            if (baseUrl != latestBaseUrl) {
                newUrl = newUrl.replace(baseUrl, latestBaseUrl)
                baseUrl = latestBaseUrl
            }

            val resp = app.get(newUrl, headers = katBrowserHeaders, referer = referer, interceptor = katCfKiller)
            val respText = resp.text.trim()
            if (parseJsonResponse(respText, Qualities.Unknown.value, callback)) return

            val document = resp.document
            val activeOrigin = katGetBaseUrl(resp.url.ifEmpty { newUrl })

            val fileName = document.select("ul > li.list-group-item:contains(Name)").text().substringAfter("Name : ").trim()
            val fileSize = document.select("ul > li.list-group-item:contains(Size)").text().substringAfter("Size : ").trim()

            val detectedQuality = katGetIndexQuality(fileName).takeIf { it != Qualities.Unknown.value }
                ?: Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE)
                    .find("${document.title()} ${document.text()} ${referer.orEmpty()}")
                    ?.groupValues?.get(1)?.let { getQualityFromName(it) }
                ?: Qualities.Unknown.value

            val labelSuffix = if (fileName.isNotBlank() || fileSize.isNotBlank()) " ${fileName}[${fileSize}]" else ""

            suspend fun emitGdLink(rawLink: String, server: String = "") {
                val cleaned = cleanUrl(rawLink)
                if (cleaned.isBlank() || !cleaned.startsWith("http")) return
                callback.invoke(
                    newExtractorLink(
                        source = "$sourceName$server",
                        name = "$sourceName$server$labelSuffix",
                        url = cleaned,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.quality = detectedQuality
                        this.referer = if (cleaned.contains("googleusercontent.com") || cleaned.contains("workers.dev")) "" else (resp.url.ifEmpty { newUrl })
                    }
                )
            }

            for (anchor in document.select("div.text-center a")) {
                val text = anchor.select("a").text().ifEmpty { anchor.text() }.trim()
                val link = cleanUrl(anchor.attr("href"))
                if (link.isBlank()) continue

                val resolvedLink = if (link.startsWith("http")) link else {
                    val root = if (activeOrigin.startsWith("http")) activeOrigin else baseUrl
                    "$root${if (link.startsWith("/")) "" else "/"}$link"
                }

                when {
                    text.contains("FSL V2", true) -> emitGdLink(resolvedLink, " [FSL V2]")
                    text.contains("DIRECT DL", true) || text.contains("DIRECT SERVER", true) -> emitGdLink(resolvedLink, " [Direct]")
                    text.contains("CLOUD DOWNLOAD [R2]", true) -> emitGdLink(resolvedLink, " [Cloud]")
                    text.contains("GD Index", true) -> {
                        for (cfType in listOf(1, 2)) {
                            runCatching {
                                val separator = if (resolvedLink.contains("?")) "&" else "?"
                                app.get(resolvedLink + "${separator}type=$cfType", headers = katBrowserHeaders, interceptor = katCfKiller)
                                    .document.select("a.btn-success").forEach { btn -> emitGdLink(btn.attr("href"), " [CF]") }
                            }
                        }
                    }
                    text.contains("FAST CLOUD", true) -> {
                        runCatching {
                            val cloudResp = app.get(resolvedLink, headers = katBrowserHeaders, referer = newUrl, interceptor = katCfKiller)
                            val cloudRespText = cloudResp.text.trim()
                            if (!parseJsonResponse(cloudRespText, detectedQuality, callback)) {
                                val dlink = cloudResp.document.select("div.card-body a").attr("href")
                                if (dlink.isNotBlank()) emitGdLink(dlink, " [FAST CLOUD]")
                                else extractGdFlixCloudSubpage(resolvedLink, newUrl, detectedQuality, callback)
                            }
                        }
                    }
                    resolvedLink.contains("pixeldra", true) -> {
                        val baseUrlLink = katGetBaseUrl(resolvedLink)
                        val finalURL = if (resolvedLink.contains("download", true)) resolvedLink
                        else "$baseUrlLink/api/file/${resolvedLink.substringAfterLast("/").substringBefore("?")}?download"
                        emitGdLink(finalURL, " [Pixeldrain]")
                    }
                    text.contains("Instant DL", true) -> {
                        runCatching {
                            val instantLoc = app.get(resolvedLink, headers = katBrowserHeaders, allowRedirects = false).headers["location"]
                            val instantLink = if (!instantLoc.isNullOrBlank()) {
                                if (instantLoc.contains("url=")) {
                                    runCatching { URLDecoder.decode(instantLoc.substringAfter("url=").substringBefore("&"), "UTF-8") }
                                        .getOrDefault(instantLoc.substringAfter("url=").substringBefore("&"))
                                } else instantLoc
                            } else ""
                            if (instantLink.isNotBlank()) emitGdLink(instantLink, " [Instant Download]")
                            else resolveInstantDl(resolvedLink, newUrl, detectedQuality, callback)
                        }
                    }
                    text.contains("GoFile", true) -> {
                        runCatching {
                            app.get(resolvedLink, headers = katBrowserHeaders, interceptor = katCfKiller).document
                                .select(".row .row a").forEach { gofileAnchor ->
                                    val gLink = cleanUrl(gofileAnchor.attr("href"))
                                    if (gLink.contains("gofile", true)) loadExtractor(gLink, "", subtitleCallback, callback)
                                }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun resolveInstantDl(instantUrl: String, refererUrl: String, quality: Int, callback: (ExtractorLink) -> Unit) {
        runCatching {
            val resp = app.get(instantUrl, headers = katBrowserHeaders, referer = refererUrl, interceptor = katCfKiller)
            if (parseJsonResponse(resp.text.trim(), quality, callback)) return
            val finalPageUrl = cleanUrl(resp.url.ifEmpty { instantUrl })
            if (finalPageUrl.contains("googleusercontent.com") || finalPageUrl.contains("r2.cloudflarestorage.com") || finalPageUrl.contains("workers.dev")) {
                callback.invoke(newExtractorLink("GDFlix", "GDFlix [Instant DL 10Gbps]", finalPageUrl, ExtractorLinkType.VIDEO) {
                    this.referer = ""; this.quality = quality
                })
                return
            }
            val directGoogleUrl = resp.document.selectFirst("a[href*='googleusercontent.com'], a:contains(Download Here)")?.attr("href")
                ?: Regex("""https?://[^\s"'<>\\]*googleusercontent\.com/[^\s"'<>\\]+""").find(resp.text)?.value
            if (!directGoogleUrl.isNullOrBlank()) {
                callback.invoke(newExtractorLink("GDFlix", "GDFlix [Instant DL 10Gbps]", cleanUrl(directGoogleUrl), ExtractorLinkType.VIDEO) {
                    this.referer = ""; this.quality = quality
                })
            }
        }
    }

    private suspend fun extractGdFlixCloudSubpage(cloudUrl: String, refererUrl: String, quality: Int, callback: (ExtractorLink) -> Unit) {
        runCatching {
            val resp = app.get(cloudUrl, headers = katBrowserHeaders, referer = refererUrl, interceptor = katCfKiller)
            if (parseJsonResponse(resp.text.trim(), quality, callback)) return
            val emitted = mutableSetOf<String>()
            resp.document.select("a[href*='workers.dev'], a:contains(CLOUD RESUME DOWNLOAD), a:contains(Download)").forEach { a ->
                val workersUrl = cleanUrl(a.attr("href"))
                if (workersUrl.startsWith("http") && !workersUrl.contains("gdflix") && emitted.add(workersUrl)) {
                    callback.invoke(newExtractorLink("GDFlix", "GDFlix [Cloud Resume]", workersUrl, ExtractorLinkType.VIDEO) {
                        this.referer = ""; this.quality = quality
                    })
                }
            }
        }
    }

    suspend fun extractPixelDrain(url: String, quality: Int, callback: (ExtractorLink) -> Unit) {
        val cleaned = cleanUrl(url)
        val fileId = cleaned.substringAfter("/u/").substringAfter("/file/").substringBefore("?").substringBefore("/")
        if (fileId.isNotBlank()) {
            val host = if (cleaned.contains("pixeldrain.dev")) "https://pixeldrain.dev" else "https://pixeldrain.com"
            callback.invoke(
                newExtractorLink("PixelServer", "PixelServer [Direct]", "$host/api/file/$fileId?download", ExtractorLinkType.VIDEO) {
                    this.referer = "$host/"
                    this.quality = quality
                }
            )
        }
    }

    suspend fun extractHbPlay(url: String, quality: Int, callback: (ExtractorLink) -> Unit) {
        val cleaned = cleanUrl(url)
        val encodedU = cleaned.substringAfter("u=", "").substringBefore("&").trim()
        if (encodedU.isNotBlank()) {
            runCatching {
                val decodedBytes = runCatching { Base64.decode(encodedU, Base64.DEFAULT) }
                    .getOrElse { Base64.decode(encodedU, Base64.URL_SAFE) }
                val decodedUrl = cleanUrl(String(decodedBytes))
                if (decodedUrl.startsWith("http")) {
                    val finalQuality = if (quality != Qualities.Unknown.value) quality else getQualityFromName(decodedUrl)
                    callback.invoke(
                        newExtractorLink("HBPlay", "HubCloud [HBPlay Watch Online]", decodedUrl, ExtractorLinkType.VIDEO) {
                            this.referer = ""
                            this.quality = finalQuality
                        }
                    )
                }
            }
        }
    }

    suspend fun extractFuckingFast(url: String, quality: Int, callback: (ExtractorLink) -> Unit) {
        runCatching {
            val cleaned = cleanUrl(url)
            val responseText = app.get(cleaned, headers = katBrowserHeaders, interceptor = katCfKiller).text
            val directLink = Regex("""window\.open\(["'](https?://fuckingfast\.net/dl/[^"']+)["']\)""")
                .find(responseText)?.groupValues?.get(1)
                ?: Regex("""["'](https?://fuckingfast\.net/dl/[^"']+)["']""").find(responseText)?.groupValues?.get(1)
            if (!directLink.isNullOrBlank()) {
                callback.invoke(
                    newExtractorLink("BuzzServer", "HubCloud [Buzz Server]", cleanUrl(directLink), ExtractorLinkType.VIDEO) {
                        this.referer = cleaned
                        this.quality = quality
                    }
                )
            }
        }
    }

    suspend fun extractGoFlixMirror(
        url: String,
        quality: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        runCatching {
            val cleaned = cleanUrl(url)
            val doc = app.get(cleaned, headers = katBrowserHeaders, interceptor = katCfKiller).document
            doc.select("a[href]").forEach { a ->
                val href = cleanUrl(a.attr("href"))
                if (href.startsWith("http") && !href.contains("goflix.sbs") && !href.contains("t.me")) {
                    when {
                        href.contains("pixeldrain") -> extractPixelDrain(href, quality, callback)
                        href.contains("fuckingfast") -> extractFuckingFast(href, quality, callback)
                        else -> loadExtractor(href, cleaned, subtitleCallback, callback)
                    }
                }
            }
        }
    }
}

// =========================================================================
// CINESTREAM EXTRACTORS (Merged from CineStream Extractors.kt)
// =========================================================================

class Streameeeeee : Videostr() {
    override var name = "Streameeeeee"
    override var mainUrl = "https://streameeeeee.site"
}

open class Videostr : ExtractorApi() {
    override val name = "Videostr"
    override val mainUrl = "https://videostr.net"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("jwp_embeds")) return
        val mainHeaders = mapOf(
            "User-Agent" to CS_EXT_UA,
            "Accept" to "*/*",
            "Accept-Language" to "en-US,en;q=0.5",
            "Origin" to mainUrl,
            "Referer" to "$mainUrl/",
            "Connection" to "keep-alive"
        )
        val headers = mapOf(
            "Accept" to "*/*",
            "X-Requested-With" to "XMLHttpRequest",
            "Referer" to "$mainUrl/",
            "User-Agent" to CS_EXT_UA
        )

        val response = app.get(url, headers = headers)
        val document = response.document
        val htmlResponse = response.text

        val videoTag = document.selectFirst("[id$=\"-player\"]") ?: return
        val fileId = videoTag.attr("data-id")
        if (fileId.isEmpty()) return

        val tripleRegex = Regex("""\b([a-zA-Z0-9]{16})\b.*?\b([a-zA-Z0-9]{16})\b.*?\b([a-zA-Z0-9]{16})\b""", RegexOption.DOT_MATCHES_ALL)
        val singleRegex = Regex("""\b[a-zA-Z0-9]{48}\b""")

        val tripleMatch = tripleRegex.find(htmlResponse)
        val singleMatch = singleRegex.find(htmlResponse)

        val nonce = if (tripleMatch != null) {
            tripleMatch.groupValues[1] + tripleMatch.groupValues[2] + tripleMatch.groupValues[3]
        } else {
            singleMatch?.value ?: return
        }

        val apiUrl = "$mainUrl/embed-1/v3/e-1/getSources?id=$fileId&_k=$nonce"
        val jsonResponse = app.get(apiUrl, headers = headers).text

        val rootObj = JSONObject(jsonResponse)
        val sourcesArray = rootObj.optJSONArray("sources") ?: return
        if (sourcesArray.length() == 0) return

        val m3u8 = sourcesArray.optJSONObject(0)?.optString("file") ?: return
        M3u8Helper.generateM3u8(name, m3u8, mainUrl, headers = mainHeaders).forEach(callback)
    }
}

class Gofile : ExtractorApi() {
    override val name = "Gofile"
    override val mainUrl = "https://gofile.io"
    override val requiresReferer = false
    private val mainApi = "https://api.gofile.io"
    private val browserLanguage = "en-GB"
    private val secret = "12af056dacea0b"

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("gdrive")) return
        val id = Regex("/(?:\\?c=|d/)([\\da-zA-Z-]+)").find(url)?.groupValues?.get(1) ?: return

        val defaultHeaders = mapOf(
            "User-Agent" to CS_EXT_UA,
            "Referer" to "$mainUrl/",
            "Origin" to mainUrl
        )

        val accountJson = runCatching { app.post("$mainApi/accounts", headers = defaultHeaders).text }.getOrNull().orEmpty()
        val token = runCatching { parseJson<AccountResponse>(accountJson).data?.token }.getOrNull() ?: return
        val hashedToken = generateWebsiteToken(CS_EXT_UA, token)

        val headers = mapOf(
            "Referer" to "$mainUrl/",
            "User-Agent" to CS_EXT_UA,
            "Authorization" to "Bearer $token",
            "X-BL" to browserLanguage,
            "X-Website-Token" to hashedToken
        )

        val contentsJson = runCatching {
            app.get("$mainApi/contents/$id?page=1&pageSize=100&sortField=name&sortDirection=1", headers = headers).text
        }.getOrNull().orEmpty()
        val parsedResponse = runCatching { parseJson<GofileResponse>(contentsJson) }.getOrNull()
        val childrenMap = parsedResponse?.data?.children ?: return

        for ((_, file) in childrenMap) {
            if (file.link.isNullOrEmpty() || file.type != "file") continue
            val fileName = file.name ?: ""
            val size = file.size ?: 0L
            val formattedSize = formatBytes(size)
            callback.invoke(
                newExtractorLink(
                    "Gofile",
                    "[Gofile] $fileName [$formattedSize]",
                    file.link,
                    ExtractorLinkType.VIDEO
                ) {
                    this.quality = getQuality(fileName)
                    this.headers = mapOf("Cookie" to "accountToken=$token")
                }
            )
        }
    }

    private fun generateWebsiteToken(userAgent: String, accountToken: String): String {
        val timeSlot = System.currentTimeMillis() / 1000 / 14400
        val raw = "$userAgent::$browserLanguage::$accountToken::$timeSlot::$secret"
        return sha256(raw)
    }

    private fun getQuality(str: String?): Int {
        return Regex("(\\d{3,4})[pP]").find(str ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Qualities.Unknown.value
    }

    private fun sha256(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L * 1024 * 1024 -> "%.2f MB".format(bytes.toDouble() / (1024 * 1024))
            else -> "%.2f GB".format(bytes.toDouble() / (1024 * 1024 * 1024))
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class AccountResponse(@param:JsonProperty("data") val data: AccountData? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class AccountData(@param:JsonProperty("token") val token: String? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class GofileResponse(@param:JsonProperty("data") val data: GofileData? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class GofileData(@param:JsonProperty("children") val children: Map<String, GofileFile>? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class GofileFile(
        @param:JsonProperty("type") val type: String? = null,
        @param:JsonProperty("name") val name: String? = null,
        @param:JsonProperty("link") val link: String? = null,
        @param:JsonProperty("size") val size: Long? = 0L
    )
}

class Wootly : ExtractorApi() {
    override var name = "Wootly"
    override var mainUrl = "https://www.wootly.ch"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("jwp_embeds")) return
        val iframe = app.get(url).document.selectFirst("iframe")?.attr("src") ?: return

        val iframeHtml = app.post(
            iframe,
            headers = mapOf("Referer" to url),
            data = mapOf("qdfx" to "1")
        ).text

        val vd = Regex("""var\s+vd\s*=\s*["']([^"']+)["']""").find(iframeHtml)?.groupValues?.get(1)
        val tk = Regex("""tk\s*=\s*["']([^"']+)["']""").find(iframeHtml)?.groupValues?.get(1)
        if (vd.isNullOrBlank() || tk.isNullOrBlank()) return

        val streamUrl = app.get(
            "https://web.wootly.ch/grabm?t=$tk&id=$vd",
            headers = mapOf("Referer" to iframe)
        ).text.trim()

        if (streamUrl.isBlank() || !streamUrl.startsWith("http")) return

        callback.invoke(
            newExtractorLink(
                this.name,
                this.name,
                url = streamUrl,
                type = ExtractorLinkType.VIDEO,
            ) {
                this.referer = referer ?: ""
            }
        )
    }
}

class Linksmod : ExtractorApi() {
    override val name = "Linksmod"
    override var mainUrl = "https://linksmod.*"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val document = app.get(url).document
        document.select("div .view-well > a").forEach {
            val link = it.attr("href")
            if (link.startsWith("http")) loadExtractor(link, "", subtitleCallback, callback)
        }
    }
}

class HdStream4u : VidHidePro() {
    override var mainUrl = "https://hdstream4u.com"
}

class Hubstream : VidStack() {
    override var mainUrl = "https://hubstream.art"
}

open class Hblinks : ExtractorApi() {
    override val name = "Hblinks"
    override val mainUrl = "https://hblinks.*"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        app.get(url).document.select("div#primary p > a").forEach {
            val href = it.attr("href")
            if (href.startsWith("http")) loadExtractor(href, "", subtitleCallback, callback)
        }
    }
}

open class Hubdrive : ExtractorApi() {
    override val name = "Hubdrive"
    override val mainUrl = "https://hubdrive.*"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val href = app.get(url).document.select(".btn.btn-primary.btn-user.btn-success1.m-1").attr("href")
        if (href.startsWith("http")) loadExtractor(href, "", subtitleCallback, callback)
    }
}

class Driveseed : Driveleech() {
    override val name: String = "Driveseed"
    override val mainUrl: String = "https://driveseed.*"
}

open class Driveleech : ExtractorApi() {
    override val name: String = "Driveleech"
    override val mainUrl: String = "https://driveleech.*"
    override val requiresReferer = false

    private suspend fun cfType(url: String): List<String> {
        val types = listOf("1", "2")
        val downloadLinks = mutableListOf<String>()
        types.forEach { t ->
            runCatching {
                val document = app.get("$url?type=$t").document
                val links = document.select("a.btn-success").mapNotNull { it.attr("href") }
                downloadLinks.addAll(links)
            }
        }
        return downloadLinks
    }

    private suspend fun resumeCloudLink(baseUrl: String, url: String): String? {
        val resumeCloudUrl = baseUrl + url
        val document = app.get(resumeCloudUrl).document
        return document.selectFirst("a.btn-success")?.attr("href")
    }

    private suspend fun resumeBot(url: String): String {
        val resumeBotResponse = app.get(url)
        val resumeBotDoc = resumeBotResponse.document.toString()
        val ssid = resumeBotResponse.cookies["PHPSESSID"]
        val resumeBotToken = Regex("formData\\.append\\('token', '([a-f0-9]+)'\\)").find(resumeBotDoc)?.groups?.get(1)?.value
        val resumeBotPath = Regex("fetch\\('/download\\?id=([a-zA-Z0-9/+]+)'").find(resumeBotDoc)?.groups?.get(1)?.value
        val resumeBotBaseUrl = url.split("/download")[0]
        val jsonResponse = app.post(
            "$resumeBotBaseUrl/download?id=$resumeBotPath",
            data = mapOf("token" to "$resumeBotToken"),
            headers = mapOf(
                "Accept" to "*/*",
                "Origin" to resumeBotBaseUrl,
                "Sec-Fetch-Site" to "same-origin"
            ),
            cookies = mapOf("PHPSESSID" to "$ssid"),
            referer = url
        ).text
        val jsonObject = JSONObject(jsonResponse)
        return jsonObject.getString("url")
    }

    private suspend fun instantLink(finallink: String): String? {
        val link = app.get(finallink, allowRedirects = false).headers["location"]
        return link?.substringAfter("?url=")
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("uhd_drive")) return
        val baseUrl = katGetBaseUrl(url)
        val document = if (url.contains("r?key=")) {
            val temp = app.get(url).document.selectFirst("script")?.data()?.substringAfter("replace(\"")?.substringBefore("\")") ?: ""
            app.get(baseUrl + temp).document
        } else {
            app.get(url).document
        }

        val fileName = document.select("ul > li.list-group-item:contains(Name)").text().substringAfter("Name : ")
        val fileSize = document.select("ul > li.list-group-item:contains(Size)").text().substringAfter("Size : ")
        val quality = katGetIndexQuality(fileName)

        suspend fun myCallback(link: String, server: String = "") {
            callback.invoke(
                newExtractorLink(
                    "${name}${server}",
                    "${name}${server} ${fileName}[${fileSize}]",
                    link,
                    ExtractorLinkType.VIDEO
                ) {
                    this.quality = quality
                }
            )
        }

        document.select("div.text-center > a").forEach { element ->
            val text = element.text()
            val href = element.attr("href")

            when {
                text.contains("Cloud Download") -> myCallback(href, "[Cloud]")
                text.contains("Instant Download") -> {
                    runCatching {
                        val instant = instantLink(href) ?: return@runCatching
                        myCallback(instant, "[Instant(Download)]")
                    }
                }
                text.contains("Resume Worker Bot") -> {
                    runCatching {
                        val resumeLink = resumeBot(href)
                        myCallback(resumeLink, "[ResumeBot]")
                    }
                }
                text.contains("Direct Links") -> {
                    runCatching {
                        val link = baseUrl + href
                        cfType(link).forEach { myCallback(it, "[CF]") }
                    }
                }
                text.contains("Resume Cloud") -> {
                    runCatching {
                        val resumeCloud = resumeCloudLink(baseUrl, href) ?: return@runCatching
                        myCallback(resumeCloud, "[ResumeCloud]")
                    }
                }
                text.contains("gofile", true) -> loadExtractor(href, "", subtitleCallback, callback)
            }
        }
    }
}

class Howblogs : ExtractorApi() {
    override val name: String = "Howblogs"
    override val mainUrl: String = "https://howblogs.*"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        app.get(url).document.select("div.center_it a").forEach {
            val href = it.attr("href")
            if (href.startsWith("http")) loadExtractor(href, referer, subtitleCallback, callback)
        }
    }
}

class FlixCloud : ExtractorApi() {
    override val name = "FlixCloud"
    override val mainUrl = "https://flixcloud.cc"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) {
        if (!isExtractorAllowed("jwp_embeds")) return
        val headers = mapOf("Referer" to "$mainUrl/")
        val res = app.get(url, headers = headers).document

        val script = res.selectFirst("script:containsData(video_id)")?.data() ?: return
        val start = script.indexOf("data:{")
        if (start == -1) return

        val from = script.indexOf('{', start)
        var depth = 0
        var end = -1

        for (i in from until script.length) {
            when (script[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        end = i
                        break
                    }
                }
            }
        }
        if (end == -1) return

        val rawData = script.substring(from, end + 1).toJson()
        val data = JSONObject(
            rawData.replace(
                Regex("""([{,]\s*)([A-Za-z0-9_]+)(\s*:)"""),
                "$1\"$2\"$3"
            )
        )

        data.optJSONArray("subtitles")?.let { subtitles ->
            for (i in 0 until subtitles.length()) {
                subtitles.optJSONObject(i)?.run {
                    val subUrl = optString("url")
                    val subLang = optString("language", "Sub")
                    if (subUrl.startsWith("http")) {
                        subtitleCallback.invoke(newSubtitleFile(subLang, subUrl))
                    }
                }
            }
        }

        data.remove("subtitles")

        val resolvedRes = app.post(
            "$CS_MULTI_DECRYPT_API/dec-flixcloud?type=token",
            requestBody = JSONObject().put("data", data).toString().toRequestBody("application/json".toMediaType()),
            timeout = 10000L
        )
        val resolvedJson = JSONObject(resolvedRes.text)
        val resultObj = resolvedJson.optJSONObject("result") ?: return
        val token = resultObj.optString("token", "").ifBlank { return }
        val contextObj = resultObj.optJSONObject("context") ?: return

        val tokenResponse = app.get(
            "$mainUrl/api/m3u8/$token",
            headers = mapOf("User-Agent" to CS_EXT_UA, "Referer" to "$mainUrl/")
        )

        val decryptBody = JSONObject()
            .put(
                "data",
                JSONObject()
                    .put("context", contextObj)
                    .put("stream_response", JSONObject(tokenResponse.text))
            ).toString()

        val decryptedText = app.post(
            "$CS_MULTI_DECRYPT_API/dec-flixcloud?type=stream",
            requestBody = decryptBody.toRequestBody("application/json".toMediaType()),
            timeout = 10000L
        ).text

        val decResult = JSONObject(decryptedText).optJSONObject("result") ?: return
        val stream = decResult.optString("stream", "").ifBlank { return }
        val wPayload = decResult.optJSONObject("context")?.optString("w_payload", "").orEmpty()

        val videoHeaders = mapOf(
            "accept" to "*/*",
            "origin" to mainUrl,
            "referer" to "$mainUrl/",
            "user-agent" to CS_EXT_UA
        )

        val parseManifest = "$CS_MULTI_DECRYPT_API/parse-flixcloud?url=$stream&w_payload=$wPayload"
        callback.invoke(
            newExtractorLink(
                name,
                name,
                parseManifest,
                ExtractorLinkType.M3U8
            ) {
                this.headers = videoHeaders
                this.quality = Qualities.P1080.value
            }
        )
    }
}

class Embedload : Asianload() {
    override val name = "Embedload"
    override val mainUrl = "https://embedload.cfd"
    override val requiresReferer = false
}

open class Asianload : ExtractorApi() {
    override val name = "Asianload"
    override val mainUrl = "https://asianload.cfd"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("jwp_embeds")) return
        val document = app.get(url).document
        val script = document.selectFirst("div#player + script")?.html() ?: return
        val unpacked = JsUnpacker(script).unpack() ?: return

        val base64Regex = Regex("""window\.atob\("([^"]+)"\)""")
        base64Regex.findAll(unpacked).forEach { match ->
            val decodedLink = runCatching {
                String(Base64.decode(match.groupValues[1], Base64.DEFAULT))
            }.getOrDefault("")
            if (decodedLink.contains(".mp4")) {
                callback(
                    newExtractorLink(
                        name = "AsianLoad (mp4)",
                        source = "AsianLoad",
                        url = decodedLink,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = url
                        this.quality = Qualities.Unknown.value
                    }
                )
            } else if (decodedLink.contains(".m3u8")) {
                callback(
                    newExtractorLink(
                        name = "AsianLoad (m3u8)",
                        source = "AsianLoad",
                        url = decodedLink,
                        type = ExtractorLinkType.M3U8
                    ) {
                        this.referer = url
                        this.quality = Qualities.Unknown.value
                    }
                )
            }
        }
    }
}

class Vivibebe : VibePlayer() {
    override val mainUrl = "https://vivibebe.site"
}

class Bibiemb : VibePlayer() {
    override val mainUrl = "https://bibiemb.xyz"
}

open class VibePlayer : ExtractorApi() {
    override val name = "VibePlayer"
    override val mainUrl = "https://vibeplayer.site"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("jwp_embeds")) return
        val response = app.get(url, referer = referer).text
        val videoUrl = Regex("""const\s+src\s*=\s*["']([^"']+)["']""")
            .find(response)?.groups?.get(1)?.value ?: return

        M3u8Helper.generateM3u8(name, videoUrl, "$mainUrl/").forEach(callback)
    }
}

class Playmogo : DoodLaExtractor() {
    override var mainUrl = "https://playmogo.com"
}

class Otakuvid : VidHidePro() {
    override var mainUrl = "https://otakuvid.online"
}

class Otakuhg : VidHidePro() {
    override var mainUrl = "https://otakuhg.site"
}

class Minochinos : VidHidePro() {
    override var mainUrl = "https://minochinos.com"
}

open class PpzjYoutube : ExtractorApi() {
    override val name = "PpzjYoutube"
    override val mainUrl = "https://if9.ppzj-youtube.cfd"
    override val requiresReferer = true
    private val apiUrl = "https://api-play-270325.ppzj-youtube.cfd/api/tp1rd/playiframe"

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("jwp_embeds")) return
        try {
            val domain = URI(url).let { "${it.scheme}://${it.host}" }
            val headers = mapOf(
                "User-Agent" to CS_EXT_UA,
                "Referer" to domain,
                "X-Requested-With" to "XMLHttpRequest",
                "Content-Type" to "application/x-www-form-urlencoded"
            )

            val html = app.get(url, headers = headers).text
            val matches = Regex("""const\s*id(?:User|file)_enc\s*=\s*"([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()
            if (matches.size < 2) return
            val fileId = decryptHexAES(matches[0], "jcLycoRJT6OWjoWspgLMOZwS3aSS0lEn")
            val userId = decryptHexAES(matches[1], "PZZ3J3LDbLT0GY7qSA5wW5vchqgpO36O")
            val payload = buildPayloadJson(fileId, userId, referer ?: "https://m4uhd.vip")

            val encryptedPayload = encryptHexAES(payload, "vlVbUQhkOhoSfyteyzGeeDzU0BHoeTyZ")
            val signature = md5(encryptedPayload + "KRWN3AdgmxEMcd2vLN1ju9qKe8Feco5h")

            val respText = app.post(
                apiUrl,
                headers = headers,
                data = mapOf("data" to "$encryptedPayload|$signature")
            ).text

            val encryptedVideo = JSONObject(respText).optString("data").substringBefore("|")
            if (encryptedVideo.isBlank()) return

            val videoUrl = decryptHexAES(encryptedVideo, "oJwmvmVBajMaRCTklxbfjavpQO7SZpsL")
            generateM3u8(name, videoUrl, domain, Qualities.P1080.value).forEach(callback)
        } catch (e: Exception) {
            logExtractorError(name, url, e, "PpzjYoutube failed")
        }
    }

    private fun buildPayloadJson(fileId: String, userId: String, domain: String): String {
        return """{"idfile":"$fileId","iduser":"$userId","domain_play":"$domain","platform":"Linux armv81","hlsSupport":true,"jwplayer":{"Browser":{"androidNative":false,"chrome":true,"edge":false,"facebook":false,"firefox":false,"ie":false,"msie":false,"safari":false,"version":{"version":"137.0.0.0","major":137,"minor":0}},"OS":{"android":true,"iOS":false,"mobile":true,"mac":false,"iPad":false,"iPhone":false,"windows":false,"tizen":false,"tizenApp":false,"version":{"version":"10","major":10,"minor":null}},"Features":{"iframe":false,"passiveEvents":true,"backgroundLoading":true}}}"""
    }

    private fun encryptHexAES(plaintext: String, password: String): String {
        val salt = ByteArray(8).apply { SecureRandom().nextBytes(this) }
        val keyIv = deriveKeyIv(password.toByteArray(), salt)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding").also {
            it.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyIv.first, "AES"), IvParameterSpec(keyIv.second))
        }
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return ("Salted__".toByteArray() + salt + encrypted).toHex()
    }

    private fun decryptHexAES(hex: String, password: String): String {
        val bytes = hex.hexToBytes()
        val salt = bytes.copyOfRange(8, 16)
        val ciphertext = bytes.copyOfRange(16, bytes.size)
        val keyIv = deriveKeyIv(password.toByteArray(), salt)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding").also {
            it.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyIv.first, "AES"), IvParameterSpec(keyIv.second))
        }
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun deriveKeyIv(password: ByteArray, salt: ByteArray): Pair<ByteArray, ByteArray> {
        val md5 = MessageDigest.getInstance("MD5")
        val keyIv = ByteArray(48)
        var prev = ByteArray(0)
        var generated = 0
        while (generated < 48) {
            md5.reset()
            md5.update(prev)
            md5.update(password)
            md5.update(salt)
            prev = md5.digest()
            System.arraycopy(prev, 0, keyIv, generated, prev.size)
            generated += prev.size
        }
        return Pair(keyIv.copyOfRange(0, 32), keyIv.copyOfRange(32, 48))
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    private fun String.hexToBytes(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun md5(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray()).joinToString("") { "%02x".format(it) }
}

class Vidwish : MegaPlay() {
    override val name = "Vidwish"
    override val mainUrl = "https://vidwish.live"
}

class Vidtube : MegaPlay() {
    override val name = "Vidtube"
    override val mainUrl = "https://vidtube.site"
}

open class MegaPlay : ExtractorApi() {
    override val name = "MegaPlay"
    override val mainUrl = "https://megaplay.buzz"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!isExtractorAllowed("jwp_embeds")) return
        extractMegaPlayUrl(url, referer, mainUrl, name, subtitleCallback, callback)
    }

    companion object {
        suspend fun extractMegaPlayUrl(
            url: String,
            referer: String?,
            host: String,
            serverName: String,
            subtitleCallback: (SubtitleFile) -> Unit,
            callback: (ExtractorLink) -> Unit
        ) {
            val playbackHeaders = mapOf(
                "User-Agent" to CS_EXT_UA,
                "Accept" to "*/*",
                "Origin" to host,
                "Referer" to "$host/"
            )
            val pageHeaders = mapOf(
                "User-Agent" to CS_EXT_UA,
                "Referer" to (referer ?: "https://anikototv.to/")
            )

            val doc = app.get(url, headers = pageHeaders).document
            val playerEl = doc.selectFirst("#megaplay-player")
            val streamId = playerEl?.attr("data-id")
                ?: playerEl?.attr("data-realid")
                ?: Regex("""/stream/s-\d+/(\d+)/""").find(url)?.groupValues?.get(1)
                ?: return

            val type = if (url.contains("/dub", ignoreCase = true)) "dub" else "sub"
            val jsonText = runCatching {
                app.get("$host/stream/getSources?id=$streamId&type=$type", headers = mapOf("Referer" to url), referer = url).text
            }.getOrNull() ?: return

            val root = runCatching { parseJson<MegaPlayResponse>(jsonText) }.getOrNull() ?: return
            val m3u8 = root.sources?.file
            if (m3u8.isNullOrBlank()) return

            val generated = M3u8Helper.generateM3u8(serverName, m3u8, host, headers = playbackHeaders)
            if (generated.isNotEmpty()) {
                generated.forEach(callback)
            } else {
                callback(
                    newExtractorLink(serverName, serverName, m3u8, ExtractorLinkType.M3U8) {
                        this.referer = "$host/"
                        this.headers = playbackHeaders
                    }
                )
            }

            runCatching {
                root.tracks.forEach { track ->
                    val kind = track.kind ?: return@forEach
                    if (kind != "captions" && kind != "subtitles") return@forEach
                    val file = track.file ?: return@forEach
                    val label = track.label ?: "Unknown"
                    subtitleCallback(
                        newSubtitleFile(label, file) {
                            this.headers = playbackHeaders
                        }
                    )
                }
            }
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class MegaPlayResponse(
        val sources: Sources? = null,
        val tracks: List<Track> = emptyList()
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Sources(val file: String? = null)

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Track(
        val file: String? = null,
        val label: String? = null,
        val kind: String? = null
    )
}

open class Modiplay : ExtractorApi() {
    override val name = "Modiplay"
    override val mainUrl = "https://rozgarlelo.modiplay.xyz"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url).document
        val regex = """switchServer\(['"](https?:\/\/[^'"]+)""".toRegex()
        val urls = regex.findAll(doc.toString()).map { it.groupValues[1] }.toList()
        urls.forEach { embed ->
            if (embed.startsWith("http")) loadExtractor(embed, "", subtitleCallback, callback)
        }
    }
}

class Iqsmartgames : GDMirrorbot() {
    override var name = "Iqsmartgames"
    override var mainUrl = "https://streams.iqsmartgames.com"
    override var requiresReferer = true
}



// Protocol references and attribution are listed in SOURCES.txt in the update bundle.
// Installation credentials are generated per device; no shared credentials are embedded.
internal object MovieFoxAniApi {
    private const val BASE = "https://api.anivortex.in"
    private val lock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var retryAt = 0L

    private fun prefs() = requireNotNull(extContext()) { "MovieFox context unavailable" }
        .getSharedPreferences("moviefox_anivortex_auth_v1", Context.MODE_PRIVATE)
    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")
    private fun sign(key: java.security.PrivateKey, value: String): ByteArray = java.security.Signature.getInstance("SHA256withECDSA").run {
        initSign(key); update(value.toByteArray(Charsets.UTF_8)); sign()
    }

    // Minimal X.509 self-signed EC certificate for the installation registration protocol.
    private fun der(tag: Int, bytes: ByteArray): ByteArray {
        val length = if (bytes.size < 128) byteArrayOf(bytes.size.toByte()) else {
            val raw = java.math.BigInteger.valueOf(bytes.size.toLong()).toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
            byteArrayOf((0x80 or raw.size).toByte()) + raw
        }
        return byteArrayOf(tag.toByte()) + length + bytes
    }
    private fun seq(vararg values: ByteArray) = der(0x30, values.fold(byteArrayOf()) { a, b -> a + b })
    private fun certificate(pair: java.security.KeyPair): ByteArray {
        val algorithm = seq(der(6, byteArrayOf(0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 4, 3, 2)))
        val name = seq(der(0x31, seq(der(6, byteArrayOf(0x55, 4, 3)), der(0x0c, "Android Keystore Key".toByteArray()))))
        val fmt = java.text.SimpleDateFormat("yyMMddHHmmss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val now = System.currentTimeMillis()
        val serial = java.math.BigInteger(159, SecureRandom()).add(java.math.BigInteger.ONE).toByteArray()
        val tbs = seq(der(0xa0, der(2, byteArrayOf(2))), der(2, serial), algorithm, name,
            seq(der(0x17, fmt.format(java.util.Date(now - 86_400_000L)).toByteArray()), der(0x17, fmt.format(java.util.Date(now + 31_536_000_000L)).toByteArray())),
            name, pair.public.encoded)
        val signature = java.security.Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(tbs); sign() }
        return seq(tbs, algorithm, der(3, byteArrayOf(0) + signature))
    }

    private const val KEY_ALIAS = "moviefox_anivortex_install_signing_v1"
    private data class Credentials(val installationId: String, val keyId: String, val privateKey: java.security.PrivateKey, val clockOffset: Long)
    private class RateLimited(val seconds: Long) : IllegalStateException("AniVortex rate limited; retry after $seconds seconds")

    private fun keyStore() = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun savedCredentials(): Credentials? = runCatching {
        val p = prefs()
        val installationId = p.getString("installation_id", "").orEmpty()
        val keyId = p.getString("key_id", "").orEmpty()
        if (installationId.isBlank() || keyId.isBlank()) return@runCatching null
        val privateKey = if (p.getBoolean("use_keystore", false)) {
            keyStore().getKey(KEY_ALIAS, null) as? java.security.PrivateKey
        } else {
            val encoded = p.getString("private_key", "").orEmpty()
            if (encoded.isBlank()) null else java.security.KeyFactory.getInstance("EC").generatePrivate(
                java.security.spec.PKCS8EncodedKeySpec(Base64.decode(encoded, Base64.DEFAULT)))
        } ?: return@runCatching null
        Credentials(installationId, keyId, privateKey, p.getLong("clock_offset", 0L))
    }.getOrNull()

    private fun attestedKey(challenge: ByteArray, strongBox: Boolean): java.security.KeyPair {
        check(android.os.Build.VERSION.SDK_INT >= 24) { "AniVortex hardware attestation requires Android 7 or newer" }
        val store = keyStore()
        if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(KEY_ALIAS, android.security.keystore.KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(java.security.spec.ECGenParameterSpec("secp256r1"))
            .setDigests(android.security.keystore.KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(false)
            .setAttestationChallenge(challenge)
        if (strongBox && android.os.Build.VERSION.SDK_INT >= 28) spec.setIsStrongBoxBacked(true)
        return java.security.KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply { initialize(spec.build()) }.generateKeyPair()
    }

    private fun rateLimit(retryAfter: String?): RateLimited {
        val seconds = retryAfter?.trim()?.toLongOrNull()?.coerceAtLeast(1L) ?: runCatching {
            val date = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US).parse(retryAfter.orEmpty())
            ((requireNotNull(date).time - System.currentTimeMillis() + 999L) / 1000L).coerceAtLeast(1L)
        }.getOrDefault(60L)
        // Bound arithmetic, without shortening the server's practical Retry-After delay.
        val safeSeconds = seconds.coerceAtMost((Long.MAX_VALUE - System.currentTimeMillis()) / 1000L)
        retryAt = maxOf(retryAt, System.currentTimeMillis() + safeSeconds * 1000L)
        return RateLimited(safeSeconds)
    }

    private suspend fun postRegistration(path: String, data: JSONObject, timeout: Long): JSONObject {
        val response = app.post("$BASE$path", headers = mapOf("User-Agent" to "Dart/3.10 (dart:io)", "Accept" to "application/json"),
            requestBody = data.toString().toRequestBody("application/json; charset=utf-8".toMediaType()), timeout = timeout, allowRedirects = false)
        if (response.code == 429) throw rateLimit(response.headers["Retry-After"] ?: response.headers["retry-after"])
        check(response.code in 200..299) { "AniVortex registration HTTP ${response.code}" }
        return JSONObject(response.text)
    }

    private suspend fun performRegistration(hardware: Boolean, timeout: Long): Credentials {
        val challenge = postRegistration("/api/v1/install/challenge", JSONObject().put("platform", "android")
            .put("package_name", "app.anivortex.mobile").put("version_name", "5.0.1").put("version_code", 503), timeout)
        val challengeId = challenge.getString("challenge_id")
        val challengeBytes = Base64.decode(challenge.getString("challenge"), Base64.URL_SAFE or Base64.NO_WRAP)
        require(challengeId.isNotBlank() && challengeBytes.size == 32) { "AniVortex returned an invalid challenge" }
        val pair: java.security.KeyPair
        val chain: List<String>
        if (hardware) {
            pair = if (android.os.Build.VERSION.SDK_INT >= 28) {
                try { attestedKey(challengeBytes, true) } catch (_: Exception) { attestedKey(challengeBytes, false) }
            } else attestedKey(challengeBytes, false)
            val certificates = keyStore().getCertificateChain(KEY_ALIAS)
            check(!certificates.isNullOrEmpty()) { "AndroidKeyStore returned no attestation chain" }
            chain = certificates.map { Base64.encodeToString(it.encoded, Base64.NO_WRAP) }
        } else {
            pair = java.security.KeyPairGenerator.getInstance("EC").apply { initialize(java.security.spec.ECGenParameterSpec("secp256r1")) }.generateKeyPair()
            val certBytes = certificate(pair)
            java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(java.io.ByteArrayInputStream(certBytes)).verify(pair.public)
            val cert = Base64.encodeToString(certBytes, Base64.NO_WRAP)
            chain = listOf(cert, cert)
        }
        val proof = b64(sign(pair.private, "ANIVORTEX-INSTALL-REGISTER-V1\n$challengeId\n${b64(sha(challengeBytes))}"))
        val registered = postRegistration("/api/v1/install/register", JSONObject().put("challenge_id", challengeId)
            .put("certificate_chain", org.json.JSONArray(chain)).put("proof_signature", proof), timeout)
        val installationId = registered.getString("installation_id")
        val keyId = registered.getString("key_id")
        require(installationId.isNotBlank() && keyId.isNotBlank()) { "AniVortex registration response missing IDs" }
        val offset = runCatching {
            val utc = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            (requireNotNull(utc.parse(registered.getString("server_time").take(19))).time - System.currentTimeMillis()) / 1000L
        }.getOrDefault(0L)
        prefs().edit().putString("installation_id", installationId).putString("key_id", keyId)
            .putBoolean("use_keystore", hardware).putLong("clock_offset", offset)
            .putString("private_key", if (hardware) "" else Base64.encodeToString(pair.private.encoded, Base64.NO_WRAP)).apply()
        return Credentials(installationId, keyId, pair.private, offset)
    }

    private suspend fun credentials(timeout: Long): Credentials {
        lock.lock()
        try {
            check(System.currentTimeMillis() >= retryAt) { "AniVortex is cooling down; retry in ${((retryAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L)} seconds" }
            savedCredentials()?.let { return it }
            try {
                return performRegistration(false, timeout)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: RateLimited) { throw e
            } catch (_: Exception) {
                // Same order as resolveCredentials: software, then attested registration.
                try { return performRegistration(true, timeout)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e
                } catch (e: RateLimited) { throw e
                } catch (e: Exception) {
                    retryAt = maxOf(retryAt, System.currentTimeMillis() + 60_000L)
                    throw IllegalStateException("AniVortex software and hardware registration failed", e)
                }
            }
        } finally { lock.unlock() }
    }

    private suspend fun invalidate(installationId: String) {
        lock.lock()
        try {
            val p = prefs()
            // A stale 401 must not delete credentials another request just refreshed.
            if (p.getString("installation_id", "") != installationId) return
            p.edit().remove("installation_id").remove("key_id").remove("private_key").remove("use_keystore").apply()
            runCatching { val store = keyStore(); if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS) }
        } finally { lock.unlock() }
    }

    suspend fun get(path: String, params: Map<String, String> = emptyMap(), timeout: Long = 15, retryAuth: Boolean = true): JSONObject {
        require(path.startsWith("/api/v1/") && !path.contains('?') && !path.contains('#'))
        val auth = credentials(timeout)
        val query = params.entries.map { encode(it.key) to encode(it.value) }.sortedWith(compareBy({ it.first }, { it.second })).joinToString("&") { "${it.first}=${it.second}" }
        val ts = (System.currentTimeMillis() / 1000L + auth.clockOffset).toString()
        val rid = java.util.UUID.randomUUID().toString()
        val canonical = listOf("ANIVORTEX-SIGNED-REQUEST-V1", auth.installationId, auth.keyId, ts, rid, "GET", path, query, hex(sha(byteArrayOf()))).joinToString("\n")
        val headers = mapOf("User-Agent" to "Dart/3.10 (dart:io)", "Accept" to "application/json",
            "x-anivortex-installation-id" to auth.installationId, "x-anivortex-key-id" to auth.keyId, "x-anivortex-timestamp" to ts,
            "x-anivortex-request-id" to rid, "x-anivortex-signature" to b64(sign(auth.privateKey, canonical)))
        val result = app.get("$BASE$path${if (query.isEmpty()) "" else "?$query"}", headers = headers, timeout = timeout, allowRedirects = false)
        if (result.code == 429) throw rateLimit(result.headers["Retry-After"] ?: result.headers["retry-after"])
        if (result.code == 401) {
            invalidate(auth.installationId)
            if (retryAuth) return get(path, params, timeout, retryAuth = false)
        }
        check(result.code in 200..299) { "AniVortex HTTP ${result.code}" }
        return JSONObject(result.text)
    }
}

// Mobile protocol reconstructed from the user-supplied MovieBoxProvider.smali.
internal object MovieFoxMovieBoxApi {
    private val lock = kotlinx.coroutines.sync.Mutex()
    private val hosts = listOf("https://api3.aoneroom.com", "https://apig.inmoviebox.com", "https://apii.inmoviebox.com", "https://api7.aoneroom.com", "https://api6.aoneroom.com")
    @Volatile private var activeHost = hosts.first()
    @Volatile private var token = ""
    @Volatile private var expiresAt = 0L
    private val deviceId: String by lazy {
        val prefs = extContext()?.getSharedPreferences("moviefox_moviebox_api_v1", Context.MODE_PRIVATE)
        prefs?.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(16).also {
            prefs?.edit()?.putString("device_id", it)?.apply()
        }
    }
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")
    private fun md5(value: ByteArray) = MessageDigest.getInstance("MD5").digest(value).joinToString("") { "%02x".format(it.toInt() and 255) }

    private suspend fun request(host: String, path: String, params: Map<String, String>, body: String?, timeout: Long, alt: Boolean): JSONObject {
        require(host in hosts && path.startsWith("/wefeed-mobile-bff/"))
        val query = params.toSortedMap().entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        val route = path + if (query.isBlank()) "" else "?$query"
        val timestamp = System.currentTimeMillis().toString()
        val bytes = body?.toByteArray(Charsets.UTF_8)
        val contentType = if (body == null || path.endsWith("visitor-login")) "application/json" else "application/json; charset=utf-8"
        val canonical = listOf(if (body == null) "GET" else "POST", "application/json", contentType,
            bytes?.size?.toString().orEmpty(), timestamp, bytes?.let { md5(it.take(102400).toByteArray()) }.orEmpty(), route).joinToString("\n")
        val encodedSecret = if (alt) "WHFuMm5uTzQxL0w5Mm8xaXVYaFNMSFRiWHZZNFo1Wlo2Mm04bVNMQQ==" else "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw=="
        val secret = Base64.decode(String(Base64.decode(encodedSecret, Base64.DEFAULT), Charsets.UTF_8), Base64.DEFAULT)
        val mac = javax.crypto.Mac.getInstance("HmacMD5").apply { init(SecretKeySpec(secret, "HmacMD5")) }
        val client = JSONObject().put("package_name", "com.community.oneroom").put("version_name", "4.0.04.1112.03")
            .put("version_code", 50020134).put("os", "android").put("os_version", "14").put("device_id", deviceId)
            .put("install_store", "official").put("brand", "Google").put("model", "Pixel 8").put("system_language", "en")
            .put("net", "NETWORK_WIFI").put("region", "IN").put("timezone", "Asia/Calcutta").put("sp_code", "")
        val headers = mutableMapOf("User-Agent" to "com.community.oneroom/50020134 (Linux; U; Android 14; en_IN; Pixel 8; Build/UD1A.230803.041; Cronet/145.0.7582.0)",
            "Accept" to "application/json", "Content-Type" to contentType,
            "x-tr-signature" to "$timestamp|2|${Base64.encodeToString(mac.doFinal(canonical.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)}",
            "x-client-token" to "$timestamp,${md5(timestamp.reversed().toByteArray(Charsets.UTF_8))}",
            "x-client-info" to client.toString(), "x-client-status" to "0", "x-play-mode" to "2",
            "x-client-build" to "1793366173719104383.d7a1fb415ac995ca890664b0f01e4099-1793366048368718383.dbf44f9f0efa9b445e4f194092a71f01")
        if (token.isNotBlank() && !path.endsWith("visitor-login")) headers["Authorization"] = "Bearer $token"
        val response = if (body == null) app.get("$host$route", headers = headers, timeout = timeout, allowRedirects = false)
            else app.post("$host$route", headers = headers, requestBody = body.toRequestBody(contentType.toMediaType()), timeout = timeout, allowRedirects = false)
        if (response.code == 401) return JSONObject().put("code", 401)
        check(response.code in 200..299) { "MovieBox HTTP ${response.code}" }
        return JSONObject(response.text)
    }

    private suspend fun login(timeout: Long) {
        lock.lock()
        try {
            if (token.isNotBlank() && System.currentTimeMillis() < expiresAt) return
            token = ""
            var lastError: Exception? = null
            for (host in (listOf(activeHost) + hosts).distinct()) {
                try {
                    val result = request(host, "/wefeed-mobile-bff/user-api/visitor-login", emptyMap(), "{}", timeout, false)
                    val newToken = result.optJSONObject("data")?.optString("token").orEmpty()
                    check(newToken.isNotBlank()) { "MovieBox visitor login rejected" }
                    token = newToken; activeHost = host
                    expiresAt = runCatching {
                        JSONObject(String(Base64.decode(newToken.split('.')[1], Base64.URL_SAFE), Charsets.UTF_8)).getLong("exp") * 1000L - 60_000L
                    }.getOrDefault(System.currentTimeMillis() + 3_600_000L)
                    return
                } catch (e: kotlinx.coroutines.CancellationException) { throw e
                } catch (e: Exception) { lastError = e }
            }
            throw lastError ?: IllegalStateException("MovieBox has no available API host")
        } finally { lock.unlock() }
    }

    suspend fun call(path: String, params: Map<String, String> = emptyMap(), body: JSONObject? = null, timeout: Long = 10, alt: Boolean = false): JSONObject {
        login(timeout)
        var result = request(activeHost, path, params, body?.toString(), timeout, alt)
        if (result.optInt("code") == 401) {
            expiresAt = 0L; login(timeout)
            result = request(activeHost, path, params, body?.toString(), timeout, alt)
        }
        check(result.optInt("code", 0) == 0) { "MovieBox API rejected request: ${result.optInt("code")}" }
        return result.optJSONObject("data") ?: JSONObject()
    }
}

// Recover the manifest permitted by the signed cookie, as in extractPolicyResource.
// Only the cookie's existing policy is decoded; its signature is never modified.
internal fun movieFoxMovieBoxPolicyUrl(cookie: String): String? {
    fun valid(url: String): String? = url.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    val edge = Regex("""Edge-Cache-Cookie=urlprefix=([^:;\s]+)""").find(cookie)?.groupValues?.get(1)
    if (edge != null) {
        val prefix = runCatching { String(Base64.decode(edge, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8) }.getOrNull()
        if (prefix != null) return valid(prefix.trimEnd('/') + "/index.mpd")
    }
    val policy = Regex("CloudFront-Policy=([^;]+)").find(cookie)?.groupValues?.get(1) ?: return null
    val encodings = listOf(policy.replace('-', '+').replace('_', '=').replace('~', '/'), policy.replace('-', '+').replace('_', '/'))
    for (encoded in encodings) {
        val resource = runCatching {
            JSONObject(String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8))
                .getJSONArray("Statement").getJSONObject(0).getString("Resource").trimEnd('*', '/')
        }.getOrNull() ?: continue
        return valid(if (resource.endsWith(".mpd", true)) resource else "$resource/index.mpd")
    }
    return null
}

class MovieFoxVideoSeed : ExtractorApi() {
    override val name = "UHDMovies VideoSeed"
    override val mainUrl = "https://video-seed.xyz"
    override val requiresReferer = false
    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        if (!isExtractorAllowed("uhd_drive")) return
        val token = android.net.Uri.parse(url).getQueryParameter("url")?.takeIf { it.isNotBlank() } ?: return
        val response = app.post("$mainUrl/api", data = mapOf("keys" to token), referer = url,
            headers = mapOf("x-token" to "video-seed.xyz", "User-Agent" to CS_EXT_UA), timeout = 15L)
        val json = runCatching { JSONObject(response.text) }.getOrNull()
        val target = (json?.optString("url").orEmpty().ifBlank { json?.optJSONObject("data")?.optString("url").orEmpty() }).trim()
        if (target.startsWith("https://") || target.startsWith("http://")) callback(newExtractorLink(name, name, target, type = ExtractorLinkType.VIDEO) {
            this.referer = url; this.headers = buildExtractorHeaders(target, url)
        })
    }
}

class MovieFoxDriveleechNet : Driveleech() {
    override val mainUrl = "https://driveleech.net"
}
class MovieFoxDriveleechPro : Driveleech() {
    override val mainUrl = "https://driveleech.pro"
}
class MovieFoxHubstreamDad : VidStack() {
    override var mainUrl = "https://hubstream.dad"
}
class MovieFoxHubCloudMov : KatHubCloudExtractor() {
    override val mainUrl = "https://hubcloud.mov"
}

// Bounded UHD landing-form resolver, based on the _wp_http2/?go= protocol.
internal suspend fun movieFoxUnwrapUhd(start: String, timeout: Long): String {
    var current = start
    val seen = mutableSetOf<String>()
    val cookieJar = mutableMapOf<String, MutableMap<String, String>>()
    fun webUrl(raw: String, base: String): String? = runCatching {
        val uri = URI(base).resolve(raw.trim())
        uri.toString().takeIf { uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() && uri.rawUserInfo == null }
    }.getOrNull()
    fun cookies(url: String) = cookieJar.getOrPut(URI(url).host.orEmpty()) { mutableMapOf() }
    repeat(7) {
        if (!seen.add(current)) return current
        val uri = URI(current)
        if (uri.host == "href.li" && !uri.rawQuery.isNullOrBlank()) {
            // href.li embeds the destination verbatim, including its signed query.
            val raw = uri.rawQuery
            val embedded = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else URLDecoder.decode(raw, "UTF-8")
            webUrl(embedded, current)?.let { current = it }
            return@repeat
        }
        if (listOf("driveleech.", "driveseed.", "video-seed.", "hubcloud.", "vcloud.").any { uri.host.orEmpty().startsWith(it) }) return current
        var response = app.get(current, headers = buildExtractorHeaders(current, start), cookies = cookies(current), timeout = timeout, allowRedirects = false)
        cookies(response.url).putAll(response.cookies)
        var lastFields: Map<String, String> = emptyMap()
        // Two successive landing forms are used by the UHD wrapper.
        for (step in 0..1) {
            val form = response.document.selectFirst("form#landing, form:has(input[name=_wp]), form:has(input[name=_lp])") ?: break
            val action = webUrl(form.attr("action").ifBlank { response.url }, response.url) ?: return response.url
            lastFields = form.select("input[name]").associate { it.attr("name") to it.attr("value") }
            response = app.post(action, data = lastFields, referer = response.url, cookies = cookies(action), timeout = timeout, allowRedirects = false)
            cookies(response.url).putAll(response.cookies)
        }
        val token = Regex("""\?go=([a-zA-Z0-9_-]+)""").find(response.text)?.groupValues?.get(1)
        val cookieValue = lastFields["_wp_http2"]
        if (token != null && !cookieValue.isNullOrBlank()) {
            val goUrl = URI(response.url).let { "${it.scheme}://${it.rawAuthority}/?go=$token" }
            cookies(goUrl)[token] = cookieValue
            response = app.get(goUrl, referer = response.url, cookies = cookies(goUrl), timeout = timeout, allowRedirects = false)
            cookies(response.url).putAll(response.cookies)
        }
        val doc = response.document
        val refresh = doc.selectFirst("meta[http-equiv=refresh]")?.attr("content")
            ?.let { Regex("""(?i)url\s*=\s*['"]?(.+?)['"]?$""").find(it)?.groupValues?.get(1) }
        val next = response.headers["Location"] ?: response.headers["location"] ?: refresh
            ?: doc.selectFirst("a#link[href], a[href*=driveleech], a[href*=driveseed], a[href*=video-seed], a[href*=hubcloud]")?.absUrl("href")
            ?: Regex("""(?:location\.href|location\.replace|window\.location)\s*(?:=|\()\s*["']([^"']+)["']""").find(response.text)?.groupValues?.get(1)
        if (next.isNullOrBlank() || next == "/404") return response.url
        current = webUrl(next, response.url) ?: return response.url
    }
    return current
}


internal object MovieFoxMirrorDomains {
    private val lock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var checkedAt = 0L
    @Volatile private var cache: Map<String, String> = emptyMap()
    suspend fun get(key: String): String? {
        if (System.currentTimeMillis() - checkedAt > 900_000L) {
            lock.lock()
            try {
                if (System.currentTimeMillis() - checkedAt > 900_000L) {
                    for (url in listOf("https://raw.githubusercontent.com/phisher98/Utils/main/domains.json", "https://cdn.jsdelivr.net/gh/phisher98/Utils@main/domains.json")) {
                        try {
                            val response = app.get(url, timeout = 4L)
                            check(response.code == 200)
                            val json = JSONObject(response.text)
                            val updated = mutableMapOf<String, String>()
                            for (name in listOf("4khdhub", "uhdmovies", "cinevood")) {
                                val field = json.keys().asSequence().firstOrNull { it.equals(name, true) } ?: continue
                                val value = json.optString(field).trim().trimEnd('/')
                                val uri = URI(value)
                                if (uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.query == null && uri.fragment == null && uri.path.orEmpty().isEmpty()) updated[name] = value
                            }
                            if (updated.isNotEmpty()) { cache = updated; break }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e
                        } catch (_: Exception) { /* Keep last known domains when registry is unavailable. */ }
                    }
                    checkedAt = System.currentTimeMillis()
                }
            } finally { lock.unlock() }
        }
        return cache[key.lowercase()]
    }
}

// Master protocol helpers: ported from the user-supplied UtilsKt/ApiKt smali.
// Keep this object independent of network requests so malformed inputs fail closed.
internal object MovieFoxMaster {
    fun host(url: String): String = runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")
    fun family(url: String, vararg names: String): Boolean {
        val labels = host(url).split('.')
        return labels.size >= 2 && labels.dropLast(1).any { it in names }
    }
    fun http(url: String): Boolean = runCatching {
        val u = URI(url)
        (u.scheme.equals("http", true) || u.scheme.equals("https", true)) && !u.host.isNullOrBlank() && u.userInfo == null
    }.getOrDefault(false)
    fun media(url: String): Boolean = http(url) && runCatching {
        Regex("(?i)\\.(m3u8|mpd|mp4|mkv|webm|m4v)$").containsMatchIn(URI(url).path.orEmpty().trimEnd('/'))
    }.getOrDefault(false)
    fun query(url: String, name: String): String? = runCatching {
        URI(url).rawQuery.orEmpty().split('&').firstNotNullOfOrNull {
            val p = it.split('=', limit = 2)
            if (p.size == 2 && URLDecoder.decode(p[0], "UTF-8") == name) URLDecoder.decode(p[1], "UTF-8") else null
        }
    }.getOrNull()
    fun absolute(base: String, value: String): String? = runCatching {
        URI(base).resolve(value.trim()).toString().takeIf(::http)
    }.getOrNull()
    private fun b64(value: String): ByteArray = Base64.decode(value.replace('-', '+').replace('_', '/'), Base64.DEFAULT)
    private fun text64(value: String) = String(b64(value), Charsets.UTF_8)
    private fun key(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun decryptGcm(keyHex: String, iv: ByteArray, encrypted: ByteArray): String? = runCatching {
        require(iv.size == 12 && encrypted.size >= 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key(keyHex), "AES"), javax.crypto.spec.GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()
    fun decryptVidrockUrl(payload: String): String? = runCatching {
        val raw = b64(payload)
        require(raw.size >= 28)
        decryptGcm("7f3e9c2a8b5d1f4e6a9c3b7d2e5f8a1c4b6d9e2f5a8c1b4d7e9f2a5c8b1d4e7f", raw.copyOfRange(0, 12), raw.copyOfRange(12, raw.size))
    }.getOrNull()
    fun peachifyDecrypt(payload: String): String? = runCatching {
        val p = payload.split('.')
        require(p.size == 3 && b64(p[2]).size == 16)
        decryptGcm("a8f2a1b5e9c470814f6b2c3a5d8e7f9c1a2b3c4d5e3f7a8b8cad1e2d0a4d5c5d", b64(p[0]), b64(p[1]) + b64(p[2]))
    }.getOrNull()
    // The supplied source uses CTR and excludes the trailing 16 bytes. This is
    // decoding only; callers must still validate the resulting JSON/URLs.
    fun decodeToBeParsed(encoded: String): String? = runCatching {
        val raw = b64(encoded)
        require(raw.size >= 29)
        val ctr = ByteArray(16)
        System.arraycopy(raw, 1, ctr, 0, 12)
        ctr[15] = 2
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        val secret = MessageDigest.getInstance("SHA-256").digest("Xot36i3lK3:v1".toByteArray(Charsets.UTF_8))
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), IvParameterSpec(ctr))
        String(cipher.doFinal(raw.copyOfRange(13, raw.size - 16)), Charsets.UTF_8)
    }.getOrNull()
    private fun rot13(value: String) = value.map { c -> when (c) {
        in 'a'..'z' -> ('a'.code + (c.code - 'a'.code + 13) % 26).toChar()
        in 'A'..'Z' -> ('A'.code + (c.code - 'A'.code + 13) % 26).toChar()
        else -> c
    } }.joinToString("")
    data class Redirect(val target: String?, val handshake: String?)
    fun redirectPayload(html: String): Redirect? = runCatching {
        val pattern = Regex("""s\(\s*['"]o['"]\s*,\s*['"]([A-Za-z0-9+/=]+)['"]|ck\(\s*['"]_wp_http_\d+['"]\s*,\s*['"]([^'"]+)['"]""")
        val encoded = pattern.findAll(html).joinToString("") { it.groupValues[1] + it.groupValues[2] }
        if (encoded.isBlank() || encoded.length > 1_000_000) return null
        val json = JSONObject(text64(rot13(text64(text64(encoded)))))
        val target = text64(json.optString("o")).trim().takeIf(::http)
        val blog = json.optString("blog_url").takeIf(::http)
        val data = Base64.encodeToString(json.optString("data").toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        Redirect(target, blog?.let { it + (if (it.contains('?')) "&" else "?") + "re=" + URLEncoder.encode(data, "UTF-8") })
    }.getOrNull()
    fun hindmoviezsignHShare(rawId: String, domain: String, timestamp: Long = System.currentTimeMillis() / 1000): String {
        val encoded = Base64.encodeToString(rawId.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val secret = text64("NWU5NjA4NWM1NmUwZjU0ZWRhNjU3NzkwYWM1OGQxOWIyNzE0NzljNTA0MzY3ZmM5ZTZhNmMzM2YxZjgyNGU2Yg==")
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val signature = mac.doFinal("$encoded|$timestamp".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }.take(16)
        return "${domain.trimEnd('/')}/r.php?d=${URLEncoder.encode(encoded, "UTF-8")}&t=$timestamp&s=$signature"
    }
    // Balanced JSON scanning respects brackets and escaped quotes inside strings.
    fun arrayAt(text: String, start: Int): String? {
        if (start !in text.indices || text[start] != '[') return null
        var depth = 0; var quoted = false; var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (quoted) {
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '[' -> depth++
                ']' -> { depth--; if (depth == 0) return text.substring(start, i + 1) }
            }
        }
        return null
    }
    fun extractXpassBackups(html: String): List<Pair<String, String>> {
        val match = Regex("""\b(?:var|let|const)\s+backups\s*=\s*\[""").find(html) ?: return emptyList()
        val raw = arrayAt(html, match.range.last) ?: return emptyList()
        val array = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val url = obj.optString("url").takeIf(::http) ?: return@mapNotNull null
            obj.optString("name").ifBlank { "Backup" } to url
        }.distinctBy { it.second }
    }
    fun buildRscBlob(html: String): String = buildString {
        Regex("""self\.__next_f\.push\(\s*\[\s*1\s*,\s*("(?:\\.|[^"\\])*")\s*]\s*\)""")
            .findAll(html).forEach { m ->
                runCatching { org.json.JSONArray("[${m.groupValues[1]}]").getString(0) }.getOrNull()?.let { append(it) }
            }
    }
    fun extractAllLinksArraysJson(blob: String): List<String> = Regex(""""links"\s*:\s*\[""").findAll(blob)
        .mapNotNull { arrayAt(blob, it.range.last) }.toList()
    data class CtgLink(val url: String, val hlsUrl: String?, val quality: String, val type: String,
        val source: String, val language: String, val season: Int?, val episode: Int?,
        val audioTracks: List<Pair<String, String>>)
    fun parseCtgLinks(html: String): List<CtgLink> {
        val arrays = extractAllLinksArraysJson(buildRscBlob(html).ifBlank { html })
        return arrays.flatMap { raw ->
            val array = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return@flatMap emptyList()
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val hls = obj.optString("hls_url").takeIf(::http)
                val url = obj.optString("url").takeIf(::http) ?: hls ?: return@mapNotNull null
                val tracks = obj.optJSONArray("audio_tracks")
                val audio = (0 until (tracks?.length() ?: 0)).mapNotNull { j ->
                    val a = tracks?.optJSONObject(j) ?: return@mapNotNull null
                    a.optString("url").takeIf(::http)?.let { it to a.optString("label").ifBlank { a.optString("language") } }
                }
                CtgLink(url, hls, obj.optString("quality"), obj.optString("type"), obj.optString("source"), obj.optString("language"),
                    obj.optInt("season_number", -1).takeIf { it >= 0 }, obj.optInt("episode_number", -1).takeIf { it >= 0 }, audio)
            }
        }.distinctBy { it.url }
    }
    fun buildMagnetString(hash: String, name: String = "", trackers: List<String> = emptyList(), fileIndex: Int? = null): String? {
        if (!Regex("(?i)([0-9a-f]{40}|[a-z2-7]{32})").matches(hash)) return null
        return buildString {
            append("magnet:?xt=urn:btih:"); append(hash)
            if (name.isNotBlank()) append("&dn=" + URLEncoder.encode(name, "UTF-8"))
            if (fileIndex != null && fileIndex >= 0) append("&index=$fileIndex")
            trackers.filter { it.startsWith("udp://") || http(it) }.distinct().forEach { append("&tr=" + URLEncoder.encode(it, "UTF-8")) }
        }
    }
    fun generateMagnetLink(hash: String, trackerText: String): String? = buildMagnetString(hash, trackers = trackerText.lines().map { it.trim() })
}

// Explicit dispatch also handles domains for which wildcard mainUrl registrations
// are not understood by the host app. Nested links retain their audioTracks.
internal suspend fun movieFoxLoadMaster(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit,
    callback: (ExtractorLink) -> Unit, depth: Int = 0, visited: MutableSet<String> = mutableSetOf()) {
    if (depth > 6 || !MovieFoxMaster.http(url) || !visited.add(url)) return
    val group = when {
        MovieFoxMaster.family(url, "hubcloud", "mcloud", "vicloud", "hubstream") -> "hubcloud"
        MovieFoxMaster.family(url, "vcloud") -> "vcloud"
        MovieFoxMaster.family(url, "gdlink") -> "gdlink"
        MovieFoxMaster.family(url, "gdflix") -> "gdflix"
        MovieFoxMaster.family(url, "fastdlserver", "fastdl", "hubcdn") -> "fastdl"
        MovieFoxMaster.family(url, "gofile") -> "gofile"
        MovieFoxMaster.family(url, "pixeldrain") -> "pixeldrain"
        MovieFoxMaster.family(url, "driveleech", "driveseed") -> "uhd_drive"
        MovieFoxMaster.family(url, "hubdrive", "gamerxyt") -> "gamerxyt"
        MovieFoxMaster.family(url, "vikingfile", "buzzheavier", "transfer") -> "file_hosts"
        MovieFoxMaster.family(url, "linksmod", "howblogs") -> "link_wrappers"
        else -> null
    }
    if (group != null && !isExtractorAllowed(group)) return
    if (MovieFoxMaster.media(url)) {
        val type = when (URI(url).path.substringAfterLast('.').lowercase()) {
            "m3u8" -> ExtractorLinkType.M3U8
            "mpd" -> ExtractorLinkType.DASH
            else -> ExtractorLinkType.VIDEO
        }
        callback(newExtractorLink("MovieFox", "Direct", url, type) { this.referer = referer.orEmpty() })
        return
    }
    suspend fun next(target: String, from: String = url) {
        MovieFoxMaster.absolute(from, target)?.let { movieFoxLoadMaster(it, from, subtitleCallback, callback, depth + 1, visited) }
    }
    when {
        MovieFoxMaster.family(url, "linksmod", "hubdrive", "howblogs", "fastdlserver", "fastdl") -> {
            val response = app.get(url, referer = referer, allowRedirects = false, headers = katBrowserHeaders)
            val location = response.headers["location"]
            if (!location.isNullOrBlank()) {
                val target = MovieFoxMaster.absolute(url, location) ?: return
                next(MovieFoxMaster.query(target, "url")?.takeIf(MovieFoxMaster::http) ?: target)
                return
            }
            val doc = response.document
            val selectors = when {
                MovieFoxMaster.family(url, "linksmod") -> ".view-well > a[href]"
                MovieFoxMaster.family(url, "hubdrive") -> "a.btn[href], a[href*=hubcloud], a[href*=gdflix]"
                MovieFoxMaster.family(url, "howblogs") -> "div.center_it a[href], a[href*=hubcloud], a[href*=gdflix], a[href*=gofile], a[href*=driveleech], a.button[href]"
                else -> "a[href*=gdflix], a[href*=gdlink], a[href*=hubcloud], a.button[href], a.btn[href]"
            }
            val links = doc.select(selectors).map { it.attr("href") }.distinct().take(12)
            for (link in links) next(link)
            if (links.isEmpty()) loadExtractor(url, referer, subtitleCallback, callback)
        }
        MovieFoxMaster.family(url, "vcloud", "mcloud", "vicloud") -> VCloud().getUrl(url, referer, subtitleCallback, callback)
        MovieFoxMaster.family(url, "hubcloud") -> KatHubCloudExtractor().getUrl(url, referer, subtitleCallback, callback)
        MovieFoxMaster.family(url, "gdflix", "gdlink") -> KatGDFlixExtractor().getUrl(url, referer, subtitleCallback, callback)
        MovieFoxMaster.family(url, "gofile") -> Gofile().getUrl(url, referer, subtitleCallback, callback)
        MovieFoxMaster.family(url, "driveleech", "driveseed") -> Driveleech().getUrl(url, referer, subtitleCallback, callback)
        MovieFoxMaster.family(url, "pixeldrain") -> PixeldrainExtractor().getUrl(url, referer, subtitleCallback, callback)
        // These leaf protocols are maintained by the installed Cloudstream app.
        // A file-host landing page must never be emitted as a playable VIDEO URL.
        else -> loadExtractor(url, referer, subtitleCallback, callback)
    }
}

class MovieFoxMasterHost : ExtractorApi() {
    override val name = "MovieFox Master Hosts"
    override val mainUrl = "https://mcloud.*"
    override val requiresReferer = false
    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        movieFoxLoadMaster(url, referer, subtitleCallback, callback)
    }
}

class MovieFoxFibwatchExtractor : ExtractorApi() {
    override val name = "Fibwatch"
    override val mainUrl = "https://fibwatch.art"
    override val requiresReferer = true
    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        val headers = mapOf("User-Agent" to CS_EXT_UA, "Referer" to "https://urlshortlink.top/", "Origin" to "https://urlshortlink.top")
        val visited = mutableSetOf<String>()
        suspend fun resolve(target: String, depth: Int): String? {
            if (depth > 4 || !MovieFoxMaster.http(target) || !visited.add(target)) return null
            if (MovieFoxMaster.media(target)) return target
            MovieFoxMaster.query(target, "url")?.takeIf(MovieFoxMaster::http)?.let { embedded ->
                resolve(embedded, depth + 1)?.let { return it }
            }
            val response = app.get(target, headers = headers, timeout = 10)
            val html = response.text.replace("\\/", "/")
            val doc = response.document
            val direct = Regex("""https?://[^\s"'<>`\\]+""").findAll(html).map { it.value.replace("&amp;", "&") }
                .firstOrNull(MovieFoxMaster::media)
            if (direct != null) return direct
            val links = doc.select("a.hidden-button.buttonDownloadnew[href], a[href*=watch2], iframe[src]")
            for (element in links.take(5)) {
                val child = MovieFoxMaster.absolute(target, element.attr(if (element.tagName() == "iframe") "src" else "href")) ?: continue
                if (MovieFoxMaster.family(child, "youtube", "youtu", "google")) continue
                resolve(child, depth + 1)?.let { return it }
            }
            return null
        }
        val resolved = resolve(url, 0) ?: return
        callback(newExtractorLink(name, name, resolved, if (URI(resolved).path.endsWith(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO) {
            this.headers = headers
            this.referer = headers.getValue("Referer")
            this.quality = getQualityFromName(resolved)
        })
    }
}

class MovieFoxXpassExtractor : ExtractorApi() {
    override val name = "Xpass"
    override val mainUrl = "https://play.xpass.top"
    override val requiresReferer = true
    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        val html = app.get(url, referer = referer ?: "$mainUrl/").text
        for ((_, target) in MovieFoxMaster.extractXpassBackups(html).take(12)) movieFoxLoadMaster(target, url, subtitleCallback, callback)
    }
}

class MovieFoxCtgExtractor : ExtractorApi() {
    override val name = "CTGMovies"
    override val mainUrl = "https://ctgmovies.com"
    override val requiresReferer = true
    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        val html = app.get(url, referer = referer ?: "$mainUrl/").text
        for (link in MovieFoxMaster.parseCtgLinks(html)) {
            // An episode selection belongs to the provider. Do not choose an
            // arbitrary episode when this generic extractor is given a season.
            if (link.season != null || link.episode != null) continue
            val target = link.hlsUrl ?: link.url
            // HLS/DASH manifests can still be accompanied by separate audio
            // URLs in CTG payloads. Keep the tracks for every stream type;
            // dropping them for HLS was the reason Hindi/English/Tamil tracks
            // disappeared from the player.
            val audio = link.audioTracks.map {
                com.lagradost.cloudstream3.newAudioFile(it.first) { this.headers = mapOf("Referer" to "$mainUrl/") }
            }
            callback(newExtractorLink(name, "$name ${link.quality} ${link.language}".trim(), target,
                if (link.hlsUrl != null || link.type.contains("hls", true) || URI(target).path.endsWith("m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO) {
                this.audioTracks = audio
                this.referer = "$mainUrl/"
                this.quality = getQualityFromName(link.quality)
            })
        }
    }
}

// Shared, testable rules for website domain routing. API/manifest URLs are excluded
// by the settings adapter; paths and signed query bytes are never reconstructed.
internal object MovieFoxMirrorPolicy {
    fun origin(value: String): String? = runCatching {
        val u = URI(value)
        require(u.scheme in listOf("https", "http") && !u.host.isNullOrBlank() && u.userInfo == null)
        "${u.scheme}://${u.host.lowercase()}" + if (u.port >= 0) ":${u.port}" else ""
    }.getOrNull()
    fun root(value: String): String? = runCatching {
        val u = URI(value)
        require(u.rawQuery == null && u.rawFragment == null && u.path.orEmpty() in listOf("", "/"))
        origin(value)
    }.getOrNull()
    fun rewrite(url: String, from: String, to: String): String? = runCatching {
        require(origin(url) == origin(from))
        val target = root(to) ?: return null
        val u = URI(url)
        target + u.rawPath.orEmpty() + (u.rawQuery?.let { "?$it" } ?: "") + (u.rawFragment?.let { "#$it" } ?: "")
    }.getOrNull()
    fun challenge(body: String): Boolean {
        val low = body.take(65536).lowercase()
        return (low.contains("<html") || low.contains("<!doctype html")) &&
            listOf("cf-chl-", "challenge-platform", "just a moment", "verify you are human", "checking your browser").any { it in low }
    }
    fun classify(code: Int, body: String, brand: String): String {
        val low = body.take(65536).lowercase()
        return when {
            code == 429 -> "RATE LIMITED"
            challenge(body) || code == 403 -> "NEEDS VERIFICATION"
            code == -2 -> "TIMEOUT"
            code <= 0 -> "NETWORK ERROR"
            code !in 200..299 -> "HTTP $code"
            listOf("domain is for sale", "buy this domain", "domain has expired", "sedoparking", "domain is parked").any { it in low } -> "PARKED DOMAIN"
            !low.contains("<html") && !low.contains("<!doctype html") -> "UNVERIFIED PAGE"
            !low.replace(Regex("[^a-z0-9]"), "").contains(brand.lowercase().replace(Regex("[^a-z0-9]"), "")) -> "SITE MISMATCH"
            else -> "SITE REACHABLE"
        }
    }
    fun retryable(code: Int, url: String): Boolean = code in setOf(-1, -2, 403, 429, 500, 502, 503, 504, 520, 521, 522, 523, 524) ||
        (code == 404 && runCatching { URI(url).path.orEmpty() in listOf("", "/") }.getOrDefault(false))
    fun mirrorHeaders(headers: Map<String, String>, from: String, to: String): Map<String, String> {
        val safe = setOf("user-agent", "accept", "accept-language", "cache-control", "range", "content-type")
        val targetOrigin = origin(to) ?: return emptyMap()
        return headers.mapNotNull { (k, v) -> when {
            k.lowercase() in safe -> k to v
            k.equals("Referer", true) -> rewrite(v, from, targetOrigin)?.let { k to it }
            k.equals("Origin", true) && origin(v) == origin(from) -> origin(to)?.let { k to it }
            else -> null
        } }.toMap()
    }
}

internal class MovieFoxMirrorRouter(private val clock: () -> Long = { System.currentTimeMillis() }) {
    data class Probe(val url: String, val status: String, val latency: Long = 0, val code: Int = 0)
    data class Choice(val url: String?, val status: String, val checkedAt: Long, val latency: Long = 0, val code: Int = 0)
    private val states = java.util.concurrent.ConcurrentHashMap<String, Choice>()
    private val locks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    fun state(key: String): Choice? = states[key]
    fun restore(key: String, choice: Choice) { states[key] = choice }
    suspend fun choose(key: String, candidates: List<String>, excluded: Set<String> = emptySet(), force: Boolean = false,
        probe: suspend (String) -> Probe): Choice {
        val mutex = locks.getOrPut(key) { kotlinx.coroutines.sync.Mutex() }
        mutex.lock()
        try {
            val old = states[key]
            val age = old?.let { clock() - it.checkedAt } ?: Long.MAX_VALUE
            if (!force && old != null && age in 0 until (if (old.url == null) 120_000L else 600_000L) &&
                (old.url == null || (old.url !in excluded && old.url in candidates))) return old
            var last = Probe("", "NO AVAILABLE MIRROR")
            for (candidate in candidates.mapNotNull(MovieFoxMirrorPolicy::root).distinct().filterNot { it in excluded }.take(3)) {
                kotlinx.coroutines.currentCoroutineContext().ensureActiveMirror()
                last = probe(candidate)
                if (last.status == "SITE REACHABLE") {
                    val result = Choice(MovieFoxMirrorPolicy.root(last.url), last.status, clock(), last.latency, last.code)
                    if (result.url != null) { states[key] = result; return result }
                }
            }
            return Choice(null, last.status, clock(), last.latency, last.code).also { states[key] = it }
        } finally { mutex.unlock() }
    }
    private fun kotlin.coroutines.CoroutineContext.ensureActiveMirror() {
        this[kotlinx.coroutines.Job]?.let { if (!it.isActive) throw kotlinx.coroutines.CancellationException("Mirror check cancelled") }
    }
}

// YouTube/NewPipe may return a video URL plus separate audioTracks. Keep the
// extractor link intact; the player needs those tracks and their own headers.
internal fun movieFoxYoutubeVideoId(raw: String): String? {
    val input = raw.trim()
    val id = Regex("^[A-Za-z0-9_-]{11}$")
    if (id.matches(input)) return input
    return runCatching {
        val uri = URI(input)
        val host = uri.host.orEmpty().lowercase().removePrefix("www.")
        val candidate = when (host) {
            "youtu.be" -> uri.path.trim('/').substringBefore('/')
            "youtube.com", "m.youtube.com", "music.youtube.com", "youtube-nocookie.com" -> {
                val queryId = uri.rawQuery.orEmpty().split('&').firstOrNull { it.substringBefore('=') == "v" }
                    ?.substringAfter('=')?.let { URLDecoder.decode(it, "UTF-8") }
                queryId ?: uri.path.split('/').filter { it.isNotBlank() }.let { parts ->
                    if (parts.size >= 2 && parts[0] in setOf("embed", "shorts", "live", "v")) parts[1] else ""
                }
            }
            else -> ""
        }
        candidate.takeIf { id.matches(it) }
    }.getOrNull()
}

/**
 * Reads language metadata from YouTube adaptive audio formats. DASH/HLS links
 * retain the metadata in the player, while this short summary is also shown in
 * MovieFox's source picker on devices that hide track details.
 */
internal fun movieFoxYoutubeAudioLabels(streamingData: JSONObject?): List<String> {
    if (streamingData == null) return emptyList()
    val arrays = listOfNotNull(
        streamingData.optJSONArray("adaptiveFormats"),
        streamingData.optJSONArray("formats")
    )
    val labels = mutableListOf<String>()
    arrays.forEach { formats ->
        for (i in 0 until formats.length()) {
            val format = formats.optJSONObject(i) ?: continue
            val mime = format.optString("mimeType")
            val audioTrack = format.optJSONObject("audioTrack")
            val isAudio = mime.startsWith("audio/", true) ||
                format.optInt("audioChannels", 0) > 0 || audioTrack != null
            if (!isAudio) continue
            val displayName = audioTrack?.optJSONObject("displayName")?.optString("simpleText").orEmpty()
                .ifBlank {
                    audioTrack?.optJSONObject("displayName")?.optJSONArray("runs")
                        ?.optJSONObject(0)?.optString("text").orEmpty()
                }
            val raw = audioTrack?.optString("languageCode").orEmpty()
                .ifBlank { format.optString("languageCode") }
                .ifBlank { displayName }
            movieFoxYoutubeLanguageCode(raw)?.let { labels += it }
        }
    }
    return labels.distinct()
}

private fun movieFoxYoutubeLanguageCode(raw: String): String? {
    val value = raw.trim().lowercase(java.util.Locale.US)
    if (value.isBlank()) return null
    return when {
        value.matches(Regex(".*(hindi|^hi(?:[-_].*)?$|\\bhi\\b).*")) -> "HI"
        value.matches(Regex(".*(english|^en(?:[-_].*)?$|\\ben\\b).*")) -> "EN"
        value.matches(Regex(".*(tamil|^ta(?:[-_].*)?$|\\bta\\b).*")) -> "TA"
        value.matches(Regex(".*(telugu|^te(?:[-_].*)?$|\\bte\\b).*")) -> "TE"
        value.matches(Regex(".*(malayalam|^ml(?:[-_].*)?$|\\bml\\b).*")) -> "ML"
        value.matches(Regex(".*(kannada|^kn(?:[-_].*)?$|\\bkn\\b).*")) -> "KN"
        value.matches(Regex(".*(bengali|bangla|^bn(?:[-_].*)?$|\\bbn\\b).*")) -> "BN"
        value.matches(Regex(".*(marathi|^mr(?:[-_].*)?$|\\bmr\\b).*")) -> "MR"
        value.matches(Regex(".*(punjabi|^pa(?:[-_].*)?$|\\bpa\\b).*")) -> "PA"
        value.matches(Regex(".*(gujarati|^gu(?:[-_].*)?$|\\bgu\\b).*")) -> "GU"
        value.matches(Regex(".*(japanese|^ja(?:[-_].*)?$|\\bja\\b).*")) -> "JA"
        value.matches(Regex(".*(korean|^ko(?:[-_].*)?$|\\bko\\b).*")) -> "KO"
        value.matches(Regex(".*(chinese|mandarin|^zh(?:[-_].*)?$|\\bzh\\b).*")) -> "ZH"
        value.matches(Regex(".*(spanish|^es(?:[-_].*)?$|\\bes\\b).*")) -> "ES"
        value.matches(Regex(".*(french|^fr(?:[-_].*)?$|\\bfr\\b).*")) -> "FR"
        value.matches(Regex(".*(german|^de(?:[-_].*)?$|\\bde\\b).*")) -> "DE"
        value.matches(Regex(".*(arabic|^ar(?:[-_].*)?$|\\bar\\b).*")) -> "AR"
        value.matches(Regex(".*(russian|^ru(?:[-_].*)?$|\\bru\\b).*")) -> "RU"
        value.matches(Regex(".*(turkish|^tr(?:[-_].*)?$|\\btr\\b).*")) -> "TR"
        value.matches(Regex(".*(portuguese|^pt(?:[-_].*)?$|\\bpt\\b).*")) -> "PT"
        else -> null
    }
}

internal fun movieFoxYoutubeCanPlayWithAudio(link: ExtractorLink, isCasting: Boolean): Boolean {
    if (!link.url.startsWith("https://") && !link.url.startsWith("http://")) return false
    val pairedAudio = link.audioTracks.any { it.url.startsWith("https://") || it.url.startsWith("http://") }
    // Casting cannot assume the receiver merges Cloudstream's external audio list.
    if (pairedAudio) return !isCasting
    if (link.type == ExtractorLinkType.M3U8 || link.type == ExtractorLinkType.DASH) return true
    if (link.type != ExtractorLinkType.VIDEO) return false
    val itag = Regex("""[?&]itag=(\d+)(?:&|$)""").find(link.url)?.groupValues?.get(1)?.toIntOrNull()
    // Positive identification of combined A/V; unknown adaptive itags are not
    // evidence of audio. Do not maintain a never-complete video-only blacklist.
    return itag in setOf(18, 22, 37, 38) && !link.url.contains("acodec=none", true)
}

internal fun movieFoxYoutubeMuxedFormat(mime: String, audioChannels: Int, audioQuality: String, itag: Int): Boolean {
    if (!mime.startsWith("video/", true)) return false
    val audioCodec = Regex("""(?i)\b(mp4a|opus|vorbis|aac)(?:[.\s,";]|$)""").containsMatchIn(mime)
    return audioCodec || audioChannels > 0 || audioQuality.startsWith("AUDIO_QUALITY_") || itag in setOf(18, 22, 37, 38)
}

