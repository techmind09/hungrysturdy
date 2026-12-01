package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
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

    private val mapper = jacksonObjectMapper()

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
        "sports" to "Sports Channels",
        "vip" to "VIP Channels",
        "playlists" to "M3U Playlists",
        "categories" to "Sports Categories",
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

    data class ChannelApiItem(
        @JsonProperty("is_playlist") val isPlaylist: Boolean? = false,
        @JsonProperty("isPlaylist") val isPlaylistCamel: Boolean? = false,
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
        @JsonProperty("playlist_url") val playlistUrl: String? = null,
        @JsonProperty("stream_links") val streamLinks: List<StreamLinkItem>? = null,
        @JsonProperty("Stream_links") val streamLinksCap: List<StreamLinkItem>? = null,
        @JsonProperty("streamLinks") val streamLinksCamel: List<StreamLinkItem>? = null,
        @JsonProperty("visible") val visible: Boolean? = true,
        @JsonProperty("Visible") val visibleCap: Boolean? = true
    ) {
        fun cleanName(): String? = listOf(name, nameCap, title, titleCap).firstOrNull { !it.isNullOrBlank() }?.trim()
        fun cleanLogo(): String? = listOf(logo, logoCap, logoUrl, image, imageCap).firstOrNull { !it.isNullOrBlank() }?.trim()
        fun isVisible(): Boolean = visible ?: visibleCap ?: true
        fun checkIsPlaylist(): Boolean = (isPlaylist == true) || (isPlaylistCamel == true)
        fun allStreamLinks(): List<StreamLinkItem> {
            val list = streamLinks ?: streamLinksCap ?: streamLinksCamel
            if (!list.isNullOrEmpty()) return list
            val direct = listOf(streamUrl, streamUrlCap, link, linkCap, url, urlCap, playlistUrl)
                .firstOrNull { !it.isNullOrBlank() }?.trim()
            return if (direct != null) {
                listOf(StreamLinkItem(link = direct, name = cleanName() ?: "Link 1"))
            } else emptyList()
        }
    }

    data class LoadData(
        val title: String,
        val poster: String?,
        val links: List<StreamLinkItem> = emptyList(),
        val playlistUrl: String? = null,
        val categoryFilter: String? = null
    )

    // --- Base URL & Settings ---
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

    private fun extractArrayNode(jsonText: String, candidateKeys: List<String>): JsonNode? {
        return try {
            val root = mapper.readTree(jsonText)
            if (root.isArray) return root
            if (root.isObject) {
                for (k in candidateKeys) {
                    val child = root.get(k)
                    if (child != null && child.isArray && child.size() > 0) {
                        return child
                    }
                }
                val fields = root.fields()
                while (fields.hasNext()) {
                    val entry = fields.next()
                    if (entry.value.isArray && entry.value.size() > 0) {
                        return entry.value
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun buildCard(title: String, dataJson: String, poster: String?): SearchResponse {
        return newMovieSearchResponse(title, dataJson, TvType.Live) {
            this.posterUrl = poster
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = resolveBaseUrl()
        val settings = getSettings()

        val items = when (request.data) {
            "live" -> {
                val url = buildFullUrl(base, settings?.liveEventApi) ?: "$base/live-events"
                fetchAndDecrypt(url)?.let { parseLiveEvents(it) } ?: emptyList()
            }
            "sports" -> {
                val url = buildFullUrl(base, settings?.channelApi) ?: "$base/channels"
                fetchAndDecrypt(url)?.let { parseChannelsOrPlaylists(it, false) } ?: emptyList()
            }
            "vip" -> {
                val url = buildFullUrl(base, settings?.vipChannelApi) ?: "$base/vip-channels"
                fetchAndDecrypt(url)?.let { parseChannelsOrPlaylists(it, false) } ?: emptyList()
            }
            "playlists" -> {
                // PlaylistItem endpoint (/playlists) + fallback to VIP/Category playlists
                val plJson = fetchAndDecrypt("$base/playlists")
                    ?: fetchAndDecrypt("$base/api/playlists")
                if (!plJson.isNullOrBlank()) {
                    parsePlaylistItems(plJson)
                } else {
                    emptyList()
                }
            }
            "categories" -> {
                val url = buildFullUrl(base, settings?.categoryApi) ?: "$base/categories"
                val catJson = fetchAndDecrypt(url)
                if (!catJson.isNullOrBlank()) parseCategoryItems(catJson) else getDefaultCategories()
            }
            "highlights" -> {
                val url = buildFullUrl(base, settings?.highlightApi) ?: "$base/highlights"
                fetchAndDecrypt(url)?.let { parseHighlights(it) } ?: emptyList()
            }
            else -> emptyList()
        }

        return newHomePageResponse(
            list = HomePageList(request.name, items, isHorizontalImages = true),
            hasNext = false
        )
    }

    private suspend fun fetchAndDecrypt(url: String): String? {
        return try {
            val raw = app.get(url, headers = apiHeaders).text.trim()
            if (raw.isBlank()) null else decryptIfNeeded(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseLiveEvents(jsonText: String): List<SearchResponse> {
        val items = mutableListOf<SearchResponse>()
        val arr = extractArrayNode(jsonText, listOf("events", "data", "items")) ?: return items
        val events: List<EventItem> = try {
            mapper.readValue(arr.toString())
        } catch (_: Exception) {
            emptyList()
        }

        events.forEach { ev ->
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
                val dataJson = mapper.writeValueAsString(LoadData(evTitle, poster, allLinks))
                items.add(buildCard(evTitle, dataJson, poster))
            }
        }
        return items
    }

    private fun parseChannelsOrPlaylists(jsonText: String, forcePlaylist: Boolean): List<SearchResponse> {
        val items = mutableListOf<SearchResponse>()
        val arr = extractArrayNode(
            jsonText,
            listOf("channels", "vip_channels", "playlists", "data", "items")
        ) ?: return items

        val channels: List<ChannelApiItem> = try {
            mapper.readValue(arr.toString())
        } catch (_: Exception) {
            emptyList()
        }

        channels.forEach { ch ->
            if (!ch.isVisible()) return@forEach
            val chTitle = ch.cleanName() ?: return@forEach
            val poster = ch.cleanLogo()
            val allLinks = ch.allStreamLinks()
            val firstUrl = allLinks.firstOrNull()?.cleanLink()

            val isPl = forcePlaylist || ch.checkIsPlaylist() ||
                (firstUrl != null && (firstUrl.endsWith(".m3u", true) || firstUrl.contains("playlist", true)))

            if (isPl && firstUrl != null) {
                val dataJson = mapper.writeValueAsString(LoadData(chTitle, poster, allLinks, playlistUrl = firstUrl))
                items.add(buildCard(chTitle, dataJson, poster))
            } else if (allLinks.isNotEmpty()) {
                val dataJson = mapper.writeValueAsString(LoadData(chTitle, poster, allLinks))
                items.add(buildCard(chTitle, dataJson, poster))
            }
        }
        return items
    }

    // Exact PlaylistItem model: id, name, playlist_url, logo_url
    private fun parsePlaylistItems(jsonText: String): List<SearchResponse> {
        val items = mutableListOf<SearchResponse>()
        val arr = extractArrayNode(jsonText, listOf("playlists", "data", "items")) ?: return items

        arr.forEach { node ->
            val name = listOf("name", "Name", "title", "Title")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
                ?: return@forEach

            val logo = listOf("logo_url", "logoUrl", "logo", "Logo", "image", "Image")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }

            val plUrl = listOf("playlist_url", "playlistUrl", "url", "link", "stream_url")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
                ?: return@forEach

            val dataJson = mapper.writeValueAsString(LoadData(name, logo, playlistUrl = plUrl))
            items.add(buildCard(name, dataJson, logo))
        }
        return items
    }

    // Exact CategoryItem model: id, name, logo_url
    private fun parseCategoryItems(jsonText: String): List<SearchResponse> {
        val items = mutableListOf<SearchResponse>()
        val arr = extractArrayNode(jsonText, listOf("categories", "data", "items")) ?: return items

        arr.forEach { node ->
            val catName = listOf("name", "category_name", "title", "cat_name", "Name")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
                ?: return@forEach

            val logo = listOf("logo_url", "logoUrl", "logo", "icon", "image", "img", "category_logo", "icon_url", "LogoUrl", "Logo")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }

            // Agar playlist_url bhi diya ho toh use bhi handle karein
            val directPl = listOf("playlist_url", "playlistUrl", "url", "link")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }

            val dataJson = mapper.writeValueAsString(
                LoadData(
                    title = catName,
                    poster = logo,
                    playlistUrl = directPl,
                    categoryFilter = catName
                )
            )
            items.add(buildCard(catName, dataJson, logo))
        }
        return items
    }

    private fun getDefaultCategories(): List<SearchResponse> {
        val defaults = listOf(
            "Cricket" to "https://i.ibb.co/spwHz5x9/cricket-wicket.webp",
            "Football" to "https://apkfolder.io/wp-content/uploads/2026/01/football-1.png",
            "Tennis" to "https://sportzfys.io/wp-content/uploads/2025/09/tennis-1.png",
            "Motorsport" to "https://cdn-icons-png.flaticon.com/512/2418/2418779.png",
            "Boxing" to "https://sportzfy.io/wp-content/uploads/2025/09/boxing-gloves-1-1.png",
            "Baseball" to "https://sportzfy.io/wp-content/uploads/2025/09/baseball.png",
            "American football" to "https://img.sofascore.com/api/v1/unique-tournament/11208/image/dark"
        )
        return defaults.map { (catName, logo) ->
            val dataJson = mapper.writeValueAsString(LoadData(catName, logo, categoryFilter = catName))
            buildCard(catName, dataJson, logo)
        }
    }

    // Exact HighlightItem model: title, thumbnail_url/thumbnail, embed/video_url, streams, videos
    private fun parseHighlights(jsonText: String): List<SearchResponse> {
        val items = mutableListOf<SearchResponse>()
        val arr = extractArrayNode(
            jsonText,
            listOf("matches", "videos", "data", "highlights", "items")
        ) ?: return items

        arr.forEach { node ->
            val title = listOf("title", "name", "match", "Title", "Name")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
                ?: return@forEach

            val poster = listOf("thumbnail_url", "thumbnail", "image", "cover", "poster", "Thumbnail")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }

            val collectedLinks = mutableListOf<StreamLinkItem>()

            // Direct embed / video_url
            val directVideo = listOf("embed", "video_url", "url", "link", "stream_url", "m3u8_url")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
            if (directVideo != null) {
                collectedLinks.add(StreamLinkItem(link = directVideo, name = "Highlight"))
            }

            // "streams" & "videos" arrays (HighlightVideoItem)
            for (arrKey in listOf("streams", "videos", "stream_links", "links")) {
                val subArr = node.get(arrKey)
                if (subArr != null && subArr.isArray) {
                    subArr.forEachIndexed { idx, vNode ->
                        val vUrl = listOf("url", "link", "embed", "video_url", "stream_url", "m3u8_url")
                            .firstNotNullOfOrNull { vNode.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
                        val vName = listOf("title", "name", "label", "quality")
                            .firstNotNullOfOrNull { vNode.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
                            ?: "Video ${idx + 1}"
                        if (vUrl != null) {
                            collectedLinks.add(StreamLinkItem(link = vUrl, name = vName))
                        }
                    }
                }
            }

            if (collectedLinks.isNotEmpty()) {
                val dataJson = mapper.writeValueAsString(LoadData(title, poster, collectedLinks))
                items.add(buildCard(title, dataJson, poster))
            }
        }
        return items
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val base = resolveBaseUrl()
        val settings = getSettings()
        val results = mutableListOf<SearchResponse>()

        fetchAndDecrypt(buildFullUrl(base, settings?.liveEventApi) ?: "$base/live-events")?.let {
            results.addAll(parseLiveEvents(it).filter { r -> r.name.contains(query, ignoreCase = true) })
        }
        fetchAndDecrypt(buildFullUrl(base, settings?.channelApi) ?: "$base/channels")?.let {
            results.addAll(parseChannelsOrPlaylists(it, false).filter { r -> r.name.contains(query, ignoreCase = true) })
        }
        fetchAndDecrypt(buildFullUrl(base, settings?.vipChannelApi) ?: "$base/vip-channels")?.let {
            results.addAll(parseChannelsOrPlaylists(it, false).filter { r -> r.name.contains(query, ignoreCase = true) })
        }
        fetchAndDecrypt("$base/playlists")?.let {
            results.addAll(parsePlaylistItems(it).filter { r -> r.name.contains(query, ignoreCase = true) })
        }
        fetchAndDecrypt(buildFullUrl(base, settings?.highlightApi) ?: "$base/highlights")?.let {
            results.addAll(parseHighlights(it).filter { r -> r.name.contains(query, ignoreCase = true) })
        }

        return results.distinctBy { it.name }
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
        val base = resolveBaseUrl()
        val settings = getSettings()

        // 1. Category Filter (e.g., Cricket, Football, Tennis) -> us category ke saare live events ke links dikhayein
        val catFilter = parsed?.categoryFilter
        if (!catFilter.isNullOrBlank() && parsed.playlistUrl.isNullOrBlank()) {
            val liveUrl = buildFullUrl(base, settings?.liveEventApi) ?: "$base/live-events"
            val liveJson = fetchAndDecrypt(liveUrl)
            if (!liveJson.isNullOrBlank()) {
                val arr = extractArrayNode(liveJson, listOf("events", "data", "items"))
                if (arr != null) {
                    val events: List<EventItem> = try { mapper.readValue(arr.toString()) } catch (_: Exception) { emptyList() }
                    val matched = events.filter {
                        it.cat.equals(catFilter, ignoreCase = true) ||
                            it.title?.contains(catFilter, ignoreCase = true) == true
                    }
                    matched.forEach { ev ->
                        ev.channelsData?.forEach { cd ->
                            cd.resolveLinks().forEach { sl ->
                                val linkUrl = sl.cleanLink() ?: return@forEach
                                callback.invoke(
                                    newExtractorLink(
                                        source = name,
                                        name = "${ev.title} - ${sl.cleanName()}",
                                        url = linkUrl,
                                        type = if (linkUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                                    ) {
                                        this.headers = apiHeaders
                                        this.quality = Qualities.Unknown.value
                                    }
                                )
                            }
                        }
                    }
                    if (matched.isNotEmpty()) return true
                }
            }
        }

        // 2. M3U Playlist / VIP Playlist URL resolution
        val playlistUrl = parsed?.playlistUrl
        if (!playlistUrl.isNullOrBlank()) {
            val fullPlaylistUrl = buildFullUrl(base, playlistUrl) ?: playlistUrl
            val decrypted = fetchAndDecrypt(fullPlaylistUrl)
            if (!decrypted.isNullOrBlank()) {
                if (decrypted.contains("#EXTM3U") || decrypted.contains("#EXTINF")) {
                    val m3uLinks = parseM3uPlaylist(decrypted)
                    if (m3uLinks.isNotEmpty()) {
                        m3uLinks.forEach { (chName, chStream) ->
                            callback.invoke(
                                newExtractorLink(
                                    source = name,
                                    name = chName,
                                    url = chStream,
                                    type = if (chStream.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                                ) {
                                    this.headers = apiHeaders
                                    this.quality = Qualities.Unknown.value
                                }
                            )
                        }
                        return true
                    }
                } else {
                    val arr = extractArrayNode(decrypted, listOf("channels", "data", "items"))
                    if (arr != null) {
                        val subChannels: List<ChannelApiItem> = try { mapper.readValue(arr.toString()) } catch (_: Exception) { emptyList() }
                        subChannels.forEach { sc ->
                            val scName = sc.cleanName() ?: "Channel"
                            sc.allStreamLinks().forEach { sl ->
                                val linkUrl = sl.cleanLink() ?: return@forEach
                                callback.invoke(
                                    newExtractorLink(
                                        source = name,
                                        name = "$scName - ${sl.cleanName()}",
                                        url = linkUrl,
                                        type = if (linkUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                                    ) {
                                        this.headers = apiHeaders
                                        this.quality = Qualities.Unknown.value
                                    }
                                )
                            }
                        }
                        if (subChannels.isNotEmpty()) return true
                    }
                }
            }
        }

        // 3. Direct Stream Links + TokenApi resolution
        val links = parsed?.links?.takeIf { it.isNotEmpty() }
            ?: listOf(StreamLinkItem(link = data, name = name))

        links.forEach { item ->
            var finalUrl = item.cleanLink() ?: return@forEach
            val tokenApiUrl = item.cleanTokenApi()

            if (!tokenApiUrl.isNullOrBlank() && tokenApiUrl.startsWith("http")) {
                val decryptedTokenResp = fetchAndDecrypt(tokenApiUrl)
                if (!decryptedTokenResp.isNullOrBlank()) {
                    val urlMatch = Regex("""https?://[^\s"'<>]+""").find(decryptedTokenResp)?.value
                    if (!urlMatch.isNullOrBlank()) {
                        finalUrl = urlMatch
                    }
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

    private fun parseM3uPlaylist(m3uContent: String): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        var currentTitle = "Channel"
        m3uContent.lines().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                val commaIdx = line.lastIndexOf(',')
                if (commaIdx != -1 && commaIdx < line.length - 1) {
                    currentTitle = line.substring(commaIdx + 1).trim()
                }
            } else if (line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true)) {
                result.add(currentTitle to line)
                currentTitle = "Channel"
            }
        }
        return result
    }

    private fun decryptIfNeeded(rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("{") || trimmed.startsWith("[") || trimmed.startsWith("#EXT")) {
            return trimmed
        }
        val decrypted = decryptDoubleSecureData(trimmed).trim()
        return if (decrypted.startsWith("{") || decrypted.startsWith("[") || decrypted.startsWith("#EXT")) decrypted else trimmed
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

