package com.hungrysturdy

import android.net.Uri
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class BiggBossBingeProvider : MainAPI() {

    companion object {
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Mobile Safari/537.36"

        const val BINGE_BRAND_INFO_BASE =
            "https://tb.tapi.videoready.tv/content-subscriber-detail/api/content/info/brand"

        val SFLIX_WEB_DOMAINS = listOf(
            "https://sflix.film",
            "https://h5-api.aoneroom.com",
            "https://movie-box.co",
            "https://123moviesfree.club"
        )

        val PRMOVIES_MIRRORS = listOf(
            "https://prmovies.com.cv",
            "https://prmovies.kids",
            "https://prmovies.coupons",
            "https://prmovies.com"
        )

        private val BIGG_BOSS_LANG_QUERIES = listOf(
            "Bigg Boss",
            "Bigg Boss Hindi",
            "Bigg Boss Tamil",
            "Bigg Boss Telugu",
            "Bigg Boss Kannada",
            "Bigg Boss Malayalam"
        )

        private const val TOKEN_BOOTSTRAP_URL =
            "https://apig.inmoviebox.com/wefeed-mobile-bff/tab/ranking-list?tabId=0&categoryType=4516404531735022304&page=1&perPage=1"

        private const val SECRET_DEFAULT_B64 =
            "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw=="

        var bearerToken: String? = null

        fun decodeJwtExpiry(token: String): Long {
            return try {
                val payload = token.split(".").getOrNull(1) ?: return 0L
                val std = payload.replace("-", "+").replace("_", "/")
                val padded = std + "=".repeat((4 - (std.length % 4)) % 4)
                val json = String(Base64.getUrlDecoder().decode(padded))
                JSONObject(json).getLong("exp")
            } catch (_: Exception) {
                0L
            }
        }

        fun isTokenValid(token: String?): Boolean {
            if (token.isNullOrBlank()) return false
            return decodeJwtExpiry(token) > (System.currentTimeMillis() / 1000) + 3600
        }
    }

    override var mainUrl = "https://h5-api.aoneroom.com"
    private val bingeBaseUrl = "https://www.tataplaybinge.com"
    private val playerUrl = "https://mzfi.me"
    private val rkApiBase = "$mainUrl/wefeed-h5api-bff"
    private var prmoviesActiveDomain = "https://prmovies.coupons"
    private var bingeCookieValue = "d8e4cdce-0f10-4583-a6e8-bd7cfc456e91-p"

    override var name = "Bigg Boss (Hi/Tm/Tl/Kn/Mal)"
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Live)
    override var lang = "hi"
    override val hasMainPage = true
    override val hasDownloadSupport = false

    private val random = SecureRandom()
    private val deviceId: String = generateDeviceId()
    private val mapper = jacksonObjectMapper()

    private val modernUserAgent =
        "com.community.mbox.in/50020130 (Linux; U; Android 14; en_IN; Pixel 8; Build/UD1A.230803.041; Cronet/145.0.7582.0)"

    private val modernClientInfo =
        "{\"package_name\":\"com.community.mbox.in\",\"version_name\":\"4.0.03.0920.03\",\"version_code\":50020130," +
            "\"os\":\"android\",\"os_version\":\"14\",\"device_id\":\"$deviceId\",\"install_store\":\"official\"," +
            "\"gaid\":\"1b2212c1-dadf-43c3-a0c8-bd6ce48ae22d\",\"brand\":\"Google\",\"model\":\"Pixel 8\"," +
            "\"system_language\":\"en\",\"net\":\"NETWORK_WIFI\",\"region\":\"IN\",\"timezone\":\"Asia/Calcutta\",\"sp_code\":\"\"}"

    private val sflixCookies =
        "sflix_i18n_lang=en; _ga=GA1.1.622965780.1794742147; " +
            "sflix_token=%22eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1aWQiOjE5NjY4NTU1NTcyNzgwNjIyNzYsImF0cCI6MywiZXh0IjoiMTc5NDc0MjE0NyIsImV4cCI6MTgwMjUxODE0NywiaWF0IjoxNzk0NzQxODQ3fQ.8aOIckQOSKyISQdl85SAJvuMlhXfWodHmcPOIvlg0pM%22; " +
            "vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; " +
            "dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724"

    private val prmoviesCookies =
        "_ga=GA1.1.1629448397.1794059276; domain-alert=1; fpestid=qKEJFcR_c3RLFa6Kn--eeRQW2dShUUkgk5lB1Hx76DaGCwYwnn5wDmCy7qWmMUlFPnD5Zw; _ga_7BWGJ9MXSS=GS2.1.s1794059275\$o1\$g1\$t1794059680\$j60\$l0\$h0"

    private val posterHeaders = mapOf(
        "Referer" to "https://movie-box.co/",
        "User-Agent" to WEB_USER_AGENT
    )

    private val bingeHeaders: Map<String, String>
        get() = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36",
            "Referer" to "$bingeBaseUrl/watch/shows/bigg-boss/32038?breadCrumbSource=shows",
            "Origin" to bingeBaseUrl,
            "Accept" to "application/json",
            "Cookie" to "binge_cookie=$bingeCookieValue"
        )

    private val rkHeaders: Map<String, String>
        get() = mapOf(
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

    private val cfMutexMap = ConcurrentHashMap<String, Mutex>()
    private val cfKillerMap = ConcurrentHashMap<String, CloudflareKiller>()

    override val mainPage = mainPageOf(
        "all_languages" to "All Languages (Hi/Tm/Tl/Kn/Mal)",
        "Bigg Boss Hindi" to "Bigg Boss Hindi",
        "Bigg Boss Tamil" to "Bigg Boss Tamil",
        "Bigg Boss Telugu" to "Bigg Boss Telugu",
        "Bigg Boss Kannada" to "Bigg Boss Kannada",
        "Bigg Boss Malayalam" to "Bigg Boss Malayalam"
    )

    private fun isBiggBossTitle(title: String?): Boolean {
        if (title.isNullOrBlank()) return false
        val t = title.lowercase(Locale.ROOT)
        return t.contains("bigg boss") || t.contains("big boss") || t.startsWith("bbmal") || t.startsWith("bbhin")
    }

    private fun detectLanguageTag(title: String): String {
        val t = title.lowercase(Locale.ROOT)
        return when {
            t.contains("tamil") || t.contains("பிக் பாஸ்") -> "Tamil"
            t.contains("telugu") || t.contains("బిగ్ బాస్") -> "Telugu"
            t.contains("kannada") || t.contains("ಬಿಗ್ ಬಾಸ್") -> "Kannada"
            t.contains("malayalam") || t.contains("bbmal") || t.contains("ബിഗ് ബോസ്") -> "Malayalam"
            t.contains("hindi") || t.contains("bbhin") || t.contains("बिग बॉस") -> "Hindi"
            else -> "Hindi / Multi"
        }
    }

    private fun formatPosterUrl(rawUrl: String?, width: Int = 400): String? {
        val url = rawUrl?.trim()?.takeIf { it.startsWith("http") } ?: return null
        if (url.contains("aoneroom.com", ignoreCase = true) && !url.contains("x-oss-process=")) {
            val sep = if (url.contains("?")) "&" else "?"
            return "$url${sep}x-oss-process=image/resize,w_$width/format,webp"
        }
        return url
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

    private fun generateXClientToken(timestamp: Long = System.currentTimeMillis()): String {
        val ts = timestamp.toString()
        return ts + "," + md5(ts.reversed().toByteArray())
    }

    private fun buildCanonicalString(
        method: String,
        accept: String?,
        contentType: String?,
        url: String,
        body: String?,
        timestamp: Long
    ): String {
        return try {
            val parsed = URI(url)
            val path = parsed.path ?: ""
            val rawQuery = parsed.rawQuery
            val query = if (!rawQuery.isNullOrBlank()) {
                rawQuery.split("&").mapNotNull {
                    val p = it.split("=")
                    if (p.isEmpty()) null else p[0] to (p.getOrNull(1) ?: "")
                }.sortedBy { it.first }.joinToString("&") { "${it.first}=${it.second}" }
            } else ""
            val canonicalUrl = if (query.isNotEmpty()) "$path?$query" else path
            val bodyHash = if (body != null) md5(body.toByteArray()) else ""
            val bodyLength = body?.toByteArray()?.size?.toString() ?: ""
            method.uppercase(Locale.ROOT) + "\n" + (accept ?: "") + "\n" + (contentType ?: "") + "\n" +
                bodyLength + "\n" + timestamp + "\n" + bodyHash + "\n" + canonicalUrl
        } catch (_: Exception) {
            method.uppercase(Locale.ROOT) + "\n" + (accept ?: "") + "\n" + (contentType ?: "") + "\n\n" + timestamp + "\n\n"
        }
    }

    private fun generateXTrSignature(
        method: String,
        accept: String?,
        contentType: String?,
        url: String,
        body: String?,
        timestamp: Long = System.currentTimeMillis()
    ): String {
        val canonical = buildCanonicalString(method, accept, contentType, url, body, timestamp)
        val secretBytes = Base64.getDecoder().decode(String(Base64.getDecoder().decode(SECRET_DEFAULT_B64)))
        val mac = Mac.getInstance("HmacMD5")
        mac.init(SecretKeySpec(secretBytes, "HmacMD5"))
        val signature = Base64.getEncoder().encodeToString(mac.doFinal(canonical.toByteArray()))
        return "$timestamp|2|$signature"
    }

    private suspend fun fetchAnonymousToken(forceRefresh: Boolean = false): String {
        if (!forceRefresh && isTokenValid(bearerToken)) return bearerToken!!
        return try {
            val ts = System.currentTimeMillis()
            val headers = mapOf(
                "user-agent" to modernUserAgent,
                "accept" to "application/json",
                "content-type" to "application/json",
                "x-client-token" to generateXClientToken(ts),
                "x-tr-signature" to generateXTrSignature("GET", "application/json", "application/json", TOKEN_BOOTSTRAP_URL, null, ts),
                "x-client-info" to modernClientInfo,
                "x-client-status" to "0"
            )
            val resp = app.get(TOKEN_BOOTSTRAP_URL, headers = headers)
            val token = resp.headers["x-user"]?.let { runCatching { JSONObject(it).optString("token") }.getOrNull() }
            if (!token.isNullOrBlank()) {
                bearerToken = token
                token
            } else {
                bearerToken ?: ""
            }
        } catch (_: Exception) {
            bearerToken ?: ""
        }
    }

    private suspend fun buildMobileAuthHeaders(url: String): Map<String, String> {
        val ts = System.currentTimeMillis()
        val headers = mutableMapOf(
            "user-agent" to modernUserAgent,
            "accept" to "application/json",
            "content-type" to "application/json",
            "x-client-token" to generateXClientToken(ts),
            "x-tr-signature" to generateXTrSignature("GET", "application/json", "application/json", url, null, ts),
            "x-client-info" to modernClientInfo,
            "x-client-status" to "0"
        )
        val token = fetchAnonymousToken()
        if (token.isNotBlank()) headers["Authorization"] = "Bearer $token"
        return headers
    }

    private fun mutexFor(url: String): Mutex =
        cfMutexMap.getOrPut(try { Uri.parse(url).host ?: prmoviesActiveDomain } catch (_: Exception) { prmoviesActiveDomain }) { Mutex() }

    private fun killerFor(url: String): CloudflareKiller =
        cfKillerMap.getOrPut(try { Uri.parse(url).host ?: prmoviesActiveDomain } catch (_: Exception) { prmoviesActiveDomain }) { CloudflareKiller() }

    private fun isCloudflarePage(response: NiceResponse): Boolean = response.code in listOf(403, 503)

    private suspend fun fetchPrmoviesSingle(targetUrl: String, referer: String? = null): NiceResponse? {
        return try {
            val headers = mapOf(
                "User-Agent" to WEB_USER_AGENT,
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
                "Accept-Language" to "en-US,en;q=0.9",
                "Cookie" to prmoviesCookies
            )
            val response = app.get(targetUrl, headers = headers, referer = referer)
            val resolved = if (!isCloudflarePage(response)) {
                response
            } else {
                mutexFor(targetUrl).withLock {
                    val cfKiller = killerFor(targetUrl)
                    val retry = app.get(targetUrl, headers = headers, interceptor = cfKiller, referer = referer)
                    if (isCloudflarePage(retry)) {
                        cfKiller.savedCookies.clear()
                        app.get(targetUrl, headers = headers, interceptor = cfKiller, referer = referer)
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

    private suspend fun getPrmoviesPage(url: String, referer: String? = null): NiceResponse? {
        val matched = PRMOVIES_MIRRORS.firstOrNull { url.startsWith(it, ignoreCase = true) }
            ?: return fetchPrmoviesSingle(url, referer)

        val candidates = (listOf(prmoviesActiveDomain.trimEnd('/')) + PRMOVIES_MIRRORS).distinct()
        for (domain in candidates) {
            val candidateUrl = domain + url.substring(matched.length)
            val res = fetchPrmoviesSingle(candidateUrl, referer)
            if (res != null) {
                prmoviesActiveDomain = domain
                return res
            }
        }
        return null
    }

    private suspend fun fetchBingeBrandInfo(brandId: String = "32038"): BingeBrandData? {
        val cleanId = brandId.trim().ifEmpty { "32038" }
        return runCatching {
            app.get("$BINGE_BRAND_INFO_BASE/$cleanId", headers = bingeHeaders)
                .parsedSafe<BingeBrandResponse>()?.data
        }.getOrNull()
    }

    private suspend fun fetchBingeEpisodesPaginated(
        baseListUrl: String,
        fallbackSlug: String,
        fallbackLang: String
    ): List<Episode> {
        val episodes = mutableListOf<Episode>()
        val seenIds = mutableSetOf<Long>()
        var offset = 0
        val limit = 20

        while (offset <= 200) {
            val sep = if (baseListUrl.contains("?")) "&" else "?"
            val pageUrl = if (baseListUrl.contains("offset=") || baseListUrl.contains("limit=")) {
                baseListUrl
            } else {
                "$baseListUrl${sep}offset=$offset&limit=$limit"
            }

            val resp = runCatching {
                app.get(pageUrl, headers = bingeHeaders).parsedSafe<BingeEpisodesResponse>()?.data
            }.getOrNull() ?: break

            val items = resp.items.orEmpty()
            if (items.isEmpty()) break

            for (item in items) {
                val itemId = item.id ?: continue
                if (!seenIds.add(itemId)) continue

                val epNum = item.episodeId ?: (episodes.size + 1)
                val seasonNum = (item.season ?: 8).coerceAtLeast(1)
                val langName = item.audio?.firstOrNull()
                    ?: item.languages?.firstOrNull()
                    ?: fallbackLang
                val durationMin = item.totalDuration?.toIntOrNull()?.div(60)

                val playJson = PlayLoadData(
                    subjectId = "",
                    detailPath = fallbackSlug,
                    se = seasonNum,
                    ep = epNum,
                    langName = langName,
                    bingeContentId = itemId,
                    bingeProviderContentId = item.providerContentId ?: ""
                ).toJson()

                episodes.add(
                    newEpisode(playJson) {
                        this.name = item.title?.trim()?.takeIf { it.isNotBlank() } ?: "Episode $epNum"
                        this.season = seasonNum
                        this.episode = epNum
                        this.posterUrl = item.boxCoverImage ?: item.posterImage
                        this.description = item.description
                        this.runTime = durationMin
                    }
                )
            }

            val total = resp.total ?: items.size
            offset += items.size
            if (offset >= total || baseListUrl.contains("offset=") || baseListUrl.contains("limit=")) {
                break
            }
        }

        return episodes
    }

    private suspend fun queryRkSubjects(keyword: String, page: Int = 1, perPage: Int = 30): List<RKSubject> {
        val cleanKw = keyword.trim()
        if (cleanKw.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(cleanKw, "UTF-8")

        val resp = runCatching {
            app.post(
                "$rkApiBase/subject/search",
                headers = rkHeaders,
                json = mapOf("keyword" to cleanKw, "page" to page, "perPage" to perPage, "subjectType" to 0)
            ).parsedSafe<RKListApiResponse>()
        }.getOrNull() ?: runCatching {
            app.get("$rkApiBase/subject/search?keyword=$encoded&page=$page&perPage=$perPage&subjectType=0", headers = rkHeaders)
                .parsedSafe<RKListApiResponse>()
        }.getOrNull()

        return (resp?.data?.items ?: resp?.data?.subjectList ?: emptyList())
            .filter { isBiggBossTitle(it.title) || isBiggBossTitle(cleanKw) }
    }

    private fun RKSubject.toBiggBossSearchResponse(): SearchResponse? {
        val rawTitle = title?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val dp = detailPath?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val langLabel = detectLanguageTag(rawTitle)
        val displayName = if (rawTitle.contains(langLabel, ignoreCase = true)) rawTitle else "$rawTitle ($langLabel)"

        return newTvSeriesSearchResponse(
            name = displayName,
            url = "$mainUrl/movieDetail/$dp",
            type = TvType.TvSeries
        ) {
            this.posterUrl = formatPosterUrl(cover?.url, 400)
            this.posterHeaders = this@BiggBossBingeProvider.posterHeaders
            this.year = releaseDate?.take(4)?.toIntOrNull()
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val results = mutableListOf<SearchResponse>()

        if (request.data == "all_languages") {
            val allSubjects = coroutineScope {
                BIGG_BOSS_LANG_QUERIES.map { kw ->
                    async { runCatching { queryRkSubjects(kw, page = page, perPage = 25) }.getOrDefault(emptyList()) }
                }.awaitAll().flatten()
            }
            allSubjects.mapNotNull { it.toBiggBossSearchResponse() }.let { results.addAll(it) }
        } else {
            queryRkSubjects(request.data, page = page, perPage = 30)
                .mapNotNull { it.toBiggBossSearchResponse() }
                .let { results.addAll(it) }
        }

        if (results.isEmpty()) {
            val bingeMeta = fetchBingeBrandInfo("32038")?.meta
            val fallbackPoster = bingeMeta?.boxCoverImage
                ?: "https://img.hotstar.com/image/upload/f_auto/sources/r1/cms/prod/7685/1789323747685-h"
            val fallbacks = listOf(
                "Bigg Boss Hindi" to "bigg-boss-hindi",
                "Bigg Boss Tamil" to "bigg-boss-tamil",
                "Bigg Boss Telugu" to "bigg-boss-telugu",
                "Bigg Boss Kannada" to "bigg-boss-kannada",
                "Bigg Boss Malayalam" to "bigg-boss-malayalam"
            )
            val targetList = if (request.data == "all_languages") fallbacks else fallbacks.filter {
                it.first.equals(request.data, ignoreCase = true)
            }
            targetList.forEach { (label, slug) ->
                results.add(
                    newTvSeriesSearchResponse(
                        name = label,
                        url = "$mainUrl/movieDetail/$slug",
                        type = TvType.TvSeries
                    ) {
                        this.posterUrl = fallbackPoster
                    }
                )
            }
        }

        return newHomePageResponse(
            list = listOf(HomePageList(request.name, results.distinctBy { it.url })),
            hasNext = false
        )
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim().ifEmpty { "Bigg Boss" }
        val queries = if (q.equals("bigg boss", ignoreCase = true) || q.equals("big boss", ignoreCase = true)) {
            BIGG_BOSS_LANG_QUERIES
        } else {
            listOf(q, "Bigg Boss $q")
        }

        val merged = coroutineScope {
            queries.map { kw ->
                async { runCatching { queryRkSubjects(kw, page = 1, perPage = 25) }.getOrDefault(emptyList()) }
            }.awaitAll().flatten()
        }

        return merged.mapNotNull { it.toBiggBossSearchResponse() }.distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        if (url.contains("tb.tapi.videoready.tv") && !url.contains("/info/brand/")) {
            val langLabel = detectLanguageTag(url)
            val epList = fetchBingeEpisodesPaginated(url, "bigg-boss-${langLabel.lowercase()}", langLabel)
            if (epList.isNotEmpty()) {
                return newTvSeriesLoadResponse("Bigg Boss ($langLabel)", url, TvType.TvSeries, epList) {
                    this.posterUrl = epList.first().posterUrl
                    this.tags = listOf("Bigg Boss", "Reality", langLabel)
                }
            }
        }

        val brandIdMatch = Regex("""/info/brand/(\d+)""").find(url)?.groupValues?.get(1)
            ?: if (url.contains("7290")) "7290" else null

        val detailPath = when {
            url.contains("/movieDetail/") -> url.substringAfter("/movieDetail/").substringBefore("?").trim('/')
            url.contains("/detail/") -> url.substringAfter("/detail/").substringBefore("?").trim('/')
            url.contains("/watch/custom-brand-detail/") -> url.substringAfter("/watch/custom-brand-detail/").substringBefore("?").trim('/')
            url.contains("/watch/shows/") -> url.substringAfter("/watch/shows/").substringBefore("?").trim('/')
            else -> ""
        }

        var detail = if (detailPath.isNotBlank() && brandIdMatch == null) {
            val encodedDp = URLEncoder.encode(detailPath, "UTF-8")
            runCatching {
                app.get("$rkApiBase/detail?detailPath=$encodedDp", headers = rkHeaders)
                    .parsedSafe<RKDetailApiResponse>()?.data
            }.getOrNull()
        } else null

        if (detail?.subject == null && brandIdMatch == null) {
            val langHint = when {
                detailPath.contains("tamil", true) -> "Bigg Boss Tamil"
                detailPath.contains("telugu", true) -> "Bigg Boss Telugu"
                detailPath.contains("kannada", true) -> "Bigg Boss Kannada"
                detailPath.contains("malayalam", true) -> "Bigg Boss Malayalam"
                else -> "Bigg Boss Hindi"
            }
            val matched = queryRkSubjects(langHint, page = 1, perPage = 10).firstOrNull()
            if (matched?.detailPath != null) {
                val enc = URLEncoder.encode(matched.detailPath, "UTF-8")
                detail = runCatching {
                    app.get("$rkApiBase/detail?detailPath=$enc", headers = rkHeaders)
                        .parsedSafe<RKDetailApiResponse>()?.data
                }.getOrNull()
            }
        }

        val bingeData = if (detail?.subject == null || brandIdMatch != null) {
            fetchBingeBrandInfo(brandIdMatch ?: "32038")
        } else null
        val bingeMeta = bingeData?.meta

        val subject = detail?.subject
        val title = subject?.title?.trim()?.takeIf { it.isNotBlank() }
            ?: bingeMeta?.brandTitle?.trim()?.takeIf { it.isNotBlank() }
            ?: when {
                brandIdMatch == "7290" -> "Bigg Boss Malayalam"
                detailPath.contains("tamil", true) -> "Bigg Boss Tamil"
                detailPath.contains("telugu", true) -> "Bigg Boss Telugu"
                detailPath.contains("kannada", true) -> "Bigg Boss Kannada"
                detailPath.contains("malayalam", true) -> "Bigg Boss Malayalam"
                else -> "Bigg Boss Hindi"
            }

        val sid = subject?.subjectId ?: ""
        val finalDp = subject?.detailPath ?: detailPath.ifBlank {
            if (brandIdMatch == "7290") "bigg-boss-malayalam" else "bigg-boss-hindi"
        }
        val dubs = subject?.dubs?.mapNotNull { d ->
            val dp = d.detailPath?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            DubTarget(
                subjectId = d.subjectId?.takeIf { it.isNotBlank() },
                detailPath = dp,
                lanName = d.lanName?.trim()?.takeIf { it.isNotBlank() } ?: "Audio"
            )
        }?.distinctBy { it.detailPath } ?: emptyList()

        val episodes = mutableListOf<Episode>()
        val seasons = detail?.resource?.seasons ?: emptyList()

        if (seasons.isNotEmpty()) {
            for (se in seasons) {
                val sNum = (se.se ?: 1).coerceAtLeast(1)
                val epList = if (!se.allEp.isNullOrBlank()) {
                    se.allEp.split(",").mapNotNull { it.trim().toIntOrNull() }
                } else {
                    val maxEp = se.maxEp ?: 1
                    if (maxEp <= 0) listOf(1) else (1..maxEp).toList()
                }
                for (ep in epList.distinct().sorted()) {
                    if (ep <= 0) continue
                    val playJson = PlayLoadData(
                        subjectId = sid,
                        detailPath = finalDp,
                        se = sNum,
                        ep = ep,
                        langName = detectLanguageTag(title),
                        dubs = dubs
                    ).toJson()
                    episodes.add(
                        newEpisode(playJson) {
                            this.name = "Episode $ep"
                            this.season = sNum
                            this.episode = ep
                        }
                    )
                }
            }
        } else if (!bingeData?.seriesList.isNullOrEmpty()) {
            bingeData!!.seriesList.forEach { sItem ->
                val sNum = Regex("""(\d+)""").find(sItem.seriesName ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 1
                val epNum = bingeMeta?.episodeId?.takeIf { sNum == bingeMeta.season } ?: 1
                val playJson = PlayLoadData(
                    subjectId = sid,
                    detailPath = finalDp,
                    se = sNum,
                    ep = epNum,
                    langName = bingeMeta?.audio?.firstOrNull() ?: detectLanguageTag(title),
                    dubs = dubs
                ).toJson()
                episodes.add(
                    newEpisode(playJson) {
                        this.name = "${sItem.seriesName ?: "Season $sNum"} - Ep $epNum"
                        this.season = sNum
                        this.episode = epNum
                    }
                )
            }
        }

        if (episodes.isEmpty()) {
            val playJson = PlayLoadData(
                subjectId = sid,
                detailPath = finalDp,
                se = bingeMeta?.season ?: 1,
                ep = bingeMeta?.episodeId ?: 1,
                langName = bingeMeta?.audio?.firstOrNull() ?: detectLanguageTag(title),
                dubs = dubs
            ).toJson()
            episodes.add(
                newEpisode(playJson) {
                    this.name = bingeMeta?.vodTitle ?: "Episode 1"
                    this.season = bingeMeta?.season ?: 1
                    this.episode = bingeMeta?.episodeId ?: 1
                }
            )
        }

        val poster = formatPosterUrl(subject?.cover?.url, 600)
            ?: bingeMeta?.boxCoverImage
            ?: "https://img.hotstar.com/image/upload/f_auto/sources/r1/cms/prod/7685/1789323747685-h"

        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
            this.posterUrl = poster
            this.posterHeaders = this@BiggBossBingeProvider.posterHeaders
            this.plot = subject?.description
                ?: bingeMeta?.brandDescription
                ?: "$title • Reality TV (Hi/Tm/Tl/Kn/Mal)"
            this.year = subject?.releaseDate?.take(4)?.toIntOrNull()
                ?: bingeMeta?.releaseYear?.toIntOrNull()
            this.tags = subject?.genre?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: bingeMeta?.genre
                ?: listOf("Bigg Boss", "Reality", detectLanguageTag(title))
            this.score = Score.from10(subject?.imdbRatingValue)
            bingeMeta?.actor?.filter { it.isNotBlank() }?.let { addActors(it) }
        }
    }

    private suspend fun loadSflixCaptions(
        streamId: String,
        languageLabel: String,
        subjectId: String,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        val seen = HashSet<String>()
        try {
            val subLink =
                "https://api6.aoneroom.com/wefeed-mobile-bff/subject-api/get-stream-captions?subjectId=$subjectId&streamId=$streamId"
            val subHeaders = buildMobileAuthHeaders(subLink)
            val subResponse = app.get(subLink, headers = subHeaders)
            val subRoot = mapper.readTree(subResponse.text).get("data")?.get("extCaptions")
            if (subRoot != null && subRoot.isArray) {
                for (caption in subRoot) {
                    val subUrl = caption.get("url")?.asText()?.takeUnless { it.isBlank() } ?: continue
                    if (!seen.add(subUrl)) continue
                    val rawLang = caption.get("lanName")?.asText()?.takeUnless { it.isBlank() }
                        ?: caption.get("language")?.asText()?.takeUnless { it.isBlank() }
                        ?: "English"
                    subtitleCallback.invoke(newSubtitleFile("$rawLang ($languageLabel)", subUrl))
                }
            }
        } catch (_: Exception) {
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val playReq = runCatching { parseJson<PlayLoadData>(data) }.getOrNull() ?: return false
        val emittedUrls = mutableSetOf<String>()
        val emittedSubs = mutableSetOf<String>()
        var emittedCount = 0

        val targets = mutableListOf<DubTarget>()
        val primaryDub = playReq.dubs.find { it.detailPath == playReq.detailPath }
        targets.add(
            DubTarget(
                subjectId = playReq.subjectId,
                detailPath = playReq.detailPath,
                lanName = primaryDub?.lanName ?: playReq.langName.ifBlank { detectLanguageTag(playReq.detailPath) }
            )
        )
        playReq.dubs.forEach { dub ->
            if (dub.detailPath != playReq.detailPath && dub.detailPath.isNotBlank()) {
                targets.add(dub)
            }
        }

        for (target in targets) {
            val targetSid = target.subjectId?.takeIf { it.isNotBlank() } ?: runCatching {
                val encDp = URLEncoder.encode(target.detailPath, "UTF-8")
                app.get("$rkApiBase/detail?detailPath=$encDp", headers = rkHeaders)
                    .parsedSafe<RKDetailApiResponse>()?.data?.subject?.subjectId
            }.getOrNull()

            if (!targetSid.isNullOrBlank()) {
                val encSid = URLEncoder.encode(targetSid, "UTF-8")
                val encDp = URLEncoder.encode(target.detailPath, "UTF-8")
                val playHeaders = rkHeaders + mapOf(
                    "Referer" to "https://movie-box.co/movies/${target.detailPath}"
                )

                val rkPlayUrl =
                    "$rkApiBase/subject/play?subjectId=$encSid&se=${playReq.se}&ep=${playReq.ep}&detailPath=$encDp"
                val rkData = runCatching {
                    app.get(rkPlayUrl, headers = playHeaders).parsedSafe<RKPlayApiResponse>()?.data
                }.getOrNull()

                val rkStreams = ((rkData?.streams ?: emptyList()) + (rkData?.hls ?: emptyList()))
                    .filter { it.vipLocked != true && !it.url.isNullOrBlank() }
                    .distinctBy { it.url }

                rkStreams.firstOrNull()?.id?.takeIf { it.isNotBlank() }?.let { streamId ->
                    val capUrl =
                        "$rkApiBase/subject/caption?id=${URLEncoder.encode(streamId, "UTF-8")}&subjectId=$encSid&detailPath=$encDp"
                    runCatching {
                        app.get(capUrl, headers = playHeaders).parsedSafe<RKCaptionApiResponse>()?.data?.captions
                    }.getOrNull()?.forEach { cap ->
                        val subUrl = cap.url?.takeIf { it.isNotBlank() } ?: return@forEach
                        if (emittedSubs.add(subUrl)) {
                            subtitleCallback.invoke(
                                SubtitleFile(
                                    lang = cap.lanName ?: cap.lan ?: "Subtitle",
                                    url = subUrl
                                )
                            )
                        }
                    }
                }

                for (st in rkStreams) {
                    val sUrl = st.url?.takeIf { it.isNotBlank() } ?: continue
                    if (!emittedUrls.add(sUrl)) continue
                    val isM3u8 = st.format.equals("HLS", ignoreCase = true) || sUrl.contains(".m3u8", true)
                    val resLabel = st.resolutions?.takeIf { it.isNotBlank() && it != "0" }?.let { "${it}p" } ?: ""
                    callback.invoke(
                        newExtractorLink(
                            source = "RKMovies [${target.lanName}]",
                            name = "RKMovies [${target.lanName}] $resLabel".trim(),
                            url = sUrl,
                            type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = "https://movie-box.co/"
                            this.quality = getQualityFromName(st.resolutions)
                        }
                    )
                    emittedCount++
                }

                for (domain in SFLIX_WEB_DOMAINS) {
                    try {
                        val sflixPlayUrl =
                            "$domain/wefeed-h5api-bff/subject/play?subjectId=$targetSid" +
                                "&se=${playReq.se}&ep=${playReq.ep}&detailPath=${target.detailPath}" +
                                "&streamSignType=1&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
                        val sflixRef =
                            "$playerUrl/spa/videoPlayPage/movies/${target.detailPath}?id=$targetSid&type=/movie/detail&lang=en"
                        val sflixHeaders = mapOf(
                            "User-Agent" to WEB_USER_AGENT,
                            "Referer" to sflixRef,
                            "Origin" to playerUrl,
                            "Accept" to "application/json",
                            "Cookie" to sflixCookies,
                            "x-client-info" to "{\"timezone\":\"Asia/Calcutta\"}",
                            "x-request-lang" to "en",
                            "x-vip-restrict" to "0",
                            "x-no-high-risk-restrict" to "0"
                        )
                        val resp = app.get(sflixPlayUrl, headers = sflixHeaders)
                        if (resp.code != 200) continue
                        val dataNode = mapper.readTree(resp.text).get("data") ?: continue

                        suspend fun emitSflixNode(item: JsonNode, kind: String) {
                            val streamUrl = item.get("url")?.asText()?.takeUnless { it.isBlank() } ?: return
                            if (!emittedUrls.add(streamUrl)) return

                            val signCookie = item.get("signCookie")?.asText()?.takeUnless { it.isBlank() }
                            val signHeaderKey = item.get("signHeaderKey")?.asText()?.takeUnless { it.isBlank() } ?: "X-MB-Token"
                            val resolutions = item.get("resolutions")?.asText() ?: ""
                            val streamId = item.get("id")?.asText() ?: targetSid

                            val isDash = kind == "DASH" || streamUrl.contains(".mpd", true)
                            val isHls = kind == "HLS" || streamUrl.contains(".m3u8", true)
                            val linkType = when {
                                isDash -> ExtractorLinkType.DASH
                                isHls -> ExtractorLinkType.M3U8
                                else -> ExtractorLinkType.VIDEO
                            }
                            val maxRes = resolutions.split(",").mapNotNull { it.trim().toIntOrNull() }.maxOrNull() ?: 480
                            val qualityLabel = if (isDash && resolutions.contains(",")) "1080p/720p/480p Auto" else "${maxRes}p"

                            val streamHeaders = mutableMapOf(
                                "Origin" to playerUrl,
                                "Referer" to "$playerUrl/",
                                "User-Agent" to WEB_USER_AGENT,
                                "Accept" to "*/*"
                            )
                            if (signCookie != null) {
                                streamHeaders[signHeaderKey] = signCookie
                                streamHeaders["Cookie"] = signCookie
                            }

                            callback.invoke(
                                newExtractorLink(
                                    source = "Sflix",
                                    name = "Sflix - ${target.lanName} [$kind $qualityLabel]",
                                    url = streamUrl,
                                    type = linkType
                                ) {
                                    this.referer = "$playerUrl/"
                                    this.headers = streamHeaders
                                    this.quality = maxRes
                                }
                            )
                            emittedCount++
                            loadSflixCaptions(streamId, target.lanName, targetSid, subtitleCallback)
                        }

                        dataNode.get("dash")?.takeIf { it.isArray }?.forEach { emitSflixNode(it, "DASH") }
                        dataNode.get("hls")?.takeIf { it.isArray }?.forEach { emitSflixNode(it, "HLS") }
                        dataNode.get("streams")?.takeIf { it.isArray }?.forEach { emitSflixNode(it, "MP4") }
                    } catch (_: Exception) {
                        continue
                    }
                }
            }
        }

        val searchTerm = URLEncoder.encode("Bigg Boss ${playReq.detailPath.replace('-', ' ')}", "UTF-8")
        val prSearchHtml = getPrmoviesPage("$prmoviesActiveDomain/?s=$searchTerm")?.text
            ?: getPrmoviesPage("$prmoviesActiveDomain/?s=Bigg+Boss")?.text

        if (!prSearchHtml.isNullOrBlank()) {
            val searchDoc = Jsoup.parse(prSearchHtml)
            val candidateUrls = searchDoc.select(".ml-item a.ml-mask[href]")
                .mapNotNull { fixUrlNull(it.attr("href")) }
                .filter { isBiggBossTitle(it.replace('-', ' ')) }
                .distinct()
                .take(4)

            for (itemUrl in candidateUrls) {
                val itemHtml = getPrmoviesPage(itemUrl)?.text ?: continue
                val itemDoc = Jsoup.parse(itemHtml)
                for (iframe in itemDoc.select("#player2 iframe[src], #content-embed iframe[src], div.movieplay iframe[src]")) {
                    val src = iframe.attr("src") ?: continue
                    if (src.contains("speedostream", true) && src.contains("embed-")) {
                        if (resolveSpeedostream(src, "Speedostream • Bigg Boss", emittedUrls, callback)) {
                            emittedCount++
                        }
                    } else if (src.contains("vidsrc", true)) {
                        if (resolveVidsrc(src, itemUrl, emittedUrls, callback)) {
                            emittedCount++
                        }
                    }
                }
            }
        }

        return emittedCount > 0
    }

    private suspend fun resolveSpeedostream(
        embedUrl: String,
        label: String,
        emittedUrls: MutableSet<String>,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val clean = fixUrlNull(embedUrl) ?: return false
            val host = try {
                Uri.parse(clean).host ?: "speedostream1.com"
            } catch (_: Exception) {
                "speedostream1.com"
            }
            val r = getPrmoviesPage(clean, referer = "https://$host/") ?: return false
            if (!r.isSuccessful) return false
            val text = r.text
            if (text.contains("Embeds disabled", true)) return false

            val m3u8 = Regex("""file\s*:\s*["']([^"']+\.m3u8[^"']*)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""sources\s*:\s*\[\s*\{?\s*file\s*:\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)
            if (m3u8.isNullOrBlank() || !emittedUrls.add(m3u8)) return false

            callback.invoke(
                newExtractorLink(
                    source = "Speedostream",
                    name = label.take(40).ifBlank { "Speedostream" },
                    url = m3u8,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.quality = Qualities.Unknown.value
                    this.referer = "https://$host/"
                    this.headers = mapOf("User-Agent" to WEB_USER_AGENT, "Referer" to "https://$host/")
                }
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun resolveVidsrc(
        embedUrl: String,
        referer: String,
        emittedUrls: MutableSet<String>,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val clean = fixUrlNull(embedUrl) ?: return false
            val r1 = getPrmoviesPage(clean, referer = referer) ?: return false
            val d1 = Jsoup.parse(r1.text)

            var target: String? = null
            d1.select("iframe[src]").forEach {
                val s = it.attr("src")
                if (s.isNotBlank()) {
                    target = if (s.startsWith("http")) s else fixUrlNull(s)
                    return@forEach
                }
            }
            val targetPlayer = target ?: return false
            if (!targetPlayer.startsWith("http")) return false

            val r2 = getPrmoviesPage(targetPlayer, referer = clean) ?: return false
            val text = r2.text

            val m3u8 = Regex("""file\s*:\s*["']([^"']+\.m3u8[^"']*)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""https:[^"' ]+\.m3u8[^"' ]*""").find(text)?.groupValues?.get(0)
            if (m3u8.isNullOrBlank() || !emittedUrls.add(m3u8)) return false

            callback.invoke(
                newExtractorLink(
                    source = "Vidsrc",
                    name = "Vidsrc • Bigg Boss",
                    url = m3u8,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.quality = Qualities.Unknown.value
                    this.referer = targetPlayer
                    this.headers = mapOf("User-Agent" to WEB_USER_AGENT, "Referer" to targetPlayer)
                }
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    // ---------------- DATA CLASSES ----------------

    data class PlayLoadData(
        val subjectId: String,
        val detailPath: String,
        val se: Int,
        val ep: Int,
        val langName: String = "",
        val bingeContentId: Long? = null,
        val bingeProviderContentId: String = "",
        val dubs: List<DubTarget> = emptyList()
    )

    data class DubTarget(
        val subjectId: String? = null,
        val detailPath: String,
        val lanName: String
    )

    data class DubItem(
        @JsonProperty("subjectId") val subjectId: String? = null,
        @JsonProperty("lanName") val lanName: String? = null,
        @JsonProperty("lanCode") val lanCode: String? = null,
        @JsonProperty("detailPath") val detailPath: String? = null
    )

    data class BingeBrandResponse(
        @JsonProperty("data") val data: BingeBrandData? = null
    )

    data class BingeBrandData(
        @JsonProperty("meta") val meta: BingeBrandMeta? = null,
        @JsonProperty("seriesList") val seriesList: List<BingeSeriesItem> = emptyList()
    )

    data class BingeBrandMeta(
        @JsonProperty("brandTitle") val brandTitle: String? = null,
        @JsonProperty("vodTitle") val vodTitle: String? = null,
        @JsonProperty("brandDescription") val brandDescription: String? = null,
        @JsonProperty("boxCoverImage") val boxCoverImage: String? = null,
        @JsonProperty("releaseYear") val releaseYear: String? = null,
        @JsonProperty("genre") val genre: List<String>? = null,
        @JsonProperty("actor") val actor: List<String>? = null,
        @JsonProperty("audio") val audio: List<String>? = null,
        @JsonProperty("episodeId") val episodeId: Int? = null,
        @JsonProperty("season") val season: Int? = null
    )

    data class BingeSeriesItem(
        @JsonProperty("id") val id: Long? = null,
        @JsonProperty("seriesName") val seriesName: String? = null
    )

    data class BingeEpisodesResponse(
        @JsonProperty("data") val data: BingeEpisodesData? = null
    )

    data class BingeEpisodesData(
        @JsonProperty("items") val items: List<BingeEpisodeItem>? = null,
        @JsonProperty("total") val total: Int? = null,
        @JsonProperty("offset") val offset: Int? = null,
        @JsonProperty("limit") val limit: Int? = null
    )

    data class BingeEpisodeItem(
        @JsonProperty("id") val id: Long? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("boxCoverImage") val boxCoverImage: String? = null,
        @JsonProperty("posterImage") val posterImage: String? = null,
        @JsonProperty("audio") val audio: List<String>? = null,
        @JsonProperty("languages") val languages: List<String>? = null,
        @JsonProperty("description") val description: String? = null,
        @JsonProperty("totalDuration") val totalDuration: String? = null,
        @JsonProperty("episodeId") val episodeId: Int? = null,
        @JsonProperty("season") val season: Int? = null,
        @JsonProperty("providerContentId") val providerContentId: String? = null
    )

    data class RKListApiResponse(
        @JsonProperty("data") val data: RKListData? = null
    )

    data class RKListData(
        @JsonProperty("subjectList") val subjectList: List<RKSubject>? = null,
        @JsonProperty("items") val items: List<RKSubject>? = null
    )

    data class RKDetailApiResponse(
        @JsonProperty("data") val data: RKDetailData? = null
    )

    data class RKDetailData(
        @JsonProperty("subject") val subject: RKSubject? = null,
        @JsonProperty("resource") val resource: RKResource? = null
    )

    data class RKPlayApiResponse(
        @JsonProperty("data") val data: RKPlayData? = null
    )

    data class RKCaptionApiResponse(
        @JsonProperty("data") val data: RKCaptionData? = null
    )

    data class RKSubject(
        @JsonProperty("subjectId") val subjectId: String? = null,
        @JsonProperty("detailPath") val detailPath: String? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("cover") val cover: RKCover? = null,
        @JsonProperty("releaseDate") val releaseDate: String? = null,
        @JsonProperty("genre") val genre: String? = null,
        @JsonProperty("imdbRatingValue") val imdbRatingValue: String? = null,
        @JsonProperty("description") val description: String? = null,
        @JsonProperty("dubs") val dubs: List<DubItem>? = null
    )

    data class RKCover(
        @JsonProperty("url") val url: String? = null
    )

    data class RKResource(
        @JsonProperty("seasons") val seasons: List<RKSeason>? = null
    )

    data class RKSeason(
        @JsonProperty("se") val se: Int? = null,
        @JsonProperty("maxEp") val maxEp: Int? = null,
        @JsonProperty("allEp") val allEp: String? = null
    )

    data class RKPlayData(
        @JsonProperty("streams") val streams: List<RKStreamItem>? = null,
        @JsonProperty("hls") val hls: List<RKStreamItem>? = null
    )

    data class RKStreamItem(
        @JsonProperty("id") val id: String? = null,
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("resolutions") val resolutions: String? = null,
        @JsonProperty("format") val format: String? = null,
        @JsonProperty("vipLocked") val vipLocked: Boolean? = null
    )

    data class RKCaptionData(
        @JsonProperty("captions") val captions: List<RKCaptionItem>? = null
    )

    data class RKCaptionItem(
        @JsonProperty("url") val url: String? = null,
        @JsonProperty("lanName") val lanName: String? = null,
        @JsonProperty("lan") val lan: String? = null
    )
}

