package com.hungrysturdy

import kotlin.text.isBlank
import kotlin.text.isNotBlank

import android.util.Base64
import kotlinx.coroutines.CancellationException
import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.api.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.extractors.Filesim
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import com.fasterxml.jackson.databind.ObjectMapper
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URI
import java.net.URLDecoder
import java.util.Calendar

// Do not turn coroutine cancellation/timeouts into an ordinary failed fallback.
internal inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}

// ============================================================
// MASTER EXTRACTOR REGISTRY
// ============================================================
object MasterExtractorRegistry {

    // ---------- ApiKt Static URLs ----------
    val apiKtStaticUrls = mapOf(
        "malsyncAPI"        to "https://api.malsync.moe",
        "tokyoInsiderAPI"   to "https://www.tokyoinsider.com",
        "WYZIESubsAPI"      to "https://sub.wyzie.io",
        "MostraguardaAPI"   to "https://mostraguarda.stream",
        "animepaheAPI"      to "https://animepahe.pw",
        "allmovielandAPI"   to "https://allmovieland.art",
        "anizoneAPI"        to "https://anizone.to",
        "PrimeSrcApi"       to "https://primesrc.me",
        "asiaflixAPI"       to "https://asiaflix.net",
        "dahmerMoviesAPI"   to "https://a.111477.xyz",
        "hexaAPI"           to "https://theemoviedb.hexa.su",
        "videasyAPI"        to "https://api.speedracelight.com",
        "vidlinkAPI"        to "https://vidlink.pro",
        "multiDecryptAPI"   to "https://enc-dec.app/api",
        "animetoshoAPI"     to "https://feed.animetosho.xyz",
        "animetoshoBaseAPI" to "https://animetosho.xyz",
        "anizipAPI"         to "https://api.ani.zip",
        "vidzeeApi"         to "https://player.vidzee.wtf",
        "kissKhAPI"         to "https://kisskh.do",
        "vidupAPI"          to "https://vidup.to",
        "bollywoodAPI"      to "https://tga-hd.api.hashhackers.com",
        "bollywoodBaseAPI"  to "https://bollywood.eu.org",
        "xpassAPI"          to "https://play.xpass.top",
        "levidiaAPI"        to "https://www.levidia.ch",
        "febboxAPI"         to "https://www.febbox.com",
        "anikotoAPI"        to "https://anikototv.to",
        "projectfreetvAPI"  to "https://projectfreetv.sx",
        "ctgMoviesBaseAPI"  to "https://ctgmovies.com",
        "vidrockAPI"        to "https://vidrock.to",
        "animekizzAPI"      to "https://animekizz.live",
        "vidfastProApi"     to "https://vidfast.vc",
        "onetouchtvAPI"     to "https://api3.devcorp.me",
        "av1encodesAPI"     to "https://av1encodes.com",
        "peachifyBaseAPI"   to "https://peachify.top",
        "reanimeAPI"        to "https://reanime.to",
        "animesaltAPI"      to "https://animesalt.cx",
        "anidbAPI"          to "https://anidb.app",
        "vaPlayerAPI"       to "https://streamdata.vaplayer.ru",
        "fshareAPI"         to "https://fsharetv.cc",
        "vidcoreAPI"        to "https://vidcore.io",
        "anikageAPI"        to "https://anikage.cc",
        "hdGharTvAPI"       to "https://hdghartv.cc",
        "aninekoAPI"        to "https://anineko.to",
        "torrentioAPI"      to "https://torrentio.strem.fun/limit=4",
        "torrentsdbAPI"     to "https://torrentsdb.com/eyJsaW1pdCI6IjMiLCJkZWJyaWRvcHRpb25zIjpbIm5vZG93bmxvYWRsaW5rcyJdfQ==",
        "just4animeAPI"     to "https://api.just4anime.live/api/v1",
        "just4animeBaseAPI" to "https://just4anime.live"
    )

    // ---------- ApiKt Dynamic Keys ----------
    val apiKtDynamicKeys = listOf(
        "4khdhub", "multimovies", "bollyflixMain", "bollyflix",
        "movies4u", "skymovies", "hindmoviez", "hdmovie2",
        "nfmirror", "moviesdrive", "vegamovies", "rogmovies",
        "uhdmovies", "moviesmod", "topmovies", "toonstream",
        "rtally", "dudefilms", "m4ufree", "zinkmovies",
        "animedao", "mlsbd", "fibwatch", "hdhub4u",
        "mobilejsr", "moviesflix", "kmmovies", "sdmovies",
        "zeefliz4k"
    )

    // ---------- Bingr ----------
    val bingrBaseUrl = "https://bingr.st"

    // ---------- Extractor.kt Families ----------
    val jwpFamily = listOf(
        "VidPrime" to "https://vidprime.top",
        "Nitrox" to "https://wts.itsnitrox.tech",
        "NxStreamHub" to "https://proxy.nxstreamhub.workers.dev",
        "Vibuxer" to "https://vibuxer.com",
        "LuluStream" to "https://luluvid.com",
        "LuluStream" to "https://lulustream.com",
        "LuluStream" to "https://luluvdo.com",
        "Vidara" to "https://vidara.to",
        "Vidara" to "https://vidara.so",
        "Rabbitstream" to "https://rabbitstream.net",
        "UpCloud" to "https://upcloud.to",
        "MegaCloud" to "https://megacloud.tv",
        "MegaCloud" to "https://megacloud.club",
        "StreamWish" to "https://streamwish.to",
        "EarnVids" to "https://earnvids.com",
        "EarnVids" to "https://dingtezuni.com",
        "UpBolt" to "https://upbolt.to",
        "UpBolt" to "https://upbolt.tv",
        "Abyss" to "https://player.abyssplayer.com",
        "Abyss" to "https://abysscdn.com",
        "Abyss" to "https://short.icu",
        "LPlayGo" to "https://lplaygo.com",
        "VidMoly" to "https://vidmoly.me",
        "VidMoly" to "https://sw.vidmoly.me",
        "VidMoly" to "https://vidmoly.to",
        "Voe" to "https://voe.sx",
        "Voe" to "https://voe.to",
        "Voe" to "https://voe.co"
    )

