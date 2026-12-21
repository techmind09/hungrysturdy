package com.hungrysturdy

import android.net.Uri
import android.util.Base64
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64 as JavaBase64
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class HindiDramaProvider : MainAPI() {
    override var mainUrl = "https://hindidrama.net"
    override var name = "HindiDrama"
    var iconUrl: String? =
        "https://raw.githubusercontent.com/techmind09/hungrysturdy/refs/heads/main/246481509.png"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Anime,
        TvType.Movie
    )

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9,hi;q=0.8"
    )

    // DashReels configs (Free + VIP Refresh/Bearer Token support)
    private val dashReelsUrl = "https://dashreels.com"
    private val dashApiBase = "https://lb.dashtoon.ai/reels/api"
    private val dashFirebaseApiKey = "AIzaSyB_2aDH3U9GS2J9CDahwqGPSZkTF59mzNc"
    private val dashSessionId = UUID.randomUUID().toString()
    private val dashOriginHeaders = mapOf(
        "Referer" to "$dashReelsUrl/",
        "Origin" to dashReelsUrl
    )
    private var dashCachedToken: String? = null
    private var dashCachedForRefreshToken: String? = null
    private var dashTokenExpiryMillis: Long = 0L

    // KatDrama Category & Parser configs
    private val katMainUrl = "https://katdrama.org"
    private val katCfKiller = CloudflareKiller()
    private val katCookieHeader =
        "_ga=GA1.1.878454062.1794569904; pp_main_566600af372321e7774c451466cdc753=1; vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724; pp_sub_566600af372321e7774c451466cdc753=2; _ga_99XT71GGK6=GS2.1.s1794569904\$o1\$g1\$t1794569925\$j39\$l0\$h0; xla=s4t"
    private val katHeaders = mapOf(
        "Cookie" to katCookieHeader,
        "User-Agent" to "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Referer" to "$katMainUrl/"
    )

    // PlayDramaFlix Category & Server configs
    private val playDramaMainUrl = "https://www.playdramaflix.com"
    private val playDramaUserAgent =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val playDramaHeaders = mapOf(
        "User-Agent" to playDramaUserAgent,
        "Referer" to "$playDramaMainUrl/"
    )

    // TMDB & Scraper configs
    private val tmdbBase = "https://api.themoviedb.org/3"
    private val tmdbApiKey = "e76d52f346700d0edf06fb2e938f98ad"
    private val scraperBaseUrl = "https://scraper.flix.quest"

    // India4Movies config
    private val india4MoviesUrl = "https://go4.india4movies.click"

    // XCloud configs
    private val xcloudReferer = "https://xcloud.tattoo/"
    private val xcloudStreamReferer = "https://stream.xcloud1.lol/"

    // OlaMovies & Sflix configs
    private val olaMainUrl = "https://v6.olamovies.mov"
    private val olaDriveBaseUrl = "https://drive.olamovies.download"
    private val sflixUrl = "https://sflix.film"
    private val sflixPlayerUrl = "https://mzfi.me"
    private val sflixDomains = listOf(
        "https://sflix.film",
        "https://h5-api.aoneroom.com",
        "https://movie-box.co",
        "https://123moviesfree.club"
    )

    private val mapper = jacksonObjectMapper()
    private val random = SecureRandom()
    private val deviceId: String = generateDeviceId()

    private val sflixCookies =
        "sflix_i18n_lang=en; _ga=GA1.1.622965780.1794742147; " +
            "sflix_token=%22eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1aWQiOjE5NjY4NTU1NTcyNzgwNjIyNzYsImF0cCI6MywiZXh0IjoiMTc5NDc0MjE0NyIsImV4cCI6MTgwMjUxODE0NywiaWF0IjoxNzk0NzQxODQ3fQ.8aOIckQOSKyISQdl85SAJvuMlhXfWodHmcPOIvlg0pM%22; " +
            "vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; " +
            "dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724"

    private val modernUserAgent =
        "com.community.mbox.in/50020130 (Linux; U; Android 14; en_IN; Pixel 8; Build/UD1A.230803.041; Cronet/145.0.7582.0)"

    private val modernClientInfo =
        "{\"package_name\":\"com.community.mbox.in\",\"version_name\":\"4.0.03.0920.03\",\"version_code\":50020130," +
            "\"os\":\"android\",\"os_version\":\"14\",\"device_id\":\"$deviceId\",\"install_store\":\"official\"," +
            "\"gaid\":\"1b2212c1-dadf-43c3-a0c8-bd6ce48ae22d\",\"brand\":\"Google\",\"model\":\"Pixel 8\"," +
            "\"system_language\":\"en\",\"net\":\"NETWORK_WIFI\",\"region\":\"IN\",\"timezone\":\"Asia/Calcutta\",\"sp_code\":\"\"}"

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest Added",
        "$mainUrl/trending" to "Trending",
        "$mainUrl/Korean" to "Korean Drama",
        "$mainUrl/Chinese" to "Chinese Drama",
        "$mainUrl/Japanese" to "Japanese Drama",
        "$mainUrl/Indian" to "Indian Drama",
        "$katMainUrl/category/movies" to "Movies",
        "$katMainUrl/category/thai-drama-hindi-dubbed" to "Thai Drama",
        "$katMainUrl/category/turkish-drama-hindi-dubbed" to "Turkish Drama",
        "$katMainUrl/category/colombian-drama" to "Colombian Drama",
        "$katMainUrl/category/philippines-drama" to "Philippines Drama",
        "$playDramaMainUrl/shorts-drama" to "Shorts Drama",
        "$playDramaMainUrl/series?lang=Hindi" to "PlayDrama - Hindi Dubbed",
        "$playDramaMainUrl/series?lang=Bangla" to "PlayDrama - Bangla Dubbed",
        "dashreels://popular" to "DashReels - Popular",
        "dashreels://top" to "DashReels - Top Rank",
        "dashreels://new" to "DashReels - New",
        "dashreels://indian" to "DashReels - Indian",
        "dashreels://dubbed" to "DashReels - Dubbed"
    )

    // ---------------------------------------------------------
    // DASHREELS HELPERS & PARSERS (WITH VIP TOKEN SUPPORT)
    // ---------------------------------------------------------

    private fun hasDashCustomAccount(): Boolean {
        val r = getKey<String>(DashReelsSettingsKeys.KEY_REFRESH_TOKEN).orEmpty().trim()
        val b = getKey<String>(DashReelsSettingsKeys.KEY_BEARER_TOKEN).orEmpty().trim()
        return r.isNotEmpty() || b.isNotEmpty()
    }

    private suspend fun getDashAuthToken(): String {
        val now = System.currentTimeMillis()
        val savedRefresh = getKey<String>(DashReelsSettingsKeys.KEY_REFRESH_TOKEN).orEmpty().trim()
        val savedBearer = getKey<String>(DashReelsSettingsKeys.KEY_BEARER_TOKEN).orEmpty()
            .removePrefix("Bearer ").trim()

        if (savedRefresh.isNotEmpty()) {
            if (!dashCachedToken.isNullOrBlank() &&
                dashCachedForRefreshToken == savedRefresh &&
                now < dashTokenExpiryMillis - 60_000L
            ) {
                return dashCachedToken!!
            }

            try {
                val url = "https://securetoken.googleapis.com/v1/token?key=$dashFirebaseApiKey"
                val body = "grant_type=refresh_token&refresh_token=$savedRefresh"
                    .toRequestBody("application/x-www-form-urlencoded".toMediaType())

                val res = app.post(
                    url = url,
                    requestBody = body,
                    headers = dashOriginHeaders
                ).text

                val json = JSONObject(res)
                val newIdToken = json.optString("id_token")
                val expiresInSec = json.optString("expires_in", "3600").toLongOrNull() ?: 3600L
                if (newIdToken.isNotBlank()) {
                    dashCachedToken = newIdToken
                    dashCachedForRefreshToken = savedRefresh
                    dashTokenExpiryMillis = now + (expiresInSec * 1000L)
                    return newIdToken
                }
            } catch (_: Exception) {
            }
        }

        if (savedBearer.isNotEmpty()) {
            return savedBearer
        }

        if (!dashCachedToken.isNullOrBlank() &&
            dashCachedForRefreshToken == null &&
            now < dashTokenExpiryMillis - 60_000L
        ) {
            return dashCachedToken!!
        }

        val url = "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$dashFirebaseApiKey"
        val body = """{"returnSecureToken":true}""".toRequestBody("application/json; charset=utf-8".toMediaType())

        val res = app.post(
            url = url,
            requestBody = body,
            headers = dashOriginHeaders
        ).text

        val json = JSONObject(res)
        val idToken = json.optString("idToken")
        val expiresInSec = json.optString("expiresIn", "3600").toLongOrNull() ?: 3600L

        if (idToken.isNotBlank()) {
            dashCachedToken = idToken
            dashCachedForRefreshToken = null
            dashTokenExpiryMillis = now + (expiresInSec * 1000L)
        }
        return idToken
    }

    private suspend fun getDashApiHeaders(): Map<String, String> {
        val token = runCatching { getDashAuthToken() }.getOrDefault("")
        return buildMap {
            put("x-tenant", "reels")
            put("device-properties", "Country:IN, Version:1.2.72")
            put("x-session-id", dashSessionId)
            put("Origin", dashReelsUrl)
            put("Referer", "$dashReelsUrl/")
            if (token.isNotBlank()) {
                put("Authorization", "Bearer $token")
            }
        }
    }

    private fun extractDashPoster(showObj: JSONObject?): String? {
        if (showObj == null) return null

        val metaArr = showObj.optJSONArray("metadata")
        if (metaArr != null) {
            val priorityTypes = listOf("THUMBNAIL_4X5", "THUMBNAIL_5X8", "THUMBNAIL_2X1_2", "THUMBNAIL_24X7")
            for (pType in priorityTypes) {
                for (i in 0 until metaArr.length()) {
                    val m = metaArr.optJSONObject(i) ?: continue
                    if (m.optString("type").equals(pType, ignoreCase = true)) {
                        val v = m.optString("value")
                        if (v.startsWith("http")) return v
                    }
                }
            }
        }

        val fallbackKeys = listOf("posterUrl", "thumbnailUrl", "portraitThumbnailUrl", "portraitSrc", "bannerUrl")
        for (k in fallbackKeys) {
            val raw = showObj.optString(k)
            if (raw.startsWith("http")) return raw
        }
        return null
    }

    private fun extractDashTotalEpisodes(showObj: JSONObject): Int {
        val direct = showObj.optInt("totalEpisodes", 0).takeIf { it > 0 }
            ?: showObj.optInt("episodeCount", 0).takeIf { it > 0 }
        if (direct != null) return direct

        val metaArr = showObj.optJSONArray("metadata")
        if (metaArr != null) {
            for (i in 0 until metaArr.length()) {
                val m = metaArr.optJSONObject(i) ?: continue
                if (m.optString("type") == "VIDEO_THUMBNAIL_9X16") {
                    val seqStr = m.optString("sequence")
                    if (seqStr.startsWith("[")) {
                        runCatching {
                            val arr = JSONArray(seqStr)
                            if (arr.length() > 0) return arr.length()
                        }
                    }
                }
            }
        }
        return showObj.optJSONArray("reels")?.length()?.takeIf { it > 0 } ?: 1
    }

    private fun JSONObject.toDashSearchResponse(): SearchResponse? {
        val id = optString("id").ifBlank { optString("showId") }
        if (id.isBlank()) return null

        val title = optString("name").ifBlank { optString("title") }
        if (title.isBlank()) return null

        val poster = extractDashPoster(this)
        return newTvSeriesSearchResponse(title, "$dashReelsUrl/series/$id", TvType.TvSeries) {
            this.posterUrl = poster
            this.posterHeaders = dashOriginHeaders
        }
    }

    private suspend fun getDashReelsMainPage(tabId: String, sectionName: String): HomePageResponse {
        val items = mutableListOf<SearchResponse>()
        val seenIds = mutableSetOf<String>()
        val cleanTabName = sectionName.removePrefix("DashReels - ").trim()

        runCatching {
            val res = app.get(
                url = "$dashApiBase/v2/home?loadAllTabs=true&invalidateCache=false",
                headers = getDashApiHeaders()
            ).text

            val root = JSONObject(res)

            val showsMap = mutableMapOf<String, JSONObject>()
            val showsArr = root.optJSONArray("shows") ?: JSONArray()
            for (i in 0 until showsArr.length()) {
                val sObj = showsArr.optJSONObject(i) ?: continue
                val sId = sObj.optString("id")
                if (sId.isNotBlank()) showsMap[sId] = sObj
            }

            val tabs = root.optJSONArray("tabs") ?: JSONArray()
            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i) ?: continue
                val id = tab.optString("id")
                val nameStr = tab.optString("displayName")

                if (!id.equals(tabId, ignoreCase = true) && !nameStr.equals(cleanTabName, ignoreCase = true)) {
                    continue
                }

                val sections = tab.optJSONArray("sections") ?: JSONArray()
                for (s in 0 until sections.length()) {
                    val sec = sections.optJSONObject(s) ?: continue
                    val entityIds = sec.optJSONArray("entityIds") ?: continue

                    for (e in 0 until entityIds.length()) {
                        val showId = entityIds.optString(e)
                        if (showId.isBlank() || !seenIds.add(showId)) continue

                        showsMap[showId]?.toDashSearchResponse()?.let { items.add(it) }
                    }
                }

                if (items.isEmpty()) {
                    val slides = tab.optJSONObject("hero")?.optJSONArray("slides")
                    if (slides != null) {
                        for (s in 0 until slides.length()) {
                            val slide = slides.optJSONObject(s) ?: continue
                            val showId = slide.optString("id").takeIf { it.isNotBlank() } ?: continue
                            if (!seenIds.add(showId)) continue
                            slide.toDashSearchResponse()?.let { items.add(it) }
                        }
                    }
                    val grids = tab.optJSONArray("grids")
                    if (grids != null) {
                        for (g in 0 until grids.length()) {
                            val cards = grids.optJSONObject(g)?.optJSONArray("cards") ?: continue
                            for (c in 0 until cards.length()) {
                                val card = cards.optJSONObject(c) ?: continue
                                val showId = card.optString("id").takeIf { it.isNotBlank() } ?: continue
                                if (!seenIds.add(showId)) continue
                                card.toDashSearchResponse()?.let { items.add(it) }
                            }
                        }
                    }
                }
            }
        }

        if (items.isEmpty()) {
            runCatching {
                val doc = app.get("$dashReelsUrl/?tab=$tabId").document
                items.addAll(parseDashShowsFromNextFlight(doc))
            }
        }

        return newHomePageResponse(
            list = HomePageList(
                name = sectionName,
                list = items,
                isHorizontalImages = false
            ),
            hasNext = false
        )
    }

    private suspend fun searchDashReels(query: String): List<SearchResponse> {
        val results = mutableListOf<SearchResponse>()
        val seenIds = mutableSetOf<String>()
        val headers = getDashApiHeaders()

        runCatching {
            val res = app.get(
                url = "$dashApiBase/v1/shows?search=${urlEncode(query)}&limit=30",
                headers = headers
            ).text

            val arr = if (res.trim().startsWith("[")) {
                JSONArray(res)
            } else {
                val obj = JSONObject(res)
                obj.optJSONArray("shows") ?: obj.optJSONArray("data") ?: JSONArray()
            }

            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id")
                val title = item.optString("name").ifBlank { item.optString("title") }
                if (id.isBlank() || !seenIds.add(id)) continue
                if (!title.contains(query, ignoreCase = true) && matchTitleScore(query, title) < 35.0) continue
                item.toDashSearchResponse()?.let { results.add(it) }
            }
        }

        if (results.isEmpty()) {
            runCatching {
                val res = app.get(
                    url = "$dashApiBase/v2/home?loadAllTabs=true&invalidateCache=false",
                    headers = headers
                ).text
                val showsArr = JSONObject(res).optJSONArray("shows") ?: JSONArray()
                for (i in 0 until showsArr.length()) {
                    val showObj = showsArr.optJSONObject(i) ?: continue
                    val id = showObj.optString("id")
                    val title = showObj.optString("name").ifBlank { showObj.optString("title") }
                    if (id.isBlank() || !seenIds.add(id)) continue
                    if (!title.contains(query, ignoreCase = true) && matchTitleScore(query, title) < 35.0) continue
                    showObj.toDashSearchResponse()?.let { results.add(it) }
                }
            }
        }

        return results
    }

    private suspend fun loadDashReelsShow(url: String): LoadResponse {
        val cleanUrl = url.substringBefore("#").substringBefore("?")
        val showId = cleanUrl.substringAfterLast("/")
        val headers = getDashApiHeaders()

        var title = "DashReels Show"
        var poster: String? = null
        var description: String? = null
        var totalEpisodes = 1
        val tags = mutableListOf<String>()

        runCatching {
            val res = app.get(
                url = "$dashApiBase/v1/shows/$showId",
                headers = headers
            ).text

            val root = JSONObject(res)
            val showObj = root.optJSONObject("show") ?: root

            title = showObj.optString("name").ifBlank {
                showObj.optString("title").ifBlank { title }
            }
            poster = extractDashPoster(showObj)
            description = showObj.optString("description").ifBlank { null }
            totalEpisodes = extractDashTotalEpisodes(showObj)

            val genresArr = showObj.optJSONArray("genres")
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    val g = genresArr.opt(i)
                    val tagName = if (g is JSONObject) g.optString("name") else g?.toString().orEmpty()
                    if (tagName.isNotBlank()) tags.add(tagName)
                }
            }
        }

        if (totalEpisodes <= 2) {
            runCatching {
                val html = app.get("$dashReelsUrl/series/$showId").text
                val match = Regex("""\\?"totalEpisodes\\?":(\d+)""").find(html)
                val count = match?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (count != null && count > totalEpisodes) {
                    totalEpisodes = count
                }
            }
        }

        val isVip = hasDashCustomAccount()
        val epCount = totalEpisodes.coerceAtLeast(1)
        val episodes = (1..epCount).map { seq ->
            val epData = JSONObject().apply {
                put("dashShowId", showId)
                put("sequence", seq)
                put("title", title)
            }.toString()

            newEpisode(epData) {
                this.name = if (seq >= 10 && !isVip) "Episode $seq (VIP)" else "Episode $seq"
                this.episode = seq
                this.posterUrl = poster
            }
        }

        return newTvSeriesLoadResponse(title, cleanUrl, TvType.TvSeries, episodes) {
            this.posterUrl = poster
            this.posterHeaders = dashOriginHeaders
            this.plot = description
            this.tags = tags
        }
    }

    private suspend fun loadDashReelsLinks(
        payload: JSONObject,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val showId = payload.optString("dashShowId")
        val sequence = payload.optInt("sequence", 1).coerceAtLeast(1)
        if (showId.isBlank()) return false

        val res = runCatching {
            app.get(
                url = "$dashApiBase/v2/reels/show/$showId?sequence=$sequence",
                headers = getDashApiHeaders()
            ).text
        }.getOrNull() ?: return false

        val reelsArray = runCatching {
            val trimmed = res.trim()
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("reels") ?: obj.optJSONArray("data") ?: JSONArray()
            }
        }.getOrNull() ?: return false
        var targetReel: JSONObject? = null
        for (i in 0 until reelsArray.length()) {
            val item = reelsArray.optJSONObject(i) ?: continue
            if (item.optInt("sequence") == sequence) {
                targetReel = item
                break
            }
        }
        if (targetReel == null && reelsArray.length() > 0) {
            targetReel = reelsArray.optJSONObject(0)
        }
        if (targetReel == null) return false

        val subUrl = targetReel.optString("subtitleUrl")
        if (subUrl.startsWith("http")) {
            subtitleCallback.invoke(
                newSubtitleFile(
                    lang = "English",
                    url = subUrl
                )
            )
        }

        var hasLinks = false
        val linksMap = targetReel.optJSONObject("videoLinksMap")
        if (linksMap != null && linksMap.length() > 0) {
            val keys = linksMap.keys()
            while (keys.hasNext()) {
                val qualityLabel = keys.next()
                val streamUrl = linksMap.optString(qualityLabel)
                if (streamUrl.isBlank()) continue

                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name - DashReels ($qualityLabel)",
                        url = streamUrl,
                        type = if (streamUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "$dashReelsUrl/"
                        this.headers = dashOriginHeaders
                        this.quality = getQualityFromName(qualityLabel)
                    }
                )
                hasLinks = true
            }
        }

        if (!hasLinks) {
            val fallbackUrl = targetReel.optString("videoUrl")
            if (fallbackUrl.startsWith("http")) {
                callback.invoke(
                    newExtractorLink(
                        source = name,
                        name = "$name - DashReels",
                        url = fallbackUrl,
                        type = if (fallbackUrl.contains(".m3u8")) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                    ) {
                        this.referer = "$dashReelsUrl/"
                        this.headers = dashOriginHeaders
                        this.quality = Qualities.Unknown.value
                    }
                )
                hasLinks = true
            }
        }

        return hasLinks
    }

    private suspend fun loadDashReelsServersByTitle(
        title: String,
        episode: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val cleaned = cleanPlayDramaTitle(title)
            if (cleaned.isBlank()) return false

            val headers = getDashApiHeaders()
            val alphaQuery = tokenize(cleaned).joinToString(" ")
            val shortQuery = tokenize(cleaned).take(3).joinToString(" ")
            val searchQueries = listOf(cleaned, alphaQuery, shortQuery)
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()

            val candidates = LinkedHashMap<String, String>() // showId -> showTitle

            fun collectShows(rawText: String) {
                runCatching {
                    val trimmedText = rawText.trim()
                    val arr = if (trimmedText.startsWith("[")) {
                        JSONArray(trimmedText)
                    } else {
                        val obj = JSONObject(trimmedText)
                        obj.optJSONArray("shows") ?: obj.optJSONArray("data") ?: JSONArray()
                    }
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val id = item.optString("id").ifBlank { item.optString("showId") }.trim()
                        val showTitle = item.optString("name").ifBlank { item.optString("title") }.trim()
                        if (id.isNotBlank() && showTitle.isNotBlank()) {
                            candidates.putIfAbsent(id, showTitle)
                        }
                    }
                }
            }

            for (q in searchQueries) {
                runCatching {
                    val res = app.get(
                        url = "$dashApiBase/v1/shows?search=${urlEncode(q)}&limit=30",
                        headers = headers
                    ).text
                    collectShows(res)
                }
                val hasStrongMatch = candidates.values.any { matchTitleScore(cleaned, cleanPlayDramaTitle(it)) >= 65.0 }
                if (hasStrongMatch) break
            }

            // Fallback: scan DashReels home shows catalog if search API missed it
            val bestSoFar = candidates.values.maxOfOrNull { matchTitleScore(cleaned, cleanPlayDramaTitle(it)) } ?: 0.0
            if (bestSoFar < 55.0) {
                runCatching {
                    val homeRes = app.get(
                        url = "$dashApiBase/v2/home?loadAllTabs=true&invalidateCache=false",
                        headers = headers
                    ).text
                    collectShows(homeRes)
                }
            }

            if (candidates.isEmpty()) return false

            var bestShowId: String? = null
            var bestScore = 0.0
            for ((showId, showTitle) in candidates) {
                val score = maxOf(
                    matchTitleScore(cleaned, showTitle),
                    matchTitleScore(cleaned, cleanPlayDramaTitle(showTitle))
                )
                if (score > bestScore) {
                    bestScore = score
                    bestShowId = showId
                }
            }

            val matchedShowId = bestShowId?.takeIf { bestScore >= 40.0 } ?: return false
            val payload = JSONObject().apply {
                put("dashShowId", matchedShowId)
                put("sequence", episode.coerceAtLeast(1))
                put("title", cleaned)
            }
            loadDashReelsLinks(payload, subtitleCallback, callback)
        } catch (_: Exception) {
            false
        }
    }

    private fun getDashUnescapedFlightData(doc: Document): String {
        return doc.select("script")
            .map { it.data() }
            .filter { it.contains("self.__next_f.push") }
            .joinToString("\n")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    }

    private fun parseDashShowsFromNextFlight(doc: Document): List<SearchResponse> {
        val results = mutableListOf<SearchResponse>()
        val seenIds = mutableSetOf<String>()
        val unescaped = getDashUnescapedFlightData(doc)

        val seedIndex = unescaped.indexOf("\"seed\":{")
        if (seedIndex != -1) {
            val jsonSubstring = extractBalancedJson(unescaped, seedIndex + 7) ?: return results
            runCatching {
                val seedObj = JSONObject(jsonSubstring)
                val grids = seedObj.optJSONArray("grids") ?: return@runCatching
                for (i in 0 until grids.length()) {
                    val cards = grids.optJSONObject(i)?.optJSONArray("cards") ?: continue
                    for (j in 0 until cards.length()) {
                        val card = cards.optJSONObject(j) ?: continue
                        val id = card.optString("id").takeIf { it.isNotBlank() } ?: continue
                        if (!seenIds.add(id)) continue
                        card.toDashSearchResponse()?.let { results.add(it) }
                    }
                }
            }
        }
        return results
    }

    private fun extractBalancedJson(text: String, startIndex: Int): String? {
        if (startIndex >= text.length || text[startIndex] != '{') return null
        var depth = 0
        var inString = false
        var escape = false

        for (i in startIndex until text.length) {
            val c = text[i]
            if (escape) {
                escape = false
                continue
            }
            if (c == '\\') {
                escape = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (c == '{') depth++
                else if (c == '}') {
                    depth--
                    if (depth == 0) return text.substring(startIndex, i + 1)
                }
            }
        }
        return null
    }

    // ---------------------------------------------------------
    // PLAYDRAMAFLIX HELPERS, CATEGORIES, SEARCH & EMBED PARSERS
    // ---------------------------------------------------------

    private fun isPlayDramaHost(url: String): Boolean {
        return url.contains("playdramaflix.com", ignoreCase = true)
    }

    private fun isPlayDramaDecoyMedia(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("discover_serenity") ||
            lower.contains("animehindidub.site") ||
            lower.contains("/wp-content/") ||
            lower.contains("winter-bg") ||
            lower.contains("preview") ||
            lower.contains("teaser") ||
            lower.contains("trailer") ||
            lower.contains("banner") ||
            lower.contains("/ads/")
    }

    private fun isDirectPlayDramaStream(url: String): Boolean {
        val clean = url.lowercase().substringBefore("?").substringBefore("#")
        return clean.endsWith(".mp4") ||
            clean.endsWith(".m3u8") ||
            clean.endsWith(".mkv") ||
            clean.endsWith(".webm") ||
            clean.contains("cdn.playdramaflix.com/streams/")
    }

    private fun extractJsJsonVar(html: String, varName: String): String? {
        val m = Regex("""\b(?:var|let|const)\s+${Regex.escape(varName)}\s*=\s*""").find(html)
            ?: return null
        var idx = m.range.last + 1
        while (idx < html.length && html[idx].isWhitespace()) idx++
        if (idx >= html.length) return null
        val openCh = html[idx]
        val closeCh = when (openCh) {
            '{' -> '}'
            '[' -> ']'
            else -> return null
        }
        var depth = 0
        var inString = false
        var escape = false
        for (i in idx until html.length) {
            val c = html[i]
            if (escape) {
                escape = false
                continue
            }
            if (c == '\\') {
                escape = true
                continue
            }
            if (c == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (c == openCh) depth++
                else if (c == closeCh) {
                    depth--
                    if (depth == 0) return html.substring(idx, i + 1)
                }
            }
        }
        return null
    }

    private fun fixPlayDramaUrl(raw: String): String {
        val cleaned = raw.replace("\\/", "/").replace("&amp;", "&").trim()
        return when {
            cleaned.startsWith("http://") || cleaned.startsWith("https://") -> cleaned
            cleaned.startsWith("//") -> "https:$cleaned"
            cleaned.startsWith("/") -> "$playDramaMainUrl$cleaned"
            else -> "$playDramaMainUrl/$cleaned"
        }
    }

    private fun isPlayDramaBadImage(url: String): Boolean {
        val lower = url.lowercase()
        return lower.isBlank() ||
            lower.contains("via.placeholder.com") ||
            lower.contains("uploads/icon.jpg") ||
            lower.contains("home-screen.png") ||
            lower.contains("site_logo") ||
            lower.contains("site_favicon") ||
            lower.contains("no-poster") ||
            lower.contains("no-thumb") ||
            lower.contains("default-thumb")
    }

    private fun fixPlayDramaUrlNull(raw: String?): String? {
        val cleaned = raw?.replace("\\/", "/")?.trim().orEmpty()
        if (cleaned.isBlank() || isPlayDramaBadImage(cleaned)) return null
        return fixPlayDramaUrl(cleaned)
    }

    private fun cleanPlayDramaDisplayTitle(raw: String): String {
        return raw.trim()
            .substringBefore(" | ")
            .replace(Regex("""\s+[-–]\s+(?:Watch|Full)\b.*$""", RegexOption.IGNORE_CASE), "")
            .substringBefore(" – ")
            .replace(
                Regex(
                    """\[(?:Hindi|Bangla|Bengali|English|Dual|Multi|Subtitled)[^\]]*]""",
                    RegexOption.IGNORE_CASE
                ),
                " "
            )
            .replace(
                Regex(
                    """\((?:Korean|China|Chinese|Japanese|Thai|Hindi|Bangla|Bengali|English|Dual|Multi)[^)]*\)""",
                    RegexOption.IGNORE_CASE
                ),
                " "
            )
            .replace(
                Regex("""(?i)\b(?:China|Korean|Chinese|Japanese|Thai)\s+(?:Short\s+)?Drama\b.*$"""),
                " "
            )
            .replace(
                Regex("""(?i)\b(?:China|Korean|Chinese|Japanese|Thai)\s+(?:Hindi|Bangla|Bengali|Dual|Multi)\b.*$"""),
                " "
            )
            .replace(
                Regex("""(?i)\b(?:Hindi|Bangla|Bengali|English|Dual|Multi)\s*(?:Dubbed|Dub|Audio)(?:\s*Available)?\b.*$"""),
                " "
            )
            .replace(Regex("""(?i)\b(?:Hindi|Bangla|Bengali)\s*$"""), " ")
            .replace(Regex("""(?i)\bAll\s*(?:\d+\s*)?Episodes?\b.*$"""), " ")
            .replace(Regex("""(?i)\bWatch\s*Online\b.*$"""), " ")
            .replace(Regex("""(?i)\bFull\s*(?:Series|Episodes?|HD)\b.*$"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '|', '–', ':')
            .ifBlank { raw.trim() }
    }

    private fun cleanPlayDramaTitle(raw: String): String {
        return cleanPlayDramaDisplayTitle(raw)
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace(Regex("""(?i)\b(?:Season|S)\s*\d+.*$"""), " ")
            .replace(Regex("""(?i)\b(?:Episode|Ep\.?)\s*\d+.*$"""), " ")
            .replace(Regex("""\(\d{4}\)"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '|', '–', ':')
            .ifBlank { raw.trim() }
    }

    private data class PlayDramaJsonLdInfo(
        val name: String? = null,
        val alternateName: String? = null,
        val poster: String? = null,
        val banner: String? = null,
        val description: String? = null,
        val year: Int? = null,
        val rating: String? = null,
        val inLanguage: String? = null
    )

    private fun extractPlayDramaJsonLd(doc: Document): PlayDramaJsonLdInfo {
        var name: String? = null
        var alternateName: String? = null
        var poster: String? = null
        var banner: String? = null
        var description: String? = null
        var year: Int? = null
        var rating: String? = null
        var inLanguage: String? = null

        doc.select("script[type='application/ld+json']").forEach { script ->
            val raw = script.data().trim()
            if (raw.isBlank()) return@forEach
            runCatching {
                val root = JSONObject(raw)
                val nodes = mutableListOf<JSONObject>()
                val graph = root.optJSONArray("@graph")
                if (graph != null) {
                    for (i in 0 until graph.length()) {
                        graph.optJSONObject(i)?.let { nodes.add(it) }
                    }
                } else {
                    nodes.add(root)
                }

                for (node in nodes) {
                    val type = node.optString("@type", "")
                    if (!type.equals("TVSeries", true) && !type.equals("Movie", true)) continue

                    if (name.isNullOrBlank()) name = node.optString("name", "").trim().takeIf { it.isNotBlank() }
                    if (alternateName.isNullOrBlank()) {
                        alternateName = node.optString("alternateName", "").trim().takeIf { it.isNotBlank() }
                    }
                    if (description.isNullOrBlank()) {
                        description = node.optString("description", "").trim().takeIf { it.isNotBlank() }
                    }
                    if (year == null) {
                        year = Regex("""\b(19|20)\d{2}\b""").find(node.optString("datePublished", ""))
                            ?.value?.toIntOrNull()
                    }
                    if (rating.isNullOrBlank()) {
                        rating = node.optJSONObject("aggregateRating")?.optString("ratingValue", "")
                            ?.trim()?.takeIf { it.isNotBlank() }
                    }
                    if (inLanguage.isNullOrBlank()) {
                        inLanguage = node.optString("inLanguage", "").trim().takeIf { it.isNotBlank() }
                    }

                    val imgField = node.opt("image")
                    val imgUrls = mutableListOf<String>()
                    when (imgField) {
                        is JSONArray -> {
                            for (i in 0 until imgField.length()) {
                                val u = imgField.optString(i, "").trim()
                                if (u.isNotBlank()) imgUrls.add(u)
                            }
                        }
                        is String -> if (imgField.isNotBlank()) imgUrls.add(imgField.trim())
                        is JSONObject -> imgField.optString("url", "").trim().takeIf { it.isNotBlank() }?.let { imgUrls.add(it) }
                    }

                    for (u in imgUrls) {
                        val fixed = fixPlayDramaUrlNull(u) ?: continue
                        when {
                            fixed.contains("/posters/", ignoreCase = true) && poster == null -> poster = fixed
                            fixed.contains("/banner/", ignoreCase = true) && banner == null -> banner = fixed
                        }
                    }
                    if (poster == null) poster = imgUrls.firstNotNullOfOrNull { fixPlayDramaUrlNull(it) }
                    if (banner == null && imgUrls.size > 1) banner = fixPlayDramaUrlNull(imgUrls[1])
                }
            }
        }

        return PlayDramaJsonLdInfo(name, alternateName, poster, banner, description, year, rating, inLanguage)
    }

    private suspend fun isPlayDramaThumbReachable(url: String): Boolean {
        return runCatching {
            val res = app.head(url, headers = playDramaHeaders, timeout = 4L)
            if (res.code == 405) return@runCatching true
            if (res.code !in 200..299) return@runCatching false
            val ct = res.headers["content-type"] ?: res.headers["Content-Type"] ?: ""
            ct.isBlank() || ct.startsWith("image/", ignoreCase = true)
        }.getOrDefault(true)
    }

    private fun Element.toPlayDramaSearchResponse(
        isMovieHint: Boolean = false,
        isShortReelHint: Boolean = false
    ): SearchResponse? {
        val rawHref = attr("href").ifBlank { attr("data-href") }
            .ifBlank { selectFirst("a.pdf-vthumb[href], a.pdf-vtitle[href]")?.attr("href").orEmpty() }
            .trim()
        if (rawHref.isBlank() || rawHref == "#" || rawHref.startsWith("javascript:")) return null

        val baseHref = fixPlayDramaUrl(rawHref)
        val href = if (isShortReelHint && !baseHref.contains("#shortreel")) "$baseHref#shortreel" else baseHref
        val rawTitle = selectFirst("a.pdf-vtitle")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: selectFirst("div.card-title-bottom")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: selectFirst("img")?.attr("alt")?.trim()?.takeIf { it.isNotBlank() }
            ?: attr("title").trim().takeIf { it.isNotBlank() }
            ?: return null

        if (rawTitle.contains("http://", ignoreCase = true) || rawTitle.contains("https://", ignoreCase = true)) {
            return null
        }

        val cleanTitle = cleanPlayDramaDisplayTitle(rawTitle)
        val dubBadge = selectFirst(".pdf-vbadge-tl, span.badge-dub-orange")?.text()?.trim()
        val displayTitle = if (!dubBadge.isNullOrBlank() && !cleanTitle.contains(dubBadge, ignoreCase = true)) {
            "$cleanTitle [$dubBadge]"
        } else {
            cleanTitle
        }

        val imgEl = selectFirst(".pdf-vthumb img, img")
        val posterUrl = fixPlayDramaUrlNull(
            imgEl?.attr("src")?.takeIf { it.isNotBlank() } ?: imgEl?.attr("data-src")
        )
        val epText = selectFirst(".pdf-vbadge-br, div.overlay-episodes-text")?.text()?.trim().orEmpty()
        val ratingText = selectFirst("div.overlay-rating-tag")?.text()?.trim()
        val isMovie = isMovieHint || epText.equals("Movie", ignoreCase = true)

        return if (isMovie) {
            newMovieSearchResponse(displayTitle, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.posterHeaders = playDramaHeaders
                this.score = Score.from10(ratingText)
            }
        } else {
            newTvSeriesSearchResponse(displayTitle, href, TvType.AsianDrama) {
                this.posterUrl = posterUrl
                this.posterHeaders = playDramaHeaders
                this.score = Score.from10(ratingText)
            }
        }
    }

    private suspend fun fetchPlayDramaListing(
        baseUrl: String,
        page: Int,
        isMovieHint: Boolean = false
    ): Pair<List<SearchResponse>, Boolean> {
        val url = when {
            page <= 1 -> baseUrl
            baseUrl.contains("?") -> "$baseUrl&page=$page"
            else -> "$baseUrl?page=$page"
        }

        val isShortReelHint = baseUrl.contains("/shorts-drama", ignoreCase = true)
        val doc = app.get(url, headers = playDramaHeaders).document
        val items = doc.select("article.pdf-vcard, a.movie-card-item")
            .mapNotNull { it.toPlayDramaSearchResponse(isMovieHint, isShortReelHint) }
            .distinctBy { it.url.substringBefore("#") }

        val hasNext = doc.selectFirst("a.page-link[rel=next], a.pdf-pill-btn.primary[href*='page=${page + 1}']") != null
        return items to hasNext
    }

    private suspend fun getPlayDramaMainPage(
        baseUrl: String,
        page: Int,
        sectionName: String
    ): HomePageResponse {
        val isMovieSection = sectionName.equals("Movies", ignoreCase = true) ||
            baseUrl.contains("/movies", ignoreCase = true)
        val (items, hasNext) = runCatching {
            fetchPlayDramaListing(baseUrl, page, isMovieSection)
        }.getOrDefault(emptyList<SearchResponse>() to false)

        return newHomePageResponse(
            list = HomePageList(sectionName, items, isHorizontalImages = false),
            hasNext = hasNext
        )
    }

    private fun mergeCategoryItems(
        primary: List<SearchResponse>,
        secondary: List<SearchResponse>
    ): List<SearchResponse> {
        if (secondary.isEmpty()) return primary
        if (primary.isEmpty()) return secondary

        val merged = mutableListOf<SearchResponse>()
        val seenUrls = mutableSetOf<String>()
        val seenTitles = mutableSetOf<String>()

        fun tryAdd(item: SearchResponse) {
            if (!seenUrls.add(item.url)) return
            val normKey = tokenize(cleanPlayDramaTitle(item.name)).joinToString("")
            if (normKey.isNotEmpty() && !seenTitles.add(normKey)) return
            merged.add(item)
        }

        val maxLen = maxOf(primary.size, secondary.size)
        for (i in 0 until maxLen) {
            if (i < primary.size) tryAdd(primary[i])
            if (i < secondary.size) tryAdd(secondary[i])
        }
        return merged
    }

    private suspend fun searchPlayDrama(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")

        // 1) Fast Live Search JSON API
        val apiUrl = "$playDramaMainUrl/ajax/live_search.php?q=$encoded"
        val apiResults = runCatching {
            val responseText = app.get(
                apiUrl,
                headers = playDramaHeaders + mapOf("X-Requested-With" to "XMLHttpRequest")
            ).text

            val root = JSONObject(responseText)
            if (root.optString("status") != "success") return@runCatching emptyList<SearchResponse>()

            val arr = root.optJSONArray("results") ?: return@runCatching emptyList<SearchResponse>()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val slug = obj.optString("slug").trim().trimStart('/')
                    val rawTitle = obj.optString("title").trim()
                    if (slug.isBlank() || rawTitle.isBlank()) continue

                    val cleanTitle = cleanPlayDramaDisplayTitle(rawTitle)
                    val langTag = obj.optString("language").trim()
                    val finalTitle = if (langTag.isNotBlank() && !cleanTitle.contains(langTag, ignoreCase = true)) {
                        "$cleanTitle [$langTag]"
                    } else {
                        cleanTitle
                    }

                    val href = "$playDramaMainUrl/$slug"
                    val poster = fixPlayDramaUrlNull(obj.optString("poster"))
                    val isMovie = obj.optString("type").equals("movie", ignoreCase = true)

                    add(
                        if (isMovie) {
                            newMovieSearchResponse(finalTitle, href, TvType.Movie) {
                                this.posterUrl = poster
                                this.posterHeaders = playDramaHeaders
                            }
                        } else {
                            newTvSeriesSearchResponse(finalTitle, href, TvType.AsianDrama) {
                                this.posterUrl = poster
                                this.posterHeaders = playDramaHeaders
                            }
                        }
                    )
                }
            }
        }.getOrDefault(emptyList())

        if (apiResults.isNotEmpty()) return apiResults

        // 2) Fallback: /search?q= HTML page
        val doc = app.get("$playDramaMainUrl/search?q=$encoded", headers = playDramaHeaders).document
        return doc.select("article.pdf-vcard, a.movie-card-item")
            .mapNotNull { it.toPlayDramaSearchResponse() }
            .distinctBy { it.url }
    }

    private suspend fun loadPlayDramaPost(url: String): LoadResponse? {
        val hintedShortReel = url.contains("#shortreel", ignoreCase = true)
        val cleanFetchUrl = url.substringBefore("#")
        val initialRes = app.get(cleanFetchUrl, headers = playDramaHeaders)
        val initialHtml = initialRes.text
        val initialDoc = initialRes.document
        val cleanBaseUrl = cleanFetchUrl.substringBefore("?")

        // Watch page (?ep=1) contains full allEpisodesData + episodeServersData + #ottDescDrawerSheet + TVSeries JSON-LD
        val hasJsDataInitially = initialHtml.contains("episodeServersData") || initialHtml.contains("movieServersData")
        val watchBtnHrefInitial = initialDoc.selectFirst("a.btn-dt-watch-online[href]")?.attr("href")?.trim()
        val (doc, pageHtml) = if (!hasJsDataInitially && !watchBtnHrefInitial.isNullOrBlank()) {
            val watchUrl = fixPlayDramaUrl(watchBtnHrefInitial)
            val watchRes = runCatching { app.get(watchUrl, headers = playDramaHeaders) }.getOrNull()
            if (watchRes != null && (watchRes.text.contains("episodeServersData") || watchRes.text.contains("allEpisodesData") || watchRes.text.contains("movieServersData"))) {
                watchRes.document to watchRes.text
            } else {
                initialDoc to initialHtml
            }
        } else {
            initialDoc to initialHtml
        }

        // Structured metadata from JSON-LD (both watch page & detail page)
        val watchLd = extractPlayDramaJsonLd(doc)
        val initLd = if (doc !== initialDoc) extractPlayDramaJsonLd(initialDoc) else PlayDramaJsonLdInfo()

        // Clean clone of initial detail page with recommended/For-You/nav sections stripped so wrong posters can NEVER match
        val cleanInitial = initialDoc.clone().apply {
            select(".movies-grid-row, .home-section, .style1-header-bar, .winter-filter-drawer, .style1-bottom-nav, footer, .app-download-overlay, .live-search-modal-overlay").remove()
        }

        // Drawer meta table values from #ottDescDrawerSheet (Series Name, Rating, Release Date, Audio)
        val drawerMeta = mutableMapOf<String, String>()
        doc.select("#ottDescDrawerSheet .drawer-meta-row").forEach { row ->
            val k = row.selectFirst(".meta-field-name")?.text()?.trim()?.trimEnd(':')?.trim()?.lowercase().orEmpty()
            val v = row.selectFirst(".meta-field-value")?.text()?.trim().orEmpty()
            if (k.isNotBlank() && v.isNotBlank()) drawerMeta[k] = v
        }

        val rawSeoTitle = watchLd.name
            ?: initLd.name
            ?: doc.selectFirst("h1#activeEpMainTitle")?.attr("title")?.takeIf { it.isNotBlank() }
            ?: cleanInitial.selectFirst("h1")?.text()?.trim()
                ?.takeIf { it.isNotBlank() && !it.contains("Play Drama Flix", ignoreCase = true) }
            ?: doc.selectFirst("h1")?.text()?.trim()
                ?.takeIf { it.isNotBlank() && !it.contains("Play Drama Flix", ignoreCase = true) }
            ?: doc.selectFirst("meta[property=og:title]")?.attr("content")
                ?.substringBefore(" - Play Drama")
                ?.substringBefore(" | Play Drama")
                ?.trim()
            ?: return null

        val seriesNameCandidate = watchLd.alternateName
            ?: initLd.alternateName
            ?: drawerMeta["series name"]
            ?: doc.selectFirst("img.more-details-poster")?.attr("alt")?.trim()?.takeIf { it.isNotBlank() }

        val displayTitle = seriesNameCandidate
            ?.let { cleanPlayDramaDisplayTitle(it) }
            ?.takeIf { it.isNotBlank() }
            ?: cleanPlayDramaDisplayTitle(rawSeoTitle)

        val pureName = cleanPlayDramaTitle(displayTitle)
        val seasonNum = Regex("""(?i)\b(?:Season|S)\s*0*(\d+)""")
            .find("$rawSeoTitle $cleanBaseUrl")?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1

        // Extract banner fallback from a.ep-card-row img onerror="this.src='...'"
        val onerrorBanner = doc.select("a.ep-card-row img[onerror]")
            .firstNotNullOfOrNull { img ->
                Regex("""this\.src\s*=\s*['"]([^'"]+)['"]""")
                    .find(img.attr("onerror"))?.groupValues?.getOrNull(1)
                    ?.let { fixPlayDramaUrlNull(it) }
            }

        // Strict priority poster extraction (NEVER comma-combined with For-You grid images!)
        val poster = watchLd.poster
            ?: initLd.poster
            ?: fixPlayDramaUrlNull(doc.selectFirst("img.more-details-poster")?.attr("src"))
            ?: fixPlayDramaUrlNull(cleanInitial.selectFirst("img[src*='/images/posters/'], img[src*='/uploads/posters/']")?.attr("src"))
            ?: fixPlayDramaUrlNull(initialDoc.selectFirst("meta[property=og:image]")?.attr("content"))
            ?: fixPlayDramaUrlNull(doc.selectFirst("meta[property=og:image]")?.attr("content"))

        val banner = watchLd.banner
            ?: initLd.banner
            ?: onerrorBanner
            ?: fixPlayDramaUrlNull(cleanInitial.selectFirst("img[src*='/images/banner/'], img[src*='/uploads/banner/']")?.attr("src"))
            ?: poster

        // Strict priority plot extraction (NEVER let <head> meta[name=description] win over real synopsis!)
        val plot = watchLd.description
            ?: initLd.description
            ?: doc.selectFirst("#ottDescDrawerSheet .details-info-body")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".details-info-body")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: cleanInitial.selectFirst(".synopsis, .description, .movie-description")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: initialDoc.selectFirst("meta[name=description]")?.attr("content")?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[name=description]")?.attr("content")?.trim()

        val year = drawerMeta["release date"]?.let { Regex("""\b(19|20)\d{2}\b""").find(it)?.value?.toIntOrNull() }
            ?: watchLd.year
            ?: initLd.year
            ?: Regex("""\b(19|20)\d{2}\b""").find(cleanInitial.text())?.value?.toIntOrNull()

        val ratingText = drawerMeta["rating"]?.replace(Regex("""[^0-9.]"""), "")?.takeIf { it.isNotBlank() }
            ?: watchLd.rating
            ?: initLd.rating

        val tags = cleanInitial.select("span.tag-pill, .genre-badge, a[href*='/category/'], a[href*='/shorts-drama']")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && !it.equals("All", ignoreCase = true) }
            .distinct()

        // Parse watch page JS variables: allEpisodesData, episodeServersData, movieServersData
        val allEpArr = extractJsJsonVar(pageHtml, "allEpisodesData")?.let {
            runCatching { JSONArray(it) }.getOrNull()
        }
        val epServersObj = extractJsJsonVar(pageHtml, "episodeServersData")?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        val movieServersArr = extractJsJsonVar(pageHtml, "movieServersData")?.let {
            runCatching { JSONArray(it) }.getOrNull()
        }

        val isShortReel = hintedShortReel ||
            tags.any { it.contains("short", ignoreCase = true) } ||
            pageHtml.contains("/streams/Short_", ignoreCase = true) ||
            pageHtml.contains("/streams/short/", ignoreCase = true) ||
            pageHtml.contains("short drama series", ignoreCase = true) ||
            cleanInitial.selectFirst("a[href*='/shorts-drama']") != null

        // Map episode thumbnails from vertical episode cards (a.ep-card-row)
        val epThumbById = mutableMapOf<String, String>()
        val epThumbByNum = mutableMapOf<Int, String>()
        doc.select("a.ep-card-row").forEach { card ->
            val imgEl = card.selectFirst("img")
            val rawImg = imgEl?.attr("src")?.takeIf { it.isNotBlank() } ?: imgEl?.attr("data-src")
            val imgUrl = fixPlayDramaUrlNull(rawImg) ?: return@forEach
            val eId = card.attr("data-ep-id").trim()
            val eNum = card.attr("data-ep-num").toIntOrNull()
            if (eId.isNotBlank()) epThumbById[eId] = imgUrl
            if (eNum != null) epThumbByNum[eNum] = imgUrl
        }

        // Single quick HEAD check on 1st episode thumb: if series has 404/broken thumb.jpg, use show's real banner/poster
        val sampleEpThumb = epThumbByNum[1] ?: epThumbById.values.firstOrNull() ?: epThumbByNum.values.firstOrNull()
        val useEpSceneThumbs = if (!sampleEpThumb.isNullOrBlank() && sampleEpThumb != banner && sampleEpThumb != poster) {
            isPlayDramaThumbReachable(sampleEpThumb)
        } else {
            true
        }
        val fallbackEpPoster = banner ?: poster

        val parsedEpisodes = mutableListOf<Episode>()

        // 1) Primary: Structured JSON allEpisodesData + episodeServersData (direct CDN raw_url per episode!)
        if (allEpArr != null && allEpArr.length() > 0) {
            for (i in 0 until allEpArr.length()) {
                val epObj = allEpArr.optJSONObject(i) ?: continue
                val epId = epObj.optInt("id", 0)
                val epNum = epObj.optInt("num", i + 1)
                val epTitle = epObj.optString("title", "").trim().ifBlank { "$displayTitle Episode $epNum" }
                val duration = epObj.optString("duration", "").trim()
                val sizeText = epObj.optString("file_size", "").trim()
                val embedUrl = fixPlayDramaUrlNull(epObj.optString("url", ""))
                val serversForEp = epServersObj?.optJSONArray(epId.toString())

                val metaParts = listOfNotNull(
                    duration.takeIf { it.isNotBlank() },
                    sizeText.takeIf { it.isNotBlank() }?.let { if (it.startsWith("Size:", true)) it else "Size: $it" }
                )

                val epPayload = JSONObject().apply {
                    put("playDramaUrl", "$cleanBaseUrl?ep=$epNum")
                    if (epId > 0) put("playDramaEpId", epId)
                    if (!embedUrl.isNullOrBlank()) put("playDramaEmbed", embedUrl)
                    if (serversForEp != null && serversForEp.length() > 0) put("playDramaServers", serversForEp)
                    put("title", pureName)
                    put("year", year ?: 0)
                    put("isSeries", true)
                    put("isShortReel", isShortReel)
                    put("season", seasonNum)
                    put("episode", epNum)
                }.toString()

                val epPoster = if (useEpSceneThumbs) {
                    epThumbById[epId.toString()] ?: epThumbByNum[epNum] ?: fallbackEpPoster
                } else {
                    fallbackEpPoster
                }

                parsedEpisodes.add(
                    newEpisode(epPayload) {
                        this.name = epTitle
                        this.episode = epNum
                        this.posterUrl = epPoster
                        if (metaParts.isNotEmpty()) {
                            this.description = metaParts.joinToString(" • ")
                        }
                    }
                )
            }
        }

        // Current watch pages expose episode pills, including non-consecutive episode numbers.
        if (parsedEpisodes.isEmpty()) {
            doc.select("#pdfEpStrip a.pdf-ep-pill[href*='ep=']").forEach { link ->
                val href = fixPlayDramaUrl(link.attr("href"))
                val epNum = Regex("""[?&]ep=(\d+)""").find(href)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: return@forEach
                val epPayload = JSONObject().apply {
                    put("playDramaUrl", href)
                    put("title", pureName)
                    put("year", year ?: 0)
                    put("isSeries", true)
                    put("isShortReel", isShortReel)
                    put("season", seasonNum)
                    put("episode", epNum)
                }.toString()
                parsedEpisodes.add(newEpisode(epPayload) {
                    this.name = "$displayTitle Episode $epNum"
                    this.episode = epNum
                    this.posterUrl = fallbackEpPoster
                })
            }
        }

        // Legacy watch pages use episode cards.
        if (parsedEpisodes.isEmpty()) {
            val epCards = doc.select("a.ep-card-row")
                .ifEmpty { doc.select("a[href*='?ep=']:not(.btn-dt-watch-online)") }
                .ifEmpty { doc.select(".ep-card-info, .dt-ep-card-title").mapNotNull { it.parent() } }
                .ifEmpty { doc.select("a.btn-dt-watch-online[href*='?ep=']") }

            epCards.forEachIndexed { index, el ->
                val cardTitle = el.attr("data-title").trim()
                    .ifBlank { el.selectFirst(".dt-ep-card-title, .ep-card-title")?.text()?.trim().orEmpty() }
                val duration = el.attr("data-duration").trim()
                    .ifBlank { el.selectFirst(".dt-ep-duration-badge, .ep-card-dur-badge")?.text()?.trim().orEmpty() }
                val sizeText = el.attr("data-size").trim().ifBlank {
                    el.select(".ep-card-meta span")
                        .firstOrNull { it.text().contains("Size:", ignoreCase = true) }
                        ?.text()
                        ?.trim()
                        .orEmpty()
                }
                val epId = el.attr("data-ep-id").toIntOrNull() ?: 0
                val embedUrl = fixPlayDramaUrlNull(el.attr("data-embed-url"))

                val rawHref = el.attr("href")
                    .takeIf { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("javascript:") }
                    ?: el.selectFirst("a[href*='?ep=']")?.attr("href")?.takeIf { it.isNotBlank() }
                    ?: el.attr("data-url").takeIf { it.isNotBlank() }
                    ?: Regex("""['"]([^'"]*(?:\?ep=\d+|player\.playdramaflix\.com/embed/[^'"]+))['"]""")
                        .find(el.attr("onclick"))?.groupValues?.get(1)

                val epNum = el.attr("data-ep-num").toIntOrNull()
                    ?: rawHref?.let { Regex("""[?&]ep=(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
                    ?: el.attr("data-ep").toIntOrNull()
                    ?: cardTitle.takeIf { it.isNotBlank() }?.let {
                        Regex("""(?i)(?:episode|ep\.?)\s*(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull()
                    }
                    ?: Regex("""\d+""").find(el.text())?.value?.toIntOrNull()
                    ?: (index + 1)

                val epUrl = when {
                    !rawHref.isNullOrBlank() -> fixPlayDramaUrl(rawHref)
                    else -> "$cleanBaseUrl?ep=$epNum"
                }

                val serversForEp = if (epId > 0) epServersObj?.optJSONArray(epId.toString()) else null
                val epPoster = if (useEpSceneThumbs) {
                    fixPlayDramaUrlNull(el.selectFirst("img")?.attr("src")) ?: fallbackEpPoster
                } else {
                    fallbackEpPoster
                }
                val metaParts = listOfNotNull(
                    duration.takeIf { it.isNotBlank() },
                    sizeText.takeIf { it.isNotBlank() }
                )

                val epPayload = JSONObject().apply {
                    put("playDramaUrl", epUrl)
                    if (epId > 0) put("playDramaEpId", epId)
                    if (!embedUrl.isNullOrBlank()) put("playDramaEmbed", embedUrl)
                    if (serversForEp != null && serversForEp.length() > 0) put("playDramaServers", serversForEp)
                    put("title", pureName)
                    put("year", year ?: 0)
                    put("isSeries", true)
                    put("isShortReel", isShortReel)
                    put("season", seasonNum)
                    put("episode", epNum)
                }.toString()

                parsedEpisodes.add(
                    newEpisode(epPayload) {
                        this.name = cardTitle.ifBlank { "$displayTitle Episode $epNum" }
                        this.episode = epNum
                        this.posterUrl = epPoster
                        if (metaParts.isNotEmpty()) {
                            this.description = metaParts.joinToString(" • ")
                        }
                    }
                )
            }
        }

        // Ensure Episode 1 from WATCH ONLINE (?ep=1) button is never missed
        val watchBtnHref = initialDoc.selectFirst("a.btn-dt-watch-online[href*='?ep=']")?.attr("href")?.trim()
        if (!watchBtnHref.isNullOrBlank()) {
            val btnEpNum = Regex("""[?&]ep=(\d+)""").find(watchBtnHref)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            if (parsedEpisodes.none { it.episode == btnEpNum }) {
                val ep1Payload = JSONObject().apply {
                    put("playDramaUrl", fixPlayDramaUrl(watchBtnHref))
                    put("title", pureName)
                    put("year", year ?: 0)
                    put("isSeries", true)
                    put("isShortReel", isShortReel)
                    put("season", seasonNum)
                    put("episode", btnEpNum)
                }.toString()

                parsedEpisodes.add(
                    newEpisode(ep1Payload) {
                        this.name = "$displayTitle Episode $btnEpNum"
                        this.episode = btnEpNum
                        this.posterUrl = fallbackEpPoster
                    }
                )
            }
        }

        val episodes = parsedEpisodes
            .distinctBy { it.episode }
            .sortedBy { it.episode }

        return if (episodes.isNotEmpty()) {
            newTvSeriesLoadResponse(displayTitle, cleanFetchUrl, TvType.AsianDrama, episodes) {
                this.posterUrl = poster
                this.backgroundPosterUrl = banner ?: poster
                this.posterHeaders = playDramaHeaders
                this.plot = plot
                this.year = year
                this.score = Score.from10(ratingText)
                this.tags = tags
            }
        } else {
            val watchUrl = watchBtnHrefInitial
                ?.takeIf { it.isNotBlank() }
                ?.let { fixPlayDramaUrl(it) }
                ?: cleanFetchUrl

            val moviePayload = JSONObject().apply {
                put("playDramaUrl", watchUrl)
                if (movieServersArr != null && movieServersArr.length() > 0) {
                    put("playDramaServers", movieServersArr)
                }
                put("title", pureName)
                put("year", year ?: 0)
                put("isSeries", false)
                put("isShortReel", isShortReel)
                put("season", 0)
                put("episode", 0)
            }.toString()

            newMovieLoadResponse(displayTitle, cleanFetchUrl, TvType.Movie, moviePayload) {
                this.posterUrl = poster
                this.backgroundPosterUrl = banner ?: poster
                this.posterHeaders = playDramaHeaders
                this.plot = plot
                this.year = year
                this.score = Score.from10(ratingText)
                this.tags = tags
            }
        }
    }

    private suspend fun emitPlayDramaServersJson(
        serversArr: JSONArray,
        pageReferer: String,
        langHint: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var foundDirect = false
        val fallbackEmbeds = linkedSetOf<Pair<String, String>>()
        val emittedUrls = mutableSetOf<String>()
        val langSuffix = if (!langHint.isNullOrBlank()) " [$langHint]" else ""

        for (i in 0 until serversArr.length()) {
            val sObj = serversArr.optJSONObject(i) ?: continue
            val serverName = sObj.optString("server_name", "").trim().ifBlank { "Server ${i + 1}" }
            val qualityStr = sObj.optString("quality", "").trim()
            val rawUrl = fixPlayDramaUrlNull(sObj.optString("raw_url", ""))
            val embedUrl = fixPlayDramaUrlNull(sObj.optString("embed_url", ""))

            if (!rawUrl.isNullOrBlank() && !isPlayDramaDecoyMedia(rawUrl)) {
                if (isDirectPlayDramaStream(rawUrl)) {
                    if (emittedUrls.add(rawUrl)) {
                        val isM3u8 = rawUrl.contains(".m3u8", ignoreCase = true)
                        val qInt = when {
                            qualityStr.contains("2160", true) || rawUrl.contains("2160", true) -> Qualities.P2160.value
                            qualityStr.contains("1080", true) || rawUrl.contains("1080", true) -> Qualities.P1080.value
                            qualityStr.contains("720", true) || rawUrl.contains("720", true) -> Qualities.P720.value
                            qualityStr.contains("480", true) || rawUrl.contains("480", true) -> Qualities.P480.value
                            else -> Qualities.Unknown.value
                        }
                        val streamHeaders = mapOf(
                            "User-Agent" to playDramaUserAgent,
                            "Referer" to "https://player.playdramaflix.com/",
                            "Origin" to "https://player.playdramaflix.com"
                        )
                        if (emitLink(
                                callback = callback,
                                streamName = "PlayDramaFlix$langSuffix - $serverName",
                                url = rawUrl,
                                isM3u8 = isM3u8,
                                headers = streamHeaders,
                                quality = qInt
                            )
                        ) {
                            foundDirect = true
                        }
                    }
                } else if (!rawUrl.contains("player.playdramaflix.com", ignoreCase = true)) {
                    if (processSingleServerLink(rawUrl, "$name - PlayDramaFlix$langSuffix - $serverName", pageReferer, subtitleCallback, callback)) {
                        foundDirect = true
                    }
                } else {
                    fallbackEmbeds.add(rawUrl to serverName)
                }
            }

            if (!embedUrl.isNullOrBlank()) {
                fallbackEmbeds.add(embedUrl to serverName)
            }
        }

        // Only try embed iframe extraction if NO direct raw_url worked (avoids decoy embed videos)
        if (!foundDirect) {
            for ((embedUrl, serverName) in fallbackEmbeds) {
                if (embedUrl.contains("player.playdramaflix.com", ignoreCase = true)) {
                    if (extractPlayDramaEmbed(embedUrl, pageReferer, subtitleCallback, callback, langHint)) {
                        foundDirect = true
                    }
                } else {
                    if (processSingleServerLink(embedUrl, "$name - PlayDramaFlix$langSuffix - $serverName", pageReferer, subtitleCallback, callback)) {
                        foundDirect = true
                    }
                }
            }
        }

        return foundDirect
    }

    private fun findPlayDramaServersForEpisode(
        html: String,
        targetEpNum: Int?,
        targetEpId: Int? = null,
        preferRangeMatch: Boolean = false
    ): JSONArray? {
        val epServersObj = extractJsJsonVar(html, "episodeServersData")?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        val allEpArr = extractJsJsonVar(html, "allEpisodesData")?.let {
            runCatching { JSONArray(it) }.getOrNull()
        }
        val movieServersArr = extractJsJsonVar(html, "movieServersData")?.let {
            runCatching { JSONArray(it) }.getOrNull()
        }

        if (epServersObj != null && epServersObj.length() > 0) {
            // 1) Direct lookup by exact episode_id
            if (targetEpId != null && targetEpId > 0) {
                epServersObj.optJSONArray(targetEpId.toString())?.takeIf { it.length() > 0 }?.let { return it }
            }

            // 2) For DashReels cross-matching: match bundled episode ranges like Ep11-15.mp4 / episode_11_15
            if (preferRangeMatch && targetEpNum != null && targetEpNum > 0) {
                val rangeRegex = Regex("""(?i)(?:ep|episode)[\s_-]*0*(\d+)\s*[-_]\s*0*(\d+)""")
                val keys = epServersObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = epServersObj.optJSONArray(k) ?: continue
                    for (i in 0 until arr.length()) {
                        val rawUrl = arr.optJSONObject(i)?.optString("raw_url", "").orEmpty()
                        val m = rangeRegex.find(rawUrl)
                        if (m != null) {
                            val startEp = m.groupValues[1].toIntOrNull()
                            val endEp = m.groupValues[2].toIntOrNull()
                            if (startEp != null && endEp != null && targetEpNum in startEp..endEp) {
                                return arr
                            }
                        }
                    }
                }
            }

            // 3) Lookup by episode num in allEpisodesData
            if (targetEpNum != null && targetEpNum > 0 && allEpArr != null) {
                for (i in 0 until allEpArr.length()) {
                    val epObj = allEpArr.optJSONObject(i) ?: continue
                    if (epObj.optInt("num", -1) == targetEpNum) {
                        val eId = epObj.optInt("id", 0)
                        if (eId > 0) {
                            epServersObj.optJSONArray(eId.toString())?.takeIf { it.length() > 0 }?.let { return it }
                        }
                    }
                }
            }

            // 4) Fallback: active currentEpisodeId on the watch page
            val currentEpId = Regex("""var\s+currentEpisodeId\s*=\s*(\d+)""")
                .find(html)?.groupValues?.getOrNull(1)
            if (!currentEpId.isNullOrBlank()) {
                epServersObj.optJSONArray(currentEpId)?.takeIf { it.length() > 0 }?.let { return it }
            }
        }

        if (movieServersArr != null && movieServersArr.length() > 0) {
            return movieServersArr
        }

        return null
    }

    private suspend fun loadPlayDramaPageLinks(
        pageUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        langHint: String? = null,
        preloadedServers: JSONArray? = null,
        targetEpNum: Int? = null,
        targetEpId: Int? = null,
        preferRangeMatch: Boolean = false
    ): Boolean {
        val cleanPageUrl = pageUrl.substringBefore("#")

        // 1) Fast path: direct raw_url servers already loaded during loadPlayDramaPost()
        if (preloadedServers != null && preloadedServers.length() > 0) {
            if (emitPlayDramaServersJson(preloadedServers, cleanPageUrl, langHint, subtitleCallback, callback)) {
                return true
            }
        }

        // 2) Direct embed URL case
        if (cleanPageUrl.contains("player.playdramaflix.com/embed/", ignoreCase = true)) {
            return extractPlayDramaEmbed(cleanPageUrl, "$playDramaMainUrl/", subtitleCallback, callback, langHint)
        }

        // 3) Fetch watch/detail page and extract episodeServersData / movieServersData direct raw_urls
        val res = runCatching { app.get(cleanPageUrl, headers = playDramaHeaders) }.getOrNull() ?: return false
        var activeUrl = cleanPageUrl
        var html = res.text
        var doc = res.document

        // New watch pages put the playable URL in their player iframe and og:video.
        val playerUrl = doc.selectFirst("iframe[src*='/player/']")?.attr("src")
            ?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst("meta[property=og:video]")?.attr("content")
        if (!playerUrl.isNullOrBlank()) {
            val playerUri = android.net.Uri.parse(fixPlayDramaUrl(playerUrl))
            val streamUrl = playerUri.getQueryParameter("url")?.trim()
            val streamHost = streamUrl?.let { android.net.Uri.parse(it).host?.lowercase() }
            if (!streamUrl.isNullOrBlank() && streamHost != null &&
                (streamHost == "playdramaflix.com" || streamHost.endsWith(".playdramaflix.com")) &&
                isDirectPlayDramaStream(streamUrl) && !isPlayDramaDecoyMedia(streamUrl)) {
                val playerOrigin = playerUri.scheme + "://" + playerUri.host
                if (emitLink(
                        callback = callback,
                        streamName = "PlayDramaFlix" +
                            (if (langHint.isNullOrBlank()) "" else " [$langHint]") + " - Direct",
                        url = streamUrl,
                        isM3u8 = streamUrl.contains(".m3u8", ignoreCase = true),
                        headers = mapOf(
                            "User-Agent" to playDramaUserAgent,
                            "Referer" to "$playerOrigin/player/",
                            "Origin" to playerOrigin
                        )
                    )) return true
            }
        }

        val epNumFromUrl = targetEpNum
            ?: Regex("""[?&]ep=(\d+)""").find(cleanPageUrl)?.groupValues?.getOrNull(1)?.toIntOrNull()

        var serversArr = findPlayDramaServersForEpisode(html, epNumFromUrl, targetEpId, preferRangeMatch)

        // If fetched page was a detail page without episodeServersData, follow WATCH ONLINE button once
        if (serversArr == null) {
            val watchHref = doc.selectFirst("a.btn-dt-watch-online[href]")?.attr("href")?.trim()
            if (!watchHref.isNullOrBlank()) {
                val watchUrl = fixPlayDramaUrl(watchHref)
                if (watchUrl != activeUrl) {
                    val watchRes = runCatching { app.get(watchUrl, headers = playDramaHeaders) }.getOrNull()
                    if (watchRes != null) {
                        activeUrl = watchUrl
                        html = watchRes.text
                        doc = watchRes.document
                        serversArr = findPlayDramaServersForEpisode(html, epNumFromUrl, targetEpId, preferRangeMatch)
                    }
                }
            }
        }

        if (serversArr != null && serversArr.length() > 0) {
            if (emitPlayDramaServersJson(serversArr, activeUrl, langHint, subtitleCallback, callback)) {
                return true
            }
        }

        // 4) Last resort: scan for direct cdn.playdramaflix.com/streams/ URLs or embed iframes
        var found = false
        val cdnMatches = Regex(
            """https?:\\/\\/cdn\.playdramaflix\.com\\/streams\\/[^"'\s<>\\]+\.(?:mp4|m3u8)(?:\?[^"'\s<>\\]*)?|https?://cdn\.playdramaflix\.com/streams/[^"'\s<>\\]+\.(?:mp4|m3u8)(?:\?[^"'\s<>\\]*)?""",
            RegexOption.IGNORE_CASE
        ).findAll(html)
            .map { it.value.replace("\\/", "/").replace("&amp;", "&").trim() }
            .distinct()
            .toList()

        val langSuffix = if (!langHint.isNullOrBlank()) " [$langHint]" else ""
        if (cdnMatches.size == 1) {
            val streamUrl = cdnMatches.first()
            val isM3u8 = streamUrl.contains(".m3u8", ignoreCase = true)
            if (emitLink(
                    callback = callback,
                    streamName = "PlayDramaFlix$langSuffix - Direct",
                    url = streamUrl,
                    isM3u8 = isM3u8,
                    headers = mapOf(
                        "User-Agent" to playDramaUserAgent,
                        "Referer" to "https://player.playdramaflix.com/",
                        "Origin" to "https://player.playdramaflix.com"
                    )
                )
            ) {
                return true
            }
        }

        val embedUrls = linkedSetOf<String>()
        doc.select("iframe[src], iframe[data-src]").forEach { iframe ->
            val src = iframe.attr("src").ifBlank { iframe.attr("data-src") }.trim()
            if (src.isNotBlank() && !src.contains("ads", ignoreCase = true)) {
                embedUrls.add(resolveRelativeUrl(activeUrl, src))
            }
        }

        val serverTag = if (!langHint.isNullOrBlank()) "PlayDramaFlix [$langHint]" else "PlayDramaFlix"
        for (embedUrl in embedUrls) {
            if (embedUrl.contains("player.playdramaflix.com", ignoreCase = true)) {
                if (extractPlayDramaEmbed(embedUrl, activeUrl, subtitleCallback, callback, langHint)) {
                    found = true
                }
            } else {
                if (processSingleServerLink(embedUrl, "$name - $serverTag", activeUrl, subtitleCallback, callback)) {
                    found = true
                }
            }
        }

        return found
    }

    private suspend fun extractPlayDramaEmbed(
        embedUrl: String,
        pageReferer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        langHint: String? = null
    ): Boolean {
        val embedHeaders = mapOf(
            "User-Agent" to playDramaUserAgent,
            "Referer" to pageReferer
        )

        val response = runCatching { app.get(embedUrl, headers = embedHeaders) }.getOrNull() ?: return false
        val rawHtml = response.text
        val doc = response.document

        val embedOrigin = getOrigin(embedUrl).ifBlank { "https://player.playdramaflix.com" }
        val streamHeaders = mapOf(
            "User-Agent" to playDramaUserAgent,
            "Referer" to "$embedOrigin/",
            "Origin" to embedOrigin
        )

        val foundStreams = linkedSetOf<String>()
        val foundSubs = linkedSetOf<Pair<String, String>>()

        fun scanTextForMedia(text: String) {
            val normalized = text
                .replace("\\/", "/")
                .replace("&amp;", "&")
                .replace("\\u0026", "&")

            Regex(
                """https?://[^"'\s<>\\]+\.(?:m3u8|mp4)(?:\?[^"'\s<>\\]*)?""",
                RegexOption.IGNORE_CASE
            ).findAll(normalized).forEach { match ->
                val u = match.value.trim().trimEnd(',', ';', ')', ']', '}')
                if (!isPlayDramaDecoyMedia(u)) {
                    foundStreams.add(u)
                }
            }

            Regex(
                """(?:file|src|source|hlsUrl|videoUrl|streamUrl|playlist|raw_url)\s*[:=]\s*["']([^"']+\.(?:m3u8|mp4)[^"']*)["']""",
                RegexOption.IGNORE_CASE
            ).findAll(normalized).forEach { match ->
                val raw = match.groupValues[1].trim()
                if (raw.isNotBlank() && !isPlayDramaDecoyMedia(raw)) {
                    foundStreams.add(resolveRelativeUrl(embedUrl, raw))
                }
            }

            Regex(
                """https?://[^"'\s<>\\]+\.(?:vtt|srt)(?:\?[^"'\s<>\\]*)?""",
                RegexOption.IGNORE_CASE
            ).findAll(normalized).forEach { match ->
                foundSubs.add("Subtitle" to match.value.trim())
            }
        }

        // 1) Direct <video>/<source> and <track> tags
        doc.select("video source[src], video[src]").forEach { el ->
            val src = el.attr("src").trim()
            if (src.isNotBlank() && !isPlayDramaDecoyMedia(src)) {
                foundStreams.add(resolveRelativeUrl(embedUrl, src))
            }
        }

        doc.select("track[src]").forEach { track ->
            val src = track.attr("src").trim()
            if (src.isNotBlank()) {
                val label = track.attr("label").ifBlank { track.attr("srclang").ifBlank { "Subtitle" } }
                foundSubs.add(label to resolveRelativeUrl(embedUrl, src))
            }
        }

        // 2) Scan raw HTML + unpacked JS + Base64 chunks
        val unpackedA = runCatching { getAndUnpack(rawHtml) }.getOrDefault("")
        val unpackedB = runCatching { JsUnpacker(rawHtml).unpack().orEmpty() }.getOrDefault("")
        val combinedBuilder = StringBuilder("$rawHtml\n$unpackedA\n$unpackedB")

        Regex("""["']([A-Za-z0-9+/=]{40,})["']""").findAll(rawHtml).forEach { b64Match ->
            runCatching {
                val decoded = String(Base64.decode(b64Match.groupValues[1], Base64.DEFAULT))
                if (decoded.contains("http") || decoded.contains(".m3u8") || decoded.contains(".mp4")) {
                    combinedBuilder.append("\n").append(decoded)
                }
            }
        }

        val combinedText = combinedBuilder.toString()
        scanTextForMedia(combinedText)

        // 2b) If no direct media yet, probe any JSON/API fetch URLs inside the embed script
        if (foundStreams.isEmpty()) {
            val apiMatches = Regex(
                """(?:fetch|axios\.get|url\s*[:=])\s*\(?\s*["']((?:https?://[^"']+|/(?:api|ajax|stream|video|source|embed)[^"']+))["']""",
                RegexOption.IGNORE_CASE
            ).findAll(combinedText)
                .map { resolveRelativeUrl(embedUrl, it.groupValues[1]) }
                .filter { !it.contains("tracker", ignoreCase = true) && !it.contains("analytics", ignoreCase = true) }
                .distinct()
                .take(3)
                .toList()

            for (apiEndpoint in apiMatches) {
                runCatching {
                    val apiBody = app.get(
                        apiEndpoint,
                        headers = streamHeaders + mapOf("Accept" to "application/json, text/plain, */*")
                    ).text
                    scanTextForMedia(apiBody)
                }
            }
        }

        foundSubs.distinctBy { it.second }.forEach { (label, subUrl) ->
            subtitleCallback.invoke(newSubtitleFile(label, subUrl))
        }

        val langSuffix = if (!langHint.isNullOrBlank()) " [$langHint]" else ""
        var emitted = false
        foundStreams.forEach { streamUrl ->
            val isM3u8 = streamUrl.contains(".m3u8", ignoreCase = true)
            val qInt = when {
                streamUrl.contains("2160", ignoreCase = true) -> Qualities.P2160.value
                streamUrl.contains("1080", ignoreCase = true) -> Qualities.P1080.value
                streamUrl.contains("720", ignoreCase = true) -> Qualities.P720.value
                streamUrl.contains("480", ignoreCase = true) -> Qualities.P480.value
                else -> Qualities.Unknown.value
            }
            if (emitLink(
                    callback = callback,
                    streamName = if (isM3u8) "PlayDramaFlix$langSuffix HLS" else "PlayDramaFlix$langSuffix MP4",
                    url = streamUrl,
                    isM3u8 = isM3u8,
                    headers = streamHeaders,
                    quality = qInt
                )
            ) {
                emitted = true
            }
        }

        // 3) Nested iframe fallback inside embed page
        if (!emitted) {
            doc.select("iframe[src], iframe[data-src]").forEach { iframe ->
                val nested = iframe.attr("src").ifBlank { iframe.attr("data-src") }.trim()
                if (nested.isNotBlank() && !nested.contains("ads", ignoreCase = true)) {
                    val resolvedNested = resolveRelativeUrl(embedUrl, nested)
                    if (processSingleServerLink(resolvedNested, "$name - PlayDramaFlix$langSuffix", embedUrl, subtitleCallback, callback)) {
                        emitted = true
                    }
                }
            }
        }

        return emitted
    }

    private suspend fun loadPlayDramaServersByTitle(
        title: String,
        year: Int?,
        isSeries: Boolean,
        season: Int,
        episode: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
        fromDashReels: Boolean = false
    ): Boolean {
        return try {
            val trimmed = cleanPlayDramaTitle(title)
            if (trimmed.isBlank()) return false

            val alphaQuery = tokenize(trimmed).joinToString(" ")
            val shortQuery = tokenize(trimmed).take(3).joinToString(" ")
            val searchQueries = listOf(trimmed, alphaQuery, shortQuery)
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()

            data class PdCandidate(
                val url: String,
                val rawTitle: String,
                val lang: String,
                val type: String,
                val year: Int?
            )

            val candidates = LinkedHashMap<String, PdCandidate>()

            for (q in searchQueries) {
                val encoded = URLEncoder.encode(q, "UTF-8")

                // 1) Fast JSON Live Search
                runCatching {
                    val jsonText = app.get(
                        "$playDramaMainUrl/ajax/live_search.php?q=$encoded",
                        headers = playDramaHeaders + mapOf("X-Requested-With" to "XMLHttpRequest")
                    ).text
                    val root = JSONObject(jsonText)
                    if (root.optString("status") == "success") {
                        val arr = root.optJSONArray("results") ?: JSONArray()
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val slug = obj.optString("slug").trim().trimStart('/')
                            val t = obj.optString("title").trim()
                            if (slug.isBlank() || t.isBlank()) continue
                            val itemUrl = "$playDramaMainUrl/$slug"
                            candidates.putIfAbsent(
                                itemUrl,
                                PdCandidate(
                                    url = itemUrl,
                                    rawTitle = t,
                                    lang = obj.optString("language").trim(),
                                    type = obj.optString("type").trim(),
                                    year = obj.optString("year").toIntOrNull()
                                )
                            )
                        }
                    }
                }

                // 2) Fallback HTML Search
                if (candidates.isEmpty()) {
                    runCatching {
                        val doc = app.get("$playDramaMainUrl/search?q=$encoded", headers = playDramaHeaders).document
                        doc.select("a.movie-card-item").forEach { el ->
                            val href = el.attr("href").trim()
                            val t = el.selectFirst("div.card-title-bottom")?.text()?.trim()
                                ?.ifBlank { el.attr("title").trim() }.orEmpty()
                            if (href.isBlank() || t.isBlank()) return@forEach
                            val langBadge = el.selectFirst("span.badge-dub-orange")?.text()?.trim().orEmpty()
                            val epText = el.selectFirst("div.overlay-episodes-text")?.text()?.trim().orEmpty()
                            val itemUrl = fixPlayDramaUrl(href)
                            candidates.putIfAbsent(
                                itemUrl,
                                PdCandidate(
                                    url = itemUrl,
                                    rawTitle = t,
                                    lang = langBadge,
                                    type = if (epText.equals("Movie", ignoreCase = true)) "movie" else "series",
                                    year = null
                                )
                            )
                        }
                    }
                }

                val hasExact = candidates.values.any { matchTitleScore(trimmed, cleanPlayDramaTitle(it.rawTitle)) >= 80.0 }
                if (hasExact) break
            }

            if (candidates.isEmpty()) return false

            val scored = candidates.values.mapNotNull { cand ->
                val candClean = cleanPlayDramaTitle(cand.rawTitle)
                var score = maxOf(
                    matchTitleScore(trimmed, candClean),
                    matchTitleScore(trimmed, cand.rawTitle)
                )
                if (score <= 0.0) return@mapNotNull null

                val candIsMovie = cand.type.equals("movie", ignoreCase = true)
                if (candIsMovie == !isSeries) score += 10.0
                if (year != null && cand.year != null && cand.year == year) score += 12.0
                if (cand.lang.contains("Hindi", ignoreCase = true) || cand.lang.contains("Dual", ignoreCase = true)) {
                    score += 6.0
                }
                if (isSeries && season > 1 &&
                    Regex("""(?:Season|S)\s*0*$season\b""", RegexOption.IGNORE_CASE).containsMatchIn(cand.rawTitle)
                ) {
                    score += 15.0
                }

                if (score >= 40.0) cand to score else null
            }.sortedByDescending { it.second }.take(2)

            if (scored.isEmpty()) return false

            var emittedAny = false
            for ((matched, _) in scored) {
                val baseItemUrl = matched.url.substringBefore("?")
                val epNum = episode.coerceAtLeast(1)
                // Always hit ?ep=1 when preferRangeMatch=true so episodeServersData loads even if epNum > bundled ep count
                val watchUrl = when {
                    !isSeries -> baseItemUrl
                    fromDashReels -> "$baseItemUrl?ep=1"
                    else -> "$baseItemUrl?ep=$epNum"
                }
                val langHint = matched.lang.takeIf { it.isNotBlank() }

                val ok = loadPlayDramaPageLinks(
                    pageUrl = watchUrl,
                    subtitleCallback = subtitleCallback,
                    callback = callback,
                    langHint = langHint,
                    targetEpNum = if (isSeries) epNum else null,
                    preferRangeMatch = fromDashReels
                )
                if (ok) emittedAny = true
            }

            emittedAny
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------
    // MAIN PAGE & SEARCH
    // ---------------------------------------------------------

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page == 1) com.lagradost.cloudstream3.CloudStreamApp.context?.let {
            com.hungrysturdy.support.CommunitySupport.onProviderOpened(it, "HindiDrama")
        }
        if (request.data.startsWith("dashreels://", ignoreCase = true)) {
            val tabId = request.data.substringAfter("dashreels://").trim()
            return getDashReelsMainPage(tabId, request.name)
        }

        if (isPlayDramaHost(request.data)) {
            return getPlayDramaMainPage(request.data, page, request.name)
        }

        if (request.data.startsWith(katMainUrl, ignoreCase = true)) {
            val katUrl = if (page == 1) {
                "${request.data.trimEnd('/')}/"
            } else {
                "${request.data.trimEnd('/')}/page/$page/"
            }
            val katDoc = app.get(katUrl, headers = katHeaders, interceptor = katCfKiller).document
            val katItems = katDoc.select("article.latest-card, article.post").mapNotNull { it.toKatSearchResult() }
            val hasNextKat = katDoc.select("div.pagination a.next, a.next.page-numbers").isNotEmpty()

            // Match Movies category with PlayDramaFlix Movies
            val isKatMovies = request.data.contains("/category/movies", ignoreCase = true)
            val pdMoviePair = if (isKatMovies) {
                withTimeoutOrNull(7_000L) {
                    runCatching { fetchPlayDramaListing("$playDramaMainUrl/movies", page, isMovieHint = true) }.getOrNull()
                }
            } else {
                null
            }

            val mergedItems = mergeCategoryItems(katItems, pdMoviePair?.first.orEmpty())
            val hasNext = hasNextKat || (pdMoviePair?.second == true)

            return newHomePageResponse(
                list = HomePageList(request.name, mergedItems, isHorizontalImages = false),
                hasNext = hasNext
            )
        }

        val url = if (page > 1) {
            if (request.data.contains("?")) "${request.data}&page=$page" else "${request.data}?page=$page"
        } else {
            request.data
        }
        val document = app.get(url, headers = defaultHeaders).document
        val home = mutableListOf<HomePageList>()

        if (page == 1 && request.data == "$mainUrl/") {
            val top10 = document.select("section.t10 .t10-item").mapNotNull { it.toTop10SearchResponse() }
            if (top10.isNotEmpty()) {
                home.add(HomePageList("Top 10 This Week", top10, isHorizontalImages = true))
            }
        }

        val gridItems = document.select(".grid .card").mapNotNull { it.toSearchResponse() }

        // Match shared categories (Latest Added, Korean Drama, Chinese Drama) with PlayDramaFlix
        val matchedPlayDramaUrl = when (request.data) {
            "$mainUrl/" -> "$playDramaMainUrl/series"
            "$mainUrl/Korean" -> "$playDramaMainUrl/series?cat=korean-drama"
            "$mainUrl/Chinese" -> "$playDramaMainUrl/series?cat=chinese-drama"
            else -> null
        }

        val pdPair = if (matchedPlayDramaUrl != null) {
            withTimeoutOrNull(7_000L) {
                runCatching { fetchPlayDramaListing(matchedPlayDramaUrl, page, isMovieHint = false) }.getOrNull()
            }
        } else {
            null
        }

        val mergedItems = mergeCategoryItems(gridItems, pdPair?.first.orEmpty())
        if (mergedItems.isNotEmpty()) {
            home.add(HomePageList(request.name, mergedItems, isHorizontalImages = false))
        }

        val hasNext = document.selectFirst(".pager a:contains(Next), .pager a:contains(»)") != null ||
            (pdPair?.second == true)
        return newHomePageResponse(home, hasNext)
    }

    private fun Element.toKatSearchResult(): SearchResponse? {
        val titleElement = this.selectFirst("h3.latest-title a, h2.entry-title a") ?: return null
        val rawTitle = titleElement.text().trim()
        val title = cleanKatTitle(rawTitle)
        val href = fixUrlNull(titleElement.attr("href")) ?: return null

        val imgElement = this.selectFirst("div.latest-poster img, img")
        val posterUrl = fixUrlNull(
            imgElement?.attr("src")?.takeIf { it.isNotBlank() }
                ?: imgElement?.attr("data-src")
        )

        val isMovie = rawTitle.contains("Movie", ignoreCase = true) || href.contains("movie", ignoreCase = true)
        return if (isMovie) {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
            }
        } else {
            newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                this.posterUrl = posterUrl
            }
        }
    }

    private fun cleanKatTitle(title: String): String {
        return title.replace(Regex("""\[.*?\]"""), "")
            .replace(Regex("""\(.*?Dubbed.*?\)""", RegexOption.IGNORE_CASE), "")
            .replace("| Complete", "", ignoreCase = true)
            .replace("– All Episodes", "", ignoreCase = true)
            .trim()
    }

    private fun Element.extractHref(): String? {
        val anchor = if (this.tagName() == "a") this else this.selectFirst("a")
        val rawHref = anchor?.attr("href")?.trim()
        return if (rawHref.isNullOrEmpty()) null else fixUrl(rawHref)
    }

    private fun Element.extractPoster(): String? {
        val img = this.selectFirst("img") ?: return null
        val src = img.attr("data-src").ifEmpty { img.attr("src") }
        return fixUrlNull(src)
    }

    private fun Element.toTop10SearchResponse(): SearchResponse? {
        val title = this.selectFirst("h3")?.text()?.trim() ?: return null
        val href = this.extractHref() ?: return null
        val posterUrl = this.extractPoster()
        val ratingText = this.selectFirst(".t10-rate")?.text()?.replace("★", "")?.trim()

        return newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
            this.posterUrl = posterUrl
            this.score = Score.from10(ratingText)
        }
    }

    private fun Element.toSearchResponse(): SearchResponse? {
        val title = this.selectFirst("h3")?.text()?.trim() ?: return null
        val href = this.extractHref() ?: return null
        val posterUrl = this.extractPoster()
        val pillType = this.selectFirst(".pill")?.text()?.trim()
        val isMovie = pillType.equals("Movie", ignoreCase = true)
        val ratingText = this.selectFirst(".rate")?.text()?.replace("★", "")?.trim()

        return if (isMovie) {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.score = Score.from10(ratingText)
            }
        } else {
            newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                this.posterUrl = posterUrl
                this.score = Score.from10(ratingText)
            }
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val hdResults = runCatching {
            val document = app.get("$mainUrl/search.php?q=$encodedQuery", headers = defaultHeaders).document
            document.select(".grid .card, .ac a.it").mapNotNull { el ->
                val anchor = if (el.tagName() == "a") el else el.selectFirst("a") ?: return@mapNotNull null
                val title = anchor.selectFirst("h3, .t")?.text()?.trim()
                    ?: anchor.attr("title").trim().ifEmpty { return@mapNotNull null }
                val rawHref = anchor.attr("href").trim()
                if (rawHref.isEmpty()) return@mapNotNull null
                val href = fixUrl(rawHref)
                val posterUrl = anchor.extractPoster()

                newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                    this.posterUrl = posterUrl
                }
            }
        }.getOrDefault(emptyList())

        val katResults = runCatching {
            val katDoc = app.get("$katMainUrl/?s=$encodedQuery", headers = katHeaders, interceptor = katCfKiller).document
            katDoc.select("article.latest-card, article.post").mapNotNull { it.toKatSearchResult() }
        }.getOrDefault(emptyList())

        val playDramaResults = runCatching {
            searchPlayDrama(query.trim())
        }.getOrDefault(emptyList())

        val dashResults = runCatching {
            searchDashReels(query.trim())
        }.getOrDefault(emptyList())

        return (hdResults + katResults + playDramaResults + dashResults).distinctBy { it.url }
    }

    // ---------------------------------------------------------
    // LOAD (HindiDrama + KatDrama + DashReels)
    // ---------------------------------------------------------

    private fun isKatSupportedHost(href: String): Boolean {
        val lower = href.lowercase()
        return lower.contains("hubcloud") ||
            lower.contains("gamerxyt") ||
            lower.contains("gdflix") ||
            lower.contains("filebee") ||
            lower.contains("goflix") ||
            lower.contains("pixeldrain") ||
            lower.contains("hbplay.pages.dev") ||
            lower.contains("fuckingfast.net") ||
            lower.contains("drive.google.com") ||
            isDirectMediaUrl(lower)
    }

    private fun isDirectMediaUrl(url: String): Boolean {
        val path = url.substringBefore("?").substringBefore("#")
        return path.matches(Regex(".*\\.(m3u8|mpd|mp4|mkv|webm|m4v)$", RegexOption.IGNORE_CASE))
    }

    private fun extractKatCandidateUrl(el: Element): String {
        val raw = el.attr("href").ifEmpty {
            el.attr("data-href").ifEmpty {
                el.attr("data-url").ifEmpty {
                    Regex("""https?://[^\s"'<>]+""").find(el.attr("onclick"))?.value.orEmpty()
                }
            }
        }
        return raw.replace("&amp;", "&").trim()
    }

    private fun parseKatArchiveDocument(
        doc: Document,
        fallbackQuality: String,
        episodeMap: MutableMap<Int, MutableList<String>>
    ) {
        val contentRoot = doc.selectFirst("div.entry-content, article, main") ?: doc.body()
        var currentEp = 1
        var currentQuality = fallbackQuality

        val epRegex = Regex("""(?i)\b(?:episode|ep|e)\s*0*(\d+)\b""")
        val qualRegex = Regex("""(?i)\b(480p|720p|1080p|2160p)\b""")

        for (el in contentRoot.select("*")) {
            val ownText = el.ownText().trim()
            if (ownText.isNotEmpty() && ownText.length < 120 && el.tagName() != "a" && el.tagName() != "button") {
                val epMatch = epRegex.find(ownText)
                if (epMatch != null) {
                    val parsedEp = epMatch.groupValues[1].toIntOrNull()
                    if (parsedEp != null && parsedEp in 1..500) {
                        currentEp = parsedEp
                    }
                }
                val qMatch = qualRegex.find(ownText)
                if (qMatch != null) {
                    currentQuality = qMatch.groupValues[1]
                }
            }

            if (el.tagName() == "a" || el.tagName() == "button" || el.hasAttr("data-href") || el.hasAttr("data-url")) {
                val href = extractKatCandidateUrl(el)
                if (href.startsWith("http") && isKatSupportedHost(href)) {
                    val linkText = el.text().trim()
                    val epFromLink = epRegex.find(linkText)?.groupValues?.get(1)?.toIntOrNull() ?: currentEp
                    val qualFromLink = qualRegex.find(linkText)?.groupValues?.get(1) ?: currentQuality

                    episodeMap.getOrPut(epFromLink) { mutableListOf() }.add("$qualFromLink|$href")
                }
            }
        }

        if (episodeMap.isEmpty()) {
            Regex("""https?://[^\s"'<>\\]+(?:hubcloud|gamerxyt|gdflix|pixeldrain|goflix|hbplay\.pages\.dev|fuckingfast\.net)[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
                .findAll(contentRoot.html())
                .forEach { m ->
                    val clean = m.value.replace("&amp;", "&").replace("\\/", "/")
                    episodeMap.getOrPut(1) { mutableListOf() }.add("$fallbackQuality|$clean")
                }
        }
    }

    private suspend fun loadKatDramaPost(url: String): LoadResponse? {
        val document = app.get(url, headers = katHeaders, interceptor = katCfKiller).document
        val mainArticle = document.selectFirst("article.post, article, main, div.site-main, div.entry-content") ?: document

        val rawTitle = mainArticle.selectFirst("h1.entry-title, h1.post-title, h1")?.text()?.trim()
            ?: document.selectFirst("h1.entry-title, h1.post-title, h1")?.text()?.trim()
            ?: return null
        val title = cleanKatTitle(rawTitle)
        val pureName = title.replace(Regex("""\(\d{4}\)"""), "").trim()
        val year = Regex("""\((\d{4})\)""").find(rawTitle)?.groupValues?.get(1)?.toIntOrNull()

        val poster = fixUrlNull(
            document.selectFirst("meta[property=og:image]")?.attr("content")
                ?: mainArticle.selectFirst("img.poster-img")?.attr("src")
                ?: mainArticle.selectFirst("div.entry-content img")?.let { it.attr("src").ifEmpty { it.attr("data-src") } }
                ?: mainArticle.selectFirst("div.post-featured-image img, div.single-featured img, div.post-thumbnail img, .featured-image img, img.wp-post-image")?.attr("src")
        )

        val plot = mainArticle.selectFirst("div.entry-content p")?.text()?.trim()
            ?: document.selectFirst("meta[property=og:description]")?.attr("content")?.trim()

        val tags = document.select("div.tags a, a[rel=tag]").map { it.text().trim() }

        val episodeMap = mutableMapOf<Int, MutableList<String>>()
        val visitedArchives = mutableSetOf<String>()

        val archiveLinks = mainArticle.select("a[href], button[data-href], a[data-href]")
            .mapNotNull { el ->
                val href = extractKatCandidateUrl(el)
                val text = el.text().trim()
                if (href.startsWith("http") &&
                    !href.contains("t.me") &&
                    !href.contains("telegram") &&
                    !href.contains("whatsapp") &&
                    !href.contains("/category/") &&
                    !href.contains("/tag/") &&
                    !isKatSupportedHost(href) &&
                    (href.contains("dramashindi", true) ||
                        href.contains("/archives/", true) ||
                        href.contains("katworld", true) ||
                        text.contains("480p", true) ||
                        text.contains("720p", true) ||
                        text.contains("1080p", true) ||
                        text.contains("Download", true) ||
                        text.contains("Episode", true))
                ) {
                    href to text
                } else {
                    null
                }
            }

        if (archiveLinks.isNotEmpty()) {
            for ((archiveUrl, btnText) in archiveLinks) {
                if (!visitedArchives.add(archiveUrl)) continue
                val qualityLabel = Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE).find(btnText)?.groupValues?.get(1) ?: "HD"

                try {
                    val archiveDoc = app.get(archiveUrl, headers = katHeaders, interceptor = katCfKiller).document
                    parseKatArchiveDocument(archiveDoc, qualityLabel, episodeMap)
                } catch (_: Exception) {
                }
            }
        }

        if (episodeMap.isEmpty()) {
            parseKatArchiveDocument(document, "HD", episodeMap)
        }

        val isMovie = (rawTitle.contains("Movie", ignoreCase = true) || url.contains("movie", ignoreCase = true)) && episodeMap.size <= 1

        val episodes = episodeMap.entries.sortedBy { it.key }.map { (epNum, linkList) ->
            val uniqueLinks = linkList.distinct()
            val qualities = uniqueLinks.map { it.substringBefore("|") }.distinct().joinToString(" • ")
            val epPayload = JSONObject().apply {
                put("katLinks", uniqueLinks.joinToString(";;;"))
                put("title", pureName)
                put("year", year ?: 0)
                put("isSeries", !isMovie)
                put("season", 1)
                put("episode", epNum)
            }.toString()

            newEpisode(epPayload) {
                this.name = "Episode $epNum [$qualities]"
                this.episode = epNum
                this.posterUrl = poster
            }
        }

        return if (isMovie) {
            val movieLinks = episodes.firstOrNull()?.data ?: JSONObject().apply {
                put("katLinks", url)
                put("title", pureName)
                put("year", year ?: 0)
                put("isSeries", false)
                put("season", 0)
                put("episode", 0)
            }.toString()

            newMovieLoadResponse(title, url, TvType.Movie, movieLinks) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.year = year
            }
        } else {
            val finalEpisodes = episodes.ifEmpty {
                listOf(
                    newEpisode(
                        JSONObject().apply {
                            put("katLinks", url)
                            put("title", pureName)
                            put("year", year ?: 0)
                            put("isSeries", true)
                            put("season", 1)
                            put("episode", 1)
                        }.toString()
                    ) {
                        this.name = "Episode 1"
                        this.episode = 1
                        this.posterUrl = poster
                    }
                )
            }
            newTvSeriesLoadResponse(title, url, TvType.AsianDrama, finalEpisodes) {
                this.posterUrl = poster
                this.plot = plot
                this.tags = tags
                this.year = year
            }
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        if (url.startsWith(dashReelsUrl, ignoreCase = true)) {
            return loadDashReelsShow(url)
        }

        if (url.startsWith(katMainUrl, ignoreCase = true)) {
            return loadKatDramaPost(url)
        }

        if (isPlayDramaHost(url)) {
            return loadPlayDramaPost(url)
        }

        val document = app.get(url, headers = defaultHeaders).document

        val title = document.selectFirst("h1")?.text()
            ?.substringBefore("– Episode")
            ?.substringBefore("- Episode")
            ?.trim()
            ?: document.selectFirst(".dcard h3")?.text()?.trim()
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")
                ?.removePrefix("Watch ")
                ?.substringBefore(" Episode ")
                ?.substringBefore(" Hindi Dubbed")
                ?.substringBefore("|")
                ?.trim()
            ?: return null

        val poster = fixUrlNull(
            document.selectFirst("img[src*='themoviedb.org'], .dcard img, .poster img")?.let {
                it.attr("data-src").ifEmpty { it.attr("src") }
            } ?: document.selectFirst("meta[property=og:image]")?.attr("content")
        )

        val description = document.selectFirst(".about p")?.text()?.trim()
            ?: document.selectFirst("meta[name=description]")?.attr("content")?.trim()

        val genreTags = document.select(".meta .chip:not(.star), .genres a")
            .map { it.text().trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.contains("views", ignoreCase = true) &&
                    !it.matches(Regex("""^\d{4}$""")) &&
                    !it.matches(Regex("""^\d+h.*"""))
            }

        val episodes = document.select(".eplist ul li a, a[href*='/hindi-dubbed/watch-']").mapNotNull { el ->
            val anchor = if (el.tagName() == "a") el else el.selectFirst("a") ?: return@mapNotNull null
            val rawHref = anchor.attr("href").trim()
            if (rawHref.isEmpty() || rawHref.contains("/hindi-dubbed-online/")) return@mapNotNull null
            val epHref = fixUrl(rawHref)

            val epTitle = anchor.text().trim().ifEmpty { "Episode" }
            val epNum = Regex("""(?:Episode|Ep|E|e)\s*(\d+)""")
                .find(epTitle)
                ?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""-e(\d+)""").find(epHref)?.groupValues?.get(1)?.toIntOrNull()

            newEpisode(epHref) {
                this.name = epTitle
                this.episode = epNum
                this.posterUrl = poster
            }
        }.distinctBy { it.data }

        return if (episodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, TvType.AsianDrama, episodes) {
                this.posterUrl = poster
                this.plot = description
                this.tags = genreTags
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = description
                this.tags = genreTags
            }
        }
    }

    // ---------------------------------------------------------
    // TITLE BRANDING & LINK EMISSION HELPERS
    // ---------------------------------------------------------

    private fun formatServerTitle(label: String): String {
        val clean = label.trim()
        return when {
            clean.isEmpty() -> name
            clean.startsWith(name, ignoreCase = true) -> clean
            else -> "$name - $clean"
        }
    }

    private fun wrapCallbackWithHindiDrama(
        callback: (ExtractorLink) -> Unit
    ): (ExtractorLink) -> Unit = { link ->
        val brandedName = formatServerTitle(link.name.ifBlank { link.source })
        val wrappedLink = runBlocking {
            newExtractorLink(
                source = name,
                name = brandedName,
                url = link.url,
                type = link.type
            ) {
                this.referer = link.referer
                this.quality = link.quality
                this.headers = link.headers
                this.extractorData = link.extractorData
            }
        }
        callback.invoke(wrappedLink)
    }

    private suspend fun emitLink(
        callback: (ExtractorLink) -> Unit,
        streamName: String,
        url: String,
        isM3u8: Boolean,
        isDash: Boolean = false,
        headers: Map<String, String> = emptyMap(),
        quality: Int = Qualities.Unknown.value
    ): Boolean {
        if (url.isBlank()) return false
        val linkType = when {
            isDash || url.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
            isM3u8 || url.contains(".m3u8", ignoreCase = true) -> ExtractorLinkType.M3U8
            else -> ExtractorLinkType.VIDEO
        }
        callback.invoke(
            newExtractorLink(
                source = name,
                name = formatServerTitle(streamName),
                url = url,
                type = linkType
            ) {
                this.referer = headers["Referer"] ?: headers["referer"] ?: mainUrl
                this.headers = headers
                this.quality = quality
            }
        )
        return true
    }

    private fun shortServerTitle(server: String, rawLang: String? = null, rawQuality: String? = null): String {
        val langTag = shortLangTag(rawLang)
        val qTag = normalizeQualityLabel(rawQuality)
        val base = buildString {
            append(server.trim())
            if (langTag.isNotEmpty()) append(" [$langTag]")
            if (qTag.isNotEmpty()) append(" $qTag")
        }
        return formatServerTitle(base)
    }

    private fun shortLangTag(raw: String?): String {
        val v = raw?.trim()?.lowercase().orEmpty()
        if (v.isEmpty() || v == "original" || v == "audio" || v == "unknown") return ""
        return when {
            v.contains("hindi") || v == "hi" || v == "hin" -> "HI"
            v.contains("english") || v == "en" || v == "eng" -> "EN"
            v.contains("korean") || v.contains("korea") || v == "ko" || v == "kor" -> "KO"
            v.contains("tamil") || v == "ta" || v == "tam" -> "TA"
            v.contains("telugu") || v == "te" || v == "tel" -> "TE"
            v.contains("malayalam") || v == "ml" || v == "mal" -> "ML"
            v.contains("kannada") || v == "kn" || v == "kan" -> "KN"
            v.contains("japanese") || v.contains("japan") || v == "ja" || v == "jp" -> "JA"
            v.contains("chinese") || v.contains("mandarin") || v == "zh" -> "ZH"
            v.contains("turkish") || v == "tr" -> "TR"
            v.contains("spanish") || v == "es" -> "ES"
            v.contains("french") || v == "fr" -> "FR"
            v.contains("multi") || v == "dual" -> "MULTI"
            v.length <= 4 -> v.uppercase()
            else -> v.take(3).uppercase()
        }
    }

    private fun normalizeQualityLabel(raw: String?): String {
        val clean = raw?.trim()?.lowercase().orEmpty()
        return when {
            clean.contains("2160") || clean.contains("2021") || clean.contains("4k") || clean.contains("uhd") -> "2160p"
            clean.contains("1440") || clean.contains("2k") -> "1440p"
            clean.contains("1080") || clean.contains("fhd") -> "1080p"
            clean.contains("720") || clean.contains("hd") -> "720p"
            clean.contains("480") || clean.contains("sd") -> "480p"
            else -> "720p"
        }
    }

    // ---------------------------------------------------------
    // URL & HOST HELPERS
    // ---------------------------------------------------------

    private fun getOrigin(url: String): String {
        return try {
            val uri = URI(url)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            mainUrl
        }
    }

    private fun resolveRelativeUrl(baseUrl: String, rawPath: String): String {
        val cleaned = rawPath
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .trim()

        if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
            return cleaned
        }

        return try {
            URI(baseUrl).resolve(cleaned).toString()
        } catch (_: Exception) {
            cleaned
        }
    }

    private fun normalizeStreamTapeUrl(rawUrl: String): String {
        val streamTapeMirrors = listOf(
            "streamtape.to",
            "streamtape.net",
            "streamtape.xyz",
            "shavetape.cash",
            "strcloud.link",
            "strtape.tech",
            "stape.fun"
        )
        var updated = rawUrl
        for (mirror in streamTapeMirrors) {
            if (updated.contains(mirror, ignoreCase = true)) {
                updated = updated.replace(mirror, "streamtape.com", ignoreCase = true)
            }
        }
        return updated.replace("streamtape.com/v/", "streamtape.com/e/", ignoreCase = true)
    }

    private fun isXCloudHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("xcloud") || lower.contains("xcloud1.space")
    }

    private fun isXCloudHlsUrl(url: String): Boolean {
        val lower = url.lowercase().substringBefore("#").substringBefore("?")
        return lower.contains(".workers.dev/hls/") ||
            lower.contains(".workers.dev/m3u8/") ||
            lower.endsWith(".m3u8")
    }

    private fun isTeraBoxHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("terabox") ||
            lower.contains("1024tera") ||
            lower.contains("teraboxapp") ||
            lower.contains("teraboxlink") ||
            lower.contains("terasharelink") ||
            lower.contains("4funbox") ||
            lower.contains("mirrobox") ||
            lower.contains("nephobox")
    }

    private fun isKatLogicHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("hubcloud") ||
            lower.contains("gamerxyt") ||
            lower.contains("gdflix") ||
            lower.contains("hbplay.pages.dev") ||
            lower.contains("fuckingfast.net") ||
            lower.contains("goflix.sbs")
    }

    private fun isIgnoredOrAdUrl(href: String): Boolean {
        val lower = href.lowercase()
        return !lower.startsWith("http") ||
            lower.contains("hindidrama.net") ||
            lower.contains("googletagmanager") ||
            lower.contains("cloudflare") ||
            lower.contains("bancadeltempoidea") ||
            lower.contains("themoviedb") ||
            lower.contains("googleapis") ||
            lower.contains("gstatic") ||
            lower.contains("jsdelivr") ||
            lower.contains("w3.org") ||
            lower.contains("ardance.org") ||
            lower.contains("invoke_layer") ||
            lower.contains("fifa2026") ||
            lower.contains("machb.org") ||
            lower.contains("viinyzfu.com") ||
            lower.contains("join4ra.com") ||
            lower.contains("werefilledwit.org") ||
            lower.contains("zeusy.wiki") ||
            lower.contains("/redir.php") ||
            lower.contains("/redir2.php") ||
            lower.contains("5gvci.com") ||
            lower.contains("llvpn.com") ||
            lower.contains("telegram") ||
            lower.contains("t.me/") ||
            lower.contains("whatsapp") ||
            lower.contains("facebook.com") ||
            lower.contains("twitter.com") ||
            lower.contains("instagram.com") ||
            (
                lower.contains("google.com") &&
                    !lower.contains("drive.google.com") &&
                    !lower.contains("docs.google.com") &&
                    !lower.contains("drive.usercontent.google.com") &&
                    !lower.contains("googleusercontent.com")
            )
    }

    private fun extractCodeParam(url: String): String? {
        val match = Regex("""[?&]code=([^&#]+)""", RegexOption.IGNORE_CASE).find(url)
            ?: return null
        return try {
            URLDecoder.decode(match.groupValues[1], "UTF-8").trim().ifBlank { null }
        } catch (_: Exception) {
            match.groupValues[1].trim().ifBlank { null }
        }
    }

    private suspend fun decodeSafelinkByCode(code: String, referer: String): String? {
        if (code.isBlank()) return null
        return try {
            val apiUrl = "https://safe.sohojgyan.com/api/decode/${URLEncoder.encode(code, "UTF-8")}"
            val jsonText = app.get(
                apiUrl,
                headers = defaultHeaders + mapOf("Accept" to "application/json, text/plain, */*"),
                referer = referer
            ).text

            val root = JSONObject(jsonText)
            if (root.optBoolean("success", false)) {
                val originalUrl = root.optJSONObject("data")
                    ?.optString("original_url", "")
                    ?.trim()
                if (!originalUrl.isNullOrBlank() && originalUrl.startsWith("http")) {
                    return resolveRelativeUrl(referer, originalUrl)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun extractTargetUrlFromHtml(html: String, baseUrl: String): String? {
        val b64Regex = Regex("""atob\(\s*["']([A-Za-z0-9+/=]{12,})["']\s*\)""")
        for (m in b64Regex.findAll(html)) {
            try {
                val decoded = String(Base64.decode(m.groupValues[1], Base64.DEFAULT)).trim()
                if (decoded.startsWith("http") && !isIgnoredOrAdUrl(decoded)) {
                    return decoded
                }
            } catch (_: Exception) {
            }
        }

        val jsUrlMatch = Regex(
            """(?:window\.location(?:\.href)?|location\.href|location\.replace|href\s*=|url\s*[:=])\s*["'](https?://[^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).findAll(html)
            .map { it.groupValues[1].replace("\\/", "/").replace("&amp;", "&").trim() }
            .firstOrNull { !isIgnoredOrAdUrl(it) }

        return if (!jsUrlMatch.isNullOrBlank()) resolveRelativeUrl(baseUrl, jsUrlMatch) else null
    }

    private suspend fun resolveIntermediateUrl(url: String): String {
        if (isXCloudHlsUrl(url) || isTeraBoxHost(url) || isKatLogicHost(url)) return url

        extractCodeParam(url)?.let { code ->
            decodeSafelinkByCode(code, url)?.let { decoded ->
                return resolveIntermediateUrl(decoded)
            }
        }

        var current = url
        var attempts = 0
        var sessionCookies = emptyMap<String, String>()
        val visited = mutableSetOf<String>()

        while (attempts < 8) {
            attempts++
            if (!visited.add(current)) break
            try {
                val resp = app.get(
                    current,
                    headers = defaultHeaders,
                    referer = "$mainUrl/",
                    cookies = sessionCookies,
                    allowRedirects = false
                )
                sessionCookies = sessionCookies + resp.cookies

                val location = resp.headers["location"] ?: resp.headers["Location"]
                if (!location.isNullOrEmpty()) {
                    val next = resolveRelativeUrl(current, location)
                    extractCodeParam(next)?.let { code ->
                        decodeSafelinkByCode(code, next)?.let { decoded ->
                            return resolveIntermediateUrl(decoded)
                        }
                    }
                    if (!isIgnoredOrAdUrl(next)) {
                        current = next
                        if (isXCloudHlsUrl(current) || isTeraBoxHost(current) || isKatLogicHost(current)) {
                            return current
                        }
                        continue
                    }
                }

                val html = resp.text
                val inlineCode = Regex("""[?&]code=([A-Za-z0-9_-]+)""").find(html)?.groupValues?.getOrNull(1)
                    ?: Regex("""safelink_code["']?\s*[,:]\s*["']([A-Za-z0-9_-]+)["']""").find(html)?.groupValues?.getOrNull(1)
                if (!inlineCode.isNullOrBlank()) {
                    decodeSafelinkByCode(inlineCode, current)?.let { decoded ->
                        return resolveIntermediateUrl(decoded)
                    }
                }

                val extracted = extractTargetUrlFromHtml(html, current)
                if (!extracted.isNullOrBlank() && !isIgnoredOrAdUrl(extracted)) {
                    current = extracted
                    if (isXCloudHlsUrl(current) || isTeraBoxHost(current) || isKatLogicHost(current)) {
                        return current
                    }
                    continue
                }

                val metaMatch = Regex(
                    """content\s*=\s*["'][0-9]+;\s*url=([^"']+)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html)
                if (metaMatch != null) {
                    val nextUrl = resolveRelativeUrl(current, metaMatch.groupValues[1])
                    if (!isIgnoredOrAdUrl(nextUrl)) {
                        current = nextUrl
                        if (isXCloudHlsUrl(current) || isTeraBoxHost(current) || isKatLogicHost(current)) {
                            return current
                        }
                        continue
                    }
                }

                break
            } catch (_: Exception) {
                break
            }
        }

        return current
    }

    // ---------------------------------------------------------
    // LOAD LINKS (ALL MERGED SERVERS -> TITLED: HindiDrama)
    // ---------------------------------------------------------

    private data class ResolvedMediaQuery(
        val mediaType: String,
        val tmdbId: Int,
        val title: String,
        val season: Int,
        val episode: Int,
        val releaseYear: Int?
    )

    private suspend fun findTmdbId(title: String, year: Int?, isSeries: Boolean): Int {
        return try {
            val typePath = if (isSeries) "tv" else "movie"
            val yearParam = if (year != null && year > 1900) {
                if (isSeries) "&first_air_date_year=$year" else "&year=$year"
            } else {
                ""
            }
            val url = "$tmdbBase/search/$typePath?api_key=$tmdbApiKey&query=${urlEncode(title)}$yearParam"
            val resObj = JSONObject(app.get(url).text)
            val results = resObj.optJSONArray("results")
            if (results != null && results.length() > 0) {
                return results.getJSONObject(0).optInt("id", 0)
            }
            if (yearParam.isNotEmpty()) {
                val fallbackUrl = "$tmdbBase/search/$typePath?api_key=$tmdbApiKey&query=${urlEncode(title)}"
                val fallbackObj = JSONObject(app.get(fallbackUrl).text)
                val fallbackResults = fallbackObj.optJSONArray("results")
                if (fallbackResults != null && fallbackResults.length() > 0) {
                    return fallbackResults.getJSONObject(0).optInt("id", 0)
                }
            }
            0
        } catch (_: Exception) {
            0
        }
    }

    private fun extractOnclickUrl(onclickAttr: String): String? {
        if (onclickAttr.isBlank()) return null
        val match = Regex("""['"]((?:https?:)?//[^'"]+|/[^'"]+)['"]""").find(onclickAttr)
        return match?.groupValues?.getOrNull(1)
    }

    private fun extractServerUrlFromElement(el: Element): String? {
        val attrs = listOf("data-src", "data-url", "data-embed", "data-link", "data-video")
        for (attr in attrs) {
            val valStr = el.attr(attr).trim()
            if (valStr.isNotEmpty()) return valStr
        }
        return extractOnclickUrl(el.attr("onclick"))
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val brandedCallback = wrapCallbackWithHindiDrama(callback)
        val jsonPayload = runCatching { JSONObject(data) }.getOrNull()

        if (jsonPayload == null && isDirectMediaUrl(data.trim())) {
            val directUrl = data.trim()
            val directType = when {
                directUrl.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                directUrl.contains(".mpd", true) -> ExtractorLinkType.DASH
                else -> ExtractorLinkType.VIDEO
            }
            callback(
                newExtractorLink(
                    source = name,
                    name = "$name Direct",
                    url = directUrl,
                    type = directType
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = getQualityFromName(directUrl)
                }
            )
            return true
        }

        // 0. DashReels Short Reels -> BOTH DashReels + PlayDramaFlix servers
        if (jsonPayload != null && jsonPayload.has("dashShowId")) {
            val dashFound = AtomicBoolean(false)
            val dashTitle = jsonPayload.optString("title", "").trim()
            val dashSeq = jsonPayload.optInt("sequence", 1).coerceAtLeast(1)
            coroutineScope {
                launch {
                    val ok = withTimeoutOrNull(15_000L) {
                        runCatching { loadDashReelsLinks(jsonPayload, subtitleCallback, brandedCallback) }.getOrDefault(false)
                    } == true
                    if (ok) dashFound.set(true)
                }
                if (dashTitle.isNotBlank()) {
                    launch {
                        val ok = withTimeoutOrNull(15_000L) {
                            loadPlayDramaServersByTitle(
                                title = dashTitle,
                                year = null,
                                isSeries = true,
                                season = 1,
                                episode = dashSeq,
                                subtitleCallback = subtitleCallback,
                                callback = brandedCallback,
                                fromDashReels = true
                            )
                        } == true
                        if (ok) dashFound.set(true)
                    }
                }
            }
            return dashFound.get()
        }

        val foundAny = AtomicBoolean(false)
        var fromPlayDrama = false

        var cleanTitle = ""
        var year: Int? = null
        var seasonNum = 1
        var episodeNum: Int? = null
        var isSeries = false

        if ((jsonPayload != null && jsonPayload.has("playDramaUrl")) || isPlayDramaHost(data)) {
            fromPlayDrama = true
            val pdTargetUrl = (jsonPayload?.optString("playDramaUrl", "")?.takeIf { it.isNotBlank() } ?: data)
                .substringBefore("#")
            val pdPreloadedServers = jsonPayload?.optJSONArray("playDramaServers")
            val pdEpId = jsonPayload?.optInt("playDramaEpId", 0)?.takeIf { it > 0 }
            cleanTitle = jsonPayload?.optString("title", "")?.trim().orEmpty()
            year = jsonPayload?.optInt("year", 0)?.takeIf { it > 0 }
            isSeries = jsonPayload?.optBoolean("isSeries", pdTargetUrl.contains("?ep=", ignoreCase = true)) ?: pdTargetUrl.contains("?ep=", ignoreCase = true)
            val isShortReel = (jsonPayload?.optBoolean("isShortReel", false) == true) ||
                data.contains("#shortreel", ignoreCase = true)
            seasonNum = jsonPayload?.optInt("season", 1) ?: 1
            episodeNum = jsonPayload?.optInt("episode", 1)?.takeIf { it > 0 }
                ?: Regex("""[?&]ep=(\d+)""").find(pdTargetUrl)?.groupValues?.getOrNull(1)?.toIntOrNull()

            // PlayDramaFlix Short Reels -> BOTH PlayDramaFlix (direct CDN raw_url) + DashReels servers in parallel
            if (isShortReel) {
                coroutineScope {
                    launch {
                        val ok = withTimeoutOrNull(15_000L) {
                            loadPlayDramaPageLinks(
                                pageUrl = pdTargetUrl,
                                subtitleCallback = subtitleCallback,
                                callback = brandedCallback,
                                preloadedServers = pdPreloadedServers,
                                targetEpNum = episodeNum,
                                targetEpId = pdEpId
                            )
                        } == true
                        if (ok) foundAny.set(true)
                    }
                    if (cleanTitle.isNotBlank()) {
                        launch {
                            val ok = withTimeoutOrNull(15_000L) {
                                loadDashReelsServersByTitle(cleanTitle, episodeNum ?: 1, subtitleCallback, brandedCallback)
                            } == true
                            if (ok) foundAny.set(true)
                        }
                    }
                }
                return foundAny.get()
            }

            if (loadPlayDramaPageLinks(
                    pageUrl = pdTargetUrl,
                    subtitleCallback = subtitleCallback,
                    callback = brandedCallback,
                    preloadedServers = pdPreloadedServers,
                    targetEpNum = episodeNum,
                    targetEpId = pdEpId
                )
            ) {
                foundAny.set(true)
            }
        } else if (jsonPayload != null && jsonPayload.has("katLinks")) {
            cleanTitle = jsonPayload.optString("title", "").trim()
            year = jsonPayload.optInt("year", 0).takeIf { it > 0 }
            isSeries = jsonPayload.optBoolean("isSeries", false)
            seasonNum = jsonPayload.optInt("season", 1)
            episodeNum = jsonPayload.optInt("episode", 1)

            val items = jsonPayload.optString("katLinks", "").split(";;;").filter { it.isNotBlank() }
            items.amap { item ->
                val parts = item.split("|", limit = 2)
                val qualityStr = if (parts.size == 2) parts[0] else ""
                val rawUrl = if (parts.size == 2) parts[1] else parts[0]
                val targetUrl = rawUrl.replace("&amp;", "&").trim()

                if (isKatSupportedHost(targetUrl)) {
                    if (processSingleServerLink(targetUrl, "$name $qualityStr", "$katMainUrl/", subtitleCallback, brandedCallback)) {
                        foundAny.set(true)
                    }
                } else if (targetUrl.startsWith("http")) {
                    try {
                        val subDoc = app.get(targetUrl, headers = katHeaders, interceptor = katCfKiller).document
                        val extractedLinks = linkedSetOf<String>()

                        subDoc.select("a[href], button[data-href], a[data-href]").forEach { el ->
                            val cand = extractKatCandidateUrl(el)
                            if (cand.startsWith("http") && isKatSupportedHost(cand)) {
                                extractedLinks.add(cand)
                            }
                        }

                        if (extractedLinks.isEmpty()) {
                            Regex("""https?://[^\s"'<>\\]+(?:hubcloud|gamerxyt|gdflix|pixeldrain|goflix|hbplay\.pages\.dev|fuckingfast\.net)[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
                                .findAll(subDoc.html())
                                .forEach { m ->
                                    extractedLinks.add(m.value.replace("&amp;", "&").replace("\\/", "/"))
                                }
                        }

                        if (extractedLinks.isNotEmpty()) {
                            extractedLinks.toList().amap { srvUrl ->
                                if (processSingleServerLink(srvUrl, "$name $qualityStr", targetUrl, subtitleCallback, brandedCallback)) {
                                    foundAny.set(true)
                                }
                            }
                        } else if (loadExtractor(targetUrl, qualityStr, subtitleCallback, brandedCallback)) {
                            foundAny.set(true)
                        }
                    } catch (_: Exception) {
                        if (loadExtractor(targetUrl, qualityStr, subtitleCallback, brandedCallback)) {
                            foundAny.set(true)
                        }
                    }
                }
            }
        } else {
            // Standard HindiDrama page resolution
            val document = app.get(data, headers = defaultHeaders).document
            val pageHtml = document.html()

            val h1Text = document.selectFirst("h1")?.text()?.trim().orEmpty()
            val dcardText = document.selectFirst(".dcard h3")?.text()?.trim().orEmpty()
            val ogTitleText = document.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
            val rawHeading = h1Text.ifEmpty { dcardText.ifEmpty { ogTitleText } }

            cleanTitle = rawHeading
                .removePrefix("Watch ")
                .substringBefore("– Episode")
                .substringBefore("- Episode")
                .substringBefore(" Episode ")
                .substringBefore(" Hindi Dubbed")
                .substringBefore("|")
                .replace(Regex("""\(\d{4}\)"""), "")
                .replace(Regex("""\bSeason\s*\d+.*""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\bS\d{1,2}\b.*""", RegexOption.IGNORE_CASE), "")
                .trim()

            val chipYear = document.select(".meta .chip")
                .firstOrNull { it.text().trim().matches(Regex("""^\d{4}$""")) }
                ?.text()?.trim()?.toIntOrNull()
            year = Regex("""\((\d{4})\)""").find(rawHeading)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: chipYear

            seasonNum = Regex("""(?:Season|S)\s*0*(\d+)""", RegexOption.IGNORE_CASE)
                .find("$rawHeading $data")?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1

            episodeNum = Regex("""(?:Episode|Ep|E)\s*0*(\d+)""", RegexOption.IGNORE_CASE)
                .find(rawHeading)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: Regex("""-e0*(\d+)""", RegexOption.IGNORE_CASE).find(data)?.groupValues?.getOrNull(1)?.toIntOrNull()

            isSeries = episodeNum != null ||
                data.contains("/watch-", ignoreCase = true) ||
                document.select(".eplist ul li a").isNotEmpty()

            val iframeSrcAttr = document.selectFirst("#player iframe, iframe[src*='/embed/']")?.attr("src")?.trim()
            val regexEmbedSrc = Regex("""["']((?:https?:\\?/\\?/[^"'\s<>]+)?\\?/embed\\?/[^"'\s<>]+)["']""")
                .find(pageHtml)
                ?.groupValues?.getOrNull(1)
                ?.replace("\\/", "/")
            val internalEmbedSrc = if (!iframeSrcAttr.isNullOrEmpty()) iframeSrcAttr else regexEmbedSrc

            val playerPageUrl = if (!internalEmbedSrc.isNullOrEmpty()) fixUrl(internalEmbedSrc) else data
            val playerHtml = if (!internalEmbedSrc.isNullOrEmpty()) {
                app.get(
                    playerPageUrl,
                    referer = data,
                    headers = defaultHeaders + mapOf("Referer" to data)
                ).text
            } else {
                pageHtml
            }

            val playerDoc = Jsoup.parse(playerHtml, playerPageUrl)
            val serverList = linkedMapOf<String, String>()

            playerDoc.select(".srv, [data-src], [data-url], [data-embed], [data-link], [data-video]").forEach { el ->
                val sName = el.text().trim().ifEmpty { "Server" }
                val rawUrl = extractServerUrlFromElement(el)
                if (!rawUrl.isNullOrEmpty() && (rawUrl.startsWith("http") || rawUrl.startsWith("//") || rawUrl.startsWith("/"))) {
                    val fullUrl = fixUrl(rawUrl)
                    if (!fullUrl.contains("hindidrama.net/hindi-dubbed")) {
                        serverList[fullUrl] = formatServerTitle(sName)
                    }
                }
            }

            playerDoc.select("iframe").forEach { el ->
                val src = el.attr("data-src").ifEmpty { el.attr("src") }.trim()
                if (src.isNotEmpty() && !src.startsWith("about:")) {
                    serverList.putIfAbsent(fixUrl(src), formatServerTitle("Embed"))
                }
            }

            val urlRegex = Regex("""https?:\\?/\\?/[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}(?:\\?/[^"'\s<>\\]+)""")
            urlRegex.findAll(playerHtml).forEach { match ->
                val cleanUrl = match.value.replace("\\/", "/").replace("&amp;", "&").trim()
                if (!isIgnoredOrAdUrl(cleanUrl)) {
                    val hostLabel = try {
                        val host = URI(cleanUrl).host?.removePrefix("www.")?.substringBefore(".").orEmpty()
                        if (host.isNotEmpty()) host.replaceFirstChar { it.uppercase() } else "Server"
                    } catch (_: Exception) {
                        "Server"
                    }
                    serverList.putIfAbsent(cleanUrl, formatServerTitle(hostLabel))
                }
            }

            serverList.entries.toList().amap { (rawEmbedUrl, rawLabel) ->
                if (processSingleServerLink(rawEmbedUrl, rawLabel, playerPageUrl, subtitleCallback, brandedCallback)) {
                    foundAny.set(true)
                }
            }
        }

        // External Multi-Server Aggregation for both HindiDrama & KatDrama Category items
        if (cleanTitle.isNotBlank()) {
            val tmdbId = findTmdbId(cleanTitle, year, isSeries)
            val mediaQuery = ResolvedMediaQuery(
                mediaType = if (isSeries) "tv" else "movie",
                tmdbId = tmdbId,
                title = cleanTitle,
                season = seasonNum,
                episode = episodeNum ?: 1,
                releaseYear = year
            )

            coroutineScope {
                if (!fromPlayDrama) {
                    launch {
                        val ok = withTimeoutOrNull(15_000L) {
                            loadPlayDramaServersByTitle(cleanTitle, year, isSeries, seasonNum, episodeNum ?: 1, subtitleCallback, brandedCallback)
                        } == true
                        if (ok) foundAny.set(true)
                    }
                }
                if (isSeries) {
                    launch {
                        val ok = withTimeoutOrNull(12_000L) {
                            loadDashReelsServersByTitle(cleanTitle, episodeNum ?: 1, subtitleCallback, brandedCallback)
                        } == true
                        if (ok) foundAny.set(true)
                    }
                }
                launch {
                    val ok = withTimeoutOrNull(18_000L) {
                        loadSflixServers(cleanTitle, isSeries, seasonNum, episodeNum ?: 1, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(18_000L) {
                        loadOlaMoviesServers(cleanTitle, year, isSeries, seasonNum, episodeNum ?: 1, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(18_000L) {
                        loadIndia4MoviesServers(cleanTitle, year, isSeries, seasonNum, episodeNum ?: 1, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(22_000L) {
                        resolveScraperApi(mediaQuery, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(22_000L) {
                        resolveCastle(mediaQuery, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(18_000L) {
                        resolveNetMirror(mediaQuery, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(15_000L) {
                        resolveMxPlayer(mediaQuery, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(15_000L) {
                        resolveDramacool(mediaQuery, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(15_000L) {
                        resolveVixSrc(mediaQuery, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(18_000L) {
                        resolveRKMoviesByTitle(mediaQuery, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                launch {
                    val ok = withTimeoutOrNull(18_000L) {
                        resolvePrmoviesByTitle(mediaQuery, subtitleCallback, brandedCallback)
                    } == true
                    if (ok) foundAny.set(true)
                }
                if (!isSeries) {
                    launch {
                        val ok = withTimeoutOrNull(15_000L) {
                            resolveYouTube(mediaQuery, subtitleCallback, brandedCallback)
                        } == true
                        if (ok) foundAny.set(true)
                    }
                }
                launch {
                    withTimeoutOrNull(10_000L) {
                        fetchScraperSubtitles(mediaQuery, subtitleCallback)
                    }
                }
            }
        }

        return foundAny.get()
    }

    // ---------------------------------------------------------
    // SERVER ROUTER (KATDRAMA + DRAMAVERSE + STREAM-TAPE)
    // ---------------------------------------------------------

    private suspend fun processSingleServerLink(
        rawUrl: String,
        rawLabel: String,
        refererUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (isIgnoredOrAdUrl(rawUrl)) return false

        var emitted = false
        val emit: (ExtractorLink) -> Unit = {
            emitted = true
            callback(it)
        }

        if (isDirectMediaUrl(rawUrl)) {
            val directType = when {
                rawUrl.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                rawUrl.contains(".mpd", true) -> ExtractorLinkType.DASH
                else -> ExtractorLinkType.VIDEO
            }
            emit(
                newExtractorLink(
                    source = name,
                    name = "${formatServerTitle(rawLabel)} Direct",
                    url = rawUrl,
                    type = directType
                ) {
                    this.referer = refererUrl
                    this.quality = getQualityFromName(rawLabel)
                }
            )
            return true
        }

        if (isXCloudHlsUrl(rawUrl)) {
            return emitXCloudHls(rawUrl, xcloudStreamReferer, emit) || emitted
        }

        val resolvedUrl = if (isTeraBoxHost(rawUrl) || isKatLogicHost(rawUrl)) {
            rawUrl
        } else {
            resolveIntermediateUrl(rawUrl)
        }
        val embedUrl = normalizeStreamTapeUrl(resolvedUrl)
        val qualityStr = Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE)
            .find(rawLabel)?.groupValues?.get(1).orEmpty()
        val quality = getQualityFromName(qualityStr)
        val labeledServer = formatServerTitle(rawLabel)

        if (isXCloudHlsUrl(embedUrl)) {
            return emitXCloudHls(embedUrl, xcloudStreamReferer, emit) || emitted
        }

        if (isDirectMediaUrl(embedUrl)) {
            val directType = when {
                embedUrl.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                embedUrl.contains(".mpd", true) -> ExtractorLinkType.DASH
                else -> ExtractorLinkType.VIDEO
            }
            emit(
                newExtractorLink(
                    source = name,
                    name = "${formatServerTitle(rawLabel)} Direct",
                    url = embedUrl,
                    type = directType
                ) {
                    this.referer = refererUrl
                    this.quality = quality
                }
            )
            return true
        }

        return when {
            embedUrl.contains("player.playdramaflix.com", ignoreCase = true) -> {
                extractPlayDramaEmbed(embedUrl, refererUrl, subtitleCallback, emit) || emitted
            }

            embedUrl.contains("hubcloud", ignoreCase = true) ||
                embedUrl.contains("gamerxyt", ignoreCase = true) -> {
                KatServerLogic.extractHubCloudServers(embedUrl, qualityStr, emit)
                emitted
            }

            embedUrl.contains("gdflix", ignoreCase = true) -> {
                KatServerLogic.extractGdFlixServers(name, embedUrl, qualityStr, subtitleCallback, emit)
                emitted
            }

            embedUrl.contains("hbplay.pages.dev", ignoreCase = true) -> {
                KatServerLogic.extractHbPlay(embedUrl, quality, emit)
                emitted
            }

            embedUrl.contains("fuckingfast.net", ignoreCase = true) -> {
                KatServerLogic.extractFuckingFast(embedUrl, quality, emit)
                emitted
            }

            embedUrl.contains("goflix.sbs", ignoreCase = true) -> {
                KatServerLogic.extractGoFlixMirror(embedUrl, quality, subtitleCallback, emit)
                emitted
            }

            isXCloudHost(embedUrl) -> {
                extractXCloud(embedUrl, subtitleCallback, emit) ||
                    loadExtractor(embedUrl, refererUrl, subtitleCallback, emit) || emitted
            }

            isTeraBoxHost(embedUrl) -> {
                extractTeraBox(embedUrl, refererUrl, subtitleCallback, emit) || emitted
            }

            embedUrl.contains("pixeldrain", ignoreCase = true) -> {
                KatServerLogic.extractPixelDrain(embedUrl, quality, emit)
                extractPixeldrain(embedUrl, emit) || emitted
            }

            embedUrl.contains("drive.google.com", ignoreCase = true) ||
                embedUrl.contains("docs.google.com", ignoreCase = true) ||
                embedUrl.contains("drive.usercontent.google.com", ignoreCase = true) -> {
                extractGDrive(embedUrl, subtitleCallback, emit) || emitted
            }

            embedUrl.contains("googleusercontent.com", ignoreCase = true) ||
                embedUrl.contains("r2.dev", ignoreCase = true) -> {
                val directType = when {
                    embedUrl.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                    embedUrl.contains(".mpd", true) -> ExtractorLinkType.DASH
                    else -> ExtractorLinkType.VIDEO
                }
                emit(
                    newExtractorLink(
                        source = name,
                        name = "$labeledServer Direct",
                        url = embedUrl,
                        type = directType
                    )
                )
                emitted
            }

            else -> {
                val serverLabel = if (embedUrl.contains("streamtape.com", ignoreCase = true)) {
                    "$name - StreamTape"
                } else {
                    labeledServer
                }

                val extractorLoaded = loadExtractor(embedUrl, refererUrl, subtitleCallback, emit) ||
                    loadExtractor(embedUrl, "$mainUrl/", subtitleCallback, emit) ||
                    loadExtractor(embedUrl, null, subtitleCallback, emit)

                if (extractorLoaded) return true

                extractGenericFallback(embedUrl, serverLabel, refererUrl, emit) || emitted
            }
        }
    }

    // ---------------------------------------------------------
    // INDIA4MOVIES RESOLVER (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun loadIndia4MoviesServers(
        title: String,
        year: Int?,
        isSeries: Boolean,
        season: Int,
        episode: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val trimmed = title.trim()
            if (trimmed.isBlank()) return false

            val pathEncoded = URLEncoder.encode(trimmed, "UTF-8").replace("+", "%20")
            val queryEncoded = URLEncoder.encode(trimmed, "UTF-8")

            val primaryDoc = runCatching {
                app.get("$india4MoviesUrl/search/$pathEncoded/", referer = "$india4MoviesUrl/").document
            }.getOrNull()

            var articles = primaryDoc?.select("div.posts-wrapper article, article.post").orEmpty()
            if (articles.isEmpty()) {
                val fallbackDoc = runCatching {
                    app.get("$india4MoviesUrl/?s=$queryEncoded", referer = "$india4MoviesUrl/").document
                }.getOrNull()
                articles = fallbackDoc?.select("div.posts-wrapper article, article.post").orEmpty()
            }

            var bestHref: String? = null
            var bestScore = 0.0
            for (art in articles) {
                val linkEl = art.selectFirst("h2.blog-entry-title a")
                    ?: art.selectFirst("div.nv-post-thumbnail-wrap a")
                    ?: continue
                val href = fixUrlNull(linkEl.attr("href")) ?: continue
                val fullTitle = linkEl.text().trim().ifBlank { linkEl.attr("aria-label").trim() }
                if (fullTitle.isBlank()) continue

                val candClean = fullTitle.substringBefore("(").trim().ifBlank { fullTitle }
                var score = matchTitleScore(trimmed, candClean)
                if (score <= 0.0) continue

                val classes = art.attr("class")
                val candSeries = classes.contains("category-web-series") ||
                    classes.contains("category-tv-show") ||
                    fullTitle.contains("Season", ignoreCase = true)
                if (candSeries == isSeries) score += 10.0
                if (year != null && fullTitle.contains(year.toString())) score += 15.0
                if (isSeries && Regex("""(?:Season|S)\s*0*$season\b""", RegexOption.IGNORE_CASE).containsMatchIn(fullTitle)) {
                    score += 12.0
                }

                if (score > bestScore) {
                    bestScore = score
                    bestHref = href
                }
            }

            val postUrl = bestHref?.takeIf { bestScore >= 35.0 } ?: return false
            val doc = app.get(postUrl, referer = "$india4MoviesUrl/").document

            val buttons = doc.select("div.mp-section a.mp-btn").mapNotNull { a ->
                val href = a.attr("href").trim()
                val text = a.text().trim()
                if (href.isBlank() || href == "#" || text.contains("Encoding Process", ignoreCase = true)) {
                    null
                } else {
                    fixUrl(href) to text
                }
            }
            if (buttons.isEmpty()) return false

            val targetLinks = mutableListOf<String>()

            if (isSeries) {
                val viewButtons = buttons.filter { it.first.contains("multicloudlinks.com/view/", ignoreCase = true) }
                val fetchedViews = viewButtons.amap { (btnUrl, btnLabel) ->
                    val viewDoc = runCatching { app.get(btnUrl, referer = postUrl).document }.getOrNull()
                    Triple(btnUrl, btnLabel, viewDoc)
                }

                fetchedViews.forEach { (_, _, viewDoc) ->
                    if (viewDoc == null) return@forEach

                    val dirItems = viewDoc.select("div.directory-list a.dir-item")
                    if (dirItems.isNotEmpty()) {
                        dirItems.forEachIndexed { idx, item ->
                            val epHref = item.absUrl("href").ifBlank { item.attr("href").trim() }
                            if (epHref.isBlank() || epHref == "#") return@forEachIndexed
                            val epName = item.selectFirst("span.dir-text, div.dir-name")?.text()?.trim().orEmpty()
                            val epNum = Regex("""(?:Episode|Ep|E)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                                .find(epName)?.groupValues?.get(1)?.toIntOrNull() ?: (idx + 1)
                            if (epNum == episode) targetLinks.add(epHref)
                        }
                        return@forEach
                    }

                    val epBtns = viewDoc.select("a.premium-btn").filter { a ->
                        val href = a.absUrl("href").ifBlank { a.attr("href").trim() }
                        val text = a.selectFirst("div.btn-text-wrapper")?.text()?.trim() ?: a.text().trim()
                        href.contains("/view/", ignoreCase = true) ||
                            Regex("""(?:Episode|Ep)\s*\d+""", RegexOption.IGNORE_CASE).containsMatchIn(text)
                    }
                    epBtns.forEachIndexed { idx, a ->
                        val epHref = a.absUrl("href").ifBlank { a.attr("href").trim() }
                        if (epHref.isBlank() || epHref == "#") return@forEachIndexed
                        val epName = a.selectFirst("div.btn-text-wrapper")?.text()?.trim() ?: a.text().trim()
                        val epNum = Regex("""(?:Episode|Ep|E)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                            .find(epName)?.groupValues?.get(1)?.toIntOrNull() ?: (idx + 1)
                        if (epNum == episode) targetLinks.add(epHref)
                    }
                }

                if (targetLinks.isEmpty()) {
                    buttons.forEach { (btnUrl, btnLabel) ->
                        val epNum = Regex("""(?:Episode|Ep)[\s._-]*(\d+)""", RegexOption.IGNORE_CASE)
                            .find(btnLabel)?.groupValues?.get(1)?.toIntOrNull()
                        if (epNum == episode) targetLinks.add(btnUrl)
                    }
                }
            } else {
                targetLinks.addAll(buttons.map { it.first })
            }

            if (targetLinks.isEmpty()) return false

            var found = false
            targetLinks.distinct().amap { targetUrl ->
                when {
                    targetUrl.contains("multicloudlinks.com", ignoreCase = true) -> {
                        MultiCloudLinksExtractor().getUrl(targetUrl, india4MoviesUrl, subtitleCallback, callback)
                        found = true
                    }
                    targetUrl.contains("dlinstant.xyz", ignoreCase = true) -> {
                        DlInstantExtractor().getUrl(targetUrl, india4MoviesUrl, subtitleCallback, callback)
                        found = true
                    }
                    else -> {
                        if (loadExtractor(targetUrl, india4MoviesUrl, subtitleCallback, callback)) {
                            found = true
                        }
                    }
                }
            }

            found
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------
    // SFLIX MULTI-SERVER (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private data class SflixSubjectInfo(
        val subjectId: String,
        val detailPath: String,
        val dubs: JSONArray
    )

    private val sflixWebHeaders = mapOf(
        "Referer" to "$sflixUrl/",
        "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
        "Cookie" to sflixCookies,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    private suspend fun findSflixSubject(title: String): SflixSubjectInfo? {
        return try {
            val searchUrl = "$sflixUrl/search-result?keyword=${URLEncoder.encode(title, "UTF-8")}"
            val searchDoc = app.get(searchUrl, headers = sflixWebHeaders).document

            var bestHref: String? = null
            val links = searchDoc.select("a.video-item, a[href*='/detail/']")
            for (el in links) {
                val href = el.attr("href").takeIf { it.contains("/detail/") } ?: continue
                val cardTitle = el.selectFirst("h3.text, .video-name h3, .video-name, h3")?.text()?.trim()
                    ?: el.attr("title")
                if (cardTitle.contains(title, ignoreCase = true)) {
                    bestHref = href
                    break
                }
                if (bestHref == null) bestHref = href
            }

            if (bestHref == null) {
                val nuxtRaw = searchDoc.selectFirst("script#__NUXT_DATA__")?.data()
                if (!nuxtRaw.isNullOrEmpty()) {
                    val arr = JSONArray(nuxtRaw)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val tIdx = obj.optInt("title", -1)
                        val pIdx = obj.optInt("detailPath", -1)
                        if (tIdx >= 0 && pIdx >= 0) {
                            val t = arr.optString(tIdx)
                            val dp = arr.optString(pIdx)
                            val sid = obj.optInt("subjectId", -1).takeIf { it >= 0 }?.let { arr.optString(it) } ?: ""
                            if (t.contains(title, ignoreCase = true) && dp.isNotEmpty()) {
                                bestHref = if (sid.isNotEmpty()) "/detail/$dp?id=$sid" else "/detail/$dp"
                                break
                            }
                        }
                    }
                }
            }

            val detailUrl = bestHref?.let {
                if (it.startsWith("http")) it else "$sflixUrl${if (it.startsWith("/")) "" else "/"}$it"
            } ?: return null

            val detailDoc = app.get(detailUrl, headers = sflixWebHeaders).document
            var subjectId = Regex("""[?&]id=(\d+)""").find(detailUrl)?.groupValues?.get(1) ?: ""
            var detailPath = detailUrl.substringAfter("/detail/").substringBefore("?")
            val dubServers = JSONArray()

            val nuxtRaw = detailDoc.selectFirst("script#__NUXT_DATA__")?.data() ?: return null
            val nuxtArr = JSONArray(nuxtRaw)
            var rootObj: JSONObject? = null
            for (i in 0 until nuxtArr.length()) {
                val obj = nuxtArr.optJSONObject(i) ?: continue
                if (obj.has("subject") && obj.has("resource")) {
                    rootObj = obj
                    break
                }
            }

            val subjectObj = rootObj?.optInt("subject", -1)?.takeIf { it >= 0 }?.let { nuxtArr.optJSONObject(it) }
            if (subjectObj != null) {
                subjectObj.optInt("subjectId", -1).takeIf { it >= 0 }?.let {
                    val v = nuxtArr.optString(it)
                    if (v.isNotEmpty()) subjectId = v
                }
                subjectObj.optInt("detailPath", -1).takeIf { it >= 0 }?.let {
                    val v = nuxtArr.optString(it)
                    if (v.isNotEmpty()) detailPath = v
                }
                val dubsArr = subjectObj.optInt("dubs", -1).takeIf { it >= 0 }?.let { nuxtArr.optJSONArray(it) }
                if (dubsArr != null) {
                    for (d in 0 until dubsArr.length()) {
                        val dubObj = nuxtArr.optJSONObject(dubsArr.optInt(d, -1)) ?: continue
                        val dubId = dubObj.optInt("subjectId", -1).takeIf { it >= 0 }?.let { nuxtArr.optString(it) } ?: continue
                        val lanName = dubObj.optInt("lanName", -1).takeIf { it >= 0 }?.let { nuxtArr.optString(it) } ?: "Server ${d + 1}"
                        val dubPath = dubObj.optInt("detailPath", -1).takeIf { it >= 0 }?.let { nuxtArr.optString(it) } ?: detailPath
                        dubServers.put(JSONObject().apply {
                            put("name", lanName)
                            put("id", dubId)
                            put("path", dubPath)
                        })
                    }
                }
            }

            if (subjectId.isBlank()) return null
            SflixSubjectInfo(subjectId, detailPath, dubServers)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun loadSflixServers(
        title: String,
        isSeries: Boolean,
        season: Int,
        episode: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val info = findSflixSubject(title) ?: return false

        data class ServerEntry(val label: String, val id: String, val path: String)

        val servers = mutableListOf<ServerEntry>()
        servers.add(ServerEntry("Original", info.subjectId, info.detailPath))
        for (i in 0 until info.dubs.length()) {
            val d = info.dubs.optJSONObject(i) ?: continue
            val dId = d.optString("id")
            val dPath = d.optString("path").ifEmpty { info.detailPath }
            val dName = d.optString("name").ifEmpty { "Dub ${i + 1}" }
            if (dId.isNotEmpty() && servers.none { it.id == dId }) {
                servers.add(ServerEntry(dName, dId, dPath))
            } else if (dId == info.subjectId && servers.isNotEmpty()) {
                servers[0] = ServerEntry(dName, dId, dPath)
            }
        }

        val seParam = if (isSeries) season.coerceAtLeast(1) else 0
        val epParam = if (isSeries) episode.coerceAtLeast(1) else 0
        var anyFound = false
        val emittedUrls = mutableSetOf<String>()

        for (server in servers) {
            for (domain in sflixDomains) {
                try {
                    val playUrl = "$domain/wefeed-h5api-bff/subject/play?subjectId=${server.id}" +
                        "&se=$seParam&ep=$epParam&detailPath=${server.path}" +
                        "&streamSignType=1&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
                    val referer = "$sflixPlayerUrl/spa/videoPlayPage/movies/${server.path}?id=${server.id}&type=/movie/detail&lang=en"
                    val headers = mapOf(
                        "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                        "Referer" to referer,
                        "Origin" to sflixPlayerUrl,
                        "Accept" to "application/json",
                        "Cookie" to sflixCookies,
                        "x-client-info" to "{\"timezone\":\"Asia/Calcutta\"}",
                        "x-request-lang" to "en",
                        "x-vip-restrict" to "0",
                        "x-no-high-risk-restrict" to "0"
                    )

                    val resp = app.get(playUrl, headers = headers)
                    if (resp.code != 200) continue
                    val dataNode = mapper.readTree(resp.text).get("data") ?: continue

                    suspend fun emitStream(item: JsonNode, kind: String) {
                        val streamUrl = item.get("url")?.asText()?.takeUnless { it.isBlank() } ?: return
                        if (!emittedUrls.add(streamUrl)) return

                        val signCookie = item.get("signCookie")?.asText()?.takeUnless { it.isBlank() }
                        val signHeaderKey = item.get("signHeaderKey")?.asText()?.takeUnless { it.isBlank() } ?: "X-MB-Token"
                        val resolutions = item.get("resolutions")?.asText() ?: ""
                        val streamId = item.get("id")?.asText() ?: server.id

                        val isDash = kind == "DASH" || streamUrl.contains(".mpd", true)
                        val isHls = kind == "HLS" || streamUrl.contains(".m3u8", true)
                        val linkType = when {
                            isDash -> ExtractorLinkType.DASH
                            isHls -> ExtractorLinkType.M3U8
                            else -> ExtractorLinkType.VIDEO
                        }

                        val maxRes = resolutions.split(",")
                            .mapNotNull { it.trim().toIntOrNull() }
                            .maxOrNull() ?: 480

                        val qualityLabel = if (isDash && resolutions.contains(",")) {
                            "1080p/720p/480p Auto"
                        } else {
                            "${maxRes}p"
                        }

                        val streamHeaders = mutableMapOf(
                            "Origin" to sflixPlayerUrl,
                            "Referer" to "$sflixPlayerUrl/",
                            "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                            "Accept" to "*/*"
                        )
                        if (signCookie != null) {
                            streamHeaders[signHeaderKey] = signCookie
                            streamHeaders["Cookie"] = signCookie
                        }

                        anyFound = true
                        callback.invoke(
                            newExtractorLink(
                                source = name,
                                name = "$name - ${server.label} [$kind $qualityLabel]",
                                url = streamUrl,
                                type = linkType
                            ) {
                                this.referer = "$sflixPlayerUrl/"
                                this.headers = streamHeaders
                                this.quality = maxRes
                            }
                        )

                        loadSflixCaptions(streamId, server.label, server.id, subtitleCallback)
                    }

                    dataNode.get("dash")?.takeIf { it.isArray }?.forEach { emitStream(it, "DASH") }
                    dataNode.get("hls")?.takeIf { it.isArray }?.forEach { emitStream(it, "HLS") }
                    dataNode.get("streams")?.takeIf { it.isArray }?.forEach { emitStream(it, "MP4") }

                    if (anyFound) break
                } catch (_: Exception) {
                    continue
                }
            }
        }

        return anyFound
    }

    private suspend fun loadSflixCaptions(
        streamId: String,
        languageLabel: String,
        subjectId: String,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        val seen = HashSet<String>()
        try {
            val subLink = "https://api6.aoneroom.com/wefeed-mobile-bff/subject-api/get-stream-captions?subjectId=$subjectId&streamId=$streamId"
            val ts = System.currentTimeMillis()
            val secretBytes = JavaBase64.getDecoder().decode(String(JavaBase64.getDecoder().decode("NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw==")))
            val parsed = URI(subLink)
            val canonical = "GET\napplication/json\napplication/json\n\n$ts\n\n${parsed.path}?${parsed.rawQuery}"
            val mac = Mac.getInstance("HmacMD5")
            mac.init(SecretKeySpec(secretBytes, "HmacMD5"))
            val sig = "$ts|2|" + JavaBase64.getEncoder().encodeToString(mac.doFinal(canonical.toByteArray()))

            val subHeaders = mapOf(
                "user-agent" to modernUserAgent,
                "accept" to "application/json",
                "content-type" to "application/json",
                "x-client-token" to "$ts,${md5(ts.toString().reversed().toByteArray())}",
                "x-tr-signature" to sig,
                "x-client-info" to modernClientInfo,
                "x-client-status" to "0"
            )
            val subResponse = app.get(subLink, headers = subHeaders)
            val subRoot = mapper.readTree(subResponse.text).get("data")?.get("extCaptions")
            if (subRoot != null && subRoot.isArray) {
                for (caption in subRoot) {
                    val url = caption.get("url")?.asText()?.takeUnless { it.isBlank() } ?: continue
                    if (!seen.add(url)) continue
                    val rawLang = caption.get("lanName")?.asText()?.takeUnless { it.isBlank() }
                        ?: caption.get("language")?.asText()?.takeUnless { it.isBlank() }
                        ?: "English"
                    subtitleCallback.invoke(newSubtitleFile("$rawLang ($languageLabel)", url))
                }
            }
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------
    // OLAMOVIES & OM DRIVE SERVERS (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun loadOlaMoviesServers(
        title: String,
        year: Int?,
        isSeries: Boolean,
        season: Int,
        episode: Int,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val olaHeaders = mapOf(
                "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Referer" to "$olaMainUrl/"
            )

            val searchUrl = "$olaMainUrl/search?q=${URLEncoder.encode(title, "UTF-8")}"
            val searchDoc = app.get(searchUrl, headers = olaHeaders).document
            searchDoc.select("header, nav, aside, footer").remove()

            val postHref = searchDoc.select("main a[href*='/movies/'], main a[href*='/tv-series/'], main a[href*='/tv-shows/']")
                .firstOrNull { a ->
                    val txt = a.text().trim()
                    val matchesTitle = txt.contains(title, ignoreCase = true)
                    val matchesYear = year == null || txt.contains(year.toString())
                    val matchesType = if (isSeries) {
                        a.attr("href").contains("/tv-series/") || a.attr("href").contains("/tv-shows/")
                    } else {
                        a.attr("href").contains("/movies/")
                    }
                    matchesTitle && matchesYear && matchesType
                }?.attr("href")
                ?: searchDoc.selectFirst("main a[href*='/movies/'], main a[href*='/tv-series/'], main a[href*='/tv-shows/']")
                    ?.attr("href")
                ?: return false

            val postUrl = if (postHref.startsWith("http")) postHref else "$olaMainUrl${if (postHref.startsWith("/")) "" else "/"}$postHref"
            val postDoc = app.get(postUrl, headers = olaHeaders).document
            postDoc.select("header, nav, aside, footer").remove()

            val downloadSection = postDoc.selectFirst("#downloads") ?: postDoc.selectFirst("main") ?: postDoc
            val htmlText = downloadSection.html()
            var found = false

            val urlRegex = Regex("""https?://[^\s"'\\<>]+""")
            val allUrls = urlRegex.findAll(htmlText)
                .map { it.value.trimEnd('.', ',', ';', ')').replace("\\/", "/") }
                .distinct()
                .toList()

            for (target in allUrls) {
                when {
                    isDirectOlaVideoUrl(target) -> {
                        emitOlaDirectVideo(target, "$name - Direct", postUrl, callback)
                        found = true
                    }
                    target.contains("drive.olamovies.download/file/") -> {
                        if (resolveOlaDrivePage(target, subtitleCallback, callback)) found = true
                    }
                    !target.startsWith(olaMainUrl) &&
                        !isIgnoredOrAdUrl(target) &&
                        !target.contains("/sso-login") &&
                        !target.contains("youtube.com") &&
                        !target.contains("olam18plus") &&
                        !target.contains("rarbgdump") &&
                        !target.contains("graph.org") &&
                        !target.contains("imdb.com") -> {
                        if (processSingleServerLink(target, "$name - Server", postUrl, subtitleCallback, callback)) {
                            found = true
                        }
                    }
                }
            }

            found
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolveOlaDrivePage(
        driveUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val driveHeaders = mapOf(
            "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Referer" to "$olaMainUrl/"
        )
        val res = app.get(driveUrl, headers = driveHeaders)
        val body = res.text

        val fileId = driveUrl.substringAfter("/file/").substringBefore("?").substringBefore("#").trim()
        val fileName = Regex(""""fileName"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.get(1) ?: ""
        val fileSize = Regex(""""fileSize"\s*:\s*([0-9.]+)""").find(body)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

        if (fileId.isNotBlank()) {
            try {
                val payload = """{"fileId":"$fileId","fileSize":$fileSize,"fileName":"$fileName"}"""
                val progressRes = app.post(
                    "$olaDriveBaseUrl/api/file/cloud/progress",
                    headers = driveHeaders + mapOf(
                        "Referer" to driveUrl,
                        "Content-Type" to "application/json",
                        "Origin" to olaDriveBaseUrl
                    ),
                    requestBody = payload.toRequestBody("application/json".toMediaType())
                ).text

                extractOlaDirectUrls(progressRes).forEach { streamUrl ->
                    emitOlaDirectVideo(streamUrl, "$name - Fast Cloud", driveUrl, callback)
                    found = true
                }
            } catch (_: Exception) {
            }
        }

        extractOlaDirectUrls(body).forEach { streamUrl ->
            emitOlaDirectVideo(streamUrl, "$name - Drive", driveUrl, callback)
            found = true
        }

        val mirrorRegex = Regex(
            """https?://(?:[^\s"'\\<>]*(?:vikingfile|pixeldrain|gdflix|buzzheavier|gofile|hubcloud|gdlink|workers\.dev)[^\s"'\\<>]*)""",
            RegexOption.IGNORE_CASE
        )
        mirrorRegex.findAll(body).map { it.value.replace("\\/", "/") }.distinct().forEach { mirrorUrl ->
            if (processSingleServerLink(mirrorUrl, "$name - Mirror", driveUrl, subtitleCallback, callback)) {
                found = true
            }
        }

        return found
    }

    private fun extractOlaDirectUrls(text: String): List<String> {
        val directRegex = Regex(
            """https?://video-downloads\.googleusercontent\.com/[^\s"'\\<>]+|https?://[^\s"'\\<>]+\.(?:mp4|mkv|m3u8)(?:\?[^\s"'\\<>]*)?""",
            RegexOption.IGNORE_CASE
        )
        return directRegex.findAll(text)
            .map { it.value.replace("\\/", "/") }
            .distinct()
            .toList()
    }

    private suspend fun emitOlaDirectVideo(
        videoUrl: String,
        serverTitle: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val isM3u8 = videoUrl.contains(".m3u8", ignoreCase = true)
        val quality = when {
            videoUrl.contains("2160", ignoreCase = true) || videoUrl.contains("4k", ignoreCase = true) -> Qualities.P2160.value
            videoUrl.contains("1080", ignoreCase = true) -> Qualities.P1080.value
            videoUrl.contains("720", ignoreCase = true) -> Qualities.P720.value
            else -> Qualities.Unknown.value
        }

        callback.invoke(
            newExtractorLink(
                source = name,
                name = formatServerTitle(serverTitle),
                url = videoUrl,
                type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
            ) {
                this.referer = referer
                this.quality = quality
                this.headers = mapOf(
                    "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                    "Referer" to referer
                )
            }
        )
    }

    private fun isDirectOlaVideoUrl(url: String): Boolean {
        return url.contains("video-downloads.googleusercontent.com", ignoreCase = true) ||
            url.contains(".mp4", ignoreCase = true) ||
            url.contains(".mkv", ignoreCase = true) ||
            url.contains(".m3u8", ignoreCase = true)
    }

    // ---------------------------------------------------------
    // FLIXTENDED SERVER GROUP A: RKMovies (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private data class RKListResponse(@JsonProperty("data") val data: RKListData? = null)
    private data class RKListData(
        @JsonProperty("subjectList") val subjectList: List<RKSubject>? = null,
        @JsonProperty("items") val items: List<RKSubject>? = null
    )
    private data class RKDetailResponse(@JsonProperty("data") val data: RKDetailData? = null)
    private data class RKDetailData(@JsonProperty("subject") val subject: RKSubject? = null)
    private data class RKSubject(
        @JsonProperty("subjectId") val subjectId: String? = null,
        @JsonProperty("detailPath") val detailPath: String? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("releaseDate") val releaseDate: String? = null,
        @JsonProperty("subjectType") val subjectType: Int? = null,
        @JsonProperty("dubs") val dubs: List<RKDubItem>? = null
    )
    private data class RKDubItem(
        @JsonProperty("subjectId") val subjectId: String? = null,
        @JsonProperty("lanName") val lanName: String? = null,
        @JsonProperty("detailPath") val detailPath: String? = null
    )
    private data class RKPlayResponse(@JsonProperty("data") val data: RKPlayData? = null)
    private data class RKPlayData(
        @JsonProperty("streams") val streams: List<RKStreamItem>? = null,
        @JsonProperty("hls") val hls: List<RKStreamItem>? = null
    )
    private data class RKStreamItem(
        @JsonProperty("id") val id: String? = null,
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("resolutions") val resolutions: String? = null,
        @JsonProperty("format") val format: String? = null,
        @JsonProperty("vipLocked") val vipLocked: Boolean? = null
    )
    private data class RKCaptionResponse(@JsonProperty("data") val data: RKCaptionData? = null)
    private data class RKCaptionData(@JsonProperty("captions") val captions: List<RKCaptionItem>? = null)
    private data class RKCaptionItem(
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("lanName") val lanName: String? = null,
        @JsonProperty("lan") val lan: String? = null
    )

    private suspend fun resolveRKMoviesByTitle(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val rkBase = "https://h5-api.aoneroom.com/wefeed-h5api-bff"
        val rkHeaders = mapOf(
            "Accept" to "application/json",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to "https://movie-box.co/",
            "Origin" to "https://movie-box.co",
            "X-Client-Info" to """{"timezone":"Asia/Kolkata"}""",
            "X-Request-Lang" to "en",
            "X-Forwarded-For" to "34.80.0.1",
            "X-Real-IP" to "34.80.0.1",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        )

        val wantType = if (payload.mediaType == "tv") 2 else 1
        val searchRes = runCatching {
            app.post(
                "$rkBase/subject/search",
                headers = rkHeaders,
                json = mapOf("keyword" to payload.title, "page" to 1, "perPage" to 24, "subjectType" to wantType)
            ).parsedSafe<RKListResponse>()
        }.getOrNull() ?: runCatching {
            app.post(
                "$rkBase/subject/search",
                headers = rkHeaders,
                json = mapOf("keyword" to payload.title, "page" to 1, "perPage" to 24)
            ).parsedSafe<RKListResponse>()
        }.getOrNull()

        val candidates = (searchRes?.data?.items ?: searchRes?.data?.subjectList).orEmpty()
        if (candidates.isEmpty()) return false

        var bestSubject: RKSubject? = null
        var bestScore = 0.0
        for (item in candidates) {
            val candTitle = item.title?.trim().orEmpty()
            if (candTitle.isBlank()) continue
            var score = matchTitleScore(payload.title, candTitle)
            if (score <= 0.0) continue
            val candYear = item.releaseDate?.take(4)?.toIntOrNull()
            if (payload.releaseYear != null && candYear != null && payload.releaseYear == candYear) score += 15.0
            if ((item.subjectType ?: 1) == wantType) score += 10.0
            if (score > bestScore) {
                bestScore = score
                bestSubject = item
            }
        }

        val matched = bestSubject ?: return false
        if (bestScore < 35.0) return false
        val detailPath = matched.detailPath?.takeIf { it.isNotBlank() } ?: return false

        val detailRes = runCatching {
            app.get("$rkBase/detail?detailPath=${urlEncode(detailPath)}", headers = rkHeaders)
                .parsedSafe<RKDetailResponse>()
        }.getOrNull()

        val subject = detailRes?.data?.subject ?: matched
        val primarySid = subject.subjectId?.takeIf { it.isNotBlank() } ?: return false
        val finalDp = subject.detailPath?.takeIf { it.isNotBlank() } ?: detailPath

        data class DubTarget(val subjectId: String?, val detailPath: String, val lanName: String)

        val targets = mutableListOf<DubTarget>()
        val primaryDub = subject.dubs?.find { it.detailPath == finalDp }
        targets.add(DubTarget(primarySid, finalDp, primaryDub?.lanName?.takeIf { it.isNotBlank() } ?: "EN"))
        subject.dubs.orEmpty().forEach { d ->
            val dp = d.detailPath?.trim().orEmpty()
            if (dp.isNotBlank() && dp != finalDp) {
                targets.add(DubTarget(d.subjectId, dp, d.lanName?.takeIf { it.isNotBlank() } ?: "MULTI"))
            }
        }

        val sortedTargets = targets.sortedByDescending { it.lanName.contains("hindi", ignoreCase = true) }
        val se = if (payload.mediaType == "tv") payload.season else 0
        val ep = if (payload.mediaType == "tv") payload.episode else 0

        val usedSubs = mutableSetOf<String>()
        val usedUrls = mutableSetOf<String>()
        var emitted = false

        for (target in sortedTargets) {
            val sid = target.subjectId?.takeIf { it.isNotBlank() } ?: runCatching {
                app.get("$rkBase/detail?detailPath=${urlEncode(target.detailPath)}", headers = rkHeaders)
                    .parsedSafe<RKDetailResponse>()?.data?.subject?.subjectId
            }.getOrNull() ?: continue

            val playHeaders = rkHeaders + mapOf("Referer" to "https://movie-box.co/movies/${target.detailPath}")
            val playUrl = "$rkBase/subject/play?subjectId=${urlEncode(sid)}&se=$se&ep=$ep&detailPath=${urlEncode(target.detailPath)}"
            val playRes = runCatching {
                app.get(playUrl, headers = playHeaders).parsedSafe<RKPlayResponse>()
            }.getOrNull() ?: continue

            val playData = playRes.data ?: continue
            val streams = (playData.streams.orEmpty() + playData.hls.orEmpty())
                .filter { it.vipLocked != true && !it.url.isNullOrBlank() }
                .distinctBy { it.url }

            if (streams.isEmpty()) continue

            streams.firstOrNull()?.id?.takeIf { it.isNotBlank() }?.let { streamId ->
                val capUrl = "$rkBase/subject/caption?id=${urlEncode(streamId)}&subjectId=${urlEncode(sid)}&detailPath=${urlEncode(target.detailPath)}"
                runCatching {
                    app.get(capUrl, headers = playHeaders).parsedSafe<RKCaptionResponse>()
                }.getOrNull()?.data?.captions.orEmpty().forEach { cap ->
                    val sUrl = cap.url?.takeIf { it.isNotBlank() } ?: return@forEach
                    if (usedSubs.add(sUrl)) {
                        subtitleCallback.invoke(newSubtitleFile(cap.lanName ?: cap.lan ?: "Subtitle", sUrl))
                    }
                }
            }

            for (s in streams) {
                val sUrl = s.url?.takeIf { it.isNotBlank() } ?: continue
                if (!usedUrls.add(sUrl)) continue
                val isM3u8 = s.format.equals("HLS", ignoreCase = true) || sUrl.contains(".m3u8", ignoreCase = true)
                val qLabel = normalizeQualityLabel(s.resolutions)
                if (emitLink(
                        callback = callback,
                        streamName = shortServerTitle("RK", target.lanName, qLabel),
                        url = sUrl,
                        isM3u8 = isM3u8,
                        headers = mapOf("Referer" to "https://movie-box.co/"),
                        quality = parseQuality(qLabel)
                    )
                ) {
                    emitted = true
                }
            }
        }

        return emitted
    }

    // ---------------------------------------------------------
    // FLIXTENDED SERVER GROUP B: Prmovies (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private val prMirrors = listOf(
        "https://prmovies.com.cv",
        "https://prmovies.kids",
        "https://prmovies.coupons",
        "https://prmovies.com"
    )
    private val prUa = "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.6367.82 Mobile Safari/537.36"
    private val prHeaders = mapOf(
        "User-Agent" to prUa,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
        "Cookie" to "_ga=GA1.1.1629448397.1794059276; domain-alert=1; fpestid=qKEJFcR_c3RLFa6Kn--eeRQW2dShUUkgk5lB1Hx76DaGCwYwnn5wDmCy7qWmMUlFPnD5Zw; _ga_7BWGJ9MXSS=GS2.1.s1794059275\$o1\$g1\$t1794059680\$j60\$l0\$h0"
    )
    private val cfMutexMap = ConcurrentHashMap<String, Mutex>()
    private val cfKillerMap = ConcurrentHashMap<String, CloudflareKiller>()

    private suspend fun prFetchSingle(targetUrl: String, referer: String? = null): NiceResponse? {
        return try {
            val response = app.get(targetUrl, headers = prHeaders, referer = referer)
            val resolved = if (response.code !in listOf(403, 503)) {
                response
            } else {
                val hostKey = try { Uri.parse(targetUrl).host ?: targetUrl } catch (_: Exception) { targetUrl }
                val mutex = cfMutexMap.getOrPut(hostKey) { Mutex() }
                mutex.withLock {
                    val killer = cfKillerMap.getOrPut(hostKey) { CloudflareKiller() }
                    val retry = app.get(targetUrl, headers = prHeaders, interceptor = killer, referer = referer)
                    if (retry.code in listOf(403, 503)) {
                        killer.savedCookies.clear()
                        app.get(targetUrl, headers = prHeaders, interceptor = killer, referer = referer)
                    } else {
                        retry
                    }
                }
            }
            if (resolved.code in 200..299) resolved else null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun prGetPage(url: String, referer: String? = null): NiceResponse? {
        val matchedDomain = prMirrors.firstOrNull { url.startsWith(it, ignoreCase = true) }
            ?: return prFetchSingle(url, referer)

        for (domain in prMirrors) {
            val candidateUrl = domain + url.substring(matchedDomain.length)
            val resp = prFetchSingle(candidateUrl, referer)
            if (resp != null) return resp
        }
        return null
    }

    private suspend fun resolvePrmoviesByTitle(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val query = payload.title.trim().replace(" ", "+")
        val searchHtml = prGetPage("${prMirrors.first()}/?s=$query")?.text ?: return false
        val searchDoc = Jsoup.parse(searchHtml)

        var bestUrl: String? = null
        var bestScore = 0.0
        for (card in searchDoc.select(".ml-item")) {
            val a = card.selectFirst("a.ml-mask") ?: continue
            val href = a.attr("href").trim()
            if (href.isBlank()) continue
            val candTitle = (a.attr("oldtitle")
                ?: a.attr("title")
                ?: card.selectFirst(".mli-info h2")?.text()
                ?: card.selectFirst("img.mli-thumb")?.attr("alt"))
                ?.trim().orEmpty()
            if (candTitle.isBlank()) continue

            var score = matchTitleScore(payload.title, candTitle)
            if (score <= 0.0) continue
            val isSeriesUrl = href.contains("/series/", true)
            if ((payload.mediaType == "tv") == isSeriesUrl) score += 10.0
            if (payload.releaseYear != null && candTitle.contains(payload.releaseYear.toString())) score += 15.0
            if (score > bestScore) {
                bestScore = score
                bestUrl = href
            }
        }

        val itemUrl = bestUrl ?: return false
        if (bestScore < 35.0) return false
        val itemHtml = prGetPage(itemUrl)?.text ?: return false
        val itemDoc = Jsoup.parse(itemHtml)

        val targetPageUrl: String = if (payload.mediaType == "tv" && itemUrl.contains("/series/", true)) {
            val targetSeason = payload.season
            val targetEp = payload.episode
            var matchedEpUrl: String? = null

            for (tvseason in itemDoc.select("#seasons .tvseason")) {
                val seasonTitle = tvseason.selectFirst(".les-title strong")?.text() ?: "Season 1"
                val sNum = Regex("""(?i)\bseason\s*(\d+)""").find(seasonTitle)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                if (sNum != targetSeason) continue
                for (a in tvseason.select(".les-content a[href]")) {
                    val label = a.text().trim()
                    val epNum = Regex("""(?i)\bepisode\s*[-:]?\s*(\d+)""").find(label)?.groupValues?.get(1)?.toIntOrNull()
                    if (epNum == targetEp) {
                        matchedEpUrl = a.attr("href").trim()
                        break
                    }
                }
                if (matchedEpUrl != null) break
            }
            matchedEpUrl ?: return false
        } else {
            itemUrl
        }

        val playerHtml = if (targetPageUrl == itemUrl) itemHtml else (prGetPage(targetPageUrl, referer = itemUrl)?.text ?: return false)
        val playerDoc = Jsoup.parse(playerHtml)

        var found = false
        for (iframe in playerDoc.select("#player2 iframe[src], #content-embed iframe[src], div.movieplay iframe[src]")) {
            val src = iframe.attr("src").trim()
            if (src.isBlank()) continue
            when {
                src.contains("speedostream", true) && src.contains("embed-") -> {
                    if (resolvePrSpeedostream(src, callback)) found = true
                }
                src.contains("vidsrc", true) -> {
                    if (resolvePrVidsrc(src, targetPageUrl, callback)) found = true
                }
                else -> {
                    runCatching {
                        loadExtractor(src, targetPageUrl, subtitleCallback, callback)
                        found = true
                    }
                }
            }
        }

        if (!found) {
            for (a in playerDoc.select("#list-downloads a[href*=speedostream]")) {
                val href = a.attr("href").trim()
                if (href.isBlank() || href.contains("embed-")) continue
                if (resolvePrSpeedostream(href, callback)) found = true
            }
        }

        return found
    }

    private suspend fun resolvePrSpeedostream(
        embedUrl: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val clean = if (embedUrl.startsWith("//")) "https:$embedUrl" else embedUrl
            if (!clean.startsWith("http")) return false
            val host = try { Uri.parse(clean).host ?: "speedostream1.com" } catch (_: Exception) { "speedostream1.com" }
            val r = prGetPage(clean, referer = "https://$host/") ?: return false
            val text = r.text
            if (text.contains("Embeds disabled", true)) return false

            val m3u8 = Regex("""file\s*:\s*["']([^"']+\.m3u8[^"']*)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""sources\s*:\s*\[\s*\{?\s*file\s*:\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)
            if (m3u8.isNullOrBlank()) return false

            emitLink(
                callback = callback,
                streamName = shortServerTitle("PR", "HI", "720p"),
                url = m3u8,
                isM3u8 = true,
                headers = mapOf("User-Agent" to prUa, "Referer" to "https://$host/"),
                quality = Qualities.P720.value
            )
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolvePrVidsrc(
        embedUrl: String,
        referer: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val clean = if (embedUrl.startsWith("//")) "https:$embedUrl" else embedUrl
            if (!clean.startsWith("http")) return false
            val r1 = prGetPage(clean, referer = referer) ?: return false
            val d1 = Jsoup.parse(r1.text)
            val playerUrl = d1.selectFirst("iframe[src]")?.attr("src")?.trim()?.let {
                if (it.startsWith("//")) "https:$it" else it
            } ?: return false
            if (!playerUrl.startsWith("http")) return false

            val r2 = prGetPage(playerUrl, referer = clean) ?: return false
            val text = r2.text
            val m3u8 = Regex("""file\s*:\s*["']([^"']+\.m3u8[^"']*)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""https:[^"' ]+\.m3u8[^"' ]*""").find(text)?.groupValues?.get(0)
            if (m3u8.isNullOrBlank()) return false

            emitLink(
                callback = callback,
                streamName = shortServerTitle("PR", "HI", "720p"),
                url = m3u8,
                isM3u8 = true,
                headers = mapOf("User-Agent" to prUa, "Referer" to playerUrl),
                quality = Qualities.P720.value
            )
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------
    // FLIXTENDED SCRAPER API + SUBTITLES (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private val scraperAliasMap = mapOf(
        "movy" to "Zeila",
        "cinejoy" to "Abyssinia",
        "vidup" to "Gura",
        "aethoflix" to "Karamara",
        "reelix" to "Entoto",
        "animekai" to "Lalibela",
        "animeyy" to "Magdala",
        "animepahe" to "Maychew",
        "stellar" to "Debre",
        "viv" to "Kaffa",
        "asiaflix" to "Adulis",
        "aether" to "Yeha",
        "kisskh" to "Chelenqo",
        "yoturkish" to "Sebastopol",
        "metemma" to "Metemma"
    )

    private val scraperDefaultLangMap = mapOf(
        "aethoflix" to "HI",
        "movy" to "EN",
        "cinejoy" to "EN",
        "vidup" to "EN",
        "reelix" to "EN",
        "animekai" to "JA",
        "animeyy" to "JA",
        "animepahe" to "JA",
        "asiaflix" to "KO",
        "kisskh" to "KO",
        "yoturkish" to "TR"
    )

    private val scraperPriorityOrder = listOf(
        "movy", "cinejoy", "vidup", "aethoflix", "reelix",
        "animekai", "animeyy", "animepahe", "stellar", "viv",
        "asiaflix", "aether", "kisskh", "yoturkish", "metemma"
    )

    private fun extractScraperLinksArray(body: JSONObject): JSONArray? {
        return body.optJSONArray("links")
            ?: body.optJSONArray("streams")
            ?: body.optJSONArray("sources")
            ?: body.optJSONObject("data")?.let { d ->
                d.optJSONArray("links") ?: d.optJSONArray("streams") ?: d.optJSONArray("sources")
            }
    }

    private suspend fun resolveScraperApi(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (scraperBaseUrl.isBlank() || payload.tmdbId <= 0) return false
        val cleanBase = scraperBaseUrl.trim().replace(Regex("/+$"), "")
        val root = if (cleanBase.endsWith("/api/v2")) cleanBase else "$cleanBase/api/v2"

        val providers = try {
            val body = JSONObject(app.get("$root/providers").text)
            if (!body.optBoolean("success", false)) emptyList()
            else {
                val arr = body.optJSONArray("providers") ?: JSONArray()
                val out = mutableListOf<Pair<String, String>>()
                for (i in 0 until arr.length()) {
                    val p = arr.optJSONObject(i) ?: continue
                    if (!p.optBoolean("enabled", false)) continue
                    val id = p.optString("id", "").trim()
                    if (id.isEmpty()) continue
                    val label = p.optString("alias", "").trim()
                        .ifBlank { scraperAliasMap[id.lowercase()] ?: "" }
                        .ifBlank { p.optString("name", "").trim() }
                        .ifBlank { id }
                    out.add(id to label)
                }
                out.sortedBy { (id, _) ->
                    val idx = scraperPriorityOrder.indexOf(id.lowercase())
                    if (idx >= 0) idx else Int.MAX_VALUE
                }
            }
        } catch (_: Exception) {
            emptyList()
        }

        if (providers.isEmpty()) return false
        val emittedAny = AtomicBoolean(false)

        coroutineScope {
            for ((provId, provLabel) in providers) {
                launch {
                    withTimeoutOrNull(14_000L) {
                        val isTvEpisode = payload.mediaType == "tv"
                        val baseParams = if (isTvEpisode) {
                            "tmdbId=${payload.tmdbId}&season=${payload.season}&episode=${payload.episode}&provider=${urlEncode(provId)}"
                        } else {
                            "tmdbId=${payload.tmdbId}&provider=${urlEncode(provId)}"
                        }
                        val path = if (isTvEpisode) "stream-tv" else "stream-movie"

                        var body = runCatching {
                            JSONObject(app.get("$root/$path?$baseParams").text)
                        }.getOrNull() ?: return@withTimeoutOrNull

                        var linksArr = extractScraperLinksArray(body)
                        if (!body.optBoolean("success", false) || linksArr == null || linksArr.length() == 0) {
                            body = runCatching {
                                JSONObject(app.get("$root/$path?$baseParams&proxy=false&noProxy=true").text)
                            }.getOrNull() ?: return@withTimeoutOrNull
                            linksArr = extractScraperLinksArray(body)
                        }
                        if (!body.optBoolean("success", false) || linksArr == null) return@withTimeoutOrNull

                        for (i in 0 until linksArr.length()) {
                            val item = linksArr.optJSONObject(i) ?: continue
                            val streamUrl = item.optString("url", "")
                            if (streamUrl.isBlank()) continue
                            val qLabel = normalizeQualityLabel(item.optString("quality", "720p"))
                            val rawLang = item.optString("hlsAudioLanguage", "").ifBlank {
                                item.optString("language", "").ifBlank {
                                    item.optString("lang", "").ifBlank {
                                        item.optString("audio", "").ifBlank {
                                            scraperDefaultLangMap[provId.lowercase()] ?: "EN"
                                        }
                                    }
                                }
                            }.trim()
                            val isM3u8 = item.optBoolean("isM3U8", false) || streamUrl.contains(".m3u8", ignoreCase = true)
                            val isDash = item.optBoolean("isDASH", false) || streamUrl.contains(".mpd", ignoreCase = true)

                            val headersMap = mutableMapOf<String, String>()
                            item.optJSONObject("headers")?.let { hObj ->
                                val keys = hObj.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    val v = hObj.optString(k, "")
                                    if (v.isNotBlank()) headersMap[k] = v
                                }
                            }

                            if (emitLink(
                                    callback = callback,
                                    streamName = shortServerTitle(provLabel, rawLang, qLabel),
                                    url = streamUrl,
                                    isM3u8 = isM3u8,
                                    isDash = isDash,
                                    headers = headersMap,
                                    quality = parseQuality(qLabel)
                                )
                            ) {
                                emittedAny.set(true)
                            }

                            item.optJSONArray("subtitles")?.let { subsArr ->
                                for (j in 0 until subsArr.length()) {
                                    val sub = subsArr.optJSONObject(j) ?: continue
                                    val subFile = sub.optString("file", "").ifBlank { sub.optString("url", "") }
                                    if (subFile.isBlank()) continue
                                    val lang = sub.optString("label", "").ifBlank { sub.optString("lang", "Unknown") }
                                    subtitleCallback.invoke(newSubtitleFile(lang, subFile))
                                }
                            }
                        }
                    }
                }
            }
        }
        return emittedAny.get()
    }

    private suspend fun fetchScraperSubtitles(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        if (scraperBaseUrl.isBlank() || payload.tmdbId <= 0) return
        val cleanBase = scraperBaseUrl.trim().replace(Regex("/+$"), "")
        val root = if (cleanBase.endsWith("/api/v2")) cleanBase else "$cleanBase/api/v2"
        val subUrl = if (payload.mediaType == "tv") {
            "$root/subtitles/search?tmdbId=${payload.tmdbId}&season=${payload.season}&episode=${payload.episode}"
        } else {
            "$root/subtitles/search?tmdbId=${payload.tmdbId}"
        }

        runCatching {
            val resObj = JSONObject(app.get(subUrl).text)
            if (!resObj.optBoolean("success", false)) return
            val arr = resObj.optJSONArray("subtitles") ?: return
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val fileUrl = item.optString("url", "").trim()
                if (fileUrl.isBlank()) continue
                val label = item.optString("display", "").ifBlank { item.optString("language", "Subtitle") }
                subtitleCallback.invoke(newSubtitleFile(label, fileUrl))
            }
        }
    }

    // ---------------------------------------------------------
    // DIRECT 1: CASTLE SERVERS (2K 1440p / 1080p / 720p / 480p + MULTI-AUDIO)
    // ---------------------------------------------------------

    private fun extractCastleQualityFromPath(path: String): Int {
        if (Regex("[/_]2k(?:ts)?$", RegexOption.IGNORE_CASE).containsMatchIn(path)) return 1440
        Regex("/(\\d{3,4})(?:ts)?$").find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        Regex("_(\\d{3,4})(?:ts)?$").find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return 720
    }

    private fun buildCastleDirectHlsCandidates(rawUrl: String): List<Pair<Int, String>> {
        val stripped = rawUrl.substringBefore("?")
            .replaceFirst(Regex("^(https?://)img1\\."), "$1img.")
        val baseDir = stripped.substringBeforeLast('/')
        val results = LinkedHashMap<String, Int>()

        results["$baseDir/index.m3u8"] = extractCastleQualityFromPath(baseDir)

        Regex("^(.*/(?:hls|hls_mps)/[^/]+)/\\d+$").find(baseDir)?.let { match ->
            val root = match.groupValues[1]
            listOf(1440, 1080, 720, 480).forEach { q ->
                results["$root/$q/index.m3u8"] = q
            }
        }

        Regex("^(.*/)([A-Za-z]+)_(?:\\d+|2k)(ts)?$", RegexOption.IGNORE_CASE).find(baseDir)?.let { match ->
            val prefix = match.groupValues[1]
            val langTag = match.groupValues[2]
            results["$prefix${langTag}_1440/index.m3u8"] = 1440
            results["$prefix${langTag}_1440ts/index.m3u8"] = 1440
            results["$prefix${langTag}_2k/index.m3u8"] = 1440
            results["$prefix${langTag}_2kts/index.m3u8"] = 1440
            results["$prefix${langTag}_1080/index.m3u8"] = 1080
            results["$prefix${langTag}_1080ts/index.m3u8"] = 1080
            results["$prefix${langTag}_720ts/index.m3u8"] = 720
            results["$prefix${langTag}_480ts/index.m3u8"] = 480
        }

        return results.map { (u, q) -> q to u }
    }

    private fun buildCastleFallbackHlsCandidates(
        title: String?,
        publishTimeMs: Long?,
        languageName: String?
    ): List<Pair<Int, String>> {
        if (title.isNullOrBlank() || publishTimeMs == null || publishTimeMs <= 0L) return emptyList()

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = publishTimeMs
        }
        val ym = String.format(Locale.ROOT, "%04d/%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
        val slug = title.substringBefore(":").trim().replace(" ", "%20")
        if (slug.isBlank()) return emptyList()

        val shortLang = (languageName ?: "").trim().take(3)
            .replaceFirstChar { it.uppercase(Locale.ROOT) }
            .ifBlank { "Hin" }

        val hosts = listOf("img.hlowxn.com", "img.fcxmb.com")
        val list = mutableListOf<Pair<Int, String>>()
        for (host in hosts) {
            val base = "https://$host/myhls/$ym/$slug/$shortLang"
            list.add(1440 to "${base}_1440/index.m3u8")
            list.add(1440 to "${base}_1440ts/index.m3u8")
            list.add(1440 to "${base}_2k/index.m3u8")
            list.add(1080 to "${base}_1080/index.m3u8")
            list.add(720 to "${base}_720ts/index.m3u8")
            list.add(480 to "${base}_480ts/index.m3u8")
        }
        return list
    }

    private suspend fun isCastleM3u8Playable(url: String): Boolean {
        return runCatching {
            val res = app.get(url, headers = mapOf("Range" to "bytes=0-80"), timeout = 12L)
            (res.code == 200 || res.code == 206) && res.text.contains("#EXTM3U")
        }.getOrDefault(false)
    }

    private suspend fun resolveCastle(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val castleBases = listOf("https://api.hlowb.com", "https://api.fstcy.com")
        val pkg = "com.external.castle"
        val channel = "IndiaA"
        val apkSignKey = "ED0955EB04E67A1D9F3305B95454FED485261475"
        val pepper = "T!BgJB"
        val ua = "okhttp/4.9.3"
        val headers = mapOf(
            "User-Agent" to ua,
            "Accept" to "application/json",
            "Accept-Language" to "en-US,en;q=0.9"
        )

        var activeBase = castleBases.first()
        var secKey: String? = null
        for (b in castleBases) {
            val k = runCatching {
                val secUrl = "$b/v0.1/system/getSecurityKey/1?channel=$channel&clientType=1&lang=en-US"
                val secObj = JSONObject(app.get(secUrl, headers = headers + ("Referer" to "$b/")).text)
                if (secObj.optInt("code", 200) == 200) {
                    secObj.optString("data", "").takeIf { it.isNotBlank() }
                } else null
            }.getOrNull()
            if (!k.isNullOrBlank()) {
                activeBase = b
                secKey = k
                break
            }
        }
        val validKey = secKey ?: return false

        fun decryptCastle(blobB64: String, keyB64: String): JSONObject? {
            return try {
                val raw = Base64.decode(keyB64, Base64.DEFAULT) + pepper.toByteArray(StandardCharsets.US_ASCII)
                val aesBytes = when {
                    raw.size < 16 -> raw + ByteArray(16 - raw.size)
                    raw.size > 16 -> raw.copyOfRange(0, 16)
                    else -> raw
                }
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesBytes, "AES"), IvParameterSpec(aesBytes))
                val plain = String(cipher.doFinal(Base64.decode(blobB64.trim(), Base64.DEFAULT)), StandardCharsets.UTF_8)
                val outer = JSONObject(plain)
                outer.optJSONObject("data") ?: outer
            } catch (_: Exception) {
                null
            }
        }

        fun unwrapCastle(raw: String, keyB64: String): JSONObject? {
            var blob = raw.trim()
            try {
                val obj = JSONObject(raw)
                val d = obj.optString("data", "")
                if (d.isNotBlank()) blob = d
            } catch (_: Exception) {
            }
            return decryptCastle(blob, keyB64)
        }

        suspend fun castleGet(url: String): JSONObject? {
            return try {
                unwrapCastle(app.get(url, headers = headers + ("Referer" to "$activeBase/")).text, validKey)
            } catch (_: Exception) {
                null
            }
        }

        suspend fun castlePost(url: String, body: String): JSONObject? {
            return try {
                val reqBody = body.toRequestBody("application/json; charset=utf-8".toMediaType())
                unwrapCastle(app.post(url, headers = headers + ("Referer" to "$activeBase/"), requestBody = reqBody).text, validKey)
            } catch (_: Exception) {
                null
            }
        }

        val searchUrl = "$activeBase/film-api/v1.1.0/movie/searchByKeyword" +
            "?channel=$channel&clientType=1&keyword=${urlEncode(payload.title)}" +
            "&lang=en-US&mode=1&packageName=$pkg&page=1&size=30"
        val searchData = castleGet(searchUrl) ?: return false
        val rows = searchData.optJSONArray("rows") ?: return false

        var bestRow: JSONObject? = null
        var bestScore = 0.0
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val candTitle = row.optString("title", "")
            if (candTitle.isBlank()) continue
            var score = matchTitleScore(payload.title, candTitle)
            if (score <= 0.0) continue
            val mType = row.optInt("movieType", -1)
            val candIsSeries = mType in listOf(1, 3, 5)
            if ((payload.mediaType == "tv") == candIsSeries) score += 10.0
            if (score > bestScore) {
                bestScore = score
                bestRow = row
            }
        }
        val match = bestRow?.takeIf { bestScore >= 35.0 } ?: return false
        var seriesId = match.optString("id", "").ifBlank { match.optString("redirectId", "") }
        if (seriesId.isBlank()) return false

        var detail = castleGet("$activeBase/film-api/v1.9.9/movie?channel=$channel&clientType=1&lang=en-US&movieId=$seriesId&packageName=$pkg")
            ?: return false

        if (payload.mediaType == "tv") {
            val seasons = detail.optJSONArray("seasons")
            if (seasons != null && seasons.length() > 1) {
                for (i in 0 until seasons.length()) {
                    val sObj = seasons.optJSONObject(i) ?: continue
                    if (sObj.optInt("number", -1) == payload.season) {
                        val seasonMovieId = sObj.optString("movieId", "")
                        if (seasonMovieId.isNotBlank()) {
                            seriesId = seasonMovieId
                            detail = castleGet("$activeBase/film-api/v1.9.9/movie?channel=$channel&clientType=1&lang=en-US&movieId=$seriesId&packageName=$pkg")
                                ?: return false
                        }
                        break
                    }
                }
            }
        }

        val mediaTitle = detail.optString("title", payload.title)
        val publishTimeMs = detail.optLong("publishTime", 0L).takeIf { it > 0L }
        val episodes = detail.optJSONArray("episodes") ?: return false
        if (episodes.length() == 0) return false

        val targetEp: JSONObject? = if (payload.mediaType == "tv") {
            var found: JSONObject? = null
            for (i in 0 until episodes.length()) {
                val ep = episodes.optJSONObject(i) ?: continue
                if (ep.optInt("number", -1) == payload.episode) {
                    found = ep
                    break
                }
            }
            found ?: episodes.optJSONObject(payload.episode - 1)
        } else {
            episodes.optJSONObject(0)
        }

        val epObj = targetEp ?: return false
        val episodeId = epObj.optString("id", "")
        if (episodeId.isBlank()) return false

        data class CastleTrack(
            val languageId: Int?,
            val languageName: String?,
            val label: String,
            val existIndividualVideo: Boolean
        )

        val rawTracks = epObj.optJSONArray("tracks")
        val tracks = mutableListOf<CastleTrack>()
        if (rawTracks != null && rawTracks.length() > 0) {
            for (i in 0 until rawTracks.length()) {
                val t = rawTracks.optJSONObject(i) ?: continue
                val langId = if (t.has("languageId") && !t.isNull("languageId")) t.optInt("languageId") else null
                val langName = t.optString("languageName", "").trim().takeIf { it.isNotBlank() }
                val abbr = t.optString("abbreviate", "").trim().takeIf { it.isNotBlank() }
                val label = langName ?: abbr ?: "Audio"
                val separate = t.optBoolean("existIndividualVideo", false)
                tracks.add(CastleTrack(langId, langName, label, separate))
            }
        }

        val linkEmitted = AtomicBoolean(false)
        val subsEmitted = AtomicBoolean(false)
        val emittedUrls = ConcurrentHashMap.newKeySet<String>()
        val videoEndpoint = "$activeBase/film-api/v2.0.1/movie/getVideo2?clientType=1&packageName=$pkg&channel=$channel&lang=en-US"

        suspend fun fetchCastleStream(languageId: Int?, resolution: Int): JSONObject? {
            val langField = languageId?.let { "\"languageId\":\"$it\"," } ?: ""
            val bodyStr = """{"mode":"1","appMarket":"GuanWang","clientType":"1","woolUser":"false","apkSignKey":"$apkSignKey","androidVersion":"13",$langField"movieId":"$seriesId","episodeId":"$episodeId","isNewUser":"true","resolution":"$resolution","packageName":"$pkg"}"""
            return castlePost(videoEndpoint, bodyStr)
        }

        suspend fun processCastleTrack(languageId: Int?, languageName: String?, label: String) {
            // Resolution IDs 1..4 cover SD, 720p, 1080p, and 2K (1440p)
            val streams = listOf(1, 2, 3, 4).amap { res ->
                fetchCastleStream(languageId, res)
            }.filterNotNull()

            if (streams.isEmpty()) return

            val candidateUrls = LinkedHashMap<String, Int>()
            for (stream in streams) {
                val vUrl = stream.optString("videoUrl", "").ifBlank { stream.optString("url", "") }
                if (vUrl.isBlank()) continue
                for ((q, u) in buildCastleDirectHlsCandidates(vUrl)) {
                    if (q <= 1440 && !candidateUrls.containsKey(u)) {
                        candidateUrls[u] = q
                    }
                }
            }

            val workingQualities = LinkedHashMap<Int, String>()
            candidateUrls.toList().amap { (u, q) ->
                if (isCastleM3u8Playable(u)) q to u else null
            }.filterNotNull().forEach { (q, u) ->
                if (!workingQualities.containsKey(q)) workingQualities[q] = u
            }

            if (!workingQualities.containsKey(1440) || !workingQualities.containsKey(1080)) {
                buildCastleFallbackHlsCandidates(mediaTitle, publishTimeMs, languageName)
                    .amap { (q, u) -> if (isCastleM3u8Playable(u)) q to u else null }
                    .filterNotNull()
                    .forEach { (q, u) ->
                        if (!workingQualities.containsKey(q)) workingQualities[q] = u
                    }
            }

            if (workingQualities.isNotEmpty()) {
                workingQualities.entries
                    .sortedByDescending { it.key }
                    .forEach { (q, u) ->
                        if (emittedUrls.add(u)) {
                            val qLabel = if (q == 1440) "2K (1440p)" else "${q}p"
                            if (emitLink(
                                    callback = callback,
                                    streamName = "Castle - $label $qLabel",
                                    url = u,
                                    isM3u8 = true,
                                    headers = mapOf("Referer" to "$activeBase/", "User-Agent" to ua),
                                    quality = q
                                )
                            ) {
                                linkEmitted.set(true)
                            }
                        }
                    }
            } else {
                val fallbackStream = streams.firstOrNull { st ->
                    val u = st.optString("videoUrl", "").ifBlank { st.optString("url", "") }
                    u.isNotBlank() && !st.optBoolean("permissionDenied", false)
                }
                val vUrl = fallbackStream?.optString("videoUrl", "")?.ifBlank { fallbackStream.optString("url", "") }.orEmpty()
                if (vUrl.isNotBlank() && emittedUrls.add(vUrl)) {
                    if (emitLink(
                            callback = callback,
                            streamName = "Castle - $label",
                            url = vUrl,
                            isM3u8 = true,
                            headers = mapOf("Referer" to "$activeBase/", "User-Agent" to ua),
                            quality = Qualities.Unknown.value
                        )
                    ) {
                        linkEmitted.set(true)
                    }
                }
            }

            if (subsEmitted.compareAndSet(false, true)) {
                val subStream = streams.firstOrNull { (it.optJSONArray("subtitles")?.length() ?: 0) > 0 }
                val subsArr = subStream?.optJSONArray("subtitles")
                if (subsArr != null) {
                    for (i in 0 until subsArr.length()) {
                        val s = subsArr.optJSONObject(i) ?: continue
                        val subUrl = s.optString("url", "")
                        if (subUrl.isNotBlank()) {
                            val subName = s.optString("title", "").ifBlank {
                                s.optString("abbreviate", "").ifBlank { "Unknown" }
                            }
                            subtitleCallback.invoke(newSubtitleFile(subName, subUrl))
                        }
                    }
                }
            }
        }

        val hasSeparateStreams = tracks.any { it.existIndividualVideo }
        when {
            tracks.isEmpty() -> {
                processCastleTrack(null, null, "Original")
            }
            !hasSeparateStreams -> {
                val combinedLabel = tracks.map { it.label }
                    .distinct()
                    .joinToString(", ")
                    .ifBlank { "Multi-Audio" }
                val first = tracks.first()
                processCastleTrack(first.languageId, first.languageName, combinedLabel)

                tracks.drop(1).amap { track ->
                    processCastleTrack(track.languageId, track.languageName, track.label)
                }
            }
            else -> {
                tracks.amap { track ->
                    processCastleTrack(track.languageId, track.languageName, track.label)
                }
            }
        }

        return linkEmitted.get()
    }

    // ---------------------------------------------------------
    // DIRECT 2: NALANDA / NETMIRROR (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun resolveNetMirror(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (payload.tmdbId <= 0) return false
        val bases = listOf("https://net27.cc", "https://net79.cc")
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36",
            "Accept" to "application/json"
        )
        val streamHeaders = mapOf(
            "Referer" to "https://videodownloader.site/",
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"
        )

        var workingBase: String? = null
        for (b in bases) {
            try {
                val test = JSONObject(app.get("$b/api/embed-tmdb/857598", headers = headers).text)
                if (test.optBoolean("ok", false)) {
                    workingBase = b
                    break
                }
            } catch (_: Exception) {
            }
        }
        val base = workingBase ?: return false

        val endpoint = if (payload.mediaType == "tv") {
            "$base/api/embed-tmdb/${payload.tmdbId}?type=tv&s=${payload.season}&e=${payload.episode}"
        } else {
            "$base/api/embed-tmdb/${payload.tmdbId}"
        }

        val jsonStr = try {
            app.get(endpoint, headers = headers).text
        } catch (_: Exception) {
            return false
        }
        val obj = try {
            JSONObject(jsonStr)
        } catch (_: Exception) {
            return false
        }
        if (!obj.optBoolean("ok", false)) return false

        var emitted = false
        val seenKeys = mutableSetOf<String>()

        val streamsArr = obj.optJSONArray("streams")
        if (streamsArr != null) {
            val list = mutableListOf<JSONObject>()
            for (i in 0 until streamsArr.length()) {
                streamsArr.optJSONObject(i)?.let { list.add(it) }
            }
            list.sortByDescending { it.optInt("resolution", 0) }
            for (s in list) {
                val u = s.optString("url", "")
                if (u.isBlank()) continue
                val qLabel = normalizeQualityLabel(s.optString("resolution", "720p"))
                val audioLang = s.optString("language", "").ifBlank {
                    s.optString("lang", "").ifBlank {
                        s.optString("audio", "").ifBlank { "MULTI" }
                    }
                }.trim()
                val title = shortServerTitle("Nalanda", audioLang, qLabel)
                if (!seenKeys.add("$title|$u")) continue
                if (emitLink(
                        callback = callback,
                        streamName = title,
                        url = u,
                        isM3u8 = u.contains("m3u8", ignoreCase = true),
                        headers = streamHeaders,
                        quality = parseQuality(qLabel)
                    )
                ) {
                    emitted = true
                }
            }
        }

        for (pair in listOf("mp4" to obj.optString("mp4", ""), "fallbackHls" to obj.optString("fallbackHls", ""))) {
            var u = pair.second
            if (u.isBlank()) continue
            if (u.startsWith("/")) u = "$base$u"
            val qLabel = normalizeQualityLabel(obj.optString("resolution", "720p"))
            val title = shortServerTitle("Nalanda", "MULTI", qLabel)
            if (!seenKeys.add("$title|$u")) continue
            if (emitLink(
                    callback = callback,
                    streamName = title,
                    url = u,
                    isM3u8 = u.contains("m3u8", ignoreCase = true),
                    headers = streamHeaders,
                    quality = parseQuality(qLabel)
                )
            ) {
                emitted = true
            }
        }

        val captionsArr = obj.optJSONArray("captions")
        if (captionsArr != null) {
            for (i in 0 until captionsArr.length()) {
                val cap = captionsArr.optJSONObject(i) ?: continue
                var subUrl = cap.optString("url", "")
                if (subUrl.isBlank()) continue
                if (subUrl.startsWith("/")) subUrl = "$base$subUrl"
                subUrl = unwrapNetMirrorSubtitle(subUrl)
                val lang = cap.optString("name", "").trim().ifBlank {
                    cap.optString("lang", "").trim().ifBlank { "Unknown" }
                }
                subtitleCallback.invoke(newSubtitleFile(lang, subUrl))
            }
        }

        return emitted
    }

    private fun unwrapNetMirrorSubtitle(url: String): String {
        return try {
            val uri = URI(url)
            if (uri.path?.contains("/api/proxy/video") == true) {
                val query = uri.rawQuery ?: return url
                for (part in query.split("&")) {
                    val idx = part.indexOf("=")
                    if (idx > 0 && part.substring(0, idx) == "url") {
                        val decoded = URLDecoder.decode(part.substring(idx + 1), Charsets.UTF_8.name())
                        if (decoded.isNotBlank()) return decoded
                    }
                }
            }
            url
        } catch (_: Exception) {
            url
        }
    }

    // ---------------------------------------------------------
    // DIRECT 3: MX PLAYER (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun resolveMxPlayer(
        payload: ResolvedMediaQuery,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val apiBase = "https://api.mxplayer.in/v1/web"
        val userId = UUID.randomUUID().toString()
        val params = "device-density=2&platform=com.mxplay.desktop" +
            "&content-languages=hi,en,ta,te,ml,kn&kids-mode-enabled=false&userid=$userId"
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36",
            "Accept" to "application/json, text/plain, */*",
            "Content-Type" to "application/json",
            "Referer" to "https://www.mxplayer.in/",
            "Origin" to "https://www.mxplayer.in"
        )

        val wantedType = if (payload.mediaType == "tv") "tvshow" else "movie"
        val searchUrl = "$apiBase/search/resultv2?query=${urlEncode(payload.title)}&$params"
        val searchObj = try {
            JSONObject(app.post(searchUrl, headers = headers, json = "{}").text)
        } catch (_: Exception) {
            return false
        }

        var bestItem: JSONObject? = null
        var bestScore = 0.0
        val sections = searchObj.optJSONArray("sections")
        if (sections != null) {
            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i) ?: continue
                val items = sec.optJSONArray("items") ?: continue
                for (j in 0 until items.length()) {
                    val it = items.optJSONObject(j) ?: continue
                    if (it.optString("type", "") != wantedType) continue
                    val candTitle = it.optString("title", "")
                    val score = matchTitleScore(payload.title, candTitle)
                    if (score > bestScore) {
                        bestScore = score
                        bestItem = it
                    }
                }
            }
        }
        if (bestScore < 40.0 || bestItem == null) return false
        val itemId = bestItem.optString("id", "")
        if (itemId.isBlank()) return false

        val targetId: String
        val detailType: String

        if (payload.mediaType == "tv") {
            val epId = findMxEpisodeId(apiBase, itemId, payload.season, payload.episode, params, headers)
                ?: return false
            targetId = epId
            detailType = "episode"
        } else {
            targetId = itemId
            detailType = "movie"
        }

        val detailObj = try {
            JSONObject(app.get("$apiBase/detail/video?type=$detailType&id=$targetId&$params", headers = headers).text)
        } catch (_: Exception) {
            return false
        }

        val streamObj = detailObj.optJSONObject("stream") ?: return false
        if (streamObj.length() == 0 || streamObj.optBoolean("drmProtect", false)) return false

        val firstLang = detailObj.optJSONArray("languages")?.optString(0, "")?.trim().orEmpty().ifBlank { "HI" }
        val hlsUrls = resolveAllMxHls(streamObj)
        if (hlsUrls.isEmpty()) return false

        var emitted = false
        for ((tier, hlsUrl) in hlsUrls) {
            val qLabel = if (tier.contains("HIGH", true)) "1080p" else "720p"
            if (emitLink(
                    callback = callback,
                    streamName = shortServerTitle("MX", firstLang, qLabel),
                    url = hlsUrl,
                    isM3u8 = true,
                    headers = mapOf("Referer" to "https://www.mxplayer.in/"),
                    quality = parseQuality(qLabel)
                )
            ) {
                emitted = true
            }
        }
        return emitted
    }

    private suspend fun findMxEpisodeId(
        apiBase: String,
        showId: String,
        season: Int,
        episode: Int,
        params: String,
        headers: Map<String, String>
    ): String? {
        return try {
            val showObj = JSONObject(app.get("$apiBase/detail/video?type=tvshow&id=$showId&$params", headers = headers).text)
            val tabs = showObj.optJSONArray("tabs") ?: return null
            var seasonApi: String? = null
            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i) ?: continue
                val tabTitle = tab.optString("title", "").lowercase()
                val seq = tab.optInt("sequence", -1)
                if (seq == season || tabTitle.contains("season $season")) {
                    seasonApi = tab.optString("api", "")
                    break
                }
            }
            if (seasonApi.isNullOrBlank() && tabs.length() > 0) {
                seasonApi = tabs.optJSONObject(0)?.optString("api", "")
            }
            if (seasonApi.isNullOrBlank()) return null

            var nextToken: String? = null
            do {
                var fullApi = seasonApi
                if (!fullApi.startsWith("http")) {
                    fullApi = "$apiBase/${fullApi.replaceFirst(Regex("^/+"), "")}"
                }
                val sep = if (fullApi.contains("?")) "&" else "?"
                val pageUrl = if (nextToken == null) {
                    "$fullApi${sep}$params"
                } else {
                    "$fullApi${sep}next=${urlEncode(nextToken)}&$params"
                }
                val pageObj = JSONObject(app.get(pageUrl, headers = headers).text)
                val items = pageObj.optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val it = items.optJSONObject(i) ?: continue
                        if (it.optInt("sequence", -1) == episode) {
                            val id = it.optString("id", "")
                            if (id.isNotBlank()) return id
                        }
                    }
                }
                val n = pageObj.optString("next", "")
                nextToken = n.takeIf { it.isNotBlank() }
            } while (nextToken != null)
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveAllMxHls(stream: JSONObject): List<Pair<String, String>> {
        val cdnBase = "https://d3sgzbosmwirao.cloudfront.net/"
        fun norm(u: String?): String {
            if (u.isNullOrBlank()) return ""
            return if (u.startsWith("http")) u else "$cdnBase${u.replaceFirst(Regex("^/+"), "")}"
        }

        val out = mutableListOf<Pair<String, String>>()
        val seen = mutableSetOf<String>()

        stream.optJSONObject("hls")?.let { hls ->
            for (k in listOf("high", "base", "main")) {
                val u = norm(hls.optString(k, ""))
                if (u.isNotBlank() && seen.add(u)) out.add(k.uppercase() to u)
            }
        }
        stream.optJSONObject("thirdParty")?.let { third ->
            val u = norm(third.optString("hlsUrl", ""))
            if (u.isNotBlank() && seen.add(u)) out.add("3RD" to u)
        }
        stream.optJSONObject("mxplay")?.optJSONObject("hls")?.let { hls2 ->
            for (k in listOf("high", "base", "main")) {
                val u = norm(hls2.optString(k, ""))
                if (u.isNotBlank() && seen.add(u)) out.add("MX-${k.uppercase()}" to u)
            }
        }
        return out
    }

    // ---------------------------------------------------------
    // DIRECT 4: MADURAI / DRAMACOOL (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun resolveDramacool(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val bases = listOf("https://asianc.id", "https://asianctv.do")
        val vidBasicOrigin = "https://vidbasic.top"
        val vidBasicKey = "94588293375053432799222445521289"
        val vidBasicIv = "5259228356829423"
        val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

        fun resolveUrl(href: String, base: String): String {
            if (href.startsWith("http")) return href
            if (href.startsWith("//")) return "https:$href"
            val cleanBase = base.trimEnd('/')
            return "$cleanBase${if (href.startsWith("/")) "" else "/"}$href"
        }

        fun decryptVidBasic(cipherB64: String): String? {
            return try {
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(vidBasicKey.toByteArray(Charsets.UTF_8), "AES"),
                    IvParameterSpec(vidBasicIv.toByteArray(Charsets.UTF_8))
                )
                String(cipher.doFinal(Base64.decode(cipherB64.trim(), Base64.DEFAULT)), Charsets.UTF_8)
            } catch (_: Exception) {
                null
            }
        }

        var detailHtml: String? = null
        var detailUrl: String? = null
        var activeBase = bases.first()

        for (b in bases) {
            try {
                val searchUrl = "$b/search?type=drama&keyword=${urlEncode(payload.title)}"
                val doc = app.get(searchUrl, headers = mapOf("User-Agent" to ua, "Referer" to "$b/")).document
                val candidates = doc.select("li a[href*=/drama-detail/]")
                var bestHref: String? = null
                var bestScore = 0.0
                for (a in candidates) {
                    val href = a.attr("href")
                    if (href.isBlank()) continue
                    val candTitle = a.attr("title").ifBlank {
                        a.parent()?.selectFirst("h3")?.text().orEmpty()
                    }
                    if (candTitle.isBlank()) continue
                    val score = matchTitleScore(payload.title, candTitle)
                    if (score > bestScore) {
                        bestScore = score
                        bestHref = href
                    }
                }
                if (bestHref != null && bestScore > 0.0) {
                    activeBase = b
                    detailUrl = resolveUrl(bestHref, b)
                    detailHtml = app.get(detailUrl, headers = mapOf("User-Agent" to ua, "Referer" to "$b/")).text
                    break
                }
            } catch (_: Exception) {
            }
        }

        val html = detailHtml ?: return false
        val epLinks = mutableListOf<Pair<String, Int?>>()
        val listIdx = html.indexOf("all-episode")
        if (listIdx >= 0) {
            val endIdx = html.indexOf("</ul>", listIdx).let { if (it >= 0) it else html.length }
            val block = html.substring(listIdx, endIdx)
            val liRegex = Regex("<li[^>]*>(.*?)</li>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            for (m in liRegex.findAll(block)) {
                val itemHtml = m.groupValues[1]
                val href = Regex("""<a\s[^>]*href="([^"]+)"""", RegexOption.IGNORE_CASE)
                    .find(itemHtml)?.groupValues?.get(1) ?: continue
                val epTitle = Regex("<h3[^>]*>([^<]*)</h3>", RegexOption.IGNORE_CASE)
                    .find(itemHtml)?.groupValues?.get(1)?.trim().orEmpty()
                val epNum = Regex("""episode\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
                    .find(epTitle)?.groupValues?.get(1)?.split(".")?.firstOrNull()?.toIntOrNull()
                epLinks.add(resolveUrl(href, activeBase) to epNum)
            }
        }
        val orderedEps = epLinks.reversed()
        if (orderedEps.isEmpty()) return false

        val targetEpUrl: String = if (payload.mediaType == "tv") {
            orderedEps.firstOrNull { it.second == payload.episode }?.first
                ?: orderedEps.getOrNull(payload.episode - 1)?.first
                ?: return false
        } else {
            orderedEps.first().first
        }

        val epHtml = try {
            app.get(targetEpUrl, headers = mapOf("User-Agent" to ua, "Referer" to (detailUrl ?: activeBase))).text
        } catch (_: Exception) {
            return false
        }

        val iframeSrc = Regex("""<iframe[^>]*src="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(epHtml)?.groupValues?.get(1) ?: return false
        val embedUrl = resolveUrl(iframeSrc, vidBasicOrigin)
        val embedHtml = try {
            app.get(embedUrl, headers = mapOf("User-Agent" to ua, "Referer" to targetEpUrl)).text
        } catch (_: Exception) {
            return false
        }

        var emittedAny = false
        val serverRegex = Regex("""<li[^>]*data-video="([^"]+)"[^>]*>(.*?)</li>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        for (m in serverRegex.findAll(embedHtml)) {
            val v = m.groupValues[1].trim()
            if (v.isBlank()) continue
            val resolvedServer = resolveUrl(v, vidBasicOrigin)

            if (v.contains("3rdplayer")) {
                val playerHtml = try {
                    app.get(
                        resolvedServer,
                        headers = mapOf("User-Agent" to ua, "Referer" to embedUrl, "Origin" to vidBasicOrigin)
                    ).text
                } catch (_: Exception) {
                    continue
                }

                val crypto = Regex("""data-name=['"]crypto['"][^>]*data-value=['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
                    .find(playerHtml)?.groupValues?.get(1)
                    ?: Regex("""data-value=['"]([^'"]+)['"][^>]*data-name=['"]crypto['"]""", RegexOption.IGNORE_CASE)
                        .find(playerHtml)?.groupValues?.get(1)
                    ?: continue

                val streamUrl = decryptVidBasic(crypto)?.takeIf { it.startsWith("http") } ?: continue

                try {
                    val subParam = URI(resolvedServer).rawQuery
                        ?.split("&")
                        ?.firstOrNull { it.startsWith("sub=") }
                        ?.substringAfter("sub=")
                    if (!subParam.isNullOrBlank()) {
                        val decodedSubParam = URLDecoder.decode(subParam, Charsets.UTF_8.name())
                        val subUrl = decryptVidBasic(decodedSubParam)?.takeIf { it.startsWith("http") }
                        if (subUrl != null) {
                            subtitleCallback.invoke(newSubtitleFile("English", subUrl))
                        }
                    }
                } catch (_: Exception) {
                }

                if (emitLink(
                        callback = callback,
                        streamName = shortServerTitle("Madurai", "KO", "1080p"),
                        url = streamUrl,
                        isM3u8 = streamUrl.contains(".m3u8", ignoreCase = true),
                        headers = mapOf("Referer" to "$vidBasicOrigin/", "Origin" to vidBasicOrigin, "User-Agent" to ua),
                        quality = Qualities.P1080.value
                    )
                ) {
                    emittedAny = true
                }
            } else {
                val lowerPath = try {
                    URI(resolvedServer).path?.lowercase().orEmpty()
                } catch (_: Exception) {
                    ""
                }
                if (lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".mp4")) {
                    if (emitLink(
                            callback = callback,
                            streamName = shortServerTitle("Madurai", "KO", "720p"),
                            url = resolvedServer,
                            isM3u8 = lowerPath.endsWith(".m3u8"),
                            headers = mapOf("Referer" to embedUrl, "User-Agent" to ua),
                            quality = Qualities.P720.value
                        )
                    ) {
                        emittedAny = true
                    }
                } else {
                    try {
                        loadExtractor(resolvedServer, embedUrl, subtitleCallback, callback)
                        emittedAny = true
                    } catch (_: Exception) {
                    }
                }
            }
        }

        return emittedAny
    }

    // ---------------------------------------------------------
    // DIRECT 5: YOUTUBE MOVIES (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun resolveYouTube(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (payload.mediaType != "movie") return false

        val searchUrl = "https://www.youtube.com/youtubei/v1/search?key=AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8&prettyPrint=false"
        val playerUrl = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        val androidUa = "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
        val webUa = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

        val officialChannels = setOf(
            "UCrtwzlQDYRs4vReNd_Ro91w",
            "UCvANYBOSmq2IasMM-djF-cQ",
            "UCD85jumzboZE1k_tsbPzuVQ",
            "UCWNylFF5xSiHkUgLBAkrg7Q",
            "UCcGv6BE6dGAzgVGf0Ds-SXw",
            "UCohACvzMUuJhJ7llReBHRag",
            "UCGH6FMbhlmVDUP96nQVYe2Q",
            "UCBOmfqgTZi7yDp4-3Lr_3lA",
            "UCEKWXRsfUHkan-D_ljU8Asw",
            "UCYauDsl-rswjQGpA0_-Z9Pw",
            "UCpcsv3Ow-8IhoUGDEfPetsQ",
            "UCyoXW-Dse7fURq30EWl_CUA",
            "UCzqUBVAHHK6vz2e7z94tBuQ"
        )

        val blockedPhrases = listOf(
            "explained", "explanation", "full story", "audio story", "movie story",
            "story in malayalam", "story in hindi", "story in tamil", "story explained",
            "movie explained", "explained in malayalam", "explained in hindi",
            "explained in tamil", "katha", "kadhay", "vivaranam", "summary",
            "review", "narration", "narrated", "trailer", "teaser", "songs",
            "scenes", "climax", "comedy scenes"
        )
        val blockedRegexes = blockedPhrases.map { Regex("\\b${Regex.escape(it)}\\b", RegexOption.IGNORE_CASE) }
        fun isBlocked(text: String): Boolean = blockedRegexes.any { it.containsMatchIn(text) }

        fun runsText(node: JSONObject?): String {
            if (node == null) return ""
            val simple = node.optString("simpleText", "")
            if (simple.isNotBlank()) return simple
            val runs = node.optJSONArray("runs") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                sb.append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
            }
            return sb.toString()
        }

        fun parseLength(str: String?): Int? {
            if (str.isNullOrBlank()) return null
            val parts = str.split(":")
            if (parts.size > 3) return null
            var sec = 0
            for (p in parts) {
                val n = p.toIntOrNull() ?: return null
                sec = sec * 60 + n
            }
            return sec
        }

        val queryParts = mutableListOf(payload.title)
        payload.releaseYear?.let { if (it > 0) queryParts.add(it.toString()) }
        queryParts.add("full movie")

        val searchBody = JSONObject().apply {
            put("context", JSONObject().put("client", JSONObject().apply {
                put("clientName", "WEB")
                put("clientVersion", "2.20240111.09.00")
                put("hl", "en")
                put("gl", "US")
            }))
            put("query", queryParts.joinToString(" "))
        }

        val searchJson = try {
            JSONObject(
                app.post(
                    searchUrl,
                    headers = mapOf("Content-Type" to "application/json", "User-Agent" to webUa),
                    json = searchBody.toString()
                ).text
            )
        } catch (_: Exception) {
            return false
        }

        data class YtCand(val videoId: String, val title: String, val durationSec: Int, val channelId: String, val description: String)

        val candidates = mutableListOf<YtCand>()
        val sections = searchJson
            .optJSONObject("contents")
            ?.optJSONObject("twoColumnSearchResultsRenderer")
            ?.optJSONObject("primaryContents")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")

        if (sections != null) {
            for (i in 0 until sections.length()) {
                val secItems = sections.optJSONObject(i)
                    ?.optJSONObject("itemSectionRenderer")
                    ?.optJSONArray("contents") ?: continue
                for (j in 0 until secItems.length()) {
                    val renderer = secItems.optJSONObject(j)?.optJSONObject("videoRenderer") ?: continue
                    val vid = renderer.optString("videoId", "")
                    val vTitle = runsText(renderer.optJSONObject("title"))
                    val dur = parseLength(renderer.optJSONObject("lengthText")?.optString("simpleText", ""))
                    if (vid.isBlank() || vTitle.isBlank() || dur == null) continue

                    var chanId = ""
                    val ownerRuns = renderer.optJSONObject("ownerText")?.optJSONArray("runs")
                    if (ownerRuns != null && ownerRuns.length() > 0) {
                        chanId = ownerRuns.optJSONObject(0)
                            ?.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                            ?.optString("browseId", "").orEmpty()
                    }
                    if (chanId.isBlank()) {
                        val bylineRuns = renderer.optJSONObject("longBylineText")?.optJSONArray("runs")
                        if (bylineRuns != null && bylineRuns.length() > 0) {
                            chanId = bylineRuns.optJSONObject(0)
                                ?.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("browseEndpoint")
                                ?.optString("browseId", "").orEmpty()
                        }
                    }
                    val desc = runsText(renderer.optJSONObject("descriptionSnippet"))
                    candidates.add(YtCand(vid, vTitle, dur, chanId, desc))
                }
            }
        }

        val wantedTokens = tokenize(payload.title).toSet()
        if (wantedTokens.isEmpty()) return false
        val wantedNorm = wantedTokens.joinToString(" ")

        val ranked = candidates.mapNotNull { cand ->
            val candTokens = tokenize(cand.title).toSet()
            if (!wantedTokens.all { candTokens.contains(it) }) return@mapNotNull null
            if (isBlocked("${cand.title} ${cand.description}")) return@mapNotNull null
            if (cand.durationSec < 3600) return@mapNotNull null

            val isOff = officialChannels.contains(cand.channelId)
            val startsTitle = tokenize(cand.title).joinToString(" ").startsWith(wantedNorm)
            if (!isOff && !startsTitle) return@mapNotNull null

            var rank = 0
            if (isOff) rank += 100
            if (startsTitle) rank += 10
            rank -= kotlin.math.abs(cand.durationSec - 7200) / 60
            cand to rank
        }.sortedByDescending { it.second }.map { it.first }

        var emittedAny = false
        for (cand in ranked.take(5)) {
            val playerBody = JSONObject().apply {
                put("context", JSONObject().put("client", JSONObject().apply {
                    put("clientName", "ANDROID")
                    put("clientVersion", "20.10.38")
                    put("userAgent", androidUa)
                    put("hl", "en")
                    put("timeZone", "UTC")
                    put("utcOffsetMinutes", 0)
                    put("osName", "Android")
                    put("osVersion", "11")
                }))
                put("videoId", cand.videoId)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val playerJson = try {
                JSONObject(
                    app.post(
                        playerUrl,
                        headers = mapOf("Content-Type" to "application/json", "User-Agent" to androidUa),
                        json = playerBody.toString()
                    ).text
                )
            } catch (_: Exception) {
                continue
            }

            if (playerJson.optJSONObject("playabilityStatus")?.optString("status", "") != "OK") continue

            val isOfficial = officialChannels.contains(cand.channelId)
            val shortDesc = playerJson.optJSONObject("videoDetails")?.optString("shortDescription", "").orEmpty()
            if (!isOfficial && shortDesc.isNotBlank() && isBlocked("${cand.title} $shortDesc")) continue

            val formats = playerJson.optJSONObject("streamingData")?.optJSONArray("formats") ?: continue
            var bestUrl = ""
            var bestHeight = -1
            var bestLabel = ""
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                val u = f.optString("url", "")
                val mime = f.optString("mimeType", "")
                if (u.isBlank() || !mime.startsWith("video/mp4")) continue
                val h = f.optInt("height", 0)
                if (h > bestHeight) {
                    bestHeight = h
                    bestUrl = u
                    bestLabel = f.optString("qualityLabel", "${h}p")
                }
            }
            if (bestUrl.isBlank()) continue

            val captionTracks = playerJson
                .optJSONObject("captions")
                ?.optJSONObject("playerCaptionsTracklistRenderer")
                ?.optJSONArray("captionTracks")
            if (captionTracks != null) {
                for (i in 0 until captionTracks.length()) {
                    val tr = captionTracks.optJSONObject(i) ?: continue
                    val baseSubUrl = tr.optString("baseUrl", "")
                    if (baseSubUrl.isBlank()) continue
                    val lang = runsText(tr.optJSONObject("name")).ifBlank { tr.optString("languageCode", "Unknown") }
                    subtitleCallback.invoke(newSubtitleFile(lang, "$baseSubUrl&fmt=vtt"))
                }
            }

            val qLabel = normalizeQualityLabel(bestLabel)
            if (emitLink(
                    callback = callback,
                    streamName = shortServerTitle("YT", "HI", qLabel),
                    url = bestUrl,
                    isM3u8 = false,
                    headers = mapOf("User-Agent" to androidUa),
                    quality = parseQuality(qLabel)
                )
            ) {
                emittedAny = true
            }
        }

        return emittedAny
    }

    // ---------------------------------------------------------
    // DIRECT 6: VIXSRC DIRECT (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun resolveVixSrc(
        payload: ResolvedMediaQuery,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (payload.tmdbId <= 0) return false
        val baseUrl = "https://vixsrc.to"
        val ua = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"
        val pageUrl = if (payload.mediaType == "tv") {
            "$baseUrl/tv/${payload.tmdbId}/${payload.season}/${payload.episode}"
        } else {
            "$baseUrl/movie/${payload.tmdbId}"
        }

        val html = try {
            app.get(pageUrl, headers = mapOf("User-Agent" to ua, "Referer" to "$baseUrl/")).text
        } catch (_: Exception) {
            return false
        }

        val urlMatch = Regex("""window\.masterPlaylist\s*=\s*\{[\s\S]*?url:\s*['"]([^'"]+)['"]""").find(html)
        val tokenMatch = Regex("""['"]token['"]\s*:\s*['"]([^'"]+)['"]""").find(html)
        val expiresMatch = Regex("""['"]expires['"]\s*:\s*['"]([^'"]+)['"]""").find(html)

        if (urlMatch == null || tokenMatch == null || expiresMatch == null) {
            return try {
                loadExtractor(pageUrl, baseUrl, subtitleCallback, callback)
                true
            } catch (_: Exception) {
                false
            }
        }

        val rawMaster = urlMatch.groupValues[1].let {
            when {
                it.startsWith("http") -> it
                it.startsWith("//") -> "https:$it"
                else -> "$baseUrl${if (it.startsWith("/")) "" else "/"}$it"
            }
        }
        val sep = if (rawMaster.contains("?")) "&" else "?"
        val masterUrl = "${rawMaster}${sep}token=${urlEncode(tokenMatch.groupValues[1])}&expires=${urlEncode(expiresMatch.groupValues[1])}&h=1&lang=en"

        return emitLink(
            callback = callback,
            streamName = shortServerTitle("VixSrc", "EN", "1080p"),
            url = masterUrl,
            isM3u8 = true,
            headers = mapOf("Referer" to pageUrl, "Origin" to baseUrl, "User-Agent" to ua),
            quality = Qualities.P1080.value
        )
    }

    // ---------------------------------------------------------
    // GENERIC EMBED FALLBACK (JsUnpacker + Base64)
    // ---------------------------------------------------------

    private suspend fun extractGenericFallback(
        embedUrl: String,
        serverLabel: String,
        refererUrl: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val embedOrigin = getOrigin(embedUrl)
            val embedHeaders = mapOf(
                "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                "Referer" to refererUrl
            )
            val embedHtml = app.get(embedUrl, referer = refererUrl, headers = embedHeaders).text
            val unpacked = JsUnpacker(embedHtml).unpack() ?: embedHtml

            val decodedChunks = StringBuilder("$embedHtml\n$unpacked")
            Regex("""["']([A-Za-z0-9+/=]{60,})["']""").findAll(embedHtml).forEach { b64Match ->
                try {
                    val decoded = String(Base64.decode(b64Match.groupValues[1], Base64.DEFAULT))
                    if (decoded.contains("http")) {
                        decodedChunks.append("\n").append(decoded)
                    }
                } catch (_: Exception) {
                }
            }

            val streamRegex = Regex(
                """["'](https?://[^"'\s<>]+?\.(?:m3u8|mp4)(?:\?[^"'\s<>]*)?)["']""",
                RegexOption.IGNORE_CASE
            )
            val streamUrl = streamRegex.findAll(decodedChunks.toString())
                .map { it.groupValues[1].replace("\\/", "/") }
                .firstOrNull { !it.contains("preview") && !it.contains("thumb") }

            if (!streamUrl.isNullOrEmpty()) {
                val streamType = when {
                    streamUrl.contains(".m3u8", true) -> ExtractorLinkType.M3U8
                    streamUrl.contains(".mpd", true) -> ExtractorLinkType.DASH
                    else -> ExtractorLinkType.VIDEO
                }
                callback(
                    newExtractorLink(
                        source = name,
                        name = formatServerTitle(serverLabel),
                        url = streamUrl,
                        type = streamType
                    ) {
                        this.referer = embedUrl
                        this.quality = Qualities.Unknown.value
                        this.headers = mapOf(
                            "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                            "Referer" to embedUrl,
                            "Origin" to embedOrigin
                        )
                    }
                )
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    // ---------------------------------------------------------
    // TERABOX EXTRACTOR (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun extractTeraBox(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emitted = mutableSetOf<String>()

        if (loadExtractor(url, referer, subtitleCallback, callback)) {
            found = true
        }

        val surl = Regex("""[?&]surl=([^&#]+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1)?.trim()

        val tbHeaders = mapOf(
            "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
            "Accept" to "application/json, text/plain, */*",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to url
        )

        try {
            val resp = app.get(url, headers = defaultHeaders, referer = referer)
            val html = resp.text.replace("\\/", "/").replace("&amp;", "&")

            val streamRegex = Regex(
                """https?://[^\s"'<>\\]+(?:\.m3u8|\.mp4|dlink|stream)[^\s"'<>\\]*""",
                RegexOption.IGNORE_CASE
            )
            streamRegex.findAll(html).forEach { m ->
                val raw = m.value.trim().trimEnd(',', ';', ')', ']', '}')
                if (raw.startsWith("http") && emitted.add(raw)) {
                    val isHls = raw.substringBefore("?").lowercase().endsWith(".m3u8")
                    callback(
                        newExtractorLink(
                            source = name,
                            name = if (isHls) "$name - TeraBox HLS" else "$name - TeraBox Stream",
                            url = raw,
                            type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = url
                            this.headers = tbHeaders
                        }
                    )
                    found = true
                }
            }

            if (!surl.isNullOrBlank()) {
                val apiEndpoints = listOf(
                    "https://www.1024tera.com/api/shorturlinfo?surl=${URLEncoder.encode(surl, "UTF-8")}&root=1",
                    "https://www.1024tera.com/share/list?shorturl=${URLEncoder.encode(surl, "UTF-8")}&root=1&page=1&num=20"
                )
                for (api in apiEndpoints) {
                    try {
                        val apiResp = app.get(api, headers = tbHeaders, cookies = resp.cookies).text
                        val dlinks = Regex("""["'](?:dlink|fast_dlink|stream_url|url)["']\s*:\s*["'](https?://[^"']+)["']""")
                            .findAll(apiResp)
                            .map { it.groupValues[1].replace("\\/", "/").replace("&amp;", "&") }
                        for (dl in dlinks) {
                            if (emitted.add(dl)) {
                                callback(
                                    newExtractorLink(
                                        source = name,
                                        name = "$name - TeraBox Direct",
                                        url = dl,
                                        type = ExtractorLinkType.VIDEO
                                    ) {
                                        this.referer = url
                                        this.headers = tbHeaders
                                    }
                                )
                                found = true
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }

        return found
    }

    // ---------------------------------------------------------
    // PIXELDRAIN EXTRACTOR (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun extractPixeldrain(
        url: String,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val fileId = Regex("""/u/([a-zA-Z0-9]+)""").find(url)?.groupValues?.get(1)
            ?: Regex("""/api/file/([a-zA-Z0-9]+)""").find(url)?.groupValues?.get(1)
            ?: url.substringAfterLast("/").substringBefore("?")

        return if (fileId.isNotEmpty()) {
            val directApiUrl = "https://pixeldrain.com/api/file/$fileId"
            callback(
                newExtractorLink(
                    source = name,
                    name = "$name - Pixeldrain Direct",
                    url = directApiUrl,
                    type = ExtractorLinkType.VIDEO
                )
            )
            true
        } else {
            false
        }
    }

    // ---------------------------------------------------------
    // GOOGLE DRIVE EXTRACTOR (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun extractGDrive(
        url: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emitted = mutableSetOf<String>()

        val fileId = Regex("""(?:/d/|id=)([a-zA-Z0-9_-]{15,})""")
            .find(url)?.groupValues?.get(1)

        if (!fileId.isNullOrEmpty()) {
            val gdriveHeaders = mapOf(
                "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                "Referer" to "https://drive.google.com/",
                "Accept" to "*/*"
            )

            val candidateUrls = listOf(
                "https://drive.usercontent.google.com/u/0/uc?id=$fileId&export=download",
                "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
            )

            for (cand in candidateUrls) {
                var finalStreamUrl = cand
                try {
                    val resp = app.get(
                        cand,
                        headers = gdriveHeaders,
                        allowRedirects = false
                    )
                    val loc = resp.headers["location"] ?: resp.headers["Location"]
                    if (!loc.isNullOrBlank()) {
                        finalStreamUrl = resolveRelativeUrl(cand, loc)
                    } else {
                        val formAction = resp.document
                            .selectFirst("form[action]")
                            ?.absUrl("action")
                        if (!formAction.isNullOrBlank()) {
                            val params = resp.document
                                .select("form[action] input[name]")
                                .joinToString("&") { inp ->
                                    val k = URLEncoder.encode(inp.attr("name"), "UTF-8")
                                    val v = URLEncoder.encode(inp.attr("value"), "UTF-8")
                                    "$k=$v"
                                }
                            finalStreamUrl = if (params.isNotEmpty()) "$formAction?$params" else formAction
                        }
                    }
                } catch (_: Exception) {
                }

                if (emitted.add(finalStreamUrl)) {
                    callback(
                        newExtractorLink(
                            source = name,
                            name = "$name - GDrive Stream",
                            url = finalStreamUrl,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.referer = "https://drive.google.com/"
                            this.quality = Qualities.P720.value
                            this.headers = gdriveHeaders
                        }
                    )
                    found = true
                }
            }
        }

        val extractorFound = loadExtractor(
            url,
            "https://drive.google.com/",
            subtitleCallback,
            callback
        )

        return found || extractorFound
    }

    // ---------------------------------------------------------
    // XCLOUD EXTRACTOR (TITLED: HindiDrama)
    // ---------------------------------------------------------

    private suspend fun emitXCloudHls(
        hlsUrl: String,
        refererUrl: String = xcloudStreamReferer,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (!isXCloudHlsUrl(hlsUrl)) return false

        val originUrl = try {
            val u = URI(refererUrl)
            "${u.scheme}://${u.host}"
        } catch (_: Exception) {
            "https://stream.xcloud1.lol"
        }

        callback(
            newExtractorLink(
                source = name,
                name = "$name - XCloud HLS",
                url = hlsUrl,
                type = ExtractorLinkType.M3U8
            ) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
                this.headers = mapOf(
                    "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                    "Accept" to "*/*",
                    "Referer" to refererUrl,
                    "Origin" to originUrl
                )
            }
        )

        return true
    }

    private suspend fun emitXCloudVideoLink(
        rawUrl: String,
        label: String,
        refererUrl: String,
        sessionCookies: Map<String, String>,
        emittedUrls: MutableSet<String>,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val fullUrl = resolveRelativeUrl(refererUrl, rawUrl)
        if (isIgnoredOrAdUrl(fullUrl)) return false

        if (isXCloudHlsUrl(fullUrl)) {
            if (!emittedUrls.add(fullUrl)) return false
            return emitXCloudHls(fullUrl, refererUrl, callback)
        }

        var targetUrl = fullUrl
        var hops = 0
        while (hops < 4) {
            hops++
            try {
                val resp = app.get(
                    targetUrl,
                    headers = defaultHeaders,
                    referer = refererUrl,
                    cookies = sessionCookies,
                    allowRedirects = false
                )
                val loc = resp.headers["location"] ?: resp.headers["Location"]
                if (!loc.isNullOrBlank()) {
                    val next = resolveRelativeUrl(targetUrl, loc)
                    if (isIgnoredOrAdUrl(next) || next == targetUrl) break
                    targetUrl = next
                    if (isXCloudHlsUrl(targetUrl)) break
                    continue
                }
                break
            } catch (_: Exception) {
                break
            }
        }

        if (isIgnoredOrAdUrl(targetUrl) || !emittedUrls.add(targetUrl)) {
            return false
        }

        if (isXCloudHlsUrl(targetUrl)) {
            return emitXCloudHls(targetUrl, refererUrl, callback)
        }

        val cookieHeader = sessionCookies.entries.joinToString("; ") {
            "${it.key}=${it.value}"
        }

        callback(
            newExtractorLink(
                source = name,
                name = formatServerTitle(label),
                url = targetUrl,
                type = ExtractorLinkType.VIDEO
            ) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
                val headers = mutableMapOf(
                    "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                    "Accept" to "*/*",
                    "Referer" to refererUrl
                )
                if (cookieHeader.isNotEmpty()) {
                    headers["Cookie"] = cookieHeader
                }
                this.headers = headers
            }
        )

        return true
    }

    private fun extractXCloudConfigValue(html: String, key: String): String? {
        val escapedKey = Regex.escape(key)
        val patterns = listOf(
            Regex("""["']?$escapedKey["']?\s*:\s*["']((?:\\.|[^"'\\])+)["']""", RegexOption.IGNORE_CASE),
            Regex("""(?:var|let|const)\s+$escapedKey\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""$escapedKey\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )

        for (pattern in patterns) {
            val value = pattern.find(html)?.groupValues?.getOrNull(1)
                ?.replace("\\/", "/")
                ?.replace("\\u0026", "&")
                ?.replace("\\u003d", "=")
                ?.replace("&amp;", "&")
                ?.trim()

            if (!value.isNullOrBlank() && value != "null" && value != "undefined") {
                return value
            }
        }

        return null
    }

    private suspend fun extractXCloud(
        url: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emittedUrls = mutableSetOf<String>()

        if (isXCloudHlsUrl(url)) {
            return emitXCloudHls(url, xcloudStreamReferer, callback)
        }

        try {
            val resolvedUrl = resolveIntermediateUrl(url)
            if (isXCloudHlsUrl(resolvedUrl)) {
                return emitXCloudHls(resolvedUrl, xcloudStreamReferer, callback)
            }

            val cleanPath = resolvedUrl
                .substringBefore("?")
                .substringBefore("#")
                .trimEnd('/')

            val mediaId = cleanPath
                .substringAfterLast("/")
                .removePrefix("stream_")
                .trim()

            val streamPages = linkedSetOf<String>()
            var baseCookies = emptyMap<String, String>()

            if (mediaId.isNotEmpty() && mediaId.length >= 6) {
                streamPages.add("https://stream.xcloud1.lol/$mediaId")
            }

            try {
                val landingResp = app.get(
                    resolvedUrl,
                    headers = defaultHeaders,
                    referer = xcloudReferer
                )

                val landingFinalUrl = landingResp.url.ifEmpty { resolvedUrl }
                baseCookies = landingResp.cookies
                streamPages.add(landingFinalUrl)

                landingResp.document.select("a[href], [data-href], [data-url]").forEach { el ->
                    val rawHref = when {
                        el.hasAttr("href") -> el.absUrl("href")
                        el.hasAttr("data-href") -> resolveRelativeUrl(landingFinalUrl, el.attr("data-href"))
                        el.hasAttr("data-url") -> resolveRelativeUrl(landingFinalUrl, el.attr("data-url"))
                        else -> ""
                    }

                    if (rawHref.isBlank() || isIgnoredOrAdUrl(rawHref)) return@forEach

                    when {
                        rawHref.contains("stream.xcloud", ignoreCase = true) ||
                            rawHref.contains("/stream_", ignoreCase = true) -> {
                            streamPages.add(rawHref)
                        }

                        rawHref.contains("/apis/cloud/redirect/", ignoreCase = true) ||
                            rawHref.contains("/apis/cloud2/redirect/", ignoreCase = true) ||
                            rawHref.contains("/apis/redirect/", ignoreCase = true) -> {
                            val btnLabel = el.text().trim().ifEmpty { "XCloud Direct" }
                            if (
                                emitXCloudVideoLink(
                                    rawHref,
                                    btnLabel,
                                    landingFinalUrl,
                                    baseCookies,
                                    emittedUrls,
                                    callback
                                )
                            ) {
                                found = true
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                streamPages.add(resolvedUrl)
            }

            if (mediaId.isNotEmpty() && mediaId.length >= 6) {
                streamPages.add("https://xcloud.tattoo/stream_$mediaId")
                streamPages.add("https://xcloud1.lol/stream_$mediaId")
            }

            for (pageUrl in streamPages) {
                try {
                    val resp = app.get(
                        pageUrl,
                        headers = defaultHeaders,
                        referer = xcloudReferer,
                        cookies = baseCookies
                    )

                    val finalPlayerUrl = resp.url.ifEmpty { pageUrl }
                    val playerCookies = baseCookies + resp.cookies

                    val html = resp.text
                        .replace("\\/", "/")
                        .replace("&amp;", "&")
                        .replace("\\u0026", "&")
                        .replace("\\u003d", "=")

                    val subtitleRegex = Regex(
                        """"lang"\s*:\s*"([^"]+)"[^}]*?"tgid"\s*:\s*(\d+)""",
                        RegexOption.IGNORE_CASE
                    )

                    subtitleRegex.findAll(html).forEach { match ->
                        subtitleCallback(
                            SubtitleFile(
                                match.groupValues[1],
                                "https://sub.xcloud.icu/${match.groupValues[2]}"
                            )
                        )
                    }

                    val workerDomains = Regex(
                        """https?://[a-zA-Z0-9.-]+\.workers\.dev""",
                        RegexOption.IGNORE_CASE
                    ).findAll(html)
                        .map { it.value.trimEnd('/') }
                        .distinct()
                        .toList()

                    val hlsLinks = linkedSetOf<String>()

                    val hlsConfigKeys = listOf(
                        "hlsUrl",
                        "photosHlsUrl",
                        "HLS_URL",
                        "PHOTOS_HLS_URL"
                    )

                    for (key in hlsConfigKeys) {
                        val rawVal = extractXCloudConfigValue(html, key) ?: continue
                        if (rawVal.startsWith("http://") || rawVal.startsWith("https://")) {
                            hlsLinks.add(rawVal)
                        } else if (rawVal.startsWith("/hls/") || rawVal.startsWith("/m3u8/")) {
                            if (workerDomains.isNotEmpty()) {
                                workerDomains.forEach { domain ->
                                    hlsLinks.add("$domain$rawVal")
                                }
                            } else {
                                hlsLinks.add(resolveRelativeUrl(finalPlayerUrl, rawVal))
                            }
                        }
                    }

                    val hlsPatterns = listOf(
                        Regex(
                            """https?://[a-zA-Z0-9.-]+\.workers\.dev/(?:hls|m3u8)/[^\s"'<>\\]+""",
                            RegexOption.IGNORE_CASE
                        ),
                        Regex(
                            """https?://[^\s"'<>\\]+\.m3u8(?:\?[^\s"'<>\\]*)?""",
                            RegexOption.IGNORE_CASE
                        ),
                        Regex(
                            """(?:src|file|source|url|hls|playlist)\s*[:=]\s*["'](https?://[^"']+)["']""",
                            RegexOption.IGNORE_CASE
                        )
                    )

                    hlsPatterns.forEach { pattern ->
                        pattern.findAll(html).forEach { match ->
                            val candidate = if (
                                match.groupValues.size > 1 &&
                                match.groupValues[1].startsWith("http")
                            ) {
                                match.groupValues[1]
                            } else {
                                match.value
                            }
                                .replace("\\/", "/")
                                .replace("&amp;", "&")
                                .trim()
                                .trimEnd(',', ';', ')', ']', '}')

                            if (isXCloudHlsUrl(candidate)) {
                                hlsLinks.add(candidate)
                            }
                        }
                    }

                    for (hlsUrl in hlsLinks) {
                        if (emittedUrls.add(hlsUrl)) {
                            if (emitXCloudHls(hlsUrl, finalPlayerUrl, callback)) {
                                found = true
                            }
                        }
                    }

                    val videoConfigKeys = listOf(
                        "primaryUrl" to "XCloud Server 1",
                        "PRIMARY_URL" to "XCloud Server 1",
                        "wasabiUrl" to "XCloud Server 2",
                        "WASABI_URL" to "XCloud Server 2"
                    )

                    for ((key, label) in videoConfigKeys) {
                        val rawVal = extractXCloudConfigValue(html, key) ?: continue
                        if (
                            emitXCloudVideoLink(
                                rawVal,
                                label,
                                finalPlayerUrl,
                                playerCookies,
                                emittedUrls,
                                callback
                            )
                        ) {
                            found = true
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }

        return found
    }

    // ---------------------------------------------------------
    // GENERAL UTILITIES
    // ---------------------------------------------------------

    private fun tokenize(input: String): List<String> = input
        .lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .split(" ")
        .filter { it.isNotBlank() }

    private fun matchTitleScore(wantRaw: String, candRaw: String): Double {
        val candCleaned = candRaw.replace(Regex("\\(\\d{4}\\)"), "").trim()
        val want = tokenize(wantRaw).joinToString("")
        val cand = tokenize(candCleaned).joinToString("")
        if (want.isEmpty() || cand.isEmpty()) return 0.0
        if (cand == want) return 100.0
        var score = 0.0
        if (cand.startsWith(want) || want.startsWith(cand)) {
            score += 40.0
        } else if (cand.contains(want) || want.contains(cand)) {
            score += 25.0
        }
        val wSet = tokenize(wantRaw).toSet()
        val cSet = tokenize(candCleaned).toSet()
        if (wSet.isNotEmpty() && cSet.isNotEmpty()) {
            val inter = wSet.intersect(cSet).size.toDouble()
            val union = wSet.union(cSet).size.toDouble()
            score += 35.0 * (inter / union)
        }
        return score
    }

    private fun parseQuality(raw: String): Int {
        val clean = raw.lowercase()
        return when {
            clean.contains("2160") || clean.contains("2021") || clean.contains("4k") -> Qualities.P2160.value
            clean.contains("1440") || clean.contains("2k") -> 1440
            clean.contains("1080") -> Qualities.P1080.value
            clean.contains("720") -> Qualities.P720.value
            clean.contains("480") -> Qualities.P480.value
            else -> Qualities.P720.value
        }
    }

    private fun generateDeviceId(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { String.format("%02x", it) }
    }

    private fun md5(input: ByteArray): String {
        return MessageDigest.getInstance("MD5").digest(input)
            .joinToString("") { String.format("%02x", it) }
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
}
