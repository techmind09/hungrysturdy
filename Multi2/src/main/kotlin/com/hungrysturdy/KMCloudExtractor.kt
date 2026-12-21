package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URI

private object KMUtils {
    private val ASSET_EXT = Regex("""\.(webp|jpg|jpeg|png|gif|svg|ico|css|js|woff2?)(\?|$)""", RegexOption.IGNORE_CASE)
    private val DIRECT_PATH_EXT = Regex("""\.(mkv|mp4|m3u8|webm)$""", RegexOption.IGNORE_CASE)
    private val MEDIA_URL_REGEX = Regex("""https?://[^\s"'<>\\?]+\.(?:mkv|mp4|m3u8|webm)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
    private val JW_FILE_REGEX = Regex("""["']?(?:file|src)["']?\s*[:=]\s*["'](https?://[^"'\s<>\\]+)["']""", RegexOption.IGNORE_CASE)
    private val SENDNOW_DIRECT_REGEX = Regex("""https?://[^\s"'<>\\?]*send\.now[^\s"'<>\\?]*\.(?:mkv|mp4|webm)(?:\?[^\s"'<>\\]*)?|https?://[a-z0-9-]+\.send\.now/[^\s"'<>\\]+""", RegexOption.IGNORE_CASE)

    fun isBlockedUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("kmphotos.") ||
            lower.contains("transfer.it") ||
            lower.contains("download99.php") ||
            ASSET_EXT.containsMatchIn(lower)
    }

    fun isDirectMedia(url: String): Boolean {
        if (isBlockedUrl(url)) return false
        val path = url.substringBefore("?").substringBefore("#")
        if (path.endsWith(".php", true) || path.endsWith(".html", true)) return false
        return DIRECT_PATH_EXT.containsMatchIn(path)
    }

    fun isStreamContentType(contentType: String?): Boolean {
        if (contentType.isNullOrBlank()) return false
        val ct = contentType.lowercase()
        return ct.startsWith("video/") ||
            ct.contains("octet-stream") ||
            ct.contains("mpegurl") ||
            ct.contains("matroska")
    }

    fun buildHeaders(cookies: Map<String, String>, range: String? = null): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (range != null) map["Range"] = range
        val cookieStr = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        if (cookieStr.isNotBlank()) map["Cookie"] = cookieStr
        return map
    }

    suspend fun emitDirectLink(
        label: String,
        finalUrl: String,
        referer: String,
        quality: Int,
        headers: Map<String, String> = emptyMap(),
        callback: (ExtractorLink) -> Unit
    ) {
        if (isBlockedUrl(finalUrl)) return
        val linkType = if (finalUrl.substringBefore("?").endsWith(".m3u8", true)) {
            ExtractorLinkType.M3U8
        } else {
            ExtractorLinkType.VIDEO
        }

        callback.invoke(
            newExtractorLink(
                source = label,
                name = label,
                url = finalUrl,
                type = linkType
            ) {
                this.referer = referer
                this.quality = quality
                if (headers.isNotEmpty()) {
                    this.headers = headers
                }
            }
        )
    }

    fun findMediaUrlsInHtml(html: String, baseUrl: String): List<String> {
        val unescaped = html.replace("\\/", "/")
        val results = linkedSetOf<String>()

        MEDIA_URL_REGEX.findAll(unescaped).forEach { m ->
            val u = fixRelative(baseUrl, m.value.trim())
            if (isDirectMedia(u)) results.add(u)
        }

        JW_FILE_REGEX.findAll(unescaped).forEach { m ->
            val u = fixRelative(baseUrl, m.groupValues[1].trim())
            if (isDirectMedia(u) || (!isBlockedUrl(u) && u.contains("r2.dev", true))) {
                results.add(u)
            }
        }

        SENDNOW_DIRECT_REGEX.findAll(unescaped).forEach { m ->
            val u = fixRelative(baseUrl, m.value.trim())
            if (!isBlockedUrl(u) && !u.endsWith("/")) {
                results.add(u)
            }
        }

        return results.toList()
    }

