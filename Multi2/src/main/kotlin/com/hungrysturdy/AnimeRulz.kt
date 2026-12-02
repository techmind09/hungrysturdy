package com.hungrysturdy

import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import java.net.URI
import java.net.URLEncoder

class AnimeRulz : MainAPI() {
    override var mainUrl = "https://animerulz.co.in"
    override var name = "AnimeRulz"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA
    )

    private val dataApiUrl = "https://data.streamindia.co.in"
    private val watchDataUrl = "https://animerulz.watch/data/anime_details.json"

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36",
        "Referer" to "$mainUrl/",
        "Origin" to mainUrl,
        "Accept" to "application/json, text/plain, */*"
    )

    @Volatile private var cachedHomeJson: String? = null
    @Volatile private var cachedHomeTime: Long = 0L
    @Volatile private var posterByAnimeId: Map<String, String> = emptyMap()
    @Volatile private var posterByAnilistId: Map<String, String> = emptyMap()

    private suspend fun getHomeJsonCached(): String? {
        val now = System.currentTimeMillis()
        val existing = cachedHomeJson
        if (existing != null && now - cachedHomeTime < 30_000L) return existing

        val response = runCatching {
            app.get("$mainUrl/api/reanime/home", headers = headers)
        }.getOrNull() ?: return existing

        if (response.code != 200) return existing
        val body = response.text.trim()
        if (body.isBlank() || (!body.startsWith("{") && !body.startsWith("["))) return existing

        val root = runCatching { parseJson<JsonNode>(body) }.getOrNull() ?: return existing
        indexPosters(root)

        val localFeed = runCatching { app.get(watchDataUrl, headers = headers).text }.getOrNull()
        if (!localFeed.isNullOrBlank()) {
            runCatching { parseJson<JsonNode>(localFeed) }.getOrNull()?.let { indexPosters(it) }
        }

        cachedHomeJson = body
        cachedHomeTime = now
        return body
    }

    private fun indexPosters(node: JsonNode) {
        val byId = posterByAnimeId.toMutableMap()
        val byAnilist = posterByAnilistId.toMutableMap()

        fun scan(n: JsonNode, depth: Int) {
            if (depth > 8) return
            if (n.isObject) {
                val id = firstNonBlank(
                    n.path("anime_id").asText(""),
                    n.path("reanime_id").asText(""),
                    n.path("slug").asText("")
                )
                val anilist = firstNonBlank(
                    n.path("anilist_id").asText(""),
                    n.path("anilistId").asText("")
                )
                val img = extractImageUrl(
                    n,
                    listOf(
                        "cover_image_url",
                        "image_url",
                        "mobile_background_url",
                        "desktop_background_url",
                        "cover_image",
                        "coverImage",
                        "poster",
                        "image",
                        "cover"
                    )
                )
                if (!img.isNullOrBlank()) {
                    if (id.isNotBlank()) byId.putIfAbsent(id, img)
                    if (anilist.isNotBlank()) byAnilist.putIfAbsent(anilist, img)
                }
                val fields = n.fields()
                while (fields.hasNext()) {
                    scan(fields.next().value, depth + 1)
                }
            } else if (n.isArray) {
                for (item in n) {
                    scan(item, depth + 1)
                }
            }
        }

        scan(node, 0)
        posterByAnimeId = byId
        posterByAnilistId = byAnilist
    }

    private suspend fun lookupPoster(slug: String, anilistId: String): String? {
        if (posterByAnimeId.isEmpty() && posterByAnilistId.isEmpty()) {
            getHomeJsonCached()
        }
        return posterByAnimeId[slug] ?: posterByAnilistId[anilistId]
    }

    private val supportedLanguages = linkedMapOf(
        "hindi" to "Hindi",
        "tamil" to "Tamil",
        "telugu" to "Telugu",
        "malayalam" to "Malayalam",
        "kannada" to "Kannada",
        "bengali" to "Bengali",
        "english" to "English",
        "japanese" to "Japanese (Sub)"
    )

    override val mainPage = mainPageOf(
        "home:indian_fresh_drops" to "Fresh Hi / Ta / Te Drops",
        "category:latest-aired" to "Latest Aired",
        "home:latest_episodes" to "Latest Episodes",
        "home:new_on_site" to "New on Site",
        "home:hero" to "Spotlight & Trending",
        "home:schedule" to "Weekly Schedule",
        "lang:hindi" to "Anime in Hindi",
        "lang:tamil" to "Anime in Tamil",
        "lang:telugu" to "Anime in Telugu",
        "lang:malayalam" to "Anime in Malayalam",
        "lang:kannada" to "Anime in Kannada",
        "lang:bengali" to "Anime in Bengali",
        "lang:english" to "Anime in English (Dub)",
        "lang:japanese" to "Anime in Japanese (Sub)"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val key = request.data
        val items = mutableListOf<SearchResponse>()
        var apiHasNext = false

        if (page < 1) {
            return newHomePageResponse(
                HomePageList(request.name, emptyList()),
                hasNext = false
            )
        }

        if (key.startsWith("lang:")) {
            getHomeJsonCached()
            val langCode = key.removePrefix("lang:")
            if (langCode !in supportedLanguages.keys) {
                return newHomePageResponse(
                    HomePageList(request.name, emptyList()),
                    hasNext = false
                )
            }

            val langUrls = listOf(
                "$dataApiUrl/api/language/$langCode?page=$page&limit=12&filter=latest",
                "$dataApiUrl/api/language/$langCode?page=$page&limit=12"
            )

            for (langUrl in langUrls) {
                val response = runCatching {
                    app.get(langUrl, headers = headers)
                }.getOrNull()

                if (response != null && response.code == 200) {
                    val root = runCatching { parseJson<JsonNode>(response.text) }.getOrNull()
                    if (root != null) {
                        apiHasNext = root.path("has_next").asBoolean(
                            root.path("hasNext").asBoolean(false)
                        )
                        val listNode = findListNode(root)
                        if (listNode != null) collectAnimeNodes(listNode, items)
                        if (items.isEmpty()) collectAnimeNodes(root, items)
                    }
                }
                if (items.isNotEmpty()) break
            }
        } else if (key.startsWith("category:")) {
            val catSlug = key.removePrefix("category:")
            val catUrl = "$mainUrl/api/reanime/category/$catSlug?page=$page"
            val response = runCatching {
                app.get(catUrl, headers = headers)
            }.getOrNull()

            if (response != null && response.code == 200) {
                val root = runCatching { parseJson<JsonNode>(response.text) }.getOrNull()
                if (root != null) {
                    apiHasNext = root.path("has_next").asBoolean(
                        root.path("has_more").asBoolean(false)
                    )
                    val listNode = findListNode(root)
                    if (listNode != null) collectAnimeNodes(listNode, items)
                    if (items.isEmpty()) collectAnimeNodes(root, items)
                }
            }
        } else if (key.startsWith("home:")) {
            if (page > 1) {
                return newHomePageResponse(
                    HomePageList(request.name, emptyList()),
                    hasNext = false
                )
            }

            val sectionKey = key.removePrefix("home:")
            val root = getHomeJsonCached()?.let {
                runCatching { parseJson<JsonNode>(it) }.getOrNull()
            }

            if (root != null) {
                if (sectionKey == "schedule") {
                    val daysArray = root.path("schedule").path("schedule")
                    if (daysArray.isArray) {
                        for (dayObj in daysArray) {
                            val epsArray = dayObj.path("episodes")
                            if (epsArray.isArray) {
                                for (epObj in epsArray) {
                                    epObj.toAnimeSearchResponse()?.let { items.add(it) }
                                }
                            }
                        }
                    }
                } else {
                    val sectionNode = root.path(sectionKey)
                    if (sectionNode.isArray) {
                        for (node in sectionNode) {
                            node.toAnimeSearchResponse()?.let { items.add(it) }
                        }
                    } else if (sectionNode.isObject) {
                        collectAnimeNodes(sectionNode, items)
                    }
                }
            }
        }

        val distinctItems = items.distinctBy { it.url }
        val hasNext = (key.startsWith("lang:") || key.startsWith("category:")) &&
            distinctItems.isNotEmpty() && apiHasNext

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = distinctItems,
                isHorizontalImages = false
            ),
            hasNext = hasNext
        )
    }

    private fun findListNode(root: JsonNode): JsonNode? {
        val keys = listOf("items", "results", "anime", "animes", "list", "data")

        if (root.isArray) return root
        if (!root.isObject) return null

        for (key in keys) {
            val value = root.path(key)
            if (value.isArray) return value
            if (value.isObject) {
                for (nestedKey in keys) {
                    val nested = value.path(nestedKey)
                    if (nested.isArray) return nested
                }
            }
        }
        return null
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val candidateUrls = listOf(
            "$dataApiUrl/api/search?q=$encoded&page=1&limit=20",
            "$mainUrl/api/reanime/search?q=$encoded",
            "$mainUrl/api/reanime/anime?search=$encoded"
        )

        val items = mutableListOf<SearchResponse>()
        for (url in candidateUrls) {
            val res = runCatching { app.get(url, headers = headers) }.getOrNull() ?: continue
            if (res.code != 200) continue
            val text = res.text.trim()
            if (!text.startsWith("{") && !text.startsWith("[")) continue

            val root = runCatching { parseJson<JsonNode>(text) }.getOrNull() ?: continue
            collectAnimeNodes(root, items)
            if (items.isNotEmpty()) break
        }

        return items.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        val slug = url.substringAfter("/watch/")
            .substringAfter("/anime/")
            .substringBefore("?")
            .trim('/')
        if (slug.isBlank()) return null

        val urlAnilistId = Regex("""anilist_id=(\d+)""").find(url)?.groupValues?.getOrNull(1)
        val detailUrls = buildList {
            add("$mainUrl/api/reanime/anime/$slug")
            add(
                buildString {
                    append("$mainUrl/api/reanime/watch/$slug")
                    if (!urlAnilistId.isNullOrBlank()) append("?anilist_id=$urlAnilistId")
                }
            )
            add("https://reanime.streamindia.co.in/anime/$slug")
        }

        var root: JsonNode? = null
        for (detailUrl in detailUrls) {
            val res = runCatching { app.get(detailUrl, headers = headers) }.getOrNull() ?: continue
            if (res.code != 200) continue
            val text = res.text.trim()
            if (!text.startsWith("{") && !text.startsWith("[")) continue
            val parsed = runCatching { parseJson<JsonNode>(text) }.getOrNull()
            if (parsed != null && parsed.isObject && parsed.size() > 0) {
                root = parsed
                break
            }
        }

        val data = root?.let { r ->
            when {
                r.has("data") && r.path("data").isObject -> r.path("data")
                r.has("anime") && r.path("anime").isObject -> r.path("anime")
                else -> r
            }
        }

        val title = data?.let { extractTitle(it) }
            ?: root?.let { extractTitle(it) }
            ?: slugToTitle(slug)

        val anilistId = firstNonBlank(
            data?.path("anilist_id")?.asText("") ?: "",
            data?.path("anilistId")?.asText("") ?: "",
            data?.path("idAnilist")?.asText("") ?: "",
            root?.path("anilist_id")?.asText("") ?: "",
            urlAnilistId ?: ""
        )

        val poster = data?.let {
            extractImageUrl(
                it,
                listOf("cover_image_url", "coverImage", "image_url", "mobile_background_url", "poster", "image", "cover")
            )
        } ?: lookupPoster(slug, anilistId)

        val banner = data?.let {
            extractImageUrl(
                it,
                listOf("banner_image_url", "bannerImage", "desktop_background_url", "banner", "backdrop")
            )
        }

        val description = firstNonBlank(
            data?.path("description")?.asText("") ?: "",
            data?.path("synopsis")?.asText("") ?: "",
            data?.path("overview")?.asText("") ?: ""
        ).ifBlank { null }

        val genres = mutableListOf<String>()
        val genresNode = data?.path("genres")
        if (genresNode != null && genresNode.isArray) {
            for (g in genresNode) {
                val gName = if (g.isTextual) g.asText() else g.path("name").asText("")
                if (gName.isNotBlank()) genres.add(gName)
            }
        }

        val format = firstNonBlank(
            data?.path("type")?.asText("") ?: "",
            data?.path("format")?.asText("") ?: "",
            data?.path("media_type")?.asText("") ?: ""
        )
        val status = data?.path("status")?.asText("") ?: ""
        val year = data?.path("season_year")?.asInt(0)?.takeIf { it > 0 }
            ?: data?.path("seasonYear")?.asInt(0)?.takeIf { it > 0 }
            ?: data?.path("year")?.asInt(0)?.takeIf { it > 0 }

        val statsNode = data?.path("stats") ?: root?.path("stats")
        val episodeCountField = maxOf(
            root?.path("episode_count")?.asInt(0) ?: 0,
            data?.path("episode_count")?.asInt(0) ?: 0,
            data?.path("latest_episode")?.asInt(0) ?: 0
        )
        val subCount = maxOf(
            statsNode?.path("Subbed")?.asText("0")?.toIntOrNull() ?: 0,
            statsNode?.path("subbed")?.asText("0")?.toIntOrNull() ?: 0,
            data?.path("subbed_episodes")?.asInt(0) ?: 0,
            data?.path("subbed")?.asInt(0) ?: 0,
            data?.path("subCount")?.asInt(0) ?: 0
        )
        val dubCount = maxOf(
            statsNode?.path("Dubbed")?.asText("0")?.toIntOrNull() ?: 0,
            statsNode?.path("dubbed")?.asText("0")?.toIntOrNull() ?: 0,
            data?.path("dubbed_episodes")?.asInt(0) ?: 0,
            data?.path("dubbed")?.asInt(0) ?: 0,
            data?.path("dubCount")?.asInt(0) ?: 0
        )

        val animeLangs = mutableListOf<String>()
        if (data != null) {
            for (langField in listOf("languages", "availableLanguages", "audioLanguages", "dubLanguages")) {
                val arr = data.path(langField)
                if (arr.isArray) {
                    for (l in arr) {
                        val code = if (l.isTextual) l.asText() else l.path("code").asText(l.path("name").asText(""))
                        if (code.isNotBlank()) animeLangs.add(normalizeLangCode(code))
                    }
                }
            }
        }

        val subEpisodes = mutableListOf<Episode>()
        val dubEpisodes = mutableListOf<Episode>()

        val episodesNode = when {
            root?.path("episodes")?.isArray == true -> root.path("episodes")
            data?.path("episodes")?.isArray == true -> data.path("episodes")
            data?.path("episodeList")?.isArray == true -> data.path("episodeList")
            else -> null
        }

        if (episodesNode != null && episodesNode.size() > 0) {
            for (epNode in episodesNode) {
                val epNum = epNode.path("number").asInt(0).takeIf { it > 0 }
                    ?: epNode.path("episode_number").asInt(0).takeIf { it > 0 }
                    ?: epNode.path("ep").asInt(0).takeIf { it > 0 }
                    ?: epNode.path("episode").asInt(0).takeIf { it > 0 }
                    ?: continue

                val titleObj = epNode.path("titles")
                val customTitle = if (titleObj.isObject) {
                    firstNonBlank(titleObj.path("english").asText(""), titleObj.path("romaji").asText(""))
                } else ""
                val baseTitle = firstNonBlank(
                    epNode.path("title").asText(""),
                    epNode.path("name").asText(""),
                    customTitle
                ).ifBlank { "Episode $epNum" }

                val epThumb = extractImageUrl(epNode, listOf("img", "thumbnail", "image_url", "image", "poster"))

                val payload = EpisodeLoadData(
                    slug = slug,
                    anilistId = anilistId,
                    ep = epNum,
                    lang = "sub",
                    langLabel = "Japanese (Sub)"
                ).toJson()

                subEpisodes.add(
                    newEpisode(payload) {
                        this.name = baseTitle
                        this.episode = epNum
                        this.posterUrl = epThumb
                    }
                )

                val hasDubNode = epNode.path("hasDub")
                val addDub = if (!hasDubNode.isMissingNode && !hasDubNode.isNull) {
                    hasDubNode.asBoolean(false)
                } else {
                    dubCount >= epNum
                }

                if (addDub) {
                    val dubLang = animeLangs.firstOrNull { it !in listOf("sub", "japanese", "raw") } ?: "dub"
                    val dubLabel = getLanguageDisplayName(dubLang)
                    val dubPayload = EpisodeLoadData(
                        slug = slug,
                        anilistId = anilistId,
                        ep = epNum,
                        lang = dubLang,
                        langLabel = dubLabel
                    ).toJson()

                    dubEpisodes.add(
                        newEpisode(dubPayload) {
                            this.name = "$baseTitle [$dubLabel]"
                            this.episode = epNum
                            this.posterUrl = epThumb
                        }
                    )
                }
            }
        } else {
            val totalEpisodesText = firstNonBlank(
                statsNode?.path("Episodes")?.asText("") ?: "",
                data?.path("episodes")?.asText("") ?: ""
            )
            val totalEps = maxOf(
                episodeCountField,
                totalEpisodesText.toIntOrNull() ?: 0,
                data?.path("total_episodes")?.asInt(0) ?: 0,
                data?.path("totalEpisodes")?.asInt(0) ?: 0,
                subCount,
                dubCount,
                1
            )

            val effectiveSubCount = when {
                subCount > 0 -> subCount
                dubCount > 0 -> 0
                else -> totalEps
            }

            if (effectiveSubCount > 0) {
                for (epNum in 1..effectiveSubCount) {
                    val payload = EpisodeLoadData(
                        slug = slug,
                        anilistId = anilistId,
                        ep = epNum,
                        lang = "sub",
                        langLabel = "Japanese (Sub)"
                    ).toJson()
                    subEpisodes.add(
                        newEpisode(payload) {
                            this.name = "Episode $epNum"
                            this.episode = epNum
                        }
                    )
                }
            }

            if (dubCount > 0) {
                val dubLang = animeLangs.firstOrNull { it !in listOf("sub", "japanese", "raw") } ?: "dub"
                val dubLabel = getLanguageDisplayName(dubLang)
                for (epNum in 1..dubCount) {
                    val payload = EpisodeLoadData(
                        slug = slug,
                        anilistId = anilistId,
                        ep = epNum,
                        lang = dubLang,
                        langLabel = dubLabel
                    ).toJson()
                    dubEpisodes.add(
                        newEpisode(payload) {
                            this.name = "Episode $epNum [$dubLabel]"
                            this.episode = epNum
                        }
                    )
                }
            }
        }

        val tvType = if (format.equals("MOVIE", ignoreCase = true)) TvType.AnimeMovie else TvType.Anime
        val pageLink = buildString {
            append("$mainUrl/watch/$slug")
            if (anilistId.isNotBlank()) append("?anilist_id=$anilistId")
        }

        return newAnimeLoadResponse(title, pageLink, tvType) {
            this.posterUrl = poster
            this.backgroundPosterUrl = banner
            this.plot = description
            this.tags = genres
            this.year = year
            this.showStatus = when (status.uppercase()) {
                "RELEASING" -> ShowStatus.Ongoing
                "FINISHED" -> ShowStatus.Completed
                else -> null
            }
            if (subEpisodes.isNotEmpty()) addEpisodes(DubStatus.Subbed, subEpisodes)
            if (dubEpisodes.isNotEmpty()) addEpisodes(DubStatus.Dubbed, dubEpisodes)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val req = parseJson<EpisodeLoadData>(data)
        var found = false

        val servers = listOf("multi-1", "hd-2", "hd-1", "megaplay")

        val candidateStreamUrls = buildList {
            if (req.anilistId.isNotBlank()) {
                add("$mainUrl/api/reanime/stream?anilist_id=${req.anilistId}&episode=${req.ep}&lang=${req.lang}")
                add("$mainUrl/api/reanime/stream?anilist_id=${req.anilistId}&episode=${req.ep}")
                for (srv in servers) {
                    add("$mainUrl/api/reanime/stream?anilist_id=${req.anilistId}&episode=${req.ep}&lang=${req.lang}&server=$srv")
                }
            }
            add("$mainUrl/api/reanime/stream?slug=${req.slug}&episode=${req.ep}&lang=${req.lang}")
        }.distinct()

        for (streamUrl in candidateStreamUrls) {
            val res = runCatching { app.get(streamUrl, headers = headers) }.getOrNull() ?: continue
            if (res.code != 200) continue
            val root = runCatching { parseJson<JsonNode>(res.text) }.getOrNull() ?: continue

            val extractedEmbeds = linkedSetOf<String>()
            val extractedDirects = linkedSetOf<String>()
            val extractedSubs = linkedMapOf<String, String>()

            collectStreamUrls(root, req.lang, extractedEmbeds, extractedDirects, extractedSubs)

            for ((subUrl, subLang) in extractedSubs) {
                subtitleCallback.invoke(SubtitleFile(lang = subLang, url = subUrl))
            }

            for (streamLink in extractedDirects) {
                val isHls = streamLink.contains(".m3u8", ignoreCase = true) || root.path("hls").asBoolean(false)
                val originHost = resolveOrigin(streamLink)
                val streamHeaders = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36",
                    "Referer" to "$originHost/",
                    "Origin" to originHost
                )

                callback.invoke(
                    newExtractorLink(
                        source = "$name - ${req.langLabel}",
                        name = "$name [${req.langLabel}]",
                        url = streamLink,
                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "$originHost/"
                        this.headers = streamHeaders
                        this.quality = Qualities.P1080.value
                    }
                )
                found = true

                if (streamLink.contains(".m3u8", ignoreCase = true)) {
                    val playlistText = runCatching {
                        app.get(streamLink, headers = streamHeaders).text
                    }.getOrNull()

                    if (!playlistText.isNullOrBlank()) {
                        val audioTracks = parseHlsAudioTracks(playlistText, streamLink)
                        for ((trackLabel, trackUrl) in audioTracks) {
                            callback.invoke(
                                newExtractorLink(
                                    source = "$name - $trackLabel",
                                    name = "$name [$trackLabel]",
                                    url = trackUrl,
                                    type = ExtractorLinkType.M3U8
                                ) {
                                    this.referer = "$originHost/"
                                    this.headers = streamHeaders
                                    this.quality = Qualities.P1080.value
                                }
                            )
                        }
                    }
                }
            }

            for (embedUrl in extractedEmbeds) {
                if (loadExtractor(embedUrl, "$mainUrl/", subtitleCallback, callback)) {
                    found = true
                }
            }

            if (found) break
        }

        return found
    }

    private fun parseHlsAudioTracks(playlist: String, baseUrl: String): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        val uriRegex = Regex("""URI="([^"]+)"""")
        val nameRegex = Regex("""NAME="([^"]+)"""")
        val langRegex = Regex("""LANGUAGE="([^"]+)"""")

        for (line in playlist.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("#EXT-X-MEDIA") || !trimmed.contains("TYPE=AUDIO")) continue

            val rawUri = uriRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val resolvedUrl = resolveRelativeUrl(baseUrl, rawUri)
            val audioName = nameRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim()
                ?: langRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim()
                ?: "Audio"

            results.add(audioName to resolvedUrl)
        }
        return results.distinctBy { it.second }
    }

    private fun resolveRelativeUrl(baseUrl: String, relativeOrAbsolute: String): String {
        if (relativeOrAbsolute.startsWith("http://") || relativeOrAbsolute.startsWith("https://")) {
            return relativeOrAbsolute
        }
        return runCatching {
            URI(baseUrl).resolve(relativeOrAbsolute).toString()
        }.getOrElse {
            val origin = resolveOrigin(baseUrl)
            if (relativeOrAbsolute.startsWith("/")) "$origin$relativeOrAbsolute" else "$origin/$relativeOrAbsolute"
        }
    }

    private fun resolveOrigin(url: String): String {
        return runCatching {
            val uri = URI(url)
            "${uri.scheme}://${uri.host}"
        }.getOrElse { "https://ravok.buzz" }
    }

    private fun collectAnimeNodes(node: JsonNode, out: MutableList<SearchResponse>) {
        if (node.isArray) {
            for (item in node) {
                val parsed = item.toAnimeSearchResponse()
                if (parsed != null) {
                    out.add(parsed)
                } else {
                    collectAnimeNodes(item, out)
                }
            }
        } else if (node.isObject) {
            val parsed = node.toAnimeSearchResponse()
            if (parsed != null) {
                out.add(parsed)
                return
            }
            val fields = node.fields()
            while (fields.hasNext()) {
                val entry = fields.next()
                collectAnimeNodes(entry.value, out)
            }
        }
    }

    private fun JsonNode.toAnimeSearchResponse(): SearchResponse? {
        if (!this.isObject) return null

        val rawUrl = firstNonBlank(
            this.path("watch_url").asText(""),
            this.path("url").asText(""),
            this.path("link").asText(""),
            this.path("href").asText("")
        )
        val urlSlug = when {
            rawUrl.contains("/watch/") -> rawUrl.substringAfter("/watch/").substringBefore("?").trim('/')
            rawUrl.contains("/anime/") -> rawUrl.substringAfter("/anime/").substringBefore("?").trim('/')
            else -> ""
        }
        val slug = firstNonBlank(
            this.path("reanime_id").asText(""),
            this.path("anime_id").asText(""),
            this.path("slug").asText(""),
            this.path("animeSlug").asText(""),
            this.path("anime_slug").asText(""),
            urlSlug
        )
        if (slug.isBlank()) return null

        val title = extractTitle(this) ?: slugToTitle(slug)

        val anilistId = firstNonBlank(
            this.path("anilist_id").asText(""),
            this.path("anilistId").asText(""),
            Regex("""anilist_id=(\d+)""").find(rawUrl)?.groupValues?.getOrNull(1) ?: ""
        )
        val link = buildString {
            append("$mainUrl/watch/$slug")
            if (anilistId.isNotBlank()) append("?anilist_id=$anilistId")
        }

        val poster = extractImageUrl(
            this,
            listOf(
                "cover_image_url",
                "image_url",
                "mobile_background_url",
                "cover_image",
                "coverImage",
                "poster",
                "posterUrl",
                "poster_url",
                "image",
                "imageUrl",
                "thumbnail",
                "cover"
            )
        ) ?: posterByAnimeId[slug] ?: posterByAnilistId[anilistId]

        val format = firstNonBlank(
            this.path("media_type").asText(""),
            this.path("format").asText(""),
            this.path("type").asText("")
        )
        val tvType = if (format.equals("MOVIE", ignoreCase = true)) TvType.AnimeMovie else TvType.Anime

        val subEps = maxOf(
            this.path("subbed_episodes").asInt(0),
            this.path("subbed").asInt(0),
            this.path("subCount").asInt(0),
            this.path("sub").asInt(0)
        )
        val dubEps = maxOf(
            this.path("dubbed_episodes").asInt(0),
            this.path("dubbed").asInt(0),
            this.path("dubCount").asInt(0),
            this.path("dub").asInt(0)
        )

        val langsArray = this.path("languages")
        val hasLangList = langsArray.isArray && langsArray.size() > 0

        val hasSub = subEps > 0 || (dubEps == 0 && !hasLangList && this.path("air_type").asText("") != "dub")
        val hasDub = dubEps > 0 || hasLangList || this.path("air_type").asText("") == "dub"

        return newAnimeSearchResponse(title, link, tvType) {
            this.posterUrl = poster
            addDubStatus(dubExist = hasDub, subExist = hasSub)
        }
    }

    private fun slugToTitle(slug: String): String {
        val withoutSuffix = slug.replace(Regex("""-[a-z0-9]{5,8}$""", RegexOption.IGNORE_CASE), "")
        val cleaned = withoutSuffix.ifBlank { slug }
        return cleaned.split("-")
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
    }

    private fun collectStreamUrls(
        node: JsonNode,
        targetLang: String,
        embeds: MutableSet<String>,
        directs: MutableSet<String>,
        subs: MutableMap<String, String>
    ) {
        if (node.isTextual) {
            val v = node.asText().trim()
            if (v.startsWith("http://") || v.startsWith("https://")) {
                when {
                    v.contains(".m3u8", ignoreCase = true) || v.contains(".mp4", ignoreCase = true) -> directs.add(v)
                    v.contains(".vtt", ignoreCase = true) || v.contains(".srt", ignoreCase = true) -> subs.putIfAbsent(v, "English")
                    v.contains("/e/", ignoreCase = true) || v.contains("embed", ignoreCase = true) || v.contains("flixcloud", ignoreCase = true) -> embeds.add(v)
                }
            }
            return
        }

        if (node.isArray) {
            for (item in node) {
                collectStreamUrls(item, targetLang, embeds, directs, subs)
            }
            return
        }

        if (node.isObject) {
            for (streamKey in listOf("videoSource", "securedLink", "streamUrl", "m3u8", "file")) {
                val directVal = node.path(streamKey).asText("").trim()
                if (directVal.startsWith("http://") || directVal.startsWith("https://")) {
                    directs.add(directVal)
                }
            }

            val nodeLang = firstNonBlank(
                node.path("lang").asText(""),
                node.path("language").asText(""),
                node.path("audio").asText("")
            )
            if (nodeLang.isNotBlank() && targetLang !in listOf("dub", "")) {
                val normNodeLang = normalizeLangCode(nodeLang)
                val normTarget = normalizeLangCode(targetLang)
                if (normNodeLang != normTarget && !(normTarget == "sub" && normNodeLang in listOf("sub", "japanese"))) {
                    return
                }
            }

            val subFile = firstNonBlank(node.path("file").asText(""), node.path("url").asText(""), node.path("src").asText(""))
            if (subFile.contains(".vtt", ignoreCase = true) || subFile.contains(".srt", ignoreCase = true)) {
                val label = firstNonBlank(node.path("label").asText(""), node.path("lang").asText(""), "English")
                subs[subFile] = label
            }

            val fields = node.fields()
            while (fields.hasNext()) {
                val entry = fields.next()
                val k = entry.key.lowercase()
                if (k in setOf("videosource", "securedlink", "videoimage", "ck")) continue
                val child = entry.value

                if (k in supportedLanguages.keys || k in listOf("sub", "dub", "hi", "ta", "te", "ml", "kn", "bn", "en", "ja")) {
                    val normKey = normalizeLangCode(k)
                    val normTarget = normalizeLangCode(targetLang)
                    if (normTarget != "dub" && normKey != normTarget) continue
                }

                collectStreamUrls(child, targetLang, embeds, directs, subs)
            }
        }
    }

    private fun extractTitle(node: JsonNode): String? {
        val titleNode = node.path("title")
        if (titleNode.isObject) {
            val t = firstNonBlank(
                titleNode.path("english").asText(""),
                titleNode.path("romaji").asText(""),
                titleNode.path("userPreferred").asText(""),
                titleNode.path("native").asText("")
            )
            if (t.isNotBlank()) return t
        }
        val flat = firstNonBlank(
            titleNode.asText(""),
            node.path("englishTitle").asText(""),
            node.path("english_title").asText(""),
            node.path("romajiTitle").asText(""),
            node.path("romaji_title").asText(""),
            node.path("name").asText(""),
            node.path("animeTitle").asText(""),
            node.path("anime_title").asText("")
        )
        return flat.ifBlank { null }
    }

    private fun extractImageUrl(node: JsonNode, keys: List<String>): String? {
        for (k in keys) {
            val imgNode = node.path(k)
            if (imgNode.isTextual && imgNode.asText().isNotBlank()) {
                return fixUrlNull(imgNode.asText())
            }
            if (imgNode.isObject) {
                val nested = firstNonBlank(
                    imgNode.path("extraLarge").asText(""),
                    imgNode.path("large").asText(""),
                    imgNode.path("medium").asText(""),
                    imgNode.path("url").asText("")
                )
                if (nested.isNotBlank()) return fixUrlNull(nested)
            }
        }
        return null
    }

    private fun normalizeLangCode(code: String): String {
        return when (code.lowercase().trim()) {
            "hi", "hindi" -> "hindi"
            "ta", "tamil" -> "tamil"
            "te", "telugu" -> "telugu"
            "ml", "mal", "malayalam" -> "malayalam"
            "kn", "kan", "kannada" -> "kannada"
            "bn", "ben", "bengali" -> "bengali"
            "en", "eng", "english" -> "english"
            "ja", "jp", "japanese", "sub" -> "sub"
            else -> code.lowercase().trim()
        }
    }

    private fun getLanguageDisplayName(code: String): String {
        return supportedLanguages[code] ?: when (code) {
            "sub" -> "Japanese (Sub)"
            "dub" -> "Dubbed"
            else -> code.replaceFirstChar { it.uppercase() }
        }
    }

    private fun firstNonBlank(vararg values: String): String {
        return values.firstOrNull { it.isNotBlank() && it != "null" } ?: ""
    }

    data class EpisodeLoadData(
        val slug: String,
        val anilistId: String,
        val ep: Int,
        val lang: String,
        val langLabel: String
    )
}

