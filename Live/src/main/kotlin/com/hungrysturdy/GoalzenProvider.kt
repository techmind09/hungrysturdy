package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import java.net.URLDecoder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class GoalzenProvider : MainAPI() {
    override var mainUrl = "https://goalzen.tel"
    override var name = "Goalzen"
    override val hasMainPage = true
    override var lang = "en"
    override val supportedTypes = setOf(TvType.Live, TvType.TvSeries)

    private val mapper = jacksonObjectMapper()

    private val apiHeaders = mapOf(
        "x-api-key" to "goalzen_secret_2311",
        "User-Agent" to "okhttp/4.12.0"
    )

    private val defaultStreamHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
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

    data class M3uChannelParsed(
        val title: String,
        val links: List<String>,
        val logo: String?,
        val group: String?,
        val licenseKey: String?
    )

    data class LoadData(
        val title: String,
        val poster: String?,
        val links: List<StreamLinkItem> = emptyList(),
        val playlistUrl: String? = null,
        val categoryFilter: String? = null
    )

    private suspend fun resolveBaseUrl(): String {
        try {
            val res = app.post(
                firebaseFetchUrl,
                headers = mapOf("Content-Type" to "application/json"),
                json = firebasePayload,
                timeout = 8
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

    private suspend fun getSettings(base: String): SettingsResponse? {
        cachedSettings?.let { return it }
        val settingsUrl = "${base.trimEnd('/')}/settings"
        return try {
            val raw = app.get(settingsUrl, headers = apiHeaders, timeout = 8).text.trim()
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

    private fun cleanPosterUrl(url: String?): String? {
        val trimmed = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return if (trimmed.startsWith("http://", ignoreCase = true)) {
            trimmed.replaceFirst("http://", "https://", ignoreCase = true)
        } else trimmed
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

    private fun buildCard(title: String, dataJson: String, poster: String?, isSeries: Boolean = false): SearchResponse {
        val safePoster = cleanPosterUrl(poster)
        return if (isSeries) {
            newTvSeriesSearchResponse(title, dataJson, TvType.TvSeries) {
                this.posterUrl = safePoster
            }
        } else {
            newMovieSearchResponse(title, dataJson, TvType.Live) {
                this.posterUrl = safePoster
            }
        }
    }

    private suspend fun fetchFirstValid(urls: List<String>): String? {
        for (u in urls.distinct()) {
            try {
                val raw = app.get(u, headers = apiHeaders, timeout = 10).text.trim()
                if (raw.isNotBlank()) {
                    val dec = decryptIfNeeded(raw)
                    if (dec.startsWith("{") || dec.startsWith("[") || dec.startsWith("#EXT")) {
                        return dec
                    }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = resolveBaseUrl()
        val settings = getSettings(base)

        val items = when (request.data) {
            "live" -> {
                val candidates = listOfNotNull(
                    buildFullUrl(base, settings?.liveEventApi),
                    "$base/live-events",
                    "$base/api/live-events",
                    "$base/events"
                )
                fetchFirstValid(candidates)?.let { parseLiveEvents(it) } ?: emptyList()
            }
            "sports" -> {
                val candidates = listOfNotNull(
                    buildFullUrl(base, settings?.channelApi),
                    "$base/channels",
                    "$base/api/channels",
                    "$base/sports-channels"
                )
                fetchFirstValid(candidates)?.let { parseChannelsOrPlaylists(it, onlyPlaylists = false) } ?: emptyList()
            }
            "vip" -> {
                val candidates = listOfNotNull(
                    buildFullUrl(base, settings?.vipChannelApi),
                    "$base/vip-channels",
                    "$base/api/vip-channels",
                    "$base/vip"
                )
                fetchFirstValid(candidates)?.let { parseChannelsOrPlaylists(it, onlyPlaylists = false) } ?: emptyList()
            }
            "playlists" -> {
                val combined = mutableListOf<SearchResponse>()
                val candidates = listOfNotNull(
                    buildFullUrl(base, settings?.categoryApi),
                    "$base/playlists",
                    "$base/api/playlists"
                )
                fetchFirstValid(candidates)?.let { combined.addAll(parsePlaylistItems(it)) }

                fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.vipChannelApi), "$base/vip-channels"))?.let {
                    combined.addAll(parseChannelsOrPlaylists(it, onlyPlaylists = true))
                }
                fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.channelApi), "$base/channels"))?.let {
                    combined.addAll(parseChannelsOrPlaylists(it, onlyPlaylists = true))
                }
                combined.distinctBy { it.name }
            }
            "categories" -> {
                getSportsCategories()
            }
            "highlights" -> {
                val candidates = listOfNotNull(
                    buildFullUrl(base, settings?.highlightApi),
                    "$base/highlights",
                    "$base/api/highlights"
                )
                fetchFirstValid(candidates)?.let { parseHighlights(it) } ?: emptyList()
            }
            else -> emptyList()
        }

        return newHomePageResponse(
            list = HomePageList(request.name, items, isHorizontalImages = true),
            hasNext = false
        )
    }

    private suspend fun fetchPlaylistContent(url: String, base: String): String? {
        val (cleanUrl, parsedHeaders) = parseStreamHeaders(url)
        if (cleanUrl.startsWith(base, ignoreCase = true) || cleanUrl.contains("goalzen", ignoreCase = true)) {
            val authRes = fetchFirstValid(listOf(cleanUrl))
            if (!authRes.isNullOrBlank()) return authRes
        }
        try {
            val raw = app.get(cleanUrl, headers = parsedHeaders, timeout = 12).text.trim()
            if (raw.isNotBlank() && !raw.startsWith("<!DOCTYPE", true) && !raw.startsWith("<html", true)) {
                return decryptIfNeeded(raw)
            }
        } catch (_: Exception) {
        }
        return fetchFirstValid(listOf(cleanUrl))
    }

    private fun parseLiveEvents(jsonText: String): List<SearchResponse> {
        val items = mutableListOf<SearchResponse>()
        val arr = extractArrayNode(jsonText, listOf("events", "data", "items")) ?: return items
        val events: List<EventItem> = try { mapper.readValue(arr.toString()) } catch (_: Exception) { emptyList() }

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

            val dataJson = mapper.writeValueAsString(LoadData(evTitle, poster, allLinks))
            items.add(buildCard(evTitle, dataJson, poster, isSeries = false))
        }
        return items
    }

    private fun parseChannelsOrPlaylists(jsonText: String, onlyPlaylists: Boolean): List<SearchResponse> {
        val items = mutableListOf<SearchResponse>()
        val arr = extractArrayNode(
            jsonText,
            listOf("channels", "vip_channels", "playlists", "data", "items")
        ) ?: return items

        val channels: List<ChannelApiItem> = try { mapper.readValue(arr.toString()) } catch (_: Exception) { emptyList() }

        channels.forEach { ch ->
            if (!ch.isVisible()) return@forEach
            val chTitle = ch.cleanName() ?: return@forEach
            val poster = ch.cleanLogo()
            val allLinks = ch.allStreamLinks()
            val firstUrl = allLinks.firstOrNull()?.cleanLink()

            val isPl = ch.checkIsPlaylist() ||
                (firstUrl != null && (firstUrl.endsWith(".m3u", true) || firstUrl.contains("playlist", true)))

            if (onlyPlaylists && !isPl) return@forEach

            if (isPl && firstUrl != null) {
                val dataJson = mapper.writeValueAsString(LoadData(chTitle, poster, allLinks, playlistUrl = firstUrl))
                items.add(buildCard(chTitle, dataJson, poster, isSeries = true))
            } else {
                val dataJson = mapper.writeValueAsString(LoadData(chTitle, poster, allLinks))
                items.add(buildCard(chTitle, dataJson, poster, isSeries = false))
            }
        }
        return items
    }

    private fun parsePlaylistItems(jsonText: String): List<SearchResponse> {
        val items = mutableListOf<SearchResponse>()
        val arr = extractArrayNode(jsonText, listOf("playlists", "categories", "data", "items")) ?: return items

        arr.forEach { node ->
            val name = listOf("name", "Name", "title", "Title", "category_name")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
                ?: return@forEach

            val logo = listOf("logo_url", "logoUrl", "logo", "Logo", "image", "Image", "icon")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }

            val plUrl = listOf("playlist_url", "playlistUrl", "url", "Url", "link", "Link", "stream_url", "api")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
                ?: return@forEach

            val dataJson = mapper.writeValueAsString(LoadData(name, logo, playlistUrl = plUrl))
            items.add(buildCard(name, dataJson, logo, isSeries = true))
        }
        return items
    }

    private fun getSportsCategories(): List<SearchResponse> {
        val categories = listOf(
            "Cricket" to "https://i.ibb.co/spwHz5x9/cricket-wicket.webp",
            "Football" to "https://cdn-icons-png.flaticon.com/512/53/53283.png",
            "Tennis" to "https://sportzfys.io/wp-content/uploads/2025/09/tennis-1.png",
            "Motorsport" to "https://cdn-icons-png.flaticon.com/512/2418/2418779.png",
            "Boxing" to "https://sportzfy.io/wp-content/uploads/2025/09/boxing-gloves-1-1.png",
            "Baseball" to "https://sportzfy.io/wp-content/uploads/2025/09/baseball.png",
            "American football" to "https://img.sofascore.com/api/v1/unique-tournament/11208/image/dark"
        )
        return categories.map { (catName, logo) ->
            val dataJson = mapper.writeValueAsString(LoadData(catName, logo, categoryFilter = catName))
            buildCard(catName, dataJson, logo, isSeries = true)
        }
    }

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

            val directVideo = listOf("embed", "video_url", "url", "link", "stream_url", "m3u8_url")
                .firstNotNullOfOrNull { node.get(it)?.asText()?.takeIf { s -> s.isNotBlank() } }
            if (directVideo != null) {
                collectedLinks.add(StreamLinkItem(link = directVideo, name = "Highlight"))
            }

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

            val dataJson = mapper.writeValueAsString(LoadData(title, poster, collectedLinks))
            items.add(buildCard(title, dataJson, poster, isSeries = false))
        }
        return items
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val base = resolveBaseUrl()
        val settings = getSettings(base)
        val results = mutableListOf<SearchResponse>()

        fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.liveEventApi), "$base/live-events"))?.let {
            results.addAll(parseLiveEvents(it).filter { r -> r.name.contains(query, ignoreCase = true) })
        }
        fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.channelApi), "$base/channels"))?.let {
            results.addAll(parseChannelsOrPlaylists(it, false).filter { r -> r.name.contains(query, ignoreCase = true) })
        }
        fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.vipChannelApi), "$base/vip-channels"))?.let {
            results.addAll(parseChannelsOrPlaylists(it, false).filter { r -> r.name.contains(query, ignoreCase = true) })
        }
        fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.categoryApi), "$base/playlists"))?.let {
            results.addAll(parsePlaylistItems(it).filter { r -> r.name.contains(query, ignoreCase = true) })
        }
        fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.highlightApi), "$base/highlights"))?.let {
            results.addAll(parseHighlights(it).filter { r -> r.name.contains(query, ignoreCase = true) })
        }

        return results.distinctBy { it.name }
    }

    override suspend fun load(url: String): LoadResponse {
        val parsed = AppUtils.tryParseJson<LoadData>(url)
        val title = parsed?.title ?: "Live Stream"
        val base = resolveBaseUrl()
        val settings = getSettings(base)

        val playlistUrl = parsed?.playlistUrl
        if (!playlistUrl.isNullOrBlank()) {
            val fullPlUrl = buildFullUrl(base, playlistUrl) ?: playlistUrl
            val content = fetchPlaylistContent(fullPlUrl, base) ?: ""
            val episodes = mutableListOf<Episode>()

            if (content.contains("#EXTM3U", true) || content.contains("#EXTINF", true) || content.lines().any { it.trim().startsWith("http", true) }) {
                val m3uChannels = parseM3uFull(content)
                m3uChannels.forEachIndexed { idx, ch ->
                    val linkItems = ch.links.mapIndexed { sIdx, rawLink ->
                        val labelBase = if (ch.links.size == 1) ch.title else "Server ${sIdx + 1}"
                        val label = if (!ch.licenseKey.isNullOrBlank()) "$labelBase [ClearKey]" else labelBase
                        StreamLinkItem(link = rawLink, name = label)
                    }
                    val epPayload = mapper.writeValueAsString(
                        LoadData(title = ch.title, poster = cleanPosterUrl(ch.logo ?: parsed.poster), links = linkItems)
                    )
                    episodes.add(
                        newEpisode(epPayload) {
                            this.name = ch.title
                            this.episode = idx + 1
                            this.posterUrl = cleanPosterUrl(ch.logo ?: parsed.poster)
                        }
                    )
                }
            } else {
                val arr = extractArrayNode(content, listOf("channels", "vip_channels", "playlists", "data", "items"))
                if (arr != null) {
                    val subChannels: List<ChannelApiItem> = try { mapper.readValue(arr.toString()) } catch (_: Exception) { emptyList() }
                    subChannels.forEachIndexed { idx, sc ->
                        val scName = sc.cleanName() ?: "Channel ${idx + 1}"
                        val scLinks = sc.allStreamLinks()
                        if (scLinks.isNotEmpty()) {
                            val epPayload = mapper.writeValueAsString(
                                LoadData(scName, cleanPosterUrl(sc.cleanLogo() ?: parsed.poster), scLinks)
                            )
                            episodes.add(
                                newEpisode(epPayload) {
                                    this.name = scName
                                    this.episode = idx + 1
                                    this.posterUrl = cleanPosterUrl(sc.cleanLogo() ?: parsed.poster)
                                }
                            )
                        }
                    }
                }
            }

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = cleanPosterUrl(parsed.poster)
            }
        }

        val catFilter = parsed?.categoryFilter
        if (!catFilter.isNullOrBlank()) {
            val episodes = mutableListOf<Episode>()
            val keywords = getCategoryKeywords(catFilter)

            fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.liveEventApi), "$base/live-events"))?.let { liveJson ->
                val arr = extractArrayNode(liveJson, listOf("events", "data", "items"))
                if (arr != null) {
                    val events: List<EventItem> = try { mapper.readValue(arr.toString()) } catch (_: Exception) { emptyList() }
                    events.filter { ev ->
                        keywords.any { kw ->
                            ev.cat.equals(kw, true) ||
                                ev.cat?.contains(kw, true) == true ||
                                ev.title?.contains(kw, true) == true
                        }
                    }.forEach { ev ->
                        val evLinks = ev.channelsData?.flatMap { it.resolveLinks() } ?: emptyList()
                        val epPayload = mapper.writeValueAsString(
                            LoadData(ev.title ?: catFilter, cleanPosterUrl(ev.image ?: parsed.poster), evLinks)
                        )
                        episodes.add(
                            newEpisode(epPayload) {
                                this.name = ev.title ?: catFilter
                                this.episode = episodes.size + 1
                                this.posterUrl = cleanPosterUrl(ev.image ?: parsed.poster)
                            }
                        )
                    }
                }
            }

            fetchFirstValid(listOfNotNull(buildFullUrl(base, settings?.channelApi), "$base/channels"))?.let { chJson ->
                val arr = extractArrayNode(chJson, listOf("channels", "data", "items"))
                if (arr != null) {
                    val channels: List<ChannelApiItem> = try { mapper.readValue(arr.toString()) } catch (_: Exception) { emptyList() }
                    channels.filter { ch ->
                        val n = ch.cleanName() ?: ""
                        keywords.any { kw -> n.contains(kw, true) }
                    }.forEach { ch ->
                        val chName = ch.cleanName() ?: return@forEach
                        val chLinks = ch.allStreamLinks()
                        val epPayload = mapper.writeValueAsString(
                            LoadData(chName, cleanPosterUrl(ch.cleanLogo() ?: parsed.poster), chLinks)
                        )
                        episodes.add(
                            newEpisode(epPayload) {
                                this.name = chName
                                this.episode = episodes.size + 1
                                this.posterUrl = cleanPosterUrl(ch.cleanLogo() ?: parsed.poster)
                            }
                        )
                    }
                }
            }

            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = cleanPosterUrl(parsed.poster)
            }
        }

        return newLiveStreamLoadResponse(
            name = title,
            url = url,
            dataUrl = url
        ) {
            this.posterUrl = cleanPosterUrl(parsed?.poster)
        }
    }

    private fun getCategoryKeywords(catName: String): List<String> {
        return when (catName.lowercase()) {
            "cricket" -> listOf("cricket", "ipl", "t20", "odi", "test", "psl", "bbl", "icc", "willow", "cric", "star sports")
            "football" -> listOf("football", "soccer", "premier league", "la liga", "champions", "uefa", "fifa", "serie a", "bundesliga", "bein", "tnt", "sky sports")
            "tennis" -> listOf("tennis", "atp", "wta", "wimbledon", "open", "tennis channel")
            "motorsport" -> listOf("motorsport", "f1", "formula", "motogp", "nascar", "racing")
            "boxing" -> listOf("boxing", "ufc", "mma", "fight", "wwe", "raw", "nxt", "smackdown")
            "baseball" -> listOf("baseball", "mlb", "espn")
            "american football" -> listOf("american football", "nfl", "redzone", "college football", "ncaa")
            else -> listOf(catName)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val parsed = AppUtils.tryParseJson<LoadData>(data)
        val links = parsed?.links?.takeIf { it.isNotEmpty() }
            ?: listOf(StreamLinkItem(link = data, name = name))

        links.forEach { item ->
            var rawUrl = item.cleanLink() ?: return@forEach
            val tokenApiUrl = item.cleanTokenApi()

            if (!tokenApiUrl.isNullOrBlank() && tokenApiUrl.startsWith("http")) {
                val decryptedTokenResp = fetchFirstValid(listOf(tokenApiUrl))
                if (!decryptedTokenResp.isNullOrBlank()) {
                    val urlMatch = Regex("""https?://[^\s"'<>]+""").find(decryptedTokenResp)?.value
                    if (!urlMatch.isNullOrBlank()) {
                        rawUrl = urlMatch
                    }
                }
            }

            var (cleanStreamUrl, parsedHeaders) = parseStreamHeaders(rawUrl)

            val streamType = item.cleanType()?.lowercase() ?: ""
            val looksLikeDirectMedia = streamType.contains("m3u8") || streamType.contains("hls") ||
                streamType.contains("dash") || streamType.contains("mpd") ||
                cleanStreamUrl.contains(".m3u8", true) || cleanStreamUrl.contains(".mpd", true) ||
                cleanStreamUrl.contains(".mp4", true) || cleanStreamUrl.contains(".ts", true)

            if (!looksLikeDirectMedia && cleanStreamUrl.startsWith("http")) {
                try {
                    val pageText = app.get(cleanStreamUrl, headers = parsedHeaders, timeout = 10).text
                    val extracted = Regex("""https?://[^\s"'<>\\]+\.(?:m3u8|mpd)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
                        .find(pageText)?.value
                    if (!extracted.isNullOrBlank()) {
                        val updatedHeaders = parsedHeaders.toMutableMap()
                        if (!updatedHeaders.containsKey("Referer")) {
                            updatedHeaders["Referer"] = cleanStreamUrl
                        }
                        cleanStreamUrl = extracted
                        parsedHeaders = updatedHeaders
                    }
                } catch (_: Exception) {
                }
            }

            val linkType = when {
                streamType.contains("dash") || streamType.contains("mpd") || cleanStreamUrl.contains(".mpd", ignoreCase = true) ->
                    ExtractorLinkType.DASH
                streamType.contains("m3u8") || streamType.contains("hls") || cleanStreamUrl.contains(".m3u8", ignoreCase = true) ->
                    ExtractorLinkType.M3U8
                else -> ExtractorLinkType.VIDEO
            }

            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = item.cleanName(),
                    url = cleanStreamUrl,
                    type = linkType
                ) {
                    this.referer = parsedHeaders["Referer"] ?: ""
                    this.headers = parsedHeaders
                    this.quality = Qualities.Unknown.value
                }
            )
        }
        return true
    }

    private fun parseStreamHeaders(rawLink: String): Pair<String, Map<String, String>> {
        if (!rawLink.contains("|")) {
            return rawLink.trim() to defaultStreamHeaders
        }
        val parts = rawLink.split("|")
        val cleanUrl = parts[0].trim()
        val headersMap = defaultStreamHeaders.toMutableMap()

        for (i in 1 until parts.size) {
            val segment = parts[i].trim()
            if (segment.isBlank()) continue
            segment.split("&").forEach { kvRaw ->
                val kv = kvRaw.split("=", limit = 2)
                if (kv.size == 2) {
                    val key = kv[0].trim()
                    var value = kv[1].trim()
                    try {
                        value = URLDecoder.decode(value, "UTF-8")
                    } catch (_: Exception) {
                    }
                    when {
                        key.equals("Referer", true) || key.equals("Referrer", true) -> headersMap["Referer"] = value
                        key.equals("Origin", true) -> headersMap["Origin"] = value
                        key.equals("User-Agent", true) -> headersMap["User-Agent"] = value
                        key.equals("Cookie", true) -> headersMap["Cookie"] = value
                        key.equals("Authorization", true) -> headersMap["Authorization"] = value
                    }
                }
            }
        }
        return cleanUrl to headersMap
    }

    private fun parseM3uFull(m3uContent: String): List<M3uChannelParsed> {
        val channels = mutableListOf<M3uChannelParsed>()
        val logoDoubleQuote = Regex("""tvg-logo="([^"]+)"""", RegexOption.IGNORE_CASE)
        val logoSingleQuote = Regex("""tvg-logo='([^']+)'""", RegexOption.IGNORE_CASE)
        val groupRegex = Regex("""group-title="([^"]+)"""", RegexOption.IGNORE_CASE)
        val nameRegex = Regex("""tvg-name="([^"]+)"""", RegexOption.IGNORE_CASE)

        var currentTitle = ""
        var currentLogo: String? = null
        var currentGroup: String? = null
        var currentLicense: String? = null
        var currentUa: String? = null
        var currentRef: String? = null
        var currentOrigin: String? = null
        val currentLinks = mutableListOf<String>()

        fun flush() {
            if (currentLinks.isNotEmpty()) {
                val title = currentTitle.ifBlank { "Channel ${channels.size + 1}" }
                val processedLinks = currentLinks.map { link ->
                    var res = link
                    if (currentUa != null && !res.contains("User-Agent=", true)) {
                        res += (if (res.contains("|")) "&User-Agent=" else "|User-Agent=") + currentUa
                    }
                    if (currentRef != null && !res.contains("Referer=", true)) {
                        res += (if (res.contains("|")) "&Referer=" else "|Referer=") + currentRef
                    }
                    if (currentOrigin != null && !res.contains("Origin=", true)) {
                        res += (if (res.contains("|")) "&Origin=" else "|Origin=") + currentOrigin
                    }
                    res
                }
                channels.add(M3uChannelParsed(title, processedLinks, currentLogo, currentGroup, currentLicense))
            }
            currentTitle = ""
            currentLogo = null
            currentGroup = null
            currentLicense = null
            currentUa = null
            currentRef = null
            currentOrigin = null
            currentLinks.clear()
        }

        m3uContent.lines().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF:", true) -> {
                    flush()
                    currentLogo = logoDoubleQuote.find(line)?.groupValues?.getOrNull(1)
                        ?: logoSingleQuote.find(line)?.groupValues?.getOrNull(1)
                    currentGroup = groupRegex.find(line)?.groupValues?.getOrNull(1)
                    val commaIdx = line.lastIndexOf(',')
                    currentTitle = if (commaIdx != -1 && commaIdx < line.length - 1) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        nameRegex.find(line)?.groupValues?.getOrNull(1) ?: ""
                    }
                }
                line.startsWith("#EXTGRP:", true) -> {
                    if (currentGroup == null) currentGroup = line.substringAfter(":").trim()
                }
                line.startsWith("#KODIPROP:", true) || line.startsWith("#EXTVLCOPT:", true) -> {
                    val kv = line.substringAfter(":").split("=", limit = 2)
                    if (kv.size == 2) {
                        val k = kv[0].trim().lowercase()
                        val v = kv[1].trim()
                        when {
                            k.contains("license_key") || k.contains("clearkey") -> currentLicense = v
                            k.contains("user-agent") -> currentUa = v
                            k.contains("referrer") || k.contains("referer") -> currentRef = v
                            k.contains("origin") -> currentOrigin = v
                        }
                    }
                }
                line.isNotEmpty() && !line.startsWith("#") -> {
                    currentLinks.add(line)
                }
            }
        }
        flush()
        return channels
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

