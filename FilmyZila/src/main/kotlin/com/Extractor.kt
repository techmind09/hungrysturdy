package com.hungrysturdy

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

class FilesDlExtractor : ExtractorApi() {
    override var name = "FilesDL"
    override var mainUrl = "https://files-dl.in"
    override val requiresReferer = true

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9,hi;q=0.8"
    )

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
        return "just a moment" in text ||
            "performing security verification" in text ||
            "cf-turnstile" in doc.html()
    }

    private fun isDirectVideo(url: String): Boolean {
        val lower = url.lowercase()
        return lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".m3u8")
    }

    private suspend fun collectCandidatesFromFilesDl(
        filesDlUrl: String,
        referer: String,
        visited: MutableSet<String>,
        out: MutableList<Pair<String, String>>
    ) {
        if (!visited.add(filesDlUrl)) return
        val response = runCatching {
            app.get(filesDlUrl, headers = defaultHeaders, referer = referer)
        }.getOrNull() ?: return

        val doc = response.document
        if (isCloudflareChallenge(doc)) return

        val base = response.url.ifBlank { filesDlUrl }
        var foundButtons = false

        doc.select("div.buttons a.dl-button[href], a[href*='/l.php']").forEach { a ->
            val resolved = resolveAgainst(base, a.attr("href")) ?: return@forEach
            val label = a.text().trim().replace(Regex("\\s+"), " ").ifBlank { name }
            out.add(label to resolved)
            foundButtons = true
        }

        if (!foundButtons) {
            doc.selectFirst("a.download[href], a.same-tab[href]")
                ?.attr("href")
                ?.let { resolveAgainst(base, it) }
                ?.let { out.add(name to it) }
        }
    }

    private suspend fun resolveCandidate(
        label: String,
        candidateUrl: String,
        referer: String,
        collected: MutableList<ExtractorLink>
    ) {
        if (isDirectVideo(candidateUrl)) {
            val isM3u8 = candidateUrl.lowercase().endsWith(".m3u8")
            collected.add(
                newExtractorLink(
                    source = name,
                    name = "$name - $label",
                    url = candidateUrl,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = referer
                    this.quality = Qualities.Unknown.value
                }
            )
            return
        }

        val lower = candidateUrl.lowercase()
        if ("/l.php" in lower || "files-dl" in lower || "filesdl" in lower) {
            val resp = runCatching {
                app.get(candidateUrl, headers = defaultHeaders, referer = referer, allowRedirects = false)
            }.getOrNull()

            val location = resp?.headers?.get("location")?.let { resolveAgainst(candidateUrl, it) }
            if (!location.isNullOrBlank()) {
                if (isDirectVideo(location)) {
                    val isM3u8 = location.lowercase().endsWith(".m3u8")
                    collected.add(
                        newExtractorLink(
                            source = name,
                            name = "$name - $label",
                            url = location,
                            type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = candidateUrl
                            this.quality = Qualities.Unknown.value
                        }
                    )
                    return
                }
                loadExtractor(location, candidateUrl, {}) { collected.add(it) }
                return
            }
        }

        loadExtractor(candidateUrl, referer, {}) { collected.add(it) }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (com.lagradost.cloudstream3.SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val ref = referer ?: mainUrl
        val visited = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        val targets = Collections.synchronizedList(mutableListOf<Pair<String, String>>())

        val lower = url.lowercase()
        if ("/cloud/" in lower && ("files-dl" in lower || "filesdl" in lower)) {
            collectCandidatesFromFilesDl(url, ref, visited, targets)
        } else if ("/cloud/" in lower) {
            val resp = runCatching { app.get(url, headers = defaultHeaders, referer = ref) }.getOrNull()
            val doc = resp?.document
            if (doc != null && !isCloudflareChallenge(doc)) {
                val base = resp.url.ifBlank { url }
                val dlHref = doc.selectFirst("a.download[href], a.same-tab[href], div.download-area a[href]")
                    ?.attr("href")
                    ?.let { resolveAgainst(base, it) }
                if (!dlHref.isNullOrBlank()) {
                    collectCandidatesFromFilesDl(dlHref, url, visited, targets)
                } else {
                    targets.add(name to url)
                }
            } else {
                targets.add(name to url)
            }
        } else {
            targets.add(name to url)
        }

        val collected = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        targets.distinctBy { it.second }.forEach { (label, target) ->
            runCatching { resolveCandidate(label, target, ref, collected) }
        }

        collected.distinctBy { it.url }.forEach { callback(it) }
    }
}
