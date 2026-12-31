package com.hungrysturdy

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.*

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
            url.contains("reqinstant.", ignoreCase = true) ||
                url.contains("dlinstant.", ignoreCase = true) -> {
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
        val doc = runCatching { app.get(viewUrl).document }.getOrNull() ?: return
        val fileName = doc.selectFirst("div.file-icon-name")?.text()?.trim().orEmpty()
        val quality = extractQuality(fileName)

        doc.select("a.premium-btn").amap { btn ->
            val href = btn.absUrl("href").ifBlank { btn.attr("href").trim() }
            if (href.isBlank() || href == "#") return@amap

            when {
                // 1. Watch Online (/watch/)
                href.contains("/watch/", ignoreCase = true) -> {
                    extractWatch(href, callback, quality)
                }
                // 2. Turbo Download (R2) - Direct stream/download URL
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
                // 3. Instant Download (10 Gbps)
                href.contains("reqinstant.", ignoreCase = true) ||
                    href.contains("dlinstant.", ignoreCase = true) -> {
                    DlInstantExtractor().getUrl(href, viewUrl, subtitleCallback, callback)
                }
                // 4. Nested /view/ link (safety fallback)
                href.contains("multicloudlinks.com/view/", ignoreCase = true) -> {
                    if (href != viewUrl) extractView(href, subtitleCallback, callback)
                }
                // 5. Mirrors (GDFlix, HubCloud, Pixeldrain, etc.)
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
        val html = runCatching { app.get(watchUrl).text }.getOrNull() ?: return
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
        val res = runCatching { app.get(url, allowRedirects = true) }.getOrNull() ?: return
        val html = res.text
        val finalUrl = res.url
        val baseHost = Regex("""^(https?://[^/]+)""").find(finalUrl)?.groupValues?.get(1)
            ?: mainUrl

        val token = Regex(""""t"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1) ?: return
        val apiPath = Regex(""""api"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1) ?: "/api.php"
        val apiUrl = "$baseHost$apiPath?a=prepare&t=$token"

        val apiText = runCatching {
            app.get(apiUrl, referer = finalUrl).text
        }.getOrNull() ?: return

        val directUrl = Regex(""""url"\s*:\s*"([^"]+)"""").find(apiText)
            ?.groupValues?.get(1)
            ?.replace("\\/", "/")
            ?: return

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
    }
}

class ReqInstantExtractor : DlInstantExtractor() {
    override val name = "ReqInstant"
    override val mainUrl = "https://reqinstant.multicloudlinks.com"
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

