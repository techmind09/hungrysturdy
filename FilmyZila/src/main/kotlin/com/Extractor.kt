package com.hungrysturdy

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.net.URI
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import org.jsoup.nodes.Document

class FilesDlExtractor(
    private val cfClearance: String? = null,
    private val customUserAgent: String? = null
) : ExtractorApi() {

    override var name = "FilesDL"
    override var mainUrl = "https://files-dl.in"
    override val requiresReferer = true

    private val defaultUserAgent =
        "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val defaultHeaders: Map<String, String>
        get() = buildMap {
            put("User-Agent", customUserAgent?.takeIf { it.isNotBlank() } ?: defaultUserAgent)
            put("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            put("Accept-Language", "en-US,en;q=0.9,hi;q=0.8")
            put("Sec-Fetch-Dest", "document")
            put("Sec-Fetch-Mode", "navigate")
            put("Sec-Fetch-Site", "cross-site")
            cfClearance?.takeIf { it.isNotBlank() }?.let {
                put("Cookie", "cf_clearance=$it")
            }
        }

    private fun resolveAgainst(base: String, raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        return runCatching {
            val baseUri = URI(if (base.startsWith("http")) base else "https://$base")
            baseUri.resolve(trimmed).toString()
        }.getOrNull()
    }

    private fun isCloudflareChallenge(doc: Document): Boolean {
        val text = doc.text().lowercase()
        val html = doc.html().lowercase()
        return "just a moment" in text ||
                "performing security verification" in text ||
                "cf-turnstile" in html ||
                "challenges.cloudflare.com" in html
    }

    private fun isBlocked(statusCode: Int, doc: Document): Boolean {
        if (statusCode == 403 || statusCode == 503) return true
        val html = doc.html().lowercase()
        return isCloudflareChallenge(doc) ||
                "__cf_chl_tk" in html ||
                "/cdn-cgi/challenge-platform" in html
    }

    private fun isDecoyOrBlob(url: String): Boolean {
        val lower = url.lowercase()
        return ".bin" in lower || "r2.cloudflarestorage.com" in lower
    }

    private fun isDirectVideo(url: String): Boolean {
        if (isDecoyOrBlob(url)) return false
        val lower = url.lowercase()
        return lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".m3u8") ||
                ".mp4?" in lower || ".mkv?" in lower || ".m3u8?" in lower
    }

    private fun parseQuality(label: String): Int = when {
        "2160p" in label || "4k" in label.lowercase() -> Qualities.P2160.value
        "1080p" in label || "uhq" in label.lowercase() -> Qualities.P1080.value
        "720p" in label -> Qualities.P720.value
        "480p" in label -> Qualities.P480.value
        "360p" in label -> Qualities.P360.value
        else -> Qualities.Unknown.value
    }

    private fun hostPriority(label: String): Int {
        val lower = label.lowercase()
        return when {
            "hubcloud" in lower -> 0
            "pixeldrain" in lower -> 1
            "gofile" in lower -> 2
            "drive" in lower && "drivenext" !in lower -> 3
            "drivenext" in lower -> 4
            "cloud direct" in lower || "download direct" in lower -> 5
            "10 g speed" in lower || "fast" in lower -> 6
            else -> 7
        }
    }

    private suspend fun collectCandidatesFromFilesDl(
        filesDlUrl: String,
        referer: String,
        visited: MutableSet<String>,
        out: MutableList<Triple<String, String, Boolean>>
    ) {
        if (!visited.add(filesDlUrl)) return

        val response = runCatching {
            app.get(filesDlUrl, headers = defaultHeaders, referer = referer)
        }.getOrNull() ?: return

        val doc = response.document
        if (isBlocked(response.code, doc)) return

        val base = response.url.ifBlank { filesDlUrl }
        val fileTitle = doc.selectFirst("h1.file-title, .file-title, h1")?.text()?.trim().orEmpty()
        var foundButtons = false

        // Current FilesDL layout: div.buttons > a.dl-button
        doc.select("div.buttons a.dl-button[href], a[href*='/l.php'], a[href*='/l.p']").forEach { a ->
            val labelText = a.text().trim().replace(Regex("\\s+"), " ")
            val lowerLabel = labelText.lowercase()

            // Skip login / telegram / gdflix login walls
            if ("login to download" in lowerLabel || "gdflix" in lowerLabel || "telegram" in lowerLabel) {
                return@forEach
            }

            val resolved = resolveAgainst(base, a.attr("href")) ?: return@forEach
            if (isDecoyOrBlob(resolved)) return@forEach

            val isAttachment = a.attr("target").equals("filesdlAttachment", ignoreCase = true) ||
                    a.hasClass("download-direct")
            val label = if (labelText.isNotBlank()) labelText else name
            out.add(Triple("$label ($fileTitle)".trim(), resolved, isAttachment))
            foundButtons = true
        }

        if (!foundButtons) {
            doc.selectFirst("a.download[href], a.same-tab[href], a.download-direct[href]")
                ?.attr("href")
                ?.let { resolveAgainst(base, it) }
                ?.takeIf { !isDecoyOrBlob(it) }
                ?.let { out.add(Triple(name, it, false)) }
        }
    }

    private fun withDlToken(url: String): String {
        val sep = if ('?' in url) '&' else '?'
        val token = System.currentTimeMillis().toString(36) + (1000..9999).random()
        return "\( url \){sep}dl_token=$token"
    }

    private suspend fun resolveCandidate(
        label: String,
        candidateUrl: String,
        isAttachment: Boolean,
        referer: String,
        collected: MutableList<ExtractorLink>
    ) {
        if (isDecoyOrBlob(candidateUrl)) return

        if (isDirectVideo(candidateUrl)) {
            val isM3u8 = ".m3u8" in candidateUrl.lowercase()
            collected.add(
                newExtractorLink(
                    source = name,
                    name = "$name - $label",
                    url = candidateUrl,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = referer
                    this.quality = parseQuality(label)
                }
            )
            return
        }

        val lower = candidateUrl.lowercase()
        if ("/l.php" in lower || "/l.p" in lower || "files-dl" in lower || "filesdl" in lower) {
            val requestUrl = if (isAttachment && "dl_token=" !in lower) {
                withDlToken(candidateUrl)
            } else {
                candidateUrl
            }

            val headers = defaultHeaders.toMutableMap().apply {
                put("Sec-Fetch-Dest", if (isAttachment) "iframe" else "document")
                put("Sec-Fetch-Mode", if (isAttachment) "navigate" else "cors")
                put("Sec-Fetch-Site", "same-origin")
            }

            val resp = runCatching {
                app.get(requestUrl, headers = headers, referer = referer, allowRedirects = false)
            }.getOrNull()

            val location = resp?.headers?.get("location")?.let { resolveAgainst(requestUrl, it) }
            if (!location.isNullOrBlank()) {
                if (isDecoyOrBlob(location)) return
                if (isDirectVideo(location)) {
                    val isM3u8 = ".m3u8" in location.lowercase()
                    collected.add(
                        newExtractorLink(
                            source = name,
                            name = "$name - $label",
                            url = location,
                            type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = requestUrl
                            this.quality = parseQuality(label)
                        }
                    )
                    return
                }
                loadExtractor(location, requestUrl, {}) { link ->
                    if (!isDecoyOrBlob(link.url)) collected.add(link)
                }
                return
            }
        }

        // Fallback – let Cloudstream’s extractor system try
        loadExtractor(candidateUrl, referer, {}) { link ->
            if (!isDecoyOrBlob(link.url)) collected.add(link)
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val ref = referer ?: mainUrl
        val visited = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        val targets = Collections.synchronizedList(mutableListOf<Triple<String, String, Boolean>>())

        val lower = url.lowercase()

        when {
            ("/cloud/" in lower || "/l.php" in lower || "/l.p" in lower) &&
                    ("files-dl" in lower || "filesdl" in lower || "afilmyzila" in lower) -> {
                if ("/l.php" in lower || "/l.p" in lower) {
                    targets.add(Triple(name, url, false))
                } else {
                    // First hit the intermediate /cloud/ page which often contains the real files-dl link
                    collectCandidatesFromFilesDl(url, ref, visited, targets)
                }
            }
            "/cloud/" in lower -> {
                val resp = runCatching {
                    app.get(url, headers = defaultHeaders, referer = ref)
                }.getOrNull()
                val doc = resp?.document
                if (doc != null && !isBlocked(resp.code, doc)) {
                    val base = resp.url.ifBlank { url }
                    val dlHref = doc.selectFirst(
                        "a.download[href], a.same-tab[href], div.download-area a[href], a.dl-button[href]"
                    )?.attr("href")?.let { resolveAgainst(base, it) }

                    if (!dlHref.isNullOrBlank() && !isDecoyOrBlob(dlHref)) {
                        collectCandidatesFromFilesDl(dlHref, url, visited, targets)
                    } else {
                        targets.add(Triple(name, url, false))
                    }
                } else {
                    targets.add(Triple(name, url, false))
                }
            }
            else -> {
                targets.add(Triple(name, url, false))
            }
        }

        val orderedTargets = targets.distinctBy { it.second }
            .sortedBy { hostPriority(it.first) }

        val collected = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        orderedTargets.forEach { (label, target, isAttachment) ->
            runCatching { resolveCandidate(label, target, isAttachment, ref, collected) }
        }

        collected.distinctBy { it.url }
            .filterNot { isDecoyOrBlob(it.url) }
            .forEach { callback(it) }
    }
}
