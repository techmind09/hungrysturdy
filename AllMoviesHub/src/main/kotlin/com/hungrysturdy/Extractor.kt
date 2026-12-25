package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Document
import java.net.URI

object Extractor {
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    private val DIRECT_MEDIA_REGEX = Regex(
        """https?://[^\s"'<>\\]+(?:\.mp4|\.mkv|\.webm|\.m3u8)(?:\?[^\s"'<>\\]*)?""",
        RegexOption.IGNORE_CASE
    )
    private val R2_URL_REGEX = Regex(
        """https?://[a-zA-Z0-9.-]*r2\.dev/[^\s"'<>\\]+""",
        RegexOption.IGNORE_CASE
    )
    private val TARGET_URL_REGEX = Regex(
        """(?:var|let|const)\s+targetUrl\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val PIXELDRAIN_ID_REGEX = Regex(
        """pixeldrain\.(?:dev|com)/(?:u|api/file)/([a-zA-Z0-9]+)""",
        RegexOption.IGNORE_CASE
    )

    private fun baseHeaders(referer: String): Map<String, String> = mapOf(
        "User-Agent" to DEFAULT_USER_AGENT,
        "Referer" to referer,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-IN,en-US;q=0.9,hi;q=0.8",
        "Upgrade-Insecure-Requests" to "1"
    )

    fun parseQuality(label: String): Int {
        val text = label.lowercase()
        return when {
            text.contains("2160") || text.contains("4k") || text.contains("uhd") -> Qualities.P2160.value
            text.contains("1440") || text.contains("2k") -> Qualities.P1440.value
            text.contains("1080") || text.contains("fhd") -> Qualities.P1080.value
            text.contains("720") || text.contains("hd") -> Qualities.P720.value
            text.contains("480") -> Qualities.P480.value
            text.contains("360") -> Qualities.P360.value
            else -> Qualities.Unknown.value
        }
    }

    private fun guessStreamType(url: String): ExtractorLinkType {
        val lower = url.lowercase()
        return when {
            lower.contains(".m3u8") -> ExtractorLinkType.M3U8
            else -> ExtractorLinkType.VIDEO
        }
    }

    private suspend fun emitDirectLink(
        sourceName: String,
        label: String,
        url: String,
        referer: String,
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        val cleanUrl = url.trim().replace("\\/", "/")
        if (!cleanUrl.startsWith("http", ignoreCase = true)) return false
        if (cleanUrl.contains("tantan.biz", ignoreCase = true)) return false

        val quality = parseQuality("$label $cleanUrl")
        val type = guessStreamType(cleanUrl)

        callback(
            newExtractorLink(
                source = sourceName,
                name = label.ifBlank { sourceName },
                url = cleanUrl,
                type = type
            ) {
                this.referer = referer
                this.quality = quality
                this.headers = mapOf(
                    "User-Agent" to DEFAULT_USER_AGENT,
                    "Referer" to referer
                )
            }
        )
        return true
    }

    private fun extractR2FromHtml(html: String, doc: Document): String? {
        return TARGET_URL_REGEX.find(html)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("#downloadLinkBox")?.text()?.trim()?.takeIf { it.startsWith("http") }
            ?: R2_URL_REGEX.find(html)?.value
            ?: doc.selectFirst("a[href*='.r2.dev/'], a[href*='.mp4'], a[href*='.mkv']")
                ?.attr("href")?.trim()
            ?: DIRECT_MEDIA_REGEX.find(html)?.value
    }

    private suspend fun resolveFilesDlViaWebView(
        url: String,
        referer: String,
        label: String,
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        val resolver = WebViewResolver(
            interceptUrl = Regex(""".*(?:\.r2\.dev/|\.mp4|\.mkv|\.webm|\.m3u8).*""", RegexOption.IGNORE_CASE),
            userAgent = DEFAULT_USER_AGENT,
            timeout = 20_000L
        )
        val resolvedResult: Any? = runCatching {
            resolver.resolve(url = url, referer = referer)
        }.getOrNull()

        val interceptedUrl = when (resolvedResult) {
            is Pair<*, *> -> resolvedResult.second?.toString().orEmpty()
            else -> resolvedResult?.toString().orEmpty()
        }

        if (interceptedUrl.startsWith("http", ignoreCase = true)) {
            return emitDirectLink(
                sourceName = "FilesDL R2",
                label = label.ifBlank { "FilesDL R2" },
                url = interceptedUrl,
                referer = url,
                callback = callback
            )
        }
        return false
    }

    suspend fun extractFilesDl(
        url: String,
        referer: String,
        label: String = "FilesDL R2",
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        val res = runCatching {
            app.get(
                url,
                headers = baseHeaders(referer),
                allowRedirects = true,
                timeout = 25_000L
            )
        }.getOrNull()

        if (res != null) {
            if (res.url.contains(".r2.dev/", ignoreCase = true)) {
                return emitDirectLink(
                    sourceName = "FilesDL R2",
                    label = label.ifBlank { "FilesDL R2" },
                    url = res.url,
                    referer = url,
                    callback = callback
                )
            }

            val resolved = extractR2FromHtml(res.text, res.document)
            if (!resolved.isNullOrBlank()) {
                return emitDirectLink(
                    sourceName = "FilesDL R2",
                    label = label.ifBlank { "FilesDL R2" },
                    url = resolved,
                    referer = url,
                    callback = callback
                )
            }
        }

        return resolveFilesDlViaWebView(url, referer, label, callback)
    }

    suspend fun extractPixelDrain(
        url: String,
        referer: String,
        label: String = "PixelDrain",
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        val id = PIXELDRAIN_ID_REGEX.find(url)?.groupValues?.get(1) ?: return false
        val directUrl = "https://pixeldrain.com/api/file/$id?download"
        return emitDirectLink(
            sourceName = "PixelDrain",
            label = label.ifBlank { "PixelDrain" },
            url = directUrl,
            referer = referer,
            callback = callback
        )
    }

    suspend fun extractAny(
        url: String,
        referer: String,
        label: String = "",
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: suspend (ExtractorLink) -> Unit
    ): Boolean {
        val host = runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
        var emitted = false

        when {
            host.contains("filesdl") || url.contains("/cloud/", ignoreCase = true) -> {
                if (extractFilesDl(url, referer, label, callback)) emitted = true
            }
            host.contains("pixeldrain") -> {
                if (extractPixelDrain(url, referer, label, callback)) emitted = true
            }
            url.contains(".r2.dev/", ignoreCase = true) ||
                url.matches(Regex(""".*\.(mp4|mkv|webm|m3u8)(\?.*)?$""", RegexOption.IGNORE_CASE)) -> {
                if (emitDirectLink("Direct", label.ifBlank { "Direct" }, url, referer, callback)) {
                    emitted = true
                }
            }
            else -> {
                val collected = mutableListOf<ExtractorLink>()
                loadExtractor(url, referer, subtitleCallback) { link ->
                    collected.add(link)
                }
                for (link in collected) {
                    emitted = true
                    callback(link)
                }
                if (!emitted) {
                    val html = runCatching {
                        app.get(url, headers = baseHeaders(referer), timeout = 25_000L).text
                    }.getOrDefault("")
                    val fallback = R2_URL_REGEX.find(html)?.value ?: DIRECT_MEDIA_REGEX.find(html)?.value
                    if (!fallback.isNullOrBlank()) {
                        emitted = emitDirectLink("Mirror", label.ifBlank { "Mirror" }, fallback, url, callback)
                    }
                }
            }
        }

        return emitted
    }
}

