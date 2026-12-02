package com.hungrysturdy

import com.fasterxml.jackson.annotation.JsonAlias
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson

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

    companion object {
        // index-YTDJlLzG.js ya Reqable se exact API paths milne par sirf in 5 paths ko update karein
        private const val API_HOME = "/api/home"
        private const val API_LANGUAGE = "/api/anime/language"
        private const val API_SEARCH = "/api/search"
        private const val API_DETAIL = "/api/anime"
        private const val API_WATCH = "/api/watch"
    }

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36",
        "Referer" to "$mainUrl/",
        "Origin" to mainUrl,
        "Accept" to "application/json, text/plain, */*"
    )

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
        "$mainUrl$API_HOME/fresh-drops" to "Fresh Hi / Ta / Te Drops",
        "$mainUrl$API_HOME/latest-episodes" to "Latest Episodes",
        "$mainUrl$API_HOME/new-on-site" to "New on Site",
        "$mainUrl$API_LANGUAGE/hindi" to "Anime in Hindi",
        "$mainUrl$API_LANGUAGE/tamil" to "Anime in Tamil",
        "$mainUrl$API_LANGUAGE/telugu" to "Anime in Telugu",
        "$mainUrl$API_LANGUAGE/malayalam" to "Anime in Malayalam",
        "$mainUrl$API_LANGUAGE/kannada" to "Anime in Kannada",
        "$mainUrl$API_LANGUAGE/bengali" to "Anime in Bengali",
        "$mainUrl$API_LANGUAGE/english" to "Anime in English (Dub)",
        "$mainUrl$API_LANGUAGE/japanese" to "Anime in Japanese (Sub)",
        "$mainUrl$API_HOME/trending" to "Top 10 Trending"
    )

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        val url = "${request.data}?page=$page"
        val responseText = app.get(url, headers = headers).text

        // Agar API direct JSON array [...] bheje ya object { "data": [...] } bheje, dono handle honge
        val rawItems = if (responseText.trimStart().startsWith("[")) {
            parseJson<List<AnimeCardItem>>(responseText)
        } else {
            parseJson<AnimeListResponse>(responseText).data ?: emptyList()
        }

        val items = rawItems.mapNotNull { it.toSearchResponse() }

        return newHomePageResponse(
            list = HomePageList(
                name = request.name,
                list = items,
                isHorizontalImages = false
            ),
            hasNext = items.isNotEmpty()
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = java.net.URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$mainUrl$API_SEARCH?q=$encoded"
        val responseText = app.get(url, headers = headers).text

        val rawItems = if (responseText.trimStart().startsWith("[")) {
            parseJson<List<AnimeCardItem>>(responseText)
        } else {
            parseJson<AnimeListResponse>(responseText).data ?: emptyList()
        }

        return rawItems.mapNotNull { it.toSearchResponse() }
    }

    override suspend fun load(url: String): LoadResponse? {
        val slug = url.substringAfter("/watch/")
            .substringAfter("/anime/")
            .substringBefore("?")
            .trim('/')

        val anilistId = Regex("""anilist_id=(\d+)""").find(url)?.groupValues?.getOrNull(1)
        val detailUrl = buildString {
            append("$mainUrl$API_DETAIL/$slug")
            if (!anilistId.isNullOrBlank()) append("?anilist_id=$anilistId")
        }

        val detail = app.get(detailUrl, headers = headers).parsedSafe<AnimeDetailResponse>()
            ?: return null

        val title = detail.title ?: return null
        val subEpisodes = mutableListOf<Episode>()
        val dubEpisodes = mutableListOf<Episode>()

        detail.episodes?.forEach { ep ->
            val epNum = ep.number ?: return@forEach
            val baseTitle = ep.title?.takeIf { it.isNotBlank() } ?: "Episode $epNum"
            val epThumb = ep.thumbnail

            val rawLangs = ep.languages
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotBlank() }
                ?.distinct()
                ?: emptyList()

            val effectiveLangs = if (rawLangs.isNotEmpty()) {
                rawLangs
            } else {
                buildList {
                    if (ep.hasSub == true || (detail.subCount ?: 0) >= epNum) add("sub")
                    if (ep.hasDub == true || (detail.dubCount ?: 0) >= epNum) {
                        detail.availableLanguages
                            ?.map { it.trim().lowercase() }
                            ?.filter { it !in listOf("japanese", "sub", "raw") }
                            ?.takeIf { it.isNotEmpty() }
                            ?.forEach { add(it) }
                            ?: add("dub")
                    }
                }
            }

            effectiveLangs.forEach { langCode ->
                val normalizedCode = normalizeLangCode(langCode)
                val langDisplay = getLanguageDisplayName(normalizedCode)
                val isSub = normalizedCode in listOf("sub", "japanese", "raw")

                val payload = EpisodeLoadData(
                    slug = slug,
                    anilistId = detail.anilistId ?: anilistId,
                    ep = epNum,
                    lang = normalizedCode,
                    langLabel = langDisplay
                ).toJson()

                val episodeObj = newEpisode(payload) {
                    this.name = if (isSub) baseTitle else "$baseTitle [$langDisplay]"
                    this.episode = epNum
                    this.posterUrl = epThumb
                }

                if (isSub) {
                    subEpisodes.add(episodeObj)
                } else {
                    dubEpisodes.add(episodeObj)
                }
            }
        }

        val tvType = if (detail.format.equals("MOVIE", ignoreCase = true)) TvType.AnimeMovie else TvType.Anime

        return newAnimeLoadResponse(title, "$mainUrl/watch/$slug", tvType) {
            this.posterUrl = detail.coverImage
            this.backgroundPosterUrl = detail.bannerImage
            this.plot = detail.description
            this.tags = detail.genres
            this.year = detail.year
            this.showStatus = when (detail.status?.uppercase()) {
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

        val servers = listOf("hd-2", "hd-1", "megaplay")

        for (server in servers) {
            val streamApiUrl = buildString {
                append("$mainUrl$API_WATCH/${req.slug}?ep=${req.ep}&lang=${req.lang}&server=$server")
                if (!req.anilistId.isNullOrBlank()) append("&anilist_id=${req.anilistId}")
            }

            val streamRes = app.get(streamApiUrl, headers = headers)
                .parsedSafe<WatchServerResponse>() ?: continue

            val sourceLabel = "$name - ${req.langLabel} (${server.uppercase()})"

            if (!streamRes.streamUrl.isNullOrBlank() && streamRes.streamUrl.contains(".m3u8")) {
                callback.invoke(
                    newExtractorLink(
                        source = sourceLabel,
                        name = sourceLabel,
                        url = streamRes.streamUrl,
                        type = ExtractorLinkType.M3U8
                    ) {
                        this.referer = "$mainUrl/"
                        this.quality = Qualities.P1080.value
                    }
                )
                found = true
            }

            streamRes.subtitles?.forEach { sub ->
                if (!sub.url.isNullOrBlank()) {
                    subtitleCallback.invoke(
                        SubtitleFile(
                            lang = sub.lang ?: "English",
                            url = sub.url
                        )
                    )
                }
            }

            val embedUrl = streamRes.embedUrl ?: streamRes.iframeUrl
            if (!embedUrl.isNullOrBlank()) {
                if (loadExtractor(embedUrl, "$mainUrl/", subtitleCallback, callback)) {
                    found = true
                }
            }
        }

        return found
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

    private fun AnimeCardItem.toSearchResponse(): SearchResponse? {
        val itemSlug = slug ?: return null
        val itemTitle = title ?: return null
        val link = buildString {
            append("$mainUrl/watch/$itemSlug")
            if (!anilistId.isNullOrBlank()) append("?anilist_id=$anilistId")
        }

        val tvType = if (format.equals("MOVIE", ignoreCase = true)) TvType.AnimeMovie else TvType.Anime

        return newAnimeSearchResponse(itemTitle, link, tvType) {
            this.posterUrl = coverImage ?: poster
            addDubStatus(
                dubExist = (dubEpisodes ?: 0) > 0,
                subExist = (subEpisodes ?: 1) > 0
            )
        }
    }

    // --- JSON Models ---
    data class EpisodeLoadData(
        val slug: String,
        val anilistId: String?,
        val ep: Int,
        val lang: String,
        val langLabel: String
    )

    data class AnimeListResponse(
        @JsonProperty("data")
        @JsonAlias("results", "items", "animes", "list")
        val data: List<AnimeCardItem>? = null
    )

    data class AnimeCardItem(
        @JsonProperty("slug")
        @JsonAlias("id", "animeSlug")
        val slug: String? = null,
        @JsonProperty("anilist_id")
        @JsonAlias("anilistId")
        val anilistId: String? = null,
        @JsonProperty("title")
        @JsonAlias("name", "englishTitle", "romajiTitle")
        val title: String? = null,
        @JsonProperty("coverImage")
        @JsonAlias("cover", "image", "thumbnail")
        val coverImage: String? = null,
        @JsonProperty("poster") val poster: String? = null,
        @JsonProperty("format")
        @JsonAlias("type")
        val format: String? = null,
        @JsonProperty("subCount")
        @JsonAlias("sub", "subEpisodes")
        val subEpisodes: Int? = null,
        @JsonProperty("dubCount")
        @JsonAlias("dub", "dubEpisodes")
        val dubEpisodes: Int? = null
    )

    data class AnimeDetailResponse(
        @JsonProperty("title")
        @JsonAlias("name")
        val title: String? = null,
        @JsonProperty("anilist_id")
        @JsonAlias("anilistId")
        val anilistId: String? = null,
        @JsonProperty("description")
        @JsonAlias("synopsis", "overview")
        val description: String? = null,
        @JsonProperty("coverImage")
        @JsonAlias("cover", "poster", "image")
        val coverImage: String? = null,
        @JsonProperty("bannerImage")
        @JsonAlias("banner")
        val bannerImage: String? = null,
        @JsonProperty("genres") val genres: List<String>? = null,
        @JsonProperty("format")
        @JsonAlias("type")
        val format: String? = null,
        @JsonProperty("status") val status: String? = null,
        @JsonProperty("year")
        @JsonAlias("releaseYear", "seasonYear")
        val year: Int? = null,
        @JsonProperty("subCount")
        @JsonAlias("sub")
        val subCount: Int? = null,
        @JsonProperty("dubCount")
        @JsonAlias("dub")
        val dubCount: Int? = null,
        @JsonProperty("languages")
        @JsonAlias("availableLanguages", "audioLanguages")
        val availableLanguages: List<String>? = null,
        @JsonProperty("episodes") val episodes: List<EpisodeItem>? = null
    )

    data class EpisodeItem(
        @JsonProperty("number")
        @JsonAlias("ep", "episode", "episodeNumber")
        val number: Int? = null,
        @JsonProperty("title")
        @JsonAlias("name")
        val title: String? = null,
        @JsonProperty("thumbnail")
        @JsonAlias("image", "poster")
        val thumbnail: String? = null,
        @JsonProperty("hasSub") val hasSub: Boolean? = null,
        @JsonProperty("hasDub") val hasDub: Boolean? = null,
        @JsonProperty("languages")
        @JsonAlias("audios", "langs")
        val languages: List<String>? = null
    )

    data class WatchServerResponse(
        @JsonProperty("embedUrl")
        @JsonAlias("embed", "url", "link")
        val embedUrl: String? = null,
        @JsonProperty("iframeUrl")
        @JsonAlias("iframe")
        val iframeUrl: String? = null,
        @JsonProperty("streamUrl")
        @JsonAlias("stream", "file", "m3u8")
        val streamUrl: String? = null,
        @JsonProperty("subtitles")
        @JsonAlias("tracks")
        val subtitles: List<SubtitleItem>? = null
    )

    data class SubtitleItem(
        @JsonProperty("lang")
        @JsonAlias("label", "language")
        val lang: String? = null,
        @JsonProperty("url")
        @JsonAlias("file", "src")
        val url: String? = null
    )
}

