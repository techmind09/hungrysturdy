package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup
import java.net.URI
import java.util.Locale

internal object GokuExtractorHelpers {
    private val directStreamRegex = Regex(
        """["'](https?:\\?/\\?/[^"'\s<>]+\.(?:m3u8|mp4)(?:\?[^"'\s<>]*)?)["']""",
        RegexOption.IGNORE_CASE
    )
    private val labeledStreamRegex = Regex(
        """(?:file|src|source|url)\s*[:=]\s*["'](https?:\\?/\\?/[^"'\s<>]+(?:\.m3u8|\.mp4|cdn/hls|playlist)[^"'\s<>]*)["']""",
        RegexOption.IGNORE_CASE
    )

    fun getBaseUrl(url: String): String {
        return try {
            val uri = URI(url)
            val scheme = uri.scheme ?: "https"
            val host = uri.host ?: return url
            val portPart = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
            "$scheme://$host$portPart"
        } catch (_: Exception) {
            url
        }
    }

    fun fixUrl(url: String, domain: String): String {
        val clean = url.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith("http", ignoreCase = true)) return clean
        if (clean.startsWith("//")) return "https:$clean"
        val base = domain.removeSuffix("/")
        return if (clean.startsWith("/")) "$base$clean" else "$base/$clean"
    }

    fun encodeFileUrl(link: String): String {
        return link.trim()
            .replace(" ", "%20")
            .replace("{", "%7B")
            .replace("}", "%7D")
    }

    fun replaceDomainIfNeeded(url: String, latestBase: String?): String {
        if (latestBase.isNullOrBlank()) return url
        return try {
            val uri = URI(url)
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            "${latestBase.removeSuffix("/")}$path$query"
        } catch (_: Exception) {
            url
        }
    }

    fun findDirectStreamUrls(html: String): List<String> {
        val found = LinkedHashSet<String>()
        directStreamRegex.findAll(html).forEach { m ->
            val u = m.groupValues[1].replace("\\/", "/").trim()
            if (u.startsWith("http", true)) found.add(u)
        }
        labeledStreamRegex.findAll(html).forEach { m ->
            val u = m.groupValues[1].replace("\\/", "/").trim()
            if (u.startsWith("http", true)) found.add(u)
        }
        return found.toList()
    }

    fun formatLabel(source: String, server: String, fileName: String? = null, size: String? = null): String {
        val tags = GokuHdSettings.extractReleaseTags(fileName)
        val cleanSize = size?.trim()?.substringBefore("|")?.trim()?.takeIf { it.isNotBlank() }
        val serverPart = listOfNotNull(
            server.trim().removeSurrounding("[", "]").takeIf { it.isNotBlank() },
            tags.takeIf { it.isNotBlank() },
            cleanSize?.let { "[$it]" }
        ).joinToString(" ")
        return serverPart.ifBlank { source }
    }
}

class GokuHDExtractor : ExtractorApi() {
    override val name: String = "GokuHD"
    override val mainUrl: String = "https://nexdrive.beer"
    override val requiresReferer: Boolean = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val ref = referer ?: mainUrl
        val servers = GokuHDSources.resolve(url)

        for (server in servers) {
            when {
                server.url.contains("hubcloud", ignoreCase = true) -> {
                    if (GokuHdSettings.isSourceEnabled("hubcloud")) {
                        HubCloudExtractor().getUrl(server.url, ref, subtitleCallback, callback)
                    }
                }
                server.url.contains("gdflix", ignoreCase = true) -> {
                    if (GokuHdSettings.isSourceEnabled("gdflix")) {
                        GDFlixExtractor().getUrl(server.url, ref, subtitleCallback, callback)
                    }
                }
                server.url.contains("ravok", ignoreCase = true) -> {
                    if (GokuHdSettings.isSourceEnabled("ravok")) {
                        RavokExtractor().getUrl(server.url, ref, subtitleCallback, callback)
                    }
                }
                server.url.contains("flixcloud", ignoreCase = true) -> {
                    if (GokuHdSettings.isSourceEnabled("flixcloud")) {
                        FlixCloudExtractor().getUrl(server.url, ref, subtitleCallback, callback)
                    }
                }
                server.url.contains("abyss", ignoreCase = true) -> {
                    if (GokuHdSettings.isSourceEnabled("abyss")) {
                        AbyssPlayerExtractor().getUrl(server.url, ref, subtitleCallback, callback)
                    }
                }
                else -> {
                    val qVal = listOf(
                        VegaNet.qualityOf(server.name),
                        GokuHdSettings.getIndexQuality(server.name)
                    ).firstOrNull { it > 0 && it != Qualities.Unknown.value } ?: Qualities.Unknown.value
                    val isM3u8 = server.url.contains(".m3u8", ignoreCase = true)

                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = server.name,
                            url = GokuExtractorHelpers.encodeFileUrl(server.url),
                            type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.quality = qVal
                            this.headers = server.headers
                            this.referer = ref
                        }
                    )
                }
            }
        }
    }
}

