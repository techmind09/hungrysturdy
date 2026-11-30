package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class FMHYPlayProvider : MainAPI() {
    override var mainUrl = "https://v3-cinemeta.strem.io"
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
        private const val CINEMETA = "https://v3-cinemeta.strem.io"
        private const val KITSU = "https://anime-kitsu.strem.fun"
        private const val IPTV_MAIN = "https://iptv-org.github.io/iptv/index.m3u"
        private const val INDEX_URL = "https://raw.githubusercontent.com/AnantPlay/sources/main/index.json"
        private const val ENABLE_ADULT = false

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
        val languagesUrl: String,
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

    private data class SiteTemplate(
        val domain: String,
        val movie: String,
        val episode: String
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
    @Volatile private var cachedDeeplinks: List<SiteTemplate>? = null
    @Volatile private var cachedRowSites: Map<String, List<DirectorySite>>? = null
    @Volatile private var cachedLangSites: Map<String, List<DirectorySite>>? = null
    @Volatile private var cachedEvents: List<SportsEventItem>? = null

    private suspend fun <T, R> List<T>.parallelMap(block: suspend (T) -> R): List<R> = coroutineScope {
        map { item -> async { block(item) } }.awaitAll()
    }

    private suspend fun getIndexSources(): List<IndexSource> {
        cachedIndex?.let { return it }
        val text = runCatching { app.get(INDEX_URL).text }.getOrDefault("")
        val list = mutableListOf<IndexSource>()

        runCatching {
            val arr = JSONObject(text).optJSONArray("sources") ?: return@runCatching
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val url = obj.optString("url")
                if (url.isEmpty()) continue
                list.add(
                    IndexSource(
                        id = obj.optString("id"),
                        type = obj.optString("type"),
                        url = url,
                        languagesUrl = obj.optString("languages"),
                        isAdult = obj.optBoolean("adult", false),
                        isDefault = obj.optBoolean("default", true)
                    )
                )
            }
        }
        cachedIndex = list
        return list
    }

    private fun sourceByType(type: String): IndexSource? =
        cachedIndex?.firstOrNull { it.type == type && it.isDefault && (!it.isAdult || ENABLE_ADULT) }

    override val mainPage = buildList {
        add(MainPageData("Movies · New", "fresh:movie"))
        add(MainPageData("Movies · Popular", "$CINEMETA/catalog/movie/top.json"))
        add(MainPageData("TV · New", "fresh:series"))
        add(MainPageData("TV · Popular", "$CINEMETA/catalog/series/top.json"))
        add(MainPageData("Anime · New", "kitsu:kitsu-anime-airing"))
        add(MainPageData("Anime · Trending", "kitsu:kitsu-anime-trending"))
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
    }

    // --- IPTV M3U Parser & Loader ---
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

    // --- Deeplinks Loader ---
    private suspend fun getDeeplinkSites(): List<SiteTemplate> {
        cachedDeeplinks?.let { return it }
        getIndexSources()
        val dlSrc = sourceByType("deeplinks") ?: return emptyList()
        val jsonText = runCatching { app.get(dlSrc.url).text }.getOrDefault("{}")
        val list = mutableListOf<SiteTemplate>()

        runCatching {
            val root = JSONObject(jsonText)
            val keys = root.keys()
            while (keys.hasNext()) {
                val domain = keys.next()
                if (domain.startsWith("@")) continue
                val obj = root.optJSONObject(domain) ?: continue
                val movie = obj.optString("movie")
                val episode = obj.optString("episode").ifEmpty { obj.optString("tv") }
                if (movie.isNotEmpty() || episode.isNotEmpty()) {
                    list.add(SiteTemplate(domain, movie, episode))
                }
            }
        }
        cachedDeeplinks = list
        return list
    }

    // --- Sites.json Loader ("rows" + "languages") ---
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

    // --- Events.json Loader ---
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

    // --- Main Page ---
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

        if (data.startsWith("fresh:")) {
            if (page > 1) return newHomePageResponse(request.name, emptyList(), false)
            val type = data.removePrefix("fresh:")
            return newHomePageResponse(request.name, fetchFresh(type), false)
        }

        if (data.startsWith("kitsu:")) {
            val catalogId = data.removePrefix("kitsu:")
            val skip = (page - 1) * 20
            val url = "$KITSU/catalog/anime/$catalogId${if (skip == 0) "" else "/skip=$skip"}.json"
            val res = runCatching { app.get(url).text }.getOrDefault("")
            val items = parseCatalogJson(res, defaultType = "series", isAnime = true)
            return newHomePageResponse(request.name, items, items.isNotEmpty())
        }

        val pagedUrl = if (page > 1) {
            val skip = (page - 1) * 50
            if (data.contains("genre=")) data.replace(".json", "&skip=$skip.json")
            else data.replace(".json", "/skip=$skip.json")
        } else data

        val res = runCatching { app.get(pagedUrl).text }.getOrDefault("")
        val isSeries = pagedUrl.contains("/series/")
        val items = parseCatalogJson(res, defaultType = if (isSeries) "series" else "movie", isAnime = false)
        return newHomePageResponse(request.name, items, items.isNotEmpty())
    }

    private suspend fun fetchFresh(type: String): List<SearchResponse> {
        val now = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        val currentYear = now.get(Calendar.YEAR)
        val cutoffCal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -200) }
        val minYear = cutoffCal.get(Calendar.YEAR)
        val nowMs = now.timeInMillis
        val cutoffMs = cutoffCal.timeInMillis
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        val collected = LinkedHashMap<String, Pair<String, SearchResponse>>()
        for (year in currentYear downTo minYear) {
            for (skip in listOf(0, 50)) {
                val url = "$CINEMETA/catalog/$type/year/genre=$year${if (skip == 0) "" else "&skip=$skip"}.json"
                val res = runCatching { app.get(url).text }.getOrNull() ?: continue
                val metas = runCatching { JSONObject(res).optJSONArray("metas") }.getOrNull() ?: continue

                for (i in 0 until metas.length()) {
                    val obj = metas.getJSONObject(i)
                    val id = obj.optString("id")
                    val title = obj.optString("name")
                    val released = obj.optString("released")
                    if (id.isEmpty() || title.isEmpty() || released.length < 10) continue

                    val relMs = runCatching { sdf.parse(released.substring(0, 10))?.time }.getOrNull() ?: continue
                    if (relMs in cutoffMs..nowMs) {
                        val poster = obj.optString("poster").replace("/poster/small/", "/poster/medium/")
                        val tvType = if (type == "series") TvType.TvSeries else TvType.Movie
                        val item = newMovieSearchResponse(title, "$CINEMETA/meta/$type/$id.json", tvType) {
                            this.posterUrl = poster.ifEmpty { null }
                        }
                        collected.putIfAbsent(id, released to item)
                    }
                }
            }
        }
        return collected.values.sortedByDescending { it.first }.map { it.second }
    }

    private fun parseCatalogJson(jsonStr: String, defaultType: String, isAnime: Boolean): List<SearchResponse> {
        if (jsonStr.isBlank()) return emptyList()
        val metas = runCatching { JSONObject(jsonStr).optJSONArray("metas") }.getOrNull() ?: return emptyList()
        val items = mutableListOf<SearchResponse>()

        for (i in 0 until metas.length()) {
            val obj = metas.getJSONObject(i)
            val id = if (isAnime) obj.optString("imdb_id").ifEmpty { obj.optString("id") } else obj.optString("id")
            val title = obj.optString("name")
            if (id.isEmpty() || title.isEmpty() || (isAnime && !id.startsWith("tt"))) continue

            val typeStr = if (isAnime) {
                if (obj.optString("type") == "movie") "movie" else "series"
            } else defaultType

            val poster = obj.optString("poster").replace("/poster/small/", "/poster/medium/")
            val tvType = when {
                isAnime -> TvType.Anime
                typeStr == "series" -> TvType.TvSeries
                else -> TvType.Movie
            }

            items.add(
                newMovieSearchResponse(title, "$CINEMETA/meta/$typeStr/$id.json", tvType) {
                    this.posterUrl = poster.ifEmpty { null }
                }
            )
        }
        return items
    }

    // --- Search ---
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

    // --- Load ---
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

        val res = app.get(url).text
        val meta = JSONObject(res).getJSONObject("meta")
        val id = meta.optString("id")
        val tmdbId = meta.optInt("moviedb_id", 0).let { if (it > 0) it.toString() else "" }
        val type = meta.optString("type", "movie")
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
    ): List<String> {
        val urls = mutableListOf<String>()
        if (type == "movie") {
            if (imdb.isNotEmpty()) {
                urls.add("https://vidsrc.cc/v2/embed/movie/$imdb")
                urls.add("https://vidsrc.me/embed/movie?imdb=$imdb")
                urls.add("https://www.2embed.cc/embed/$imdb")
                urls.add("https://multiembed.mov/?video_id=$imdb")
            }
            if (tmdb.isNotEmpty()) {
                urls.add("https://vidsrc.to/embed/movie/$tmdb")
                urls.add("https://vidlink.pro/movie/$tmdb")
                urls.add("https://player.autoembed.cc/embed/movie/$tmdb")
                urls.add("https://embed.su/embed/movie/$tmdb")
                urls.add("https://moviesapi.club/movie/$tmdb")
            }
        } else {
            if (imdb.isNotEmpty()) {
                urls.add("https://vidsrc.cc/v2/embed/tv/$imdb/$season/$episode")
                urls.add("https://vidsrc.me/embed/tv?imdb=$imdb&season=$season&episode=$episode")
                urls.add("https://www.2embed.cc/embedtv/$imdb&s=$season&e=$episode")
                urls.add("https://multiembed.mov/?video_id=$imdb&s=$season&e=$episode")
            }
            if (tmdb.isNotEmpty()) {
                urls.add("https://vidsrc.to/embed/tv/$tmdb/$season/$episode")
                urls.add("https://vidlink.pro/tv/$tmdb/$season/$episode")
                urls.add("https://player.autoembed.cc/embed/tv/$tmdb/$season/$episode")
                urls.add("https://embed.su/embed/tv/$tmdb/$season/$episode")
                urls.add("https://moviesapi.club/tv/$tmdb-$season-$episode")
            }
        }
        return urls
    }

    private suspend fun buildDeeplinkUrls(
        type: String,
        tmdb: String,
        season: Int,
        episode: Int,
        maxSites: Int = 8
    ): List<Pair<String, String>> {
        if (tmdb.isEmpty()) return emptyList()
        return getDeeplinkSites()
            .filter { if (type == "movie") it.movie.isNotEmpty() else it.episode.isNotEmpty() }
            .take(maxSites)
            .map { site ->
                val path = if (type == "movie") {
                    site.movie.replace("{tmdb}", tmdb)
                } else {
                    site.episode
                        .replace("{tmdb}", tmdb)
                        .replace("{season}", season.toString())
                        .replace("{episode}", episode.toString())
                }
                site.domain to "https://${site.domain}$path"
            }
    }

    // --- Load Links ---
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

        val streamRegex = Regex("""https?://.*\.(m3u8|mpd)(\?.*)?$""", RegexOption.IGNORE_CASE)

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
                    loadExtractor(entry.url, mainUrl, subtitleCallback, callback)
                    val resolver = WebViewResolver(interceptUrl = streamRegex, timeout = 12_000L)
                    val sniffed = app.get(entry.url, interceptor = resolver).url
                    if (streamRegex.containsMatchIn(sniffed)) {
                        callback.invoke(
                            newExtractorLink(
                                source = entry.name,
                                name = entry.name,
                                url = sniffed,
                                type = if (sniffed.contains(".mpd", true)) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
                            ) {
                                this.referer = entry.url
                                this.quality = Qualities.Unknown.value
                            }
                        )
                    }
                }
            }
            return true
        }

        if (kind == "site") {
            val siteName = obj.optString("name", "Site")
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

            candidateUrls.take(4).parallelMap { targetUrl ->
                runCatching {
                    loadExtractor(targetUrl, mainUrl, subtitleCallback, callback)
                    val resolver = WebViewResolver(interceptUrl = streamRegex, timeout = 12_000L)
                    val sniffed = app.get(targetUrl, interceptor = resolver).url
                    if (streamRegex.containsMatchIn(sniffed)) {
                        callback.invoke(
                            newExtractorLink(
                                source = siteName,
                                name = siteName,
                                url = sniffed,
                                type = if (sniffed.contains(".mpd", true)) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
                            ) {
                                this.referer = targetUrl
                                this.quality = Qualities.Unknown.value
                            }
                        )
                    }
                }
            }
            return true
        }

        val imdb = obj.optString("imdb")
        val tmdb = obj.optString("tmdb")
        val type = obj.optString("type")
        val season = obj.optInt("season", 1)
        val episode = obj.optInt("episode", 1)

        buildServerUrls(type, imdb, tmdb, season, episode).parallelMap { serverUrl ->
            runCatching { loadExtractor(serverUrl, mainUrl, subtitleCallback, callback) }
        }

        buildDeeplinkUrls(type, tmdb, season, episode).parallelMap { (siteName, pageUrl) ->
            runCatching {
                val resolver = WebViewResolver(interceptUrl = streamRegex, timeout = 12_000L)
                val sniffed = app.get(pageUrl, interceptor = resolver).url
                if (streamRegex.containsMatchIn(sniffed)) {
                    callback.invoke(
                        newExtractorLink(
                            source = siteName,
                            name = siteName,
                            url = sniffed,
                            type = if (sniffed.contains(".mpd", true)) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
                        ) {
                            this.referer = "https://$siteName/"
                            this.quality = Qualities.Unknown.value
                        }
                    )
                }
            }
        }

        return true
    }
}

