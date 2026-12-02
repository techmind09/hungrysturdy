package com.hungrysturdy

import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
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

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36",
        "Referer" to "$mainUrl/",
        "Origin" to mainUrl,
        "Accept" to "application/json, text/plain, */*"
    )

    @Volatile private var cachedHomeJson: String? = null
    @Volatile private var cachedHomeTime: Long = 0L

    private suspend fun getHomeJsonCached(): String? {
        val now = System.currentTimeMillis()
        val existing = cachedHomeJson
        if (existing != null && (now - cachedHomeTime) < 30_000L) {
            return existing
        }
        val res = app.get("$mainUrl/api/reanime/home", headers = headers)
        if (res.code != 200) return existing
        val body = res.text
        cachedHomeJson = body
        cachedHomeTime = now
        return body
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
        "lang:hindi" to "Anime in Hindi",
        "lang:tamil" to "Anime in Tamil",
        "lang:telugu" to "Anime in Telugu",
        "lang:malayalam" to "Anime in Malayalam",
        "lang:kannada" to "Anime in Kannada",
        "lang:bengali" to "Anime in Bengali",
        "lang:english" to "Anime in English (Dub)",
        "lang:japanese" to "Anime in Japanese (Sub)",
        "home:fresh" to "Fresh Hi / Ta / Te Drops",
        "home:latest" to "Latest Episodes",
        "home:new" to "New on Site",
        "home:trending" to "Top 10 Trending",
        "home:upcoming" to "Upcoming Anime"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val key = request.data
        val items = mutableListOf<SearchResponse>()

        if (key.startsWith("lang:")) {
            val langCode = key.removePrefix("lang:")
            val langUrl = "$dataApiUrl/api/language/$langCode?page=$page&limit=12&filter=latest"
            val res = app.get(langUrl, headers = headers)
            if (res.code == 200) {
                val text = res.text.trim()
                if (text.startsWith("{") || text.startsWith("[")) {
                    val root = runCatching { parseJson<JsonNode>(text) }.getOrNull()
                    if (root != null) {
                        collectAnimeNodes(root, items)
                    }
                }
            }
        } else if (key.startsWith("home:")) {
            if (page > 1) {
                return newHomePageResponse(HomePageList(request.name, emptyList()), hasNext = false)
            }
            val sectionKey = key.removePrefix("home:")
            val resText = getHomeJsonCached()
            val root = resText?.let { runCatching { parseJson<JsonNode>(it) }.getOrNull() }

            if (root != null) {
                val dataNode = if (root.has("data") && root.path("data").isObject) root.path("data") else root
                val targetArray = findSectionArray(dataNode, sectionKey)
                if (targetArray != null && targetArray.isArray) {
                    for (node in targetArray) {
                        node.toAnimeSearchResponse()?.let { items.add(it) }
                    }
                } else {
                    collectAnimeNodes(dataNode, items)
                }
            }
        }

        val distinctItems = items.distinctBy { it.url }
        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = distinctItems,
                isHorizontalImages = false
            ),
            hasNext = key.startsWith("lang:") && distinctItems.isNotEmpty()
        )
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
            val res = app.get(url, headers = headers)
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

        val urlAnilistId = Regex("""anilist_id=(\d+)""").find(url)?.groupValues?.getOrNull(1)
        val detailUrl = "$mainUrl/api/reanime/anime/$slug"

        val res = app.get(detailUrl, headers = headers)
        if (res.code != 200) return null
        val root = runCatching { parseJson<JsonNode>(res.text) }.getOrNull() ?: return null
        val data = when {
            root.has("data") && root.path("data").isObject -> root.path("data")
            root.has("anime") && root.path("anime").isObject -> root.path("anime")
            else -> root
        }

        val title = extractTitle(data) ?: return null
        val anilistId = firstNonBlank(
            data.path("anilist_id").asText(""),
            data.path("anilistId").asText(""),
            data.path("idAnilist").asText(""),
            urlAnilistId ?: ""
        )

        val poster = extractImageUrl(data, listOf("coverImage", "poster", "image", "cover"))
        val banner = extractImageUrl(data, listOf("bannerImage", "banner", "backdrop"))
        val description = firstNonBlank(
            data.path("description").asText(""),
            data.path("synopsis").asText(""),
            data.path("overview").asText("")
        ).ifBlank { null }

        val genres = mutableListOf<String>()
        val genresNode = data.path("genres")
        if (genresNode.isArray) {
            for (g in genresNode) {
                val gName = if (g.isTextual) g.asText() else g.path("name").asText("")
                if (gName.isNotBlank()) genres.add(gName)
            }
        }

        val format = firstNonBlank(
            data.path("format").asText(""),
            data.path("type").asText("")
        )
        val status = data.path("status").asText("")
        val year = data.path("seasonYear").asInt(0).takeIf { it > 0 }
            ?: data.path("year").asInt(0).takeIf { it > 0 }

        val animeLangs = mutableListOf<String>()
        for (langField in listOf("languages", "availableLanguages", "audioLanguages", "dubLanguages")) {
            val arr = data.path(langField)
            if (arr.isArray) {
                for (l in arr) {
                    val code = if (l.isTextual) l.asText() else l.path("code").asText(l.path("name").asText(""))
                    if (code.isNotBlank()) animeLangs.add(normalizeLangCode(code))
                }
            }
        }

        val subCount = data.path("subCount").asInt(data.path("sub").asInt(0))
        val dubCount = data.path("dubCount").asInt(data.path("dub").asInt(0))

        val subEpisodes = mutableListOf<Episode>()
        val dubEpisodes = mutableListOf<Episode>()

        val episodesNode = when {
            data.path("episodes").isArray -> data.path("episodes")
            data.path("episodeList").isArray -> data.path("episodeList")
            root.path("episodes").isArray -> root.path("episodes")
            else -> null
        }

        if (episodesNode != null && episodesNode.size() > 0) {
            for (epNode in episodesNode) {
                val epNum = epNode.path("number").asInt(0).takeIf { it > 0 }
                    ?: epNode.path("ep").asInt(0).takeIf { it > 0 }
                    ?: epNode.path("episode").asInt(0).takeIf { it > 0 }
                    ?: continue

                val baseTitle = firstNonBlank(
                    epNode.path("title").asText(""),
                    epNode.path("name").asText("")
                ).ifBlank { "Episode $epNum" }

                val epThumb = extractImageUrl(epNode, listOf("thumbnail", "image", "poster"))

                val epLangs = mutableListOf<String>()
                for (lf in listOf("languages", "audios", "langs")) {
                    val arr = epNode.path(lf)
                    if (arr.isArray) {
                        for (l in arr) {
                            val code = if (l.isTextual) l.asText() else l.path("code").asText(l.path("name").asText(""))
                            if (code.isNotBlank()) epLangs.add(normalizeLangCode(code))
                        }
                    }
                }

                val effectiveLangs = if (epLangs.isNotEmpty()) {
                    epLangs.distinct()
                } else {
                    buildList {
                        if (epNode.path("hasSub").asBoolean(false) || subCount >= epNum || subCount == 0) {
                            add("sub")
                        }
                        val dubs = animeLangs.filter { it !in listOf("sub", "japanese", "raw") }
                        if (dubs.isNotEmpty()) {
                            addAll(dubs)
                        } else if (epNode.path("hasDub").asBoolean(false) || dubCount >= epNum) {
                            add("dub")
                        }
                    }.distinct()
                }

                for (langCode in effectiveLangs) {
                    val langDisplay = getLanguageDisplayName(langCode)
                    val isSub = langCode in listOf("sub", "japanese", "raw")

                    val payload = EpisodeLoadData(
                        slug = slug,
                        anilistId = anilistId,
                        ep = epNum,
                        lang = langCode,
                        langLabel = langDisplay
                    ).toJson()

                    val epObj = newEpisode(payload) {
                        this.name = if (isSub) baseTitle else "$baseTitle [$langDisplay]"
                        this.episode = epNum
                        this.posterUrl = epThumb
                    }

                    if (isSub) subEpisodes.add(epObj) else dubEpisodes.add(epObj)
                }
            }
        } else {
            val totalEps = maxOf(
                data.path("totalEpisodes").asInt(0),
                data.path("episodes").asInt(0),
                subCount,
                dubCount,
                1
            )
            val fallbackLangs = buildList {
                add("sub")
                addAll(animeLangs.filter { it !in listOf("sub", "japanese", "raw") })
            }.distinct()

            for (epNum in 1..totalEps) {
                for (langCode in fallbackLangs) {
                    val langDisplay = getLanguageDisplayName(langCode)
                    val isSub = langCode in listOf("sub", "japanese", "raw")
                    val payload = EpisodeLoadData(
                        slug = slug,
                        anilistId = anilistId,
                        ep = epNum,
                        lang = langCode,
                        langLabel = langDisplay
                    ).toJson()

                    val epObj = newEpisode(payload) {
                        this.name = if (isSub) "Episode $epNum" else "Episode $epNum [$langDisplay]"
                        this.episode = epNum
                    }
                    if (isSub) subEpisodes.add(epObj) else dubEpisodes.add(epObj)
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
            val res = app.get(streamUrl, headers = headers)
            if (res.code != 200) continue
            val root = runCatching { parseJson<JsonNode>(res.text) }.getOrNull() ?: continue

            val extractedEmbeds = linkedSetOf<String>()
            val extractedDirects = linkedSetOf<String>()
            val extractedSubs = linkedMapOf<String, String>()

            collectStreamUrls(root, req.lang, extractedEmbeds, extractedDirects, extractedSubs)

            for ((subUrl, subLang) in extractedSubs) {
                subtitleCallback.invoke(SubtitleFile(lang = subLang, url = subUrl))
            }

            for (m3u8Url in extractedDirects) {
                val isHls = m3u8Url.contains(".m3u8", ignoreCase = true)
                callback.invoke(
                    newExtractorLink(
                        source = "$name - ${req.langLabel}",
                        name = "$name [${req.langLabel}]",
                        url = m3u8Url,
                        type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "$mainUrl/"
                        this.quality = Qualities.P1080.value
                    }
                )
                found = true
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

    private fun findSectionArray(dataNode: JsonNode, sectionKey: String): JsonNode? {
        val candidateKeys = when (sectionKey) {
            "fresh" -> listOf("freshDrops", "fresh_drops", "fresh", "dubDrops", "regionalDrops")
            "latest" -> listOf("latestEpisodes", "latest_episodes", "latest", "recentEpisodes")
            "new" -> listOf("newOnSite", "new_on_site", "newReleases", "new", "recentlyAdded")
            "trending" -> listOf("top10", "trending", "popular", "topToday")
            "upcoming" -> listOf("upcoming", "upcomingAnime", "upcoming_anime")
            else -> emptyList()
        }

        for (k in candidateKeys) {
            val node = dataNode.path(k)
            if (node.isArray && node.size() > 0) return node
            if (node.isObject) {
                for (subKey in listOf("today", "items", "data", "list")) {
                    val sub = node.path(subKey)
                    if (sub.isArray && sub.size() > 0) return sub
                }
            }
        }
        return null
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
        val slug = firstNonBlank(
            this.path("slug").asText(""),
            this.path("animeSlug").asText(""),
            this.path("url").asText("").substringAfter("/watch/").substringAfter("/anime/").substringBefore("?")
        )
        val title = extractTitle(this) ?: return null
        if (slug.isBlank()) return null

        val anilistId = firstNonBlank(
            this.path("anilist_id").asText(""),
            this.path("anilistId").asText("")
        )
        val link = buildString {
            append("$mainUrl/watch/$slug")
            if (anilistId.isNotBlank()) append("?anilist_id=$anilistId")
        }

        val poster = extractImageUrl(this, listOf("coverImage", "poster", "image", "cover", "thumbnail"))
        val format = firstNonBlank(this.path("format").asText(""), this.path("type").asText(""))
        val tvType = if (format.equals("MOVIE", ignoreCase = true)) TvType.AnimeMovie else TvType.Anime

        val subEps = this.path("subCount").asInt(this.path("sub").asInt(1))
        val dubEps = this.path("dubCount").asInt(this.path("dub").asInt(0))

        return newAnimeSearchResponse(title, link, tvType) {
            this.posterUrl = poster
            addDubStatus(dubExist = dubEps > 0, subExist = subEps > 0)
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
            node.path("romajiTitle").asText(""),
            node.path("name").asText("")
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