class HubCloudExtractor : ExtractorApi() {
    override val name = "HubCloud"
    override val mainUrl = "https://hubcloud.ink"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!GokuHdSettings.isSourceEnabled("hubcloud")) return

        val timeoutSec = GokuHdSettings.timeoutSeconds.toLong()
        val latestBase = GokuHdSettings.getLatestRemoteDomain("hubcloud", "hubcloud_domain")
        val targetUrl = if (!latestBase.isNullOrBlank() && url.contains("hubcloud.", ignoreCase = true)) {
            GokuExtractorHelpers.replaceDomainIfNeeded(url, latestBase)
        } else {
            url
        }
        val base = GokuExtractorHelpers.getBaseUrl(targetUrl)

        val firstRes = try {
            app.get(targetUrl, referer = referer ?: "$base/", timeout = timeoutSec)
        } catch (_: Exception) {
            try {
                app.get(url, referer = referer ?: "$base/", timeout = timeoutSec)
            } catch (_: Exception) {
                return
            }
        }

        val firstHtml = firstRes.text
        val firstDoc = Jsoup.parse(firstHtml)

        val rawTitle = firstDoc.selectFirst("div.card-header, h5.card-title, title")?.text()?.trim().orEmpty()
        val fileSize = firstDoc.selectFirst("i#size")?.text()?.trim()
            ?: Regex("""Size\s*[:\-]\s*([0-9.]+\s*[GMK]B)""", RegexOption.IGNORE_CASE)
                .find(firstHtml)?.groupValues?.getOrNull(1)
        val qualityVal = GokuHdSettings.getIndexQuality(rawTitle)

        // Step 1: Follow up to 2 intermediate hops (hubcloud -> hubcloud.php / gamerxyt -> final server buttons)
        var currentHtml = firstHtml
        var currentDoc = firstDoc
        var currentUrl = targetUrl
        var currentBase = base

        repeat(2) {
            val hopHref = currentDoc.selectFirst("a#download")?.attr("href")?.takeIf { it.isNotBlank() }
                ?: currentDoc.selectFirst("a[href*=hubcloud.php], a[href*=gamerxyt], a[href*=dl.php]")?.attr("href")?.takeIf { it.isNotBlank() }
                ?: Regex("""var\s+url\s*=\s*['"]([^'"]+)['"]""").find(currentHtml)?.groupValues?.getOrNull(1)
                ?: Regex("""window\.location(?:\.href)?\s*=\s*['"]([^'"]+)['"]""").find(currentHtml)?.groupValues?.getOrNull(1)
            if (hopHref.isNullOrBlank()) return@repeat
            val resolvedNext = GokuExtractorHelpers.fixUrl(hopHref, currentBase)
            if (resolvedNext == currentUrl) return@repeat
            try {
                val nextRes = app.get(resolvedNext, referer = currentUrl, timeout = timeoutSec)
                currentHtml = nextRes.text
                currentDoc = Jsoup.parse(currentHtml)
                currentUrl = nextRes.url.ifBlank { resolvedNext }
                currentBase = GokuExtractorHelpers.getBaseUrl(currentUrl)
            } catch (_: Exception) {
                return@repeat
            }
        }
        val finalDoc = currentDoc

        val finalTitle = finalDoc.selectFirst("div.card-header, h5.card-title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: rawTitle
        val finalSize = finalDoc.selectFirst("i#size")?.text()?.trim() ?: fileSize
        val finalQuality = GokuHdSettings.getIndexQuality(finalTitle).takeIf { it != Qualities.Unknown.value }
            ?: qualityVal

        val emittedUrls = LinkedHashSet<String>()
        val buttonEls = finalDoc.select("div.card-body a.btn, a.btn-success, a.btn-danger, a.btn-primary, a.btn-info, a.btn-warning, a[href]")

        for (btn in buttonEls) {
            val rawHref = btn.attr("href").trim()
            if (!rawHref.startsWith("http", ignoreCase = true)) continue
            val btnText = btn.text().trim()
            val lowerHref = rawHref.lowercase(Locale.ROOT)
            val lowerText = btnText.lowercase(Locale.ROOT)

            // Skip non-video / ad / telegram / homepage links
            if (lowerHref.contains("t.me/") ||
                lowerHref.contains("telegram") ||
                lowerHref.contains("facebook") ||
                lowerHref.contains("twitter") ||
                lowerHref.contains("instagram") ||
                lowerHref.endsWith(".php") ||
                lowerText.contains("telegram") ||
                lowerText.contains("join") ||
                lowerText.contains("report")
            ) continue

            val serverLabel = when {
                lowerText.contains("fsl") || lowerHref.contains("fsl") -> "FSL"
                lowerText.contains("pixel") || lowerHref.contains("pixel") -> "PixelServer"
                lowerText.contains("10gbps") || lowerHref.contains("10gbps") -> "10Gbps"
                lowerText.contains("zipdisk") || lowerHref.contains("zipdisk") -> "ZipDisk"
                lowerText.contains("cf") || lowerText.contains("cloudflare") || lowerHref.contains("workers.dev") || lowerHref.contains("r2.dev") -> "CF-Worker"
                lowerText.contains("download") || lowerText.contains("server") || lowerText.contains("direct") -> btnText.ifBlank { "Direct" }
                lowerHref.contains("gpdl") || lowerHref.contains("hubcdn") || lowerHref.contains(".mkv") || lowerHref.contains(".mp4") || lowerHref.contains(".m3u8") -> btnText.ifBlank { "FastDL" }
                else -> continue
            }

            val resolvedUrl = if (lowerHref.contains("pixeldrain.dev/u/") || lowerHref.contains("pixeldrain.com/u/")) {
                val pid = rawHref.substringAfter("/u/").substringBefore("?").substringBefore("/")
                val pBase = GokuExtractorHelpers.getBaseUrl(rawHref)
                "$pBase/api/file/$pid?download"
            } else if (lowerHref.contains("gpdl") || lowerHref.contains("hubcdn") || lowerText.contains("10gbps")) {
                GokuHdSettings.resolveFinalUrl(rawHref, timeoutSec = 8L) ?: rawHref
            } else {
                rawHref
            }

            val cleanUrl = GokuExtractorHelpers.encodeFileUrl(resolvedUrl)
            if (!emittedUrls.add(cleanUrl)) continue

            val isM3u8 = cleanUrl.contains(".m3u8", ignoreCase = true)
            val displayServer = GokuExtractorHelpers.formatLabel(name, serverLabel, finalTitle, finalSize)

            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name - $displayServer",
                    url = cleanUrl,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.quality = finalQuality
                    this.referer = "$base/"
                }
            )
        }
    }
}

