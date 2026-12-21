package com.hungrysturdy

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class GokuHDProvider : MainAPI() {
    override var mainUrl: String
        get() = GokuHdSettings.gokuMainUrl
        set(value) {
            if (value.isNotBlank()) GokuHdSettings.gokuMainUrl = value
        }

    override var name = "GokuHD"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA,
        TvType.Movie,
        TvType.TvSeries,
        TvType.Cartoon
    )

    // Dynamic backend endpoints from GokuHdSettings (auto-updated via domains.json)
    private val toonPlayMainUrl: String get() = GokuHdSettings.toonPlayMainUrl
    private val infoApiBase: String get() = GokuHdSettings.infoApiBase
    private val animesaltUrl: String get() = GokuHdSettings.animesaltUrl
    private val animeDekhoUrl: String get() = GokuHdSettings.animeDekhoUrl
    private val animeDubHindiUrl: String get() = GokuHdSettings.animeDubHindiUrl

    private val extractApiBases: List<String>
        get() = buildList {
            if (GokuHdSettings.isSourceEnabled("streamindia_extract")) {
                add("https://anime.streamindia.co.in/api")
            }
            add(infoApiBase)
        }.distinct()

    companion object {
        /**
         * Master category setup for GokuHDProvider (also used by GokuHdSettingsDialog).
         * Order: Home -> Trending -> Ongoing -> Popular -> Most Popular -> Global ->
         * Blockbuster -> Featured -> Top Rated -> Series/Movies -> Cartoon/Networks ->
         * Genres -> Languages.
         */
        val defaultHomeSections: List<GokuHdSettings.HomeSectionItem> = listOf(
            // 1. Home, Trending, Ongoing
            GokuHdSettings.HomeSectionItem("goku:/", "Home / Latest"),
            GokuHdSettings.HomeSectionItem("goku:/trending/", "Trending"),
            GokuHdSettings.HomeSectionItem("goku:/ongoing-series/", "Ongoing Series"),

            // 2. Popular, Most Popular, Global, Blockbuster, Featured, Top Rated
            GokuHdSettings.HomeSectionItem("dekho:/browse/?sort=popular", "Popular"),
            GokuHdSettings.HomeSectionItem("toon:popular_series", "Most Popular TV Series"),
            GokuHdSettings.HomeSectionItem("toon:global_latest_releases", "Global Latest Releases"),
            GokuHdSettings.HomeSectionItem("toon:popular_movies", "Blockbuster Anime Movies"),
            GokuHdSettings.HomeSectionItem("toon:hero", "Featured Spotlight"),
            GokuHdSettings.HomeSectionItem("dekho:/browse/?genre=anime&sort=rating", "Top Rated Anime"),

            // 3. Series & Movies
            GokuHdSettings.HomeSectionItem("goku:/series/", "Series"),
            GokuHdSettings.HomeSectionItem("goku:/series/hindi-dubbed-series/", "Hindi Dubbed Series"),
            GokuHdSettings.HomeSectionItem("goku:/series/english-dubbed-subbed-series/", "English Dubbed & Subbed"),
            GokuHdSettings.HomeSectionItem("goku:/series/hindi-subbed-series/", "Hindi Subbed Series"),
            GokuHdSettings.HomeSectionItem("goku:/movies/", "Movies"),
            GokuHdSettings.HomeSectionItem("goku:/movies/hindi-dubbed-movies/", "Hindi Dubbed Movies"),
            GokuHdSettings.HomeSectionItem("goku:/movies/english-dubbed-subbed-movies/", "English Dubbed & Subbed Movies"),

            // 4. Cartoon & OTT Networks
            GokuHdSettings.HomeSectionItem("salt:category/type/cartoon/?type=series", "Cartoon Series"),
            GokuHdSettings.HomeSectionItem("salt:category/type/cartoon/?type=movies", "Cartoon Movies"),
            GokuHdSettings.HomeSectionItem("dekho:/browse/?genre=cartoon&sort=popular", "Popular Cartoons"),
            GokuHdSettings.HomeSectionItem("salt:category/network/crunchyroll", "Crunchyroll"),
            GokuHdSettings.HomeSectionItem("salt:category/network/netflix", "Netflix"),
            GokuHdSettings.HomeSectionItem("salt:category/network/prime-video", "Prime Video"),

            // 5. Genres
            GokuHdSettings.HomeSectionItem("goku:/genres/action/", "Genre: Action"),
            GokuHdSettings.HomeSectionItem("goku:/genres/adventure/", "Genre: Adventure"),
            GokuHdSettings.HomeSectionItem("goku:/genres/comedy/", "Genre: Comedy"),
            GokuHdSettings.HomeSectionItem("goku:/genres/dark-fantasy/", "Genre: Dark Fantasy"),
            GokuHdSettings.HomeSectionItem("goku:/genres/drama/", "Genre: Drama"),
            GokuHdSettings.HomeSectionItem("goku:/genres/fantasy/", "Genre: Fantasy"),
            GokuHdSettings.HomeSectionItem("goku:/genres/historical/", "Genre: Historical"),
            GokuHdSettings.HomeSectionItem("goku:/genres/horror/", "Genre: Horror"),
            GokuHdSettings.HomeSectionItem("goku:/genres/isekai/", "Genre: Isekai"),
            GokuHdSettings.HomeSectionItem("goku:/genres/mystery/", "Genre: Mystery"),
            GokuHdSettings.HomeSectionItem("goku:/genres/romance/", "Genre: Romance"),
            GokuHdSettings.HomeSectionItem("goku:/genres/sci-fi/", "Genre: Sci-Fi"),
            GokuHdSettings.HomeSectionItem("dubhindi:category/thriller", "Genre: Thriller"),

            // 6. Languages
            GokuHdSettings.HomeSectionItem("goku:/language/hindi/", "Language: Hindi"),
            GokuHdSettings.HomeSectionItem("goku:/language/english/", "Language: English"),
            GokuHdSettings.HomeSectionItem("goku:/language/japanese/", "Language: Japanese"),
            GokuHdSettings.HomeSectionItem("dekho:/category/telugu/", "Language: Telugu"),
            GokuHdSettings.HomeSectionItem("dekho:/category/tamil/", "Language: Tamil"),
            GokuHdSettings.HomeSectionItem("toon:lang:mal", "Language: Malayalam"),
            GokuHdSettings.HomeSectionItem("toon:lang:kan", "Language: Kannada"),
            GokuHdSettings.HomeSectionItem("toon:lang:ben", "Language: Bengali")
        )
    }

    override val mainPage: List<MainPageData>
        get() = mainPageOf(*GokuHdSettings.getEnabledMainPagePairs().toTypedArray())

    private fun toonApiHeaders(origin: String = toonPlayMainUrl): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "Referer" to "$origin/",
        "Origin" to origin
    )

    private fun timeoutMs(): Long = GokuHdSettings.timeoutSeconds.toLong() * 1000L

    private suspend fun ensureRemoteDomainsSynced() {
        if (GokuHdSettings.autoSyncDomainsJson) {
            try {
                GokuHdSettings.syncDomainsFromRemote(forceRefresh = false)
            } catch (_: Exception) {}
        }
    }

    private fun createSlug(title: String): String {
        return title.lowercase()
            .replace(Regex("[^a-z0-9\\s-]"), "")
            .trim()
            .replace(Regex("\\s+"), "-")
    }

    private fun extractSeasonFromTitle(title: String): Int {
        return Regex("""(?i)(?:season|s)\s*0*(\d+)""").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 1
    }

    private fun cleanTitleForMatch(rawTitle: String): String {
        val cleaned = rawTitle
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""\([^)]*\)"""), " ")
            .replace(
                Regex("""(?i)\b(hindi|english|japanese|tamil|telugu|malayalam|kannada|bengali|dubbed|subbed|dub|sub|dual\s*audio|multi\s*audio|season\s*\d+|s\d+|complete|all\s*episodes|full\s*movie|movie|hd|480p|720p|1080p|4k|watch|online|free|download)\b"""),
                " "
            )
            .replace(Regex("""[:\-–|]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.ifBlank { rawTitle.trim() }
    }

    private fun resolveRelativeUrl(baseDomain: String, rawHref: String): String {
        val clean = rawHref.trim()
        if (clean.isBlank()) return ""
        return when {
            clean.startsWith("http://", true) || clean.startsWith("https://", true) -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> "${baseDomain.removeSuffix("/")}$clean"
            else -> "${baseDomain.removeSuffix("/")}/$clean"
        }
    }

    private fun replaceUrlOrigin(fullUrl: String, newOrigin: String): String {
        return try {
            val uri = URI(fullUrl)
            val path = uri.rawPath.orEmpty()
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            "${newOrigin.removeSuffix("/")}$path$query"
        } catch (_: Exception) {
            fullUrl
        }
    }

    private fun isUrlFromOrigin(url: String, origin: String): Boolean {
        val uOrigin = GokuHdSettings.extractOrigin(url) ?: return false
        val targetOrigin = GokuHdSettings.extractOrigin(origin) ?: return false
        return uOrigin.equals(targetOrigin, ignoreCase = true)
    }

    // =========================================================================
    // GOKUHD MOVED / CLONE DOMAIN FAILOVER
    // =========================================================================
    private suspend fun fetchGokuHtmlWithFailover(targetUrl: String): Pair<String, String>? {
        val candidates = GokuHdSettings.allGokuCandidateDomains()
        val originalOrigin = GokuHdSettings.extractOrigin(targetUrl) ?: mainUrl

        for ((index, candidateDomain) in candidates.withIndex()) {
            val effectiveUrl = if (index == 0 && targetUrl.startsWith(candidateDomain, ignoreCase = true)) {
                targetUrl
            } else {
                replaceUrlOrigin(targetUrl, candidateDomain)
            }

            val res = withTimeoutOrNull(timeoutMs()) {
                VegaNet.retry(attempts = 2, gapMs = 500L) {
                    try {
                        val r = VegaNet.fetchWithCf(effectiveUrl, referer = "$candidateDomain/")
                        if (r != null && r.code in 200..399 && r.text.isNotBlank()) r else null
                    } catch (_: Exception) {
                        null
                    }
                }
            } ?: withTimeoutOrNull(timeoutMs()) {
                try {
                    val r = app.get(
                        effectiveUrl,
                        headers = mapOf("Referer" to "$candidateDomain/"),
                        timeout = GokuHdSettings.timeoutSeconds.toLong()
                    )
                    if (r.code in 200..399 && r.text.isNotBlank()) r else null
                } catch (_: Exception) {
                    null
                }
            }

            if (res != null && res.code in 200..399 && res.text.isNotBlank()) {
                if (GokuHdSettings.autoFollowMovedDomain && res.text.contains("<html", ignoreCase = true)) {
                    extractMovedHostFromHtml(res.text, candidateDomain)?.let {
                        GokuHdSettings.promoteActiveGokuDomain(it)
                    }
                }
                if (index > 0 && GokuHdSettings.autoFollowMovedDomain) {
                    GokuHdSettings.promoteActiveGokuDomain(candidateDomain)
                }
                return res.text to candidateDomain
            }

            if (index == 0 && GokuHdSettings.autoFollowMovedDomain) {
                val movedOrigin = GokuHdSettings.detectMovedDomain(originalOrigin, GokuHdSettings.timeoutSeconds.toLong())
                if (movedOrigin != null && !movedOrigin.equals(candidateDomain, ignoreCase = true)) {
                    GokuHdSettings.promoteActiveGokuDomain(movedOrigin)
                    val movedUrl = replaceUrlOrigin(targetUrl, movedOrigin)
                    val movedRes = withTimeoutOrNull(timeoutMs()) {
                        try {
                            VegaNet.fetchWithCf(movedUrl, referer = "$movedOrigin/")
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (movedRes != null && movedRes.code in 200..399 && movedRes.text.isNotBlank()) {
                        return movedRes.text to movedOrigin
                    }
                }
            }
        }
        return null
    }

    private fun extractMovedHostFromHtml(html: String, currentDomain: String): String? {
        return try {
            val currentOrigin = GokuHdSettings.extractOrigin(currentDomain) ?: return null
            val doc = Jsoup.parse(html)
            val metaRefresh = doc.selectFirst("meta[http-equiv=refresh]")?.attr("content").orEmpty()
            val refreshUrl = Regex("""(?i)url\s*=\s*['"]?([^'";\s]+)""").find(metaRefresh)?.groupValues?.get(1).orEmpty()
            val refreshOrigin = GokuHdSettings.extractOrigin(refreshUrl)
            if (refreshOrigin != null && !refreshOrigin.equals(currentOrigin, true)) return refreshOrigin

            val canonical = doc.selectFirst("link[rel=canonical]")?.attr("href").orEmpty()
            val canonicalOrigin = GokuHdSettings.extractOrigin(canonical)
            if (canonicalOrigin != null && !canonicalOrigin.equals(currentOrigin, true)) {
                if (!canonicalOrigin.contains("google") && !canonicalOrigin.contains("cloudflare")) {
                    return canonicalOrigin
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun titleMatchScore(targetClean: String, candidateRaw: String, desiredSeason: Int, isMovie: Boolean): Int {
        val candClean = cleanTitleForMatch(candidateRaw).lowercase()
        val tgt = targetClean.lowercase()
        if (candClean.isBlank() || tgt.isBlank()) return 0

        var score = 0
        if (candClean == tgt) score += 100
        else if (candClean.contains(tgt) || tgt.contains(candClean)) score += 60

        val targetWords = tgt.split(Regex("\\s+")).filter { it.length >= 2 }.toSet()
        val candWords = candClean.split(Regex("\\s+")).filter { it.length >= 2 }.toSet()
        if (targetWords.isNotEmpty() && candWords.isNotEmpty()) {
            val overlap = targetWords.intersect(candWords).size
            score += (overlap * 100) / targetWords.size
        }

        if (!isMovie && desiredSeason > 1) {
            val candSeason = extractSeasonFromTitle(candidateRaw)
            if (candSeason == desiredSeason) score += 40
            else if (candSeason > 1 && candSeason != desiredSeason) score -= 25
        }
        val candIsMovie = candidateRaw.contains("movie", true)
        if (isMovie && candIsMovie) score += 20
        if (!isMovie && candIsMovie) score -= 15

        return score
    }

    private fun pickBestTitleMatch(
        results: List<SearchResponse>,
        cleanQuery: String,
        combined: CombinedEpisodeData
    ): SearchResponse? {
        if (results.isEmpty()) return null
        val scored = results.map { item ->
            item to titleMatchScore(cleanQuery, item.name, combined.season, combined.isMovie)
        }.sortedByDescending { it.second }
        val top = scored.first()
        return if (top.second >= 35) top.first else null
    }

    // =========================================================================
    // MAIN PAGE (GokuHD + ToonPlay + Animesalt + AnimeDekho + AnimeDubHindi)
    // =========================================================================
    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page == 1) com.lagradost.cloudstream3.CloudStreamApp.context?.let {
            com.hungrysturdy.support.CommunitySupport.onProviderOpened(it, "GokuHD")
        }
        ensureRemoteDomainsSynced()

        // 1. ToonPlay sections
        if (request.data.startsWith("toon:")) {
            val sectionKey = request.data.removePrefix("toon:")
            val results = mutableListOf<SearchResponse>()

            if (page == 1 && !sectionKey.startsWith("lang:") && GokuHdSettings.isSourceEnabled("toonplay")) {
                try {
                    val res = app.get(
                        "$infoApiBase/home",
                        headers = toonApiHeaders(),
                        timeout = GokuHdSettings.timeoutSeconds.toLong()
                    ).text
                    val dataObj = JSONObject(res).optJSONObject("data")
                    val arr = dataObj?.optJSONArray(sectionKey)
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            parseToonApiItem(obj)?.let { results.add(it) }
                        }
                    }
                } catch (_: Exception) {}
            }

            if ((results.isEmpty() || page > 1 || sectionKey.startsWith("lang:")) &&
                GokuHdSettings.anilistFallback &&
                GokuHdSettings.isSourceEnabled("anilist")
            ) {
                results.addAll(fetchAniListFallback(sectionKey, page))
            }

            val unique = results.distinctBy { it.url }
            return newHomePageResponse(request.name, unique, hasNext = unique.isNotEmpty())
        }

        // 2. Animesalt Direct sections
        if (request.data.startsWith("salt:")) {
            if (!GokuHdSettings.isSourceEnabled("animesalt_web")) {
                return newHomePageResponse(request.name, emptyList(), hasNext = false)
            }
            val rawPath = request.data.removePrefix("salt:")
            val targetUrl = if (rawPath.contains("type=")) {
                val parts = rawPath.split("/?type=")
                "$animesaltUrl/${parts[0]}/page/$page/?type=${parts.getOrElse(1) { "series" }}"
            } else {
                "$animesaltUrl/$rawPath/page/$page"
            }
            val html = fetchGenericHtml(targetUrl, "$animesaltUrl/") ?: return newHomePageResponse(request.name, emptyList(), false)
            val doc = Jsoup.parse(html)
            val items = doc.select("article").mapNotNull { it.toAnimesaltSearchResult(animesaltUrl) }.distinctBy { it.url }
            return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
        }

        // 3. AnimeDekho sections (with AniList fallback for language pages if offline)
        if (request.data.startsWith("dekho:")) {
            val rawPath = request.data.removePrefix("dekho:")
            if (GokuHdSettings.isSourceEnabled("animedekho")) {
                val isBrowse = rawPath.contains("/browse/?")
                val targetUrl = when {
                    page <= 1 -> "$animeDekhoUrl$rawPath"
                    isBrowse -> "$animeDekhoUrl$rawPath&pg=$page"
                    else -> "$animeDekhoUrl${rawPath.removeSuffix("/")}/page/$page/"
                }
                val html = fetchGenericHtml(targetUrl, "$animeDekhoUrl/")
                if (!html.isNullOrBlank()) {
                    val doc = Jsoup.parse(html)
                    val items = doc.select("a.dgt-card").mapNotNull { it.toAnimeDekhoSearchResult(animeDekhoUrl) }.distinctBy { it.url }
                    if (items.isNotEmpty()) {
                        val hasNext = doc.selectFirst("a.next.page-numbers") != null || items.size >= 10
                        return newHomePageResponse(request.name, items, hasNext = hasNext)
                    }
                }
            }
            if ((rawPath.contains("/tamil") || rawPath.contains("/telugu") ||
                    rawPath.contains("sort=popular") || rawPath.contains("sort=rating")) &&
                GokuHdSettings.anilistFallback &&
                GokuHdSettings.isSourceEnabled("anilist")
            ) {
                val fbKey = if (rawPath.contains("sort=rating")) "top_rated" else "popular_series"
                val fb = fetchAniListFallback(fbKey, page)
                return newHomePageResponse(request.name, fb, hasNext = fb.isNotEmpty())
            }
            return newHomePageResponse(request.name, emptyList(), hasNext = false)
        }

        // 4. AnimeDubHindi sections
        if (request.data.startsWith("dubhindi:")) {
            if (!GokuHdSettings.isSourceEnabled("animedubhindi")) {
                return newHomePageResponse(request.name, emptyList(), hasNext = false)
            }
            val rawPath = request.data.removePrefix("dubhindi:").trim('/')
            val targetUrl = when {
                rawPath.isBlank() && page <= 1 -> "$animeDubHindiUrl/"
                rawPath.isBlank() -> "$animeDubHindiUrl/page/$page/"
                page <= 1 -> "$animeDubHindiUrl/$rawPath/"
                else -> "$animeDubHindiUrl/$rawPath/page/$page/"
            }
            val html = fetchGenericHtml(targetUrl, "$animeDubHindiUrl/") ?: return newHomePageResponse(request.name, emptyList(), false)
            val doc = Jsoup.parse(html)
            val items = doc.select("article").mapNotNull { it.toAnimeDubHindiSearchResult(animeDubHindiUrl) }.distinctBy { it.url }
            return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
        }

        // 5. GokuHD Main sections (with Moved/Clone failover)
        if (!GokuHdSettings.isSourceEnabled("gokuhd")) {
            return newHomePageResponse(request.name, emptyList(), hasNext = false)
        }

        val pageUrl = if (page <= 1) {
            request.data
        } else {
            val trimmed = request.data.removeSuffix("/")
            "$trimmed/page/$page/"
        }

        val (html, activeDomain) = fetchGokuHtmlWithFailover(pageUrl)
            ?: return newHomePageResponse(emptyList(), hasNext = false)
        val doc = Jsoup.parse(html)

        val home = doc.select("a:has(p.poster-title), article, div.post, div.item")
            .mapNotNull { it.toSearchResult(activeDomain) }
            .distinctBy { it.url }

        return newHomePageResponse(request.name, home, hasNext = home.isNotEmpty())
    }

    // =========================================================================
    // CARD PARSERS
    // =========================================================================
    private fun Element.toSearchResult(baseDomain: String = mainUrl): SearchResponse? {
        val titleEl = this.selectFirst("p.poster-title, .poster-title, .entry-title a, h2.entry-title a, h3.entry-title a, h2 a, h3 a, .post-title a, a[title]")
            ?: (if (this.tagName() == "a") this else this.selectFirst("a[href]"))
            ?: return null

        val rawTitle = titleEl.attr("title").takeIf { it.isNotBlank() }
            ?: titleEl.text().trim()
                .ifBlank { this.selectFirst("img")?.attr("alt")?.trim().orEmpty() }

        val title = rawTitle.replace("Permalink to ", "", ignoreCase = true).trim()
        if (title.isBlank()) return null

        val hrefTag = if (this.tagName() == "a") this else (titleEl.takeIf { it.tagName() == "a" } ?: this.selectFirst("a[href]"))
        val href = resolveRelativeUrl(baseDomain, hrefTag?.attr("href").orEmpty())
        if (href.isBlank() || href == baseDomain || href == "$baseDomain/") return null

        val img = this.selectFirst("img")
        val posterUrl = resolveRelativeUrl(
            baseDomain,
            img?.attr("data-lazy-src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("data-src")?.takeIf { it.isNotBlank() }
                ?: img?.attr("srcset")?.substringBefore(" ")?.takeIf { it.isNotBlank() }
                ?: img?.attr("src").orEmpty()
        )

        val isDub = title.contains("Hindi", true) || title.contains("Dub", true)
        val isSub = title.contains("Sub", true)

        return newAnimeSearchResponse(title, href, TvType.Anime) {
            this.posterUrl = posterUrl
            this.addDubStatus(isDub, isSub)
        }
    }

    private fun Element.toAnimesaltSearchResult(baseDomain: String): SearchResponse? {
        val title = this.selectFirst("header h2, h2.entry-title, h2")?.text()?.trim().orEmpty()
        if (title.isBlank()) return null
        val href = resolveRelativeUrl(baseDomain, this.selectFirst("a[href]")?.attr("href").orEmpty())
        if (href.isBlank()) return null
        val img = this.selectFirst("img")
        val poster = resolveRelativeUrl(
            baseDomain,
            img?.attr("data-src")?.takeIf { it.isNotBlank() } ?: img?.attr("src").orEmpty()
        )
        val isMovie = href.contains("/movies/", ignoreCase = true)
        return newAnimeSearchResponse(title, href, if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = poster.takeIf { it.isNotBlank() }
            this.addDubStatus(true, true)
        }
    }

    private fun Element.toAnimeDekhoSearchResult(baseDomain: String): SearchResponse? {
        val rawHref = if (this.tagName() == "a") this.attr("href") else this.selectFirst("a[href]")?.attr("href").orEmpty()
        val href = resolveRelativeUrl(baseDomain, rawHref)
        if (href.isBlank()) return null
        val title = this.selectFirst("div.dgt-card__title, .dgt-card__title, .dgt-title, h3, h2, .title")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: this.attr("title").trim().takeIf { it.isNotBlank() }
            ?: this.selectFirst("img")?.attr("alt")?.trim().orEmpty()
        if (title.isBlank()) return null
        val img = this.selectFirst("div.dgt-card__poster img") ?: this.selectFirst("img")
        val rawImg = img?.attr("data-src")?.takeIf { it.isNotBlank() && !it.contains("data:image", true) }
            ?: img?.attr("data-lazy-src")?.takeIf { it.isNotBlank() && !it.contains("data:image", true) }
            ?: img?.attr("src")?.takeIf { it.isNotBlank() && !it.contains("data:image", true) }
            ?: ""
        val poster = resolveRelativeUrl(baseDomain, rawImg)
        val isMovie = href.contains("/movie", true) || title.contains("Movie", true)
        return newAnimeSearchResponse(title, href, if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = poster.takeIf { it.isNotBlank() }
            this.addDubStatus(true, false)
        }
    }

    private fun Element.toAnimeDubHindiSearchResult(baseDomain: String): SearchResponse? {
        val linkEl = this.selectFirst("h2 a") ?: return null
        val title = linkEl.text().substringBeforeLast("(").trim()
        if (title.isBlank()) return null
        val href = resolveRelativeUrl(baseDomain, linkEl.attr("href"))
        if (href.isBlank()) return null
        val poster = resolveRelativeUrl(baseDomain, this.selectFirst("img")?.attr("src").orEmpty())
        val isMovie = linkEl.text().contains("Movie", ignoreCase = true)
        return newAnimeSearchResponse(title, href, if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = poster.takeIf { it.isNotBlank() }
            this.addDubStatus(true, false)
        }
    }

    private fun parseToonApiItem(item: JSONObject, originBase: String = toonPlayMainUrl): SearchResponse? {
        val title = item.optString("title").trim()
        val id = item.optString("id").trim()
        if (title.isBlank() || id.isBlank()) return null

        val typeStr = item.optString("type").lowercase()
        val isMovie = typeStr.contains("movie") || id.startsWith("movies-") || id.startsWith("movie-")

        val poster = item.optString("image").ifBlank {
            item.optString("poster_image").ifBlank {
                item.optString("image_url").ifBlank {
                    item.optString("backdrop")
                }
            }
        }.trim()

        val epCount = item.optInt("latest_episode", 0).takeIf { it > 0 }
            ?: Regex("""EP:(\d+)""").find(item.optString("episodes"))?.groupValues?.get(1)?.toIntOrNull()

        val itemUrl = "$originBase/watch/$id"

        return newAnimeSearchResponse(title, itemUrl, if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = fixUrlNull(poster)
            this.addDubStatus(DubStatus.Dubbed, epCount)
            this.addDubStatus(DubStatus.Subbed, epCount)
        }
    }

    private suspend fun fetchAniListFallback(section: String, page: Int): List<SearchResponse> {
        val sort = when (section) {
            "trending", "hero" -> "TRENDING_DESC"
            "latest_releases", "global_latest_releases" -> "UPDATED_AT_DESC"
            "top_rated" -> "SCORE_DESC"
            else -> "POPULARITY_DESC"
        }
        val format = if (section == "popular_movies") "MOVIE" else "TV"

        val query = """
            query {
              Page(page: $page, perPage: 30) {
                media(type: ANIME, format: $format, sort: [$sort]) {
                  id
                  title { english romaji }
                  coverImage { extraLarge large }
                  format
                  episodes
                }
              }
            }
        """.trimIndent()

        return try {
            val res = app.post(
                "https://graphql.anilist.co",
                headers = mapOf("Content-Type" to "application/json"),
                json = mapOf("query" to query),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text

            val mediaArray = JSONObject(res)
                .optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: return emptyList()

            val list = mutableListOf<SearchResponse>()
            for (i in 0 until mediaArray.length()) {
                val item = mediaArray.optJSONObject(i) ?: continue
                val titleObj = item.optJSONObject("title")
                val title = titleObj?.optString("english")?.takeIf { it.isNotBlank() && it != "null" }
                    ?: titleObj?.optString("romaji").orEmpty()
                if (title.isBlank()) continue

                val poster = item.optJSONObject("coverImage")?.let {
                    it.optString("extraLarge").ifBlank { it.optString("large") }
                }.orEmpty()

                val isMovie = item.optString("format") == "MOVIE"
                val slug = createSlug(title)
                val prefix = if (isMovie) "movies" else "series"
                val epCount = item.optInt("episodes", 0).takeIf { it > 0 }

                list.add(
                    newAnimeSearchResponse(title, "$toonPlayMainUrl/watch/$prefix-$slug", if (isMovie) TvType.AnimeMovie else TvType.Anime) {
                        this.posterUrl = poster
                        this.addDubStatus(DubStatus.Dubbed, epCount)
                        this.addDubStatus(DubStatus.Subbed, epCount)
                    }
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    // =========================================================================
    // PER-SOURCE SEARCHERS
    // =========================================================================
    private suspend fun searchGokuStyleDomain(baseDomain: String, cleanQuery: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
        val searchUrl = "${baseDomain.removeSuffix("/")}/search.php?q=$encodedQuery&page=1"
        val out = mutableListOf<SearchResponse>()

        val text = withTimeoutOrNull(timeoutMs()) {
            VegaNet.retry(attempts = GokuHdSettings.retryAttempts, gapMs = 700L) {
                try {
                    val res = VegaNet.fetchWithCf(searchUrl, referer = "$baseDomain/")
                    if (res?.code == 200) res.text else null
                } catch (_: Exception) {
                    null
                }
            }
        }

        if (!text.isNullOrBlank()) {
            try {
                val hits = JSONObject(text).optJSONArray("hits")
                if (hits != null) {
                    for (i in 0 until hits.length()) {
                        val d = hits.optJSONObject(i)?.optJSONObject("document") ?: continue
                        val title = d.optString("post_title")
                        val permalink = d.optString("permalink")
                        val poster = d.optString("post_thumbnail").takeIf { it.startsWith("http") }
                            ?: d.optString("poster").takeIf { it.startsWith("http") }
                            ?: ""

                        if (title.isBlank() || permalink.isBlank()) continue

                        val absUrl = resolveRelativeUrl(baseDomain, permalink)
                        val isDub = title.contains("Hindi", true) || title.contains("Dub", true)
                        val isSub = title.contains("Sub", true)

                        out.add(
                            newAnimeSearchResponse(title, absUrl, TvType.Anime) {
                                this.posterUrl = resolveRelativeUrl(baseDomain, poster)
                                this.addDubStatus(isDub, isSub)
                            }
                        )
                    }
                }
            } catch (_: Exception) {}
        }

        if (out.isEmpty()) {
            val wpUrl = "${baseDomain.removeSuffix("/")}/?s=$encodedQuery"
            val html = withTimeoutOrNull(timeoutMs()) {
                try {
                    VegaNet.fetchWithCf(wpUrl, referer = "$baseDomain/")?.text
                } catch (_: Exception) {
                    null
                }
            }
            if (!html.isNullOrBlank()) {
                val doc = Jsoup.parse(html)
                doc.select("a:has(p.poster-title), article, div.post, div.item, div.result-item")
                    .mapNotNull { it.toSearchResult(baseDomain) }
                    .forEach { out.add(it) }
            }
        }

        return out.distinctBy { it.url }
    }

    private suspend fun searchGokuHDOnly(cleanQuery: String): List<SearchResponse> {
        if (!GokuHdSettings.isSourceEnabled("gokuhd")) return emptyList()
        for ((idx, domain) in GokuHdSettings.allGokuCandidateDomains().withIndex()) {
            val results = searchGokuStyleDomain(domain, cleanQuery)
            if (results.isNotEmpty()) {
                if (idx > 0 && GokuHdSettings.autoFollowMovedDomain) {
                    GokuHdSettings.promoteActiveGokuDomain(domain)
                }
                return results
            }
        }
        return emptyList()
    }

    private suspend fun searchToonPlayOnly(
        cleanQuery: String,
        apiBaseOverride: String = infoApiBase,
        originOverride: String = toonPlayMainUrl
    ): List<SearchResponse> {
        if (apiBaseOverride == infoApiBase && !GokuHdSettings.isSourceEnabled("toonplay")) return emptyList()

        val encodedQuery = URLEncoder.encode(cleanQuery, "UTF-8")
        val out = mutableListOf<SearchResponse>()

        try {
            val res = app.get(
                "$apiBaseOverride/search?q=$encodedQuery",
                headers = toonApiHeaders(originOverride),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            val root = JSONObject(res)
            val arr = root.optJSONArray("results")
                ?: root.optJSONArray("data")
                ?: root.optJSONObject("data")?.optJSONArray("results")
                ?: root.optJSONObject("data")?.optJSONArray("anime")

            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    parseToonApiItem(obj, originOverride)?.let { out.add(it) }
                }
            }
        } catch (_: Exception) {}

        if (out.isEmpty()) {
            try {
                val homeRes = app.get(
                    "$apiBaseOverride/home",
                    headers = toonApiHeaders(originOverride),
                    timeout = GokuHdSettings.timeoutSeconds.toLong()
                ).text
                val dataObj = JSONObject(homeRes).optJSONObject("data")
                val sections = listOf("trending", "popular_series", "popular_movies", "latest_releases", "global_latest_releases")
                for (sec in sections) {
                    val arr = dataObj?.optJSONArray(sec) ?: continue
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (obj.optString("title").contains(cleanQuery, ignoreCase = true)) {
                            parseToonApiItem(obj, originOverride)?.let { out.add(it) }
                        }
                    }
                }
            } catch (_: Exception) {}
        }

        return out.distinctBy { it.url }
    }

    private suspend fun searchAnimesaltDirect(cleanQuery: String): List<SearchResponse> {
        if (!GokuHdSettings.isSourceEnabled("animesalt_web")) return emptyList()
        val base = animesaltUrl
        val out = mutableListOf<SearchResponse>()

        // Primary: torofilm_infinite_scroll AJAX (from Animesalt.kt)
        try {
            val res = app.post(
                "$base/wp-admin/admin-ajax.php",
                headers = mapOf("Referer" to "$base/", "Origin" to base),
                data = mapOf(
                    "action" to "torofilm_infinite_scroll",
                    "page" to "1",
                    "per_page" to "12",
                    "query_type" to "search",
                    "query_args[s]" to cleanQuery
                ),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            val root = JSONObject(res)
            val dataNode = root.opt("data")
            val html = when (dataNode) {
                is JSONObject -> dataNode.optString("html").ifBlank { dataNode.optString("content") }
                is String -> dataNode
                else -> ""
            }
            if (html.isNotBlank()) {
                Jsoup.parse(html).select("article")
                    .mapNotNull { it.toAnimesaltSearchResult(base) }
                    .forEach { out.add(it) }
            }
        } catch (_: Exception) {}

        // Fallback: standard WordPress search
        if (out.isEmpty()) {
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            fetchGenericHtml("$base/?s=$encoded", "$base/")?.let { html ->
                Jsoup.parse(html).select("article")
                    .mapNotNull { it.toAnimesaltSearchResult(base) }
                    .forEach { out.add(it) }
            }
        }

        return out.distinctBy { it.url }
    }

    private suspend fun searchAnimeDekhoOnly(cleanQuery: String): List<SearchResponse> {
        if (!GokuHdSettings.isSourceEnabled("animedekho")) return emptyList()
        val base = animeDekhoUrl
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val out = mutableListOf<SearchResponse>()

        // 1. Primary: Official AnimeDekho suggest API (/wp-json/dgt/v1/suggest?q=)
        try {
            val res = app.get(
                "$base/wp-json/dgt/v1/suggest?q=$encoded",
                headers = mapOf("Accept" to "application/json", "Referer" to "$base/"),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            val root = JSONObject(res)
            val items = root.optJSONArray("items") ?: root.optJSONArray("data")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val obj = items.optJSONObject(i) ?: continue
                    val t = obj.optString("title").trim()
                    val u = resolveRelativeUrl(base, obj.optString("url").trim())
                    val p = resolveRelativeUrl(base, obj.optString("poster").trim())
                    if (t.isNotBlank() && u.isNotBlank()) {
                        val isMov = u.contains("/movie", true) || t.contains("Movie", true)
                        out.add(
                            newAnimeSearchResponse(t, u, if (isMov) TvType.AnimeMovie else TvType.Anime) {
                                this.posterUrl = p.takeIf { it.isNotBlank() }
                                this.addDubStatus(true, false)
                            }
                        )
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. Fallback: WordPress HTML search (/?s=)
        if (out.isEmpty()) {
            val html = fetchGenericHtml("$base/?s=$encoded", "$base/")
            if (!html.isNullOrBlank()) {
                Jsoup.parse(html).select("a.dgt-card")
                    .mapNotNull { it.toAnimeDekhoSearchResult(base) }
                    .forEach { out.add(it) }
            }
        }
        return out.distinctBy { it.url }
    }

    private suspend fun searchAnimeDubHindiOnly(cleanQuery: String): List<SearchResponse> {
        if (!GokuHdSettings.isSourceEnabled("animedubhindi")) return emptyList()
        val base = animeDubHindiUrl
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val html = fetchGenericHtml("$base/?s=$encoded", "$base/") ?: return emptyList()
        return Jsoup.parse(html)
            .select("article")
            .mapNotNull { it.toAnimeDubHindiSearchResult(base) }
            .distinctBy { it.url }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        ensureRemoteDomainsSynced()
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return emptyList()

        return if (GokuHdSettings.parallelFetch) {
            coroutineScope {
                val jobs = listOf(
                    async { searchGokuHDOnly(cleanQuery) },
                    async { searchToonPlayOnly(cleanQuery) },
                    async { searchAnimesaltDirect(cleanQuery) },
                    async { searchAnimeDekhoOnly(cleanQuery) },
                    async { searchAnimeDubHindiOnly(cleanQuery) }
                )
                jobs.awaitAll().flatten().dedupeSearchResults()
            }
        } else {
            (searchGokuHDOnly(cleanQuery) +
                searchToonPlayOnly(cleanQuery) +
                searchAnimesaltDirect(cleanQuery) +
                searchAnimeDekhoOnly(cleanQuery) +
                searchAnimeDubHindiOnly(cleanQuery)).dedupeSearchResults()
        }
    }

    /** Keep the first/highest-priority source for a title so parallel mirrors do not
     * flood CloudStream search with identical cards (for example three Solo Leveling
     * posters from the same catalog). */
    private fun List<SearchResponse>.dedupeSearchResults(): List<SearchResponse> =
        distinctBy { it.url.substringBefore('#') }
            .distinctBy { "${it.name.trim().lowercase()}|${it.type}" }

    // =========================================================================
    // LOAD (Routes cleanly to GokuHD / ToonPlay / Animesalt / AnimeDekho / AnimeDubHindi)
    // =========================================================================
    private data class GokuParsedPage(
        val title: String,
        val poster: String,
        val description: String,
        val isMovie: Boolean,
        val allMovieLinks: List<EpisodeLink>,
        val episodeMap: Map<Int, List<EpisodeLink>>
    )

    private suspend fun parseGokuHDPage(url: String, customDomain: String? = null): GokuParsedPage? {
        val pair = if (customDomain == null) {
            fetchGokuHtmlWithFailover(url)
        } else {
            val text = withTimeoutOrNull(timeoutMs()) {
                try {
                    VegaNet.fetchWithCf(url, referer = "$customDomain/")?.text
                } catch (_: Exception) {
                    null
                }
            }
            if (text.isNullOrBlank()) null else (text to customDomain)
        } ?: return null

        val (html, activeDomain) = pair
        val doc = Jsoup.parse(html)

        val title = doc.selectFirst(".single-post-title")?.text()
            ?: doc.selectFirst("h1.entry-title")?.text()
            ?: doc.selectFirst("h2.entry-title")?.text()
            ?: doc.selectFirst("h1")?.text()
            ?: "Anime"

        val poster = resolveRelativeUrl(
            activeDomain,
            doc.selectFirst("meta[property='og:image']")?.attr("content")
                ?: doc.selectFirst(".single-entry-body img")?.attr("src")
                ?: doc.selectFirst(".post-image img")?.attr("src")
                ?: doc.selectFirst("div.post-thumbnail img")?.attr("src")
                ?: ""
        )

        val description = doc.selectFirst(".xp-plot-box")?.text()
            ?: doc.selectFirst(".entry-content")?.text()
            ?: doc.selectFirst("div.entry-summary")?.text()
            ?: "No Plot Found"

        val isMovie = title.contains("Movie", true)
        val episodeMap = LinkedHashMap<Int, MutableList<EpisodeLink>>()
        val allLinksForMovie = mutableListOf<EpisodeLink>()

        doc.select("a.wp-download-btn, a.xp-download-btn, a.btn-download, a.btn, .single-entry-body a, .entry-content a, div.btn-danger, button.btn").forEach { element ->
            val epLink = element.attr("href").takeIf { it.isNotBlank() }
                ?: element.attr("onclick").let { onclick ->
                    Regex("""openInNewTab\(['"]([^'"]+)['"]\)""").find(onclick)?.groupValues?.get(1)
                } ?: ""

            val epName = element.text().trim()
            val parentText = element.parent()?.previousElementSibling()?.text().orEmpty()

            if (epLink.startsWith("http") && GokuHDSources.isServerLink(epLink)) {
                allLinksForMovie.add(EpisodeLink(epLink, null))

                val epNum = Regex("""(?i)ep(?:isode)?\.?\s*0*(\d{1,3})""").find(epName)?.groupValues?.get(1)?.toIntOrNull()
                    ?: Regex("""(?i)ep(?:isode)?\.?\s*0*(\d{1,3})""").find(parentText)?.groupValues?.get(1)?.toIntOrNull()
                    ?: 1

                episodeMap.getOrPut(epNum) { mutableListOf() }.add(EpisodeLink(epLink, epNum))
            }
        }

        val finalEpisodeMap = LinkedHashMap<Int, List<EpisodeLink>>()
        if (episodeMap.size <= 1 && episodeMap[1]?.any { it.source.contains("nexdrive", true) } == true) {
            val nexLinks = episodeMap[1].orEmpty()
            val detectedEps = mutableSetOf<Int>()
            nexLinks.forEach { linkObj ->
                GokuHDSources.fetchDrivePage(linkObj.source)?.episodes?.keys?.let { detectedEps.addAll(it) }
            }
            if (detectedEps.isNotEmpty()) {
                detectedEps.sorted().forEach { epNum ->
                    finalEpisodeMap[epNum] = nexLinks.map { EpisodeLink(it.source, epNum) }
                }
            } else {
                finalEpisodeMap[1] = nexLinks
            }
        } else {
            episodeMap.forEach { (epNum, links) ->
                finalEpisodeMap[epNum] = links.distinctBy { it.source }
            }
        }

        return GokuParsedPage(
            title = title,
            poster = poster,
            description = description,
            isMovie = isMovie,
            allMovieLinks = allLinksForMovie.distinctBy { it.source },
            episodeMap = finalEpisodeMap
        )
    }

    override suspend fun load(url: String): LoadResponse {
        ensureRemoteDomainsSynced()

        return when {
            url.contains("toonplay.in", ignoreCase = true) ||
                isUrlFromOrigin(url, toonPlayMainUrl) -> loadToonPlay(url)

            url.contains("animesalt.", ignoreCase = true) ||
                isUrlFromOrigin(url, animesaltUrl) -> loadAnimesaltPage(url)

            url.contains("animedekho.", ignoreCase = true) ||
                isUrlFromOrigin(url, animeDekhoUrl) -> loadAnimeDekhoPage(url)

            url.contains("animedubhindi.", ignoreCase = true) ||
                isUrlFromOrigin(url, animeDubHindiUrl) -> loadAnimeDubHindiPage(url)

            else -> {
                val parsed = parseGokuHDPage(url) ?: throw ErrorLoadingException("Failed to load page")
                val seasonNum = extractSeasonFromTitle(parsed.title)

                if (parsed.isMovie) {
                    val movieData = CombinedEpisodeData(
                        title = parsed.title,
                        season = 1,
                        episode = 1,
                        isMovie = true,
                        gokuLinks = parsed.allMovieLinks
                    ).toJson()

                    newMovieLoadResponse(parsed.title, url, TvType.AnimeMovie, movieData) {
                        this.posterUrl = parsed.poster
                        this.plot = parsed.description
                    }
                } else {
                    val episodes = parsed.episodeMap.map { (epNum, links) ->
                        val epData = CombinedEpisodeData(
                            title = parsed.title,
                            season = seasonNum,
                            episode = epNum,
                            isMovie = false,
                            gokuLinks = links
                        ).toJson()

                        newEpisode(epData) {
                            this.name = "Episode $epNum"
                            this.season = seasonNum
                            this.episode = epNum
                        }
                    }

                    newTvSeriesLoadResponse(parsed.title, url, TvType.Anime, episodes) {
                        this.posterUrl = parsed.poster
                        this.plot = parsed.description
                    }
                }
            }
        }
    }

    // --- Load: ToonPlay ---
    private suspend fun loadToonPlay(url: String): LoadResponse {
        val slugId = url.substringAfter("id=")
            .substringAfter("/watch/")
            .substringAfter("/info/")
            .substringBefore("?")
            .substringBefore("&")
            .trim('/')

        var title = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
            .replace("-", " ")
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        var poster = ""
        var backdrop = ""
        var plot = ""
        var year: Int? = null
        val tags = mutableListOf<String>()
        var isMovie = slugId.startsWith("movies-") || slugId.startsWith("movie-")
        val episodes = mutableListOf<Episode>()
        val recommendations = mutableListOf<SearchResponse>()

        try {
            val res = app.get(
                "$infoApiBase/info?id=$slugId",
                headers = toonApiHeaders(),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            val root = JSONObject(res)
            val anime = root.optJSONObject("anime") ?: root.optJSONObject("data")

            if (anime != null) {
                title = anime.optString("title").ifBlank { title }
                poster = anime.optString("image").ifBlank { poster }
                backdrop = anime.optString("backdrop").ifBlank { poster }
                plot = anime.optString("overview").ifBlank { plot }
                year = anime.optString("year").toIntOrNull()

                val typeStr = anime.optString("type").lowercase()
                if (typeStr.contains("movie")) isMovie = true

                val genresArr = anime.optJSONArray("genres")
                if (genresArr != null) {
                    for (i in 0 until genresArr.length()) {
                        val g = genresArr.optString(i).trim()
                        if (g.isNotBlank()) tags.add(g)
                    }
                }

                val recsArr = anime.optJSONArray("recommendations")
                if (recsArr != null) {
                    for (i in 0 until recsArr.length()) {
                        val rObj = recsArr.optJSONObject(i) ?: continue
                        parseToonApiItem(rObj)?.let { recommendations.add(it) }
                    }
                }

                val seasonsList = anime.optJSONArray("seasonsList")
                if (seasonsList != null && seasonsList.length() > 0) {
                    for (sIdx in 0 until seasonsList.length()) {
                        val sObj = seasonsList.optJSONObject(sIdx) ?: continue
                        val seasonNum = sObj.optString("season").toIntOrNull() ?: (sIdx + 1)
                        val epsArr = sObj.optJSONArray("episodes") ?: continue

                        for (eIdx in 0 until epsArr.length()) {
                            val epObj = epsArr.optJSONObject(eIdx) ?: continue
                            val epNum = epObj.optInt("number", eIdx + 1)
                            val epTitle = epObj.optString("title").ifBlank { "Episode $epNum" }
                            val epId = epObj.optString("id").trim('/')
                            val epThumb = epObj.optString("image").trim()

                            val episodeUrl = when {
                                epId.startsWith("http") -> epId
                                epId.isNotBlank() -> "$animesaltUrl/$epId/"
                                else -> "$animesaltUrl/episode/${slugId.removePrefix("series-")}-${seasonNum}x$epNum/"
                            }

                            val epData = CombinedEpisodeData(
                                title = title,
                                season = seasonNum,
                                episode = epNum,
                                isMovie = isMovie,
                                toonEpisodeUrl = episodeUrl,
                                toonSlugId = slugId,
                                saltEpisodeUrl = episodeUrl
                            ).toJson()

                            episodes.add(
                                newEpisode(epData) {
                                    this.name = epTitle
                                    this.season = seasonNum
                                    this.episode = epNum
                                    this.posterUrl = fixUrlNull(epThumb)
                                }
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")

        return if (isMovie) {
            val movieEpisodeUrl = if (episodes.isNotEmpty()) {
                tryParseJson<CombinedEpisodeData>(episodes.first().data)?.toonEpisodeUrl
                    ?: "$animesaltUrl/movies/$cleanSlug/"
            } else {
                "$animesaltUrl/movies/$cleanSlug/"
            }

            val movieData = CombinedEpisodeData(
                title = title,
                season = 1,
                episode = 1,
                isMovie = true,
                toonEpisodeUrl = movieEpisodeUrl,
                toonSlugId = slugId,
                saltEpisodeUrl = movieEpisodeUrl
            ).toJson()

            newMovieLoadResponse(title, url, TvType.AnimeMovie, movieData) {
                this.posterUrl = fixUrlNull(poster)
                this.backgroundPosterUrl = fixUrlNull(backdrop)
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        } else {
            if (episodes.isEmpty()) {
                val fallbackEpUrl = "$animesaltUrl/episode/$cleanSlug-1x1/"
                val epData = CombinedEpisodeData(
                    title = title,
                    season = 1,
                    episode = 1,
                    isMovie = false,
                    toonEpisodeUrl = fallbackEpUrl,
                    toonSlugId = slugId,
                    saltEpisodeUrl = fallbackEpUrl
                ).toJson()
                episodes.add(
                    newEpisode(epData) {
                        this.name = "Episode 1"
                        this.season = 1
                        this.episode = 1
                    }
                )
            }

            newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
                this.posterUrl = fixUrlNull(poster)
                this.backgroundPosterUrl = fixUrlNull(backdrop)
                this.plot = plot
                this.year = year
                this.tags = tags
                this.recommendations = recommendations
            }
        }
    }

    // --- Load: Animesalt Direct Web ---
    private suspend fun loadAnimesaltPage(url: String): LoadResponse {
        val base = GokuHdSettings.extractOrigin(url) ?: animesaltUrl
        val html = fetchGenericHtml(url, "$base/") ?: throw ErrorLoadingException("Failed to load Animesalt page")
        val doc = Jsoup.parse(html)

        val title = doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() } ?: "Anime"
        val poster = resolveRelativeUrl(base, doc.selectFirst("div.bd > div:nth-child(1) > img")?.attr("data-src").orEmpty())
        val backdrop = resolveRelativeUrl(base, doc.selectFirst("div.bgft img")?.attr("data-src").orEmpty()).ifBlank { poster }
        val plot = doc.selectFirst("#overview-text p")?.text()?.trim().orEmpty()
        val year = doc.select("div").firstOrNull { Regex("^\\d{4}$").matches(it.text().trim()) }?.text()?.trim()?.toIntOrNull()
        val tags = listOf("Genres", "Languages").flatMap { label ->
            doc.selectFirst("h4:contains($label)")?.nextElementSibling()?.select("a")?.map { it.text().trim() }.orEmpty()
        }
        val isMovie = url.contains("movies", ignoreCase = true)

        return if (isMovie) {
            val dataJson = CombinedEpisodeData(
                title = title,
                season = 1,
                episode = 1,
                isMovie = true,
                saltEpisodeUrl = url,
                toonEpisodeUrl = url
            ).toJson()
            newMovieLoadResponse(title, url, TvType.AnimeMovie, dataJson) {
                this.posterUrl = poster.takeIf { it.isNotBlank() }
                this.backgroundPosterUrl = backdrop.takeIf { it.isNotBlank() }
                this.plot = plot
                this.year = year
                this.tags = tags
            }
        } else {
            val episodes = mutableListOf<Episode>()
            val seasonBtns = doc.select("div.season-buttons a")
            for (btn in seasonBtns) {
                val postId = btn.attr("data-post").trim()
                val dataSeason = btn.attr("data-season").trim()
                val sNum = dataSeason.toIntOrNull() ?: 1
                if (postId.isBlank()) continue
                try {
                    val seasonHtml = app.post(
                        "$base/wp-admin/admin-ajax.php",
                        headers = mapOf("Referer" to url, "Origin" to base),
                        data = mapOf(
                            "action" to "action_select_season",
                            "season" to dataSeason,
                            "post" to postId
                        ),
                        timeout = GokuHdSettings.timeoutSeconds.toLong()
                    ).text
                    Jsoup.parse(seasonHtml).select("li article").forEachIndexed { idx, epEl ->
                        val epHref = resolveRelativeUrl(base, epEl.selectFirst("a[href]")?.attr("href").orEmpty())
                        if (epHref.isBlank()) return@forEachIndexed
                        val epImg = resolveRelativeUrl(base, epEl.selectFirst("div.post-thumbnail img")?.attr("src").orEmpty())
                        val rawName = epEl.selectFirst("h2.entry-title")?.text()?.trim().orEmpty()
                        val epNum = idx + 1
                        val epName = if (rawName.isBlank() || rawName.contains("x$epNum")) "Episode $epNum" else rawName
                        val epData = CombinedEpisodeData(
                            title = title,
                            season = sNum,
                            episode = epNum,
                            isMovie = false,
                            saltEpisodeUrl = epHref,
                            toonEpisodeUrl = epHref
                        ).toJson()
                        episodes.add(
                            newEpisode(epData) {
                                this.name = epName
                                this.season = sNum
                                this.episode = epNum
                                this.posterUrl = epImg.takeIf { it.isNotBlank() }
                            }
                        )
                    }
                } catch (_: Exception) {}
            }
            if (episodes.isEmpty()) {
                val epData = CombinedEpisodeData(title = title, season = 1, episode = 1, isMovie = false, saltEpisodeUrl = url).toJson()
                episodes.add(newEpisode(epData) { this.name = "Episode 1"; this.season = 1; this.episode = 1 })
            }
            newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
                this.posterUrl = poster.takeIf { it.isNotBlank() }
                this.backgroundPosterUrl = backdrop.takeIf { it.isNotBlank() }
                this.plot = plot
                this.year = year
                this.tags = tags
            }
        }
    }

    // --- Load: AnimeDekho ---
    private suspend fun loadAnimeDekhoPage(url: String): LoadResponse {
        val base = GokuHdSettings.extractOrigin(url) ?: animeDekhoUrl
        val html = fetchGenericHtml(url, "$base/") ?: throw ErrorLoadingException("Failed to load AnimeDekho page")
        val doc = Jsoup.parse(html)

        val snapJson = doc.selectFirst("[data-snapshot]")?.attr("data-snapshot").orEmpty()
        val snapObj = try {
            if (snapJson.isNotBlank()) JSONObject(snapJson) else null
        } catch (_: Exception) {
            null
        }

        val title = snapObj?.optString("title")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("span.dgt-titletext")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("div.dgt-muted")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()?.takeIf { it.isNotBlank() }
            ?: "Anime"
        val poster = snapObj?.optString("poster")?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content").orEmpty()
        val backdrop = snapObj?.optString("backdrop")?.takeIf { it.isNotBlank() } ?: poster
        val plot = doc.selectFirst("p.dgt-overview")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.select("meta[property=og:description]").lastOrNull()?.attr("content").orEmpty()
        val year = snapObj?.optInt("year", 0)?.takeIf { it > 0 }
        val seriesId = snapObj?.optInt("id", 0)?.takeIf { it > 0 }
            ?: doc.selectFirst("[data-series]")?.attr("data-series")?.toIntOrNull()

        val seasons = mutableListOf<Int>()
        doc.selectFirst("#dgt-season-tabs")?.attr("data-tabs")?.takeIf { it.isNotBlank() }?.let { tabsRaw ->
            try {
                val arr = JSONArray(tabsRaw)
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i)?.optInt("season", 0) ?: 0
                    if (s > 0) seasons.add(s)
                }
            } catch (_: Exception) {}
        }

        val episodes = mutableListOf<Episode>()
        if (seriesId != null && seasons.isNotEmpty()) {
            for (sNum in seasons.distinct().sorted()) {
                val epItems = fetchAnimeDekhoSeasonEpisodes(base, seriesId, sNum, title)
                episodes.addAll(epItems)
            }
        }

        return if (episodes.isEmpty()) {
            val movieData = CombinedEpisodeData(
                title = title,
                season = 1,
                episode = 1,
                isMovie = true,
                dekhoPageUrl = url,
                dekhoPostId = seriesId,
                dekhoEpId = 0
            ).toJson()
            newMovieLoadResponse(title, url, TvType.AnimeMovie, movieData) {
                this.posterUrl = poster.takeIf { it.isNotBlank() }
                this.backgroundPosterUrl = backdrop.takeIf { it.isNotBlank() }
                this.plot = plot
                this.year = year
            }
        } else {
            newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
                this.posterUrl = poster.takeIf { it.isNotBlank() }
                this.backgroundPosterUrl = backdrop.takeIf { it.isNotBlank() }
                this.plot = plot
                this.year = year
            }
        }
    }

    private suspend fun fetchAnimeDekhoEpisodesJson(
        base: String,
        seriesId: Int,
        seasonNum: Int,
        referer: String = "$base/"
    ): JSONArray? {
        val candidateApis = listOf(
            "$base/wp-json/dgt/v1/episodes?series=$seriesId&season=$seasonNum",
            "$base/wp-json/dgt/v1/season?series=$seriesId&season=$seasonNum",
            "$base/wp-json/dgt/v1/episodes?post_id=$seriesId&season=$seasonNum"
        )
        for (apiUrl in candidateApis) {
            try {
                val res = app.get(
                    apiUrl,
                    headers = mapOf("Accept" to "application/json", "Referer" to referer),
                    timeout = GokuHdSettings.timeoutSeconds.toLong()
                )
                if (res.code !in 200..299) continue
                val trimmed = res.text.trim()
                val arr = when {
                    trimmed.startsWith("[") -> JSONArray(trimmed)
                    trimmed.startsWith("{") -> {
                        val o = JSONObject(trimmed)
                        o.optJSONArray("episodes") ?: o.optJSONArray("data") ?: o.optJSONArray("items")
                    }
                    else -> null
                }
                if (arr != null && arr.length() > 0) return arr
            } catch (_: Exception) {}
        }
        return null
    }

    private suspend fun fetchAnimeDekhoSeasonEpisodes(
        base: String,
        seriesId: Int,
        seasonNum: Int,
        showTitle: String
    ): List<Episode> {
        val out = mutableListOf<Episode>()
        val arr = fetchAnimeDekhoEpisodesJson(base, seriesId, seasonNum) ?: return emptyList()
        for (i in 0 until arr.length()) {
            val epObj = arr.optJSONObject(i) ?: continue
            val epNum = epObj.optInt("episode", epObj.optInt("number", i + 1))
            val epId = epObj.optInt("term_id", epObj.optInt("episode_id", epObj.optInt("id", 0)))
            val epTitle = epObj.optString("title").ifBlank { epObj.optString("name").ifBlank { "Episode $epNum" } }
            val epUrl = epObj.optString("url").ifBlank { epObj.optString("link") }
            val epThumb = epObj.optString("still").ifBlank { epObj.optString("image").ifBlank { epObj.optString("poster") } }

            val epData = CombinedEpisodeData(
                title = showTitle,
                season = seasonNum,
                episode = epNum,
                isMovie = false,
                dekhoPageUrl = epUrl.takeIf { it.isNotBlank() },
                dekhoPostId = seriesId,
                dekhoEpId = epId
            ).toJson()
            out.add(
                newEpisode(epData) {
                    this.name = epTitle
                    this.season = seasonNum
                    this.episode = epNum
                    this.posterUrl = epThumb.takeIf { it.isNotBlank() }
                }
            )
        }
        return out
    }

    // --- Load: AnimeDubHindi ---
    private suspend fun loadAnimeDubHindiPage(url: String): LoadResponse {
        val base = GokuHdSettings.extractOrigin(url) ?: animeDubHindiUrl
        val html = fetchGenericHtml(url, "$base/") ?: throw ErrorLoadingException("Failed to load AnimeDubHindi page")
        val doc = Jsoup.parse(html)

        val rawTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
        val title = rawTitle.substringBeforeLast("(").trim().ifBlank { "Anime" }
        val poster = resolveRelativeUrl(base, doc.selectFirst("div.entry-content img")?.attr("src").orEmpty())
        val plot = doc.selectFirst("div.entry-content p")?.ownText()?.trim().orEmpty()
        val isMovie = rawTitle.contains("Movie", ignoreCase = true)
        val linksPageUrl = resolveRelativeUrl(base, doc.selectFirst("div.wp-block-button a")?.attr("href").orEmpty())

        val linksDoc = if (linksPageUrl.isNotBlank()) {
            fetchGenericHtml(linksPageUrl, url)?.let { Jsoup.parse(it) } ?: doc
        } else {
            doc
        }

        val parsed = extractAnimeDubHindiLinks(linksDoc, isMovie)
        val seasonNum = extractSeasonFromTitle(rawTitle)

        return if (isMovie || parsed.episodes.isEmpty()) {
            val movieData = CombinedEpisodeData(
                title = title,
                season = 1,
                episode = 1,
                isMovie = true,
                dubHindiLinks = parsed.movieLinks
            ).toJson()
            newMovieLoadResponse(title, url, TvType.AnimeMovie, movieData) {
                this.posterUrl = poster.takeIf { it.isNotBlank() }
                this.plot = plot
            }
        } else {
            val episodes = parsed.episodes.map { (epNum, epLinks) ->
                val epData = CombinedEpisodeData(
                    title = title,
                    season = seasonNum,
                    episode = epNum,
                    isMovie = false,
                    dubHindiLinks = epLinks
                ).toJson()
                newEpisode(epData) {
                    this.name = "Episode $epNum"
                    this.season = seasonNum
                    this.episode = epNum
                }
            }
            newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
                this.posterUrl = poster.takeIf { it.isNotBlank() }
                this.plot = plot
            }
        }
    }

    private data class DubHindiParsed(
        val movieLinks: List<NamedLink>,
        val episodes: Map<Int, List<NamedLink>>
    )

    private fun extractAnimeDubHindiLinks(doc: Document, isMovie: Boolean): DubHindiParsed {
        val movieLinks = mutableListOf<NamedLink>()
        val epMap = LinkedHashMap<Int, MutableList<NamedLink>>()

        fun isSupportedHost(href: String): Boolean =
            href.contains("hubcloud", ignoreCase = true) || href.contains("gdflix", ignoreCase = true)

        if (!isMovie) {
            // Layout 1: div.wp-block-group with h2:contains(Episode) & h4
            doc.select("div.wp-block-group").forEach { block ->
                val epHeading = block.selectFirst("h2:contains(Episode)") ?: return@forEach
                if (block.selectFirst("h4") == null) return@forEach
                val epNum = epHeading.text().substringAfter("Episode:").substringBefore(" ").trim().toIntOrNull()
                    ?: Regex("""(?i)ep(?:isode)?\.?\s*:?\s*0*(\d+)""").find(epHeading.text())?.groupValues?.get(1)?.toIntOrNull()
                    ?: return@forEach
                block.select("a").forEach { a ->
                    val href = a.attr("href").trim()
                    if (href.isNotBlank() && isSupportedHost(href)) {
                        val label = a.text().trim().ifBlank { "Link" }
                        epMap.getOrPut(epNum) { mutableListOf() }.add(NamedLink(label, href))
                    }
                }
            }

            // Layout 2: div.pro-ep-card
            doc.select("div.pro-ep-card").forEach { card ->
                val epText = card.selectFirst(".pro-ep-title")?.text().orEmpty()
                val epNum = epText.substringAfter("Episode:").trim().toIntOrNull()
                    ?: Regex("""(?i)ep(?:isode)?\.?\s*:?\s*0*(\d+)""").find(epText)?.groupValues?.get(1)?.toIntOrNull()
                    ?: return@forEach
                card.select(".pro-btn-group a").forEach { a ->
                    val href = a.attr("href").trim()
                    if (href.isNotBlank() && isSupportedHost(href)) {
                        val label = a.text().trim().ifBlank { "Link" }
                        epMap.getOrPut(epNum) { mutableListOf() }.add(NamedLink(label, href))
                    }
                }
            }
        }

        // Movie layouts (or fallback if no episode cards)
        doc.select("div.entry-content h4").forEach { h4 ->
            val quality = h4.ownText().substringBefore("[Size").trim()
            h4.select("a").forEach { a ->
                val href = a.attr("href").trim()
                if (href.isNotBlank() && isSupportedHost(href)) {
                    movieLinks.add(NamedLink("${a.text().trim()} $quality".trim(), href))
                }
            }
        }
        doc.select("div.pro-ep-card .pro-quality-wrapper").forEach { sec ->
            val quality = sec.selectFirst(".pro-ep-quality")?.text()?.removeSurrounding("[", "]").orEmpty()
            sec.select(".pro-btn-group a").forEach { a ->
                val href = a.attr("href").trim()
                if (href.isNotBlank() && isSupportedHost(href)) {
                    movieLinks.add(NamedLink("${a.text().trim()} $quality".trim(), href))
                }
            }
        }

        val cleanEpMap = LinkedHashMap<Int, List<NamedLink>>()
        epMap.forEach { (k, v) -> cleanEpMap[k] = v.distinctBy { it.url } }
        return DubHindiParsed(movieLinks.distinctBy { it.url }, cleanEpMap)
    }

    // =========================================================================
    // LOAD LINKS — UNIFIED MULTI-SOURCE AUTO TITLE-MATCHING PLAYBACK
    // =========================================================================
    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        ensureRemoteDomainsSynced()

        val emittedUrls = Collections.synchronizedSet(HashSet<String>())
        val dedupCallback: (ExtractorLink) -> Unit = { link ->
            val cleanKey = link.url.trim()
            if (cleanKey.startsWith("http", true) && emittedUrls.add(cleanKey)) {
                callback.invoke(link)
            }
        }

        val combined = tryParseJson<CombinedEpisodeData>(data)

        if (combined == null) {
            val rawData = data.trim()
            val rawPath = rawData.substringBefore("?").substringBefore("#")
            if (rawData.startsWith("http", true) &&
                rawPath.matches(Regex(".*\\.(m3u8|mpd|mp4|mkv|webm|m4v)$", RegexOption.IGNORE_CASE))) {
                val directType = when {
                    rawPath.endsWith(".m3u8", true) -> ExtractorLinkType.M3U8
                    rawPath.endsWith(".mpd", true) -> ExtractorLinkType.DASH
                    else -> ExtractorLinkType.VIDEO
                }
                callback(
                    newExtractorLink(
                        source = name,
                        name = "$name Direct",
                        url = rawData,
                        type = directType
                    ) {
                        this.referer = mainUrl
                        this.quality = GokuHdSettings.getIndexQuality(rawData)
                    }
                )
                return true
            }
            if (data.contains("animesalt.", ignoreCase = true)) {
                val a = if (GokuHdSettings.isSourceEnabled("toonplay")) {
                    resolveToonPlayFromUrl(data, "", subtitleCallback, dedupCallback)
                } else false
                val b = if (GokuHdSettings.isSourceEnabled("animesalt_web")) {
                    resolveAnimesaltDirectPage(data, subtitleCallback, dedupCallback)
                } else false
                return a || b
            }
            if (data.startsWith("http")) {
                return if (GokuHdSettings.isSourceEnabled("gokuhd")) {
                    resolveGokuLinks(listOf(EpisodeLink(data, null)), subtitleCallback, dedupCallback)
                } else false
            }
            return false
        }

        suspend fun runGoku(): Boolean {
            if (!GokuHdSettings.isSourceEnabled("gokuhd")) return false
            return withTimeoutOrNull(timeoutMs()) {
                try {
                    val linksToResolve = if (combined.gokuLinks.isNotEmpty()) {
                        combined.gokuLinks
                    } else if (combined.title.isNotBlank()) {
                        findMatchingGokuLinks(combined)
                    } else emptyList()
                    if (linksToResolve.isNotEmpty()) {
                        resolveGokuLinks(linksToResolve, subtitleCallback, dedupCallback)
                    } else false
                } catch (_: Exception) {
                    false
                }
            } ?: false
        }

        suspend fun runToon(): Boolean {
            if (!GokuHdSettings.isSourceEnabled("toonplay")) return false
            return withTimeoutOrNull(timeoutMs()) {
                try {
                    if (!combined.toonEpisodeUrl.isNullOrBlank()) {
                        resolveToonPlayFromUrl(combined.toonEpisodeUrl, combined.toonSlugId, subtitleCallback, dedupCallback)
                    } else if (combined.title.isNotBlank()) {
                        findAndResolveToonPlay(combined, subtitleCallback, dedupCallback)
                    } else false
                } catch (_: Exception) {
                    false
                }
            } ?: false
        }

        suspend fun runAnimesaltWeb(): Boolean {
            if (!GokuHdSettings.isSourceEnabled("animesalt_web")) return false
            return withTimeoutOrNull(timeoutMs()) {
                try {
                    if (!combined.saltEpisodeUrl.isNullOrBlank()) {
                        resolveAnimesaltDirectPage(combined.saltEpisodeUrl, subtitleCallback, dedupCallback)
                    } else if (combined.title.isNotBlank()) {
                        findAndResolveAnimesaltDirect(combined, subtitleCallback, dedupCallback)
                    } else false
                } catch (_: Exception) {
                    false
                }
            } ?: false
        }

        suspend fun runAnimeDekho(): Boolean {
            if (!GokuHdSettings.isSourceEnabled("animedekho")) return false
            return withTimeoutOrNull(timeoutMs()) {
                try {
                    if (combined.dekhoPostId != null || !combined.dekhoPageUrl.isNullOrBlank()) {
                        resolveAnimeDekhoDirect(
                            pageUrl = combined.dekhoPageUrl,
                            postIdInit = combined.dekhoPostId,
                            epIdInit = combined.dekhoEpId ?: 0,
                            subtitleCallback = subtitleCallback,
                            callback = dedupCallback
                        )
                    } else if (combined.title.isNotBlank()) {
                        findAndResolveAnimeDekho(combined, subtitleCallback, dedupCallback)
                    } else false
                } catch (_: Exception) {
                    false
                }
            } ?: false
        }

        suspend fun runAnimeDubHindi(): Boolean {
            if (!GokuHdSettings.isSourceEnabled("animedubhindi")) return false
            return withTimeoutOrNull(timeoutMs()) {
                try {
                    if (combined.dubHindiLinks.isNotEmpty()) {
                        emitAnimeDubHindiLinks(combined.dubHindiLinks, subtitleCallback, dedupCallback)
                    } else if (combined.title.isNotBlank()) {
                        findAndResolveAnimeDubHindi(combined, subtitleCallback, dedupCallback)
                    } else false
                } catch (_: Exception) {
                    false
                }
            } ?: false
        }

        val extraDomains = if (combined.title.isNotBlank()) {
            GokuHdSettings.getEnabledCustomDomains()
        } else emptyList()

        return if (GokuHdSettings.parallelFetch) {
            coroutineScope {
                val coreJobs = listOf(
                    async { runGoku() },
                    async { runToon() },
                    async { runAnimesaltWeb() },
                    async { runAnimeDekho() },
                    async { runAnimeDubHindi() }
                )
                val customJobs = extraDomains.map { domainSrc ->
                    async {
                        withTimeoutOrNull(timeoutMs()) {
                            resolveCustomDomainSource(domainSrc, combined, subtitleCallback, dedupCallback)
                        } ?: false
                    }
                }
                val coreFound = coreJobs.awaitAll().any { it }
                val customFound = customJobs.awaitAll().any { it }
                coreFound || customFound
            }
        } else {
            val f1 = runGoku()
            val f2 = runToon()
            val f3 = runAnimesaltWeb()
            val f4 = runAnimeDekho()
            val f5 = runAnimeDubHindi()
            var customFound = false
            for (domainSrc in extraDomains) {
                val ok = withTimeoutOrNull(timeoutMs()) {
                    resolveCustomDomainSource(domainSrc, combined, subtitleCallback, dedupCallback)
                } ?: false
                if (ok) customFound = true
            }
            f1 || f2 || f3 || f4 || f5 || customFound
        }
    }

    // =========================================================================
    // BUILT-IN SOURCE 1: ANIMESALT DIRECT WEB RESOLVER
    // =========================================================================
    private suspend fun findAndResolveAnimesaltDirect(
        combined: CombinedEpisodeData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return false
        val results = searchAnimesaltDirect(query)
        val best = pickBestTitleMatch(results, query, combined) ?: return false

        if (combined.isMovie || best.url.contains("/movies/", ignoreCase = true)) {
            return resolveAnimesaltDirectPage(best.url, subtitleCallback, callback)
        }

        val base = GokuHdSettings.extractOrigin(best.url) ?: animesaltUrl
        val html = fetchGenericHtml(best.url, "$base/") ?: return false
        val doc = Jsoup.parse(html)

        val seasonBtns = doc.select("div.season-buttons a")
        val targetBtn = seasonBtns.firstOrNull {
            it.attr("data-season").trim().toIntOrNull() == combined.season
        } ?: seasonBtns.firstOrNull()

        if (targetBtn != null) {
            val postId = targetBtn.attr("data-post").trim()
            val dataSeason = targetBtn.attr("data-season").trim()
            if (postId.isNotBlank()) {
                try {
                    val seasonHtml = app.post(
                        "$base/wp-admin/admin-ajax.php",
                        headers = mapOf("Referer" to best.url, "Origin" to base),
                        data = mapOf(
                            "action" to "action_select_season",
                            "season" to dataSeason,
                            "post" to postId
                        ),
                        timeout = GokuHdSettings.timeoutSeconds.toLong()
                    ).text
                    val epArticles = Jsoup.parse(seasonHtml).select("li article")
                    val epArticle = epArticles.getOrNull(combined.episode - 1) ?: epArticles.firstOrNull {
                        it.selectFirst("h2.entry-title")?.text().orEmpty().contains("x${combined.episode}")
                    }
                    val epHref = resolveRelativeUrl(base, epArticle?.selectFirst("a[href]")?.attr("href").orEmpty())
                    if (epHref.isNotBlank()) {
                        return resolveAnimesaltDirectPage(epHref, subtitleCallback, callback)
                    }
                } catch (_: Exception) {}
            }
        }
        return resolveAnimesaltDirectPage(best.url, subtitleCallback, callback)
    }

    private suspend fun resolveAnimesaltDirectPage(
        episodeUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val base = GokuHdSettings.extractOrigin(episodeUrl) ?: animesaltUrl
        val html = fetchGenericHtml(episodeUrl, "$base/") ?: return false
        val doc = Jsoup.parse(html)

        val candidateEmbeds = linkedSetOf<String>()
        doc.select("iframe").forEach { frame ->
            val src = frame.attr("data-src")
                .ifBlank { frame.attr("data-litespeed-src") }
                .ifBlank { frame.attr("data-lazy-src") }
                .ifBlank { frame.attr("src") }
            val resolved = resolveRelativeUrl(base, src)
            if (resolved.startsWith("http", true)) candidateEmbeds.add(resolved)
        }
        doc.select("[data-src], [data-embed], [data-url]").forEach { el ->
            if (el.tagName() == "img") return@forEach
            val src = el.attr("data-embed").ifBlank { el.attr("data-url") }
            val resolved = resolveRelativeUrl(base, src)
            if (resolved.startsWith("http", true)) candidateEmbeds.add(resolved)
        }

        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)

        for ((idx, rawEmbed) in candidateEmbeds.withIndex()) {
            if (maxLinks != null && emitted.get() >= maxLinks) break
            var embedUrl = rawEmbed
            // Unwrap nested iframe if hosted on animesalt wrapper page
            if (embedUrl.contains("animesalt.", ignoreCase = true) || isUrlFromOrigin(embedUrl, base)) {
                fetchGenericHtml(embedUrl, episodeUrl)?.let { wrapHtml ->
                    val wrapDoc = Jsoup.parse(wrapHtml)
                    val inner = wrapDoc.selectFirst("iframe[src], iframe[data-src], iframe[data-litespeed-src]")?.let { f ->
                        f.attr("data-src").ifBlank { f.attr("data-litespeed-src").ifBlank { f.attr("src") } }
                    }
                    if (!inner.isNullOrBlank()) {
                        val absInner = resolveRelativeUrl(base, inner)
                        if (absInner.startsWith("http", true)) embedUrl = absInner
                    }
                }
            }

            val collected = mutableListOf<ExtractorLink>()
            try {
                when {
                    embedUrl.contains("hubcloud", true) && GokuHdSettings.isSourceEnabled("hubcloud") ->
                        HubCloudExtractor().getUrl(embedUrl, episodeUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("gdflix", true) && GokuHdSettings.isSourceEnabled("gdflix") ->
                        GDFlixExtractor().getUrl(embedUrl, episodeUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("ravok", true) && GokuHdSettings.isSourceEnabled("ravok") ->
                        RavokExtractor().getUrl(embedUrl, episodeUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("flixcloud", true) && GokuHdSettings.isSourceEnabled("flixcloud") ->
                        FlixCloudExtractor().getUrl(embedUrl, episodeUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("abyss", true) && GokuHdSettings.isSourceEnabled("abyss") ->
                        AbyssPlayerExtractor().getUrl(embedUrl, episodeUrl, subtitleCallback) { collected.add(it) }
                    else -> loadExtractor(embedUrl, episodeUrl, subtitleCallback) { collected.add(it) }
                }
            } catch (_: Exception) {}

            // Direct M3U8/MP4 regex fallback if extractor returned nothing
            if (collected.isEmpty()) {
                fetchGenericHtml(embedUrl, episodeUrl)?.let { embedHtml ->
                    val embOrigin = GokuExtractorHelpers.getBaseUrl(embedUrl)
                    for (streamUrl in GokuExtractorHelpers.findDirectStreamUrls(embedHtml)) {
                        val isMp4 = streamUrl.contains(".mp4", ignoreCase = true)
                        collected.add(
                            newExtractorLink(
                                source = "Animesalt",
                                name = "Server ${idx + 1}",
                                url = streamUrl,
                                type = if (isMp4) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                            ) {
                                this.referer = "$embOrigin/"
                                this.quality = GokuHdSettings.getIndexQuality(streamUrl)
                            }
                        )
                    }
                }
            }

            for (link in collected) {
                if (maxLinks != null && emitted.get() >= maxLinks) break
                val qLabel = GokuHdSettings.qualityLabelOf(link.quality)
                val formatted = GokuHdSettings.formatLinkName(
                    source = "Animesalt",
                    server = link.name.ifBlank { "Server ${idx + 1}" },
                    lang = null,
                    qualityLabel = qLabel
                )
                if (!GokuHdSettings.shouldKeepLink("${link.name} $formatted", link.quality)) continue
                val c = emitted.incrementAndGet()
                if (maxLinks != null && c > maxLinks) break

                callback.invoke(
                    newExtractorLink(
                        source = "Animesalt",
                        name = formatted,
                        url = link.url,
                        type = link.type
                    ) {
                        this.referer = link.referer.ifBlank { episodeUrl }
                        this.quality = link.quality
                        this.headers = link.headers
                    }
                )
            }
        }
        return emitted.get() > 0
    }

    // =========================================================================
    // BUILT-IN SOURCE 2: ANIMEDEKHO RESOLVER (Watch API + Nonce + Ad-Gate Bypass)
    // =========================================================================
    private suspend fun findAndResolveAnimeDekho(
        combined: CombinedEpisodeData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return false
        val results = searchAnimeDekhoOnly(query)
        val best = pickBestTitleMatch(results, query, combined) ?: return false

        val base = GokuHdSettings.extractOrigin(best.url) ?: animeDekhoUrl
        val html = fetchGenericHtml(best.url, "$base/") ?: return false
        val doc = Jsoup.parse(html)

        val snapJson = doc.selectFirst("[data-snapshot]")?.attr("data-snapshot").orEmpty()
        val seriesId = try {
            if (snapJson.isNotBlank()) JSONObject(snapJson).optInt("id", 0).takeIf { it > 0 } else null
        } catch (_: Exception) {
            null
        } ?: doc.selectFirst("[data-series]")?.attr("data-series")?.toIntOrNull()

        if (combined.isMovie || seriesId == null) {
            return resolveAnimeDekhoDirect(best.url, seriesId, 0, subtitleCallback, callback)
        }

        // 1. Fetch matching episode ID from episodes API
        val arr = fetchAnimeDekhoEpisodesJson(base, seriesId, combined.season, best.url)
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val epObj = arr.optJSONObject(i) ?: continue
                val epNum = epObj.optInt("episode", epObj.optInt("number", i + 1))
                if (epNum == combined.episode) {
                    val epId = epObj.optInt("term_id", epObj.optInt("episode_id", epObj.optInt("id", 0)))
                    val epUrl = epObj.optString("url").ifBlank { epObj.optString("link").ifBlank { best.url } }
                    return resolveAnimeDekhoDirect(epUrl, seriesId, epId, subtitleCallback, callback)
                }
            }
        }

        // 2. Fallback: find matching /epi/ anchor directly on the series page
        val epAnchor = doc.select("a[href*=/epi/]").firstOrNull { a ->
            val txt = "${a.text()} ${a.attr("href")}"
            Regex("""(?i)(?:s0*${combined.season}\s*e0*${combined.episode}|${combined.season}x0*${combined.episode}|ep(?:isode)?[\s.\-]*0*${combined.episode})(?:\D|$)""")
                .containsMatchIn(txt)
        }
        if (epAnchor != null) {
            val epHref = resolveRelativeUrl(base, epAnchor.attr("href"))
            return resolveAnimeDekhoDirect(epHref, null, 0, subtitleCallback, callback)
        }

        return resolveAnimeDekhoDirect(best.url, seriesId, 0, subtitleCallback, callback)
    }

    private suspend fun resolveAnimeDekhoDirect(
        pageUrl: String?,
        postIdInit: Int?,
        epIdInit: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val base = pageUrl?.let { GokuHdSettings.extractOrigin(it) } ?: animeDekhoUrl
        var postId = postIdInit
        var epId = epIdInit

        if (postId == null && !pageUrl.isNullOrBlank()) {
            val watchUrl = if (pageUrl.contains("/epi/") || pageUrl.contains("?")) pageUrl else "${pageUrl.trimEnd('/')}?watch=1"
            fetchGenericHtml(watchUrl, "$base/")?.let { html ->
                val root = Jsoup.parse(html).selectFirst("#dgt-watch")
                postId = root?.attr("data-title")?.toIntOrNull()
                epId = root?.attr("data-term")?.toIntOrNull() ?: epId
            }
        }
        val validPostId = postId ?: return false

        var cookie: String? = null
        var watchJson = fetchAnimeDekhoWatch(base, validPostId, epId, null, null)

        // Bypass ad gate if gated == true
        if (watchJson?.optBoolean("gated", false) == true) {
            val gateUrl = watchJson.optString("gate").trim()
            if (gateUrl.isNotBlank()) {
                cookie = bypassAnimeDekhoGate(base, gateUrl)
            }
            watchJson = fetchAnimeDekhoWatch(base, validPostId, epId, cookie, null)
        }

        // Nonce fallback if still empty or gated
        if (watchJson == null || watchJson.optBoolean("gated", false)) {
            val nonce = fetchAnimeDekhoNonce(base)
            if (!nonce.isNullOrBlank()) {
                watchJson = fetchAnimeDekhoWatch(base, validPostId, epId, cookie, nonce)
            }
        }

        val sourcesArr = watchJson?.optJSONArray("sources") ?: return false
        if (sourcesArr.length() == 0) return false

        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)
        val referer = pageUrl ?: "$base/"

        for (i in 0 until sourcesArr.length()) {
            if (maxLinks != null && emitted.get() >= maxLinks) break
            val srcObj = sourcesArr.optJSONObject(i) ?: continue
            val serverRaw = srcObj.optString("server").ifBlank { "Server ${i + 1}" }
            val qualityHint = srcObj.optString("quality").ifBlank { srcObj.optString("language") }
            val langHint = srcObj.optString("language").takeIf { it.isNotBlank() }

            val candidateUrls = mutableListOf<String>()
            if (srcObj.optString("kind") == "embed" && srcObj.optBoolean("show_embed", true)) {
                srcObj.optString("embed").trim().takeIf { it.startsWith("http") }?.let { candidateUrls.add(it) }
            }
            if (srcObj.optBoolean("show_download", true)) {
                srcObj.optString("download").trim().takeIf { it.startsWith("http") }?.let { candidateUrls.add(it) }
            }

            for (rawUrl in candidateUrls.distinct()) {
                if (maxLinks != null && emitted.get() >= maxLinks) break
                val collected = mutableListOf<ExtractorLink>()

                // Step A: Try AnimeDekho NeoCDN (fetch.php?id= + worker=?url=) directly on rawUrl
                val neoFound = tryResolveAnimeDekhoNeoLinks(rawUrl, base, serverRaw, langHint) { collected.add(it) }

                // Step B: Unwrap nested animedekho iframe wrapper (up to 3 hops) if not NeoCDN
                if (!neoFound) {
                    val unwrapped = unwrapAnimeDekhoEmbed(rawUrl, base)
                    try {
                        when {
                            unwrapped.contains("hubcloud", true) && GokuHdSettings.isSourceEnabled("hubcloud") ->
                                HubCloudExtractor().getUrl(unwrapped, referer, subtitleCallback) { collected.add(it) }
                            unwrapped.contains("gdflix", true) && GokuHdSettings.isSourceEnabled("gdflix") ->
                                GDFlixExtractor().getUrl(unwrapped, referer, subtitleCallback) { collected.add(it) }
                            unwrapped.contains("ravok", true) && GokuHdSettings.isSourceEnabled("ravok") ->
                                RavokExtractor().getUrl(unwrapped, referer, subtitleCallback) { collected.add(it) }
                            unwrapped.contains("flixcloud", true) && GokuHdSettings.isSourceEnabled("flixcloud") ->
                                FlixCloudExtractor().getUrl(unwrapped, referer, subtitleCallback) { collected.add(it) }
                            unwrapped.contains("abyss", true) && GokuHdSettings.isSourceEnabled("abyss") ->
                                AbyssPlayerExtractor().getUrl(unwrapped, referer, subtitleCallback) { collected.add(it) }
                            else -> loadExtractor(unwrapped, referer, subtitleCallback) { collected.add(it) }
                        }
                    } catch (_: Exception) {}

                    // Step C: Direct M3U8/MP4 regex fallback from unwrapped embed page
                    if (collected.isEmpty()) {
                        fetchGenericHtml(unwrapped, referer)?.let { embHtml ->
                            val embOrigin = GokuExtractorHelpers.getBaseUrl(unwrapped)
                            for (streamUrl in GokuExtractorHelpers.findDirectStreamUrls(embHtml)) {
                                val isMp4 = streamUrl.contains(".mp4", ignoreCase = true)
                                collected.add(
                                    newExtractorLink(
                                        source = "AnimeDekho",
                                        name = serverRaw,
                                        url = streamUrl,
                                        type = if (isMp4) ExtractorLinkType.VIDEO else ExtractorLinkType.M3U8
                                    ) {
                                        this.referer = "$embOrigin/"
                                        this.quality = GokuHdSettings.getIndexQuality(streamUrl)
                                    }
                                )
                            }
                        }
                    }
                }

                for (link in collected) {
                    if (maxLinks != null && emitted.get() >= maxLinks) break
                    val qVal = listOf(
                        GokuHdSettings.getIndexQuality(serverRaw),
                        GokuHdSettings.getIndexQuality(qualityHint),
                        link.quality
                    ).firstOrNull { it > 0 && it != Qualities.Unknown.value } ?: Qualities.Unknown.value

                    val cleanServer = serverRaw.replace(Regex("[ -]\\d{3,4}p$"), "").trim()
                    val tags = GokuHdSettings.extractReleaseTags(link.name)
                    val serverDisplay = listOfNotNull(cleanServer, tags.takeIf { it.isNotBlank() }).joinToString(" ")
                    val formatted = GokuHdSettings.formatLinkName(
                        source = "AnimeDekho",
                        server = serverDisplay,
                        lang = langHint,
                        qualityLabel = GokuHdSettings.qualityLabelOf(qVal)
                    )
                    if (!GokuHdSettings.shouldKeepLink("$serverRaw $langHint $formatted", qVal)) continue
                    val c = emitted.incrementAndGet()
                    if (maxLinks != null && c > maxLinks) break

                    callback.invoke(
                        newExtractorLink(
                            source = "AnimeDekho",
                            name = formatted,
                            url = link.url,
                            type = link.type
                        ) {
                            this.referer = link.referer.ifBlank { referer }
                            this.quality = qVal
                            this.headers = link.headers
                        }
                    )
                }
            }
        }
        return emitted.get() > 0
    }

    private suspend fun unwrapAnimeDekhoEmbed(embedUrl: String, base: String): String {
        var current = embedUrl
        repeat(3) {
            val host = current.substringAfter("://").substringBefore("/").lowercase()
            if (!host.contains("animedekho") && !isUrlFromOrigin(current, base)) return current
            val html = try {
                app.get(current, referer = "$base/", timeout = GokuHdSettings.timeoutSeconds.toLong()).text
            } catch (_: Exception) {
                return current
            }
            val doc = Jsoup.parse(html, current)
            val nextFrame = doc.selectFirst("iframe[src]")?.attr("abs:src")?.takeIf { it.isNotBlank() }
                ?: doc.selectFirst("iframe[data-litespeed-src]")?.attr("abs:data-litespeed-src")?.takeIf { it.isNotBlank() }
                ?: doc.selectFirst("iframe[data-src]")?.attr("abs:data-src")?.takeIf { it.isNotBlank() }
                ?: return current
            if (nextFrame == current) return current
            current = nextFrame
        }
        return current
    }

    private suspend fun tryResolveAnimeDekhoNeoLinks(
        embedUrl: String,
        base: String,
        serverRaw: String,
        langHint: String?,
        emit: (ExtractorLink) -> Unit
    ): Boolean {
        val host = embedUrl.substringAfter("://").substringBefore("/").lowercase()
        if (!host.contains("animedekho") && !isUrlFromOrigin(embedUrl, base)) return false
        return try {
            val pageText = app.get(embedUrl, referer = "$base/", timeout = GokuHdSettings.timeoutSeconds.toLong()).text
            val fetchPath = Regex("""fetch\(\s*["']([^"']*fetch\.php\?id=[^"']+)["']""")
                .find(pageText)?.groupValues?.getOrNull(1) ?: return false
            val workerBase = Regex("""worker\s*=\s*["']([^"']+\?url=)["']""")
                .find(pageText)?.groupValues?.getOrNull(1) ?: return false

            val fetchUrl = if (fetchPath.startsWith("http", true)) fetchPath else resolveRelativeUrl(base, fetchPath)
            val jsonText = app.get(fetchUrl, referer = embedUrl, timeout = GokuHdSettings.timeoutSeconds.toLong()).text
            val sourcesArr = JSONObject(jsonText).optJSONArray("sources") ?: return false

            var found = false
            for (i in 0 until sourcesArr.length()) {
                val sObj = sourcesArr.optJSONObject(i) ?: continue
                val rawSrcUrl = sObj.optString("url").trim()
                if (rawSrcUrl.isBlank()) continue
                val typeLabel = sObj.optString("type").trim()
                val proxiedUrl = "$workerBase${URLEncoder.encode(rawSrcUrl, "UTF-8")}"
                val isM3u8 = rawSrcUrl.contains(".m3u8", true) || typeLabel.contains("hls", true)
                val qVal = GokuHdSettings.getIndexQuality("${sObj.optString("quality")} $typeLabel $serverRaw")
                val label = listOfNotNull(serverRaw.ifBlank { "NeoCDN" }, typeLabel.takeIf { it.isNotBlank() }).joinToString(" ")
                emit(
                    newExtractorLink(
                        source = "AnimeDekho",
                        name = label,
                        url = proxiedUrl,
                        type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "$base/"
                        this.quality = qVal
                    }
                )
                found = true
            }
            found
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun fetchAnimeDekhoWatch(
        base: String,
        postId: Int,
        epId: Int,
        cookie: String?,
        nonce: String?
    ): JSONObject? {
        return try {
            val headers = mutableMapOf(
                "Content-Type" to "application/json",
                "Referer" to "$base/",
                "Origin" to base
            )
            if (!cookie.isNullOrBlank()) headers["Cookie"] = "dgt_verified=$cookie"
            if (!nonce.isNullOrBlank()) headers["x-wp-nonce"] = nonce

            val text = app.post(
                "$base/wp-json/dgt/v1/watch",
                headers = headers,
                json = mapOf("post_id" to postId, "episode_id" to epId),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            JSONObject(text)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchAnimeDekhoNonce(base: String): String? {
        return try {
            val text = app.get("$base/browse/", timeout = GokuHdSettings.timeoutSeconds.toLong()).text
            Regex("DGT=\\{[^}]*?\"nonce\":\"([a-f0-9]{8,20})\"").find(text)?.groupValues?.getOrNull(1)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun bypassAnimeDekhoGate(base: String, gateUrl: String): String? {
        return try {
            val gateRes = app.get(gateUrl, referer = base, timeout = GokuHdSettings.timeoutSeconds.toLong())
            val gateDoc = Jsoup.parse(gateRes.text)
            val verifyUrl = gateDoc.selectFirst("input[name=shortlink]")?.attr("value")?.takeIf { it.isNotBlank() }
                ?: Regex("""https?://[^"'\s<>]*\?dgt_verify=1[^"'\s<>]*""")
                    .find(gateRes.text)?.value?.replace("&#038;", "&")
                ?: return null
            val postLink = gateDoc.selectFirst("input[name=postlink]")?.attr("value").orEmpty()

            try {
                app.post(
                    "$base/skip/vshort.php",
                    headers = mapOf("Referer" to gateUrl),
                    data = mapOf("postlink" to postLink, "shortlink" to verifyUrl),
                    timeout = GokuHdSettings.timeoutSeconds.toLong()
                )
            } catch (_: Exception) {}

            val issuedAt = Regex("""[?&]i=(\d+)""").find(verifyUrl)?.groupValues?.getOrNull(1)?.toLongOrNull()
            val targets = if (issuedAt != null) longArrayOf(4L, 12L) else longArrayOf(8L)
            for (target in targets) {
                val waitSec = ((issuedAt ?: (System.currentTimeMillis() / 1000L)) + target) - (System.currentTimeMillis() / 1000L)
                if (waitSec > 0) delay(waitSec.coerceAtMost(15L) * 1000L)
                val verifiedRes = app.get(
                    verifyUrl,
                    headers = mapOf(
                        "Referer" to "$base/",
                        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
                    ),
                    allowRedirects = false,
                    timeout = GokuHdSettings.timeoutSeconds.toLong()
                )
                val fromMap = verifiedRes.cookies["dgt_verified"]
                if (!fromMap.isNullOrBlank()) return fromMap
                for (hdr in verifiedRes.headers.values("Set-Cookie")) {
                    val m = Regex("""dgt_verified=([^;]+)""").find(hdr)?.groupValues?.getOrNull(1)
                    if (!m.isNullOrBlank()) return m
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    // =========================================================================
    // BUILT-IN SOURCE 3: ANIMEDUBHINDI RESOLVER (HubCloud & GDFlix)
    // =========================================================================
    private suspend fun findAndResolveAnimeDubHindi(
        combined: CombinedEpisodeData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return false
        val results = searchAnimeDubHindiOnly(query)
        val best = pickBestTitleMatch(results, query, combined) ?: return false

        val base = GokuHdSettings.extractOrigin(best.url) ?: animeDubHindiUrl
        val html = fetchGenericHtml(best.url, "$base/") ?: return false
        val doc = Jsoup.parse(html)

        // Support multi-season download buttons on AnimeDubHindi
        val btnAnchors = doc.select("div.wp-block-button a")
        val chosenBtn = btnAnchors.firstOrNull { a ->
            !combined.isMovie && Regex("""(?i)(?:season|s)\s*0*${combined.season}(?:\D|$)""").containsMatchIn(a.text())
        } ?: btnAnchors.firstOrNull()
        val linksPageUrl = resolveRelativeUrl(base, chosenBtn?.attr("href").orEmpty())

        val linksDoc = if (linksPageUrl.isNotBlank()) {
            fetchGenericHtml(linksPageUrl, best.url)?.let { Jsoup.parse(it) } ?: doc
        } else {
            doc
        }

        val parsed = extractAnimeDubHindiLinks(linksDoc, combined.isMovie)
        val targetLinks = if (combined.isMovie) {
            parsed.movieLinks
        } else {
            parsed.episodes[combined.episode] ?: parsed.movieLinks
        }
        if (targetLinks.isEmpty()) return false
        return emitAnimeDubHindiLinks(targetLinks, subtitleCallback, callback)
    }

    private suspend fun emitAnimeDubHindiLinks(
        links: List<NamedLink>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)

        for (item in links) {
            if (maxLinks != null && emitted.get() >= maxLinks) break
            val collected = mutableListOf<ExtractorLink>()
            try {
                when {
                    item.url.contains("hubcloud", true) -> {
                        if (GokuHdSettings.isSourceEnabled("hubcloud")) {
                            HubCloudExtractor().getUrl(item.url, "$animeDubHindiUrl/", subtitleCallback) { collected.add(it) }
                        }
                    }
                    item.url.contains("gdflix", true) -> {
                        if (GokuHdSettings.isSourceEnabled("gdflix")) {
                            GDFlixExtractor().getUrl(item.url, "$animeDubHindiUrl/", subtitleCallback) { collected.add(it) }
                        }
                    }
                    else -> loadExtractor(item.url, "$animeDubHindiUrl/", subtitleCallback) { collected.add(it) }
                }
            } catch (_: Exception) {}

            for (link in collected) {
                if (maxLinks != null && emitted.get() >= maxLinks) break
                val qVal = listOf(
                    GokuHdSettings.getIndexQuality(item.name),
                    link.quality
                ).firstOrNull { it > 0 && it != Qualities.Unknown.value } ?: Qualities.Unknown.value
                val tags = GokuHdSettings.extractReleaseTags(link.name)
                val serverDisplay = listOfNotNull(item.name.ifBlank { link.name }, tags.takeIf { it.isNotBlank() }).joinToString(" ")
                val formatted = GokuHdSettings.formatLinkName(
                    source = "AnimeDubHindi",
                    server = serverDisplay,
                    lang = "Hindi",
                    qualityLabel = GokuHdSettings.qualityLabelOf(qVal)
                )
                if (!GokuHdSettings.shouldKeepLink("${item.name} $formatted", qVal)) continue
                val c = emitted.incrementAndGet()
                if (maxLinks != null && c > maxLinks) break

                callback.invoke(
                    newExtractorLink(
                        source = "AnimeDubHindi",
                        name = formatted,
                        url = link.url,
                        type = link.type
                    ) {
                        this.referer = link.referer.ifBlank { "$animeDubHindiUrl/" }
                        this.quality = qVal
                        this.headers = link.headers
                    }
                )
            }
        }
        return emitted.get() > 0
    }

    // =========================================================================
    // CUSTOM / OTHER DOMAIN AUTO TITLE-MATCHING STREAM FETCHER
    // =========================================================================
    private suspend fun resolveCustomDomainSource(
        domainSrc: GokuHdSettings.CustomDomainSource,
        combined: CombinedEpisodeData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return false

        val base = GokuHdSettings.normalizeDomainUrl(domainSrc.baseUrl)
        if (base.isBlank()) return false

        if (domainSrc.mode == "TOON_API") {
            val apiBase = if (base.endsWith("/api")) base else "$base/api"
            return findAndResolveToonPlay(
                combined = combined,
                subtitleCallback = subtitleCallback,
                callback = callback,
                sourceLabel = domainSrc.name,
                apiBaseOverride = apiBase,
                originOverride = base
            )
        }

        if (domainSrc.mode == "GOKU_CLONE") {
            val results = searchGokuStyleDomain(base, query)
            val best = pickBestTitleMatch(results, query, combined) ?: return false
            val parsed = parseGokuHDPage(best.url, customDomain = base) ?: return false
            val links = if (combined.isMovie || parsed.isMovie) {
                parsed.allMovieLinks
            } else {
                parsed.episodeMap[combined.episode] ?: parsed.episodeMap[1].orEmpty()
            }
            if (links.isEmpty()) return false
            return resolveGokuLinks(links, subtitleCallback, callback, sourceLabel = domainSrc.name, refererBase = base)
        }

        if (domainSrc.mode == "AUTO") {
            val apiBase = if (base.endsWith("/api")) base else "$base/api"
            val apiMatches = searchToonPlayOnly(query, apiBaseOverride = apiBase, originOverride = base)
            if (apiMatches.isNotEmpty()) {
                val ok = findAndResolveToonPlay(
                    combined = combined,
                    subtitleCallback = subtitleCallback,
                    callback = callback,
                    sourceLabel = domainSrc.name,
                    apiBaseOverride = apiBase,
                    originOverride = base
                )
                if (ok) return true
            }
        }

        val searchCandidates = searchGenericDomain(base, query)
        val bestMatch = pickBestTitleMatch(searchCandidates, query, combined) ?: return false

        val pageHtml = fetchGenericHtml(bestMatch.url, referer = "$base/") ?: return false
        val doc = Jsoup.parse(pageHtml)

        val targetDoc = if (!combined.isMovie) {
            val epPageUrl = findMatchingEpisodeLink(doc, base, combined.season, combined.episode)
            if (epPageUrl != null && !epPageUrl.equals(bestMatch.url, ignoreCase = true)) {
                fetchGenericHtml(epPageUrl, referer = bestMatch.url)?.let { Jsoup.parse(it) } ?: doc
            } else {
                doc
            }
        } else {
            doc
        }

        return extractAndEmitStreamsFromPage(
            doc = targetDoc,
            rawHtml = targetDoc.outerHtml(),
            pageUrl = bestMatch.url,
            baseDomain = base,
            sourceLabel = domainSrc.name,
            episodeNum = if (combined.isMovie) null else combined.episode,
            subtitleCallback = subtitleCallback,
            callback = callback
        )
    }

    private suspend fun fetchGenericHtml(url: String, referer: String): String? {
        return withTimeoutOrNull(timeoutMs()) {
            try {
                VegaNet.fetchWithCf(url, referer = referer)?.text?.takeIf { it.isNotBlank() }
                    ?: app.get(url, headers = mapOf("Referer" to referer), timeout = GokuHdSettings.timeoutSeconds.toLong()).text
            } catch (_: Exception) {
                try {
                    app.get(url, headers = mapOf("Referer" to referer), timeout = GokuHdSettings.timeoutSeconds.toLong()).text
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private suspend fun searchGenericDomain(baseDomain: String, cleanQuery: String): List<SearchResponse> {
        val gokuStyle = searchGokuStyleDomain(baseDomain, cleanQuery)
        if (gokuStyle.isNotEmpty()) return gokuStyle

        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val searchUrls = listOf(
            "$baseDomain/search?q=$encoded",
            "$baseDomain/search?keyword=$encoded",
            "$baseDomain/search/$encoded/"
        )

        for (sUrl in searchUrls) {
            val html = fetchGenericHtml(sUrl, referer = "$baseDomain/") ?: continue
            val doc = Jsoup.parse(html)
            val parsed = doc.select("article, div.post, div.item, div.flw-item, div.result-item, li.item, a:has(img)")
                .mapNotNull { it.toSearchResult(baseDomain) }
                .distinctBy { it.url }
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    private fun findMatchingEpisodeLink(doc: Document, baseDomain: String, season: Int, episode: Int): String? {
        val epPad = episode.toString().padStart(2, '0')
        val sPad = season.toString().padStart(2, '0')
        val patterns = listOf(
            Regex("""(?i)\bs0*$season\s*e0*$episode\b"""),
            Regex("""(?i)\b${season}x0*$episode\b"""),
            Regex("""(?i)\bep(?:isode)?\.?\s*0*$episode\b"""),
            Regex("""(?i)-s0*${sPad}e0*${epPad}(?:[^0-9]|$)"""),
            Regex("""(?i)-episode-0*$episode(?:[^0-9]|$)""")
        )

        for (a in doc.select("a[href]")) {
            val href = resolveRelativeUrl(baseDomain, a.attr("href"))
            if (href.isBlank() || href.startsWith("javascript", true)) continue
            if (GokuHDSources.isServerLink(href)) continue
            val text = "${a.text()} ${a.attr("title")} $href"
            if (patterns.any { it.containsMatchIn(text) }) return href
        }
        return null
    }

    private suspend fun extractAndEmitStreamsFromPage(
        doc: Document,
        rawHtml: String,
        pageUrl: String,
        baseDomain: String,
        sourceLabel: String,
        episodeNum: Int?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)

        val gokuStyleLinks = mutableListOf<EpisodeLink>()
        doc.select("a[href], button[onclick]").forEach { el ->
            val link = el.attr("href").takeIf { it.isNotBlank() }
                ?: Regex("""openInNewTab\(['"]([^'"]+)['"]\)""").find(el.attr("onclick"))?.groupValues?.get(1).orEmpty()
            if (link.startsWith("http") && GokuHDSources.isServerLink(link)) {
                gokuStyleLinks.add(EpisodeLink(link, episodeNum))
            }
        }
        if (gokuStyleLinks.isNotEmpty()) {
            val ok = resolveGokuLinks(
                sources = gokuStyleLinks.distinctBy { it.source },
                subtitleCallback = subtitleCallback,
                callback = callback,
                sourceLabel = sourceLabel,
                refererBase = baseDomain
            )
            if (ok) emitted.incrementAndGet()
        }

        val embedUrls = linkedSetOf<String>()
        doc.select("iframe[src], iframe[data-src], iframe[data-lazy-src]").forEach { el ->
            val src = el.attr("data-src").ifBlank { el.attr("data-lazy-src").ifBlank { el.attr("src") } }
            val resolved = resolveRelativeUrl(baseDomain, src)
            if (resolved.startsWith("http")) embedUrls.add(resolved)
        }
        doc.select("[data-embed], [data-video], [data-url], [data-player]").forEach { el ->
            val src = el.attr("data-embed")
                .ifBlank { el.attr("data-video") }
                .ifBlank { el.attr("data-url") }
                .ifBlank { el.attr("data-player") }
            val resolved = resolveRelativeUrl(baseDomain, src)
            if (resolved.startsWith("http")) embedUrls.add(resolved)
        }

        for ((idx, embedUrl) in embedUrls.withIndex()) {
            if (maxLinks != null && emitted.get() >= maxLinks) break
            val collected = mutableListOf<ExtractorLink>()
            try {
                when {
                    embedUrl.contains("hubcloud", true) && GokuHdSettings.isSourceEnabled("hubcloud") ->
                        HubCloudExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("gdflix", true) && GokuHdSettings.isSourceEnabled("gdflix") ->
                        GDFlixExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("ravok", true) && GokuHdSettings.isSourceEnabled("ravok") ->
                        RavokExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("flixcloud", true) && GokuHdSettings.isSourceEnabled("flixcloud") ->
                        FlixCloudExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                    embedUrl.contains("abyss", true) && GokuHdSettings.isSourceEnabled("abyss") ->
                        AbyssPlayerExtractor().getUrl(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                    else ->
                        loadExtractor(embedUrl, pageUrl, subtitleCallback) { collected.add(it) }
                }
            } catch (_: Exception) {}

            for (link in collected) {
                if (maxLinks != null && emitted.get() >= maxLinks) break
                val qLabel = GokuHdSettings.qualityLabelOf(link.quality)
                val formatted = GokuHdSettings.formatLinkName(
                    source = sourceLabel,
                    server = link.name.ifBlank { "Server ${idx + 1}" },
                    lang = null,
                    qualityLabel = qLabel
                )
                if (!GokuHdSettings.shouldKeepLink("${link.name} $formatted", link.quality)) continue
                val c = emitted.incrementAndGet()
                if (maxLinks != null && c > maxLinks) break

                callback.invoke(
                    newExtractorLink(
                        source = sourceLabel,
                        name = formatted,
                        url = link.url,
                        type = link.type
                    ) {
                        this.referer = link.referer.ifBlank { pageUrl }
                        this.quality = link.quality
                        this.headers = link.headers
                    }
                )
            }
        }

        val directStreams = linkedSetOf<String>()
        doc.select("video source[src], video[src]").forEach { el ->
            val resolved = resolveRelativeUrl(baseDomain, el.attr("src"))
            if (resolved.startsWith("http")) directStreams.add(resolved)
        }
        Regex("""https?://[^\s"'<>\\]+\.(?:m3u8|mp4)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
            .findAll(rawHtml)
            .forEach { directStreams.add(it.value.replace("\\/", "/")) }

        for ((idx, streamUrl) in directStreams.withIndex()) {
            if (maxLinks != null && emitted.get() >= maxLinks) break
            val isHls = streamUrl.contains(".m3u8", ignoreCase = true)
            val qualityVal = VegaNet.qualityOf(streamUrl)
            val qLabel = GokuHdSettings.qualityLabelOf(qualityVal)
            val formatted = GokuHdSettings.formatLinkName(
                source = sourceLabel,
                server = if (isHls) "Direct HLS ${idx + 1}" else "Direct MP4 ${idx + 1}",
                lang = null,
                qualityLabel = qLabel
            )
            if (!GokuHdSettings.shouldKeepLink(formatted, qualityVal)) continue
            val c = emitted.incrementAndGet()
            if (maxLinks != null && c > maxLinks) break

            callback.invoke(
                newExtractorLink(
                    source = sourceLabel,
                    name = formatted,
                    url = streamUrl,
                    type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = pageUrl
                    this.quality = qualityVal
                }
            )
        }

        return emitted.get() > 0
    }

    // =========================================================================
    // GOKUHD & TOONPLAY CORE RESOLVERS
    // =========================================================================
    private suspend fun findMatchingGokuLinks(combined: CombinedEpisodeData): List<EpisodeLink> {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return emptyList()

        val searchResults = searchGokuHDOnly(query)
        if (searchResults.isEmpty()) return emptyList()

        val bestMatch = pickBestTitleMatch(searchResults, query, combined) ?: searchResults.first()
        val parsed = parseGokuHDPage(bestMatch.url) ?: return emptyList()
        return if (combined.isMovie || parsed.isMovie) {
            parsed.allMovieLinks
        } else {
            parsed.episodeMap[combined.episode] ?: parsed.episodeMap[1].orEmpty()
        }
    }

    private suspend fun findAndResolveToonPlay(
        combined: CombinedEpisodeData,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        sourceLabel: String = "ToonPlay",
        apiBaseOverride: String = infoApiBase,
        originOverride: String = toonPlayMainUrl
    ): Boolean {
        val query = cleanTitleForMatch(combined.title)
        if (query.isBlank()) return false

        val searchResults = searchToonPlayOnly(query, apiBaseOverride, originOverride)
        if (searchResults.isEmpty()) return false

        val bestMatch = pickBestTitleMatch(searchResults, query, combined) ?: searchResults.first()

        val slugId = bestMatch.url.substringAfter("/watch/").substringBefore("?").trim('/')
        if (slugId.isBlank()) return false

        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
        var targetEpUrl: String? = null

        try {
            val res = app.get(
                "$apiBaseOverride/info?id=$slugId",
                headers = toonApiHeaders(originOverride),
                timeout = GokuHdSettings.timeoutSeconds.toLong()
            ).text
            val root = JSONObject(res)
            val anime = root.optJSONObject("anime") ?: root.optJSONObject("data")
            val seasonsList = anime?.optJSONArray("seasonsList")

            if (seasonsList != null && seasonsList.length() > 0) {
                for (sIdx in 0 until seasonsList.length()) {
                    val sObj = seasonsList.optJSONObject(sIdx) ?: continue
                    val sNum = sObj.optString("season").toIntOrNull() ?: (sIdx + 1)
                    if (!combined.isMovie && sNum != combined.season) continue

                    val epsArr = sObj.optJSONArray("episodes") ?: continue
                    for (eIdx in 0 until epsArr.length()) {
                        val epObj = epsArr.optJSONObject(eIdx) ?: continue
                        val eNum = epObj.optInt("number", eIdx + 1)
                        if (combined.isMovie || eNum == combined.episode) {
                            val epId = epObj.optString("id").trim('/')
                            targetEpUrl = when {
                                epId.startsWith("http") -> epId
                                epId.isNotBlank() -> "$animesaltUrl/$epId/"
                                else -> "$animesaltUrl/episode/$cleanSlug-${combined.season}x${combined.episode}/"
                            }
                            break
                        }
                    }
                    if (targetEpUrl != null) break
                }
            }
        } catch (_: Exception) {}

        val finalUrl = targetEpUrl ?: if (combined.isMovie) {
            "$animesaltUrl/movies/$cleanSlug/"
        } else {
            "$animesaltUrl/episode/$cleanSlug-${combined.season}x${combined.episode}/"
        }

        val apiBases = if (apiBaseOverride == infoApiBase) extractApiBases else listOf(apiBaseOverride)
        return resolveToonPlayFromUrl(
            episodeUrl = finalUrl,
            slugId = slugId,
            subtitleCallback = subtitleCallback,
            callback = callback,
            sourceLabel = sourceLabel,
            extractBasesOverride = apiBases,
            originOverride = originOverride
        )
    }

    private suspend fun resolveGokuLinks(
        sources: List<EpisodeLink>,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        sourceLabel: String = "GokuHD",
        refererBase: String = mainUrl
    ): Boolean {
        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)

        sources.amap { sourceObj ->
            if (maxLinks != null && emitted.get() >= maxLinks) return@amap
            val servers = GokuHDSources.resolve(sourceObj.source, sourceObj.episode)
            for (server in servers) {
                if (maxLinks != null && emitted.get() >= maxLinks) break

                // Route host URLs through our upgraded extractors so players always get real streams
                val isHostPage = server.url.contains("hubcloud", true) ||
                    server.url.contains("gdflix", true) ||
                    server.url.contains("ravok", true) ||
                    server.url.contains("flixcloud", true) ||
                    server.url.contains("abyss", true)

                if (isHostPage) {
                    val collected = mutableListOf<ExtractorLink>()
                    try {
                        when {
                            server.url.contains("hubcloud", true) && GokuHdSettings.isSourceEnabled("hubcloud") ->
                                HubCloudExtractor().getUrl(server.url, refererBase, subtitleCallback) { collected.add(it) }
                            server.url.contains("gdflix", true) && GokuHdSettings.isSourceEnabled("gdflix") ->
                                GDFlixExtractor().getUrl(server.url, refererBase, subtitleCallback) { collected.add(it) }
                            server.url.contains("ravok", true) && GokuHdSettings.isSourceEnabled("ravok") ->
                                RavokExtractor().getUrl(server.url, refererBase, subtitleCallback) { collected.add(it) }
                            server.url.contains("flixcloud", true) && GokuHdSettings.isSourceEnabled("flixcloud") ->
                                FlixCloudExtractor().getUrl(server.url, refererBase, subtitleCallback) { collected.add(it) }
                            server.url.contains("abyss", true) && GokuHdSettings.isSourceEnabled("abyss") ->
                                AbyssPlayerExtractor().getUrl(server.url, refererBase, subtitleCallback) { collected.add(it) }
                        }
                    } catch (_: Exception) {}

                    for (link in collected) {
                        if (maxLinks != null && emitted.get() >= maxLinks) break
                        val qVal = listOf(link.quality, VegaNet.qualityOf(server.name))
                            .firstOrNull { it > 0 && it != Qualities.Unknown.value } ?: Qualities.Unknown.value
                        val formatted = GokuHdSettings.formatLinkName(
                            source = sourceLabel,
                            server = link.name.ifBlank { server.name },
                            lang = null,
                            qualityLabel = GokuHdSettings.qualityLabelOf(qVal)
                        )
                        if (!GokuHdSettings.shouldKeepLink("${server.name} ${link.name} $formatted", qVal)) continue
                        val count = emitted.incrementAndGet()
                        if (maxLinks != null && count > maxLinks) break

                        callback.invoke(
                            newExtractorLink(
                                source = sourceLabel,
                                name = formatted,
                                url = link.url,
                                type = link.type
                            ) {
                                this.quality = qVal
                                this.headers = link.headers
                                this.referer = link.referer.ifBlank { refererBase }
                            }
                        )
                    }
                    continue
                }

                val qualityVal = listOf(
                    VegaNet.qualityOf(server.name),
                    GokuHdSettings.getIndexQuality(server.name)
                ).firstOrNull { it > 0 && it != Qualities.Unknown.value } ?: Qualities.Unknown.value
                val qualityLabel = GokuHdSettings.qualityLabelOf(qualityVal)
                val formattedName = GokuHdSettings.formatLinkName(
                    source = sourceLabel,
                    server = server.name,
                    lang = null,
                    qualityLabel = qualityLabel
                )

                if (!GokuHdSettings.shouldKeepLink("${server.name} $formattedName", qualityVal)) continue

                val count = emitted.incrementAndGet()
                if (maxLinks != null && count > maxLinks) break

                val isM3u8 = server.url.contains(".m3u8", ignoreCase = true)
                callback.invoke(
                    newExtractorLink(
                        source = sourceLabel,
                        name = formattedName,
                        url = GokuExtractorHelpers.encodeFileUrl(server.url),
                        type = when {
                            isM3u8 -> ExtractorLinkType.M3U8
                            server.url.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
                            else -> ExtractorLinkType.VIDEO
                        }
                    ) {
                        this.quality = qualityVal
                        this.headers = server.headers
                        this.referer = refererBase
                    }
                )
            }
        }
        return emitted.get() > 0
    }

    private suspend fun resolveToonPlayFromUrl(
        episodeUrl: String,
        slugId: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        sourceLabel: String = "ToonPlay",
        extractBasesOverride: List<String> = extractApiBases,
        originOverride: String = toonPlayMainUrl
    ): Boolean {
        val candidateEpisodeUrls = mutableListOf(episodeUrl)
        if (!episodeUrl.contains("animesalt.cx", ignoreCase = true) && episodeUrl.contains("animesalt.", ignoreCase = true)) {
            candidateEpisodeUrls.add(replaceUrlOrigin(episodeUrl, "https://animesalt.cx"))
        }
        val cleanSlug = slugId.removePrefix("series-").removePrefix("movies-").removePrefix("movie-")
        if (episodeUrl.contains("/movies/") && cleanSlug.isNotBlank()) {
            candidateEpisodeUrls.add("$animesaltUrl/episode/$cleanSlug-1x1/")
            candidateEpisodeUrls.add("https://animesalt.cx/episode/$cleanSlug-1x1/")
        }

        val serverPlayers = mutableListOf<Pair<String, String>>()

        for (epUrl in candidateEpisodeUrls.distinct()) {
            val encodedUrl = URLEncoder.encode(epUrl, "UTF-8")
            for (apiBase in extractBasesOverride) {
                try {
                    val res = app.get(
                        "$apiBase/extract?url=$encodedUrl",
                        headers = toonApiHeaders(originOverride),
                        timeout = GokuHdSettings.timeoutSeconds.toLong()
                    ).text
                    val root = JSONObject(res)
                    val dataObj = root.optJSONObject("data") ?: continue

                    val watchServers = dataObj.optJSONArray("watchServers")
                    if (watchServers != null) {
                        for (i in 0 until watchServers.length()) {
                            val srv = watchServers.optJSONObject(i) ?: continue
                            val sName = srv.optString("name", "Server ${i + 1}")
                            val sUrl = srv.optString("url").trim()
                            if (sUrl.isNotBlank()) serverPlayers.add(sName to sUrl)
                        }
                    }

                    val playerUrls = dataObj.optJSONArray("videoPlayerUrls")
                    if (playerUrls != null) {
                        for (i in 0 until playerUrls.length()) {
                            val pUrl = playerUrls.optString(i).trim()
                            if (pUrl.isNotBlank()) serverPlayers.add("Server ${i + 1}" to pUrl)
                        }
                    }

                    val singleUrl = dataObj.optString("videoPlayerUrl").trim()
                    if (singleUrl.isNotBlank()) serverPlayers.add("Primary" to singleUrl)
                } catch (_: Exception) {}
            }
            if (serverPlayers.isNotEmpty()) break
        }

        val distinctPlayers = serverPlayers.distinctBy { it.second }
        if (distinctPlayers.isEmpty()) return false

        val maxLinks = GokuHdSettings.maxLinksPerSourceInt()
        val emitted = AtomicInteger(0)

        for ((serverName, playerUrl) in distinctPlayers) {
            if (maxLinks != null && emitted.get() >= maxLinks) break

            if (playerUrl.contains("data=")) {
                try {
                    var decodedUrl = URLDecoder.decode(playerUrl, "UTF-8")
                    if (decodedUrl.contains("%3D") || decodedUrl.contains("%2F")) {
                        decodedUrl = URLDecoder.decode(decodedUrl, "UTF-8")
                    }
                    val rawBase64 = decodedUrl.substringAfter("data=").substringBefore("&").replace(" ", "+")
                    val jsonStr = String(Base64.decode(rawBase64, Base64.DEFAULT))
                    val jsonArray = JSONArray(jsonStr)

                    for (i in 0 until jsonArray.length()) {
                        if (maxLinks != null && emitted.get() >= maxLinks) break
                        val obj = jsonArray.optJSONObject(i) ?: continue
                        val langName = obj.optString("language", "Multi")
                        val innerLink = obj.optString("link").replace("\\/", "/").trim()
                        if (innerLink.isNotBlank()) {
                            val collected = mutableListOf<ExtractorLink>()
                            if (innerLink.contains("flixcloud", true)) {
                                if (GokuHdSettings.isSourceEnabled("flixcloud")) {
                                    FlixCloudExtractor().getUrl(innerLink, "https://animesalt.streamindia.co.in/", subtitleCallback) { link ->
                                        collected.add(link)
                                    }
                                }
                            } else {
                                if (GokuHdSettings.isSourceEnabled("abyss")) {
                                    AbyssPlayerExtractor().getUrl(innerLink, "https://animesalt.streamindia.co.in/", subtitleCallback) { link ->
                                        collected.add(link)
                                    }
                                }
                            }
                            for (link in collected) {
                                if (maxLinks != null && emitted.get() >= maxLinks) break
                                val qLabel = GokuHdSettings.qualityLabelOf(link.quality)
                                val formattedName = GokuHdSettings.formatLinkName(
                                    source = sourceLabel,
                                    server = serverName,
                                    lang = langName,
                                    qualityLabel = qLabel
                                )
                                if (!GokuHdSettings.shouldKeepLink("$langName $serverName $formattedName", link.quality)) continue

                                val count = emitted.incrementAndGet()
                                if (maxLinks != null && count > maxLinks) break

                                callback.invoke(
                                    newExtractorLink(
                                        source = sourceLabel,
                                        name = formattedName,
                                        url = link.url,
                                        type = link.type
                                    ) {
                                        this.referer = link.referer
                                        this.quality = link.quality
                                        this.headers = link.headers
                                    }
                                )
                            }
                        }
                    }
                } catch (_: Exception) {}
            } else {
                val collected = mutableListOf<ExtractorLink>()
                when {
                    playerUrl.contains("ravok", true) -> {
                        if (GokuHdSettings.isSourceEnabled("ravok")) {
                            RavokExtractor().getUrl(playerUrl, "$originOverride/", subtitleCallback) { link ->
                                collected.add(link)
                            }
                        }
                    }
                    playerUrl.contains("flixcloud", true) -> {
                        if (GokuHdSettings.isSourceEnabled("flixcloud")) {
                            FlixCloudExtractor().getUrl(playerUrl, "$originOverride/", subtitleCallback) { link ->
                                collected.add(link)
                            }
                        }
                    }
                    playerUrl.contains("abyss", true) -> {
                        if (GokuHdSettings.isSourceEnabled("abyss")) {
                            AbyssPlayerExtractor().getUrl(playerUrl, "$originOverride/", subtitleCallback) { link ->
                                collected.add(link)
                            }
                        }
                    }
                    else -> {
                        loadExtractor(playerUrl, "$originOverride/", subtitleCallback) { link ->
                            collected.add(link)
                        }
                    }
                }

                for (link in collected) {
                    if (maxLinks != null && emitted.get() >= maxLinks) break
                    val qLabel = GokuHdSettings.qualityLabelOf(link.quality)
                    val formattedName = GokuHdSettings.formatLinkName(
                        source = sourceLabel,
                        server = "${link.name} ($serverName)",
                        lang = null,
                        qualityLabel = qLabel
                    )
                    if (!GokuHdSettings.shouldKeepLink("${link.name} $serverName $formattedName", link.quality)) continue

                    val count = emitted.incrementAndGet()
                    if (maxLinks != null && count > maxLinks) break

                    callback.invoke(
                        newExtractorLink(
                            source = sourceLabel,
                            name = formattedName,
                            url = link.url,
                            type = link.type
                        ) {
                            this.referer = link.referer
                            this.quality = link.quality
                            this.headers = link.headers
                        }
                    )
                }
            }
        }

        return emitted.get() > 0
    }

    data class EpisodeLink(
        val source: String,
        val episode: Int? = null
    )

    data class NamedLink(
        val name: String = "",
        val url: String = ""
    )

    data class CombinedEpisodeData(
        val title: String = "",
        val season: Int = 1,
        val episode: Int = 1,
        val isMovie: Boolean = false,
        val gokuLinks: List<EpisodeLink> = emptyList(),
        val toonEpisodeUrl: String? = null,
        val toonSlugId: String = "",
        val saltEpisodeUrl: String? = null,
        val dekhoPageUrl: String? = null,
        val dekhoPostId: Int? = null,
        val dekhoEpId: Int? = null,
        val dubHindiLinks: List<NamedLink> = emptyList()
    )
}
