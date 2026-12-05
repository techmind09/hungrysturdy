package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*

class HDHubCloudExtractor : ExtractorApi() {
    override var name = "HubCloud"
    override var mainUrl = "https://hubcloud.mov"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = mainUrl).document
        val quality = getQualityFromName(referer ?: doc.title())
        val emittedUrls = mutableSetOf<String>()

        // 1. FSL Server (Cloudflare R2 / Direct)
        doc.selectFirst("a#fsl")?.attr("href")?.takeIf { it.startsWith("http") }?.let { fslUrl ->
            if (emittedUrls.add(fslUrl)) {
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
        }

        // 2. ZipDisk Server (Google Storage)
        doc.select("a[href*='storage.googleapis.com'], a.btn-danger")
            .firstOrNull { it.attr("href").startsWith("http") }
            ?.attr("href")
            ?.let { zipUrl ->
                if (emittedUrls.add(zipUrl)) {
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
            }

        // 3. Other Servers / Direct & Mirror Buttons (PixelDrain, Direct, etc.)
        doc.select("a.btn-success, a.btn-primary, a.btn-info, a.btn-warning").forEach { btn ->
            val href = btn.attr("href")
            val text = btn.text().trim().ifBlank { "Server" }
            if (href.startsWith("http") &&
                !href.contains("t.me", ignoreCase = true) &&
                !href.contains("google.com/search", ignoreCase = true) &&
                btn.id() != "fsl" &&
                emittedUrls.add(href)
            ) {
                callback.invoke(
                    newExtractorLink(
                        source = "$name [$text]",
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
    override var name = "HubDrive"
    override var mainUrl = "https://hubdrive.blog"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = mainUrl).document

        val hubCloudLink = doc.select("a[href*='hubcloud']").attr("href")
        if (hubCloudLink.startsWith("http")) {
            HDHubCloudExtractor().getUrl(hubCloudLink, referer, subtitleCallback, callback)
            return
        }

        val quality = getQualityFromName(referer ?: doc.title())
        val emittedUrls = mutableSetOf<String>()

        doc.select("a.btn-success, a.btn-primary, a.btn-danger, a.btn-info, a#dl").forEach { btn ->
            val href = btn.attr("href")
            val text = btn.text().trim().ifBlank { "Direct" }
            if (href.startsWith("http") &&
                !href.contains("hubdrive.blog/page/", ignoreCase = true) &&
                !href.contains("t.me", ignoreCase = true) &&
                emittedUrls.add(href)
            ) {
                callback.invoke(
                    newExtractorLink(
                        source = "$name [$text]",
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