class GDFlixExtractor : ExtractorApi() {
    override val name = "GDFlix"
    override val mainUrl = "https://gdflix.dev"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!GokuHdSettings.isSourceEnabled("gdflix")) return

        val timeoutSec = GokuHdSettings.timeoutSeconds.toLong()
        val latestBase = GokuHdSettings.getLatestRemoteDomain("gdflix", "gdflix_domain")
        val targetUrl = if (!latestBase.isNullOrBlank() && url.contains("gdflix.", ignoreCase = true)) {
            GokuExtractorHelpers.replaceDomainIfNeeded(url, latestBase)
        } else {
            url
        }
        val base = GokuExtractorHelpers.getBaseUrl(targetUrl)

        val res = try {
            app.get(targetUrl, referer = referer ?: "$base/", timeout = timeoutSec)
        } catch (_: Exception) {
            try {
                app.get(url, referer = referer ?: "$base/", timeout = timeoutSec)
            } catch (_: Exception) {
                return
            }
        }

        var html = res.text
        var doc = Jsoup.parse(html)
        var activeBase = GokuExtractorHelpers.getBaseUrl(res.url.ifBlank { targetUrl })

        // Follow meta-refresh or JS redirect if present
        val metaRefresh = doc.selectFirst("meta[http-equiv=refresh]")?.attr("content").orEmpty()
        val redirectHref = Regex("""(?i)url\s*=\s*['"]?([^'";\s]+)""").find(metaRefresh)?.groupValues?.getOrNull(1)
            ?: Regex("""window\.location\.replace\(\s*['"]([^'"]+)['"]\s*\)""").find(html)?.groupValues?.getOrNull(1)
        if (!redirectHref.isNullOrBlank()) {
            val nextUrl = GokuExtractorHelpers.fixUrl(redirectHref, activeBase)
            try {
                val res2 = app.get(nextUrl, referer = targetUrl, timeout = timeoutSec)
                html = res2.text
                doc = Jsoup.parse(html)
                activeBase = GokuExtractorHelpers.getBaseUrl(res2.url.ifBlank { nextUrl })
            } catch (_: Exception) {}
        }

        val fileName = doc.select("ul.list-group li")
            .firstOrNull { it.text().contains("Name", ignoreCase = true) }
            ?.text()?.substringAfter(":")?.trim()
            ?: doc.selectFirst("title")?.text()?.trim().orEmpty()
        val fileSize = doc.select("ul.list-group li")
            .firstOrNull { it.text().contains("Size", ignoreCase = true) }
            ?.text()?.substringAfter(":")?.trim()
        val qualityVal = GokuHdSettings.getIndexQuality(fileName)

        val emittedUrls = LinkedHashSet<String>()

        suspend fun emitDirect(serverTag: String, rawLink: String, refUrl: String = "$activeBase/") {
            val encoded = GokuExtractorHelpers.encodeFileUrl(rawLink)
            if (!encoded.startsWith("http", true) || !emittedUrls.add(encoded)) return
            val isM3u8 = encoded.contains(".m3u8", ignoreCase = true)
            val display = GokuExtractorHelpers.formatLabel(name, serverTag, fileName, fileSize)
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$name - $display",
                    url = encoded,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.quality = qualityVal
                    this.referer = refUrl
                }
            )
        }

        for (el in doc.select("div.text-center a, a.btn, a[href]")) {
            val rawHref = el.attr("href").trim()
            if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript", true)) continue
            val text = el.text().trim()
            val lowerText = text.lowercase(Locale.ROOT)
            val fullHref = GokuExtractorHelpers.fixUrl(rawHref, activeBase)
            val lowerHref = fullHref.lowercase(Locale.ROOT)

            when {
                // 1. Instant Download (instant.busycdn / instant.gdflix / etc.)
                lowerText.contains("instant") || lowerHref.contains("instant.") -> {
                    val resolved = GokuHdSettings.resolveFinalUrl(fullHref, timeoutSec = 8L)
                    if (!resolved.isNullOrBlank() && resolved != fullHref) {
                        emitDirect("Instant", resolved, fullHref)
                    } else {
                        try {
                            val instHtml = app.get(fullHref, referer = targetUrl, timeout = timeoutSec).text
                            val instUrl = Regex("""url\s*=\s*['"](https?://[^'"]+)['"]""").find(instHtml)?.groupValues?.getOrNull(1)
                                ?: Jsoup.parse(instHtml).selectFirst("a.btn-success, a#download")?.attr("href")
                            if (!instUrl.isNullOrBlank()) emitDirect("Instant", instUrl, fullHref)
                        } catch (_: Exception) {}
                    }
                }

                // 2. PixelDrain direct API conversion
                lowerText.contains("pixeldrain") || lowerHref.contains("pixeldrain") -> {
                    val pid = fullHref.substringAfter("/u/").substringBefore("?").substringBefore("/")
                    if (pid.isNotBlank() && !pid.startsWith("http")) {
                        val pBase = GokuExtractorHelpers.getBaseUrl(fullHref)
                        emitDirect("PixelDrain", "$pBase/api/file/$pid?download", "$pBase/")
                    }
                }

                // 3. Fast Cloud / Cloud Resume / ZFile / WFile intermediate pages
                lowerText.contains("cloud") || lowerText.contains("fast") ||
                    lowerHref.contains("/zfile/") || lowerHref.contains("/wfile/") -> {
                    try {
                        val subRes = app.get(fullHref, referer = targetUrl, timeout = timeoutSec)
                        val subDoc = Jsoup.parse(subRes.text)
                        val subLinks = subDoc.select("a.btn-success, a.btn-danger, a.btn-primary, a#vd, a[href*=.mkv], a[href*=.mp4]")
                        for (sEl in subLinks) {
                            val sHref = GokuExtractorHelpers.fixUrl(sEl.attr("href"), activeBase)
                            if (sHref.startsWith("http", true) && !sHref.contains("t.me/")) {
                                val resolved = GokuHdSettings.resolveFinalUrl(sHref, timeoutSec = 8L) ?: sHref
                                emitDirect(text.ifBlank { "Cloud" }, resolved, fullHref)
                            }
                        }
                    } catch (_: Exception) {}
                }

                // 4. Direct video / worker / CDN links
                lowerHref.contains("workers.dev") || lowerHref.contains("r2.dev") ||
                    lowerHref.contains("googleusercontent") || lowerHref.contains(".mkv") ||
                    lowerHref.contains(".mp4") || lowerHref.contains(".m3u8") -> {
                    emitDirect(text.ifBlank { "Direct" }, fullHref)
                }

                // 5. Fallback to Cloudstream built-in extractor for Gofile / DriveBot / etc.
                lowerHref.contains("gofile.io") || lowerHref.contains("drivebot") -> {
                    try {
                        loadExtractor(fullHref, targetUrl, subtitleCallback, callback)
                    } catch (_: Exception) {}
                }
            }
        }
    }
}

