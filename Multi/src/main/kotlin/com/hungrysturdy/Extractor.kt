package com.hungrysturdy

import android.util.Base64
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.extractors.Filesim
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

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

    Regex("""(\d{3,4})[pP]""").find(str)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
        return it
    }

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
            val obj = JSONObject(rawJson)
            val mappedUrl = obj.optString(source, "")
            if (mappedUrl.isNotBlank()) return mappedUrl
        }
        baseUrl
    } catch (_: Exception) {
        baseUrl
    }
}

class Filemoon : Filesim() {
    override val name = "Filemoon"
    override var mainUrl = "https://filemoon.sx"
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
                try {
                    URLDecoder.decode(location.substringAfter("url=").substringBefore("&"), "UTF-8")
                } catch (_: Exception) {
                    location.substringAfter("url=").substringBefore("&")
                }
            } else {
                location
            }
            loadExtractor(unwrapped, "", subtitleCallback, callback)
        }
    }
}

// =========================================================================
// 1. HubCloud Extractors & Mirrors
// =========================================================================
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
        KatServerLogic.extractHubCloudServers(url, referer, callback)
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

class HubCloudMov : KatHubCloudExtractor() {
    override val mainUrl = "https://hubcloud.mov"
}

class GpdlHubCloudMov : KatHubCloudExtractor() {
    override val name = "HubCloud 10Gbps"
    override val mainUrl = "https://gpdl.hubcloud.mov"
}

class GamerXYTExtractor : KatHubCloudExtractor() {
    override val name = "GamerXYT"
    override val mainUrl = "https://gamerxyt.com"
}

// =========================================================================
// 2. GDFlix Extractors & Mirrors
// =========================================================================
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

// =========================================================================
// 3. SkymoviesHD Mirrors (MultiCloudLinks, DLInstant, HowBlogs)
// =========================================================================
open class SkyMultiCloudExtractor : ExtractorApi() {
    override val name = "MultiCloud"
    override var mainUrl = "https://multicloudlinks.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        KatServerLogic.extractMultiCloudLinks(url, referer, subtitleCallback, callback)
    }
}

class SkyMultiCloudNew3 : SkyMultiCloudExtractor() {
    override var mainUrl = "https://new3.multicloudlinks.com"
}

class SkyDlInstantExtractor : ExtractorApi() {
    override val name = "DLInstant"
    override var mainUrl = "https://dlinstant.xyz"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        KatServerLogic.extractDlInstant(url, referer, callback)
    }
}

class SkyHowBlogsExtractor : ExtractorApi() {
    override val name = "HowBlogs"
    override var mainUrl = "https://howblogs.xyz"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        KatServerLogic.extractHowBlogsRedirect(url, referer, subtitleCallback, callback)
    }
}

// =========================================================================
// 4. Standalone Extractors
// =========================================================================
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
        KatServerLogic.extractGoFlixMirror(url, getQualityFromName(referer.orEmpty()), subtitleCallback, callback)
    }
}

// =========================================================================
// Core Server Logic Object
// =========================================================================
object KatServerLogic {

    private fun cleanUrl(raw: String): String {
        var cleaned = raw.replace("&amp;", "&").replace("\\/", "/").trim()
        if (cleaned.contains("fastdl-one.pages.dev") && cleaned.contains("url=")) {
            cleaned = cleaned.substringAfter("url=").substringBefore("&")
            try {
                cleaned = URLDecoder.decode(cleaned, "UTF-8")
            } catch (_: Exception) {}
        }
        return cleaned
    }

