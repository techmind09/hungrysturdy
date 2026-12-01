package com.hungrysturdy

import android.net.Uri
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class FMHYPlayProvider : MainAPI() {
    override var mainUrl = "https://aiometadata.elfhosted.com/stremio/c4de7c76-33cf-4043-bea0-aa539117a10d"
    override var name = "FMHYPlay"
    override val hasMainPage = true
    override var lang = "en"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Anime,
        TvType.Live
    )

    companion object {
        private const val AIO_BASE = "https://aiometadata.elfhosted.com/stremio/c4de7c76-33cf-4043-bea0-aa539117a10d"
        private const val CINEMETA = "https://v3-cinemeta.strem.io"
        private const val KITSU = "https://anime-kitsu.strem.fun"
        private const val IPTV_MAIN = "https://iptv-org.github.io/iptv/index.m3u"
        private const val INDEX_URL = "https://raw.githubusercontent.com/AnantPlay/sources/main/index.json"
        private const val SOURCES_TXT_URL = "https://raw.githubusercontent.com/fmhyplay/sources/main/sources.txt"

        private const val ENABLE_ADULT = true

        private val GENRES = listOf(
            "Action", "Adventure", "Animation", "Biography", "Comedy",
            "Crime", "Documentary", "Drama", "Family", "Fantasy",
            "History", "Horror", "Mystery", "Romance", "Sci-Fi",
            "Sport", "Thriller", "War", "Western"
        )

        private val IPTV_CATEGORIES = listOf(
            "Movies", "Series", "Entertainment", "General", "Kids",
            "Animation", "Family", "News", "Documentary", "Education",
            "Science", "Sports", "Music", "Comedy", "Lifestyle",
            "Cooking", "Travel", "Culture", "Classic"
        )

        private val SITE_ROWS = listOf("movies", "tv", "sports", "anime", "live", "more")

        private val SITE_LANGUAGES = listOf(
            "Indian Languages", "Arabic", "Bangla", "Bulgarian", "Chinese",
            "Czech", "Filipino", "Finnish", "French", "German",
            "Greek", "Hebrew", "Hungarian", "Indonesian", "Italian",
            "Japanese", "Korean", "Persian", "Polish", "Portuguese",
            "Romanian", "Russian", "Slovak", "Spanish", "Swedish",
            "Turkish", "Ukrainian", "Uzbek", "Vietnamese"
        )
    }

    private data class IndexSource(
        val id: String,
        val type: String,
        val url: String,
        val isAdult: Boolean,
        val isDefault: Boolean
    )

    private data class IptvChannel(
        val name: String,
        val url: String,
        val logo: String,
        val group: String,
        val ua: String,
        val ref: String
    )

    private data class DeeplinkRule(
        val key: String,
        val movie: String,
        val tv: String,
        val episode: String,
        val anime: String
    )

    private data class DirectorySite(
        val name: String,
        val url: String,
        val mirrors: List<String>,
        val tags: List<String>,
        val group: String,
        val pick: Boolean
    )

    private data class EventStreamLink(
        val name: String,
        val url: String
    )

    private data class SportsEventItem(
        val title: String,
        val league: String,
        val sport: String,
        val startEpoch: Long,
        val poster: String,
        val links: List<EventStreamLink>
    )

    @Volatile private var cachedIndex: List<IndexSource>? = null
    @Volatile private var cachedChannels: List<IptvChannel>? = null
    @Volatile private var cachedDeeplinks: Map<String, DeeplinkRule>? = null
    @Volatile private var cachedRowSites: Map<String, List<DirectorySite>>? = null
    @Volatile private var cachedLangSites: Map<String, List<DirectorySite>>? = null
    @Volatile private var cachedEvents: List<SportsEventItem>? = null

    private suspend fun <T, R> List<T>.parallelMap(block: suspend (T) -> R): List<R> = coroutineScope {
        map { item -> async { block(item) } }.awaitAll()
    }

    private suspend fun getIndexSources(): List<IndexSource> {
        cachedIndex?.let { return it }
        val list = mutableListOf<IndexSource>()
        val seenUrls = mutableSetOf<String>()

        val indexText = runCatching { app.get(INDEX_URL).text }.getOrDefault("")
        runCatching {
            val arr = JSONObject(indexText).optJSONArray("sources") ?: return@runCatching
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val url = obj.optString("url").trim()
                if (url.isEmpty() || !seenUrls.add(url)) continue
                list.add(
                    IndexSource(
                        id = obj.optString("id"),
                        type = obj.optString("type"),
                        url = url,
                        isAdult = obj.optBoolean("adult", false),
                        isDefault = obj.optBoolean("default", true)
                    )
                )
            }
        }

        val txtRaw = runCatching { app.get(SOURCES_TXT_URL).text }.getOrDefault("")
        for (rawLine in txtRaw.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split("|", limit = 3)
            if (parts.size < 2) continue

            val label = parts[0].trim()
            val url = parts[1].trim()
            val isAdult = parts.getOrNull(2)?.trim() == "18"
            if (!url.startsWith("http") || !seenUrls.add(url)) continue

            if (label == "@deeplinks") {
                list.add(IndexSource("txt-deeplinks", "deeplinks", url, false, true))
            } else if (!label.startsWith("@")) {
                list.add(IndexSource(label, "playlist", url, isAdult, true))
            }
        }

        cachedIndex = list
        return list
    }

    private fun sourceByType(type: String): IndexSource? =
        cachedIndex?.firstOrNull { it.type == type && it.isDefault && (!it.isAdult || ENABLE_ADULT) }

    override val mainPage = buildList {
        add(MainPageData("Movies · Trending", "$AIO_BASE/catalog/movie/tmdb.trending/genre=Week.json"))
        add(MainPageData("Movies · Popular", "$AIO_BASE/catalog/movie/tmdb.top.json"))
        add(MainPageData("TV · Trending", "$AIO_BASE/catalog/series/tmdb.trending/genre=Week.json"))
        add(MainPageData("TV · Popular", "$AIO_BASE/catalog/series/tmdb.top.json"))
        add(MainPageData("Anime · Airing", "$AIO_BASE/catalog/anime/mal.airing.json"))
        add(MainPageData("Anime · Season Top", "$AIO_BASE/catalog/anime/mal.season_top.json"))

        add(MainPageData("Sports · Cricket", "events:Cricket"))
        add(MainPageData("Sports · All Events", "events:ALL"))

        SITE_ROWS.forEach { row ->
            val label = row.replaceFirstChar { it.uppercase() }
            add(MainPageData("Sites · $label", "siterow:$row"))
        }

        SITE_LANGUAGES.forEach { langName ->
            add(MainPageData("Lang · $langName", "sitelang:$langName"))
        }

        GENRES.forEach { genre ->
            add(MainPageData("Movies · $genre", "$CINEMETA/catalog/movie/top/genre=$genre.json"))
        }
        GENRES.forEach { genre ->
            add(MainPageData("TV · $genre", "$CINEMETA/catalog/series/top/genre=$genre.json"))
        }
        IPTV_CATEGORIES.forEach { cat ->
            add(MainPageData("Live TV · $cat", "iptv:$cat"))
        }
        if (ENABLE_ADULT) {
            add(MainPageData("Live TV · Mature", "iptv:Mature"))
        }
    }

    private fun parseM3u(m3u: String): List<IptvChannel> {
        val list = mutableListOf<IptvChannel>()
        var name = ""
        var logo = ""
        var group = "Other"
        var ua = ""
        var ref = ""
        var active = false

        for (rawLine in m3u.lines()) {
            val line = rawLine.trim()
            if (line.startsWith("#EXTINF")) {
                active = true
                logo = extractAttr(line, "tvg-logo")
                group = extractAttr(line, "group-title").ifEmpty { "Other" }
                ua = extractAttr(line, "http-user-agent")
                ref = extractAttr(line, "http-referrer")
                name = line.substringAfterLast(",", "").trim()
            } else if (active && line.startsWith("#EXTVLCOPT:")) {
                if (line.contains("http-referrer=")) ref = line.substringAfter("http-referrer=")
                if (line.contains("http-user-agent=")) ua = line.substringAfter("http-user-agent=")
            } else if (active && line.isNotEmpty() && !line.startsWith("#")) {
                if (line.startsWith("http") && name.isNotEmpty()) {
                    list.add(IptvChannel(name, line, logo, group, ua, ref))
                }
                active = false
            }
        }
        return list
    }

    private fun extractAttr(line: String, key: String): String {
        val token = "$key=\""
        val start = line.indexOf(token)
        if (start < 0) return ""
        val end = line.indexOf('"', start + token.length)
        return if (end > start) line.substring(start + token.length, end) else ""
    }

    private suspend fun getIptvChannels(): List<IptvChannel> {
        cachedChannels?.let { return it }
        getIndexSources()

        val allChannels = mutableListOf<IptvChannel>()
        val mainSrc = cachedIndex?.firstOrNull { it.id == "iptv-org" }
        val mainUrl = mainSrc?.url?.ifEmpty { IPTV_MAIN } ?: IPTV_MAIN
        val mainText = runCatching { app.get(mainUrl).text }.getOrDefault("")
        allChannels.addAll(parseM3u(mainText))

        val playlistSources = cachedIndex.orEmpty().filter {
            it.type == "playlist" && it.id != "iptv-org" && (!it.isAdult || ENABLE_ADULT)
        }
        val extraLists = playlistSources.parallelMap { src ->
            val m3u = runCatching { app.get(src.url).text }.getOrDefault("")
            parseM3u(m3u).map { ch ->
                if (src.isAdult) ch.copy(group = "Mature") else ch
            }
        }
        extraLists.forEach { allChannels.addAll(it) }

        cachedChannels = allChannels
        return allChannels
    }

    private suspend fun getDeeplinkRules(): Map<String, DeeplinkRule> {
        cachedDeeplinks?.let { return it }
        getIndexSources()
        val dlSources = cachedIndex.orEmpty().filter { it.type == "deeplinks" }
        val map = LinkedHashMap<String, DeeplinkRule>()

        for (dlSrc in dlSources) {
            val jsonText = runCatching { app.get(dlSrc.url).text }.getOrDefault("{}")
            runCatching {
                val root = JSONObject(jsonText)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val domain = keys.next()
                    if (domain.startsWith("@")) continue
                    val obj = root.optJSONObject(domain) ?: continue
                    val rule = DeeplinkRule(
                        key = domain,
                        movie = obj.optString("movie"),
                        tv = obj.optString("tv"),
                        episode = obj.optString("episode").ifEmpty { obj.optString("tv") },
                        anime = obj.optString("anime")
                    )
                    map.putIfAbsent(domain, rule)
                    val shortName = "~" + domain.replaceFirst("\\.[^.]+$".toRegex(), "")
                    map.putIfAbsent(shortName, rule)
                }
            }
        }
        cachedDeeplinks = map
        return map
    }

    private fun resolveDeeplinkTemplate(template: String, baseHost: String, params: Map<String, String>): String? {
        if (template.isEmpty()) return null
        var result = template
        val matches = Regex("""\{(\w+)\}""").findAll(template).toList()
        for (match in matches) {
            val key = match.groupValues[1]
            val value = params[key]
            if (value.isNullOrEmpty()) return null
            result = result.replace("{$key}", Uri.encode(value))
        }
        return if (result.startsWith("http")) result else "https://$baseHost$result"
    }

    private suspend fun loadSitesData() {
        if (cachedRowSites != null && cachedLangSites != null) return
        getIndexSources()
        val sitesSrc = sourceByType("sites") ?: return
        val raw = runCatching { app.get(sitesSrc.url).text }.getOrDefault("{}")

        val rowMap = LinkedHashMap<String, List<DirectorySite>>()
        val langMap = LinkedHashMap<String, List<DirectorySite>>()

        fun parseSiteArray(arr: JSONArray?): List<DirectorySite> {
            if (arr == null) return emptyList()
            val out = mutableListOf<DirectorySite>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val sName = obj.optString("name").trim()
                val sUrl = obj.optString("url").trim()
                if (sName.isEmpty() || !sUrl.startsWith("http")) continue

                val mirrorsList = mutableListOf<String>()
                val mirrorsArr = obj.optJSONArray("mirrors")
                if (mirrorsArr != null) {
                    for (m in 0 until mirrorsArr.length()) {
                        val mu = mirrorsArr.optString(m).trim()
                        if (mu.startsWith("http")) mirrorsList.add(mu)
                    }
                }

                val tagsList = mutableListOf<String>()
                val tagsArr = obj.optJSONArray("tags")
                if (tagsArr != null) {
                    for (t in 0 until tagsArr.length()) {
                        val tg = tagsArr.optString(t).trim()
                        if (tg.isNotEmpty()) tagsList.add(tg)
                    }
                }

                out.add(
                    DirectorySite(
                        name = sName,
                        url = sUrl,
                        mirrors = mirrorsList,
                        tags = tagsList,
                        group = obj.optString("group"),
                        pick = obj.optBoolean("pick", false)
                    )
                )
            }
            return out.sortedByDescending { it.pick }
        }

        runCatching {
            val root = JSONObject(raw)
            val rowsObj = root.optJSONObject("rows")
            if (rowsObj != null) {
                val keys = rowsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    rowMap[key] = parseSiteArray(rowsObj.optJSONArray(key))
                }
            }
            val langsObj = root.optJSONObject("languages")
            if (langsObj != null) {
                val keys = langsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    langMap[key] = parseSiteArray(langsObj.optJSONArray(key))
                }
            }
        }

        cachedRowSites = rowMap
        cachedLangSites = langMap
    }

    private suspend fun getSportsEvents(): List<SportsEventItem> {
        cachedEvents?.let { return it }
        getIndexSources()
        val evSrc = sourceByType("events") ?: return emptyList()
        val raw = runCatching { app.get(evSrc.url).text }.getOrDefault("{}")
        val list = mutableListOf<SportsEventItem>()

        runCatching {
            val eventsArr = JSONObject(raw).optJSONArray("events") ?: return@runCatching
            for (i in 0 until eventsArr.length()) {
                val ev = eventsArr.optJSONObject(i) ?: continue
                val title = ev.optString("title").trim()
                if (title.isEmpty()) continue

                val links = mutableListOf<EventStreamLink>()
                val linksArr = ev.optJSONArray("links")
                if (linksArr != null) {
                    for (j in 0 until linksArr.length()) {
                        val lObj = linksArr.optJSONObject(j) ?: continue
                        val lName = lObj.optString("name").ifEmpty { "Stream ${j + 1}" }
                        val lUrl = lObj.optString("url").trim()
                        if (lUrl.startsWith("http")) {
                            links.add(EventStreamLink(lName, lUrl))
                        }
                    }
                }
                if (links.isEmpty()) continue

                val logosArr = ev.optJSONArray("logos")
                val poster = if (logosArr != null && logosArr.length() > 0) logosArr.optString(0) else ""

                list.add(
                    SportsEventItem(
                        title = title,
                        league = ev.optString("league"),
                        sport = ev.optString("sport").ifEmpty { "Sports" },
                        startEpoch = ev.optLong("start", 0L),
                        poster = poster,
                        links = links
                    )
                )
            }
        }

        cachedEvents = list
        return list
    }

    private fun formatEpochIst(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        return runCatching {
            val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH).apply {
                timeZone = TimeZone.getTimeZone("Asia/Kolkata")
            }
            sdf.format(Date(epochSec * 1000L))
        }.getOrDefault("")
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val data = request.data

        if (data.startsWith("iptv:")) {
            val cat = data.removePrefix("iptv:")
            val channels = getIptvChannels()
                .filter { it.group.split(";").any { g -> g.equals(cat, ignoreCase = true) } }
                .drop((page - 1) * 40)
                .take(40)

            val items = channels.map { ch ->
                val dataJson = JSONObject().apply {
                    put("kind", "live")
                    put("name", ch.name)
                    put("url", ch.url)
                    put("logo", ch.logo)
                    put("ua", ch.ua)
                    put("ref", ch.ref)
                }.toString()

                newLiveSearchResponse(ch.name, dataJson, TvType.Live) {
                    this.posterUrl = ch.logo.ifEmpty { null }
                }
            }
            return newHomePageResponse(request.name, items, channels.size == 40)
        }

        if (data.startsWith("events:")) {
            if (page > 1) return newHomePageResponse(request.name, emptyList(), false)
            val sportFilter = data.removePrefix("events:")
            val filtered = getSportsEvents().filter {
                sportFilter.equals("ALL", ignoreCase = true) || it.sport.equals(sportFilter, ignoreCase = true)
            }

            val items = filtered.map { ev ->
                val timeStr = formatEpochIst(ev.startEpoch)
                val displayName = buildString {
                    append(ev.title)
                    if (ev.league.isNotEmpty()) append(" · ${ev.league}")
                    if (timeStr.isNotEmpty()) append(" ($timeStr)")
                }
                val linksJson = JSONArray().apply {
                    ev.links.forEach {
                        put(JSONObject().put("name", it.name).put("url", it.url))
                    }
                }
                val dataJson = JSONObject().apply {
                    put("kind", "event")
                    put("title", ev.title)
                    put("league", ev.league)
                    put("sport", ev.sport)
                    put("time", timeStr)
                    put("poster", ev.poster)
                    put("links", linksJson)
                }.toString()

                newLiveSearchResponse(displayName, dataJson, TvType.Live) {
                    this.posterUrl = ev.poster.ifEmpty { null }
                }
            }
            return newHomePageResponse(request.name, items, false)
        }

        if (data.startsWith("siterow:") || data.startsWith("sitelang:")) {
            loadSitesData()
            val sitesList = if (data.startsWith("siterow:")) {
                cachedRowSites?.get(data.removePrefix("siterow:")).orEmpty()
            } else {
                cachedLangSites?.get(data.removePrefix("sitelang:")).orEmpty()
            }

            val paged = sitesList.drop((page - 1) * 40).take(40)
            val items = paged.map { s ->
                val allUrls = (listOf(s.url) + s.mirrors).distinct()
                val dataJson = JSONObject().apply {
                    put("kind", "site")
                    put("name", s.name)
                    put("url", s.url)
                    put("group", s.group)
                    put("tags", JSONArray(s.tags))
                    put("urls", JSONArray(allUrls))
                }.toString()

                newMovieSearchResponse(s.name, dataJson, TvType.Movie)
            }
            return newHomePageResponse(request.name, items, paged.size == 40)
        }

        val pagedUrl = if (page > 1) {
            val skip = (page - 1) * 20
            if (data.contains("genre=")) data.replace(".json", "&skip=$skip.json")
            else data.replace(".json", "/skip=$skip.json")
        } else data

        val res = runCatching { app.get(pagedUrl).text }.getOrDefault("")
        val isAnime = pagedUrl.contains("/anime/")
        val defaultType = when {
            isAnime -> "series"
            pagedUrl.contains("/series/") -> "series"
            else -> "movie"
        }
        val items = parseCatalogJson(res, defaultType = defaultType, isAnime = isAnime)
        return newHomePageResponse(request.name, items, items.isNotEmpty())
    }

    private fun parseCatalogJson(jsonStr: String, defaultType: String, isAnime: Boolean): List<SearchResponse> {
        if (jsonStr.isBlank()) return emptyList()
        val metas = runCatching { JSONObject(jsonStr).optJSONArray("metas") }.getOrNull() ?: return emptyList()
        val items = mutableListOf<SearchResponse>()

        for (i in 0 until metas.length()) {
            val obj = metas.getJSONObject(i)
            var id = obj.optString("id")
            if (!id.startsWith("tt")) {
                id = obj.optString("imdb_id").ifEmpty { obj.optString("_imdbId") }
            }
            id = id.replaceFirst(":.*$".toRegex(), "")
            val title = obj.optString("name")
            if (!id.startsWith("tt") || title.isEmpty()) continue

            val typeStr = obj.optString("type").let {
                if (it == "movie" || it == "series") it else defaultType
            }
            val poster = obj.optString("poster").replace("/poster/small/", "/poster/medium/")
            val tvType = when {
                isAnime || obj.optInt("_malId", 0) > 0 -> TvType.Anime
                typeStr == "series" -> TvType.TvSeries
                else -> TvType.Movie
            }

            val metaUrl = "$AIO_BASE/meta/$typeStr/$id.json"
            items.add(
                newMovieSearchResponse(title, metaUrl, tvType) {
                    this.posterUrl = poster.ifEmpty { null }
                }
            )
        }
        return items
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val results = mutableListOf<SearchResponse>()

        listOf("movie", "series").forEach { type ->
            runCatching {
                val res = app.get("$CINEMETA/catalog/$type/top/search=$encoded.json").text
                results.addAll(parseCatalogJson(res, type, isAnime = false).take(15))
            }
        }

        runCatching {
            val res = app.get("$KITSU/catalog/anime/kitsu-anime-list/search=$encoded.json").text
            results.addAll(parseCatalogJson(res, "series", isAnime = true).take(10))
        }

        getSportsEvents()
            .filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.league.contains(query, ignoreCase = true) ||
                    it.sport.contains(query, ignoreCase = true)
            }
            .take(15)
            .forEach { ev ->
                val linksJson = JSONArray().apply {
                    ev.links.forEach { put(JSONObject().put("name", it.name).put("url", it.url)) }
                }
                val dataJson = JSONObject().apply {
                    put("kind", "event")
                    put("title", ev.title)
                    put("league", ev.league)
                    put("sport", ev.sport)
                    put("time", formatEpochIst(ev.startEpoch))
                    put("poster", ev.poster)
                    put("links", linksJson)
                }.toString()

                results.add(
                    newLiveSearchResponse(ev.title, dataJson, TvType.Live) {
                        this.posterUrl = ev.poster.ifEmpty { null }
                    }
                )
            }

        getIptvChannels()
            .filter { it.name.contains(query, ignoreCase = true) }
            .take(15)
            .forEach { ch ->
                val dataJson = JSONObject().apply {
                    put("kind", "live")
                    put("name", ch.name)
                    put("url", ch.url)
                    put("logo", ch.logo)
                    put("ua", ch.ua)
                    put("ref", ch.ref)
                }.toString()

                results.add(
                    newLiveSearchResponse(ch.name, dataJson, TvType.Live) {
                        this.posterUrl = ch.logo.ifEmpty { null }
                    }
                )
            }

        return results
    }

    override suspend fun load(url: String): LoadResponse {
        if (url.trim().startsWith("{")) {
            val obj = JSONObject(url)
            val kind = obj.optString("kind")

            if (kind == "event") {
                val title = obj.optString("title", "Sports Event")
                val poster = obj.optString("poster")
                val sport = obj.optString("sport", "Sports")
                val league = obj.optString("league", "")
                val time = obj.optString("time", "")
                val desc = listOf(sport, league, time).filter { it.isNotEmpty() }.joinToString(" · ")
                return newLiveStreamLoadResponse(title, url, url) {
                    this.posterUrl = poster.ifEmpty { null }
                    this.plot = desc
                }
            }

            if (kind == "site") {
                val sName = obj.optString("name", "Streaming Site")
                val sUrl = obj.optString("url")
                val group = obj.optString("group")
                val tagsArr = obj.optJSONArray("tags")
                val tags = mutableListOf<String>()
                if (tagsArr != null) {
                    for (i in 0 until tagsArr.length()) tags.add(tagsArr.optString(i))
                }
                return newMovieLoadResponse(sName, url, TvType.Movie, url) {
                    this.plot = buildString {
                        if (group.isNotEmpty()) append("Group: $group\n")
                        if (tags.isNotEmpty()) append("Tags: ${tags.joinToString(", ")}\n")
                        append("URL: $sUrl")
                    }
                    this.tags = tags
                }
            }

            val title = obj.optString("name", "Live TV")
            val logo = obj.optString("logo")
            return newLiveStreamLoadResponse(title, url, url) {
                this.posterUrl = logo.ifEmpty { null }
            }
        }

        var res = runCatching { app.get(url).text }.getOrDefault("")
        var meta = runCatching { JSONObject(res).optJSONObject("meta") }.getOrNull()
        if (meta == null && url.startsWith(AIO_BASE)) {
            val fallbackUrl = url.replace(AIO_BASE, CINEMETA)
            res = runCatching { app.get(fallbackUrl).text }.getOrDefault("")
            meta = JSONObject(res).getJSONObject("meta")
        } else if (meta == null) {
            meta = JSONObject(res).getJSONObject("meta")
        }

        val id = meta.optString("id").replaceFirst(":.*$".toRegex(), "")
        val type = meta.optString("type", "movie")
        var tmdbId = meta.optInt("_tmdbId", 0)
            .let { if (it > 0) it else meta.optInt("moviedb_id", 0) }
            .let { if (it > 0) it.toString() else "" }

        if (tmdbId.isEmpty() && id.startsWith("tt")) {
            runCatching {
                val findJson = app.get(
                    "https://api.themoviedb.org/3/find/$id?api_key=201364096e956ebb45bb6e3ca732b323&external_source=imdb_id"
                ).text
                val root = JSONObject(findJson)
                val arr = if (type == "series") root.optJSONArray("tv_results") else root.optJSONArray("movie_results")
                if (arr != null && arr.length() > 0) {
                    val found = arr.getJSONObject(0).optInt("id", 0)
                    if (found > 0) tmdbId = found.toString()
                }
            }
        }

        val title = meta.optString("name")
        val poster = meta.optString("poster").replace("/poster/small/", "/poster/medium/")
        val bg = meta.optString("background")
        val plot = meta.optString("description")
        val year = Regex("\\d{4}").find(meta.optString("releaseInfo", meta.optString("year")))?.value?.toIntOrNull()
        val genresArr = meta.optJSONArray("genres") ?: meta.optJSONArray("genre")
        val tagsList = mutableListOf<String>()
        if (genresArr != null) {
            for (i in 0 until genresArr.length()) {
                tagsList.add(genresArr.getString(i))
            }
        }

        if (type == "series") {
            val videos = meta.optJSONArray("videos")
            val episodes = mutableListOf<Episode>()
            if (videos != null) {
                for (i in 0 until videos.length()) {
                    val ep = videos.getJSONObject(i)
                    val s = ep.optInt("season", 0)
                    val e = ep.optInt("episode", ep.optInt("number", 0))
                    if (s < 1 || e < 1) continue

                    val epData = JSONObject().apply {
                        put("kind", "media")
                        put("type", "series")
                        put("imdb", id)
                        put("tmdb", tmdbId)
                        put("season", s)
                        put("episode", e)
                    }.toString()

                    episodes.add(
                        newEpisode(epData) {
                            this.name = ep.optString("name", ep.optString("title", "Episode $e"))
                            this.season = s
                            this.episode = e
                            this.posterUrl = ep.optString("thumbnail").ifEmpty { null }
                            this.description = ep.optString("overview", ep.optString("description"))
                        }
                    )
                }
            }
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster.ifEmpty { null }
                this.backgroundPosterUrl = bg.ifEmpty { null }
                this.plot = plot
                this.year = year
                this.tags = tagsList
            }
        }

        val movieData = JSONObject().apply {
            put("kind", "media")
            put("type", "movie")
            put("imdb", id)
            put("tmdb", tmdbId)
        }.toString()

        return newMovieLoadResponse(title, url, TvType.Movie, movieData) {
            this.posterUrl = poster.ifEmpty { null }
            this.backgroundPosterUrl = bg.ifEmpty { null }
            this.plot = plot
            this.year = year
            this.tags = tagsList
        }
    }

    private fun buildServerUrls(
        type: String,
        imdb: String,
        tmdb: String,
        season: Int,
        episode: Int
    ): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        if (type == "movie") {
            if (imdb.isNotEmpty()) {
                list.add("VidSrc IMDB" to "https://vidsrc.xyz/embed/movie/$imdb")
                list.add("VidSrcCC IMDB" to "https://vidsrc.cc/v2/embed/movie/$imdb")
                list.add("MultiEmbed" to "https://multiembed.mov/?video_id=$imdb")
            }
            if (tmdb.isNotEmpty()) {
                list.add("VidSrc TMDB" to "https://vidsrc.xyz/embed/movie/$tmdb")
                list.add("VidLink" to "https://vidlink.pro/movie/$tmdb")
                list.add("AutoEmbed" to "https://player.autoembed.cc/embed/movie/$tmdb")
                list.add("EmbedSu" to "https://embed.su/embed/movie/$tmdb")
            }
        } else {
            if (imdb.isNotEmpty()) {
                list.add("VidSrc IMDB" to "https://vidsrc.xyz/embed/tv/$imdb/$season/$episode")
                list.add("VidSrcCC IMDB" to "https://vidsrc.cc/v2/embed/tv/$imdb/$season/$episode")
                list.add("MultiEmbed" to "https://multiembed.mov/?video_id=$imdb&s=$season&e=$episode")
            }
            if (tmdb.isNotEmpty()) {
                list.add("VidSrc TMDB" to "https://vidsrc.xyz/embed/tv/$tmdb/$season/$episode")
                list.add("VidLink" to "https://vidlink.pro/tv/$tmdb/$season/$episode")
                list.add("AutoEmbed" to "https://player.autoembed.cc/embed/tv/$tmdb/$season/$episode")
                list.add("EmbedSu" to "https://embed.su/embed/tv/$tmdb/$season/$episode")
            }
        }
        return list
    }

    private suspend fun buildDeeplinkUrls(
        type: String,
        imdb: String,
        tmdb: String,
        season: Int,
        episode: Int,
        maxSites: Int = 6
    ): List<Pair<String, String>> {
        val rules = getDeeplinkRules()
        val params = mapOf(
            "tmdb" to tmdb,
            "imdb" to imdb,
            "season" to season.toString(),
            "episode" to episode.toString()
        )
        val out = mutableListOf<Pair<String, String>>()
        for ((key, rule) in rules) {
            if (key.startsWith("~")) continue
            val tpl = if (type == "movie") rule.movie else rule.episode
            val built = resolveDeeplinkTemplate(tpl, key, params) ?: continue
            val label = key.removePrefix("www.").substringBefore(".")
                .replaceFirstChar { it.uppercase() }
            out.add(label to built)
            if (out.size >= maxSites) break
        }
        return out
    }

    private suspend fun resolveSource(
        serverLabel: String,
        targetUrl: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val wrappedCallback: (ExtractorLink) -> Unit = { link ->
            runCatching {
                val host = runCatching { URI(link.url).host?.removePrefix("www.") }.getOrNull().orEmpty()
                val cleanName = if (host.isNotEmpty()) "$serverLabel ($host)" else serverLabel
                callback(
                    newExtractorLink(
                        source = serverLabel,
                        name = cleanName,
                        url = link.url,
                        type = link.type
                    ) {
                        this.referer = link.referer.ifEmpty { referer }
                        this.headers = link.headers
                        this.quality = link.quality
                        this.extractorData = link.extractorData
                    }
                )
            }
        }

        loadExtractor(targetUrl, referer, subtitleCallback, wrappedCallback)
        FMHYStreamExtractor().getUrl(targetUrl, referer, subtitleCallback, wrappedCallback)
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val obj = JSONObject(data)
        val kind = obj.optString("kind")

        if (kind == "live") {
            val streamUrl = obj.getString("url")
            val chName = obj.optString("name", "Live")
            val ua = obj.optString("ua")
            val ref = obj.optString("ref")
            val headers = mutableMapOf<String, String>()
            if (ua.isNotEmpty()) headers["User-Agent"] = ua
            if (ref.isNotEmpty()) headers["Referer"] = ref

            val linkType = when {
                streamUrl.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
                streamUrl.endsWith(".mp3", ignoreCase = true) -> ExtractorLinkType.VIDEO
                else -> ExtractorLinkType.M3U8
            }

            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = chName,
                    url = streamUrl,
                    type = linkType
                ) {
                    this.referer = ref
                    this.headers = headers
                    this.quality = Qualities.Unknown.value
                }
            )
            return true
        }

        if (kind == "event") {
            val linksArr = obj.optJSONArray("links") ?: return false
            val streamEntries = mutableListOf<EventStreamLink>()
            for (i in 0 until linksArr.length()) {
                val item = linksArr.optJSONObject(i) ?: continue
                val lUrl = item.optString("url")
                if (lUrl.startsWith("http")) {
                    streamEntries.add(EventStreamLink(item.optString("name", "Stream"), lUrl))
                }
            }

            streamEntries.take(6).parallelMap { entry ->
                runCatching {
                    resolveSource(entry.name, entry.url, entry.url, subtitleCallback, callback)
                }
            }
            return true
        }

        if (kind == "site") {
            val urlsArr = obj.optJSONArray("urls")
            val candidateUrls = mutableListOf<String>()
            if (urlsArr != null) {
                for (i in 0 until urlsArr.length()) {
                    val u = urlsArr.optString(i)
                    if (u.startsWith("http")) candidateUrls.add(u)
                }
            } else {
                val single = obj.optString("url")
                if (single.startsWith("http")) candidateUrls.add(single)
            }

            val siteName = obj.optString("name", "Site")
            candidateUrls.take(4).parallelMap { targetUrl ->
                runCatching {
                    resolveSource(siteName, targetUrl, targetUrl, subtitleCallback, callback)
                }
            }
            return true
        }

        val imdb = obj.optString("imdb")
        val tmdb = obj.optString("tmdb")
        val type = obj.optString("type")
        val season = obj.optInt("season", 1)
        val episode = obj.optInt("episode", 1)

        buildServerUrls(type, imdb, tmdb, season, episode).parallelMap { (label, serverUrl) ->
            runCatching {
                resolveSource(label, serverUrl, mainUrl, subtitleCallback, callback)
            }
        }

        buildDeeplinkUrls(type, imdb, tmdb, season, episode).parallelMap { (label, pageUrl) ->
            runCatching {
                resolveSource(label, pageUrl, pageUrl, subtitleCallback, callback)
            }
        }

        return true
    }
}