class RavokExtractor : ExtractorApi() {
    override val name = "Ravok"
    override val mainUrl = "https://ravok.buzz"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!GokuHdSettings.isSourceEnabled("ravok")) return
        val ref = referer ?: "${GokuHdSettings.toonPlayMainUrl}/"
        val origin = GokuExtractorHelpers.getBaseUrl(url)
        val playerHeaders = mapOf(
            "Referer" to "$origin/",
            "Origin" to origin
        )
        val timeoutSec = GokuHdSettings.timeoutSeconds.toLong()

        // 1. Fast direct regex check in page source
        try {
            val res = app.get(url, referer = ref, timeout = timeoutSec).text
            val streams = GokuExtractorHelpers.findDirectStreamUrls(res)
            if (streams.isNotEmpty()) {
                for (streamUrl in streams) {
                    val isMp4 = streamUrl.contains(".mp4", ignoreCase = true)
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = name,
                            url = streamUrl,
                            type = if (isMp4) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                        ) {
                            this.referer = "$origin/"
                            this.quality = GokuHdSettings.getIndexQuality(streamUrl)
                            this.headers = playerHeaders
                        }
                    )
                }
                return
            }
        } catch (_: Exception) {}

        // 2. WebView interception with auto-play click for JWPlayer CDN HLS
        try {
            val intercepted = app.get(
                url,
                referer = ref,
                interceptor = WebViewResolver(
                    interceptUrl = Regex("""(\.m3u8|\.mp4|cdn/hls|master|playlist)"""),
                    additionalUrls = listOf(Regex("""(\.m3u8|\.mp4|cdn/hls|master|playlist)""")),
                    script = """
                        setInterval(() => {
                            try {
                                const btn = document.querySelector('.jw-icon-display, .jw-display-icon-container, video, button');
                                if (btn) btn.click();
                                const v = document.querySelector('video');
                                if (v && v.paused) v.play();
                            } catch (e) {}
                        }, 600);
                    """.trimIndent(),
                    timeout = (timeoutSec * 1000L).coerceIn(10_000L, 18_000L)
                )
            )
            val streamUrl = intercepted.url
            if (streamUrl.contains(".m3u8", true) || streamUrl.contains(".mp4", true) || streamUrl.contains("cdn/hls", true)) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = name,
                        url = streamUrl,
                        type = if (streamUrl.contains(".mp4", true)) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                    ) {
                        this.referer = "$origin/"
                        this.quality = GokuHdSettings.getIndexQuality(streamUrl)
                        this.headers = playerHeaders
                    }
                )
            }
        } catch (_: Exception) {}
    }
}

