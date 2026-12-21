package com.hungrysturdy

import android.util.Base64
import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.Calendar

open class BaseJWPExtractor : ExtractorApi() {
    override var name = "BaseJWP"
    override var mainUrl = "https://example.com"
    override val requiresReferer = true

    protected val defaultUserAgent =
        "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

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
        val pageReferer = referer ?: "$mainUrl/"
        val embedOrigin = getOrigin(url)
        val emittedUrls = mutableSetOf<String>()

        val pageHeaders = mapOf(
            "User-Agent" to defaultUserAgent,
            "Referer" to pageReferer,
            "Origin" to embedOrigin,
            "Accept" to "*/*"
        )

        val responseObj = app.get(url, referer = pageReferer, headers = pageHeaders)
        val response = responseObj.text

        val streamHeaders = mapOf(
            "User-Agent" to defaultUserAgent,
            "Referer" to url,
            "Origin" to embedOrigin,
            "Accept" to "*/*"
        )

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
                subtitleCallback.invoke(
                    newSubtitleFile(
                        lang = "Hindi / English",
                        url = subUrl
                    )
                )
            }
    }
}

// ==========================================
// mCloud Extractor (FSL Minute Token, PixelServer, 10Gbps)
// ==========================================
open class MCloudExtractor : ExtractorApi() {
    override var name = "mCloud"
    override var mainUrl = "https://mcloud.best"
    override val requiresReferer = false

    private val browserHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val cleanInput = url.replace("&amp;", "&").trim()
        val resp = app.get(cleanInput, referer = referer, headers = browserHeaders)
        val doc = resp.document
        val currentUrl = resp.url.ifBlank { cleanInput }
        val emitted = mutableSetOf<String>()

        val fslEl = doc.selectFirst("#fsl[data-minute-base-url], [data-minute-base-url]")
        val minuteBaseUrl = fslEl?.attr("data-minute-base-url")?.trim().orEmpty()
        if (minuteBaseUrl.isNotEmpty()) {
            val minuteStr = Calendar.getInstance().get(Calendar.MINUTE).toString().padStart(2, '0')
            val fslUrl = (minuteBaseUrl + "1" + minuteStr).replace("&amp;", "&").trim()
            if (fslUrl.startsWith("http") && emitted.add(fslUrl)) {
                callback.invoke(
                    newExtractorLink(
                        source = this.name,
                        name = "mCloud [FSL Server]",
                        url = fslUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = ""
                        this.quality = Qualities.P1080.value
                    }
                )
            }
        }

        doc.select("a[href]").forEach { a ->
            val href = a.attr("abs:href").ifBlank { a.attr("href") }.replace("&amp;", "&").trim()
            if (!href.startsWith("http") || href.contains("t.me") || href.contains("telegram")) return@forEach

            val label = a.text().trim()
            val lowerHref = href.lowercase()
            val lowerLabel = label.lowercase()

            when {
                lowerHref.contains("pixeldrain") || lowerLabel.contains("pixelserver") -> {
                    if (emitted.add(href)) {
                        loadExtractor(href, currentUrl, subtitleCallback, callback)
                    }
                }
                lowerHref.contains("hubcloud") || lowerLabel.contains("10gbps") || lowerLabel.contains("server") -> {
                    if (emitted.add(href)) {
                        callback.invoke(
                            newExtractorLink(
                                source = this.name,
                                name = "mCloud [${label.ifBlank { "10Gbps Server" }}]",
                                url = href,
                                type = ExtractorLinkType.VIDEO
                            ) {
                                this.referer = currentUrl
                                this.quality = Qualities.P1080.value
                            }
                        )
                    }
                }
            }
        }
    }
}

// ==========================================
// Vega Drive Extractor (Vegadrop, Transferit, Gofile, Buzzheavier, VikingFile)
// ==========================================
open class VegaDriveExtractor : ExtractorApi() {
    override var name = "VegaDrive"
    override var mainUrl = "https://one.vegadrive.me"
    override val requiresReferer = false

