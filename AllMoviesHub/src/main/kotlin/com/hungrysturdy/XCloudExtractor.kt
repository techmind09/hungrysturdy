package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

open class XCloudExtractor : ExtractorApi() {
    override var name = "xCloud"
    override var mainUrl = "https://xcloud1.space"
    override val requiresReferer = false

    private fun resolveUrl(base: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (trimmed.startsWith("//")) return "https:$trimmed"
        val cleanBase = base.trimEnd('/')
        return if (trimmed.startsWith("/")) "$cleanBase$trimmed" else "$cleanBase/$trimmed"
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val currentUrl = resolveUrl(mainUrl, url)
        val doc = app.get(currentUrl, referer = referer ?: mainUrl).document

        val tokenHref = doc.selectFirst(
            "div.vd a[href*='xcloud1.sbs'], div.vd a:contains(Generate Direct Download Link)"
        )?.attr("href")?.trim()

        val tokenLink = tokenHref
            ?.takeIf { it.isNotBlank() }
            ?.let { resolveUrl(currentUrl, it) }

        val targetDoc = if (tokenLink != null) {
            app.get(tokenLink, referer = currentUrl).document
        } else {
            doc
        }

        val baseForRedirects = tokenLink ?: currentUrl
        val redirectAnchors = targetDoc.select("a[href*='/redirect/']")
        if (redirectAnchors.isEmpty()) return

        redirectAnchors.amap { el ->
            val rawHref = el.attr("href").trim()
            if (rawHref.isBlank()) return@amap

            val redirectUrl = resolveUrl(baseForRedirects, rawHref)
            val buttonLabel = el.text().trim().ifBlank { "xCloud" }

            val resolved = runCatching {
                app.get(redirectUrl, referer = baseForRedirects, allowRedirects = false)
            }.getOrNull()

            val location = resolved?.headers?.get("location")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { resolveUrl(redirectUrl, it) }

            when {
                location != null && location.contains("gofile", ignoreCase = true) -> {
                    loadExtractor(location, baseForRedirects, subtitleCallback, callback)
                }
                location != null && (
                    location.contains(".mp4", true) ||
                        location.contains(".mkv", true) ||
                        location.contains("video", true)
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
                else -> {
                    val collected = mutableListOf<ExtractorLink>()
                    loadExtractor(location ?: redirectUrl, baseForRedirects, subtitleCallback) { link ->
                        collected.add(link)
                    }
                    for (link in collected) {
                        callback(
                            newExtractorLink(
                                source = link.source,
                                name = "${link.name} • $buttonLabel",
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
        }
    }
}

class XCloudSbsExtractor : XCloudExtractor() {
    override var name = "xCloud SBS"
    override var mainUrl = "https://xcloud1.sbs"
}

