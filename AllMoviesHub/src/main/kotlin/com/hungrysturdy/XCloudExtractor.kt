package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

open class XCloudExtractor : ExtractorAPI() {
    override var name = "xCloud"
    override var mainUrl = "https://xcloud1.space"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val currentUrl = fixUrl(url)
        val doc = app.get(currentUrl, referer = referer ?: mainUrl).document

        // Step 1: If on xcloud1.space, follow the token link to xcloud1.sbs
        val tokenLink = doc.selectFirst("div.vd a[href*='xcloud1.sbs'], div.vd a:contains(Generate Direct Download Link)")
            ?.attr("href")
            ?.let { fixUrlNull(it) }

        val targetDoc = if (tokenLink != null) {
            app.get(tokenLink, referer = currentUrl).document
        } else {
            doc
        }

        val baseForRedirects = tokenLink ?: currentUrl

        // Step 2: Collect redirect buttons on the final xCloud page
        val redirectAnchors = targetDoc.select("a[href*='/redirect/']")
        if (redirectAnchors.isEmpty()) return

        redirectAnchors.amap { el ->
            val rawHref = el.attr("href").trim()
            if (rawHref.isBlank()) return@amap

            val redirectUrl = fixUrl(rawHref)
            val buttonLabel = el.text().trim().ifBlank { "xCloud" }

            // GoFile links can be delegated directly if the redirect resolves to gofile.io
            val resolved = runCatching {
                app.get(redirectUrl, referer = baseForRedirects, allowRedirects = false)
            }.getOrNull()

            val location = resolved?.headers?.get("location")?.let { fixUrl(it) }

            when {
                location != null && location.contains("gofile", ignoreCase = true) -> {
                    loadExtractor(location, baseForRedirects, subtitleCallback, callback)
                }
                location != null && (location.contains(".mp4", true) || location.contains(".mkv", true) || location.contains("video", true)) -> {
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
                    // Fallback: pass resolved location or redirect URL to generic/host extractor
                    loadExtractor(location ?: redirectUrl, baseForRedirects, subtitleCallback) { link ->
                        callback(link.copy(name = "${link.name} • $buttonLabel"))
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
