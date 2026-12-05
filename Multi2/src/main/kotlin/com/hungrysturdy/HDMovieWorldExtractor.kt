package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

class HubCloudExtractor : ExtractorApi() {
    override val name = "HubCloud"
    override val mainUrl = "https://hubcloud.mov"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = mainUrl).document
        val quality = getQualityFromName(referer ?: doc.title())

        // 1. FSL Server (Cloudflare R2 / Direct)
        doc.selectFirst("a#fsl")?.attr("href")?.takeIf { it.startsWith("http") }?.let { fslUrl ->
            callback.invoke(
                newExtractorLink(
                    source = "$name [FSL Server]",
                    name = "$name [FSL] ${referer ?: ""}".trim(),
                    url = fslUrl
                ) {
                    this.quality = quality
                }
            )
        }

        // 2. ZipDisk Server (Google Storage)
        doc.select("a[href*='storage.googleapis.com'], a.btn-danger")
            .firstOrNull { it.attr("href").startsWith("http") }
            ?.attr("href")
            ?.let { zipUrl ->
                callback.invoke(
                    newExtractorLink(
                        source = "$name [ZipDisk]",
                        name = "$name [ZipDisk] ${referer ?: ""}".trim(),
                        url = zipUrl
                    ) {
                        this.quality = quality
                    }
                )
            }

        // 3. Fallback: Any other direct download buttons (PixelDrain, Direct, etc.)
        doc.select("a.btn-success, a.btn-primary, a.btn-info").forEach { btn ->
            val href = btn.attr("href")
            val text = btn.text().trim()
            if (href.startsWith("http") &&
                !href.contains("t.me") &&
                !href.contains("google.com/search") &&
                btn.id() != "fsl"
            ) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name [$text] ${referer ?: ""}".trim(),
                        url = href
                    ) {
                        this.quality = quality
                    }
                )
            }
        }
    }
}

class HubDriveExtractor : ExtractorApi() {
    override val name = "HubDrive"
    override val mainUrl = "https://hubdrive.blog"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = mainUrl).document
        val quality = getQualityFromName(referer ?: doc.title())

        // HubDrive file page se HubCloud ya direct download link nikalo
        val hubCloudLink = doc.select("a[href*='hubcloud']").attr("href")
        if (hubCloudLink.startsWith("http")) {
            HubCloudExtractor().getUrl(hubCloudLink, referer, subtitleCallback, callback)
            return
        }

        // Direct download button fallback
        doc.select("a.btn-success, a.btn-primary, a#dl").forEach { btn ->
            val href = btn.attr("href")
            if (href.startsWith("http") && !href.contains("hubdrive.blog/page/")) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name ${referer ?: ""}".trim(),
                        url = href
                    ) {
                        this.quality = quality
                    }
                )
            }
        }
    }
}

