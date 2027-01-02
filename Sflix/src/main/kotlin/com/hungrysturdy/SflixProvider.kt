package com.hungrysturdy

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class SflixProvider : MainAPI() {

    companion object {
        const val WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Mobile Safari/537.36"

        val WEB_DOMAINS = listOf(
            "https://h5-api.aoneroom.com",
            "https://moviesstreaming.site",
            "https://sflix.film",
        )

        val MOVIEBOX_API_HOSTS = listOf(
            "https://api3.aoneroom.com",
            "https://api4sg.aoneroom.com",
            "https://api6.aoneroom.com",
            "https://api7.aoneroom.com",
            "https://api5.aoneroom.com",
            "https://api4.aoneroom.com",
            "https://netfilm.world",
            "https://apig.inmoviebox.com",
            "https://api.inmoviebox.com",
        )

        private const val TV_BFF_HOST = "https://tv.aoneroom.com"
        private const val H5_API_HOST = "https://h5-api.aoneroom.com"
        private const val MB_ORIGIN = "https://moviebox.ph"
        private const val MB_REFERER_BASE = "https://moviebox.ph/"
        private const val STREAM_SITE_REFERER = "https://moviesstreaming.site/"

        private const val TOKEN_BOOTSTRAP_URL =
            "https://apig.inmoviebox.com/wefeed-mobile-bff/tab/ranking-list?tabId=0&categoryType=4516404531735022304&page=1&perPage=1"

        private const val SECRET_DEFAULT_B64 = "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw=="
        private const val SECRET_ALT_B64 = "WHFuMm5uTzQxL0w5Mm8xaXVYaFNMSFRiWHZZNFo1Wlo2Mm04bVNMQQ=="
        private const val CLIENT_VERSION_CODE = 0x2fb3f2e
        private const val PLAYBACK_VERSION_CODE = 0x2fb3f24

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

    override var mainUrl = "https://sflix.film"
    private val playerUrl = "https://mzfi.me"
    override var name = "Sflix"
    var iconUrl: String? =
        "https://raw.githubusercontent.com/techmind09/hungrysturdy/refs/heads/main/246481509.png"
    override val hasMainPage = true
    override var lang = "en"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    private val random = SecureRandom()
    private val deviceId: String = generateDeviceId()
    private val mapper = jacksonObjectMapper()
    private val okHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
    private val kotlinxJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val detailPathCache = ConcurrentHashMap<String, String>()
    private val videoListCache = ConcurrentHashMap<String, Pair<Long, List<StreamCandidate>>>()
    private val captionCache = ConcurrentHashMap<String, List<SubtitleTrackData>>()
    private val mbPlayGate = Semaphore(1)

    @Volatile private var lastWorkingHost: String? = null
    @Volatile private var mbPlayLastAt: Long = 0L

    private data class SubtitleTrackData(val lang: String, val url: String)

    private data class StreamCandidate(
        val serverLabel: String,
        val matchedTitle: String,
        val titleScore: Double,
        val videoUrl: String,
        val videoTitle: String,
        val headers: Map<String, String>,
        val quality: Int,
        val isDash: Boolean,
        val isM3u8: Boolean,
        val subtitleTracks: List<SubtitleTrackData>,
    )

    private data class ServerEntry(
        val label: String,
        val id: String,
        val path: String,
        val matchedTitle: String = "",
        val score: Double = 1.0,
    )

    private val modernUserAgent =
        "com.community.oneroom/50020142 (Linux; U; Android 14; en_IN; Pixel 8; Build/UD1A.230803.041; Cronet/145.0.7582.0)"

    private val modernClientInfo =
        "{\"package_name\":\"com.community.oneroom\",\"version_name\":\"4.0.04.1113.03\",\"version_code\":50020142," +
            "\"os\":\"android\",\"os_version\":\"14\",\"device_id\":\"$deviceId\",\"install_store\":\"official\"," +
            "\"gaid\":\"1b2212c1-dadf-43c3-a0c8-bd6ce48ae22d\",\"brand\":\"Google\",\"model\":\"Pixel 8\"," +
            "\"system_language\":\"en\",\"net\":\"NETWORK_WIFI\",\"region\":\"IN\",\"timezone\":\"Asia/Calcutta\",\"sp_code\":\"\"}"

    private val userCookies =
        "sflix_i18n_lang=en; _ga=GA1.1.622965780.1794742147; " +
            "sflix_token=%22eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1aWQiOjE5NjY4NTU1NTcyNzgwNjIyNzYsImF0cCI6MywiZXh0IjoiMTc5NDc0MjE0NyIsImV4cCI6MTgwMjUxODE0NywiaWF0IjoxNzk0NzQxODQ3fQ.8aOIckQOSKyISQdl85SAJvuMlhXfWodHmcPOIvlg0pM%22; " +
            "vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; " +
            "dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724"

    private val defaultPosterHeaders = mapOf(
        "Referer" to "$mainUrl/",
        "User-Agent" to WEB_USER_AGENT,
        "Cookie" to userCookies,
        "Accept" to "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
    )

    private val requestHeaders = mapOf(
        "Referer" to "$mainUrl/",
        "User-Agent" to WEB_USER_AGENT,
        "Cookie" to userCookies,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    )

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Home - Featured",
        // Trending / Popular (from live sflix.film homepage)
        "$mainUrl/ranking-list?id=1232643093049001320&page_from=more_SUBJECTS_MOVIE" to "Trending - Popular Series",
        "$mainUrl/ranking-list?id=997144265920760504&page_from=more_SUBJECTS_MOVIE" to "Trending - Popular Movies",
        "$mainUrl/ranking-list?id=2529702013798074864&page_from=more_SUBJECTS_MOVIE" to "Trending - New Releases 2026",
        "$mainUrl/ranking-list?id=8109661952110199232&page_from=more_SUBJECTS_MOVIE" to "Trending - Hot Returnings 2026",
        "$mainUrl/upcoming" to "Trending - Coming Soon",
        // Categories
        "$mainUrl/ranking-list?id=6978603205429526968&page_from=more_SUBJECTS_MOVIE" to "Category - Action & Thriller",
        "$mainUrl/ranking-list?id=7269188813871016696&page_from=more_SUBJECTS_MOVIE" to "Category - Action Movies",
        "$mainUrl/ranking-list?id=8785384881686725944&page_from=more_SUBJECTS_MOVIE" to "Category - Comedy",
        "$mainUrl/ranking-list?id=7219449993227633120&page_from=more_SUBJECTS_MOVIE" to "Category - Epic Fantasy",
        "$mainUrl/ranking-list?id=6934224112055632896&page_from=more_SUBJECTS_MOVIE" to "Category - Teen Fantasy",
        "$mainUrl/ranking-list?id=1746633591129342248&page_from=more_SUBJECTS_MOVIE" to "Category - Teen Romance",
        "$mainUrl/ranking-list?id=7317586330186645624&page_from=more_SUBJECTS_MOVIE" to "Category - Superhero Series",
        "$mainUrl/ranking-list?id=3130672938110833528&page_from=more_SUBJECTS_MOVIE" to "Category - Adult Animation",
        "$mainUrl/ranking-list?id=5475136475249497544&page_from=more_SUBJECTS_MOVIE" to "Category - Gangster & Crime",
        "$mainUrl/ranking-list?id=8614980535946986176&page_from=more_SUBJECTS_MOVIE" to "Category - Horror Movies",
        "$mainUrl/ranking-list?id=4771418302981753176&page_from=more_SUBJECTS_MOVIE" to "Category - Christmas Movies 2026",
        "$mainUrl/ranking-list?id=8892055635953697752&page_from=more_SUBJECTS_MOVIE" to "Category - BL Story",
        "$mainUrl/ranking-list?id=62133389738001440&page_from=more_SUBJECTS_MOVIE" to "Category - Anime (English Dub)",
        // Country / Regional
        "$mainUrl/ranking-list?id=4380734070238626200&page_from=more_SUBJECTS_MOVIE" to "Country - South Korea (K-Drama)",
        "$mainUrl/ranking-list?id=173752404280836544&page_from=more_SUBJECTS_MOVIE" to "Country - China (C-Drama)",
        "$mainUrl/ranking-list?genre=Nollywood&page_from=COUNTRY" to "Country - Nigeria (Nollywood)",
        // OTT platforms (still used by site filters)
        "$mainUrl/ranking-list?platform=Netflix&page_from=OTT" to "OTT - Netflix",
        "$mainUrl/ranking-list?platform=PrimeVideo&page_from=OTT" to "OTT - Amazon Prime Video",
        "$mainUrl/ranking-list?platform=DisneyPlus&page_from=OTT" to "OTT - Disney+",
        "$mainUrl/ranking-list?platform=JioHotstar&page_from=OTT" to "OTT - JioHotstar",
        "$mainUrl/ranking-list?platform=AppleTV&page_from=OTT" to "OTT - Apple TV+",
        "$mainUrl/ranking-list?platform=Hulu&page_from=OTT" to "OTT - Hulu",
        "$mainUrl/ranking-list?platform=Max&page_from=OTT" to "OTT - Max",
        "$mainUrl/ranking-list?platform=ParamountPlus&page_from=OTT" to "OTT - Paramount+",
        "$mainUrl/ranking-list?platform=Peacock&page_from=OTT" to "OTT - Peacock",
        "$mainUrl/ranking-list?platform=Zee5&page_from=OTT" to "OTT - Zee5",
        "$mainUrl/ranking-list?platform=SonyLIV&page_from=OTT" to "OTT - SonyLIV",
        "$mainUrl/ranking-list?id=3741804521853438336&page_from=more_SUBJECTS_MOVIE" to "OTT - BET+",
        "$mainUrl/ranking-list?platform=Viu&page_from=OTT" to "OTT - Viu",
    )


    private fun optCleanString(arr: JSONArray, index: Int): String? {
        if (index < 0 || index >= arr.length() || arr.isNull(index)) return null
        val v = arr.optString(index, "").trim()
        return if (v.isEmpty() || v.equals("null", ignoreCase = true)) null else v
    }

    private fun decodeEntities(raw: String): String =
        raw.replace("&amp;", "&").trim()

    private fun isInvalidMediaUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return true
        if (trimmed.startsWith("blob:", ignoreCase = true)) return true
        if (trimmed.startsWith("data:", ignoreCase = true)) return true
        if (trimmed.startsWith("magnet:", ignoreCase = true)) return true
        // Anti-piracy dummy clips ("Please update your app", ~23s)
        if (trimmed.contains("b164fbfb43477929", ignoreCase = true)) return true
        if (trimmed.contains("80da52722ee7de7a4303290af6783424", ignoreCase = true)) return true
        if (trimmed.contains("macdn.aoneroom.com/other/", ignoreCase = true)) return true
        if (trimmed.contains("/other/dummy", ignoreCase = true)) return true
        if (trimmed.contains("please_update", ignoreCase = true)) return true
        if (trimmed.contains("update_your_app", ignoreCase = true)) return true
        return false
    }

    /** True when play API returned the known anti-piracy placeholder instead of real media. */
    private fun isDummyStreamNode(item: JsonNode?): Boolean {
        if (item == null || item.isMissingNode || item.isNull) return true
        val url = decodeEntities(item.get("url")?.asText().orEmpty())
        if (isInvalidMediaUrl(url)) return true
        val duration = item.get("duration")?.asInt(-1) ?: -1
        // Official trap is a ~21–23 second clip with empty signCookie
        val sign = item.get("signCookie")?.asText().orEmpty()
        if (duration in 1..30 && sign.isBlank() && url.contains("macdn.aoneroom.com", true)) return true
        return false
    }

    private fun generateDeviceId(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { String.format("%02x", it) }
    }

    private fun md5(input: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(input).joinToString("") { String.format("%02x", it) }

    private fun escapeJson(value: String): String = buildString {
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }

    private fun normalizeTitle(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(
                Regex("""\b(hindi|tamil|telugu|malayalam|kannada|bengali|punjabi|dubbed|dual audio|web-?dl|hdrip|cam|uncut|extended)\b"""),
                " ",
            )
            .replace(Regex("""[\(\[\{].*?[\)\]\}]"""), " ")
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()
            .replace(Regex("""\s+"""), " ")

    private fun titleSimilarity(a: String, b: String): Double {
        val na = normalizeTitle(a)
        val nb = normalizeTitle(b)
        if (na.isBlank() || nb.isBlank()) return 0.0
        if (na == nb) return 1.0
        val ta = na.split(" ").toSet()
        val tb = nb.split(" ").toSet()
        val inter = ta.intersect(tb).size.toDouble()
        val union = ta.union(tb).size.toDouble()
        val jaccard = if (union == 0.0) 0.0 else inter / union
        val containsBonus = if (na.contains(nb) || nb.contains(na)) 0.25 else 0.0
        return (jaccard + containsBonus).coerceAtMost(1.0)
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
        timestamp: Long,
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
        timestamp: Long = System.currentTimeMillis(),
        useAltKey: Boolean = false,
    ): String {
        return runCatching {
            val canonical = buildCanonicalString(method, accept, contentType, url, body, timestamp)
            val secretB64 = if (useAltKey) SECRET_ALT_B64 else SECRET_DEFAULT_B64
            val secretBytes = Base64.getDecoder().decode(String(Base64.getDecoder().decode(secretB64)))
            val mac = Mac.getInstance("HmacMD5")
            mac.init(SecretKeySpec(secretBytes, "HmacMD5"))
            val signature = Base64.getEncoder().encodeToString(mac.doFinal(canonical.toByteArray()))
            "$timestamp|2|$signature"
        }.getOrElse { "$timestamp|2|" }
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
                "x-client-status" to "0",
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

    private suspend fun buildMobileAuthHeaders(
        url: String,
        useAltKey: Boolean = false,
        method: String = "GET",
        body: String? = null,
    ): Map<String, String> {
        val ts = System.currentTimeMillis()
        val headers = mutableMapOf(
            "user-agent" to modernUserAgent,
            "accept" to "application/json",
            "content-type" to "application/json",
            "x-client-token" to generateXClientToken(ts),
            "x-tr-signature" to generateXTrSignature(method, "application/json", "application/json", url, body, ts, useAltKey),
            "x-client-info" to modernClientInfo,
            "x-client-status" to "0",
            "x-client-version-code" to CLIENT_VERSION_CODE.toString(),
            "x-playback-version-code" to PLAYBACK_VERSION_CODE.toString(),
        )
        val token = fetchAnonymousToken()
        if (token.isNotBlank()) headers["Authorization"] = "Bearer $token"
        return headers
    }

    private fun orderedMovieBoxHosts(): List<String> =
        buildList {
            lastWorkingHost?.let { add(it) }
            addAll(MOVIEBOX_API_HOSTS)
        }.distinct()

    private suspend fun <T> withMbPlayPermit(block: suspend () -> T): T {
        mbPlayGate.acquire()
        try {
            val now = System.currentTimeMillis()
            val wait = (mbPlayLastAt + 250L) - now
            if (wait > 0L) delay(wait)
            mbPlayLastAt = System.currentTimeMillis()
            return block()
        } finally {
            mbPlayGate.release()
        }
    }

    private fun extractRealStreamUrl(rawUrl: String, signCookie: String?): String {
        val cleanRaw = decodeEntities(rawUrl)
        if (signCookie.isNullOrBlank()) return cleanRaw

        if (signCookie.contains("urlprefix=")) {
            runCatching {
                val b64 = signCookie.substringAfter("urlprefix=")
                    .substringBefore(";")
                    .substringBefore(":sign=")
                    .replace('-', '+')
                    .replace('_', '/')
                val padded = b64 + "=".repeat((4 - b64.length % 4) % 4)
                val decoded = String(Base64.getDecoder().decode(padded), Charsets.UTF_8).trim()
                if (decoded.startsWith("http")) {
                    val base = decoded.trimEnd('/')
                    // Prefer DASH; HLS fallback if path already indicates m3u8/hls
                    return if (base.contains("hls", ignoreCase = true) || base.contains("m3u8", ignoreCase = true)) {
                        if (base.endsWith(".m3u8", true)) base else "$base/index.m3u8"
                    } else {
                        if (base.endsWith(".mpd", true)) base else "$base/index.mpd"
                    }
                }
            }
        }

        if (signCookie.contains("CloudFront-Policy=")) {
            runCatching {
                val raw = signCookie.split(";")
                    .map { it.trim() }
                    .firstOrNull { it.startsWith("CloudFront-Policy=") }
                    ?.substringAfter("=")
                    ?.trim()
                    ?.trim('"')
                    ?: return@runCatching
                val std = raw.replace('-', '+')
                    .replace('~', '/')
                    .replace('_', '=')
                    .filterNot { it.isWhitespace() }
                    .trimEnd('=')
                if (std.isEmpty() || std.length % 4 == 1) return@runCatching
                val padded = std + "=".repeat((4 - std.length % 4) % 4)
                val jsonStr = String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
                val root = kotlinxJson.parseToJsonElement(jsonStr) as? JsonObject
                val resource = (root?.get("Statement") as? JsonArray)?.firstOrNull() as? JsonObject
                val resUrl = (resource?.get("Resource") as? JsonPrimitive)?.contentOrNull
                if (resUrl != null && resUrl.startsWith("http")) {
                    val base = resUrl.substringBeforeLast("*").trimEnd('/')
                    return if (base.endsWith(".mpd", ignoreCase = true)) base else "$base/index.mpd"
                }
            }
        }

        return cleanRaw
    }

    private fun parseCaptionTracksFromJson(element: JsonElement?): List<SubtitleTrackData> {
        val obj = element as? JsonObject ?: return emptyList()
        val out = mutableListOf<SubtitleTrackData>()
        for (key in listOf("captions", "extCaptions", "subtitles")) {
            val arr = obj[key] as? JsonArray ?: continue
            arr.forEach { el ->
                val cap = el as? JsonObject ?: return@forEach
                val url = (cap["url"] as? JsonPrimitive)?.contentOrNull
                    ?.let(::decodeEntities)
                    ?.takeUnless(::isInvalidMediaUrl) ?: return@forEach
                val langName = (cap["lanName"] as? JsonPrimitive)?.contentOrNull
                    ?: (cap["language"] as? JsonPrimitive)?.contentOrNull
                    ?: "English"
                out += SubtitleTrackData(langName, url)
            }
        }
        return out
    }

    private fun normalizePosterUrl(raw: String?): String? {
        if (raw.isNullOrBlank() || raw.equals("null", ignoreCase = true)) return null
        val trimmed = decodeEntities(raw)
        if (trimmed.startsWith("data:") || trimmed.startsWith("blob:") || trimmed.contains("lookr.cloud")) return null
        val clean = trimmed.substringBefore("?x-oss-process=")
        return fixUrlNull(clean)
    }

    private suspend fun fetchDocument(url: String): Document {
        val res = app.get(url, headers = requestHeaders)
        if (res.code == 429 || res.text.contains("robot", true)) {
            delay(1000L)
            return app.get(url, headers = requestHeaders).document
        }
        return res.document
    }

    private fun extractJsonLdPosterMap(document: Document): Map<String, String> {
        val map = mutableMapOf<String, String>()
        document.select("script[type=application/ld+json]").forEach { script ->
            runCatching {
                val root = JSONObject(script.data())
                val arr = root.optJSONArray("itemListElement") ?: return@runCatching
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i)?.optJSONObject("item") ?: continue
                    val itemUrl = item.optString("url")
                    val img = normalizePosterUrl(item.optString("image"))
                    val slug = itemUrl.substringAfter("/detail/", "").substringBefore("?")
                    if (slug.isNotBlank() && !img.isNullOrBlank()) {
                        map[slug] = img
                    }
                }
            }
        }
        return map
    }

    private fun extractNuxtPosterMap(document: Document): Map<String, String> {
        val map = extractJsonLdPosterMap(document).toMutableMap()
        val nuxtRaw = document.selectFirst("script#__NUXT_DATA__")?.data() ?: return map
        runCatching {
            val arr = JSONArray(nuxtRaw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.has("detailPath") && obj.has("cover")) {
                    val pathIdx = obj.optInt("detailPath", -1)
                    val coverIdx = obj.optInt("cover", -1)
                    val path = optCleanString(arr, pathIdx) ?: continue
                    val coverObj = if (coverIdx >= 0) arr.optJSONObject(coverIdx) else null
                    val urlIdx = coverObj?.optInt("url", -1) ?: -1
                    val coverUrl = normalizePosterUrl(optCleanString(arr, urlIdx))
                    if (!coverUrl.isNullOrEmpty()) map[path] = coverUrl
                }
            }
        }
        return map
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val targetUrl = if (page <= 1) request.data else "${request.data}${if (request.data.contains("?")) "&" else "?"}page=$page"
        val document = fetchDocument(targetUrl)
        val nuxtPosters = extractNuxtPosterMap(document)

        if (request.data.trimEnd('/') == mainUrl) {
            val homeLists = document.select("section.comp-box").mapNotNull { section ->
                val sectionTitle = section.selectFirst("h2.action-title")?.text()?.trim() ?: return@mapNotNull null
                if (sectionTitle.equals("Popular Explore", ignoreCase = true)) return@mapNotNull null
                val items = section.select("a.video-item").mapNotNull { it.toSearchResult(nuxtPosters) }.distinctBy { it.url }
                if (items.isEmpty()) null else HomePageList(sectionTitle, items)
            }
            if (homeLists.isNotEmpty()) return newHomePageResponse(homeLists, hasNext = false)
        }

        var items = document.select("a.video-item, a[href*='/detail/']")
            .filter { el -> el.closest("[data-wefeed-ad-module]") == null }
            .mapNotNull { it.toSearchResult(nuxtPosters) }
            .distinctBy { it.url }
        if (items.isEmpty()) items = extractItemsFromNuxt(document)

        return newHomePageResponse(listOf(HomePageList(request.name, items)), hasNext = items.isNotEmpty())
    }

    private fun Element.toSearchResult(posterMap: Map<String, String> = emptyMap()): SearchResponse? {
        val rawHref = if (this.tagName() == "a") this.attr("href") else this.selectFirst("a")?.attr("href") ?: ""
        if (rawHref.isEmpty() || !rawHref.contains("/detail/")) return null

        val title = this.selectFirst("h3.text, .video-name h3, .video-name, h3")?.text()?.trim()?.ifEmpty {
            this.attr("title").removePrefix("go to ").removeSuffix(" detail page").trim()
        } ?: return null

        val detailSlug = rawHref.substringAfter("/detail/").substringBefore("?")
        val href = fixUrl(rawHref)
        val img = this.selectFirst("img.banner, .video-item-cover img, img")
        val rawImgUrl = img?.let { it.attr("data-src").ifEmpty { it.attr("src") } }
        val posterUrl = normalizePosterUrl(rawImgUrl) ?: posterMap[detailSlug]

        return newMovieSearchResponse(title, href, TvType.TvSeries) {
            this.posterUrl = posterUrl
            this.posterHeaders = defaultPosterHeaders
        }
    }

    private fun extractItemsFromNuxt(document: Document): List<SearchResponse> {
        val nuxtRaw = document.selectFirst("script#__NUXT_DATA__")?.data() ?: return emptyList()
        val results = mutableListOf<SearchResponse>()
        val seenUrls = mutableSetOf<String>()

        runCatching {
            val nuxtArr = JSONArray(nuxtRaw)
            for (i in 0 until nuxtArr.length()) {
                val obj = nuxtArr.optJSONObject(i) ?: continue
                if (!obj.has("title") || !obj.has("detailPath")) continue
                val titleIdx = obj.optInt("title", -1)
                val pathIdx = obj.optInt("detailPath", -1)

                val title = optCleanString(nuxtArr, titleIdx) ?: continue
                val detailPath = optCleanString(nuxtArr, pathIdx) ?: continue
                if (title.contains("{movietitle}")) continue

                val subjectId = optCleanString(nuxtArr, obj.optInt("subjectId", -1)) ?: ""
                val coverIdx = obj.optInt("cover", -1)
                val coverObj = if (coverIdx >= 0) nuxtArr.optJSONObject(coverIdx) else null
                val urlIdx = coverObj?.optInt("url", -1) ?: -1
                val posterUrl = normalizePosterUrl(optCleanString(nuxtArr, urlIdx))

                val itemUrl = if (subjectId.isNotEmpty()) "$mainUrl/detail/$detailPath?id=$subjectId" else "$mainUrl/detail/$detailPath"
                if (seenUrls.add(itemUrl)) {
                    results.add(newMovieSearchResponse(title, itemUrl, TvType.TvSeries) {
                        this.posterUrl = posterUrl
                        this.posterHeaders = defaultPosterHeaders
                    })
                }
            }
        }
        return results
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/search-result?keyword=${URLEncoder.encode(query, "UTF-8")}"
        val document = fetchDocument(searchUrl)
        val nuxtPosters = extractNuxtPosterMap(document)
        var items = document.select("a.video-item, a[href*='/detail/']").mapNotNull { it.toSearchResult(nuxtPosters) }.distinctBy { it.url }
        if (items.isEmpty()) items = extractItemsFromNuxt(document)
        return items
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = fetchDocument(url)
        val nuxtPosters = extractNuxtPosterMap(document)

        var title = document.selectFirst("h1.content-title")?.text()?.trim() ?: document.selectFirst("h2.title")?.text()?.trim() ?: return null
        var poster = document.selectFirst("div.info-image img")?.let { normalizePosterUrl(it.attr("data-src").ifEmpty { it.attr("src") }) }
            ?: normalizePosterUrl(document.selectFirst("meta[property=og:image]")?.attr("content"))
        var description = document.selectFirst("p.content-desc")?.text()?.trim() ?: document.selectFirst("meta[property=og:description]")?.attr("content")
        var ratingStr = document.selectFirst("div.rate-num")?.text()?.let { Regex("""(\d+(\.\d+)?)""").find(it)?.groupValues?.get(1) }

        val labelTexts = document.select("div.content-label-desc > div").map { it.text().trim() }.filter { it.isNotEmpty() }
        var year = labelTexts.firstOrNull { it.matches(Regex("""\d{4}""")) }?.toIntOrNull()
        var genres = labelTexts.dropWhile { !it.matches(Regex("""\d{4}""")) }.drop(1).filter { it.length > 2 && it != "United States" && it != "United Kingdom" }

        val actors = document.select("section.top-cast-warp a.star-item").mapNotNull { star -> star.selectFirst(".star-name")?.text()?.trim() }.distinct()
        val recommendations = document.select("section.more-like-warp a.video-item").mapNotNull { it.toSearchResult(nuxtPosters) }

        var subjectId = Regex("""[?&]id=(\d+)""").find(url)?.groupValues?.get(1) ?: ""
        var detailPath = url.substringAfter("/detail/").substringBefore("?")
        var subjectType = 1
        var trailerUrl: String? = null
        val dubServers = JSONArray()
        val episodes = mutableListOf<Episode>()

        val nuxtRaw = document.selectFirst("script#__NUXT_DATA__")?.data()
        if (!nuxtRaw.isNullOrEmpty()) {
            runCatching {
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
                    optCleanString(nuxtArr, subjectObj.optInt("subjectId", -1))?.let { subjectId = it }
                    subjectObj.optInt("subjectType", -1).takeIf { it >= 0 }?.let {
                        subjectType = nuxtArr.optInt(it, subjectType)
                    }
                    optCleanString(nuxtArr, subjectObj.optInt("detailPath", -1))?.let { detailPath = it }
                    optCleanString(nuxtArr, subjectObj.optInt("title", -1))?.let { t ->
                        if (!t.contains("{movietitle}")) title = t
                    }
                    optCleanString(nuxtArr, subjectObj.optInt("description", -1))?.let { description = it }
                    optCleanString(nuxtArr, subjectObj.optInt("imdbRatingValue", -1))?.let { ratingStr = it }
                    optCleanString(nuxtArr, subjectObj.optInt("genre", -1))?.let { g ->
                        genres = g.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    }
                    optCleanString(nuxtArr, subjectObj.optInt("releaseDate", -1))?.let { rd ->
                        if (rd.length >= 4) year = rd.take(4).toIntOrNull() ?: year
                    }
                    subjectObj.optInt("cover", -1).takeIf { it >= 0 }?.let { coverIdx ->
                        val coverObj = nuxtArr.optJSONObject(coverIdx)
                        val urlIdx = coverObj?.optInt("url", -1) ?: -1
                        poster = normalizePosterUrl(optCleanString(nuxtArr, urlIdx)) ?: poster
                    }

                    val trailerObj = subjectObj.optInt("trailer", -1).takeIf { it >= 0 }?.let { nuxtArr.optJSONObject(it) }
                    val videoAddrObj = trailerObj?.optInt("videoAddress", -1)?.takeIf { it >= 0 }?.let { nuxtArr.optJSONObject(it) }
                    trailerUrl = optCleanString(nuxtArr, videoAddrObj?.optInt("url", -1) ?: -1)?.takeIf { it.startsWith("http") }

                    val dubsArr = subjectObj.optInt("dubs", -1).takeIf { it >= 0 }?.let { nuxtArr.optJSONArray(it) }
                    if (dubsArr != null) {
                        for (d in 0 until dubsArr.length()) {
                            val dubObj = nuxtArr.optJSONObject(dubsArr.optInt(d, -1)) ?: continue
                            val dubId = optCleanString(nuxtArr, dubObj.optInt("subjectId", -1)) ?: continue
                            val lanName = optCleanString(nuxtArr, dubObj.optInt("lanName", -1)) ?: "Server ${d + 1}"
                            val dubPath = optCleanString(nuxtArr, dubObj.optInt("detailPath", -1)) ?: detailPath
                            if (dubPath.isNotBlank()) detailPathCache[dubId] = dubPath
                            dubServers.put(JSONObject().apply {
                                put("name", lanName)
                                put("id", dubId)
                                put("path", dubPath)
                                put("title", title)
                            })
                        }
                    }
                }

                val resourceObj = rootObj?.optInt("resource", -1)?.takeIf { it >= 0 }?.let { nuxtArr.optJSONObject(it) }
                val seasonsArr = resourceObj?.optInt("seasons", -1)?.takeIf { it >= 0 }?.let { nuxtArr.optJSONArray(it) }

                if (seasonsArr != null) {
                    for (s in 0 until seasonsArr.length()) {
                        val seObj = nuxtArr.optJSONObject(seasonsArr.optInt(s, -1)) ?: continue
                        val seasonNum = seObj.optInt("se", -1).takeIf { it >= 0 }?.let { nuxtArr.optInt(it, s + 1) } ?: (s + 1)
                        val rawMaxEp = seObj.optInt("maxEp", -1).takeIf { it >= 0 }?.let { nuxtArr.optInt(it, 1) } ?: 1
                        val maxEp = rawMaxEp.coerceIn(1, 500)

                        if (subjectType == 2 || maxEp > 1 || seasonsArr.length() > 1) {
                            for (ep in 1..maxEp) {
                                val playData = JSONObject().apply {
                                    put("title", title)
                                    put("year", year ?: JSONObject.NULL)
                                    put("detailPath", detailPath)
                                    put("subjectId", subjectId)
                                    put("season", if (seasonNum <= 0) 1 else seasonNum)
                                    put("episode", ep)
                                    put("isSeries", true)
                                    put("dubs", dubServers)
                                }.toString()

                                episodes.add(newEpisode(playData) {
                                    this.name = "Episode $ep"
                                    this.season = if (seasonNum <= 0) 1 else seasonNum
                                    this.episode = ep
                                })
                            }
                        }
                    }
                }
            }
        }

        if (subjectId.isEmpty()) {
            val canonicalHref = document.selectFirst("link[rel=canonical]")?.attr("href") ?: ""
            subjectId = Regex("""[?&]id=(\d+)""").find(canonicalHref)?.groupValues?.get(1) ?: ""
        }
        if (subjectId.isNotBlank() && detailPath.isNotBlank()) {
            detailPathCache[subjectId] = detailPath
        }

        val isSeries = subjectType == 2 || episodes.size > 1

        return if (isSeries) {
            if (episodes.isEmpty()) {
                val playData = JSONObject().apply {
                    put("title", title)
                    put("year", year ?: JSONObject.NULL)
                    put("detailPath", detailPath)
                    put("subjectId", subjectId)
                    put("season", 1)
                    put("episode", 1)
                    put("isSeries", true)
                    put("dubs", dubServers)
                }.toString()

                episodes.add(newEpisode(playData) {
                    this.name = "Episode 1"
                    this.season = 1
                    this.episode = 1
                })
            }
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.posterHeaders = defaultPosterHeaders
                this.year = year
                this.plot = description
                this.tags = genres
                this.score = Score.from10(ratingStr)
                this.recommendations = recommendations
                addActors(actors)
                addTrailer(trailerUrl)
            }
        } else {
            val moviePlayData = JSONObject().apply {
                put("title", title)
                put("year", year ?: JSONObject.NULL)
                put("detailPath", detailPath)
                put("subjectId", subjectId)
                put("season", 0)
                put("episode", 0)
                put("isSeries", false)
                put("dubs", dubServers)
            }.toString()

            newMovieLoadResponse(title, url, TvType.Movie, moviePlayData) {
                this.posterUrl = poster
                this.posterHeaders = defaultPosterHeaders
                this.year = year
                this.plot = description
                this.tags = genres
                this.score = Score.from10(ratingStr)
                this.recommendations = recommendations
                addActors(actors)
                addTrailer(trailerUrl)
            }
        }
    }

    private suspend fun resolveMovieBoxServersByTitle(
        title: String,
        year: Int?,
        isSeries: Boolean,
        existing: MutableList<ServerEntry>,
    ) {
        if (title.isBlank()) return
        val body = """{"page":1,"perPage":10,"keyword":"${escapeJson(title)}"}"""
        val expectedType = if (isSeries) 2 else 1

        for (host in orderedMovieBoxHosts()) {
            try {
                val url = "$host/wefeed-mobile-bff/subject-api/search/v2"
                val headers = buildMobileAuthHeaders(url, method = "POST", body = body).toMutableMap().apply {
                    put("Content-Type", "application/json")
                    put("Referer", MB_REFERER_BASE)
                    put("Origin", MB_ORIGIN)
                }
                val reqBody = body.toRequestBody("application/json; charset=utf-8".toMediaType())
                val reqBuilder = Request.Builder().url(url).post(reqBody)
                headers.forEach { (k, v) -> reqBuilder.header(k, v) }

                val (code, respText) = withContext(Dispatchers.IO) {
                    okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        resp.code to (resp.body?.string().orEmpty())
                    }
                }
                if (code != 200) continue
                val root = runCatching { kotlinxJson.parseToJsonElement(respText) as? JsonObject }.getOrNull() ?: continue
                val items = ((root["data"] as? JsonObject)?.get("items") as? JsonArray) ?: continue

                val scored = items.mapNotNull { el ->
                    val obj = el as? JsonObject ?: return@mapNotNull null
                    val candTitle = (obj["title"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                    val sid = (obj["subjectId"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val dp = (obj["detailPath"] as? JsonPrimitive)?.contentOrNull ?: ""
                    val candType = (obj["subjectType"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 1
                    val candYear = (obj["releaseDate"] as? JsonPrimitive)?.contentOrNull?.take(4)?.toIntOrNull()

                    val sim = titleSimilarity(title, candTitle)
                    var score = sim
                    if (candType == expectedType) score += 0.15
                    if (year != null && candYear != null && kotlin.math.abs(year - candYear) <= 1) score += 0.15

                    if (sim < 0.45) return@mapNotNull null
                    Triple(score, sid, dp to candTitle)
                }.sortedByDescending { it.first }

                if (scored.isNotEmpty()) {
                    lastWorkingHost = host
                    for ((score, sid, pair) in scored.take(3)) {
                        val (dp, candTitle) = pair
                        if (dp.isNotBlank()) detailPathCache[sid] = dp
                        if (existing.none { it.id == sid }) {
                            existing += ServerEntry(
                                label = "MB Match",
                                id = sid,
                                path = dp,
                                matchedTitle = candTitle,
                                score = score,
                            )
                        }
                    }
                    break
                }
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun loadCaptions(
        streamId: String,
        languageLabel: String,
        subjectId: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        seen: MutableSet<String> = HashSet(),
    ) {
        if (subjectId.isBlank()) return
        val cacheKey = "$subjectId|$streamId"
        captionCache[cacheKey]?.forEach { track ->
            if (!isInvalidMediaUrl(track.url) && seen.add(track.url)) {
                subtitleCallback(newSubtitleFile("${track.lang} ($languageLabel)", track.url))
            }
        }

        val fetched = mutableListOf<SubtitleTrackData>()
        for (host in orderedMovieBoxHosts()) {
            try {
                val subLink = "$host/wefeed-mobile-bff/subject-api/get-stream-captions?subjectId=$subjectId&streamId=$streamId"
                val subHeaders = buildMobileAuthHeaders(subLink)
                val subResponse = app.get(subLink, headers = subHeaders)
                val subRoot = mapper.readTree(subResponse.text).get("data")?.get("extCaptions")
                if (subRoot != null && subRoot.isArray) {
                    for (caption in subRoot) {
                        val url = caption.get("url")?.asText()?.let(::decodeEntities)?.takeUnless(::isInvalidMediaUrl) ?: continue
                        val rawLang = caption.get("lanName")?.asText()?.takeUnless { it.isBlank() }
                            ?: caption.get("language")?.asText()?.takeUnless { it.isBlank() }
                            ?: "English"
                        fetched += SubtitleTrackData(rawLang, url)
                        if (seen.add(url)) {
                            subtitleCallback(newSubtitleFile("$rawLang ($languageLabel)", url))
                        }
                    }
                    if (fetched.isNotEmpty()) {
                        lastWorkingHost = host
                        captionCache[cacheKey] = fetched
                        break
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun hasPlayableStreams(data: JsonNode?): Boolean {
        if (data == null || data.isMissingNode || data.isNull) return false
        return listOf("dash", "hls", "streams").any { key ->
            data.get(key)?.takeIf { it.isArray }?.any { !isDummyStreamNode(it) } == true
        }
    }

    private suspend fun fetchMovieBoxMobilePlayInfo(server: ServerEntry, season: Int, episode: Int): List<StreamCandidate> {
        if (server.id.isBlank()) return emptyList()
        val out = mutableListOf<StreamCandidate>()
        for (host in orderedMovieBoxHosts()) {
            try {
                val url = "$host/wefeed-mobile-bff/subject-api/play-info/v2?subjectId=${server.id}&se=$season&ep=$episode"
                val headers = buildMobileAuthHeaders(url).toMutableMap().apply {
                    put("Referer", MB_REFERER_BASE)
                    put("Origin", MB_ORIGIN)
                }
                val resp = withMbPlayPermit { app.get(url, headers = headers) }
                if (resp.code != 200) continue
                val rootEl = runCatching { kotlinxJson.parseToJsonElement(resp.text) as? JsonObject }.getOrNull() ?: continue
                val dataObj = rootEl["data"] as? JsonObject ?: continue
                val internalSubs = parseCaptionTracksFromJson(dataObj)
                val streams = dataObj["streams"] as? JsonArray ?: continue

                streams.forEach { el ->
                    val obj = el as? JsonObject ?: return@forEach
                    val rawUrl = (obj["url"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@forEach
                    val signCookie = (obj["signCookie"] as? JsonPrimitive)?.contentOrNull?.let(::decodeEntities)?.trimEnd(';')
                    val signHeaderKey = (obj["signHeaderKey"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "X-MB-Token"
                    val resolvedUrl = extractRealStreamUrl(rawUrl, signCookie)
                    if (isInvalidMediaUrl(resolvedUrl)) return@forEach
                    if (signCookie.isNullOrBlank() && resolvedUrl.contains("macdn.aoneroom.com/other/", true)) return@forEach

                    val isDash = resolvedUrl.endsWith(".mpd", true) || resolvedUrl.contains("/dash/")
                    val isM3u8 = resolvedUrl.endsWith(".m3u8", true) || resolvedUrl.contains(".m3u8?")
                    val streamHeaders = mutableMapOf(
                        "User-Agent" to modernUserAgent,
                        "Referer" to MB_REFERER_BASE,
                        "Origin" to MB_ORIGIN,
                        "Accept" to "*/*",
                    ).apply {
                        if (!signCookie.isNullOrBlank()) {
                            put(signHeaderKey, signCookie)
                            put("Cookie", signCookie)
                        }
                    }

                    val subs = (internalSubs + parseCaptionTracksFromJson(obj)).distinctBy { it.url }
                    val resList = ((obj["resolutions"] as? JsonPrimitive)?.contentOrNull ?: "Auto")
                        .split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("Auto") }
                    val kindTag = when {
                        isDash -> "DASH"
                        isM3u8 -> "HLS"
                        else -> "MP4"
                    }

                    resList.forEach { res ->
                        val q = res.filter { it.isDigit() }.toIntOrNull() ?: Qualities.Unknown.value
                        out += StreamCandidate(
                            serverLabel = "MB-Mobile (${URI(host).host})",
                            matchedTitle = server.matchedTitle,
                            titleScore = server.score,
                            videoUrl = resolvedUrl,
                            videoTitle = "${server.label} [$kindTag $res]",
                            headers = streamHeaders,
                            quality = q,
                            isDash = isDash,
                            isM3u8 = isM3u8,
                            subtitleTracks = subs,
                        )
                    }
                }

                if (out.isNotEmpty()) {
                    lastWorkingHost = host
                    return out
                }
            } catch (_: Exception) {
            }
        }
        return out
    }

    private suspend fun fetchMovieBoxDetectorFallback(server: ServerEntry): List<StreamCandidate> {
        if (server.id.isBlank()) return emptyList()
        val out = mutableListOf<StreamCandidate>()
        for (host in orderedMovieBoxHosts()) {
            try {
                val url = "$host/wefeed-mobile-bff/subject-api/get?subjectId=${server.id}"
                val headers = buildMobileAuthHeaders(url, useAltKey = true).toMutableMap().apply {
                    put("Referer", MB_REFERER_BASE)
                    put("Origin", MB_ORIGIN)
                }
                val resp = app.get(url, headers = headers)
                if (resp.code != 200) continue
                val rootEl = runCatching { kotlinxJson.parseToJsonElement(resp.text) as? JsonObject }.getOrNull() ?: continue
                val dataObj = rootEl["data"] as? JsonObject ?: continue
                val detectors = dataObj["resourceDetectors"] as? JsonArray ?: continue
                val fallbackHeaders = mapOf(
                    "User-Agent" to modernUserAgent,
                    "Referer" to MB_REFERER_BASE,
                    "Origin" to MB_ORIGIN,
                )

                detectors.forEach { dEl ->
                    val det = dEl as? JsonObject ?: return@forEach
                    val detSubs = parseCaptionTracksFromJson(det)
                    (det["resolutionList"] as? JsonArray)?.forEach { vEl ->
                        val obj = vEl as? JsonObject ?: return@forEach
                        val link = (obj["resourceLink"] as? JsonPrimitive)?.contentOrNull?.let(::decodeEntities) ?: return@forEach
                        if (isInvalidMediaUrl(link)) return@forEach
                        val isDash = link.contains("/dash/") || link.endsWith(".mpd", true)
                        val isM3u8 = link.contains(".m3u8", true)
                        val res = (obj["resolution"] as? JsonPrimitive)?.contentOrNull ?: "Auto"
                        val q = res.filter { it.isDigit() }.toIntOrNull() ?: Qualities.Unknown.value
                        val subs = (detSubs + parseCaptionTracksFromJson(obj)).distinctBy { it.url }

                        out += StreamCandidate(
                            serverLabel = "MB-Detector (${URI(host).host})",
                            matchedTitle = server.matchedTitle,
                            titleScore = server.score,
                            videoUrl = link,
                            videoTitle = "${server.label} [MB-Det ${if (isDash) "DASH" else "MP4"} $res]",
                            headers = fallbackHeaders,
                            quality = q,
                            isDash = isDash,
                            isM3u8 = isM3u8,
                            subtitleTracks = subs,
                        )
                    }
                }
                if (out.isNotEmpty()) {
                    lastWorkingHost = host
                    return out
                }
            } catch (_: Exception) {
            }
        }
        return out
    }

    private suspend fun fetchTvBffFallback(server: ServerEntry, season: Int, episode: Int): List<StreamCandidate> {
        if (server.id.isBlank()) return emptyList()
        val out = mutableListOf<StreamCandidate>()
        try {
            val url = "$TV_BFF_HOST/wefeed-tv-bff/subject/play-info/v2?subjectId=${server.id}&se=$season&ep=$episode&vipLevel=1&host=tv.aoneroom.com"
            val headers = buildMobileAuthHeaders(url).toMutableMap().apply {
                put("Referer", MB_REFERER_BASE)
                put("Origin", MB_ORIGIN)
            }
            val resp = withMbPlayPermit { app.get(url, headers = headers) }
            if (resp.code != 200) return out
            val rootEl = runCatching { kotlinxJson.parseToJsonElement(resp.text) as? JsonObject }.getOrNull() ?: return out
            val dataObj = rootEl["data"] as? JsonObject ?: return out
            val subs = parseCaptionTracksFromJson(dataObj)

            fun emitItem(item: JsonObject, kindHint: String) {
                val streamUrl = (item["url"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return
                val signCookie = (item["signCookie"] as? JsonPrimitive)?.contentOrNull?.let(::decodeEntities)?.trimEnd(';')
                val signHeaderKey = (item["signHeaderKey"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "X-MB-Token"
                val resolvedUrl = extractRealStreamUrl(streamUrl, signCookie)
                if (isInvalidMediaUrl(resolvedUrl)) return
                val fmt = (item["format"] as? JsonPrimitive)?.contentOrNull
                    ?: (item["linkType"] as? JsonPrimitive)?.contentOrNull
                    ?: kindHint
                val isDash = fmt.contains("dash", true) || resolvedUrl.endsWith(".mpd", true)
                val isM3u8 = fmt.contains("hls", true) || fmt.contains("m3u8", true) || resolvedUrl.contains(".m3u8", true)
                val q = (
                    (item["resolutions"] as? JsonPrimitive)?.contentOrNull
                        ?: (item["resolution"] as? JsonPrimitive)?.contentOrNull
                        ?: "480"
                    ).split(",").mapNotNull { it.trim().filter { ch -> ch.isDigit() }.toIntOrNull() }.maxOrNull() ?: 480
                val kind = when {
                    isDash -> "DASH"
                    isM3u8 -> "HLS"
                    else -> "MP4"
                }
                val streamHeaders = mutableMapOf(
                    "User-Agent" to WEB_USER_AGENT,
                    "Referer" to MB_REFERER_BASE,
                    "Origin" to MB_ORIGIN,
                ).apply {
                    if (!signCookie.isNullOrBlank()) {
                        put(signHeaderKey, signCookie)
                        put("Cookie", signCookie)
                    }
                }
                out += StreamCandidate(
                    serverLabel = "MB-TV",
                    matchedTitle = server.matchedTitle,
                    titleScore = server.score,
                    videoUrl = resolvedUrl,
                    videoTitle = "${server.label} [TV $kind ${q}p]",
                    headers = streamHeaders,
                    quality = q,
                    isDash = isDash,
                    isM3u8 = isM3u8,
                    subtitleTracks = subs,
                )
            }

            for (key in listOf("dash", "hls", "streams", "resources")) {
                (dataObj[key] as? JsonArray)?.forEach { itemEl ->
                    val item = itemEl as? JsonObject ?: return@forEach
                    emitItem(item, key)
                }
            }
        } catch (_: Exception) {
        }
        return out
    }


    /**
     * Recover real stream when play-info returns anti-piracy dummy URL.
     * Calls resource-position/v2 with the failed URL.
     */
    private suspend fun recoverViaResourcePosition(
        server: ServerEntry,
        failUrl: String,
        resourceId: String? = null,
    ): List<StreamCandidate> {
        if (server.id.isBlank() || failUrl.isBlank()) return emptyList()
        val out = mutableListOf<StreamCandidate>()
        val rid = resourceId?.takeIf { it.isNotBlank() } ?: "0"
        for (host in orderedMovieBoxHosts()) {
            try {
                val url = "$host/wefeed-mobile-bff/subject-api/resource-position/v2" +
                    "?subjectId=${server.id}&resourceId=$rid&failUrl=${URLEncoder.encode(failUrl, "UTF-8")}" +
                    "&failCode=404&resourceNum=0&isVip=true"
                val headers = buildMobileAuthHeaders(url).toMutableMap().apply {
                    put("Referer", MB_REFERER_BASE)
                    put("Origin", MB_ORIGIN)
                }
                val resp = withMbPlayPermit { app.get(url, headers = headers) }
                if (resp.code != 200) continue
                val rootEl = runCatching { kotlinxJson.parseToJsonElement(resp.text) as? JsonObject }.getOrNull() ?: continue
                val dataObj = rootEl["data"] as? JsonObject ?: continue
                val subs = parseCaptionTracksFromJson(dataObj)

                fun collect(arr: JsonArray?, kind: String) {
                    arr?.forEach { el ->
                        val obj = el as? JsonObject ?: return@forEach
                        val raw = (obj["url"] as? JsonPrimitive)?.contentOrNull
                            ?: (obj["resourceLink"] as? JsonPrimitive)?.contentOrNull
                            ?: return@forEach
                        val signCookie = (obj["signCookie"] as? JsonPrimitive)?.contentOrNull?.let(::decodeEntities)?.trimEnd(';')
                        val signHeaderKey = (obj["signHeaderKey"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "X-MB-Token"
                        val resolved = extractRealStreamUrl(decodeEntities(raw), signCookie)
                        if (isInvalidMediaUrl(resolved)) return@forEach
                        val isDash = kind == "DASH" || resolved.endsWith(".mpd", true)
                        val isM3u8 = kind == "HLS" || resolved.contains(".m3u8", true)
                        val q = ((obj["resolutions"] as? JsonPrimitive)?.contentOrNull
                            ?: (obj["resolution"] as? JsonPrimitive)?.contentOrNull
                            ?: "720").filter { it.isDigit() }.toIntOrNull() ?: 720
                        val streamHeaders = mutableMapOf(
                            "User-Agent" to modernUserAgent,
                            "Referer" to MB_REFERER_BASE,
                            "Origin" to MB_ORIGIN,
                            "Accept" to "*/*",
                        ).apply {
                            if (!signCookie.isNullOrBlank()) {
                                put(signHeaderKey, signCookie)
                                put("Cookie", signCookie)
                            }
                        }
                        out += StreamCandidate(
                            serverLabel = "MB-Recover (${URI(host).host})",
                            matchedTitle = server.matchedTitle,
                            titleScore = server.score,
                            videoUrl = resolved,
                            videoTitle = "${server.label} [Recover ${if (isDash) "DASH" else if (isM3u8) "HLS" else "MP4"} ${q}p]",
                            headers = streamHeaders,
                            quality = q,
                            isDash = isDash,
                            isM3u8 = isM3u8,
                            subtitleTracks = subs + parseCaptionTracksFromJson(obj),
                        )
                    }
                }

                collect(dataObj["streams"] as? JsonArray, "MP4")
                collect(dataObj["dash"] as? JsonArray, "DASH")
                collect(dataObj["hls"] as? JsonArray, "HLS")
                // Some responses put a single url at top level
                (dataObj["url"] as? JsonPrimitive)?.contentOrNull?.let { topUrl ->
                    val resolved = extractRealStreamUrl(decodeEntities(topUrl), null)
                    if (!isInvalidMediaUrl(resolved)) {
                        val isDash = resolved.endsWith(".mpd", true)
                        val isM3u8 = resolved.contains(".m3u8", true)
                        out += StreamCandidate(
                            serverLabel = "MB-Recover (${URI(host).host})",
                            matchedTitle = server.matchedTitle,
                            titleScore = server.score,
                            videoUrl = resolved,
                            videoTitle = "${server.label} [Recover ${if (isDash) "DASH" else if (isM3u8) "HLS" else "MP4"}]",
                            headers = mapOf(
                                "User-Agent" to modernUserAgent,
                                "Referer" to MB_REFERER_BASE,
                                "Origin" to MB_ORIGIN,
                            ),
                            quality = 720,
                            isDash = isDash,
                            isM3u8 = isM3u8,
                            subtitleTracks = subs,
                        )
                    }
                }

                if (out.isNotEmpty()) {
                    lastWorkingHost = host
                    return out
                }
            } catch (_: Exception) {
            }
        }
        return out
    }

    private fun sortCandidates(candidates: List<StreamCandidate>): List<StreamCandidate> =
        candidates.sortedWith(
            compareByDescending<StreamCandidate> { it.titleScore }
                .thenByDescending { it.quality }
                .thenBy { if (it.isDash) 0 else if (it.isM3u8) 1 else 2 }
                .thenBy { it.serverLabel }
        )

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val payload = runCatching { JSONObject(data) }.getOrNull() ?: return false
        val payloadTitle = payload.optString("title").trim()
        val payloadYear = payload.optInt("year", -1).takeIf { it > 1900 }
        val defaultPath = payload.optString("detailPath").ifBlank { detailPathCache[payload.optString("subjectId")] ?: "" }
        val defaultId = payload.optString("subjectId")
        val isSeries = payload.optBoolean("isSeries", false)
        val season = if (isSeries) payload.optInt("season", 1).coerceAtLeast(1) else 0
        val episode = if (isSeries) payload.optInt("episode", 1).coerceAtLeast(1) else 0
        val dubsArr = payload.optJSONArray("dubs")

        val servers = mutableListOf<ServerEntry>()
        if (defaultId.isNotEmpty()) {
            servers.add(
                ServerEntry(
                    label = "Original",
                    id = defaultId,
                    path = defaultPath,
                    matchedTitle = payloadTitle,
                    score = 1.0,
                )
            )
        }
        if (dubsArr != null && dubsArr.length() > 0) {
            for (i in 0 until dubsArr.length()) {
                val d = dubsArr.optJSONObject(i) ?: continue
                val dId = d.optString("id")
                val dPath = d.optString("path").ifEmpty { detailPathCache[dId] ?: defaultPath }
                val dName = d.optString("name").ifEmpty { "Dub ${i + 1}" }
                val dTitle = d.optString("title").ifEmpty { payloadTitle }
                if (dId.isNotEmpty() && servers.none { it.id == dId }) {
                    servers.add(ServerEntry(dName, dId, dPath, dTitle, 0.95))
                } else if (dId == defaultId && servers.isNotEmpty()) {
                    servers[0] = ServerEntry(dName, dId, dPath, dTitle, 1.0)
                }
            }
        }

        if (payloadTitle.isNotBlank()) {
            resolveMovieBoxServersByTitle(payloadTitle, payloadYear, isSeries, servers)
        }

        val candidates = mutableListOf<StreamCandidate>()
        val seenSubs = HashSet<String>()
        val emittedUrls = mutableSetOf<String>()

        for (server in servers) {
            if (server.id.isBlank()) continue
            val cacheKey = "${server.id}|$season|$episode"
            val cached = videoListCache[cacheKey]
            if (cached != null && System.currentTimeMillis() - cached.first < 120_000L) {
                candidates.addAll(cached.second)
                continue
            }

            val serverCandidates = mutableListOf<StreamCandidate>()
            val pendingCaptionStreams = mutableListOf<String>()
            val activeDomains = (WEB_DOMAINS + H5_API_HOST).distinct()

            for (domain in activeDomains) {
                try {
                    val activePath = server.path.ifBlank { detailPathCache[server.id] ?: "" }
                    val playUrl = "$domain/wefeed-h5api-bff/subject/play?subjectId=${server.id}" +
                        "&se=$season&ep=$episode&detailPath=$activePath" +
                        "&streamSignType=1&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
                    val referer = if (domain.contains("moviesstreaming.site")) {
                        STREAM_SITE_REFERER
                    } else {
                        "$playerUrl/spa/videoPlayPage/movies/$activePath?id=${server.id}&type=/movie/detail&lang=en"
                    }
                    val webHeaders = mapOf(
                        "User-Agent" to WEB_USER_AGENT,
                        "Referer" to referer,
                        "Origin" to if (domain.contains("moviesstreaming.site")) STREAM_SITE_REFERER.trimEnd('/') else playerUrl,
                        "Accept" to "application/json",
                        "Cookie" to userCookies,
                        "x-client-info" to "{\"timezone\":\"Asia/Calcutta\"}",
                        "x-request-lang" to "en",
                        "x-vip-restrict" to "0",
                        "x-no-high-risk-restrict" to "0",
                    )

                    val resp = withMbPlayPermit { app.get(playUrl, headers = webHeaders) }
                    if (resp.code != 200) continue
                    var dataNode = mapper.readTree(resp.text).get("data")

                    if (!hasPlayableStreams(dataNode)) {
                        val mobileHeaders = buildMobileAuthHeaders(playUrl).toMutableMap().apply {
                            put("Referer", MB_REFERER_BASE)
                            put("Origin", MB_ORIGIN)
                        }
                        dataNode = runCatching {
                            mapper.readTree(withMbPlayPermit { app.get(playUrl, headers = mobileHeaders) }.text).get("data")
                        }.getOrNull()
                    }
                    if (dataNode == null) continue

                    fun collectNodeStreams(item: JsonNode, kind: String) {
                        val rawUrl = item.get("url")?.asText()?.takeUnless { it.isBlank() } ?: return
                        val signCookie = item.get("signCookie")?.asText()?.let(::decodeEntities)?.takeUnless { it.isBlank() }
                        val signHeaderKey = item.get("signHeaderKey")?.asText()?.takeUnless { it.isBlank() } ?: "X-MB-Token"
                        val streamUrl = extractRealStreamUrl(rawUrl, signCookie)
                        if (isInvalidMediaUrl(streamUrl)) return
                        // Skip anti-piracy placeholder (empty sign + short duration on macdn/other)
                        if (signCookie.isNullOrBlank() && streamUrl.contains("macdn.aoneroom.com/other/", true)) return
                        val resolutions = item.get("resolutions")?.asText() ?: ""
                        val streamId = item.get("id")?.asText() ?: server.id

                        val isDash = kind == "DASH" || streamUrl.contains(".mpd", true)
                        val isHls = kind == "HLS" || streamUrl.contains(".m3u8", true)
                        val maxRes = resolutions.split(",").mapNotNull { it.trim().toIntOrNull() }.maxOrNull() ?: 480
                        val qualityLabel = if (isDash && resolutions.contains(",")) "1080p/720p/480p Auto" else "${maxRes}p"

                        val streamHeaders = mutableMapOf(
                            "Origin" to MB_ORIGIN,
                            "Referer" to MB_REFERER_BASE,
                            "User-Agent" to WEB_USER_AGENT,
                            "Accept" to "*/*",
                        ).apply {
                            if (signCookie != null) {
                                put(signHeaderKey, signCookie)
                                put("Cookie", signCookie)
                            }
                        }

                        val inlineSubs = mutableListOf<SubtitleTrackData>()
                        for (capKey in listOf("captions", "extCaptions", "subtitles")) {
                            dataNode?.get(capKey)?.takeIf { it.isArray }?.forEach { c ->
                                val u = c.get("url")?.asText()?.let(::decodeEntities)?.takeUnless(::isInvalidMediaUrl) ?: return@forEach
                                val l = c.get("lanName")?.asText() ?: c.get("language")?.asText() ?: "English"
                                inlineSubs += SubtitleTrackData(l, u)
                            }
                        }

                        serverCandidates += StreamCandidate(
                            serverLabel = "Web (${URI(domain).host})",
                            matchedTitle = server.matchedTitle,
                            titleScore = server.score,
                            videoUrl = streamUrl,
                            videoTitle = "${server.label} [$kind $qualityLabel]",
                            headers = streamHeaders,
                            quality = maxRes,
                            isDash = isDash,
                            isM3u8 = isHls,
                            subtitleTracks = inlineSubs,
                        )
                        pendingCaptionStreams += streamId
                    }

                    val dashArr = dataNode.get("dash")?.takeIf { it.isArray }
                    if (dashArr != null) for (node in dashArr) collectNodeStreams(node, "DASH")

                    val hlsArr = dataNode.get("hls")?.takeIf { it.isArray }
                    if (hlsArr != null) for (node in hlsArr) collectNodeStreams(node, "HLS")

                    val streamsArr = dataNode.get("streams")?.takeIf { it.isArray }
                    if (streamsArr != null) for (node in streamsArr) collectNodeStreams(node, "MP4")
                } catch (_: Exception) {
                }
            }

            serverCandidates += fetchMovieBoxMobilePlayInfo(server, season, episode)
            serverCandidates += fetchTvBffFallback(server, season, episode)
            if (serverCandidates.isEmpty()) {
                serverCandidates += fetchMovieBoxDetectorFallback(server)
            }
            // Last-resort: resource-position/v2 when everything looked like dummy / empty
            if (serverCandidates.isEmpty() || serverCandidates.all { isInvalidMediaUrl(it.videoUrl) }) {
                val failProbe = serverCandidates.firstOrNull()?.videoUrl
                    ?: "https://macdn.aoneroom.com/other/b164fbfb43477929.mp4"
                serverCandidates += recoverViaResourcePosition(server, failProbe)
            }

            for (streamId in pendingCaptionStreams.distinct()) {
                loadCaptions(streamId, server.label, server.id, subtitleCallback, seenSubs)
            }

            val sortedForServer = sortCandidates(serverCandidates)
            if (sortedForServer.isNotEmpty()) {
                videoListCache[cacheKey] = System.currentTimeMillis() to sortedForServer
                candidates.addAll(sortedForServer)
            }
        }

        val finalCandidates = sortCandidates(candidates)
        var anyFound = false

        for (candidate in finalCandidates) {
            if (isInvalidMediaUrl(candidate.videoUrl) || !emittedUrls.add(candidate.videoUrl)) continue

            for (sub in candidate.subtitleTracks) {
                if (!isInvalidMediaUrl(sub.url) && seenSubs.add(sub.url)) {
                    subtitleCallback(newSubtitleFile("${sub.lang} (${candidate.serverLabel})", sub.url))
                }
            }

            val linkType = when {
                candidate.isDash -> ExtractorLinkType.DASH
                candidate.isM3u8 -> ExtractorLinkType.M3U8
                else -> ExtractorLinkType.VIDEO
            }

            val titlePrefix = when {
                payloadTitle.isNotBlank() && candidate.matchedTitle.isNotBlank() &&
                    !candidate.matchedTitle.equals(payloadTitle, ignoreCase = true) ->
                    "$payloadTitle (${candidate.matchedTitle})"
                payloadTitle.isNotBlank() -> payloadTitle
                else -> name
            }

            anyFound = true
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = "$titlePrefix - ${candidate.videoTitle} • ${candidate.serverLabel}",
                    url = candidate.videoUrl,
                    type = linkType,
                ) {
                    this.referer = candidate.headers["Referer"] ?: MB_REFERER_BASE
                    this.headers = candidate.headers
                    this.quality = candidate.quality
                }
            )
        }

        return anyFound
    }
}


