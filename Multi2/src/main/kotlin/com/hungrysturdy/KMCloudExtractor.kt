package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Document
import java.net.URI

private object KMUtils {
    suspend fun emitDirectLink(
        label: String,
        finalUrl: String,
        referer: String,
        quality: Int,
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

        // 2. Hub page (/s/{id}) se saare provider links
        val candidateLinks = doc.select("a[href]")
            .mapNotNull { it.attr("href").trim().takeIf { h -> h.isNotBlank() && !h.startsWith("#") } }
            .map { KMUtils.fixRelative(url, it) }
            .filter { href ->
                href != url && (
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

        // 3. Fallback: /s/{id} se direct /go/{id}/mydirect
        Regex("""/s/([A-Za-z0-9_-]+)""").find(url)?.groupValues?.getOrNull(1)?.let { id ->
            val directGo = "$baseHost/go/$id/mydirect"
            if (directGo !in candidateLinks) candidateLinks.add(directGo)
        }

        candidateLinks.amap { link ->
            runCatching {
                when {
                    link.contains("/go/", true) ->
                        handleGoLink(link, url, quality, suffix, subtitleCallback, callback)
                    else ->
                        dispatchHost(link, url, quality, suffix, subtitleCallback, callback)
                }
            }
        }
    }

    private suspend fun handleGoLink(
        goUrl: String,
        referer: String,
        fallbackQuality: Int,
        suffix: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val resp = app.get(goUrl, referer = referer, allowRedirects = false)
        val location = resp.headers["location"]?.let { KMUtils.fixRelative(goUrl, it) }

        if (!location.isNullOrBlank()) {
            when {
                isKnownHost(location) ->
                    dispatchHost(location, goUrl, fallbackQuality, suffix, subtitleCallback, callback)

                location.contains("kmcloud", true) -> {
                    val nextResp = app.get(location, referer = goUrl, allowRedirects = false)
                    val nextLoc = nextResp.headers["location"]?.let { KMUtils.fixRelative(location, it) }
                    if (!nextLoc.isNullOrBlank()) {
                        if (isKnownHost(nextLoc)) {
                            dispatchHost(nextLoc, location, fallbackQuality, suffix, subtitleCallback, callback)
                        } else {
                            KMUtils.emitDirectLink("KMMovies · SkyDrop$suffix", nextLoc, location, fallbackQuality, callback)
                        }
                    } else {
                        val startBtn = nextResp.document.selectFirst("a#start-download[href]")?.attr("href")
                        if (!startBtn.isNullOrBlank()) {
                            resolveSkydrop(KMUtils.fixRelative(location, startBtn), location, fallbackQuality, "SkyDrop$suffix", callback)
                        }
                    }
                }

                else -> {
                    KMUtils.emitDirectLink("KMMovies · SkyDrop$suffix", location, goUrl, fallbackQuality, callback)
                }
            }
            return
        }

        val doc = resp.document
        val title = doc.selectFirst("h1.download-title")?.text().orEmpty()
        val parsedQ = KMUtils.parseQuality(title)
        val q = if (parsedQ != Qualities.Unknown.value) parsedQ else fallbackQuality

        val startBtn = doc.selectFirst("a#start-download[href]")?.attr("href")
        if (!startBtn.isNullOrBlank()) {
            resolveSkydrop(KMUtils.fixRelative(goUrl, startBtn), goUrl, q, "SkyDrop$suffix", callback)
        }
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
        KMUtils.emitDirectLink("KMMovies · $label", finalUrl, referer, quality, callback)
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
            targetUrl.contains("vikingfile.com", true) ->
                VikingFileExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            targetUrl.contains("buzzheavier.com", true) || targetUrl.contains("bzzhr.co", true) ->
                BuzzheavierExtractor().getUrl(targetUrl, referer, subtitleCallback, callback)

            KMUtils.isDirectMedia(targetUrl) ->
                KMUtils.emitDirectLink("KMMovies · Direct$suffix", targetUrl, referer, quality, callback)

            else -> {
                val handled = loadExtractor(targetUrl, referer, subtitleCallback, callback)
                if (!handled && targetUrl.startsWith("http") && !targetUrl.contains("kmcloud", true)) {
                    KMUtils.emitDirectLink("KMMovies · Server$suffix", targetUrl, referer, quality, callback)
                }
            }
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

