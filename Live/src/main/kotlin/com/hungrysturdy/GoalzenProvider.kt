package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.fasterxml.jackson.annotation.JsonProperty
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class GoalzenProvider : MainAPI() {
    override var mainUrl = "https://goalzen.me"
    override var name = "Goalzen"
    override val hasMainPage = true
    override var lang = "en"
    override val supportedTypes = setOf(TvType.Live)

    private val apiHeaders = mapOf(
        "x-api-key" to "goalzen_secret_2311",
        "User-Agent" to "okhttp/4.12.0"
    )

    private val firebaseFetchUrl =
        "https://firebaseremoteconfig.googleapis.com/v1/projects/msm-7-f764b/namespaces/firebase:fetch?key=AIzaSyBu7kzv4fPZqKQjOa1M2KNzhod8dFtPDRo"
    private val firebasePayload =
        """{"appId":"1:1063333642600:android:1450cdd60a65a21d8796dd","appInstanceId":"prod_goalzen_cs3"}"""

    private var cachedSettings: SettingsResponse? = null

    override val mainPage = mainPageOf(
        "live" to "Live Events",
        "channels" to "Sports Channels",
        "highlights" to "Highlights"
    )

    // --- Models ---
    data class SettingsResponse(
        @JsonProperty("live_event_api") val liveEventApi: String? = null,
        @JsonProperty("channel_api") val channelApi: String? = null,
        @JsonProperty("highlight_api") val highlightApi: String? = null,
        @JsonProperty("vip_channel_api") val vipChannelApi: String? = null,
        @JsonProperty("category_api") val categoryApi: String? = null
    )

    data class StreamLinkItem(
        @JsonProperty("link") val link: String? = null,
        @JsonProperty("Link") val linkCap: String? = null,
        @JsonProperty("stream_url") val streamUrl: String? = null,
        @JsonProperty("Stream_url") val streamUrlCap: String? = null,
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("Url") val urlCap: String? = null,
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("Name") val nameCap: String? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("Title") val titleCap: String? = null,
        @JsonProperty("tokenApi") val tokenApi: String? = null,
        @JsonProperty("TokenApi") val tokenApiCap: String? = null,
        @JsonProperty("token_api") val tokenApiSnake: String? = null,
        @JsonProperty("Token_api") val tokenApiSnakeCap: String? = null,
        @JsonProperty("api") val api: String? = null,
        @JsonProperty("Api") val apiCap: String? = null,
        @JsonProperty("type") val type: String? = null,
        @JsonProperty("Type") val typeCap: String? = null,
        @JsonProperty("stream_type") val streamType: String? = null,
        @JsonProperty("streamType") val streamTypeCamel: String? = null
    ) {
        fun cleanLink(): String? = listOf(link, linkCap, streamUrl, streamUrlCap, url, urlCap)
            .firstOrNull { !it.isNullOrBlank() }?.trim()

        fun cleanName(): String = listOf(name, nameCap, title, titleCap)
            .firstOrNull { !it.isNullOrBlank() }?.trim() ?: "Server"

        fun cleanTokenApi(): String? = listOf(tokenApi, tokenApiCap, tokenApiSnake, tokenApiSnakeCap, api, apiCap)
            .firstOrNull { !it.isNullOrBlank() }?.trim()

        fun cleanType(): String? = listOf(type, typeCap, streamType, streamTypeCamel)
            .firstOrNull { !it.isNullOrBlank() }?.trim()
    }

    data class ChannelData(
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("Name") val nameCap: String? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("logo") val logo: String? = null,
        @JsonProperty("image") val image: String? = null,
        @JsonProperty("stream_url") val streamUrl: String? = null,
        @JsonProperty("Stream_url") val streamUrlCap: String? = null,
        @JsonProperty("link") val link: String? = null,
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("stream_links") val streamLinks: List<StreamLinkItem>? = null,
        @JsonProperty("Stream_links") val streamLinksCap: List<StreamLinkItem>? = null,
        @JsonProperty("streamLinks") val streamLinksCamel: List<StreamLinkItem>? = null
    ) {
        fun resolveLinks(): List<StreamLinkItem> {
            val list = streamLinks ?: streamLinksCap ?: streamLinksCamel
            if (!list.isNullOrEmpty()) return list
            val direct = listOf(streamUrl, streamUrlCap, link, url).firstOrNull { !it.isNullOrBlank() }?.trim()
            return if (direct != null) {
                listOf(StreamLinkItem(link = direct, name = (name ?: nameCap ?: title) ?: "Link 1"))
            } else emptyList()
        }
    }

    data class EventItem(
        @JsonProperty("id") val id: Int? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("image") val image: String? = null,
        @JsonProperty("cat") val cat: String? = null,
        @JsonProperty("channels_data") val channelsData: List<ChannelData>? = null
    )

    data class LiveEventsResponse(
        @JsonProperty("events") val events: List<EventItem>? = null
    )

    data class ChannelApiItem(
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("Name") val nameCap: String? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("Title") val titleCap: String? = null,
        @JsonProperty("logo") val logo: String? = null,
        @JsonProperty("Logo") val logoCap: String? = null,
        @JsonProperty("logo_url") val logoUrl: String? = null,
        @JsonProperty("image") val image: String? = null,
        @JsonProperty("Image") val imageCap: String? = null,
        @JsonProperty("stream_url") val streamUrl: String? = null,
        @JsonProperty("Stream_url") val streamUrlCap: String? = null,
        @JsonProperty("link") val link: String? = null,
        @JsonProperty("Link") val linkCap: String? = null,
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("Url") val urlCap: String? = null,
        @JsonProperty("stream_links") val streamLinks: List<StreamLinkItem>? = null,
        @JsonProperty("Stream_links") val streamLinksCap: List<StreamLinkItem>? = null,
        @JsonProperty("streamLinks") val streamLinksCamel: List<StreamLinkItem>? = null,
        @JsonProperty("visible") val visible: Boolean? = true,
        @JsonProperty("Visible") val visibleCap: Boolean? = true
    ) {
        fun cleanName(): String? = listOf(name, nameCap, title, titleCap).firstOrNull { !it.isNullOrBlank() }?.trim()
        fun cleanLogo(): String? = listOf(logo, logoCap, logoUrl, image, imageCap).firstOrNull { !it.isNullOrBlank() }?.trim()
        fun isVisible(): Boolean = visible ?: visibleCap ?: true
        fun allStreamLinks(): List<StreamLinkItem> {
            val list = streamLinks ?: streamLinksCap ?: streamLinksCamel
            if (!list.isNullOrEmpty()) return list
            val direct = listOf(streamUrl, streamUrlCap, link, linkCap, url, urlCap).firstOrNull { !it.isNullOrBlank() }?.trim()
            return if (direct != null) {
                listOf(StreamLinkItem(link = direct, name = cleanName() ?: "Link 1"))
            } else emptyList()
        }
    }

    data class HighlightItem(
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("image") val image: String? = null,
        @JsonProperty("thumbnail") val thumbnail: String? = null,
        @JsonProperty("poster") val poster: String? = null,
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("video_url") val videoUrl: String? = null,
        @JsonProperty("stream_url") val streamUrl: String? = null,
        @JsonProperty("link") val link: String? = null
    )

    data class LoadData(
        val title: String,
        val poster: String?,
        val links: List<StreamLinkItem>
    )

    // --- Base URL & Settings Resolution ---
    private suspend fun resolveBaseUrl(): String {
        try {
            val res = app.post(
                firebaseFetchUrl,
                headers = mapOf("Content-Type" to "application/json"),
                json = firebasePayload
            ).text
            val regex = Regex(""""(?:api_base_url|server_api_url|server_url|api_url|base_url)"\s*:\s*"([^"]+)"""")
            val fetched = regex.find(res)?.groupValues?.getOrNull(1)?.trimEnd('/') ?: ""
            if (fetched.isNotBlank()) {
                mainUrl = fetched
                return fetched
            }
        } catch (_: Exception) {
        }
        return mainUrl.trimEnd('/')
    }

    private suspend fun getSettings(): SettingsResponse? {
        cachedSettings?.let { return it }
        val base = resolveBaseUrl()
        val settingsUrl = "${base.trimEnd('/')}/settings"
        return try {
            val raw = app.get(settingsUrl, headers = apiHeaders).text.trim()
            val decrypted = decryptIfNeeded(raw)
            val parsed = AppUtils.tryParseJson<SettingsResponse>(decrypted)
            if (parsed != null) cachedSettings = parsed
            parsed
        } catch (_: Exception) {
            null
        }
    }

    private fun buildFullUrl(base: String, pathOrUrl: String?): String? {
        if (pathOrUrl.isNullOrBlank()) return null
        val clean = pathOrUrl.trim()
        return if (clean.startsWith("http")) clean else "${base.trimEnd('/')}/${clean.trimStart('/')}"
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = resolveBaseUrl()
        val settings = getSettings()

        val targetUrl = when (request.data) {
            "live" -> buildFullUrl(base, settings?.liveEventApi) ?: "$base/live-events"
            "channels" -> buildFullUrl(base, settings?.channelApi) ?: "$base/channels"
            "highlights" -> buildFullUrl(base, settings?.highlightApi) ?: "$base/highlights"
            else -> buildFullUrl(base, request.data) ?: return newHomePageResponse(emptyList())
        }

        val rawBody = try {
            app.get(targetUrl, headers = apiHeaders).text.trim()
        } catch (_: Exception) {
            return newHomePageResponse(emptyList())
        }

        val jsonText = decryptIfNeeded(rawBody)
        val items = mutableListOf<SearchResponse>()

        // 1. Live Events ("events" array)
        val eventsResp = AppUtils.tryParseJson<LiveEventsResponse>(jsonText)
        if (!eventsResp?.events.isNullOrEmpty()) {
            eventsResp.events.forEach { ev ->
                val evTitle = ev.title?.takeIf { it.isNotBlank() } ?: return@forEach
                val poster = ev.image?.takeIf { it.isNotBlank() }
                val allLinks = ev.channelsData?.flatMap { cd ->
                    val chPrefix = (cd.name ?: cd.nameCap ?: cd.title)?.takeIf { it.isNotBlank() }
                    cd.resolveLinks().map { sl ->
                        if (chPrefix != null && !sl.cleanName().contains(chPrefix, ignoreCase = true)) {
                            sl.copy(name = "$chPrefix - ${sl.cleanName()}")
                        } else sl
                    }
                } ?: emptyList()

                if (allLinks.isNotEmpty()) {
                    val dataJson = AppUtils.toJson(LoadData(evTitle, poster, allLinks))
                    items.add(
                        newLiveSearchResponse(evTitle, dataJson, TvType.Live) {
                            this.posterUrl = poster
                        }
                    )
                }
            }
        }

        // 2. Channels (List<ChannelApiItem>)
        if (items.isEmpty()) {
            val channels = AppUtils.tryParseJson<List<ChannelApiItem>>(jsonText) ?: emptyList()
            channels.forEach { ch ->
                if (!ch.isVisible()) return@forEach
                val chTitle = ch.cleanName() ?: return@forEach
                val poster = ch.cleanLogo()
                val allLinks = ch.allStreamLinks()

                if (allLinks.isNotEmpty()) {
                    val dataJson = AppUtils.toJson(LoadData(chTitle, poster, allLinks))
                    items.add(
                        newLiveSearchResponse(chTitle, dataJson, TvType.Live) {
                            this.posterUrl = poster
                        }
                    )
                }
            }
        }

        // 3. Highlights fallback
        if (items.isEmpty()) {
            val highlights = AppUtils.tryParseJson<List<HighlightItem>>(jsonText) ?: emptyList()
            highlights.forEach { hl ->
                val hlTitle = (hl.title ?: hl.name)?.takeIf { it.isNotBlank() } ?: return@forEach
                val poster = (hl.image ?: hl.thumbnail ?: hl.poster)?.takeIf { it.isNotBlank() }
                val video = (hl.videoUrl ?: hl.streamUrl ?: hl.link ?: hl.url)?.takeIf { it.isNotBlank() }
                if (video != null) {
                    val dataJson = AppUtils.toJson(LoadData(hlTitle, poster, listOf(StreamLinkItem(link = video, name = "Highlight"))))
                    items.add(
                        newLiveSearchResponse(hlTitle, dataJson, TvType.Live) {
                            this.posterUrl = poster
                        }
                    )
                }
            }
        }

        return newHomePageResponse(
            list = HomePageList(request.name, items, isHorizontalImages = true),
            hasNext = false
        )
    }

    override suspend fun load(url: String): LoadResponse {
        val parsed = AppUtils.tryParseJson<LoadData>(url)
        val title = parsed?.title ?: "Live Stream"
        return newLiveStreamLoadResponse(
            name = title,
            url = url,
            dataUrl = url
        ) {
            this.posterUrl = parsed?.poster
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val parsed = AppUtils.tryParseJson<LoadData>(data)
        val links = parsed?.links ?: listOf(StreamLinkItem(link = data, name = name))

        links.forEach { item ->
            var finalUrl = item.cleanLink() ?: return@forEach
            val tokenApiUrl = item.cleanTokenApi()

            if (!tokenApiUrl.isNullOrBlank() && tokenApiUrl.startsWith("http")) {
                try {
                    val rawTokenResp = app.get(tokenApiUrl, headers = apiHeaders).text.trim()
                    val decryptedTokenResp = decryptIfNeeded(rawTokenResp)
                    val urlMatch = Regex("""https?://[^\s"'<>]+""").find(decryptedTokenResp)?.value
                    if (!urlMatch.isNullOrBlank()) {
                        finalUrl = urlMatch
                    }
                } catch (_: Exception) {
                }
            }

            val streamType = item.cleanType()?.lowercase() ?: ""
            val isM3u8 = streamType.contains("m3u8") || streamType.contains("hls") || finalUrl.contains(".m3u8")

            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = item.cleanName(),
                    url = finalUrl,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.headers = apiHeaders
                    this.quality = Qualities.Unknown.value
                }
            )
        }
        return true
    }

    // --- Goalzen CryptoUtils Double-AES Decryption ---
    private fun decryptIfNeeded(rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return trimmed
        }
        val decrypted = decryptDoubleSecureData(trimmed).trim()
        return if (decrypted.startsWith("{") || decrypted.startsWith("[")) decrypted else trimmed
    }

    private fun decryptDoubleSecureData(encryptedPayload: String): String {
        val cleaned = encryptedPayload.replace(Regex("\\s"), "").removeSurrounding("\"")
        if (cleaned.isBlank() || cleaned.length % 2 != 0) return ""

        return try {
            val pass1 = "goalzen_secure_data_first_26"
            val pass2 = "goalzen_pro_max_second_26"
            val iv = IvParameterSpec(ByteArray(16))

            val key2 = sha256Hex(pass2).substring(0, 32).toByteArray(Charsets.UTF_8)
            val bytes1 = hexToBytes(cleaned) ?: return ""
            var step1 = decryptAes(bytes1, SecretKeySpec(key2, "AES"), iv)
            if (step1.isBlank()) return ""

            if (step1.length > 40) {
                val first20 = step1.substring(0, 20)
                val last20 = step1.substring(step1.length - 20)
                val mid = step1.substring(20, step1.length - 20)
                step1 = last20 + mid + first20
            }

            val key1 = sha256Hex(pass1).substring(0, 32).toByteArray(Charsets.UTF_8)
            val bytes2 = hexToBytes(step1) ?: return ""
            val step2 = decryptAes(bytes2, SecretKeySpec(key1, "AES"), iv)
            if (step2.isBlank()) return ""

            if (step2.length > 171) {
                step2.substring(75, step2.length - 96).reversed()
            } else {
                step2.reversed()
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun hexToBytes(hex: String): ByteArray? {
        return try {
            val clean = hex.replace(Regex("\\s"), "")
            if (clean.length % 2 != 0) return null
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decryptAes(data: ByteArray, key: SecretKeySpec, iv: IvParameterSpec): String {
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, key, iv)
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }
}