    private val browserHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    private fun getOrigin(targetUrl: String): String {
        return try {
            val uri = URI(targetUrl)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            mainUrl
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val cleanInput = url.replace("&amp;", "&").trim()
        val resp = app.get(cleanInput, referer = referer, headers = browserHeaders)
        val html = resp.text
        val doc = resp.document
        val currentUrl = resp.url.ifBlank { cleanInput }
        val origin = getOrigin(currentUrl)
        val emitted = mutableSetOf<String>()

        val fileId = Regex("""/api/file/([A-Za-z0-9_-]+)""").find(html)?.groupValues?.get(1)
        if (!fileId.isNullOrBlank()) {
            runCatching {
                val apiText = app.get("$origin/api/file/$fileId", referer = currentUrl, headers = browserHeaders).text.trim()
                if (apiText.startsWith("{")) {
                    val obj = JSONObject(apiText)
                    val direct = obj.optString("downloadUrl")
                        .ifBlank { obj.optString("url") }
                        .ifBlank { obj.optString("link") }
                        .replace("\\/", "/")
                        .trim()
                    if (direct.isNotBlank() && direct != "null") {
                        val resolved = if (direct.startsWith("http")) direct else "$origin${if (direct.startsWith("/")) "" else "/"}$direct"
                        if (emitted.add(resolved)) {
                            callback.invoke(
                                newExtractorLink(
                                    source = this.name,
                                    name = "VegaDrive [API Direct]",
                                    url = resolved,
                                    type = ExtractorLinkType.VIDEO
                                ) {
                                    this.referer = currentUrl
                                    this.quality = Qualities.P1080.value
                                }
                            )
                        }
                    }
                }
            }
        }

        val mirrorKeywords = listOf(
            "skydrop" to "Vegadrop 10Gbps Direct",
            "transferit" to "Transferit",
            "gofile" to "Gofile",
            "buzzheavier" to "Buzzheavier",
            "vikingfile" to "VikingFile"
        )

        doc.select("a[href]").forEach { a ->
            val rawHref = a.attr("abs:href").ifBlank { a.attr("href") }.replace("&amp;", "&").trim()
            if (rawHref.isBlank() || rawHref.startsWith("javascript:", true) || rawHref.startsWith("#")) return@forEach

            val resolvedHref = if (rawHref.startsWith("http")) {
                rawHref
            } else {
                "$origin${if (rawHref.startsWith("/")) "" else "/"}$rawHref"
            }

            if (resolvedHref.contains("t.me") || resolvedHref.contains("telegram")) return@forEach

            val label = a.text().trim()
            val lowerHref = resolvedHref.lowercase()
            val lowerLabel = label.lowercase()

            val matched = mirrorKeywords.firstOrNull { (key, _) ->
                lowerHref.contains("/$key") || lowerHref.contains(key) || lowerLabel.contains(key)
            }

            if (matched != null && emitted.add(resolvedHref)) {
                val mirrorTitle = label.ifBlank { matched.second }
                if (matched.first == "gofile" || lowerHref.contains("gofile.io")) {
                    loadExtractor(resolvedHref, currentUrl, subtitleCallback, callback)
                } else {
                    callback.invoke(
                        newExtractorLink(
                            source = this.name,
                            name = "VegaDrive [$mirrorTitle]",
                            url = resolvedHref,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.referer = currentUrl
                            this.quality = Qualities.P1080.value
                        }
                    )
                }
            }
        }
    }
}

// ==========================================
// DOTFLIX Extractor (POST /api/extract-download + sharingCode & proof)
// ==========================================
open class DotflixExtractor : ExtractorApi() {
    override var name = "DOTFLIX"
    override var mainUrl = "https://dt.dotflix.website"
    override val requiresReferer = false