    fun parseQuality(text: String): Int {
        return when {
            text.contains("2160p", true) || text.contains("4K", true) -> Qualities.P2160.value
            text.contains("1080p", true) -> Qualities.P1080.value
            text.contains("720p", true) -> Qualities.P720.value
            text.contains("480p", true) -> Qualities.P480.value
            else -> Qualities.Unknown.value
        }
    }

    fun fixRelative(baseUrl: String, path: String): String {
        return runCatching { URI(baseUrl).resolve(path).toString() }.getOrDefault(path)
    }
}

open class KMCloudExtractor : ExtractorApi() {
    override val name = "KMCloud"
    override val mainUrl = "https://one.kmcloud.lol"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        extractWithLabel(url, referer, "", subtitleCallback, callback)
    }

    suspend fun extractWithLabel(
        url: String,
        referer: String?,
        tagLabel: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val baseHost = runCatching {
            val u = URI(url)
            "${u.scheme}://${u.host}"
        }.getOrDefault(mainUrl)

        val resp = app.get(url, referer = referer ?: baseHost)
        val finalPageUrl = resp.url.ifBlank { url }
        val doc = resp.document
        val pageTitle = doc.selectFirst("h1.download-title")?.text().orEmpty()
        val quality = KMUtils.parseQuality("$pageTitle $tagLabel")
        val suffix = tagLabel.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()

        // 1. Direct Skydrop download card
        doc.selectFirst("a#start-download[href]")?.attr("href")?.let { startHref ->
            runCatching {
                resolveSkydrop(
                    startUrl = KMUtils.fixRelative(finalPageUrl, startHref),
                    referer = finalPageUrl,
                    quality = quality,
                    label = "SkyDrop$suffix",
                    cookies = resp.cookies,
                    subtitleCallback = subtitleCallback,
                    callback = callback
                )
            }
        }

        // 2. Direct video / JWPlayer / r2.dev URLs on current page
        extractMediaFromPage(doc, resp.text, finalPageUrl, quality, "WatchOnline$suffix", callback)

        // 3. Hub page se saare provider links + iframe embeds
        val candidateLinks = linkedSetOf<String>()

        doc.select("a[href]").forEach { a ->
            val href = a.attr("href").trim()
            if (href.isNotBlank() && !href.startsWith("#")) {
                candidateLinks.add(KMUtils.fixRelative(finalPageUrl, href))
            }
        }

        doc.select("iframe[src]").forEach { iframe ->
            val src = iframe.attr("src").trim()
            if (src.isNotBlank()) {
                candidateLinks.add(KMUtils.fixRelative(finalPageUrl, src))
            }
        }

        val filteredLinks = candidateLinks
            .filter { href ->
                href != finalPageUrl && !href.contains("t.me") && !KMUtils.isBlockedUrl(href) && (
                    href.contains("/go/", true) ||
                        href.contains("/d/", true) ||
                        href.contains("skydrop", true) ||
                        href.contains("kmcloud", true) ||
                        href.contains("send.now", true) ||
                        href.contains("vikingfile.com", true) ||
                        href.contains("gofile.io", true) ||
                        href.contains("buzzheavier.com", true) ||
                        href.contains("bzzhr.co", true) ||
                        href.contains("pixeldrain.", true) ||
                        href.contains("hubcloud", true) ||
                        href.contains("gdflix", true)
                    )
            }
            .toMutableList()

        // 4. Fallbacks from /s/{id}
        Regex("""/s/([A-Za-z0-9_-]+)""").find(finalPageUrl)?.groupValues?.getOrNull(1)?.let { id ->
            val watchUrl = "$baseHost/d/$id/watch_online"
            val directGo = "$baseHost/go/$id/mydirect"
            if (watchUrl !in filteredLinks) filteredLinks.add(0, watchUrl)
            if (directGo !in filteredLinks) filteredLinks.add(directGo)
        }

        filteredLinks.amap { link ->
            runCatching {
                when {
                    (link.contains("kmcloud", true) || link.contains("skydrop", true)) &&
                        (link.contains("/go/", true) || link.contains("/d/", true) || link.contains("download.php", true)) ->
                        handleKMCloudHop(link, finalPageUrl, quality, suffix, resp.cookies, subtitleCallback, callback)
                    else ->
                        dispatchHost(link, finalPageUrl, quality, suffix, subtitleCallback, callback)
                }
            }
        }
    }

    suspend fun extractMagicLinks(
        url: String,
        referer: String?,
        tagLabel: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val resp = app.get(url, referer = referer ?: mainUrl)
        val doc = resp.document
        val quality = KMUtils.parseQuality("$tagLabel ${doc.title()}")
        val suffix = tagLabel.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()

        val links = doc.select("a[href]")
            .mapNotNull { it.attr("href").trim().takeIf { h -> h.isNotBlank() && !h.startsWith("#") } }
            .map { KMUtils.fixRelative(url, it) }
            .filter { href ->
                href != url && !href.contains("t.me") && !KMUtils.isBlockedUrl(href) && (
                    href.contains("kmcloud", true) ||
                        href.contains("skydrop", true) ||
                        href.contains("send.now", true) ||
                        href.contains("vikingfile.com", true) ||
                        href.contains("gofile.io", true) ||
                        href.contains("buzzheavier.com", true) ||
                        href.contains("bzzhr.co", true) ||
                        href.contains("pixeldrain.", true) ||
                        href.contains("hubcloud", true) ||
                        href.contains("gdflix", true) ||
                        href.contains("skytech", true) ||
                        href.contains("flexplayer", true) ||
                        KMUtils.isDirectMedia(href)
                    )
            }
            .distinct()

        links.amap { target ->
            runCatching {
                when {
                    target.contains("kmcloud", true) ||
                        target.contains("skydrop", true) ||
                        target.contains("skytech", true) ||
                        target.contains("flexplayer", true) ->
                        extractWithLabel(target, url, tagLabel, subtitleCallback, callback)
                    else ->
                        dispatchHost(target, url, quality, suffix, subtitleCallback, callback)
                }
            }
        }
    }

    /** Dispatch a single mirror URL when a provider has already identified the host. */
    suspend fun extractServer(
        url: String,
        referer: String?,
        tagLabel: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val quality = KMUtils.parseQuality(tagLabel)
        dispatchHost(
            targetUrl = url,
            referer = referer ?: mainUrl,
            quality = quality,
            suffix = tagLabel.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty(),
            subtitleCallback = subtitleCallback,
            callback = callback
        )
    }

    private suspend fun handleKMCloudHop(
        hopUrl: String,
        referer: String,
        fallbackQuality: Int,
        suffix: String,
        cookies: Map<String, String>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        depth: Int = 0
    ) {
        if (depth > 4) return

        val resp = app.get(
            url = hopUrl,
            headers = KMUtils.buildHeaders(cookies, range = "bytes=0-0"),
            referer = referer,
            allowRedirects = false
        )
        val mergedCookies = cookies + resp.cookies
        val location = (resp.headers["location"] ?: resp.headers["Location"])
            ?.let { KMUtils.fixRelative(hopUrl, it) }

        if (resp.code in 300..399 && !location.isNullOrBlank()) {
            when {
                KMUtils.isBlockedUrl(location) -> return

                isKnownHost(location) ->
                    dispatchHost(location, hopUrl, fallbackQuality, suffix, subtitleCallback, callback)

                location.contains("kmcloud", true) || location.contains("skydrop", true) ->
                    handleKMCloudHop(location, hopUrl, fallbackQuality, suffix, mergedCookies, subtitleCallback, callback, depth + 1)

                KMUtils.isDirectMedia(location) || location.contains("r2.dev", true) -> {
                    val label = if (hopUrl.contains("watch_online", true)) "KMMovies · WatchOnline$suffix" else "KMMovies · SkyDrop$suffix"
                    KMUtils.emitDirectLink(label, location, hopUrl, fallbackQuality, callback = callback)
                }

                else -> {
                    resolveSkydrop(location, hopUrl, fallbackQuality, "SkyDrop$suffix", mergedCookies, subtitleCallback, callback)
                }
            }
            return
        }

        val contentType = resp.headers["content-type"] ?: resp.headers["Content-Type"]
        if (KMUtils.isStreamContentType(contentType) && !KMUtils.isBlockedUrl(hopUrl)) {
            KMUtils.emitDirectLink(
                label = "KMMovies · SkyDrop$suffix",
                finalUrl = hopUrl,
                referer = referer,
                quality = fallbackQuality,
                headers = KMUtils.buildHeaders(mergedCookies),
                callback = callback
            )
            return
        }

        val doc = resp.document
        val html = resp.text
        val title = doc.selectFirst("h1.download-title")?.text().orEmpty()
        val parsedQ = KMUtils.parseQuality(title)
        val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality

        if (extractMediaFromPage(doc, html, hopUrl, q, "WatchOnline$suffix", callback)) return

        val startBtn = doc.selectFirst("a#start-download[href]")?.attr("href")
        if (!startBtn.isNullOrBlank()) {
            resolveSkydrop(
                startUrl = KMUtils.fixRelative(hopUrl, startBtn),
                referer = hopUrl,
                quality = q,
                label = "SkyDrop$suffix",
                cookies = mergedCookies,
                subtitleCallback = subtitleCallback,
                callback = callback
            )
            return
        }

        val iframeSrc = doc.selectFirst("iframe[src]")?.attr("src")?.trim()
        if (!iframeSrc.isNullOrBlank()) {
            val fixedIframe = KMUtils.fixRelative(hopUrl, iframeSrc)
            if (isKnownHost(fixedIframe)) {
                dispatchHost(fixedIframe, hopUrl, q, suffix, subtitleCallback, callback)
                return
            }
            val iframeResp = app.get(fixedIframe, referer = hopUrl)
            if (extractMediaFromPage(iframeResp.document, iframeResp.text, fixedIframe, q, "WatchOnline$suffix", callback)) {
                return
            }
        }

        val embeddedHost = Regex("""https?://(?:www\.)?(?:send\.now/[A-Za-z0-9]+|gofile\.io/d/[A-Za-z0-9]+|vikingfile\.com/f/[A-Za-z0-9]+|buzzheavier\.com/[A-Za-z0-9]+|bzzhr\.co/[A-Za-z0-9]+)""")
            .find(html)?.value
        if (!embeddedHost.isNullOrBlank()) {
            dispatchHost(embeddedHost, hopUrl, q, suffix, subtitleCallback, callback)
        }
    }

    private suspend fun extractMediaFromPage(
        doc: Document,
        html: String,
        pageUrl: String,
        fallbackQuality: Int,
        label: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val found = linkedSetOf<String>()

        doc.select("video source[src], video[src]").forEach { el ->
            val src = el.attr("src").trim()
            if (src.isNotBlank()) {
                val fixed = KMUtils.fixRelative(pageUrl, src)
                if (!KMUtils.isBlockedUrl(fixed)) found.add(fixed)
            }
        }

        found.addAll(KMUtils.findMediaUrlsInHtml(html, pageUrl))

        if (found.isEmpty()) return false

        found.forEach { mediaUrl ->
            val parsedQ = KMUtils.parseQuality(mediaUrl)
            val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality
            val sourceLabel = if (mediaUrl.contains("r2.dev", true)) {
                "KMMovies · R2 ${label.removePrefix("WatchOnline")}".trim()
            } else {
                "KMMovies · $label"
            }

            KMUtils.emitDirectLink(
                label = sourceLabel,
                finalUrl = mediaUrl,
                referer = pageUrl,
                quality = q,
                callback = callback
            )
        }
        return true
    }

    private suspend fun resolveSkydrop(
        startUrl: String,
        referer: String,
        quality: Int,
        label: String,
        cookies: Map<String, String> = emptyMap(),
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        var currentUrl = startUrl
        var currentReferer = referer
        val cookieJar = cookies.toMutableMap()
        var lastContentType: String? = null
        var lastHtml: String? = null
        var lastDoc: Document? = null

        for (hop in 0 until 5) {
            if (KMUtils.isBlockedUrl(currentUrl)) return

            if (isKnownHost(currentUrl)) {
                dispatchHost(currentUrl, currentReferer, quality, "", subtitleCallback, callback)
                return
            }

            val resp = app.get(
                url = currentUrl,
                headers = KMUtils.buildHeaders(cookieJar, range = "bytes=0-0"),
                referer = currentReferer,
                allowRedirects = false
            )
            cookieJar.putAll(resp.cookies)
            lastContentType = resp.headers["content-type"] ?: resp.headers["Content-Type"]

            val loc = resp.headers["location"] ?: resp.headers["Location"]
            if (resp.code in 300..399 && !loc.isNullOrBlank()) {
                currentReferer = currentUrl
                currentUrl = KMUtils.fixRelative(currentUrl, loc)
            } else {
                if (lastContentType?.contains("text/html", true) == true) {
                    lastHtml = resp.text
                    lastDoc = resp.document
                }
                break
            }
        }

        if (KMUtils.isBlockedUrl(currentUrl)) return

        if (lastDoc != null && lastHtml != null) {
            extractMediaFromPage(lastDoc, lastHtml, currentUrl, quality, label, callback)
            return
        }

        if (KMUtils.isStreamContentType(lastContentType) || KMUtils.isDirectMedia(currentUrl) || currentUrl.contains("r2.dev", true)) {
            KMUtils.emitDirectLink(
                label = "KMMovies · $label",
                finalUrl = currentUrl,
                referer = currentReferer,
                quality = quality,
                headers = KMUtils.buildHeaders(cookieJar),
                callback = callback
            )
        }
    }

    private suspend fun dispatchHost(
        targetUrl: String,
        referer: String,
        quality: Int,
        suffix: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (KMUtils.isBlockedUrl(targetUrl)) return

        when {
            targetUrl.contains("send.now", true) ->
                SendNowExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            targetUrl.contains("gofile.io", true) ->
                extractGofile(targetUrl, quality, suffix, callback)

            targetUrl.contains("vikingfile.com", true) ->
                VikingFileExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            targetUrl.contains("buzzheavier.com", true) || targetUrl.contains("bzzhr.co", true) ->
                BuzzheavierExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            KMUtils.isDirectMedia(targetUrl) ->
                KMUtils.emitDirectLink("KMMovies · Direct$suffix", targetUrl, referer, quality, callback = callback)

            else -> {
                loadExtractor(targetUrl, referer, subtitleCallback, callback)
            }
        }
    }

    private suspend fun extractGofile(
        url: String,
        fallbackQuality: Int,
        suffix: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val contentId = Regex("""gofile\.io/d/([A-Za-z0-9]+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1) ?: return

        val accJson = JSONObject(app.post("https://api.gofile.io/accounts").text)
        val token = accJson.optJSONObject("data")?.optString("token").orEmpty()
        if (token.isBlank()) return

        val contentResp = app.get(
            url = "https://api.gofile.io/contents/$contentId?wt=4fd6sg89d7s6",
            headers = mapOf(
                "Authorization" to "Bearer $token",
                "Origin" to "https://gofile.io",
                "Referer" to "https://gofile.io/"
            )
        ).text

        val children = JSONObject(contentResp)
            .optJSONObject("data")
            ?.optJSONObject("children") ?: return

        val keys = children.keys()
        while (keys.hasNext()) {
            val item = children.optJSONObject(keys.next()) ?: continue
            val directLink = item.optString("link").trim()
            val fileName = item.optString("name").trim()
            if (directLink.isBlank()) continue

            val parsedQ = KMUtils.parseQuality(fileName)
            val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality

            KMUtils.emitDirectLink(
                label = "Gofile$suffix",
                finalUrl = directLink,
                referer = "https://gofile.io/",
                quality = q,
                headers = mapOf("Cookie" to "accountToken=$token"),
                callback = callback
            )
        }
    }

    private fun isKnownHost(url: String): Boolean {
        return url.contains("send.now", true) ||
            url.contains("vikingfile.com", true) ||
            url.contains("gofile.io", true) ||
            url.contains("buzzheavier.com", true) ||
            url.contains("bzzhr.co", true) ||
            url.contains("pixeldrain.", true) ||
            url.contains("hubcloud", true) ||
            url.contains("gdflix", true) ||
            url.contains("skytech", true) ||
            url.contains("flexplayer", true)
    }
}

class SendNowExtractor : ExtractorApi() {
    override val name = "SendNow"
    override val mainUrl = "https://send.now"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val resp = app.get(url, referer = referer ?: mainUrl)
        val doc = resp.document
        val html = resp.text
        val quality = KMUtils.parseQuality("${doc.title()} $html")

        val mediaUrls = linkedSetOf<String>()

        doc.select("video source[src], video[src], a[href]").forEach { el ->
            val attr = if (el.tagName() == "a") "href" else "src"
            val candidate = el.attr(attr).trim()
            if (candidate.isNotBlank()) {
                val fixed = KMUtils.fixRelative(url, candidate)
                if (KMUtils.isDirectMedia(fixed) || fixed.contains("send.now/", true)) {
                    if (!fixed.endsWith("/${url.substringAfterLast("/")}") && !fixed.endsWith("send.now/${url.substringAfterLast("/")}")) {
                        mediaUrls.add(fixed)
                    }
                }
            }
        }

        mediaUrls.addAll(KMUtils.findMediaUrlsInHtml(html, url))

        doc.select("input[name][value]").forEach { inp ->
            val v = inp.attr("value").trim()
            if (v.startsWith("http") && KMUtils.isDirectMedia(v)) {
                mediaUrls.add(v)
            }
        }

        mediaUrls.forEach { link ->
            KMUtils.emitDirectLink(
                label = "SendNow",
                finalUrl = link,
                referer = url,
                quality = quality,
                callback = callback
            )
        }
    }
}

class VikingFileExtractor : ExtractorApi() {
    override val name = "VikingFile"
    override val mainUrl = "https://vikingfile.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = referer ?: mainUrl).document
        val filename = doc.selectFirst("h2#filename")?.text()?.trim().orEmpty()
        val quality = KMUtils.parseQuality(filename)

        val directUrl = doc.selectFirst("a#download-link[href]")?.attr("href")
            ?: doc.selectFirst("video[src]")?.attr("src")
            ?: return

        KMUtils.emitDirectLink(
            label = "VikingFile",
            finalUrl = KMUtils.fixRelative(url, directUrl),
            referer = url,
            quality = quality,
            callback = callback
        )
    }
}

class BuzzheavierExtractor : ExtractorApi() {
    override val name = "Buzzheavier"
    override val mainUrl = "https://buzzheavier.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc: Document = app.get(url, referer = referer ?: mainUrl).document
        val hxPath = doc.selectFirst("a.download-btn[hx-get]")?.attr("hx-get") ?: return
        val hxUrl = KMUtils.fixRelative(url, hxPath)

        val resp = app.get(
            url = hxUrl,
            headers = mapOf(
                "HX-Request" to "true",
                "HX-Current-URL" to url,
                "Referer" to url
            ),
            allowRedirects = false
        )

        val finalUrl = resp.headers["hx-redirect"]
            ?: resp.headers["HX-Redirect"]
            ?: resp.headers["location"]
            ?: return

        val title = doc.title()
        KMUtils.emitDirectLink(
            label = "Buzzheavier",
            finalUrl = KMUtils.fixRelative(url, finalUrl),
            referer = url,
            quality = KMUtils.parseQuality(title),
            callback = callback
        )
    }
}