class AbyssPlayerExtractor : ExtractorApi() {
    override val name = "AbyssPlayer"
    override val mainUrl = "https://player.abyssplayer.com"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!GokuHdSettings.isSourceEnabled("abyss")) return
        val ref = referer ?: "${GokuHdSettings.animesaltUrl}/"
        val origin = GokuExtractorHelpers.getBaseUrl(url)
        val playerHeaders = mapOf(
            "Referer" to "$origin/",
            "Origin" to origin
        )
        val timeoutSec = GokuHdSettings.timeoutSeconds.toLong()

        try {
            val res = app.get(url, referer = ref, timeout = timeoutSec).text
            val streams = GokuExtractorHelpers.findDirectStreamUrls(res)
            if (streams.isNotEmpty()) {
                for (streamUrl in streams) {
                    val isMp4 = streamUrl.contains(".mp4", ignoreCase = true)
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = name,
                            url = streamUrl,
                            type = if (isMp4) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                        ) {
                            this.referer = "$origin/"
                            this.quality = GokuHdSettings.getIndexQuality(streamUrl)
                            this.headers = playerHeaders
                        }
                    )
                }
                return
            }
        } catch (_: Exception) {}

        try {
            val intercepted = app.get(
                url,
                referer = ref,
                interceptor = WebViewResolver(
                    interceptUrl = Regex("""(\.m3u8|\.mp4|master|playlist)"""),
                    additionalUrls = listOf(Regex("""(\.m3u8|\.mp4|master|playlist)""")),
                    script = """
                        setInterval(() => {
                            try {
                                const btn = document.querySelector('.jw-icon-display, .plyr__control--overlaid, video, button');
                                if (btn) btn.click();
                                const v = document.querySelector('video');
                                if (v && v.paused) v.play();
                            } catch (e) {}
                        }, 600);
                    """.trimIndent(),
                    timeout = (timeoutSec * 1000L).coerceIn(10_000L, 18_000L)
                )
            )
            val streamUrl = intercepted.url
            if (streamUrl.contains(".m3u8", true) || streamUrl.contains(".mp4", true)) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = name,
                        url = streamUrl,
                        type = if (streamUrl.contains(".mp4", true)) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                    ) {
                        this.referer = "$origin/"
                        this.quality = GokuHdSettings.getIndexQuality(streamUrl)
                        this.headers = playerHeaders
                    }
                )
            }
        } catch (_: Exception) {}
    }
}

