package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import java.net.URI

open class GDFlixExtractor : ExtractorApi() {
    override var name = "GDFlix"
    override var mainUrl = "https://new12.gdflix.io"
    override val requiresReferer = false

    private fun normalizeUrl(url: String): String =
        url.trim().replace(Regex("(?<!:)//+"), "/")

    private fun resolveUrl(base: String, raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return normalizeUrl(trimmed)
        if (trimmed.startsWith("//")) return normalizeUrl("https:$trimmed")
        val origin = runCatching {
            val uri = URI(base)
            if (!uri.host.isNullOrBlank()) "${uri.scheme ?: "https"}://${uri.host}" else mainUrl
        }.getOrDefault(mainUrl).trimEnd('/')
        return normalizeUrl(if (trimmed.startsWith("/")) "$origin$trimmed" else "$origin/$trimmed")
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val pageUrl = resolveUrl(mainUrl, url)
        val response = runCatching { app.get(pageUrl, referer = referer ?: mainUrl, timeout = 25) }.getOrNull() ?: return
        val doc = response.document
        val html = response.text

        val host = runCatching { URI(pageUrl).host }.getOrNull() ?: "new12.gdflix.io"
        val origin = "https://$host"
        val quality = extractQualityFromText(doc.select("li.list-group-item").text() + " " + doc.title())

        // 1. Direct server / worker links (e.g. cloud-dl.*.workers.dev, speed-dl.*.workers.dev)
        doc.select("a[href*='workers.dev'], a[href*='/dl/'], a[href*='.mkv'], a[href*='.mp4']")
            .mapNotNull { it.attr("href").trim().takeIf(String::isNotEmpty) }
            .distinct()
            .amap { directUrl ->
                emitVideo("Direct Server", resolveUrl(pageUrl, directUrl), pageUrl, quality, callback)
            }

        // 2. 10Gbps Server button (data-dv direct link)
        doc.select("button[data-dv]")
            .mapNotNull { it.attr("data-dv").trim().takeIf { u -> u.startsWith("http") } }
            .distinct()
            .amap { dvUrl ->
                emitVideo("Server 10Gbps", normalizeUrl(dvUrl), pageUrl, quality, callback)
            }

        // 3. Cloud / TeraBox route (/cloud/<id>/<slug>)
        doc.select("a[href*='/cloud/']")
            .mapNotNull { it.attr("href").trim().takeIf(String::isNotEmpty) }
            .distinct()
            .amap { cloudHref ->
                val cloudUrl = resolveUrl(pageUrl, cloudHref)
                val cloudDoc = runCatching { app.get(cloudUrl, referer = pageUrl, timeout = 25).document }.getOrNull()
                    ?: return@amap

                cloudDoc.select("a[href*='workers.dev'], a[href*='.mkv'], a[href*='.mp4']")
                    .mapNotNull { it.attr("href").trim().takeIf { u -> u.startsWith("http") } }
                    .distinct()
                    .forEach { emitVideo("Cloud", normalizeUrl(it), cloudUrl, quality, callback) }

                cloudDoc.select("a[href*='gofile'], a[href*='pixeldrain']")
                    .mapNotNull { it.attr("href").trim().takeIf(String::isNotEmpty) }
                    .distinct()
                    .forEach { delegate(resolveUrl(cloudUrl, it), cloudUrl, "Cloud", subtitleCallback, callback) }
            }

        // 4. Mirror links (goflix.sbs/en/mirror/..., gofile.io/d/..., 1fichier.com)
        doc.select("a[href*='/mirror/'], a[href*='gofile'], a[href*='1fichier']")
            .mapNotNull { it.attr("href").trim().takeIf(String::isNotEmpty) }
            .distinct()
            .amap { mirrorHref ->
                delegate(resolveUrl(pageUrl, mirrorHref), pageUrl, "Mirror", subtitleCallback, callback)
            }

        // 5. AJAX POST actions (original, direct, instant, telegram)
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
                val postUrl = normalizeUrl("$origin$targetPath")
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

                Regex("""https?://[^\s"'<>\\]+""")
                    .findAll(res.text)
                    .map { normalizeUrl(it.value.replace("\\/", "/")) }
                    .filter { candidate ->
                        candidate.contains(".mp4", true) ||
                            candidate.contains(".mkv", true) ||
                            candidate.contains("gofile", true) ||
                            candidate.contains("workers.dev", true)
                    }
                    .distinct()
                    .forEach { candidate ->
                        if (candidate.contains("gofile", true)) {
                            delegate(candidate, pageUrl, "POST • $action", subtitleCallback, callback)
                        } else {
                            emitVideo("POST • $action", candidate, pageUrl, quality, callback)
                        }
                    }
            }
        }
    }

    private suspend fun delegate(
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
        for (ext in collected) {
            callback(
                newExtractorLink(
                    source = ext.source,
                    name = "${ext.name} • $label",
                    url = ext.url,
                    type = ext.type
                ) {
                    this.referer = ext.referer
                    this.quality = ext.quality
                    this.headers = ext.headers
                    this.extractorData = ext.extractorData
                }
            )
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