    private val browserHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    private fun getOrigin(targetUrl: String): String {
        return try {
            val uri = URI(targetUrl)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            mainUrl
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val cleanInput = url.replace("&amp;", "&").trim()
        val resp = app.get(cleanInput, referer = referer, headers = browserHeaders)
        val html = resp.text
        val doc = resp.document
        val currentUrl = resp.url.ifBlank { cleanInput }
        val origin = getOrigin(currentUrl)
        val emitted = mutableSetOf<String>()

        val sharingCode = Regex("""sharingCode\s*[:=]\s*["']([a-fA-F0-9]+)["']""")
            .find(html)?.groupValues?.get(1)
            ?: doc.selectFirst("input[name=sharingCode], [data-sharing-code]")
                ?.let { it.attr("value").ifBlank { it.attr("data-sharing-code") } }
            ?: ""

        val proof = Regex("""[?&]proof=([A-Za-z0-9_%-]+)""").find(currentUrl)?.groupValues?.get(1)
            ?: Regex("""proof\s*[:=]\s*["']([A-Za-z0-9_%-]+)["']""").find(html)?.groupValues?.get(1)

        if (sharingCode.isNotBlank()) {
            val endpoint = if (!proof.isNullOrBlank()) {
                "$origin/api/extract-download?proof=$proof"
            } else {
                "$origin/api/extract-download"
            }

            val payload = JSONObject().apply {
                put("sharingCode", sharingCode)
            }.toString()

            val body = payload.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
            val apiHeaders = browserHeaders + mapOf(
                "Content-Type" to "application/json",
                "Accept" to "application/json, text/plain, */*",
                "Origin" to origin
            )

            runCatching {
                val apiText = app.post(
                    url = endpoint,
                    headers = apiHeaders,
                    referer = currentUrl,
                    requestBody = body
                ).text.trim()

                if (apiText.startsWith("{")) {
                    val obj = JSONObject(apiText)
                    val direct = obj.optString("downloadUrl")
                        .ifBlank { obj.optString("url") }
                        .ifBlank { obj.optString("link") }
                        .replace("\\/", "/")
                        .trim()

                    if (direct.isNotBlank() && direct != "null") {
                        val resolved = if (direct.startsWith("http")) direct else "$origin${if (direct.startsWith("/")) "" else "/"}$direct"
                        if (emitted.add(resolved)) {
                            if (resolved.contains("pixeldrain")) {
                                loadExtractor(resolved, currentUrl, subtitleCallback, callback)
                            } else {
                                callback.invoke(
                                    newExtractorLink(
                                        source = this.name,
                                        name = "DOTFLIX [Direct]",
                                        url = resolved,
                                        type = ExtractorLinkType.VIDEO
                                    ) {
                                        this.referer = currentUrl
                                        this.quality = Qualities.P1080.value
                                    }
                                )
                            }
                        }
                    }

                    val mirrors = obj.optJSONArray("mirrors") ?: obj.optJSONArray("servers")
                    if (mirrors != null) {
                        for (i in 0 until mirrors.length()) {
                            val item = mirrors.optJSONObject(i)
                            val mUrl = item?.optString("url").orEmpty().replace("\\/", "/").trim()
                            if (mUrl.isNotBlank() && mUrl != "null") {
                                val resolvedM = if (mUrl.startsWith("http")) mUrl else "$origin${if (mUrl.startsWith("/")) "" else "/"}$mUrl"
                                if (emitted.add(resolvedM)) {
                                    val mName = item?.optString("name").orEmpty().ifBlank { "Mirror ${i + 1}" }
                                    callback.invoke(
                                        newExtractorLink(
                                            source = this.name,
                                            name = "DOTFLIX [$mName]",
                                            url = resolvedM,
                                            type = ExtractorLinkType.VIDEO
                                        ) {
                                            this.referer = currentUrl
                                            this.quality = Qualities.P1080.value
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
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
        val normalizedUrl = url
            .replace(mainUrl, "https://streamtape.com", ignoreCase = true)
            .replace("/v/", "/e/", ignoreCase = true)
        val pageReferer = referer ?: "https://hindidrama.net/"

        val html = app.get(
            normalizedUrl,
            referer = pageReferer,
            headers = mapOf(
                "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36",
                "Referer" to pageReferer
            )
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
                }
            )
        }
    }
}

class StreamTapeToExtractor : StreamTapeExtractor() { override var mainUrl = "https://streamtape.to" }
class StreamTapeNetExtractor : StreamTapeExtractor() { override var mainUrl = "https://streamtape.net" }
class StreamTapeXyzExtractor : StreamTapeExtractor() { override var mainUrl = "https://streamtape.xyz" }
class ShaveTapeExtractor : StreamTapeExtractor() { override var mainUrl = "https://shavetape.cash" }
class StrCloudExtractor : StreamTapeExtractor() { override var mainUrl = "https://strcloud.link" }
class StrTapeTechExtractor : StreamTapeExtractor() { override var mainUrl = "https://strtape.tech" }
class StapeFunExtractor : StreamTapeExtractor() { override var mainUrl = "https://stape.fun" }

// ==========================================
// Voe (All Unique Mirrors)
// ==========================================
open class VoeExtractor : BaseJWPExtractor() {
    override var name = "Voe"
    override var mainUrl = "https://voe.sx"

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val pageReferer = referer ?: "$mainUrl/"
        val response = app.get(
            url,
            referer = pageReferer,
            headers = mapOf("User-Agent" to defaultUserAgent, "Referer" to pageReferer)
        ).text

        val redirectUrl = Regex("""window\.location\.href\s*=\s*['"](https?://[^'"]+)['"]""")
            .find(response)?.groupValues?.get(1)
        val html = if (!redirectUrl.isNullOrBlank()) {
            app.get(redirectUrl, referer = url, headers = mapOf("User-Agent" to defaultUserAgent)).text
        } else {
            response
        }

        val activeUrl = redirectUrl ?: url
        val streamHeaders = mapOf(
            "User-Agent" to defaultUserAgent,
            "Referer" to activeUrl,
            "Origin" to getOrigin(activeUrl)
        )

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
    }
}

class VoeToExtractor : VoeExtractor() { override var mainUrl = "https://voe.to" }
class VoeCoExtractor : VoeExtractor() { override var mainUrl = "https://voe.co" }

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
    }
}

class PixeldrainDevExtractor : PixeldrainExtractor() { override var mainUrl = "https://pixeldrain.dev" }

// ==========================================
// VidPrime, Nitrox, NxStreamHub, Vibuxer
// ==========================================
class VidPrimeExtractor : BaseJWPExtractor() { override var name = "VidPrime"; override var mainUrl = "https://vidprime.top" }
class NitroxExtractor : BaseJWPExtractor() { override var name = "Nitrox"; override var mainUrl = "https://wts.itsnitrox.tech" }
class NxStreamHubExtractor : BaseJWPExtractor() { override var name = "NxStreamHub"; override var mainUrl = "https://proxy.nxstreamhub.workers.dev" }
class VibuxerExtractor : BaseJWPExtractor() { override var name = "Vibuxer"; override var mainUrl = "https://vibuxer.com" }

// ==========================================
// LuluStream, Vidara, Rabbitstream, UpCloud, MegaCloud & Others
// ==========================================
class LuluVidExtractor : BaseJWPExtractor() { override var name = "LuluStream"; override var mainUrl = "https://luluvid.com" }
class LuluStreamAltExtractor : BaseJWPExtractor() { override var name = "LuluStream"; override var mainUrl = "https://lulustream.com" }
class LuluVdoExtractor : BaseJWPExtractor() { override var name = "LuluStream"; override var mainUrl = "https://luluvdo.com" }

class VidaraExtractor : BaseJWPExtractor() { override var name = "Vidara"; override var mainUrl = "https://vidara.to" }
class VidaraAltExtractor : BaseJWPExtractor() { override var name = "Vidara"; override var mainUrl = "https://vidara.so" }

class RabbitstreamExtractor : BaseJWPExtractor() { override var name = "Rabbitstream"; override var mainUrl = "https://rabbitstream.net" }
class UpCloudExtractor : BaseJWPExtractor() { override var name = "UpCloud"; override var mainUrl = "https://upcloud.to" }
class MegaCloudExtractor : BaseJWPExtractor() { override var name = "MegaCloud"; override var mainUrl = "https://megacloud.tv" }
class MegaCloudClubExtractor : BaseJWPExtractor() { override var name = "MegaCloud"; override var mainUrl = "https://megacloud.club" }

class StreamWishExtractor : BaseJWPExtractor() { override var name = "StreamWish"; override var mainUrl = "https://streamwish.to" }
class FilemoonExtractor : BaseJWPExtractor() { override var name = "Filemoon"; override var mainUrl = "https://filemoon.sx" }
class EarnVidsExtractor : BaseJWPExtractor() { override var name = "EarnVids"; override var mainUrl = "https://earnvids.com" }
class EarnVidsProExtractor : BaseJWPExtractor() { override var name = "EarnVids"; override var mainUrl = "https://dingtezuni.com" }
class UpBoltExtractor : BaseJWPExtractor() { override var name = "UpBolt"; override var mainUrl = "https://upbolt.to" }
class UpBoltTvExtractor : BaseJWPExtractor() { override var name = "UpBolt"; override var mainUrl = "https://upbolt.tv" }
class AbyssExtractor : BaseJWPExtractor() { override var name = "Abyss"; override var mainUrl = "https://player.abyssplayer.com" }
class AbyssCdnExtractor : BaseJWPExtractor() { override var name = "Abyss"; override var mainUrl = "https://abysscdn.com" }
class ShortIcuExtractor : BaseJWPExtractor() { override var name = "Abyss"; override var mainUrl = "https://short.icu" }
class LPlayGoExtractor : BaseJWPExtractor() { override var name = "LPlayGo"; override var mainUrl = "https://lplaygo.com" }
class VidMolyExtractor : BaseJWPExtractor() { override var name = "VidMoly"; override var mainUrl = "https://vidmoly.me" }
class SwVidMolyExtractor : BaseJWPExtractor() { override var name = "VidMoly"; override var mainUrl = "https://sw.vidmoly.me" }
class VidMolyToExtractor : BaseJWPExtractor() { override var name = "VidMoly"; override var mainUrl = "https://vidmoly.to" }

// ==========================================
// FlixCloud Extractor
// ==========================================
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

// ==========================================
// GDFlix Extractor
// ==========================================
open class GDFlixExtractor : ExtractorApi() {
    override val name = "GDFlix"
    override val mainUrl = "https://gdflix.vip"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val links = collectLinks(url, referer, subtitleCallback)
        for (link in links) {
            callback.invoke(link)
        }
    }

    internal suspend fun collectLinks(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit
    ): List<ExtractorLink> {
        val results = mutableListOf<ExtractorLink>()
        val seenUrls = linkedSetOf<String>()

        val pageUrl: String = resolveUrl(url, mainUrl)
        val response = app.get(pageUrl, referer = referer ?: mainUrl)
        val basePageUrl: String = response.url.ifBlank { pageUrl }
        val doc = response.document

        val fileTitle: String = doc.selectFirst("ul.list-group li")
            ?.text()
            ?.substringAfter(":", "")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: doc.title().substringAfter("|", "").trim().ifBlank { name }

        val baseQuality: Int = detectQualityFromText(fileTitle)

        val buttons = doc.select(".card-body a.btn[href], .card-body a[href]")
            .mapNotNull { el ->
                val rawHref: String = el.attr("href").trim()
                if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:")) {
                    return@mapNotNull null
                }
                val resolved: String = resolveUrl(rawHref, basePageUrl)
                val label: String = el.text().replace(Regex("""\s+"""), " ").trim().ifBlank { "Mirror" }
                label to resolved
            }
            .distinctBy { it.second }

        for ((label, targetUrl) in buttons) {
            if (targetUrl.contains("/login", ignoreCase = true) ||
                targetUrl.contains("t.me/", ignoreCase = true) ||
                targetUrl.contains("filesgram.xyz", ignoreCase = true) ||
                targetUrl.contains("movies4u.foo", ignoreCase = true)
            ) {
                continue
            }

            when {
                label.contains("Instant DL", ignoreCase = true) ||
                    label.contains("DIRECT SERVER", ignoreCase = true) ||
                    targetUrl.contains(".mkv", ignoreCase = true) ||
                    targetUrl.contains(".mp4", ignoreCase = true) ||
                    targetUrl.contains(".m3u8", ignoreCase = true) -> {
                    if (seenUrls.add(targetUrl)) {
                        val streamType = if (targetUrl.contains(".m3u8", ignoreCase = true)) {
                            ExtractorLinkType.M3U8
                        } else {
                            ExtractorLinkType.VIDEO
                        }
                        results.add(
                            newExtractorLink(
                                source = name,
                                name = "$name - $label",
                                url = targetUrl,
                                type = streamType
                            ) {
                                this.referer = basePageUrl
                                this.quality = baseQuality
                            }
                        )
                    }
                }

                targetUrl.contains("/cloud/", ignoreCase = true) ||
                    label.contains("FAST CLOUD", ignoreCase = true) ||
                    label.contains("ZIPDISK", ignoreCase = true) -> {
                    val cloudLinks = extractFromCloudPage(targetUrl, basePageUrl, baseQuality, subtitleCallback)
                    for (cl in cloudLinks) {
                        if (seenUrls.add(cl.url)) {
                            results.add(cl)
                        }
                    }
                }

                else -> {
                    if (seenUrls.add(targetUrl)) {
                        loadExtractor(targetUrl, basePageUrl, subtitleCallback) { extLink ->
                            results.add(extLink)
                        }
                    }
                }
            }
        }

        return results
    }

    private suspend fun extractFromCloudPage(
        cloudUrl: String,
        refererUrl: String,
        fallbackQuality: Int,
        subtitleCallback: (SubtitleFile) -> Unit
    ): List<ExtractorLink> {
        val out = mutableListOf<ExtractorLink>()
        val cloudDoc = try {
            app.get(cloudUrl, referer = refererUrl).document
        } catch (_: Exception) {
            return out
        }

        val cloudLinks = cloudDoc.select("a[href], source[src], video[src]")
            .mapNotNull { el ->
                val raw: String = if (el.tagName().equals("a", ignoreCase = true)) {
                    el.attr("href").trim()
                } else {
                    el.attr("src").trim()
                }
                if (raw.isBlank() || raw.startsWith("#") || raw.startsWith("javascript:")) {
                    null
                } else {
                    resolveUrl(raw, cloudUrl)
                }
            }
            .distinct()

        for (link in cloudLinks) {
            if (link.contains(".mp4", ignoreCase = true) ||
                link.contains(".mkv", ignoreCase = true) ||
                link.contains(".m3u8", ignoreCase = true)
            ) {
                out.add(
                    newExtractorLink(
                        source = name,
                        name = "$name - Fast Cloud",
                        url = link,
                        type = if (link.contains(".m3u8", ignoreCase = true)) {
                            ExtractorLinkType.M3U8
                        } else {
                            ExtractorLinkType.VIDEO
                        }
                    ) {
                        this.referer = cloudUrl
                        this.quality = detectQualityFromText(link).let {
                            if (it != Qualities.Unknown.value) it else fallbackQuality
                        }
                    }
                )
            } else if (!link.contains("gdflix", ignoreCase = true)) {
                loadExtractor(link, cloudUrl, subtitleCallback) { extLink ->
                    out.add(extLink)
                }
            }
        }

        return out
    }

    private fun resolveUrl(rawUrl: String, baseUrl: String): String {
        val trimmed: String = rawUrl.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> {
                val origin: String = Regex("""^(https?://[^/]+)""").find(baseUrl)?.groupValues?.getOrNull(1)
                    ?: mainUrl
                "$origin/${trimmed.trimStart('/')}"
            }
        }
    }

    private fun detectQualityFromText(text: String): Int = when {
        text.contains("2160p", ignoreCase = true) || text.contains("4k", ignoreCase = true) -> Qualities.P2160.value
        text.contains("1080p", ignoreCase = true) -> Qualities.P1080.value
        text.contains("720p", ignoreCase = true) -> Qualities.P720.value
        text.contains("480p", ignoreCase = true) -> Qualities.P480.value
        else -> Qualities.Unknown.value
    }
}

// ==========================================
// HubCloud Extractor
// ==========================================
open class HubCloudExtractor : ExtractorApi() {
    override val name = "HubCloud"
    override val mainUrl = "https://hubcloud.mov"
    override val requiresReferer = false

    private val hubHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    private val hubCookies = mapOf(
        "_ga" to "GA1.1.1207315733.1796399968"
    )

    internal suspend fun collectLinks(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit
    ): List<ExtractorLink> {
        val results = mutableListOf<ExtractorLink>()
        val seenUrls = linkedSetOf<String>()

        val qualityHint = referer?.takeIf { it.isNotBlank() && !it.startsWith("http") }.orEmpty()
        val pageReferer = referer?.takeIf { it.startsWith("http") } ?: mainUrl

        val pageUrl: String = resolveUrl(url, mainUrl)
        var response = app.get(pageUrl, referer = pageReferer, headers = hubHeaders, cookies = hubCookies)
        var basePageUrl: String = response.url.ifBlank { pageUrl }
        var doc = response.document
        var html: String = response.text

        val generateLink = doc.select("a[href], button[onclick], script")
            .firstNotNullOfOrNull { el ->
                val raw = el.attr("href") + " " + el.attr("onclick") + " " + el.data()
                Regex("""(https?://[^\s"'<>]+/(?:bgmi|dl|generate)[^\s"'<>]*)""", RegexOption.IGNORE_CASE)
                    .find(raw)?.groupValues?.getOrNull(1)
            }
        if (!generateLink.isNullOrBlank() && !basePageUrl.contains("gamerxyt", true)) {
            val genResp = runCatching {
                app.get(
                    resolveUrl(generateLink, basePageUrl),
                    referer = basePageUrl,
                    headers = hubHeaders,
                    cookies = hubCookies
                )
            }.getOrNull()
            if (genResp != null && genResp.text.length > 200) {
                response = genResp
                basePageUrl = genResp.url.ifBlank { basePageUrl }
                doc = genResp.document
                html = genResp.text
            }
        }

        val titleText: String = doc.selectFirst(".card-header")
            ?.text()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: doc.title().trim().ifBlank { name }

        val episodeTag: String? = Regex("""\bS\d+E\d+\b""", RegexOption.IGNORE_CASE)
            .find(titleText)?.value?.uppercase()
        val labelPrefix: String = if (episodeTag != null) "$name $episodeTag" else name

        val baseQuality: Int = listOf(titleText, qualityHint)
            .firstNotNullOfOrNull { candidate ->
                detectQualityFromText(candidate).takeIf { it != Qualities.Unknown.value }
            } ?: Qualities.Unknown.value

        suspend fun addDirectLink(serverLabel: String, rawMediaUrl: String, refUrl: String = basePageUrl) {
            val cleanUrl: String = unescapeUrl(rawMediaUrl).trim()
            if (cleanUrl.isBlank() || !seenUrls.add(cleanUrl)) return

            val linkType = if (cleanUrl.contains(".m3u8", ignoreCase = true)) {
                ExtractorLinkType.M3U8
            } else {
                ExtractorLinkType.VIDEO
            }

            val resolvedQuality: Int = detectQualityFromText(cleanUrl).let { detected ->
                if (detected != Qualities.Unknown.value) detected else baseQuality
            }

            val fullLabel = if (qualityHint.isNotBlank() && !serverLabel.contains(qualityHint, ignoreCase = true)) {
                "$labelPrefix - $serverLabel • $qualityHint"
            } else {
                "$labelPrefix - $serverLabel"
            }

            results.add(
                newExtractorLink(
                    source = name,
                    name = fullLabel,
                    url = cleanUrl,
                    type = linkType
                ) {
                    this.referer = refUrl
                    this.quality = resolvedQuality
                }
            )
        }

        val anchors = doc.select("a[href]")
        for (el in anchors) {
            val hrefRaw: String = el.attr("href").trim()
            if (hrefRaw.isBlank() || hrefRaw.startsWith("#") || hrefRaw.startsWith("javascript:")) {
                continue
            }

            val fullHref: String = resolveUrl(hrefRaw, basePageUrl)
            val btnText: String = el.text().replace(Regex("""\s+"""), " ").trim()

            when {
                fullHref.contains("r2.cloudflarestorage.com", ignoreCase = true) ||
                    fullHref.contains(".mkv", ignoreCase = true) ||
                    fullHref.contains(".mp4", ignoreCase = true) ||
                    fullHref.contains(".m3u8", ignoreCase = true) -> {
                    val serverName: String = btnText.ifBlank { "R2 Server" }
                    addDirectLink(serverName, fullHref)
                }

                fullHref.contains("hbplay.pages.dev", ignoreCase = true) -> {
                    val decoded: String? = decodeBase64ParamU(fullHref)
                    if (!decoded.isNullOrBlank()) {
                        addDirectLink("Watch Online", decoded)
                    }
                }

                fullHref.contains("pixel.hubcloud", ignoreCase = true) ||
                    fullHref.contains("gpdl.hubcloud", ignoreCase = true) ||
                    fullHref.contains("hubcdn.", ignoreCase = true) -> {
                    val serverName: String = btnText.ifBlank { "10Gbps Server" }
                    val subLinks = extractServerLinks(fullHref, basePageUrl, labelPrefix, serverName, baseQuality)
                    if (subLinks.isNotEmpty()) {
                        for (sub in subLinks) {
                            if (seenUrls.add(sub.url)) {
                                results.add(sub)
                            }
                        }
                    } else {
                        addDirectLink(serverName, fullHref)
                    }
                }

                fullHref.contains("fuckingfast.net", ignoreCase = true) -> {
                    val serverName: String = btnText.ifBlank { "Buzz Server" }
                    if (seenUrls.add(fullHref)) {
                        loadExtractor(fullHref, basePageUrl, subtitleCallback) { extLink ->
                            results.add(extLink)
                        }
                        if (results.none { it.url == fullHref }) {
                            addDirectLink(serverName, fullHref)
                        }
                    }
                }

                fullHref.contains("pixeldrain.dev", ignoreCase = true) ||
                    fullHref.contains("pixeldrain.com", ignoreCase = true) -> {
                    if (seenUrls.add(fullHref)) {
                        loadExtractor(fullHref, basePageUrl, subtitleCallback) { extLink ->
                            results.add(extLink)
                        }
                    }
                }
            }
        }

        val lMatch = Regex("""L\s*=\s*\[(.*?)]""", setOf(RegexOption.DOT_MATCHES_ALL)).find(html)
        val arrayBody: String = lMatch?.groupValues?.getOrNull(1).orEmpty()
        if (arrayBody.isNotBlank()) {
            val mirrorMatches = Regex("""https?://[^\s"']+r2\.cloudflarestorage\.com[^\s"']*""")
                .findAll(arrayBody)
                .map { it.value.trim() }
                .filter { it.isNotBlank() }
                .toList()

            mirrorMatches.forEachIndexed { index, mirrorUrl ->
                addDirectLink("T3 Mirror ${index + 1}", mirrorUrl)
            }
        }

        val pxlMatch = Regex("""var\s+pxl\s*=\s*["']([^"']+)["']""").find(html)
        val pxlRaw: String = pxlMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (pxlRaw.isNotBlank()) {
            val fixedPxl: String = resolveUrl(pxlRaw, basePageUrl)
            if (seenUrls.add(fixedPxl)) {
                loadExtractor(fixedPxl, basePageUrl, subtitleCallback) { extLink ->
                    results.add(extLink)
                }
            }
        }

        return results
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val links = collectLinks(url, referer, subtitleCallback)
        for (link in links) {
            callback.invoke(link)
        }
    }

    private suspend fun extractServerLinks(
        serverUrl: String,
        refererUrl: String,
        labelPrefix: String,
        serverLabel: String,
        baseQuality: Int
    ): List<ExtractorLink> {
        val out = mutableListOf<ExtractorLink>()
        val doc = try {
            app.get(serverUrl, referer = refererUrl, headers = hubHeaders, cookies = hubCookies).document
        } catch (_: Exception) {
            return out
        }

        val candidates = mutableListOf<String>()
        for (el in doc.select("a[href], source[src], video[src]")) {
            val raw: String = if (el.tagName().equals("a", ignoreCase = true)) {
                el.attr("href").trim()
            } else {
                el.attr("src").trim()
            }
            if (raw.isNotBlank() && !raw.startsWith("#") && !raw.startsWith("javascript:")) {
                val fixed: String = resolveUrl(raw, serverUrl)
                if (!candidates.contains(fixed)) {
                    candidates.add(fixed)
                }
            }
        }

        for (link in candidates) {
            if (link.contains("r2.cloudflarestorage.com", ignoreCase = true) ||
                link.contains(".mkv", ignoreCase = true) ||
                link.contains(".mp4", ignoreCase = true) ||
                link.contains(".m3u8", ignoreCase = true)
            ) {
                val clean: String = unescapeUrl(link)
                val linkType = if (clean.contains(".m3u8", ignoreCase = true)) {
                    ExtractorLinkType.M3U8
                } else {
                    ExtractorLinkType.VIDEO
                }
                val resolvedQuality: Int = detectQualityFromText(clean).let { q ->
                    if (q != Qualities.Unknown.value) q else baseQuality
                }
                out.add(
                    newExtractorLink(
                        source = name,
                        name = "$labelPrefix - $serverLabel",
                        url = clean,
                        type = linkType
                    ) {
                        this.referer = serverUrl
                        this.quality = resolvedQuality
                    }
                )
            }
        }

        return out
    }

    private fun resolveUrl(rawUrl: String, baseUrl: String): String {
        val trimmed: String = rawUrl.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> {
                val origin: String = Regex("""^(https?://[^/]+)""").find(baseUrl)?.groupValues?.getOrNull(1)
                    ?: mainUrl
                "$origin/${trimmed.trimStart('/')}"
            }
        }
    }

    private fun decodeBase64ParamU(url: String): String? {
        return try {
            val query: String = URI(url).rawQuery ?: return null
            val encodedPart: String = query.split("&")
                .firstOrNull { it.startsWith("u=", ignoreCase = true) }
                ?.substringAfter("=")
                ?: return null
            val decodedParam: String = URLDecoder.decode(encodedPart, "UTF-8")
            val bytes = Base64.decode(decodedParam, Base64.DEFAULT)
            val decodedStr: String = String(bytes, Charsets.UTF_8).trim()
            if (decodedStr.startsWith("http", ignoreCase = true)) decodedStr else null
        } catch (_: Exception) {
            null
        }
    }

    private fun unescapeUrl(input: String): String {
        return input.replace("\\u0026", "&").replace("&amp;", "&")
    }

    private fun detectQualityFromText(text: String): Int = when {
        text.contains("2160p", ignoreCase = true) || text.contains("4k", ignoreCase = true) -> Qualities.P2160.value
        text.contains("1080p", ignoreCase = true) -> Qualities.P1080.value
        text.contains("720p", ignoreCase = true) -> Qualities.P720.value
        text.contains("480p", ignoreCase = true) -> Qualities.P480.value
        else -> Qualities.Unknown.value
    }
}

class HubCloudCxExtractor : HubCloudExtractor() {
    override var mainUrl = "https://hubcloud.cx"
}

class HubCloudInExtractor : HubCloudExtractor() {
    override var mainUrl = "https://hubcloud.in"
}

class HubCdnClubExtractor : HubCloudExtractor() {
    override var name = "HubCDN"
    override var mainUrl = "https://hubcdn.club"
}

class HubCloudFooExtractor : HubCloudExtractor() {
    override var mainUrl = "https://hubcloud.foo"
}

// ==========================================
// RavokBuzz Extractor
// ==========================================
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

        val streamRegex = Regex("""(https?://[^\s"'<>]+?\.(?:m3u8|mp4)[^\s"'<>]*)""")
        for (match in streamRegex.findAll(html)) {
            foundStreams.add(match.groupValues[1])
        }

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