    val streamtapeFamily = listOf(
        "StreamTape" to "https://streamtape.com",
        "StreamTape" to "https://streamtape.to",
        "StreamTape" to "https://streamtape.net",
        "StreamTape" to "https://streamtape.xyz",
        "ShaveTape" to "https://shavetape.cash",
        "StrCloud" to "https://strcloud.link",
        "StrTape" to "https://strtape.tech",
        "Stape" to "https://stape.fun"
    )

    val directHosts = listOf(
        "GDrive" to "https://drive.google.com",
        "Pixeldrain" to "https://pixeldrain.com",
        "Pixeldrain" to "https://pixeldrain.dev",
        "mCloud" to "https://mcloud.best",
        "VegaDrive" to "https://one.vegadrive.me",
        "DOTFLIX" to "https://dt.dotflix.website",
        "FlixCloud" to "https://flixcloud.cc",
        "RavokBuzz" to "https://ravok.buzz",
        "Filemoon" to "https://filemoon.sx"
    )

    val hubcloudFamily = listOf(
        "HubCloud" to "https://hubcloud.pw",
        "HubCloud" to "https://hubcloud.mov",
        "HubCloud" to "https://hubcloud.dad",
        "HubCloud" to "https://hubcloud.club",
        "HubCloud" to "https://hubcloud.one",
        "HubCloud" to "https://hubcloud.cx",
        "HubCloud" to "https://hubcloud.in",
        "HubCDN" to "https://hubcdn.club",
        "HubCloud 10Gbps" to "https://gpdl.hubcloud.mov",
        "GamerXYT" to "https://gamerxyt.com"
    )

    val gdflixFamily = listOf(
        "GDFlix" to "https://gdflix.vip",
        "GDLink" to "https://gdlink.*",
        "GDFlix" to "https://new.gdflix.*",
        "GDFlix" to "https://new1.gdflix.*",
        "GDFlix" to "https://*.gdflix.*",
        "GDFlix" to "https://new15.gdflix.*",
        "GDFlix" to "https://gdflix.cfd",
        "GDFlix" to "https://gdflix.dad",
        "GDFlix" to "https://new9.gdflix.io",
        "GDFlix" to "https://new10.gdflix.io"
    )

    val multicloudFamily = listOf(
        "MultiCloudLinks" to "https://multicloudlinks.com",
        "MultiCloud" to "https://multicloudlinks.cc",
        "MultiCloud" to "https://new3.multicloudlinks.com",
        "DlInstant" to "https://dlinstant.xyz",
        "ReqInstant" to "https://reqinstant.multicloudlinks.com",
        "DLInstant" to "https://dlinstant.cc",
        "HowBlogs" to "https://howblogs.xyz",
        "fastdlserver" to "https://fastdlserver.*"
    )

    val kmcloudFamily = listOf(
        "KMCloud" to "https://one.kmcloud.lol",
        "SendNow" to "https://send.now",
        "VikingFile" to "https://vikingfile.com",
        "Buzzheavier" to "https://buzzheavier.com",
        "PixelServer" to "https://pixeldrain.net",
        "HBPlay" to "https://hbplay.pages.dev",
        "BuzzServer" to "https://fuckingfast.net",
        "GoFlix" to "https://goflix.sbs"
    )

    fun allExtractors(): List<Pair<String, String>> =
        jwpFamily + streamtapeFamily + directHosts +
        hubcloudFamily + gdflixFamily + multicloudFamily +
        kmcloudFamily

    fun totalCount(): Int =
        apiKtStaticUrls.size + apiKtDynamicKeys.size + 1 +
        allExtractors().size
}

// ============================================================
// SHARED HELPERS & QUALITY PARSING
// ============================================================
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
    } catch (cancelled: CancellationException) {
        throw cancelled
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
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        baseUrl
    }
}

internal fun extractQuality(text: String): Int {
    return when {
        text.contains("2160", true) || text.contains("4k", true) -> Qualities.P2160.value
        text.contains("1080", true) -> Qualities.P1080.value
        text.contains("720", true) -> Qualities.P720.value
        text.contains("480", true) -> Qualities.P480.value
        text.contains("360", true) -> Qualities.P360.value
        else -> Qualities.Unknown.value
    }
}

