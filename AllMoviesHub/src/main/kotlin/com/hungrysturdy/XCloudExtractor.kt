package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

open class XCloudExtractor : ExtractorApi() {
    override var name = "xCloud"
    override var mainUrl = "https://xcloud1.space"
    override val requiresReferer = false

    private fun normalizeUrl(url: String): String =
        url.trim().replace(Regex("(?<!:)//+"), "/")

    private fun resolveUrl(base: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return normalizeUrl(trimmed)
        if (trimmed.startsWith("//")) return normalizeUrl("https:$trimmed")
        val origin = runCatching {
            val uri = java.net.URI(base)
            if (!uri.host.isNullOrBlank()) "${uri.scheme ?: "https"}://${uri.host}" else mainUrl
        }.getOrDefault(mainUrl).trimEnd('/')
        return normalizeUrl(if (trimmed.startsWith("/")) "$origin$trimmed" else "$origin/$trimmed")
    }

    private fun isPlayableOrHost(url: String): Boolean {
        val u = url.lowercase()
        return u.contains(".mp4") ||
            u.contains(".mkv") ||
            u.contains(".webm") ||
            u.contains(".m3u8") ||
            u.contains("workers.dev") ||
            u.contains("r2.dev") ||
            u.contains("googleusercontent.com") ||
            u.contains("gofile") ||
            u.contains("pixeldrain") ||
            u.contains("1fichier")
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val currentUrl = resolveUrl(mainUrl, url)
        val res = runCatching { app.get(currentUrl, referer = referer ?: mainUrl, timeout = 25) }.getOrNull() ?: return
        val doc = res.document

        // Step 1: xcloud1.space -> xcloud1.sbs token link
        val tokenHref = doc.selectFirst(
            "div.vd a[href*='xcloud1.sbs'], div.vd a:contains(Generate Direct Download Link)"
        )?.attr("href")?.trim()

        val tokenLink = tokenHref
            ?.takeIf { it.isNotBlank() }
            ?.let { resolveUrl(currentUrl, it) }

        val targetDoc = if (tokenLink != null) {
            runCatching { app.get(tokenLink, referer = currentUrl, timeout = 25).document }.getOrNull() ?: doc
        } else {
            doc
        }

        val baseForRedirects = tokenLink ?: currentUrl

        // Step 2: Direct worker / stream / host links already on page
        targetDoc.select("a[href*='workers.dev'], a[href*='gofile.io'], a[href*='1fichier.com'], a[href*='/stream_']")
            .mapNotNull { el ->
                val raw = el.attr("link").ifBlank { el.attr("href") }.trim()
                if (raw.isBlank()) return@mapNotNull null
                val full = resolveUrl(baseForRedirects, raw)
                val label = el.text().trim().ifBlank { "xCloud" }
                label to full
            }
            .distinctBy { it.second }
            .amap { (label, target) ->
                runCatching {
                    when {
                        target.contains("workers.dev", true) || target.contains(".mkv", true) || target.contains(".mp4", true) -> {
                            callback(
                                newExtractorLink(
                                    source = name,
                                    name = "$name • $label",
                                    url = target,
                                    type = ExtractorLinkType.VIDEO
                                ) {
                                    this.referer = baseForRedirects
                                    this.quality = Qualities.P1080.value
                                }
                            )
                        }
                        else -> emitDelegated(target, baseForRedirects, label, subtitleCallback, callback)
                    }
                }
            }

        // Step 3: /redirect/... buttons (Odin, GoFile, cloud2/20GBPS, 10GBPS - ZIP, dl3/15GBPS)
        val redirectAnchors = targetDoc.select("a[href*='/redirect/']")
        if (redirectAnchors.isEmpty()) return

        redirectAnchors.amap { el ->
            val rawHref = el.attr("href").trim()
            if (rawHref.isBlank()) return@amap

            val redirectUrl = resolveUrl(baseForRedirects, rawHref)
            val buttonLabel = el.text().trim().ifBlank { "xCloud" }

            val resolved = runCatching {
                app.get(redirectUrl, referer = baseForRedirects, allowRedirects = false, timeout = 20)
            }.getOrNull()

            val location = resolved?.headers?.get("location")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { resolveUrl(redirectUrl, it) }

            runCatching {
                when {
                    location != null && (
                        location.contains(".mp4", true) ||
                            location.contains(".mkv", true) ||
                            location.contains(".webm", true) ||
                            location.contains("workers.dev", true) ||
                            location.contains("r2.dev", true)
                    ) -> {
                        callback(
                            newExtractorLink(
                                source = name,
                                name = "$name • $buttonLabel",
                                url = location,
                                type = ExtractorLinkType.VIDEO
                            ) {
                                this.referer = baseForRedirects
                                this.quality = Qualities.Unknown.value
                            }
                        )
                    }
                    location != null && location.contains(".m3u8", true) -> {
                        callback(
                            newExtractorLink(
                                source = name,
                                name = "$name • $buttonLabel",
                                url = location,
                                type = ExtractorLinkType.M3U8
                            ) {
                                this.referer = baseForRedirects
                                this.quality = Qualities.Unknown.value
                            }
                        )
                    }
                    location != null && isPlayableOrHost(location) -> {
                        emitDelegated(location, baseForRedirects, buttonLabel, subtitleCallback, callback)
                    }
                    else -> {
                        // Follow one hop if redirect page embeds a direct/gofile/worker URL
                        val bodyDoc = runCatching { app.get(location ?: redirectUrl, referer = baseForRedirects, timeout = 20).document }.getOrNull()
                        val embedded = bodyDoc?.select("a[href]")
                            ?.map { resolveUrl(baseForRedirects, it.attr("href")) }
                            ?.firstOrNull { isPlayableOrHost(it) }

                        if (embedded != null) {
                            emitDelegated(embedded, baseForRedirects, buttonLabel, subtitleCallback, callback)
                        }
                    }
                }
            }
        }
    }

    private suspend fun emitDelegated(
        targetUrl: String,
        referer: String,
        label: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (targetUrl.contains("gamovideo", true)) return
        val collected = mutableListOf<ExtractorLink>()
        runCatching {
            loadExtractor(targetUrl, referer, subtitleCallback) { collected.add(it) }
        }
        for (link in collected) {
            callback(
                newExtractorLink(
                    source = link.source,
                    name = "${link.name} • $label",
                    url = link.url,
                    type = link.type
                ) {
                    this.referer = link.referer
                    this.quality = link.quality
                    this.headers = link.headers
                    this.extractorData = link.extractorData
                }
            )
        }
    }
}

class XCloudSbsExtractor : XCloudExtractor() {
    override var name = "xCloud SBS"
    override var mainUrl = "https://xcloud1.sbs"
}

