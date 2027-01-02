package com.hungrysturdy

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.*
import org.jsoup.Jsoup

class ByseExtractor : ExtractorApi() {
    override var name = "Byse"
    override var mainUrl = "https://bysezoxexe.com"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = referer ?: mainUrl).document
        val scripts = doc.select("script").joinToString("\n") { it.data() }

        val m3u8 = Regex("""https?://[^\s"'<>]+\.m3u8[^\s"'<>]*""").find(scripts)?.value
        val mp4 = Regex("""https?://[^\s"'<>]+\.mp4[^\s"'<>]*""").find(scripts)?.value

        when {
            !m3u8.isNullOrBlank() -> callback(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = m3u8,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = url
                    this.quality = Qualities.Unknown.value
                }
            )
            !mp4.isNullOrBlank() -> callback(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = mp4,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = url
                    this.quality = Qualities.Unknown.value
                }
            )
        }
    }
}

class AbyssPlayerExtractor : ExtractorApi() {
    override var name = "AbyssPlayer"
    override var mainUrl = "https://player.abyssplayer.com"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val html = app.get(url, referer = referer ?: mainUrl).text
        val doc = Jsoup.parse(html)
        val iframeSrc = doc.selectFirst("iframe[src]")?.attr("src")

        val streamUrl = Regex("""https?://[^\s"'<>]+\.(?:m3u8|mp4)[^\s"'<>]*""")
            .find(html)?.value ?: iframeSrc

        if (!streamUrl.isNullOrBlank()) {
            val type = if (streamUrl.contains(".m3u8", true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            callback(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = streamUrl,
                    type = type
                ) {
                    this.referer = url
                    this.quality = Qualities.Unknown.value
                }
            )
        }
    }
}

class UploadGExtractor : ExtractorApi() {
    override var name = "UploadG"
    override var mainUrl = "https://uploadg.com"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = referer ?: mainUrl).document
        val directHref = doc.select("a[href]")
            .map { it.attr("href") }
            .firstOrNull {
                it.contains(".mp4", true) || it.contains(".mkv", true) || it.contains("download", true)
            }

        if (!directHref.isNullOrBlank()) {
            callback(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = directHref,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = url
                    this.quality = Qualities.Unknown.value
                }
            )
        }
    }
}

class SendNowExtractor : ExtractorApi() {
    override var name = "SendNow"
    override var mainUrl = "https://send.now"
    override val requiresReferer = false

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val doc = app.get(url, referer = referer ?: mainUrl).document
        val directHref = doc.select("a[href], source[src]")
            .map { it.attr("href").ifBlank { it.attr("src") } }
            .firstOrNull {
                it.contains(".mp4", true) || it.contains(".mkv", true) || it.contains("download", true)
            }

        if (!directHref.isNullOrBlank()) {
            callback(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = directHref,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.referer = url
                    this.quality = Qualities.Unknown.value
                }
            )
        }
    }
}