// ============================================================
// BASE JWP EXTRACTOR
// ============================================================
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
            } catch (cancelled: CancellationException) {
                throw cancelled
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
            runCatchingCancellable {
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
                if (matched.first == "gofile" || lowerHref.contains("gofile.io") ||
                    matched.first == "buzzheavier" || matched.first == "vikingfile"
                ) {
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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

            runCatchingCancellable {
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
            runCatchingCancellable {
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
            runCatchingCancellable {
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
// VidPrime, Nitrox, NxStreamHub, Vibuxer, FlixCloud, RavokBuzz
// ==========================================
class VidPrimeExtractor : BaseJWPExtractor() { override var name = "VidPrime"; override var mainUrl = "https://vidprime.top" }
class NitroxExtractor : BaseJWPExtractor() { override var name = "Nitrox"; override var mainUrl = "https://wts.itsnitrox.tech" }
class NxStreamHubExtractor : BaseJWPExtractor() { override var name = "NxStreamHub"; override var mainUrl = "https://proxy.nxstreamhub.workers.dev" }
class VibuxerExtractor : BaseJWPExtractor() { override var name = "Vibuxer"; override var mainUrl = "https://vibuxer.com" }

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

            val json = runCatchingCancellable { ObjectMapper().readTree(postRes) }.getOrNull()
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
class FilemoonExtractor : Filesim() { override val name = "Filemoon"; override var mainUrl = "https://filemoon.sx" }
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

// =========================================================================
// FastDlServer
// =========================================================================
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
                } catch (cancelled: CancellationException) {
                    throw cancelled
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
// HubCloud Extractors & Mirrors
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
            val genResp = runCatchingCancellable {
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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

class HubCloudDrive : KatHubCloudExtractor() { override val mainUrl = "https://hubcloud.dad" }
class HubCloudClub : KatHubCloudExtractor() { override val mainUrl = "https://hubcloud.club" }
class HubCloudOne : KatHubCloudExtractor() { override val mainUrl = "https://hubcloud.one" }
class HubCloudMov : KatHubCloudExtractor() { override val mainUrl = "https://hubcloud.mov" }
class HubCloudCxExtractor : HubCloudExtractor() { override var mainUrl = "https://hubcloud.cx" }
class HubCloudInExtractor : HubCloudExtractor() { override var mainUrl = "https://hubcloud.in" }
class HubCdnClubExtractor : HubCloudExtractor() { override var name = "HubCDN"; override var mainUrl = "https://hubcdn.club" }
class GpdlHubCloudMov : KatHubCloudExtractor() { override val name = "HubCloud 10Gbps"; override val mainUrl = "https://gpdl.hubcloud.mov" }
class GamerXYTExtractor : KatHubCloudExtractor() { override val name = "GamerXYT"; override val mainUrl = "https://gamerxyt.com" }

// =========================================================================
// GDFlix Extractors & Mirrors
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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

class GDLink : KatGDFlixExtractor() { override var mainUrl = "https://gdlink.*" }
class GDFlixApp : KatGDFlixExtractor() { override var mainUrl = "https://new.gdflix.*" }
class GdFlix1 : KatGDFlixExtractor() { override var mainUrl = "https://new1.gdflix.*" }
class GdFlix2 : KatGDFlixExtractor() { override var mainUrl = "https://*.gdflix.*" }
class GDFlixNet : KatGDFlixExtractor() { override var mainUrl = "https://new15.gdflix.*" }
class GDFlixCfd : KatGDFlixExtractor() { override var mainUrl = "https://gdflix.cfd" }
class GDFlixdad : KatGDFlixExtractor() { override var mainUrl = "https://gdflix.dad" }
class GDFlixNew9 : KatGDFlixExtractor() { override var mainUrl = "https://new9.gdflix.io" }
class GDFlixNew10 : KatGDFlixExtractor() { override var mainUrl = "https://new10.gdflix.io" }

// =========================================================================
// MultiCloudLinks, DLInstant, ReqInstant & HowBlogs
// =========================================================================
open class MultiCloudLinksExtractor : ExtractorApi() {
    override val name = "MultiCloudLinks"
    override val mainUrl = "https://multicloudlinks.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        when {
            url.contains("/watch/", ignoreCase = true) -> extractWatch(url, callback)
            url.contains("reqinstant.", ignoreCase = true) -> {
                DlInstantExtractor().getUrl(url, referer, subtitleCallback, callback)
            }
            else -> extractView(url, subtitleCallback, callback)
        }
    }

    private suspend fun extractView(
        viewUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = runCatchingCancellable { app.get(viewUrl).document }.getOrNull() ?: return
        val fileName = doc.selectFirst("div.file-icon-name")?.text()?.trim().orEmpty()
        val quality = extractQuality(fileName)

        doc.select("a.premium-btn").amap { btn ->
            val href = btn.absUrl("href").ifBlank { btn.attr("href").trim() }
            if (href.isBlank() || href == "#") return@amap

            when {
                href.contains("/watch/", ignoreCase = true) -> {
                    extractWatch(href, callback, quality)
                }
                href.contains("multidownload.", ignoreCase = true) -> {
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = "$name - Turbo R2",
                            url = href,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.referer = viewUrl
                            this.quality = quality
                        }
                    )
                }
                href.contains("reqinstant.", ignoreCase = true) ||
                    href.contains("dlinstant.", ignoreCase = true) -> {
                    DlInstantExtractor().getUrl(href, viewUrl, subtitleCallback, callback)
                }
                href.contains("multicloudlinks.com/view/", ignoreCase = true) -> {
                    if (href != viewUrl) extractView(href, subtitleCallback, callback)
                }
                else -> {
                    loadExtractor(href, viewUrl, subtitleCallback, callback)
                }
            }
        }
    }

    private suspend fun extractWatch(
        watchUrl: String,
        callback: (ExtractorLink) -> Unit,
        fallbackQuality: Int = Qualities.Unknown.value
    ) {
        val html = runCatchingCancellable { app.get(watchUrl).text }.getOrNull() ?: return
        val title = Regex("""<title>(.*?)</title>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1).orEmpty()
        val quality = if (fallbackQuality != Qualities.Unknown.value) {
            fallbackQuality
        } else {
            extractQuality(title)
        }

        val stream1 = Regex("""const\s+streamSrc1\s*=\s*"([^"]+)"""").find(html)?.groupValues?.get(1)
        val stream2 = Regex("""const\s+streamSrc2\s*=\s*"([^"]+)"""").find(html)?.groupValues?.get(1)

        listOfNotNull(
            stream1?.let { "Stream 1" to it },
            stream2?.let { "Stream 2" to it }
        ).distinctBy { it.second }.forEach { (serverName, streamUrl) ->
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name - $serverName",
                    url = streamUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = watchUrl
                    this.quality = quality
                }
            )
        }
    }
}

open class SkyMultiCloudExtractor : ExtractorApi() {
    override val name = "MultiCloud"
    override var mainUrl = "https://multicloudlinks.cc"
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

class SkyMultiCloudNew3 : SkyMultiCloudExtractor() { override var mainUrl = "https://new3.multicloudlinks.com" }

open class DlInstantExtractor : ExtractorApi() {
    override val name = "DlInstant"
    override val mainUrl = "https://dlinstant.xyz"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val res = runCatchingCancellable { app.get(url, allowRedirects = true) }.getOrNull() ?: return
        val html = res.text
        val finalUrl = res.url
        val baseHost = Regex("""^(https?://[^/]+)""").find(finalUrl)?.groupValues?.get(1)
            ?: mainUrl

        val token = Regex(""""t"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1)
        if (!token.isNullOrBlank()) {
            val apiPath = Regex(""""api"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1) ?: "/api.php"
            val apiUrl = "$baseHost$apiPath?a=prepare&t=$token"

            val apiText = runCatchingCancellable {
                app.get(apiUrl, referer = finalUrl).text
            }.getOrNull().orEmpty()

            val directUrl = Regex(""""url"\s*:\s*"([^"]+)"""").find(apiText)
                ?.groupValues?.get(1)
                ?.replace("\\/", "/")

            if (!directUrl.isNullOrBlank()) {
                val fileName = Regex(""""name"\s*:\s*"([^"]+)"""").find(apiText)?.groupValues?.get(1)
                    ?: Regex("""<title>(.*?)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                    ?: ""

                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name - Instant 10Gbps",
                        url = directUrl,
                        type = ExtractorLinkType.VIDEO
                    ) {
                        this.referer = finalUrl
                        this.quality = extractQuality(fileName)
                    }
                )
                return
            }
        }

        KatServerLogic.extractDlInstant(url, referer, callback)
    }
}

class ReqInstantExtractor : DlInstantExtractor() {
    override val name = "ReqInstant"
    override val mainUrl = "https://reqinstant.multicloudlinks.com"
}

class SkyDlInstantExtractor : ExtractorApi() {
    override val name = "DLInstant"
    override var mainUrl = "https://dlinstant.cc"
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
// Standalone Extractors (PixelServer, HBPlay, BuzzServer, GoFlix)
// =========================================================================
class KatPixelDrainExtractor : ExtractorApi() {
    override val name = "PixelServer"
    override val mainUrl = "https://pixeldrain.net"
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
            } catch (cancelled: CancellationException) {
                throw cancelled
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
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }
    }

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

            val candidateUrls = linkedSetOf<String>()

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

            candidateUrls.toList().amap { target: String ->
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
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {}
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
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

            suspend fun emitDirect(link: String, label: String) {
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
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {}
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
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

            val targets = linkedSetOf<String>()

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

            targets.toList().amap { nextUrl: String ->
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
            val currentUrl = cleanUrl(tenUrl)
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
                            } catch (cancelled: CancellationException) {
                                throw cancelled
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
                        } catch (cancelled: CancellationException) {
                            throw cancelled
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
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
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
                        } catch (cancelled: CancellationException) {
                            throw cancelled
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
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            Log.d("Gofile", e.toString())
                        }
                    }

                    else -> {
                        Log.d("Error", "No Server matched: $text -> $resolvedLink")
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
                    } catch (cancelled: CancellationException) {
                        throw cancelled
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
                } catch (cancelled: CancellationException) {
                    throw cancelled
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
            } catch (cancelled: CancellationException) {
                throw cancelled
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {}
    }
}

// =========================================================================
// KMCloud & Direct File Host Extractors
// =========================================================================
private object KMUtils {
    private val ASSET_EXT = Regex("""\.(webp|jpg|jpeg|png|gif|svg|ico|css|js|woff2?)(\?|$)""", RegexOption.IGNORE_CASE)
    private val DIRECT_PATH_EXT = Regex("""\.(mkv|mp4|m3u8|webm)$""", RegexOption.IGNORE_CASE)
    private val MEDIA_URL_REGEX = Regex("""https?://[^\s"'<>\\?]+\.(?:mkv|mp4|m3u8|webm)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
    private val JW_FILE_REGEX = Regex("""["']?(?:file|src)["']?\s*[:=]\s*["'](https?://[^"'\s<>\\]+)["']""", RegexOption.IGNORE_CASE)
    private val SENDNOW_DIRECT_REGEX = Regex("""https?://[^\s"'<>\\?]*send\.now[^\s"'<>\\?]*\.(?:mkv|mp4|webm)(?:\?[^\s"'<>\\]*)?|https?://[a-z0-9-]+\.send\.now/[^\s"'<>\\]+""", RegexOption.IGNORE_CASE)

    fun isBlockedUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("kmphotos.") ||
            lower.contains("transfer.it") ||
            lower.contains("download99.php") ||
            ASSET_EXT.containsMatchIn(lower)
    }

    fun isDirectMedia(url: String): Boolean {
        if (isBlockedUrl(url)) return false
        val path = url.substringBefore("?").substringBefore("#")
        if (path.endsWith(".php", true) || path.endsWith(".html", true)) return false
        return DIRECT_PATH_EXT.containsMatchIn(path)
    }

    fun isStreamContentType(contentType: String?): Boolean {
        if (contentType.isNullOrBlank()) return false
        val ct = contentType.lowercase()
        return ct.startsWith("video/") ||
            ct.contains("octet-stream") ||
            ct.contains("mpegurl") ||
            ct.contains("matroska")
    }

    fun buildHeaders(cookies: Map<String, String>, range: String? = null): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (range != null) map["Range"] = range
        val cookieStr = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        if (cookieStr.isNotBlank()) map["Cookie"] = cookieStr
        return map
    }

    suspend fun emitDirectLink(
        label: String,
        finalUrl: String,
        referer: String,
        quality: Int,
        headers: Map<String, String> = emptyMap(),
        callback: (ExtractorLink) -> Unit
    ) {
        if (isBlockedUrl(finalUrl)) return
        val linkType = if (finalUrl.substringBefore("?").endsWith(".m3u8", true)) {
            ExtractorLinkType.M3U8
        } else {
            ExtractorLinkType.VIDEO
        }

        callback.invoke(
            newExtractorLink(
                source = label,
                name = label,
                url = finalUrl,
                type = linkType
            ) {
                this.referer = referer
                this.quality = quality
                if (headers.isNotEmpty()) {
                    this.headers = headers
                }
            }
        )
    }

    fun findMediaUrlsInHtml(html: String, baseUrl: String): List<String> {
        val unescaped = html.replace("\\/", "/")
        val results = linkedSetOf<String>()

        MEDIA_URL_REGEX.findAll(unescaped).forEach { m ->
            val u = fixRelative(baseUrl, m.value.trim())
            if (isDirectMedia(u)) results.add(u)
        }

        JW_FILE_REGEX.findAll(unescaped).forEach { m ->
            val u = fixRelative(baseUrl, m.groupValues[1].trim())
            if (isDirectMedia(u) || (!isBlockedUrl(u) && u.contains("r2.dev", true))) {
                results.add(u)
            }
        }

        SENDNOW_DIRECT_REGEX.findAll(unescaped).forEach { m ->
            val u = fixRelative(baseUrl, m.value.trim())
            if (!isBlockedUrl(u) && !u.endsWith("/")) {
                results.add(u)
            }
        }

        return results.toList()
    }

    fun parseQuality(text: String): Int {
        return when {
            text.contains("2160p", true) || text.contains("4K", true) -> Qualities.P2160.value
            text.contains("1080p", true) -> Qualities.P1080.value
            text.contains("720p", true) -> Qualities.P720.value
            text.contains("480p", true) -> Qualities.P480.value
            else -> Qualities.Unknown.value
        }
    }

    fun fixRelative(baseUrl: String, path: String): String {
        return runCatchingCancellable { URI(baseUrl).resolve(path).toString() }.getOrDefault(path)
    }
}

open class KMCloudExtractor : ExtractorApi() {
    override val name = "KMCloud"
    override val mainUrl = "https://one.kmcloud.lol"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        extractWithLabel(url, referer, "", subtitleCallback, callback)
    }

    suspend fun extractWithLabel(
        url: String,
        referer: String?,
        tagLabel: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val baseHost = runCatchingCancellable {
            val u = URI(url)
            "${u.scheme}://${u.host}"
        }.getOrDefault(mainUrl)

        val resp = app.get(url, referer = referer ?: baseHost)
        val finalPageUrl = resp.url.ifBlank { url }
        val doc = resp.document
        val pageTitle = doc.selectFirst("h1.download-title")?.text().orEmpty()
        val quality = KMUtils.parseQuality("$pageTitle $tagLabel")
        val suffix = tagLabel.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()

        doc.selectFirst("a#start-download[href]")?.attr("href")?.let { startHref ->
            runCatchingCancellable {
                resolveSkydrop(
                    startUrl = KMUtils.fixRelative(finalPageUrl, startHref),
                    referer = finalPageUrl,
                    quality = quality,
                    label = "SkyDrop$suffix",
                    cookies = resp.cookies,
                    subtitleCallback = subtitleCallback,
                    callback = callback
                )
            }
        }

        extractMediaFromPage(doc, resp.text, finalPageUrl, quality, "WatchOnline$suffix", callback)

        val candidateLinks = linkedSetOf<String>()

        doc.select("a[href]").forEach { a ->
            val href = a.attr("href").trim()
            if (href.isNotBlank() && !href.startsWith("#")) {
                candidateLinks.add(KMUtils.fixRelative(finalPageUrl, href))
            }
        }

        doc.select("iframe[src]").forEach { iframe ->
            val src = iframe.attr("src").trim()
            if (src.isNotBlank()) {
                candidateLinks.add(KMUtils.fixRelative(finalPageUrl, src))
            }
        }

        val filteredLinks = candidateLinks
            .filter { href ->
                href != finalPageUrl && !href.contains("t.me") && !KMUtils.isBlockedUrl(href) && (
                    href.contains("/go/", true) ||
                        href.contains("/d/", true) ||
                        href.contains("skydrop", true) ||
                        href.contains("kmcloud", true) ||
                        href.contains("send.now", true) ||
                        href.contains("vikingfile.com", true) ||
                        href.contains("gofile.io", true) ||
                        href.contains("buzzheavier.com", true) ||
                        href.contains("bzzhr.co", true) ||
                        href.contains("pixeldrain.", true) ||
                        href.contains("hubcloud", true) ||
                        href.contains("gdflix", true)
                    )
            }
            .toMutableList()

        Regex("""/s/([A-Za-z0-9_-]+)""").find(finalPageUrl)?.groupValues?.getOrNull(1)?.let { id ->
            val watchUrl = "$baseHost/d/$id/watch_online"
            val directGo = "$baseHost/go/$id/mydirect"
            if (watchUrl !in filteredLinks) filteredLinks.add(0, watchUrl)
            if (directGo !in filteredLinks) filteredLinks.add(directGo)
        }

        filteredLinks.amap { link ->
            runCatchingCancellable {
                when {
                    (link.contains("kmcloud", true) || link.contains("skydrop", true)) &&
                        (link.contains("/go/", true) || link.contains("/d/", true) || link.contains("download.php", true)) ->
                        handleKMCloudHop(link, finalPageUrl, quality, suffix, resp.cookies, subtitleCallback, callback)
                    else ->
                        dispatchHost(link, finalPageUrl, quality, suffix, subtitleCallback, callback)
                }
            }
        }
    }

    suspend fun extractMagicLinks(
        url: String,
        referer: String?,
        tagLabel: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val resp = app.get(url, referer = referer ?: mainUrl)
        val doc = resp.document
        val quality = KMUtils.parseQuality("$tagLabel ${doc.title()}")
        val suffix = tagLabel.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()

        val links = doc.select("a[href]")
            .mapNotNull { it.attr("href").trim().takeIf { h -> h.isNotBlank() && !h.startsWith("#") } }
            .map { KMUtils.fixRelative(url, it) }
            .filter { href ->
                href != url && !href.contains("t.me") && !KMUtils.isBlockedUrl(href) && (
                    href.contains("kmcloud", true) ||
                        href.contains("skydrop", true) ||
                        href.contains("send.now", true) ||
                        href.contains("vikingfile.com", true) ||
                        href.contains("gofile.io", true) ||
                        href.contains("buzzheavier.com", true) ||
                        href.contains("bzzhr.co", true) ||
                        href.contains("pixeldrain.", true) ||
                        href.contains("hubcloud", true) ||
                        href.contains("gdflix", true) ||
                        KMUtils.isDirectMedia(href)
                    )
            }
            .distinct()

        links.amap { target ->
            runCatchingCancellable {
                when {
                    target.contains("kmcloud", true) || target.contains("skydrop", true) ->
                        extractWithLabel(target, url, tagLabel, subtitleCallback, callback)
                    else ->
                        dispatchHost(target, url, quality, suffix, subtitleCallback, callback)
                }
            }
        }
    }

    private suspend fun handleKMCloudHop(
        hopUrl: String,
        referer: String,
        fallbackQuality: Int,
        suffix: String,
        cookies: Map<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        depth: Int = 0
    ) {
        if (depth > 4) return

        val resp = app.get(
            url = hopUrl,
            headers = KMUtils.buildHeaders(cookies, range = "bytes=0-0"),
            referer = referer,
            allowRedirects = false
        )
        val mergedCookies = cookies + resp.cookies
        val location = (resp.headers["location"] ?: resp.headers["Location"])
            ?.let { KMUtils.fixRelative(hopUrl, it) }

        if (resp.code in 300..399 && !location.isNullOrBlank()) {
            when {
                KMUtils.isBlockedUrl(location) -> return

                isKnownHost(location) ->
                    dispatchHost(location, hopUrl, fallbackQuality, suffix, subtitleCallback, callback)

                location.contains("kmcloud", true) || location.contains("skydrop", true) ->
                    handleKMCloudHop(location, hopUrl, fallbackQuality, suffix, mergedCookies, subtitleCallback, callback, depth + 1)

                KMUtils.isDirectMedia(location) || location.contains("r2.dev", true) -> {
                    val label = if (hopUrl.contains("watch_online", true)) "KMMovies · WatchOnline$suffix" else "KMMovies · SkyDrop$suffix"
                    KMUtils.emitDirectLink(label, location, hopUrl, fallbackQuality, callback = callback)
                }

                else -> {
                    resolveSkydrop(location, hopUrl, fallbackQuality, "SkyDrop$suffix", mergedCookies, subtitleCallback, callback)
                }
            }
            return
        }

        val contentType = resp.headers["content-type"] ?: resp.headers["Content-Type"]
        if (KMUtils.isStreamContentType(contentType) && !KMUtils.isBlockedUrl(hopUrl)) {
            KMUtils.emitDirectLink(
                label = "KMMovies · SkyDrop$suffix",
                finalUrl = hopUrl,
                referer = referer,
                quality = fallbackQuality,
                headers = KMUtils.buildHeaders(mergedCookies),
                callback = callback
            )
            return
        }

        val doc = resp.document
        val html = resp.text
        val title = doc.selectFirst("h1.download-title")?.text().orEmpty()
        val parsedQ = KMUtils.parseQuality(title)
        val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality

        if (extractMediaFromPage(doc, html, hopUrl, q, "WatchOnline$suffix", callback)) return

        val startBtn = doc.selectFirst("a#start-download[href]")?.attr("href")
        if (!startBtn.isNullOrBlank()) {
            resolveSkydrop(
                startUrl = KMUtils.fixRelative(hopUrl, startBtn),
                referer = hopUrl,
                quality = q,
                label = "SkyDrop$suffix",
                cookies = mergedCookies,
                subtitleCallback = subtitleCallback,
                callback = callback
            )
            return
        }

        val iframeSrc = doc.selectFirst("iframe[src]")?.attr("src")?.trim()
        if (!iframeSrc.isNullOrBlank()) {
            val fixedIframe = KMUtils.fixRelative(hopUrl, iframeSrc)
            if (isKnownHost(fixedIframe)) {
                dispatchHost(fixedIframe, hopUrl, q, suffix, subtitleCallback, callback)
                return
            }
            val iframeResp = app.get(fixedIframe, referer = hopUrl)
            if (extractMediaFromPage(iframeResp.document, iframeResp.text, fixedIframe, q, "WatchOnline$suffix", callback)) {
                return
            }
        }

        val embeddedHost = Regex("""https?://(?:www\.)?(?:send\.now/[A-Za-z0-9]+|gofile\.io/d/[A-Za-z0-9]+|vikingfile\.com/f/[A-Za-z0-9]+|buzzheavier\.com/[A-Za-z0-9]+|bzzhr\.co/[A-Za-z0-9]+)""")
            .find(html)?.value
        if (!embeddedHost.isNullOrBlank()) {
            dispatchHost(embeddedHost, hopUrl, q, suffix, subtitleCallback, callback)
        }
    }

    private suspend fun extractMediaFromPage(
        doc: Document,
        html: String,
        pageUrl: String,
        fallbackQuality: Int,
        label: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val found = linkedSetOf<String>()

        doc.select("video source[src], video[src]").forEach { el ->
            val src = el.attr("src").trim()
            if (src.isNotBlank()) {
                val fixed = KMUtils.fixRelative(pageUrl, src)
                if (!KMUtils.isBlockedUrl(fixed)) found.add(fixed)
            }
        }

        found.addAll(KMUtils.findMediaUrlsInHtml(html, pageUrl))

        if (found.isEmpty()) return false

        found.forEach { mediaUrl ->
            val parsedQ = KMUtils.parseQuality(mediaUrl)
            val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality
            val sourceLabel = if (mediaUrl.contains("r2.dev", true)) {
                "KMMovies · R2 ${label.removePrefix("WatchOnline")}".trim()
            } else {
                "KMMovies · $label"
            }

            KMUtils.emitDirectLink(
                label = sourceLabel,
                finalUrl = mediaUrl,
                referer = pageUrl,
                quality = q,
                callback = callback
            )
        }
        return true
    }

    private suspend fun resolveSkydrop(
        startUrl: String,
        referer: String,
        quality: Int,
        label: String,
        cookies: Map<String, String> = emptyMap(),
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        var currentUrl = startUrl
        var currentReferer = referer
        val cookieJar = cookies.toMutableMap()
        var lastContentType: String? = null
        var lastHtml: String? = null
        var lastDoc: Document? = null

        for (hop in 0 until 5) {
            if (KMUtils.isBlockedUrl(currentUrl)) return

            if (isKnownHost(currentUrl)) {
                dispatchHost(currentUrl, currentReferer, quality, "", subtitleCallback, callback)
                return
            }

            val resp = app.get(
                url = currentUrl,
                headers = KMUtils.buildHeaders(cookieJar, range = "bytes=0-0"),
                referer = currentReferer,
                allowRedirects = false
            )
            cookieJar.putAll(resp.cookies)
            lastContentType = resp.headers["content-type"] ?: resp.headers["Content-Type"]

            val loc = resp.headers["location"] ?: resp.headers["Location"]
            if (resp.code in 300..399 && !loc.isNullOrBlank()) {
                currentReferer = currentUrl
                currentUrl = KMUtils.fixRelative(currentUrl, loc)
            } else {
                if (lastContentType?.contains("text/html", true) == true) {
                    lastHtml = resp.text
                    lastDoc = resp.document
                }
                break
            }
        }

        if (KMUtils.isBlockedUrl(currentUrl)) return

        if (lastDoc != null && lastHtml != null) {
            extractMediaFromPage(lastDoc, lastHtml, currentUrl, quality, label, callback)
            return
        }

        if (KMUtils.isStreamContentType(lastContentType) || KMUtils.isDirectMedia(currentUrl) || currentUrl.contains("r2.dev", true)) {
            KMUtils.emitDirectLink(
                label = "KMMovies · $label",
                finalUrl = currentUrl,
                referer = currentReferer,
                quality = quality,
                headers = KMUtils.buildHeaders(cookieJar),
                callback = callback
            )
        }
    }

    private suspend fun dispatchHost(
        targetUrl: String,
        referer: String,
        quality: Int,
        suffix: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (KMUtils.isBlockedUrl(targetUrl)) return

        when {
            targetUrl.contains("send.now", true) ->
                SendNowExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            targetUrl.contains("gofile.io", true) ->
                extractGofile(targetUrl, quality, suffix, callback)

            targetUrl.contains("vikingfile.com", true) ->
                VikingFileExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            targetUrl.contains("buzzheavier.com", true) || targetUrl.contains("bzzhr.co", true) ->
                BuzzheavierExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            KMUtils.isDirectMedia(targetUrl) ->
                KMUtils.emitDirectLink("KMMovies · Direct$suffix", targetUrl, referer, quality, callback = callback)

            else -> {
                loadExtractor(targetUrl, referer, subtitleCallback, callback)
            }
        }
    }

    private suspend fun extractGofile(
        url: String,
        fallbackQuality: Int,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val contentId = Regex("""gofile\.io/d/([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1) ?: return

        val accJson = JSONObject(app.post("https://api.gofile.io/accounts").text)
        val token = accJson.optJSONObject("data")?.optString("token").orEmpty()
        if (token.isBlank()) return

        val contentResp = app.get(
            url = "https://api.gofile.io/contents/$contentId?wt=4fd6sg89d7s6",
            headers = mapOf(
                "Authorization" to "Bearer $token",
                "Origin" to "https://gofile.io",
                "Referer" to "https://gofile.io/"
            )
        ).text

        val children = JSONObject(contentResp)
            .optJSONObject("data")
            ?.optJSONObject("children") ?: return

        val keys = children.keys()
        while (keys.hasNext()) {
            val item = children.optJSONObject(keys.next()) ?: continue
            val directLink = item.optString("link").trim()
            val fileName = item.optString("name").trim()
            if (directLink.isBlank()) continue

            val parsedQ = KMUtils.parseQuality(fileName)
            val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality

            KMUtils.emitDirectLink(
                label = "Gofile$suffix",
                finalUrl = directLink,
                referer = "https://gofile.io/",
                quality = q,
                headers = mapOf("Cookie" to "accountToken=$token"),
                callback = callback
            )
        }
    }

    private fun isKnownHost(url: String): Boolean {
        return url.contains("send.now", true) ||
            url.contains("vikingfile.com", true) ||
            url.contains("gofile.io", true) ||
            url.contains("buzzheavier.com", true) ||
            url.contains("bzzhr.co", true) ||
            url.contains("pixeldrain.", true) ||
            url.contains("hubcloud", true) ||
            url.contains("gdflix", true)
    }
}

class SendNowExtractor : ExtractorApi() {
    override val name = "SendNow"
    override val mainUrl = "https://send.now"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val resp = app.get(url, referer = referer ?: mainUrl)
        val doc = resp.document
        val html = resp.text
        val quality = KMUtils.parseQuality("${doc.title()} $html")

        val mediaUrls = linkedSetOf<String>()

        doc.select("video source[src], video[src], a[href]").forEach { el ->
            val attr = if (el.tagName() == "a") "href" else "src"
            val candidate = el.attr(attr).trim()
            if (candidate.isNotBlank()) {
                val fixed = KMUtils.fixRelative(url, candidate)
                if (KMUtils.isDirectMedia(fixed) || fixed.contains("send.now/", true)) {
                    if (!fixed.endsWith("/${url.substringAfterLast("/")}") && !fixed.endsWith("send.now/${url.substringAfterLast("/")}")) {
                        mediaUrls.add(fixed)
                    }
                }
            }
        }

        mediaUrls.addAll(KMUtils.findMediaUrlsInHtml(html, url))

        doc.select("input[name][value]").forEach { inp ->
            val v = inp.attr("value").trim()
            if (v.startsWith("http") && KMUtils.isDirectMedia(v)) {
                mediaUrls.add(v)
            }
        }

        mediaUrls.forEach { link ->
            KMUtils.emitDirectLink(
                label = "SendNow",
                finalUrl = link,
                referer = url,
                quality = quality,
                callback = callback
            )
        }
    }
}

class VikingFileExtractor : ExtractorApi() {
    override val name = "VikingFile"
    override val mainUrl = "https://vikingfile.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = referer ?: mainUrl).document
        val filename = doc.selectFirst("h2#filename")?.text()?.trim().orEmpty()
        val quality = KMUtils.parseQuality(filename)

        val directUrl = doc.selectFirst("a#download-link[href]")?.attr("href")
            ?: doc.selectFirst("video[src]")?.attr("src")
            ?: return

        KMUtils.emitDirectLink(
            label = "VikingFile",
            finalUrl = KMUtils.fixRelative(url, directUrl),
            referer = url,
            quality = quality,
            callback = callback
        )
    }
}

class BuzzheavierExtractor : ExtractorApi() {
    override val name = "Buzzheavier"
    override val mainUrl = "https://buzzheavier.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc: Document = app.get(url, referer = referer ?: mainUrl).document
        val hxPath = doc.selectFirst("a.download-btn[hx-get]")?.attr("hx-get") ?: return
        val hxUrl = KMUtils.fixRelative(url, hxPath)

        val resp = app.get(
            url = hxUrl,
            headers = mapOf(
                "HX-Request" to "true",
                "HX-Current-URL" to url,
                "Referer" to url
            ),
            allowRedirects = false
        )

        val finalUrl = resp.headers["hx-redirect"]
            ?: resp.headers["HX-Redirect"]
            ?: resp.headers["location"]
            ?: return

        val title = doc.title()
        KMUtils.emitDirectLink(
            label = "Buzzheavier",
            finalUrl = KMUtils.fixRelative(url, finalUrl),
            referer = url,
            quality = KMUtils.parseQuality(title),
            callback = callback
        )
    }
}



