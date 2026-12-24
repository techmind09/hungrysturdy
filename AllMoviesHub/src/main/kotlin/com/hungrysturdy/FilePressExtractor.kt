package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URI

open class FilePressExtractor : ExtractorApi() {
    override var name = "FilePress"
    override var mainUrl = "https://filepress.org"
    override val requiresReferer = false

    private val methodLabels = mapOf(
        "cloudR2Downlaod" to "Cloud R2",
        "dotFlixDownlaod" to "Instant / DotFlix",
        "gpixelFastDownload" to "Fast Download",
        "publicUserDownlaod" to "Google Download",
        "telegramDownload" to "Telegram"
    )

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

        val title = doc.selectFirst("h1")?.text()?.trim().orEmpty()
        val quality = extractQualityFromText(title)

        val directCandidates = linkedSetOf<String>()
        Regex("""https?://[^\s"'<>()]+(?:\.(?:mp4|mkv|webm|m3u8)|/dl/|/download/|/cloud/)[^\s"'<>()]*""")
            .findAll(html)
            .forEach { directCandidates.add(it.value.replace("\\/", "/")) }

        val methodRows = doc.select("[data-method-row]")
            .mapNotNull { it.attr("data-method-row").trim().takeIf(String::isNotEmpty) }
            .distinct()

        val fileId = runCatching {
            URI(pageUrl).path.trim('/').substringAfterLast('/').takeIf { it.isNotBlank() }
        }.getOrNull()

        val apiBase = if (html.contains("api.filebee.xyz", ignoreCase = true)) {
            "https://api.filebee.xyz"
        } else {
            null
        }

        if (apiBase != null && fileId != null) {
            methodRows.amap { method ->
                val label = methodLabels[method] ?: method
                val endpoints = listOf(
                    "$apiBase/file/$fileId/$method",
                    "$apiBase/api/file/$fileId/$method",
                    "$apiBase/download/$fileId"
                )
                for (ep in endpoints) {
                    val res = runCatching {
                        app.post(
                            ep,
                            referer = pageUrl,
                            headers = mapOf(
                                "Origin" to runCatching {
                                    URI(pageUrl).let { "${it.scheme}://${it.host}" }
                                }.getOrDefault(mainUrl),
                                "Accept" to "application/json, text/plain, */*"
                            )
                        )
                    }.getOrNull() ?: continue

                    val body = res.text
                    Regex("""https?://[^\s"'<>\\]+""")
                        .findAll(body)
                        .map { it.value.replace("\\/", "/") }
                        .filter { candidate ->
                            candidate.contains(".mp4", true) ||
                                candidate.contains(".mkv", true) ||
                                candidate.contains(".m3u8", true) ||
                                candidate.contains("workers.dev", true) ||
                                candidate.contains("r2", true)
                        }
                        .forEach { streamUrl ->
                            emitLink(label, streamUrl, pageUrl, quality, callback)
                        }
                }
            }
        }

        directCandidates.toList().amap { candidate ->
            when {
                candidate.contains("gdflix", true) ->
                    GDFlixExtractor().getUrl(candidate, pageUrl, subtitleCallback, callback)
                candidate.contains("gofile", true) ->
                    loadExtractor(candidate, pageUrl, subtitleCallback, callback)
                candidate.contains(".mp4", true) || candidate.contains(".mkv", true) || candidate.contains(".m3u8", true) ->
                    emitLink("Direct", candidate, pageUrl, quality, callback)
                else ->
                    loadExtractor(candidate, pageUrl, subtitleCallback, callback)
            }
        }
    }

    private suspend fun emitLink(
        label: String,
        url: String,
        referer: String,
        quality: Int,
        callback: (ExtractorLink) -> Unit
    ) {
        val isHls = url.contains(".m3u8", ignoreCase = true)
        callback(
            newExtractorLink(
                source = name,
                name = "$name • $label",
                url = url,
                type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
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