    private fun resolveRelative(base: String, href: String): String {
        val cleaned = cleanUrl(href)
        if (cleaned.isBlank()) return ""
        if (cleaned.startsWith("http")) return cleaned
        val root = katGetBaseUrl(base)
        return "$root${if (cleaned.startsWith("/")) "" else "/"}$cleaned"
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
                    foundUrl.contains("cryptonewz.online") || foundUrl.contains("gpdl.") ->
                        resolveTenGbpsLink(foundUrl, "", quality, callback)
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
                if (foundUrl.startsWith("http") && !foundUrl.contains("gdflix") && !foundUrl.contains("t.me")) {
                    when {
                        foundUrl.contains("pixeldrain") -> {
                            extractPixelDrain(foundUrl, quality, callback)
                            extracted = true
                        }
                        foundUrl.contains("fuckingfast") -> {
                            extractFuckingFast(foundUrl, quality, callback)
                            extracted = true
                        }
                        foundUrl.contains("cryptonewz.online") || foundUrl.contains("gpdl.") -> {
                            resolveTenGbpsLink(foundUrl, "", quality, callback)
                            extracted = true
                        }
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

    // ---------------------------------------------------------------------
    // SkymoviesHD Mirrors: MultiCloudLinks, DLInstant & HowBlogs
    // ---------------------------------------------------------------------
    suspend fun extractMultiCloudLinks(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            val cleanedUrl = cleanUrl(url)
            val resp = app.get(cleanedUrl, headers = katBrowserHeaders, referer = referer, interceptor = katCfKiller)
            val currentUrl = resp.url.ifEmpty { cleanedUrl }
            val doc = resp.document
            val html = resp.text

            val titleInfo = "${doc.title()} ${doc.selectFirst("h1, h2, h3, .file-name, .title")?.text().orEmpty()} ${referer.orEmpty()}"
            val quality = katGetIndexQuality(titleInfo).takeIf { it != Qualities.Unknown.value }
                ?: getQualityFromName(titleInfo)

            val candidateUrls = mutableSetOf<String>()

            doc.select("a[href]").forEach { a ->
                val text = a.text().trim()
                val href = resolveRelative(currentUrl, a.attr("href"))
                if (href.isBlank() || !href.startsWith("http")) return@forEach

                when {
                    href.contains("googleusercontent.com") || href.contains("r2.cloudflarestorage.com") -> {
                        callback.invoke(
                            newExtractorLink("MultiCloud", "MultiCloud [${text.ifBlank { "Direct" }}]", href, ExtractorLinkType.VIDEO) {
                                this.referer = ""
                                this.quality = quality
                            }
                        )
                    }
                    href.contains("dlinstant.xyz") || href.contains("/dl/") -> {
                        extractDlInstant(href, currentUrl, callback)
                    }
                    href.contains("gdflix") || href.contains("gdlink") -> {
                        extractGdFlixServers("GDFlix", href, currentUrl, subtitleCallback, callback)
                    }
                    href.contains("pixeldrain") -> {
                        extractPixelDrain(href, quality, callback)
                    }
                    href.contains("fuckingfast") -> {
                        extractFuckingFast(href, quality, callback)
                    }
                    href.contains("hbplay.pages.dev") -> {
                        extractHbPlay(href, quality, callback)
                    }
                    href.contains("hubcloud") || href.contains("gamerxyt") -> {
                        extractHubCloudServers(href, currentUrl, callback)
                    }
                    text.contains("Instant", true) ||
                        text.contains("Turbo", true) ||
                        text.contains("Viking", true) ||
                        text.contains("FilePress", true) ||
                        text.contains("Direct", true) -> {
                        if (!href.contains("multicloudlinks.com/view/")) {
                            candidateUrls.add(href)
                        }
                    }
                }
            }

            Regex("""https?://video-downloads\.googleusercontent\.com/[^\s"'<>\\]+""").findAll(html).forEach { m ->
                val gUrl = cleanUrl(m.value)
                callback.invoke(
                    newExtractorLink("MultiCloud", "MultiCloud [Google Direct]", gUrl, ExtractorLinkType.VIDEO) {
                        this.referer = ""
                        this.quality = quality
                    }
                )
            }

            candidateUrls.amap { target ->
                try {
                    val loc = app.get(target, headers = katBrowserHeaders, referer = currentUrl, allowRedirects = false, interceptor = katCfKiller)
                        .headers["location"]
                    val resolvedTarget = if (!loc.isNullOrBlank()) resolveRelative(target, loc) else target
                    when {
                        resolvedTarget.contains("googleusercontent.com") || resolvedTarget.contains("r2.cloudflarestorage.com") -> {
                            callback.invoke(
                                newExtractorLink("MultiCloud", "MultiCloud [Mirror]", resolvedTarget, ExtractorLinkType.VIDEO) {
                                    this.referer = ""
                                    this.quality = quality
                                }
                            )
                        }
                        resolvedTarget.contains("dlinstant.xyz") -> extractDlInstant(resolvedTarget, currentUrl, callback)
                        resolvedTarget.contains("gdflix") -> extractGdFlixServers("GDFlix", resolvedTarget, currentUrl, subtitleCallback, callback)
                        resolvedTarget.contains("pixeldrain") -> extractPixelDrain(resolvedTarget, quality, callback)
                        resolvedTarget.contains("fuckingfast") -> extractFuckingFast(resolvedTarget, quality, callback)
                        resolvedTarget != target -> loadExtractor(resolvedTarget, currentUrl, subtitleCallback, callback)
                    }
                } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            Log.d("MultiCloud", e.toString())
        }
    }

    suspend fun extractDlInstant(
        url: String,
        referer: String?,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            val cleanedUrl = cleanUrl(url)
            val resp = app.get(cleanedUrl, headers = katBrowserHeaders, referer = referer, interceptor = katCfKiller)
            val currentUrl = resp.url.ifEmpty { cleanedUrl }
            val doc = resp.document
            val html = resp.text

            val quality = katGetIndexQuality("${doc.title()} ${doc.text()} ${referer.orEmpty()}")
                .takeIf { it != Qualities.Unknown.value } ?: Qualities.Unknown.value

            val emitted = mutableSetOf<String>()

            fun emitDirect(link: String, label: String) {
                val clean = cleanUrl(link)
                if (clean.startsWith("http") && emitted.add(clean)) {
                    callback.invoke(
                        newExtractorLink("DLInstant", label, clean, ExtractorLinkType.VIDEO) {
                            this.referer = if (clean.contains("googleusercontent.com")) "" else currentUrl
                            this.quality = quality
                        }
                    )
                }
            }

            doc.select("a#btn[href], a[href*='googleusercontent.com'], a[href*='r2.cloudflarestorage.com']").forEach { a ->
                emitDirect(resolveRelative(currentUrl, a.attr("href")), "DLInstant [Direct]")
            }

            Regex("""https?://video-downloads\.googleusercontent\.com/[^\s"'<>\\]+""").findAll(html).forEach { m ->
                emitDirect(m.value, "DLInstant [Google]")
            }

            // /api.php?a=prepare poller support
            if (html.contains("/api.php") || html.contains("prepare")) {
                val origin = katGetBaseUrl(currentUrl)
                val token = Regex("""(?:token|id|code|key|hash)\s*[:=]\s*['"]([a-zA-Z0-9_-]{6,})['"]""")
                    .find(html)?.groupValues?.get(1)
                    ?: currentUrl.substringAfterLast("/").substringBefore("?")

                val apiUrl = if (token.isNotBlank()) "$origin/api.php?a=prepare&id=$token" else "$origin/api.php?a=prepare"
                repeat(4) {
                    kotlinx.coroutines.delay(1500)
                    try {
                        val apiResp = app.get(apiUrl, headers = katBrowserHeaders, referer = currentUrl, interceptor = katCfKiller).text.trim()
                        if (apiResp.startsWith("{")) {
                            val json = JSONObject(apiResp)
                            val readyUrl = json.optString("url", json.optString("download_url", json.optString("link", "")))
                            if (readyUrl.startsWith("http")) {
                                emitDirect(readyUrl, "DLInstant [API Ready]")
                                return
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
        } catch (e: Exception) {
            Log.d("DLInstant", e.toString())
        }
    }

    suspend fun extractHowBlogsRedirect(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            val cleanedUrl = cleanUrl(url)
            val resp = app.get(cleanedUrl, headers = katBrowserHeaders, referer = referer, interceptor = katCfKiller)
            val currentUrl = resp.url.ifEmpty { cleanedUrl }
            val doc = resp.document
            val html = resp.text

            val targets = mutableSetOf<String>()

            doc.select("a[href]").forEach { a ->
                val href = resolveRelative(currentUrl, a.attr("href"))
                if (href.startsWith("http") && !href.contains("howblogs.xyz") && !href.contains("t.me")) {
                    targets.add(href)
                }
            }

            Regex("""https?://[^\s"'<>\\]+""").findAll(html).forEach { m ->
                val found = cleanUrl(m.value)
                if (
                    !found.contains("howblogs.xyz") &&
                    !found.contains("t.me") &&
                    (found.contains("multicloud") ||
                        found.contains("dlinstant") ||
                        found.contains("gdflix") ||
                        found.contains("hubcloud") ||
                        found.contains("megaup") ||
                        found.contains("pixeldrain") ||
                        found.contains("fuckingfast") ||
                        found.contains("googleusercontent.com"))
                ) {
                    targets.add(found)
                }
            }

            targets.amap { nextUrl ->
                when {
                    nextUrl.contains("multicloud") -> extractMultiCloudLinks(nextUrl, currentUrl, subtitleCallback, callback)
                    nextUrl.contains("dlinstant") -> extractDlInstant(nextUrl, currentUrl, callback)
                    nextUrl.contains("gdflix") || nextUrl.contains("gdlink") ->
                        extractGdFlixServers("GDFlix", nextUrl, currentUrl, subtitleCallback, callback)
                    nextUrl.contains("hubcloud") || nextUrl.contains("gamerxyt") ->
                        extractHubCloudServers(nextUrl, currentUrl, callback)
                    nextUrl.contains("pixeldrain") ->
                        extractPixelDrain(nextUrl, getQualityFromName(nextUrl), callback)
                    nextUrl.contains("fuckingfast") ->
                        extractFuckingFast(nextUrl, getQualityFromName(nextUrl), callback)
                    else -> loadExtractor(nextUrl, currentUrl, subtitleCallback, callback)
                }
            }
        } catch (e: Exception) {
            Log.d("HowBlogs", e.toString())
        }
    }

    private suspend fun resolveTenGbpsLink(
        tenUrl: String,
        refererUrl: String,
        quality: Int,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            var currentUrl = cleanUrl(tenUrl)
            var doc = app.get(
                currentUrl,
                headers = katBrowserHeaders,
                referer = refererUrl,
                interceptor = katCfKiller
            ).document

            var btnHref = doc.selectFirst(
                "a#downloadBtn, a.btn[href*='googleusercontent.com'], a[href*='video-downloads.googleusercontent.com'], a:contains(Download Here)"
            )?.attr("href").orEmpty()

            if (btnHref.isBlank() && (doc.text().contains("Generating", true) || doc.text().contains("WAIT", true))) {
                repeat(4) {
                    kotlinx.coroutines.delay(2000)
                    doc = app.get(
                        currentUrl,
                        headers = katBrowserHeaders,
                        referer = refererUrl,
                        interceptor = katCfKiller
                    ).document
                    btnHref = doc.selectFirst(
                        "a#downloadBtn, a.btn[href*='googleusercontent.com'], a[href*='video-downloads.googleusercontent.com'], a:contains(Download Here)"
                    )?.attr("href").orEmpty()
                    if (btnHref.isNotBlank()) return@repeat
                }
            }

            val finalMediaUrl = cleanUrl(btnHref).ifBlank {
                Regex("""https?://video-downloads\.googleusercontent\.com/[^\s"'<>\\]+""")
                    .find(doc.html())?.value.orEmpty()
            }.ifBlank {
                Regex("""https?://[^\s"'<>\\]*googleusercontent\.com/[^\s"'<>\\]+""")
                    .find(doc.html())?.value.orEmpty()
            }

            if (finalMediaUrl.startsWith("http")) {
                callback.invoke(
                    newExtractorLink("HubCloud", "HubCloud [Server : 10Gbps]", finalMediaUrl, ExtractorLinkType.VIDEO) {
                        this.referer = ""
                        this.quality = quality
                    }
                )
            }
        } catch (e: Exception) {
            Log.d("10Gbps", e.toString())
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

            gamerDoc.select("a[href*='gpdl.'], a[href*='pixel.hubcloud'], a:contains(10Gbps)").forEach { a ->
                val tenUrl = cleanUrl(a.attr("href"))
                if (tenUrl.startsWith("http")) {
                    resolveTenGbpsLink(tenUrl, gamerRef, detectedQuality, callback)
                }
            }

            gamerDoc.select("a#fuckingfast, a[href*='fuckingfast.net'], a:contains(Buzz Server)").forEach { a ->
                val buzzUrl = cleanUrl(a.attr("href"))
                if (buzzUrl.startsWith("http")) {
                    extractFuckingFast(buzzUrl, detectedQuality, callback)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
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

            val fileName = document.select("ul > li.list-group-item:contains(Name)").text()
                .substringAfter("Name : ").trim()
            val fileSize = document.select("ul > li.list-group-item:contains(Size)").text()
                .substringAfter("Size : ").trim()

            val detectedQuality = katGetIndexQuality(fileName).takeIf { it != Qualities.Unknown.value }
                ?: Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE)
                    .find("${document.title()} ${document.text()} ${referer.orEmpty()}")
                    ?.groupValues?.get(1)?.let { getQualityFromName(it) }
                ?: Qualities.Unknown.value

            val labelSuffix = if (fileName.isNotBlank() || fileSize.isNotBlank()) {
                " ${fileName}[${fileSize}]"
            } else {
                ""
            }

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

            document.select("div.text-center a").amap { anchor ->
                val text = anchor.select("a").text().ifEmpty { anchor.text() }.trim()
                val link = cleanUrl(anchor.attr("href"))
                if (link.isBlank()) return@amap

                val resolvedLink = if (link.startsWith("http")) {
                    link
                } else {
                    val root = if (activeOrigin.startsWith("http")) activeOrigin else baseUrl
                    "$root${if (link.startsWith("/")) "" else "/"}$link"
                }

                when {
                    text.contains("FSL V2", true) -> emitGdLink(resolvedLink, " [FSL V2]")

                    text.contains("DIRECT DL", true) -> emitGdLink(resolvedLink, " [Direct]")

                    text.contains("DIRECT SERVER", true) -> emitGdLink(resolvedLink, " [Direct]")

                    text.contains("CLOUD DOWNLOAD [R2]", true) -> emitGdLink(resolvedLink, " [Cloud]")

                    text.contains("GD Index", true) -> {
                        val cfTypes = listOf(1, 2)
                        cfTypes.amap { cfType ->
                            try {
                                val separator = if (resolvedLink.contains("?")) "&" else "?"
                                app.get(resolvedLink + "${separator}type=$cfType", headers = katBrowserHeaders, interceptor = katCfKiller)
                                    .document
                                    .select("a.btn-success")
                                    .amap { btn ->
                                        val source = btn.attr("href")
                                        emitGdLink(source, " [CF]")
                                    }
                            } catch (e: Exception) {
                                Log.d("GD Index", e.toString())
                            }
                        }
                    }

                    text.contains("FAST CLOUD", true) -> {
                        try {
                            val cloudResp = app.get(resolvedLink, headers = katBrowserHeaders, referer = newUrl, interceptor = katCfKiller)
                            val cloudRespText = cloudResp.text.trim()
                            if (parseJsonResponse(cloudRespText, detectedQuality, callback)) {
                                return@amap
                            }
                            if (cloudRespText.contains("In Queue") || cloudRespText.contains("queue") || cloudRespText.contains("false")) {
                                extractGdFlixCloudSubpage(resolvedLink, newUrl, detectedQuality, callback)
                                return@amap
                            }
                            val dlink = cloudResp.document.select("div.card-body a").attr("href")
                            if (dlink.isNotBlank()) {
                                emitGdLink(dlink, " [FAST CLOUD]")
                            } else {
                                extractGdFlixCloudSubpage(resolvedLink, newUrl, detectedQuality, callback)
                            }
                        } catch (e: Exception) {
                            Log.d("FAST CLOUD", e.toString())
                        }
                    }

                    resolvedLink.contains("pixeldra", true) -> {
                        val baseUrlLink = katGetBaseUrl(resolvedLink)
                        val finalURL = if (resolvedLink.contains("download", true)) {
                            resolvedLink
                        } else {
                            "$baseUrlLink/api/file/${resolvedLink.substringAfterLast("/").substringBefore("?")}?download"
                        }
                        emitGdLink(finalURL, " [Pixeldrain]")
                    }

                    text.contains("Instant DL", true) -> {
                        try {
                            val instantLoc = app.get(resolvedLink, headers = katBrowserHeaders, allowRedirects = false)
                                .headers["location"]
                            val instantLink = if (!instantLoc.isNullOrBlank()) {
                                if (instantLoc.contains("url=")) {
                                    try {
                                        URLDecoder.decode(instantLoc.substringAfter("url=").substringBefore("&"), "UTF-8")
                                    } catch (_: Exception) {
                                        instantLoc.substringAfter("url=").substringBefore("&")
                                    }
                                } else {
                                    instantLoc
                                }
                            } else {
                                ""
                            }

                            if (instantLink.isNotBlank()) {
                                emitGdLink(instantLink, " [Instant Download]")
                            } else {
                                resolveInstantDl(resolvedLink, newUrl, detectedQuality, callback)
                            }
                        } catch (e: Exception) {
                            Log.d("Instant DL", e.toString())
                        }
                    }

                    text.contains("GoFile", true) -> {
                        try {
                            app.get(resolvedLink, headers = katBrowserHeaders, interceptor = katCfKiller).document
                                .select(".row .row a").amap { gofileAnchor ->
                                    val gLink = cleanUrl(gofileAnchor.attr("href"))
                                    if (gLink.contains("gofile", true)) {
                                        loadExtractor(gLink, "", subtitleCallback, callback)
                                    }
                                }
                        } catch (e: Exception) {
                            Log.d("Gofile", e.toString())
                        }
                    }

                    else -> {
                        Log.d("Error", "No Server matched: $text -> $resolvedLink")
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private suspend fun resolveInstantDl(
        instantUrl: String,
        refererUrl: String,
        quality: Int,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            val resp = app.get(instantUrl, headers = katBrowserHeaders, referer = refererUrl, interceptor = katCfKiller)
            val respText = resp.text.trim()
            if (parseJsonResponse(respText, quality, callback)) return

            val finalPageUrl = cleanUrl(resp.url.ifEmpty { instantUrl })
            if (finalPageUrl.contains("googleusercontent.com") || finalPageUrl.contains("r2.cloudflarestorage.com") || finalPageUrl.contains("workers.dev")) {
                callback.invoke(
                    newExtractorLink("GDFlix", "GDFlix [Instant DL 10Gbps]", finalPageUrl, ExtractorLinkType.VIDEO) {
                        this.referer = ""
                        this.quality = quality
                    }
                )
                return
            }

            val doc = resp.document
            val html = resp.text

            val directGoogleUrl = doc.selectFirst("a[href*='googleusercontent.com'], a:contains(Download Here)")?.attr("href")
                ?: Regex("""https?://video-downloads\.googleusercontent\.com/[^\s"'<>\\]+""").find(html)?.value
                ?: Regex("""https?://[^\s"'<>\\]*googleusercontent\.com/[^\s"'<>\\]+""").find(html)?.value

            if (!directGoogleUrl.isNullOrBlank()) {
                callback.invoke(
                    newExtractorLink("GDFlix", "GDFlix [Instant DL 10Gbps]", cleanUrl(directGoogleUrl), ExtractorLinkType.VIDEO) {
                        this.referer = ""
                        this.quality = quality
                    }
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private suspend fun extractGdFlixCloudSubpage(
        cloudUrl: String,
        refererUrl: String,
        quality: Int,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
            var resp = app.get(cloudUrl, headers = katBrowserHeaders, referer = refererUrl, interceptor = katCfKiller)
            var respText = resp.text.trim()

            if (parseJsonResponse(respText, quality, callback)) return

            if (respText.contains("In Queue") || respText.contains("queue") || respText.contains("false") || respText.contains("challenge-platform")) {
                repeat(5) {
                    kotlinx.coroutines.delay(2000)
                    try {
                        resp = app.get(cloudUrl, headers = katBrowserHeaders, referer = refererUrl, interceptor = katCfKiller)
                        respText = resp.text.trim()
                        if (parseJsonResponse(respText, quality, callback)) return
                    } catch (_: Exception) {}
                }
            }

            val doc = resp.document
            val html = resp.text
            val emitted = mutableSetOf<String>()

            doc.select("a[href*='workers.dev'], a:contains(CLOUD RESUME DOWNLOAD), a:contains(Download)").forEach { a ->
                val workersUrl = cleanUrl(a.attr("href"))
                if (workersUrl.startsWith("http") && !workersUrl.contains("gdflix") && emitted.add(workersUrl)) {
                    callback.invoke(
                        newExtractorLink("GDFlix", "GDFlix [Cloud Resume]", workersUrl, ExtractorLinkType.VIDEO) {
                            this.referer = ""
                            this.quality = quality
                        }
                    )
                }
            }

            if (emitted.isEmpty()) {
                Regex("""https?://[^\s"'<>\\]*(?:workers\.dev|cloudpaglu\.site|googleusercontent\.com)[^\s"'<>\\]*""").findAll(html).forEach { m ->
                    val wUrl = cleanUrl(m.value)
                    if (emitted.add(wUrl)) {
                        callback.invoke(
                            newExtractorLink("GDFlix", "GDFlix [Cloud CDN]", wUrl, ExtractorLinkType.VIDEO) {
                                this.referer = ""
                                this.quality = quality
                            }
                        )
                    }
                }
            }
        } catch (_: Exception) {}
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
            try {
                val decodedBytes = try {
                    Base64.decode(encodedU, Base64.DEFAULT)
                } catch (_: Exception) {
                    Base64.decode(encodedU, Base64.URL_SAFE)
                }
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
            } catch (_: Exception) {}
        }
    }

    suspend fun extractFuckingFast(url: String, quality: Int, callback: (ExtractorLink) -> Unit) {
        try {
            val cleaned = cleanUrl(url)
            val responseText = app.get(cleaned, headers = katBrowserHeaders, interceptor = katCfKiller).text
            val directLink = Regex("""window\.open\(["'](https?://fuckingfast\.net/dl/[^"']+)["']\)""")
                .find(responseText)?.groupValues?.get(1)
                ?: Regex("""["'](https?://fuckingfast\.net/dl/[^"']+)["']""")
                    .find(responseText)?.groupValues?.get(1)

            if (!directLink.isNullOrBlank()) {
                callback.invoke(
                    newExtractorLink("BuzzServer", "HubCloud [Buzz Server]", cleanUrl(directLink), ExtractorLinkType.VIDEO) {
                        this.referer = cleaned
                        this.quality = quality
                    }
                )
            }
        } catch (_: Exception) {}
    }

    suspend fun extractGoFlixMirror(
        url: String,
        quality: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        try {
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
        } catch (_: Exception) {}
    }
}

