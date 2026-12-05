package com.hungrysturdy

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URI
import java.net.URLDecoder

class HDMovieWorldExtractor : ExtractorApi() {
    override var name = "HDMovieWorld"
    override var mainUrl = "https://hdmovieworld.pro"
    override val requiresReferer = false

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9"
    )

    private val defaultCookies = mapOf(
        "_ga" to "GA1.1.1207315733.1796399968"
    )

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val qualityHint = referer?.takeIf { it.isNotBlank() && !it.startsWith("http") }.orEmpty()
        val initialReferer = referer?.takeIf { it.startsWith("http") } ?: "$mainUrl/"
        val resolvedQuality = detectQuality(qualityHint)
        val emittedUrls = linkedSetOf<String>()

        var currentUrl = url.replace("&amp;", "&").trim()
        var currentReferer = initialReferer

        for (step in 0 until 8) {
            val resp = runCatching {
                app.get(
                    currentUrl,
                    referer = currentReferer,
                    headers = defaultHeaders,
                    cookies = defaultCookies
                )
            }.getOrNull() ?: break

            val landedUrl = resp.url.trim().takeIf { it.startsWith("http", ignoreCase = true) } ?: currentUrl
            val doc = resp.document
            val html = resp.text

            if (hasServerButtons(doc, html, landedUrl)) {
                extractFromHostPage(
                    hostUrl = landedUrl,
                    doc = doc,
                    html = html,
                    qualityHint = qualityHint,
                    resolvedQuality = resolvedQuality,
                    emittedUrls = emittedUrls,
                    subtitleCallback = subtitleCallback,
                    callback = callback
                )
                if (emittedUrls.isNotEmpty()) return
            }

            val generatedTarget = findNextHostUrl(doc, html, landedUrl)
            if (!generatedTarget.isNullOrBlank() && generatedTarget != landedUrl) {
                val genResp = runCatching {
                    app.get(
                        generatedTarget,
                        referer = landedUrl,
                        headers = defaultHeaders,
                        cookies = defaultCookies
                    )
                }.getOrNull()
                if (genResp != null && genResp.text.length > 200) {
                    val genLanded = genResp.url.trim().takeIf { it.startsWith("http", ignoreCase = true) } ?: generatedTarget
                    extractFromHostPage(
                        hostUrl = genLanded,
                        doc = genResp.document,
                        html = genResp.text,
                        qualityHint = qualityHint,
                        resolvedQuality = resolvedQuality,
                        emittedUrls = emittedUrls,
                        subtitleCallback = subtitleCallback,
                        callback = callback
                    )
                    if (emittedUrls.isNotEmpty()) return
                }
            }

            // 1. Middleware / shortener page par `a#manualDownloadBtn` ko sabse pehle check karein
            val manualBtnHref = doc.selectFirst("a#manualDownloadBtn[href], a.manual-download-btn[href]")
                ?.let { it.absUrl("href").ifBlank { it.attr("href") }.trim() }
                ?.takeIf { it.startsWith("http", true) && !isAdOrBlockedHost(it) }

            val nextBtn = manualBtnHref ?: doc.select("a[href]")
                .firstOrNull { a ->
                    val href = a.absUrl("href").ifBlank { a.attr("href") }.trim()
                    val text = a.text().trim().lowercase()
                    href.startsWith("http", ignoreCase = true) &&
                        !isAdOrBlockedHost(href) &&
                        (
                            text.contains("continue") ||
                                text.contains("get link") ||
                                text.contains("next") ||
                                text.contains("generate") ||
                                text.contains("download")
                            )
                }
                ?.let { it.absUrl("href").ifBlank { it.attr("href") }.trim() }

            val jsRedirect = Regex("""(?:window\.location(?:\.href)?|location\.href)\s*=\s*['"](https?://[^'"]+)['"]""")
                .find(html)?.groupValues?.getOrNull(1)
                ?.takeIf { !isAdOrBlockedHost(it) }

            val nextUrl = nextBtn ?: jsRedirect
            if (!nextUrl.isNullOrBlank() && nextUrl != currentUrl) {
                currentReferer = landedUrl
                currentUrl = resolveUrl(nextUrl, landedUrl)
            } else {
                break
            }
        }
    }

    private fun hasServerButtons(
        doc: org.jsoup.nodes.Document,
        html: String,
        url: String
    ): Boolean {
        val lower = url.lowercase()
        if (lower.contains("gamerxyt")) return true
        if (doc.select(
                "a[href*='r2.cloudflarestorage.com'], a[href*='hbplay.pages.dev'], " +
                    "a[href*='gpdl.hubcloud'], a[href*='pixel.hubcloud'], " +
                    "a[href*='pixeldrain'], a[href*='fuckingfast.net']"
            ).isNotEmpty()
        ) {
            return true
        }
        return html.contains("r2.cloudflarestorage.com", ignoreCase = true) ||
            html.contains("hbplay.pages.dev", ignoreCase = true)
    }

    private fun findNextHostUrl(
        doc: org.jsoup.nodes.Document,
        html: String,
        baseUrl: String
    ): String? {
        val anchorMatch = doc.select("a[href]")
            .mapNotNull { it.absUrl("href").ifBlank { it.attr("href") }.trim() }
            .firstOrNull { h ->
                h.startsWith("http", true) &&
                    !isAdOrBlockedHost(h) &&
                    (
                        h.contains("gamerxyt", true) ||
                            h.contains("hubcloud.php", true) ||
                            h.contains("/bgmi/", true) ||
                            h.contains("/dl/", true) ||
                            h.contains("/file/", true) ||
                            h.contains("hubcdn.", true)
                        )
            }
        if (!anchorMatch.isNullOrBlank()) return resolveUrl(anchorMatch, baseUrl)

        val combined = doc.select("button[onclick], a[onclick], script")
            .joinToString("\n") { "${it.attr("onclick")} ${it.data()}" }
        val scriptMatch = Regex(
            """(https?://[^\s"'<>]+(?:gamerxyt|hubcloud\.php|hubcdn)[^\s"'<>]*)""",
            RegexOption.IGNORE_CASE
        ).find(combined)?.groupValues?.getOrNull(1)
            ?.takeIf { !isAdOrBlockedHost(it) && !it.contains("/drive/", true) }

        return scriptMatch?.let { resolveUrl(it, baseUrl) }
    }

    private suspend fun extractFromHostPage(
        hostUrl: String,
        doc: org.jsoup.nodes.Document,
        html: String,
        qualityHint: String,
        resolvedQuality: Int,
        emittedUrls: MutableSet<String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val handledMirrors = linkedSetOf<String>()

        suspend fun pushMediaLink(
            label: String,
            mediaUrl: String,
            ref: String,
            isM3u8: Boolean = false
        ) {
            val clean = unescapeUrl(mediaUrl).trim()
            if (clean.isBlank() || !clean.startsWith("http", ignoreCase = true)) return
            if (isAdOrBlockedHost(clean)) return
            if (isWebpageNotMedia(clean)) return
            if (!emittedUrls.add(clean)) return

            val displayLabel = if (qualityHint.isNotBlank() && !label.contains(qualityHint, ignoreCase = true)) {
                "$name - $label • $qualityHint"
            } else {
                "$name - $label"
            }

            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = displayLabel,
                    url = clean,
                    type = if (isM3u8 || clean.contains(".m3u8", ignoreCase = true)) {
                        ExtractorLinkType.M3U8
                    } else {
                        ExtractorLinkType.VIDEO
                    }
                ) {
                    this.referer = ref
                    this.quality = detectQuality(clean).let { d ->
                        if (d != Qualities.Unknown.value) d else resolvedQuality
                    }
                }
            )
        }

        for (a in doc.select("a[href]")) {
            val rawHref = a.attr("href").trim()
            if (rawHref.isBlank() || rawHref == "#" || rawHref.startsWith("javascript:", true)) continue

            val fullHref = resolveUrl(rawHref, hostUrl)
            if (isAdOrBlockedHost(fullHref)) continue

            val btnText = a.text().replace(Regex("""\s+"""), " ").trim()
                .removePrefix("Download").trim()
            val lower = fullHref.lowercase()

            when {
                lower.contains("r2.cloudflarestorage.com") ||
                    lower.endsWith(".mkv") ||
                    lower.endsWith(".mp4") ||
                    lower.contains(".m3u8") -> {
                    val label = btnText.ifBlank {
                        when {
                            lower.contains("t3") -> "[T3 Server]"
                            lower.contains("hub3") -> "[FSLv2 Server]"
                            else -> "[FSL Server]"
                        }
                    }
                    pushMediaLink(label, fullHref, hostUrl, lower.contains(".m3u8"))
                }

                lower.contains("hbplay.pages.dev") -> {
                    val decoded = decodeBase64ParamU(fullHref)
                    if (!decoded.isNullOrBlank()) {
                        pushMediaLink("[Watch Online]", decoded, hostUrl, decoded.contains(".m3u8", true))
                    }
                }

                lower.contains("gpdl.hubcloud") ||
                    lower.contains("pixel.hubcloud") ||
                    lower.contains("hubcdn.") -> {
                    if (handledMirrors.add(fullHref)) {
                        val label = btnText.ifBlank { "[Server : 10Gbps]" }
                        val subResp = runCatching {
                            app.get(
                                fullHref,
                                referer = hostUrl,
                                headers = defaultHeaders,
                                cookies = defaultCookies
                            )
                        }.getOrNull()

                        val subLanded = subResp?.url.orEmpty()
                        if (subLanded.contains("r2.cloudflarestorage.com", true) ||
                            subLanded.contains(".mkv", true) ||
                            subLanded.contains(".mp4", true) ||
                            subLanded.contains(".m3u8", true)
                        ) {
                            pushMediaLink(label, subLanded, fullHref, subLanded.contains(".m3u8", true))
                        }

                        val subDoc = subResp?.document
                        val subLinks = subDoc?.select("a[href], source[src], video[src]")
                            ?.mapNotNull { el ->
                                val raw = if (el.tagName().equals("a", true)) el.attr("href") else el.attr("src")
                                val fixed = resolveUrl(raw.trim(), fullHref)
                                if (fixed.contains("r2.cloudflarestorage.com", true) ||
                                    fixed.contains(".mkv", true) ||
                                    fixed.contains(".mp4", true) ||
                                    fixed.contains(".m3u8", true)
                                ) {
                                    unescapeUrl(fixed)
                                } else {
                                    null
                                }
                            }
                            ?.distinct()
                            .orEmpty()

                        subLinks.forEachIndexed { idx, mediaLink ->
                            val suffix = if (subLinks.size > 1) " ${idx + 1}" else ""
                            pushMediaLink("$label$suffix", mediaLink, fullHref, mediaLink.contains(".m3u8", true))
                        }
                    }
                }

                lower.contains("pixeldrain.") -> {
                    if (handledMirrors.add(fullHref)) {
                        val fileId = Regex("""pixeldrain\.[a-z]+/(?:u|api/file|l)/([a-zA-Z0-9_-]+)""", RegexOption.IGNORE_CASE)
                            .find(fullHref)?.groupValues?.getOrNull(1)
                        if (!fileId.isNullOrBlank()) {
                            pushMediaLink(
                                btnText.ifBlank { "[PixelServer]" },
                                "https://pixeldrain.com/api/file/$fileId?download",
                                "https://pixeldrain.com/",
                                false
                            )
                        }
                        loadExtractor(fullHref, hostUrl, subtitleCallback) { extLink ->
                            if (!isWebpageNotMedia(extLink.url) && emittedUrls.add(extLink.url)) {
                                callback.invoke(extLink)
                            }
                        }
                    }
                }

                lower.contains("fuckingfast.net") -> {
                    if (handledMirrors.add(fullHref)) {
                        loadExtractor(fullHref, hostUrl, subtitleCallback) { extLink ->
                            if (!isWebpageNotMedia(extLink.url) && emittedUrls.add(extLink.url)) {
                                callback.invoke(extLink)
                            }
                        }
                    }
                }
            }
        }

        val lMatch = Regex("""L\s*=\s*\[(.*?)]""", setOf(RegexOption.DOT_MATCHES_ALL)).find(html)
        val arrayBody = lMatch?.groupValues?.getOrNull(1).orEmpty()
        if (arrayBody.isNotBlank()) {
            Regex("""https?://[^\s"']+r2\.cloudflarestorage\.com[^\s"']*""")
                .findAll(arrayBody)
                .map { it.value.trim() }
                .distinct()
                .forEachIndexed { idx, r2Url ->
                    pushMediaLink("[T3 Mirror ${idx + 1}]", r2Url, hostUrl, false)
                }
        }
    }

    private fun isWebpageNotMedia(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/drive/") ||
            lower.contains("thedailysamachar.in") ||
            lower.contains("hdmovieworld.pro")
    }

    private fun isAdOrBlockedHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("directyp.org") ||
            lower.contains("hai8g.com") ||
            lower.contains("aarems.org") ||
            lower.contains("llvpn.com") ||
            lower.contains("t.me/") ||
            lower.contains("telegram")
    }

    private fun resolveUrl(rawUrl: String, baseUrl: String): String {
        val trimmed = rawUrl.trim()
        return when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> {
                val origin = Regex("""^(https?://[^/]+)""").find(baseUrl)?.groupValues?.getOrNull(1)
                    ?: mainUrl
                "$origin/${trimmed.trimStart('/')}"
            }
        }
    }

    private fun decodeBase64ParamU(url: String): String? {
        return try {
            val query = URI(url).rawQuery ?: return null
            val encodedPart = query.split("&")
                .firstOrNull { it.startsWith("u=", ignoreCase = true) }
                ?.substringAfter("=")
                ?: return null
            val decodedParam = URLDecoder.decode(encodedPart, "UTF-8")
            val bytes = Base64.decode(decodedParam, Base64.DEFAULT)
            val decodedStr = String(bytes, Charsets.UTF_8).trim()
            if (decodedStr.startsWith("http", true)) decodedStr else null
        } catch (_: Exception) {
            null
        }
    }

    private fun unescapeUrl(input: String): String {
        return input.replace("\\u0026", "&").replace("&amp;", "&")
    }

    private fun detectQuality(text: String): Int = when {
        text.contains("2160", true) || text.contains("4k", true) -> Qualities.P2160.value
        text.contains("1080", true) -> Qualities.P1080.value
        text.contains("720", true) -> Qualities.P720.value
        text.contains("480", true) -> Qualities.P480.value
        text.contains("360", true) -> Qualities.P360.value
        else -> Qualities.Unknown.value
    }
}

