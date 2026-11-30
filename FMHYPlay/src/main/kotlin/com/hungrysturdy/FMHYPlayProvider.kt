package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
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
        val category: String
    )

    private data class SportsEventItem(
        val title: String,
        val sport: String,
        val timeInfo: String,
        val poster: String,
        val urls: List<String>
    )

    @Volatile private var cachedIndex: List<IndexSource>? = null
    @Volatile private var cachedChannels: List<IptvChannel>? = null
    @Volatile private var cachedDeeplinks: List<SiteTemplate>? = null
    @Volatile private var cachedSites: List<DirectorySite>? = null
    @Volatile private var cachedEvents: List<SportsEventItem>? = null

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
        add(MainPageData("Sports · Live & Upcoming", "events:all"))
        add(MainPageData("Streaming Sites · All", "sites:all"))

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
        playlistSources.apmap { src ->
            val m3u = runCatching { app.get(src.url).text }.getOrDefault("")
            val parsed = parseM3u(m3u).map { ch ->
                if (src.isAdult) ch.copy(group = "Mature") else ch
            }
            synchronized(allChannels) { allChannels.addAll(parsed) }
        }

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

    // --- Sites Directory Loader ---
    private suspend fun getDirectorySites(): List<DirectorySite> {
        cachedSites?.let { return it }
        getIndexSources()
        val sitesSrc = sourceByType("sites") ?: return emptyList()
        val raw = runCatching { app.get(sitesSrc.url).text }.getOrDefault("")
        val list = mutableListOf<DirectorySite>()

        runCatching {
            if (raw.trim().startsWith("{")) {
                val root = JSONObject(raw)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val cat = keys.next()
                    val arr = root.optJSONArray(cat) ?: continue
                    for (i in 0 until arr.length()) {
                        val item = arr.opt(i)
                        if (item is JSONObject) {
                            val n = item.optString("name").ifEmpty { item.optString("title") }
                            val u = item.optString("url")
                            if (n.isNotEmpty() && u.startsWith("http")) {
                                list.add(DirectorySite(n, u, cat))
                            }
                        }
                    }
                }
            } else if (raw.trim().startsWith("[")) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val n = item.optString("name").ifEmpty { item.optString("title") }
                    val u = item.optString("url")
                    val cat = item.optString("category").ifEmpty { item.optString("group", "Streaming") }
                    if (n.isNotEmpty() && u.startsWith("http")) {
                        list.add(DirectorySite(n, u, cat))
                    }
                }
            }
        }
        cachedSites = list
        return list
    }

    // --- Sports Events Loader ---
    private suspend fun getSportsEvents(): List<SportsEventItem> {
        cachedEvents?.let { return it }
        getIndexSources()
        val evSrc = sourceByType("events") ?: return emptyList()
        val raw = runCatching { app.get(evSrc.url).text }.getOrDefault("")
        val list = mutableListOf<SportsEventItem>()

        runCatching {
            val arr: JSONArray? = when {
                raw.trim().startsWith("[") -> JSONArray(raw)
                raw.trim().startsWith("{") -> {
                    val obj = JSONObject(raw)
                    obj.optJSONArray("events") ?: obj.optJSONArray("data") ?: obj.optJSONArray("items")
                }
                else -> null
            }
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val ev = arr.optJSONObject(i) ?: continue
                    val title = ev.optString("title").ifEmpty { ev.optString("name") }
                    if (title.isEmpty()) continue
                    val sport = ev.optString("sport").ifEmpty { ev.optString("category", "Sports") }
                    val timeInfo = ev.optString("time").ifEmpty { ev.optString("start", "") }
                    val poster = ev.optString("poster").ifEmpty { ev.optString("image", "") }
                    val urls = mutableListOf<String>()

                    val directUrl = ev.optString("url")
                    if (directUrl.startsWith("http")) urls.add(directUrl)

                    val linksArr = ev.optJSONArray("links") ?: ev.optJSONArray("streams") ?: ev.optJSONArray("sources")
                    if (linksArr != null) {
                        for (j in 0 until linksArr.length()) {
                            val lItem = linksArr.opt(j)
                            when (lItem) {
                                is String -> if (lItem.startsWith("http")) urls.add(lItem)
                                is JSONObject -> {
                                    val lu = lItem.optString("url").ifEmpty { lItem.optString("link") }
                                    if (lu.startsWith("http")) urls.add(lu)
                                }
                            }
                        }
                    }

                    if (urls.isNotEmpty()) {
                        list.add(SportsEventItem(title, sport, timeInfo, poster, urls.distinct()))
                    }
                }
            }
        }
        cachedEvents = list
        return list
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
            val items = getSportsEvents().map { ev ->
                val label = if (ev.timeInfo.isNotEmpty()) "${ev.title} (${ev.timeInfo})" else ev.title
                val dataJson = JSONObject().apply {
                    put("kind", "event")
                    put("title", ev.title)
                    put("sport", ev.sport)
                    put("time", ev.timeInfo)
                    put("poster", ev.poster)
                    put("urls", JSONArray(ev.urls))
                }.toString()

                newLiveSearchResponse(label, dataJson, TvType.Live) {
                    this.posterUrl = ev.poster.ifEmpty { null }
                }
            }
            return newHomePageResponse(request.name, items, false)
        }

        if (data.startsWith("sites:")) {
            val sites = getDirectorySites()
                .drop((page - 1) * 40)
                .take(40)

            val items = sites.map { s ->
                val dataJson = JSONObject().apply {
                    put("kind", "site")
                    put("name", s.name)
                    put("url", s.url)
                    put("category", s.category)
                }.toString()

                newMovieSearchResponse("${s.name} · ${s.category}", dataJson, TvType.Movie)
            }
            return newHomePageResponse(request.name, items, sites.size == 40)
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
                val time = obj.optString("time", "")
                return newLiveStreamLoadResponse(title, url, url) {
                    this.posterUrl = poster.ifEmpty { null }
                    this.plot = "$sport ${if (time.isNotEmpty()) "· $time" else ""}".trim()
                }
            }

            if (kind == "site") {
                val sName = obj.optString("name", "Streaming Site")
                val sUrl = obj.optString("url")
                val cat = obj.optString("category", "Streaming")
                return newMovieLoadResponse(sName, url, TvType.Movie, url) {
                    this.plot = "Category: $cat\nURL: $sUrl"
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

            callback.invoke(
                newExtractorLink(
                    source = this.name,
                    name = chName,
                    url = streamUrl,
                    type = if (streamUrl.contains(".mpd", true)) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
                ) {
                    this.referer = ref
                    this.headers = headers
                    this.quality = Qualities.Unknown.value
                }
            )
            return true
        }

        val streamRegex = Regex("""https?://.*\.(m3u8|mpd)(\?.*)?$""", RegexOption.IGNORE_CASE)

        if (kind == "event" || kind == "site") {
            val urlsArr = obj.optJSONArray("urls")
            val targetUrls = mutableListOf<String>()
            if (urlsArr != null) {
                for (i in 0 until urlsArr.length()) {
                    val u = urlsArr.optString(i)
                    if (u.startsWith("http")) targetUrls.add(u)
                }
            } else {
                val single = obj.optString("url")
                if (single.startsWith("http")) targetUrls.add(single)
            }

            targetUrls.take(6).apmap { pageUrl ->
                runCatching {
                    loadExtractor(pageUrl, mainUrl, subtitleCallback, callback)
                    val resolver = WebViewResolver(interceptUrl = streamRegex, timeout = 12_000L)
                    val sniffed = app.get(pageUrl, interceptor = resolver).url
                    if (streamRegex.containsMatchIn(sniffed)) {
                        callback.invoke(
                            newExtractorLink(
                                source = this.name,
                                name = obj.optString("title", obj.optString("name", "Stream")),
                                url = sniffed,
                                type = if (sniffed.contains(".mpd", true)) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
                            ) {
                                this.referer = pageUrl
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

        buildServerUrls(type, imdb, tmdb, season, episode).apmap { serverUrl ->
            runCatching { loadExtractor(serverUrl, mainUrl, subtitleCallback, callback) }
        }

        buildDeeplinkUrls(type, tmdb, season, episode).apmap { (siteName, pageUrl) ->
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

