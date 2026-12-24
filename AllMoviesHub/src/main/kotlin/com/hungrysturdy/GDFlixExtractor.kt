package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URI

open class GDFlixExtractor : ExtractorApi() {
    override var name = "GDFlix"
    override var mainUrl = "https://new12.gdflix.io"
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
        val pageUrl = resolveUrl(mainUrl, url)
        val response = app.get(pageUrl, referer = referer ?: mainUrl)
        val doc = response.document
        val html = response.text

        val host = runCatching { URI(pageUrl).host }.getOrNull() ?: "new12.gdflix.io"
        val origin = "https://$host"
        val quality = extractQualityFromText(doc.select("li.list-group-item").text() + " " + doc.title())

        doc.select("a[href*='workers.dev'], a[href*='/dl/'], a[href*='.mkv'], a[href*='.mp4']")
            .mapNotNull { it.attr("href").trim().takeIf(String::isNotEmpty) }
            .distinct()
            .amap { directUrl ->
                emitVideo(
                    label = "Direct Server",
                    url = resolveUrl(pageUrl, directUrl),
                    referer = pageUrl,
                    quality = quality,
                    callback = callback
                )
            }

        doc.select("a[href*='/cloud/']")
            .mapNotNull { it.attr("href").trim().takeIf(String::isNotEmpty) }
            .distinct()
            .amap { cloudHref ->
                val cloudUrl = resolveUrl(pageUrl, cloudHref)
                val cloudRes = runCatching { app.get(cloudUrl, referer = pageUrl) }.getOrNull() ?: return@amap
                val cloudDoc = cloudRes.document
                val cloudLinks = cloudDoc.select("a[href]")
                    .map { it.attr("href").trim() }
                    .filter { href ->
                        href.contains(".mp4", true) ||
                            href.contains(".mkv", true) ||
                            href.contains("workers.dev", true) ||
                            href.contains("pixeldrain", true) ||
                            href.contains("gofile", true)
                    }
                    .distinct()

                if (cloudLinks.isEmpty()) {
                    loadExtractor(cloudUrl, pageUrl, subtitleCallback, callback)
                } else {
                    cloudLinks.forEach { href ->
                        val resolved = resolveUrl(cloudUrl, href)
                        if (resolved.contains("gofile", true)) {
                            loadExtractor(resolved, cloudUrl, subtitleCallback, callback)
                        } else {
                            emitVideo("Cloud", resolved, cloudUrl, quality, callback)
                        }
                    }
                }
            }

        doc.select("a[href*='/mirror/'], a[href*='gofile']")
            .mapNotNull { it.attr("href").trim().takeIf(String::isNotEmpty) }
            .distinct()
            .amap { mirrorHref ->
                loadExtractor(resolveUrl(pageUrl, mirrorHref), pageUrl, subtitleCallback, callback)
            }

        val key = Regex("""formData\.append\("key",\s*"([^"]+)"\)""")
            .find(html)?.groupValues?.getOrNull(1)

        if (!key.isNullOrBlank()) {
            val path = runCatching { URI(pageUrl).path }.getOrNull() ?: return
            val actions = listOf(
                "original" to path,
                "direct" to path,
                "instant" to path.replace("file", "mfile"),
                "telegram" to path
            )

            actions.amap { (action, targetPath) ->
                val postUrl = "$origin$targetPath"
                val res = runCatching {
                    app.post(
                        postUrl,
                        data = mapOf(
                            "action" to action,
                            "key" to key,
                            "action_token" to ""
                        ),
                        headers = mapOf(
                            "x-token" to host,
                            "Origin" to origin,
                            "Referer" to pageUrl
                        )
                    )
                }.getOrNull() ?: return@amap

                val text = res.text
                Regex("""https?://[^\s"'<>\\]+""")
                    .findAll(text)
                    .map { it.value.replace("\\/", "/") }
                    .filter { candidate ->
                        candidate.contains(".mp4", true) ||
                            candidate.contains(".mkv", true) ||
                            candidate.contains("gofile", true) ||
                            candidate.contains("workers.dev", true)
                    }
                    .distinct()
                    .forEach { candidate ->
                        if (candidate.contains("gofile", true)) {
                            loadExtractor(candidate, pageUrl, subtitleCallback, callback)
                        } else {
                            emitVideo("POST • $action", candidate, pageUrl, quality, callback)
                        }
                    }
            }
        }
    }

    private suspend fun emitVideo(
        label: String,
        url: String,
        referer: String,
        quality: Int,
        callback: (ExtractorLink) -> Unit
    ) {
        callback(
            newExtractorLink(
                source = name,
                name = "$name • $label",
                url = url,
                type = ExtractorLinkType.VIDEO
            ) {
                this.referer = referer
                this.quality = quality
            }
        )
    }

    private fun extractQualityFromText(text: String): Int = when {
        text.contains("2160", true) || text.contains("4K", true) -> Qualities.P2160.value
        text.contains("1080", true) -> Qualities.P1080.value
        text.contains("720", true) -> Qualities.P720.value
        text.contains("480", true) -> Qualities.P480.value
        else -> Qualities.Unknown.value
    }
}