class FlixCloudExtractor : ExtractorApi() {
    override val name = "FlixCloud"
    override val mainUrl = "https://flixcloud.cc"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (!GokuHdSettings.isSourceEnabled("flixcloud")) return
        val ref = referer ?: "${GokuHdSettings.toonPlayMainUrl}/"
        val origin = GokuExtractorHelpers.getBaseUrl(url)
        val playerHeaders = mapOf(
            "Referer" to "$origin/",
            "Origin" to origin
        )
        val timeoutSec = GokuHdSettings.timeoutSeconds.toLong()

        try {
            val res = app.get(url, referer = ref, timeout = timeoutSec).text
            val streams = GokuExtractorHelpers.findDirectStreamUrls(res)
            if (streams.isNotEmpty()) {
                for (streamUrl in streams) {
                    val isMp4 = streamUrl.contains(".mp4", ignoreCase = true)
                    callback.invoke(
                        newExtractorLink(
                            source = name,
                            name = name,
                            url = streamUrl,
                            type = if (isMp4) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                        ) {
                            this.referer = "$origin/"
                            this.quality = GokuHdSettings.getIndexQuality(streamUrl)
                            this.headers = playerHeaders
                        }
                    )
                }
                return
            }
        } catch (_: Exception) {}

        try {
            val intercepted = app.get(
                url,
                referer = ref,
                interceptor = WebViewResolver(
                    interceptUrl = Regex("""(\.m3u8|\.mp4|master|playlist|fetch9)"""),
                    additionalUrls = listOf(Regex("""(\.m3u8|\.mp4|master|playlist)""")),
                    script = """
                        setInterval(() => {
                            try {
                                const btn = document.querySelector('.art-icon-play, .art-state, video, button');
                                if (btn) btn.click();
                                const v = document.querySelector('video');
                                if (v && v.paused) v.play();
                            } catch (e) {}
                        }, 600);
                    """.trimIndent(),
                    timeout = (timeoutSec * 1000L).coerceIn(10_000L, 18_000L)
                )
            )
            val streamUrl = intercepted.url
            if (streamUrl.contains(".m3u8", true) || streamUrl.contains(".mp4", true)) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = name,
                        url = streamUrl,
                        type = if (streamUrl.contains(".mp4", true)) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                    ) {
                        this.referer = "$origin/"
                        this.quality = GokuHdSettings.getIndexQuality(streamUrl)
                        this.headers = playerHeaders
                    }
                )
            }
        } catch (_: Exception) {}
    }
}
