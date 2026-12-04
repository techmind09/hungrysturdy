package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import org.jsoup.nodes.Document
import java.net.URI

private object KMUtils {
    suspend fun emitDirectLink(
        label: String,
        finalUrl: String,
        referer: String,
        quality: Int,
        headers: Map<String, String> = emptyMap(),
        callback: (ExtractorLink) -> Unit
    ) {
        callback.invoke(
            newExtractorLink(
                source = label,
                name = label,
                url = finalUrl,
                type = ExtractorLinkType.VIDEO
            ) {
                this.referer = referer
                this.quality = quality
                if (headers.isNotEmpty()) {
                    this.headers = headers
                }
            }
        )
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

    fun isDirectMedia(url: String): Boolean {
        return Regex("""\.(mkv|mp4|webm|m3u8)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url)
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
        val doc = resp.document
        val pageTitle = doc.selectFirst("h1.download-title")?.text().orEmpty()
        val quality = KMUtils.parseQuality("$pageTitle $tagLabel")
        val suffix = tagLabel.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()

        // 1. Direct Skydrop download card
        doc.selectFirst("a#start-download[href]")?.attr("href")?.let { startHref ->
            runCatching {
                resolveSkydrop(KMUtils.fixRelative(url, startHref), url, quality, "SkyDrop$suffix", callback)
            }
        }

        // 2. Direct <video> / <source> tag on page
        extractVideoTag(doc, url, quality, "WatchOnline$suffix", callback)

        // 3. Hub page (/s/{id}) se saare provider links (/d/..., /go/..., external hosts)
        val candidateLinks = doc.select("a[href]")
            .mapNotNull { it.attr("href").trim().takeIf { h -> h.isNotBlank() && !h.startsWith("#") } }
            .map { KMUtils.fixRelative(url, it) }
            .filter { href ->
                href != url && !href.contains("t.me") && (
                    href.contains("/go/", true) ||
                        href.contains("/d/", true) ||
                        href.contains("vikingfile.com", true) ||
                        href.contains("gofile.io", true) ||
                        href.contains("buzzheavier.com", true) ||
                        href.contains("bzzhr.co", true) ||
                        href.contains("pixeldrain.", true) ||
                        href.contains("hubcloud", true) ||
                        href.contains("gdflix", true)
                    )
            }
            .distinct()
            .toMutableList()

        // 4. Fallbacks from /s/{id}: /d/{id}/watch_online & /go/{id}/mydirect
        Regex("""/s/([A-Za-z0-9_-]+)""").find(url)?.groupValues?.getOrNull(1)?.let { id ->
            val watchUrl = "$baseHost/d/$id/watch_online"
            val directGo = "$baseHost/go/$id/mydirect"
            if (watchUrl !in candidateLinks) candidateLinks.add(0, watchUrl)
            if (directGo !in candidateLinks) candidateLinks.add(directGo)
        }

        candidateLinks.amap { link ->
            runCatching {
                when {
                    link.contains("kmcloud", true) && (link.contains("/go/", true) || link.contains("/d/", true)) ->
                        handleKMCloudHop(link, url, quality, suffix, subtitleCallback, callback)
                    else ->
                        dispatchHost(link, url, quality, suffix, subtitleCallback, callback)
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
                href != url && !href.contains("t.me") && (
                    href.contains("kmcloud", true) ||
                        href.contains("vikingfile.com", true) ||
                        href.contains("gofile.io", true) ||
                        href.contains("buzzheavier.com", true) ||
                        href.contains("bzzhr.co", true) ||
                        href.contains("pixeldrain.", true) ||
                        href.contains("hubcloud", true) ||
                        href.contains("gdflix", true) ||
                        KMUtils.isDirectMedia(href)
                    )
            }
            .distinct()

        links.amap { target ->
            runCatching {
                when {
                    target.contains("kmcloud", true) ->
                        extractWithLabel(target, url, tagLabel, subtitleCallback, callback)
                    else ->
                        dispatchHost(target, url, quality, suffix, subtitleCallback, callback)
                }
            }
        }
    }

    private suspend fun handleKMCloudHop(
        hopUrl: String,
        referer: String,
        fallbackQuality: Int,
        suffix: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        depth: Int = 0
    ) {
        if (depth > 3) return

        val resp = app.get(hopUrl, referer = referer, allowRedirects = false)
        val location = resp.headers["location"]?.let { KMUtils.fixRelative(hopUrl, it) }

        if (!location.isNullOrBlank()) {
            when {
                isKnownHost(location) ->
                    dispatchHost(location, hopUrl, fallbackQuality, suffix, subtitleCallback, callback)

                location.contains("kmcloud", true) ->
                    handleKMCloudHop(location, hopUrl, fallbackQuality, suffix, subtitleCallback, callback, depth + 1)

                else -> {
                    val label = if (hopUrl.contains("watch_online", true)) "KMMovies · WatchOnline$suffix" else "KMMovies · SkyDrop$suffix"
                    KMUtils.emitDirectLink(label, location, hopUrl, fallbackQuality, callback = callback)
                }
            }
            return
        }

        // Agar HTML page return hua
        val doc = resp.document
        val title = doc.selectFirst("h1.download-title")?.text().orEmpty()
        val parsedQ = KMUtils.parseQuality(title)
        val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality

        // 1. Check <video><source src=...>
        if (extractVideoTag(doc, hopUrl, q, "WatchOnline$suffix", callback)) return

        // 2. Check Skydrop start-download button
        val startBtn = doc.selectFirst("a#start-download[href]")?.attr("href")
        if (!startBtn.isNullOrBlank()) {
            resolveSkydrop(KMUtils.fixRelative(hopUrl, startBtn), hopUrl, q, "SkyDrop$suffix", callback)
            return
        }

        // 3. Check JS/meta redirect ya embedded host links (e.g., gofile.io/d/...)
        val html = resp.text
        val embeddedHost = Regex("""https?://(?:www\.)?(?:gofile\.io/d/[A-Za-z0-9]+|vikingfile\.com/f/[A-Za-z0-9]+|buzzheavier\.com/[A-Za-z0-9]+|bzzhr\.co/[A-Za-z0-9]+)""")
            .find(html)?.value
        if (!embeddedHost.isNullOrBlank()) {
            dispatchHost(embeddedHost, hopUrl, q, suffix, subtitleCallback, callback)
        }
    }

    private suspend fun extractVideoTag(
        doc: Document,
        pageUrl: String,
        fallbackQuality: Int,
        label: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val src = doc.selectFirst("video source[src]")?.attr("src")?.trim()
            ?: doc.selectFirst("video[src]")?.attr("src")?.trim()
            ?: return false

        if (src.isBlank()) return false
        val finalUrl = KMUtils.fixRelative(pageUrl, src)
        val parsedQ = KMUtils.parseQuality(finalUrl)
        val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality

        KMUtils.emitDirectLink(
            label = "KMMovies · $label",
            finalUrl = finalUrl,
            referer = pageUrl,
            quality = q,
            callback = callback
        )
        return true
    }

    private suspend fun resolveSkydrop(
        startUrl: String,
        referer: String,
        quality: Int,
        label: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val resp = app.get(startUrl, referer = referer, allowRedirects = false)
        val finalUrl = resp.headers["location"]?.let { KMUtils.fixRelative(startUrl, it) } ?: startUrl
        KMUtils.emitDirectLink("KMMovies · $label", finalUrl, referer, quality, callback = callback)
    }

    private suspend fun dispatchHost(
        targetUrl: String,
        referer: String,
        quality: Int,
        suffix: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        when {
            targetUrl.contains("gofile.io", true) ->
                extractGofile(targetUrl, quality, suffix, callback)

            targetUrl.contains("vikingfile.com", true) ->
                VikingFileExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            targetUrl.contains("buzzheavier.com", true) || targetUrl.contains("bzzhr.co", true) ->
                BuzzheavierExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            KMUtils.isDirectMedia(targetUrl) ->
                KMUtils.emitDirectLink("KMMovies · Direct$suffix", targetUrl, referer, quality, callback = callback)

            else -> {
                val handled = loadExtractor(targetUrl, referer, subtitleCallback, callback)
                if (!handled && targetUrl.startsWith("http") && !targetUrl.contains("kmcloud", true)) {
                    KMUtils.emitDirectLink("KMMovies · Server$suffix", targetUrl, referer, quality, callback = callback)
                }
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
        return url.contains("vikingfile.com", true) ||
            url.contains("gofile.io", true) ||
            url.contains("buzzheavier.com", true) ||
            url.contains("bzzhr.co", true) ||
            url.contains("pixeldrain.", true) ||
            url.contains("hubcloud", true) ||
            url.contains("gdflix", true)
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

