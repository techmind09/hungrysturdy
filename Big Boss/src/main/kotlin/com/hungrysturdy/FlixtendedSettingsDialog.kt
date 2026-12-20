package com.hungrysturdy

import android.content.Intent
import com.hungrysturdy.support.DonationManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.text.DateFormat
import java.util.Date

import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.WindowManager
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.DataStore
import com.lagradost.cloudstream3.utils.DataStore.setKey
import com.lagradost.cloudstream3.utils.DataStore.getKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.URI
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

// =========================================================================
// 1. Provider & Home Section Registry (Synced with FlixtendedProvider.kt)
// =========================================================================
data class FlixtendedProviderInfo(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val testUrl: String
)

data class FlixtendedHomeSection(
    val title: String,
    var enabled: Boolean = true
)

data class FlixtendedProviderStat(
    val id: String,
    var runs: Int = 0,
    var successes: Int = 0,
    var totalLinks: Int = 0,
    var totalTimeMs: Long = 0L,
    var consecutiveFailures: Int = 0,
    var lastTimeMs: Long = 0L,
    var lastRunAtMs: Long = 0L
) {
    val avgTimeMs: Long
        get() = if (runs > 0) totalTimeMs / runs else 0L

    val successRate: Int
        get() = if (runs > 0) ((successes.toDouble() / runs.toDouble()) * 100.0).roundToInt() else 0
}

data class FlixtendedRecentSearch(
    val title: String,
    val mediaType: String,
    val firstLinkMs: Long,
    val totalLinks: Int,
    val sources: List<String>,
    val timestampMs: Long = System.currentTimeMillis()
)

data class FlixtendedSettings(
    // Provider Toggles
    val disabledProviders: MutableSet<String> = mutableSetOf(),

    // Link Filters
    val hideCam: Boolean = false,
    val minResolution: String = "Any",
    val maxResolution: String = "Any",
    val maxFileSizeGb: Int = 0, // 0 = No limit
    val preferredLanguage: String = "None",
    val hideOtherLanguages: Boolean = false,
    val linksPerSource: Int = 0, // 0 = All
    val hideDolbyVision: Boolean = false,
    val hideAv1: Boolean = false,
    val hide10Bit: Boolean = false,
    val detectUnknownHlsQuality: Boolean = true,

    // Link Appearance
    val appearancePreset: String = "Original", // Original, Detailed, Phone, TV
    val appearanceFormat: String = "Classic",  // Classic, Emoji, Clean, Brackets, Compact, Custom
    val customFormatTemplate: String = "{source} [{lang}] {quality}",

    // Content & Metadata
    val hideLiveTvSections: Boolean = false,
    val enableTmdbEnrichment: Boolean = true,
    val posterQuality: String = "w500", // w342, w500, w780, original
    val customScraperUrl: String = FlixtendedSettingsStore.DEFAULT_SCRAPER_URL,
    val homeSections: MutableList<FlixtendedHomeSection> = FlixtendedRegistry.defaultHomeSections(),

    // Smart Loading / Speed
    val pauseFailingProviders: Boolean = true,
    val providersAtOnce: Int = 12,
    val perProviderTimeoutSec: Int = 18,
    val strugglingTimeoutSec: Int = 8
)

object FlixtendedRegistry {
    val allProviders: List<FlixtendedProviderInfo> = listOf(
        FlixtendedProviderInfo("scraper", "Scraper API (Multi)", "Zeila, Abyssinia, Gura, Karamara, AnimeKai & more", "https://scraper.flix.quest/api/v2/providers"),
        FlixtendedProviderInfo("castle", "Hampi (Castle)", "Multi-audio Hindi/EN/Regional 1080p", "https://api.fstcy.com/v0.1/system/getSecurityKey/1?channel=IndiaA&clientType=1&lang=en-US"),
        FlixtendedProviderInfo("netmirror", "Nalanda (NetMirror)", "TMDB Direct · Multi-audio + Captions", "https://net27.cc/api/embed-tmdb/857598"),
        FlixtendedProviderInfo("mxplayer", "MX Player", "Indian Movies & Shows HLS", "https://www.mxplayer.in"),
        FlixtendedProviderInfo("dramacool", "Madurai (Dramacool)", "K-Drama & Asian Drama Streams", "https://asianc.id"),
        FlixtendedProviderInfo("vixsrc", "VixSrc", "Direct TMDB 1080p HLS", "https://vixsrc.to"),
        FlixtendedProviderInfo("rkmovies", "RK (MovieBox)", "Multi-dubbed & Hindi prioritized streams", "https://h5-api.aoneroom.com"),
        FlixtendedProviderInfo("sflix_api", "Flixtended (Sflix API)", "DASH/HLS/MP4 + External Captions", "https://sflix.film"),
        FlixtendedProviderInfo("prmovies", "PR (Prmovies)", "Hindi/Bollywood & Web Series embeds", "https://prmovies.com.cv"),
        FlixtendedProviderInfo("youtube", "YT (YouTube)", "Official full-length movies", "https://www.youtube.com")
    )

    val defaultHomeSectionTitles: List<String> = listOf(
        "Live TV · Indian",
        "Live TV · International",
        "Featured",
        "Cinema",
        "Top 10 series today",
        "Trending series",
        "Trending movies",
        "New movies",
        "New episodes",
        "Popular series",
        "Popular TV Series",
        "Action Movies",
        "Popular Movies",
        "Hollywood",
        "Bollywood",
        "South Indian",
        "Indian Drama",
        "Trending Punjabi",
        "K-Drama",
        "C-Drama",
        "Top Anime",
        "Latest Anime",
        "Top Rated Anime",
        "Action Anime",
        "Romance Anime",
        "Comedy Anime",
        "Anime Movies",
        "Turkish Drama",
        "Western TV",
        "Hot Short TV",
        "Top 10 Hindi movies",
        "Top 10 Tamil movies",
        "Top 10 Malayalam movies",
        "Top 10 Hindi series",
        "Top 10 Tamil series",
        "Top 10 Telugu series",
        "Top 10 Malayalam series",
        "Popular movies on Disney+",
        "Popular series on Netflix",
        "SonyLiv",
        "Zee5",
        "MX Player",
        "Showmax",
        "Aha",
        "Top rated movies",
        "Top rated series",
        "Upcoming movies",
        "Action",
        "Drama",
        "Fantasy",
        "Family",
        "Documentary"
    )

    fun defaultHomeSections(): MutableList<FlixtendedHomeSection> =
        defaultHomeSectionTitles.map { FlixtendedHomeSection(it, true) }.toMutableList()
}

// =========================================================================
// 2. Persistent Store + Link Filtering, Formatting & Smart Loading Helpers
// =========================================================================
object FlixtendedSettingsStore {
    const val DEFAULT_SCRAPER_URL = "https://scraper.flix.quest"
    const val DEFAULT_POSTER_BASE = "https://image.tmdb.org/t/p/w500"

    private const val PREFS_NAME = "flixtended_settings_prefs_v1"
    private const val KEY_SETTINGS_JSON = "settings_json"
    private const val KEY_STATS_JSON = "provider_stats_json"
    private const val KEY_RECENT_JSON = "recent_searches_json"

    private val camRegex = Regex("""\b(cam|camrip|hdcam|ts|hdts|telesync|tc|telecine|scr|screener|dvdscr|r5|workprint)\b""", RegexOption.IGNORE_CASE)
    private val dvRegex = Regex("""\b(dv|dovi|dolby[\s._-]?vision)\b""", RegexOption.IGNORE_CASE)
    private val av1Regex = Regex("""\b(av1)\b""", RegexOption.IGNORE_CASE)
    private val tenBitRegex = Regex("""\b(10[\s._-]?bit|12[\s._-]?bit|hi10p|hi10)\b""", RegexOption.IGNORE_CASE)
    private val fileSizeRegex = Regex("""(\d+(?:\.\d+)?)\s*(gb|mb)\b""", RegexOption.IGNORE_CASE)

    @Volatile private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
        TmdbAccess.initialize(context)
    }

    private fun getPrefs(context: Context? = null) =
        (context ?: appContext ?: CloudStreamApp.context)
            ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context? = null): FlixtendedSettings {
        val raw = getPrefs(context)?.getString(KEY_SETTINGS_JSON, null) ?: run {
            val ctx = context ?: appContext ?: CloudStreamApp.context ?: return FlixtendedSettings()
            val legacyUrl = ctx.getKey("flixtended_scraper_url", String::class.java)
            val legacyPoster = ctx.getKey("flixtended_poster_base", String::class.java)?.substringAfterLast('/')
            val migrated = FlixtendedSettings(
                customScraperUrl = normalizeScraperUrl(legacyUrl.orEmpty()) ?: DEFAULT_SCRAPER_URL,
                posterQuality = legacyPoster?.takeIf { it in listOf("w342", "w500", "w780", "original") } ?: "w500"
            )
            save(migrated, ctx)
            return migrated
        }
        return fromJson(raw) ?: FlixtendedSettings()
    }

    fun save(settings: FlixtendedSettings, context: Context? = null) {
        getPrefs(context)?.edit()?.putString(KEY_SETTINGS_JSON, toJson(settings))?.apply()
    }

    fun toJson(s: FlixtendedSettings): String {
        val obj = JSONObject()
        obj.put("disabledProviders", JSONArray(s.disabledProviders.toList()))
        obj.put("hideCam", s.hideCam)
        obj.put("minResolution", s.minResolution)
        obj.put("maxResolution", s.maxResolution)
        obj.put("maxFileSizeGb", s.maxFileSizeGb)
        obj.put("preferredLanguage", s.preferredLanguage)
        obj.put("hideOtherLanguages", s.hideOtherLanguages)
        obj.put("linksPerSource", s.linksPerSource)
        obj.put("hideDolbyVision", s.hideDolbyVision)
        obj.put("hideAv1", s.hideAv1)
        obj.put("hide10Bit", s.hide10Bit)
        obj.put("detectUnknownHlsQuality", s.detectUnknownHlsQuality)
        obj.put("appearancePreset", s.appearancePreset)
        obj.put("appearanceFormat", s.appearanceFormat)
        obj.put("customFormatTemplate", s.customFormatTemplate)
        obj.put("hideLiveTvSections", s.hideLiveTvSections)
        obj.put("enableTmdbEnrichment", s.enableTmdbEnrichment)
        obj.put("posterQuality", s.posterQuality)
        obj.put("customScraperUrl", s.customScraperUrl)
        obj.put("pauseFailingProviders", s.pauseFailingProviders)
        obj.put("providersAtOnce", s.providersAtOnce)
        obj.put("perProviderTimeoutSec", s.perProviderTimeoutSec)
        obj.put("strugglingTimeoutSec", s.strugglingTimeoutSec)

        val hsArr = JSONArray()
        s.homeSections.forEach { item ->
            hsArr.put(JSONObject().apply {
                put("title", item.title)
                put("enabled", item.enabled)
            })
        }
        obj.put("homeSections", hsArr)
        return obj.toString(2)
    }

    fun fromJson(raw: String): FlixtendedSettings? {
        return try {
            val obj = JSONObject(raw)
            val disabled = mutableSetOf<String>()
            obj.optJSONArray("disabledProviders")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i, "").trim()
                    if (v.isNotEmpty()) disabled.add(v)
                }
            }

            val savedSections = mutableListOf<FlixtendedHomeSection>()
            val seenTitles = mutableSetOf<String>()
            obj.optJSONArray("homeSections")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val t = item.optString("title", "").trim()
                    if (t.isNotEmpty() && seenTitles.add(t)) {
                        savedSections.add(FlixtendedHomeSection(t, item.optBoolean("enabled", true)))
                    }
                }
            }
            for (defTitle in FlixtendedRegistry.defaultHomeSectionTitles) {
                if (seenTitles.add(defTitle)) {
                    savedSections.add(FlixtendedHomeSection(defTitle, true))
                }
            }

            FlixtendedSettings(
                disabledProviders = disabled,
                hideCam = obj.optBoolean("hideCam", false),
                minResolution = obj.optString("minResolution", "Any"),
                maxResolution = obj.optString("maxResolution", "Any"),
                maxFileSizeGb = obj.optInt("maxFileSizeGb", 0).coerceIn(0, 1000),
                preferredLanguage = obj.optString("preferredLanguage", "None"),
                hideOtherLanguages = obj.optBoolean("hideOtherLanguages", false),
                linksPerSource = obj.optInt("linksPerSource", 0).coerceIn(0, 100),
                hideDolbyVision = obj.optBoolean("hideDolbyVision", false),
                hideAv1 = obj.optBoolean("hideAv1", false),
                hide10Bit = obj.optBoolean("hide10Bit", false),
                detectUnknownHlsQuality = obj.optBoolean("detectUnknownHlsQuality", true),
                appearancePreset = obj.optString("appearancePreset", "Original"),
                appearanceFormat = obj.optString("appearanceFormat", "Classic"),
                customFormatTemplate = obj.optString("customFormatTemplate", "{source} [{lang}] {quality}"),
                hideLiveTvSections = obj.optBoolean("hideLiveTvSections", false),
                enableTmdbEnrichment = obj.optBoolean("enableTmdbEnrichment", true),
                posterQuality = obj.optString("posterQuality", "w500"),
                customScraperUrl = normalizeScraperUrl(obj.optString("customScraperUrl", DEFAULT_SCRAPER_URL)) ?: return null,
                homeSections = if (savedSections.isEmpty()) FlixtendedRegistry.defaultHomeSections() else savedSections,
                pauseFailingProviders = obj.optBoolean("pauseFailingProviders", true),
                providersAtOnce = obj.optInt("providersAtOnce", 12).coerceIn(1, 25),
                perProviderTimeoutSec = obj.optInt("perProviderTimeoutSec", 18).coerceIn(5, 45),
                strugglingTimeoutSec = obj.optInt("strugglingTimeoutSec", 8).coerceIn(3, 20)
            )
        } catch (_: Throwable) {
            null
        }
    }

    // --- Provider Insights & Recent Searches Persistence ---
    fun loadStats(context: Context? = null): MutableMap<String, FlixtendedProviderStat> {
        val raw = getPrefs(context)?.getString(KEY_STATS_JSON, null) ?: return mutableMapOf()
        val map = mutableMapOf<String, FlixtendedProviderStat>()
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val s = obj.optJSONObject(id) ?: continue
                map[id] = FlixtendedProviderStat(
                    id = id,
                    runs = s.optInt("runs", 0),
                    successes = s.optInt("successes", 0),
                    totalLinks = s.optInt("totalLinks", 0),
                    totalTimeMs = s.optLong("totalTimeMs", 0L),
                    consecutiveFailures = s.optInt("consecutiveFailures", 0),
                    lastTimeMs = s.optLong("lastTimeMs", 0L),
                    lastRunAtMs = s.optLong("lastRunAtMs", 0L)
                )
            }
        }
        return map
    }

    fun saveStats(stats: Map<String, FlixtendedProviderStat>, context: Context? = null) {
        val obj = JSONObject()
        stats.forEach { (id, s) ->
            obj.put(id, JSONObject().apply {
                put("runs", s.runs)
                put("successes", s.successes)
                put("totalLinks", s.totalLinks)
                put("totalTimeMs", s.totalTimeMs)
                put("consecutiveFailures", s.consecutiveFailures)
                put("lastTimeMs", s.lastTimeMs)
                put("lastRunAtMs", s.lastRunAtMs)
            })
        }
        getPrefs(context)?.edit()?.putString(KEY_STATS_JSON, obj.toString())?.apply()
    }

    @Synchronized
    fun recordProviderRun(providerId: String, linksFound: Int, elapsedMs: Long, context: Context? = null) {
        val stats = loadStats(context)
        val cur = stats.getOrPut(providerId) { FlixtendedProviderStat(providerId) }
        cur.runs += 1
        cur.lastRunAtMs = System.currentTimeMillis()
        cur.totalTimeMs += elapsedMs.coerceAtLeast(0L)
        cur.lastTimeMs = elapsedMs.coerceAtLeast(0L)
        if (linksFound > 0) {
            cur.successes += 1
            cur.totalLinks += linksFound
            cur.consecutiveFailures = 0
        } else {
            cur.consecutiveFailures += 1
        }
        saveStats(stats, context)
    }

    @Synchronized
    fun resumeProvider(id: String, context: Context) {
        val stats = loadStats(context)
        val item = stats[id] ?: return
        item.consecutiveFailures = 0
        saveStats(stats, context)
    }

    @Synchronized
    fun clearStats(context: Context? = null) {
        getPrefs(context)?.edit()?.remove(KEY_STATS_JSON)?.apply()
    }

    fun loadRecentSearches(context: Context? = null): MutableList<FlixtendedRecentSearch> {
        val raw = getPrefs(context)?.getString(KEY_RECENT_JSON, null) ?: return mutableListOf()
        val list = mutableListOf<FlixtendedRecentSearch>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val srcList = mutableListOf<String>()
                o.optJSONArray("sources")?.let { sArr ->
                    for (j in 0 until sArr.length()) {
                        val v = sArr.optString(j, "")
                        if (v.isNotBlank()) srcList.add(v)
                    }
                }
                list.add(
                    FlixtendedRecentSearch(
                        title = o.optString("title", "Unknown"),
                        mediaType = o.optString("mediaType", "movie"),
                        firstLinkMs = o.optLong("firstLinkMs", 0L),
                        totalLinks = o.optInt("totalLinks", 0),
                        sources = srcList,
                        timestampMs = o.optLong("timestampMs", 0L)
                    )
                )
            }
        }
        return list
    }

    @Synchronized
    fun recordRecentSearch(entry: FlixtendedRecentSearch, context: Context? = null) {
        val list = loadRecentSearches(context)
        list.add(0, entry)
        val trimmed = list.take(20)
        val arr = JSONArray()
        trimmed.forEach { item ->
            arr.put(JSONObject().apply {
                put("title", item.title)
                put("mediaType", item.mediaType)
                put("firstLinkMs", item.firstLinkMs)
                put("totalLinks", item.totalLinks)
                put("sources", JSONArray(item.sources))
                put("timestampMs", item.timestampMs)
            })
        }
        getPrefs(context)?.edit()?.putString(KEY_RECENT_JSON, arr.toString())?.apply()
    }

    @Synchronized
    fun clearRecentSearches(context: Context? = null) {
        getPrefs(context)?.edit()?.remove(KEY_RECENT_JSON)?.apply()
    }

    fun getAverageFirstLinkMs(context: Context? = null): Long {
        val recent = loadRecentSearches(context).filter { it.firstLinkMs > 0L }
        if (recent.isEmpty()) return 0L
        return recent.map { it.firstLinkMs }.average().toLong()
    }

    // --- Runtime Helpers for FlixtendedProvider.kt ---
    fun isProviderEnabled(providerId: String, settings: FlixtendedSettings = load()): Boolean {
        if (settings.disabledProviders.contains(providerId)) return false
        if (settings.pauseFailingProviders) {
            val stat = loadStats()[providerId]
            if (stat != null && stat.consecutiveFailures >= 5 &&
                System.currentTimeMillis() - stat.lastRunAtMs in 0 until 5 * 60_000L
            ) return false
        }
        return true
    }

    fun getProviderTimeoutMs(providerId: String, settings: FlixtendedSettings = load()): Long {
        val stat = loadStats()[providerId]
        val isStruggling = settings.pauseFailingProviders && stat != null && stat.consecutiveFailures >= 2
        val sec = if (isStruggling) minOf(settings.strugglingTimeoutSec, settings.perProviderTimeoutSec) else settings.perProviderTimeoutSec
        return sec.coerceAtLeast(3) * 1000L
    }

    fun isHomeSectionEnabled(sectionTitle: String, settings: FlixtendedSettings = load()): Boolean {
        if (settings.hideLiveTvSections && sectionTitle.startsWith("Live TV", ignoreCase = true)) {
            return false
        }
        return settings.homeSections.firstOrNull { it.title.equals(sectionTitle, ignoreCase = true) }?.enabled ?: true
    }

    fun normalizeScraperUrl(raw: String): String? {
        val value = raw.trim().ifBlank { DEFAULT_SCRAPER_URL }.trimEnd('/')
        return try {
            val uri = URI(value)
            value.takeIf {
                uri.scheme?.lowercase(Locale.ROOT) in listOf("http", "https") &&
                    !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
                    uri.rawQuery == null && uri.rawFragment == null
            }
        } catch (_: Exception) { null }
    }

    fun getScraperBaseUrl(settings: FlixtendedSettings = load()): String =
        normalizeScraperUrl(settings.customScraperUrl) ?: DEFAULT_SCRAPER_URL

    fun getPosterBaseUrl(settings: FlixtendedSettings = load()): String {
        val size = settings.posterQuality.takeIf { it in listOf("w342", "w500", "w780", "original") } ?: "w500"
        return "https://image.tmdb.org/t/p/$size"
    }

    fun resolutionToInt(label: String): Int = when (label.lowercase(Locale.ROOT)) {
        "2160p", "4k" -> 2160
        "1080p" -> 1080
        "720p" -> 720
        "480p" -> 480
        "360p" -> 360
        else -> 0
    }

    fun shouldEmitLink(
        streamName: String,
        url: String,
        quality: Int,
        settings: FlixtendedSettings = load()
    ): Boolean {
        val mediaPath = runCatching { URI(url).path.orEmpty() }.getOrDefault("")
        val combined = "$streamName ${mediaPath.substringAfterLast('/').substringBeforeLast('.', "")}".replace('_', ' ')

        if (settings.hideCam && camRegex.containsMatchIn(combined)) return false
        if (settings.hideDolbyVision && dvRegex.containsMatchIn(combined)) return false
        if (settings.hideAv1 && av1Regex.containsMatchIn(combined)) return false
        if (settings.hide10Bit && tenBitRegex.containsMatchIn(combined)) return false

        val qVal = if (quality > 0 && quality != Qualities.Unknown.value) quality else {
            when {
                combined.contains("2160", true) || combined.contains("4k", true) -> 2160
                combined.contains("1080", true) -> 1080
                combined.contains("720", true) -> 720
                combined.contains("480", true) -> 480
                combined.contains("360", true) -> 360
                else -> 0
            }
        }

        val minRes = resolutionToInt(settings.minResolution)
        if (minRes > 0 && qVal > 0 && qVal < minRes) return false

        val maxRes = resolutionToInt(settings.maxResolution)
        if (maxRes > 0 && qVal > 0 && qVal > maxRes) return false

        if (settings.maxFileSizeGb > 0) {
            val match = fileSizeRegex.find(combined)
            if (match != null) {
                val num = match.groupValues[1].toDoubleOrNull() ?: 0.0
                val unit = match.groupValues[2].lowercase(Locale.ROOT)
                val sizeGb = if (unit == "mb") num / 1024.0 else num
                if (sizeGb > settings.maxFileSizeGb.toDouble()) return false
            }
        }

        if (settings.hideOtherLanguages && settings.preferredLanguage != "None") {
            val pref = settings.preferredLanguage.lowercase(Locale.ROOT)
            val tagKeywords = when (pref) {
                "hindi" -> listOf("[hi]", "hindi", "dual", "multi")
                "english" -> listOf("[en]", "english", "dual", "multi")
                "tamil" -> listOf("[ta]", "tamil", "multi")
                "telugu" -> listOf("[te]", "telugu", "multi")
                "malayalam" -> listOf("[ml]", "malayalam", "multi")
                "kannada" -> listOf("[kn]", "kannada", "multi")
                "korean" -> listOf("[ko]", "korean", "multi")
                "japanese" -> listOf("[ja]", "japanese", "multi")
                "multi" -> listOf("[multi]", "multi", "dual")
                else -> emptyList()
            }
            if (tagKeywords.isNotEmpty() && tagKeywords.none { combined.contains(it, ignoreCase = true) }) {
                return false
            }
        }

        return true
    }

    fun formatLinkName(
        sourceName: String,
        langTag: String,
        qualityLabel: String,
        extraTag: String = "",
        settings: FlixtendedSettings = load()
    ): String {
        val cleanLang = langTag.trim()
        val cleanQ = qualityLabel.trim()
        val extra = extraTag.trim()

        val formatted = when (settings.appearanceFormat) {
            "Emoji" -> buildString {
                append("🎬 $sourceName")
                if (cleanLang.isNotEmpty()) append(" | 🔊 $cleanLang")
                if (cleanQ.isNotEmpty()) append(" | 📺 $cleanQ")
                if (extra.isNotEmpty()) append(" | ⚡ $extra")
            }
            "Clean" -> listOf(sourceName, cleanLang, cleanQ, extra)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            "Brackets" -> buildString {
                append("[$sourceName]")
                if (cleanLang.isNotEmpty()) append(" [$cleanLang]")
                if (cleanQ.isNotEmpty()) append(" [$cleanQ]")
                if (extra.isNotEmpty()) append(" [$extra]")
            }
            "Compact" -> listOf(sourceName, cleanLang, cleanQ).filter { it.isNotBlank() }.joinToString(" · ")
            "Custom" -> settings.customFormatTemplate
                .replace("{source}", sourceName)
                .replace("{lang}", cleanLang)
                .replace("{quality}", cleanQ)
                .replace("{extra}", extra)
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
                .ifBlank { "$sourceName [$cleanLang] $cleanQ" }
            else -> buildString {
                append(sourceName)
                if (cleanLang.isNotEmpty()) append(" [$cleanLang]")
                if (cleanQ.isNotEmpty()) append(" $cleanQ")
                if (extra.isNotEmpty()) append(" $extra")
            }
        }

        return when (settings.appearancePreset) {
            "Phone" -> formatted.take(44)
            "TV" -> formatted.uppercase(Locale.ROOT)
            "Detailed" -> if (extra.isNotEmpty() && !formatted.contains(extra)) "$formatted ($extra)" else formatted
            else -> formatted
        }
    }

    fun resetAniVortexCredentials(context: Context? = null) {
        runCatching {
            val ctx = context ?: CloudStreamApp.context ?: return
            with(DataStore) {
                ctx.setKey("ANIVORTEX_INSTALL_ID", "")
                ctx.setKey("ANIVORTEX_KEY_ID", "")
                ctx.setKey("ANIVORTEX_PRIVATE_KEY", "")
                ctx.setKey("ANIVORTEX_USE_KEYSTORE", false)
            }
        }
    }
}

// =========================================================================
// 3. StreamPlay-Style Dark Multi-Screen Settings Dialog (Pure android.app.Dialog)
//    Zero androidx.* / XML dependencies — compiles cleanly in any .cs3 module
// =========================================================================
class FlixtendedSettingsDialog(
    private val hostContext: Context,
    private val provider: FlixtendedProvider
) : Dialog(hostContext, android.R.style.Theme_Material_NoActionBar) {

    private lateinit var settings: FlixtendedSettings
    private lateinit var rootContainer: FrameLayout
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var currentInsightTab = "Best"
    private var isSubScreen = false
    private var backAction: () -> Unit = { closeWithChanges() }
    private var originalJson = ""
    private var commitEdits: (() -> Boolean)? = null
    private var activeScroll: ScrollView? = null
    private var activeTitle = ""
    private val scrollPositions = mutableMapOf<String, Int>()
    private val testJobs = mutableMapOf<String, Job>()
    private val testPermits = Semaphore(4)

    // Dark Material-3 Palette
    private val bgDark = Color.parseColor("#0E111A")
    private val cardDark = Color.parseColor("#191E2C")
    private val nestedCardDark = Color.parseColor("#232B3D")
    private val accentPurple = Color.parseColor("#A496FF")
    private val accentSoftBg = Color.parseColor("#252342")
    private val textPrimary = Color.WHITE
    private val textSecondary = Color.parseColor("#B1BACD")
    private val greenText = Color.parseColor("#4ADE80")
    private val greenBg = Color.parseColor("#143322")
    private val redText = Color.parseColor("#F87171")
    private val redBg = Color.parseColor("#3B1619")
    private val orangeBg = Color.parseColor("#D97706")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        FlixtendedSettingsStore.initialize(hostContext)
        settings = FlixtendedSettingsStore.load(hostContext)
        originalJson = FlixtendedSettingsStore.toJson(settings)
        savedInstanceState?.getString("flixtended_draft")?.let { draft ->
            FlixtendedSettingsStore.fromJson(draft)?.let { settings = it }
        }

        rootContainer = FrameLayout(hostContext).apply {
            setBackgroundColor(bgDark)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        try {
            rootContainer.fitsSystemWindows = true
        } catch (_: NoSuchMethodError) {
            // CloudStream Desktop handles window insets in its host window.
        }
        setContentView(rootContainer)
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window?.statusBarColor = bgDark
        window?.navigationBarColor = bgDark
        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setOnDismissListener { uiScope.cancel() }
        showMainScreen()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        backAction()
    }

    override fun onSaveInstanceState(): Bundle {
        return super.onSaveInstanceState().apply {
            commitEdits?.invoke()
            putString("flixtended_draft", FlixtendedSettingsStore.toJson(settings))
        }
    }

    private fun saveAndClose() {
        if (commitEdits?.invoke() == false) return
        val min = FlixtendedSettingsStore.resolutionToInt(settings.minResolution)
        val max = FlixtendedSettingsStore.resolutionToInt(settings.maxResolution)
        if (min > 0 && max > 0 && min > max) {
            Toast.makeText(hostContext, "Lowest resolution must not exceed highest resolution", Toast.LENGTH_LONG).show()
            showLinkFiltersScreen()
            return
        }
        FlixtendedSettingsStore.save(settings, hostContext)
        Toast.makeText(hostContext, "Settings saved. Reload Home to update its rows.", Toast.LENGTH_SHORT).show()
        dismiss()
    }

    private fun closeWithChanges() {
        val inputValid = commitEdits?.invoke() != false
        if (inputValid && FlixtendedSettingsStore.toJson(settings) == originalJson) {
            dismiss()
            return
        }
        AlertDialog.Builder(this@FlixtendedSettingsDialog.context)
            .setTitle("Save your changes?")
            .setMessage("Your updated preferences have not been saved yet.")
            .setPositiveButton("Save") { _, _ -> saveAndClose() }
            .setNegativeButton("Discard") { _, _ -> dismiss() }
            .setNeutralButton("Keep editing", null)
            .show()
    }

    private fun interactiveBackground(color: Int, radius: Int = 16) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), roundedBg(accentSoftBg, radius, accentPurple))
        addState(intArrayOf(android.R.attr.state_focused), roundedBg(accentSoftBg, radius, accentPurple))
        addState(intArrayOf(), roundedBg(color, radius, Color.parseColor("#30384C")))
    }

    private fun prepareControls(view: View) {
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) prepareControls(view.getChildAt(i))
        }
        if (view.isClickable) {
            view.minimumHeight = dp(48)
            view.minimumWidth = dp(48)
            view.isFocusable = true
            if (view is TextView && view !is EditText && view !is CheckBox && view !is Switch) {
                if (view.background == null) view.background = interactiveBackground(cardDark)
                view.gravity = Gravity.CENTER
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * hostContext.resources.displayMetrics.density).roundToInt()

    private fun roundedBg(
        color: Int,
        radiusDp: Int = 16,
        strokeColor: Int? = null
    ): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

    // ---------------------------------------------------------------------
    // Shared Screen Scaffold
    // ---------------------------------------------------------------------
    private fun renderScreen(
        title: String,
        showBack: Boolean,
        onBack: () -> Unit = { showMainScreen() },
        builder: LinearLayout.() -> Unit
    ) {
        if (commitEdits?.invoke() == false) return
        commitEdits = null
        activeScroll?.let { scrollPositions[activeTitle] = it.scrollY }
        testJobs.values.forEach { it.cancel() }
        testJobs.clear()
        activeTitle = title
        isSubScreen = showBack
        backAction = if (showBack) onBack else ({ closeWithChanges() })
        val ctx = hostContext
        val wrapper = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgDark)
            setPadding(dp(20), dp(8), dp(20), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                minOf(hostContext.resources.displayMetrics.widthPixels, dp(720)),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL
            )
        }
        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(16))
        }
        topBar.addView(createPillButton(if (showBack) "‹" else "×", nestedCardDark, textPrimary) {
            backAction()
        }.apply {
            textSize = 24f
            contentDescription = if (showBack) "Back" else "Close settings"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { rightMargin = dp(14) }
        })
        topBar.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(ctx).apply {
                text = if (showBack) "FLIXTENDED" else "MAKE IT YOURS"
                textSize = 10f
                letterSpacing = 0.12f
                setTextColor(accentPurple)
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(ctx).apply {
                text = if (showBack) title else "Flixtended"
                textSize = 23f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary)
            })
        })
        wrapper.addView(topBar)
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(20))
            builder()
        }
        scroll.addView(content)
        wrapper.addView(scroll)
        wrapper.addView(createPillButton("Save changes", accentPurple, bgDark) { saveAndClose() }.apply {
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply {
                topMargin = dp(12)
            }
        })
        prepareControls(wrapper)
        rootContainer.removeAllViews()
        rootContainer.addView(wrapper)
        activeScroll = scroll
        val position = scrollPositions[title] ?: 0
        scroll.post { scroll.scrollTo(0, position) }
    }

    // ---------------------------------------------------------------------
    // Screen 1: Main Dashboard
    // ---------------------------------------------------------------------
    private fun showMainScreen() {
        renderScreen("Flixtended Settings", showBack = false) {
            val total = FlixtendedRegistry.allProviders.size
            val enabled = total - settings.disabledProviders.count { id ->
                FlixtendedRegistry.allProviders.any { it.id == id }
            }
            val avgMs = FlixtendedSettingsStore.getAverageFirstLinkMs(hostContext)
            val avgLabel = if (avgMs > 0L) String.format(Locale.US, "%.1fs avg to first link", avgMs / 1000.0)
            else "Play any title to measure speed"

            // Top Summary Card
            addView(createCard(bgColor = cardDark) {
                val row = LinearLayout(hostContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(TextView(hostContext).apply {
                    text = "$enabled/$total providers on"
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#C4B5FD"))
                    background = roundedBg(accentSoftBg, 16)
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                })
                row.addView(View(hostContext).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(8), 1)
                })
                row.addView(TextView(hostContext).apply {
                    text = if (settings.pauseFailingProviders) "Smart Load ON" else "Smart Load OFF"
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(if (settings.pauseFailingProviders) greenText else textSecondary)
                    background = roundedBg(if (settings.pauseFailingProviders) greenBg else nestedCardDark, 16)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                })
                addView(row)

                addView(TextView(hostContext).apply {
                    text = avgLabel
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textPrimary)
                    setPadding(0, dp(10), 0, dp(2))
                })
                addView(TextView(hostContext).apply {
                    text = "Tap any section below to customize links, posters, home rows & speed."
                    textSize = 12f
                    setTextColor(textSecondary)
                })
            })

            addSectionTitle("Connection")
            val last = SflixHealth.last
            addNavCard("☁", "Cloudflare & access", "Sflix · ${last.title} · Check connection") {
                SflixPanel(hostContext, provider).show {
                    if (isShowing) showMainScreen()
                }
            }
            addSectionTitle("Links")
            addNavCard("⚡", "Servers", "$enabled of $total enabled · Test connections") {
                showProvidersScreen()
            }
            val filterSummary = buildList {
                if (settings.hideCam) add("No CAM")
                if (settings.minResolution != "Any") add("Min ${settings.minResolution}")
                if (settings.maxFileSizeGb > 0) add("≤${settings.maxFileSizeGb}GB")
                if (settings.preferredLanguage != "None") add(settings.preferredLanguage)
            }.joinToString(" · ").ifBlank { "No active filters" }
            addNavCard("🎛️", "Link Filters", filterSummary) {
                showLinkFiltersScreen()
            }
            addNavCard("🎨", "Link Appearance", "${settings.appearanceFormat} · ${settings.appearancePreset} preset") {
                showLinkAppearanceScreen()
            }

            // Section: Content & Tools
            addSectionTitle("Content & Tools")
            addNavCard("🖼️", "Posters & Metadata", "TMDB ${settings.posterQuality} · Scraper URL") {
                showContentMetaScreen()
            }
            val enabledRows = settings.homeSections.count { it.enabled }
            addNavCard("🏠", "Home Sections", "$enabledRows/${settings.homeSections.size} rows enabled · Reorder") {
                showHomeSectionsScreen()
            }
            addNavCard("💾", "Backup & Restore", "Export or import Flixtended settings JSON") {
                showBackupRestoreScreen()
            }

            // Section: Smart Loading
            addSectionTitle("Smart Loading")
            addNavCard("🚀", "Speed", "${settings.providersAtOnce} parallel · ${settings.perProviderTimeoutSec}s timeout") {
                showSpeedScreen()
            }
            addNavCard("📊", "Provider Insights", "Best, fastest, most links & failing servers") {
                showInsightsScreen()
            }
            val recentCount = FlixtendedSettingsStore.loadRecentSearches(hostContext).size
            addNavCard("🕒", "Recent Link Searches", "$recentCount recent link fetches logged") {
                showRecentSearchesScreen()
            }
            addSectionTitle("Project links")
            addNavCard("GH", "HungrySturdy", "GitHub repository") {
                openSite("https://github.com/techmind09/hungrysturdy")
            }
            addNavCard("N", "Nuvio", "GitHub repository") {
                openSite("https://github.com/techmind09/nuvio-hungrysturdy")
            }
            addNavCard("S", "VegaMovies Stremio add-on", "Open add-on page") {
                openSite("https://stremio-addons.net/addons/hungrysturdy-vegamovies?preview=true")
            }
        }
    }

    // ---------------------------------------------------------------------
    // Screen 2: Provider Toggles + Live Ping Tester
    // ---------------------------------------------------------------------
    private fun openSite(url: String) {
        if (!url.startsWith("https://")) return
        try {
            hostContext.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            AlertDialog.Builder(hostContext).setTitle("Open in your browser").setMessage(url)
                .setPositiveButton("Copy link") { _, _ -> DonationManager.copyToClipboard(hostContext, "Link", url) }
                .setNegativeButton("Close", null).show()
        }
    }

    private fun showCommunity() {
        renderScreen("Support & projects", showBack = true) {
            val options = DonationManager.Options()
            val gold = Color.parseColor("#FFD992")
            fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(hostContext).apply {
                text = value
                textSize = size
                setTextColor(color)
                if (bold) setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(4), 0, dp(6))
            }
            addView(createCard {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.parseColor("#392C57"), Color.parseColor("#1B2037"))).apply {
                    cornerRadius = dp(22).toFloat()
                    setStroke(dp(1), Color.parseColor("#645281"))
                }
                addView(label("♥    HUNGRY STURDY     /     FLIXTENDED", 11f, gold, true))
                addView(label("Support the developer", 22f, textPrimary, true))
                addView(label("Donations are optional. Choose an amount or enter your own.", 14f, textSecondary))
                val amount = EditText(hostContext).apply {
                    hint = "Amount in INR"
                    inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                    setSingleLine(true)
                    setHintTextColor(textSecondary)
                    setTextColor(textPrimary)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = roundedBg(bgDark, 14)
                }
                val feedback = label("Check the payee and amount in your UPI app.", 12f, textSecondary)
                val pay = createPillButton("Continue to UPI", gold, bgDark) {
                    val value = DonationManager.amount(amount.text.toString())
                    if (value == null) {
                        feedback.text = "Enter a positive amount with up to two decimal places."
                    } else {
                        AlertDialog.Builder(hostContext).setTitle("Open your UPI app?")
                            .setMessage("₹${value.toPlainString()}  •  ${options.payeeName}\n${options.upiId}")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Open UPI") { _, _ ->
                                feedback.text = runCatching { DonationManager.launchUpi(hostContext, options, value) }
                                    .getOrDefault("UPI app unavailable. Copy the ID to use another device.")
                            }.show()
                    }
                }
                val presets = LinearLayout(hostContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8), 0, dp(10))
                }
                options.presets.forEach { value ->
                    presets.addView(createPillButton("₹$value", nestedCardDark, gold) {
                        amount.setText(value.toString())
                    }.apply { setPadding(dp(2), dp(6), dp(2), dp(6)) },
                        LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
                }
                addView(presets)
                addView(amount)
                addView(label("${options.payeeName}  ·  ${options.upiId}", 13f, gold, true).apply {
                    setPadding(0, dp(14), 0, dp(10))
                })
                addView(pay)
                addView(feedback)
                addView(createPillButton("Copy UPI ID", nestedCardDark, textPrimary) {
                    feedback.text = if (DonationManager.copyToClipboard(hostContext, "UPI ID", options.upiId))
                        "UPI ID copied." else "Use the ID shown above."
                })
            })
            addSectionTitle("Projects on GitHub")
            addNavCard("GH", "HungrySturdy", "techmind09/hungrysturdy  ↗") {
                openSite("https://github.com/techmind09/hungrysturdy")
            }
            addNavCard("N", "Nuvio", "techmind09/nuvio-hungrysturdy  ↗") {
                openSite("https://github.com/techmind09/nuvio-hungrysturdy")
            }
            addNavCard("↗", "Telegram", "Join the community") {
                openSite(DonationManager.TELEGRAM_URL)
            }
        }
    }

    private fun showProvidersScreen() {
        renderScreen("Servers", showBack = true) {
            val statusViews = mutableMapOf<String, TextView>()
            val count = TextView(hostContext).apply {
                setTextColor(textPrimary)
                setTypeface(null, Typeface.BOLD)
                textSize = 16f
                setPadding(dp(4), 0, 0, dp(10))
            }
            fun updateCount() {
                val all = FlixtendedRegistry.allProviders
                val enabled = all.count { it.id !in settings.disabledProviders }
                count.text = "$enabled / ${all.size} servers enabled"
            }
            updateCount()
            addView(count)

            val actionBar = LinearLayout(hostContext).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            actionBar.addView(createPillButton("Enable All", nestedCardDark, textPrimary) {
                settings.disabledProviders.clear()
                showProvidersScreen()
            })
            actionBar.addView(View(hostContext).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
            actionBar.addView(createPillButton("Disable All", nestedCardDark, textSecondary) {
                FlixtendedRegistry.allProviders.forEach { settings.disabledProviders.add(it.id) }
                showProvidersScreen()
            })
            actionBar.addView(View(hostContext).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
            actionBar.addView(createPillButton("Test enabled", accentPurple, textPrimary) {
                if (FlixtendedRegistry.allProviders.all { it.id in settings.disabledProviders }) {
                    Toast.makeText(hostContext, "Choose a server to test.", Toast.LENGTH_SHORT).show()
                }
                FlixtendedRegistry.allProviders.filterNot { it.id in settings.disabledProviders }.forEach { prov ->
                    statusViews[prov.id]?.let { badge -> runProviderTest(prov, badge) }
                }
            })
            addView(HorizontalScrollView(hostContext).apply {
                isHorizontalScrollBarEnabled = false
                addView(actionBar)
            })

            addView(TextView(hostContext).apply {
                text = "Tests check the server connection. Tap a verification message to open the site, then test again."
                textSize = 12f
                setTextColor(textSecondary)
                setPadding(dp(4), dp(2), dp(4), dp(14))
            })
            FlixtendedRegistry.allProviders.forEach { provider ->
                addView(createCard(horizontal = true) {
                    val cb = CheckBox(hostContext).apply {
                        isChecked = !settings.disabledProviders.contains(provider.id)
                        buttonTintList = ColorStateList.valueOf(accentPurple)
                        setOnCheckedChangeListener { _, checked ->
                            if (checked) settings.disabledProviders.remove(provider.id)
                            else settings.disabledProviders.add(provider.id)
                            updateCount()
                            if (!checked) {
                                testJobs.remove(provider.id)?.cancel()
                                statusViews[provider.id]?.visibility = View.GONE
                            }
                        }
                    }

                    val infoCol = LinearLayout(hostContext).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        setPadding(dp(8), 0, dp(8), 0)
                    }

                    infoCol.addView(TextView(hostContext).apply {
                        text = provider.displayName
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(textPrimary)
                    })
                    infoCol.addView(TextView(hostContext).apply {
                        text = provider.subtitle
                        textSize = 12f
                        setTextColor(textSecondary)
                    })

                    val statusBadge = TextView(hostContext).apply {
                        textSize = 10f
                        setTypeface(null, Typeface.BOLD)
                        visibility = View.GONE
                        setPadding(dp(8), dp(2), dp(8), dp(2))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(4) }
                    }
                    statusViews[provider.id] = statusBadge
                    infoCol.addView(statusBadge)
                    if (provider.id !in settings.disabledProviders &&
                        !FlixtendedSettingsStore.isProviderEnabled(provider.id, settings)) {
                        infoCol.addView(createPillButton("Paused · Resume now", nestedCardDark, accentPurple) {
                            FlixtendedSettingsStore.resumeProvider(provider.id, hostContext)
                            showProvidersScreen()
                        })
                    }

                    val testBtn = TextView(hostContext).apply {
                        text = "TEST"
                        textSize = 12f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(greenText)
                        background = roundedBg(nestedCardDark, 12, Color.parseColor("#2E3A35"))
                        setPadding(dp(12), dp(6), dp(12), dp(6))
                        setOnClickListener { runProviderTest(provider, statusBadge) }
                    }

                    cb.contentDescription = "Enable ${provider.displayName}"
                    infoCol.setOnClickListener { cb.isChecked = !cb.isChecked }
                    testBtn.contentDescription = "Test ${provider.displayName} endpoint"
                    testBtn.background = interactiveBackground(nestedCardDark, 12)
                    addView(cb)
                    addView(infoCol)
                    addView(testBtn)
                })
            }
        }
    }

    private fun runProviderTest(provider: FlixtendedProviderInfo, badge: TextView) {
        testJobs.remove(provider.id)?.cancel()
        badge.visibility = View.VISIBLE
        badge.setOnClickListener(null)
        badge.isClickable = false
        badge.isFocusable = false
        badge.text = "Queued…"
        badge.setTextColor(textSecondary)
        badge.background = roundedBg(nestedCardDark, 10)
        val targetUrl = if (provider.id == "scraper") {
            val base = FlixtendedSettingsStore.getScraperBaseUrl(settings).trimEnd('/')
            if (base.endsWith("/api/v2")) "$base/providers" else "$base/api/v2/providers"
        } else provider.testUrl
        testJobs[provider.id] = uiScope.launch {
            testPermits.withPermit {
                badge.text = "Testing…"
                val start = SystemClock.elapsedRealtime()
                if (provider.id == "sflix_api") {
                    val result = withContext(Dispatchers.IO) {
                        withTimeoutOrNull(12_000L) { this@FlixtendedSettingsDialog.provider.checkSite() }
                            ?: SflixStatus("Timed out", "Retry later.")
                    }
                    if (!isShowing) return@withPermit
                    badge.text = if (result.challenge) "Verify on Sflix  ↗" else result.title
                    if (result.challenge) {
                        badge.isFocusable = true
                        badge.minimumHeight = dp(48)
                        badge.setOnClickListener {
                            SflixPanel(hostContext, this@FlixtendedSettingsDialog.provider).show {
                                if (isShowing) runProviderTest(provider, badge)
                            }
                        }
                    }
                    badge.setTextColor(if (result.ok) greenText else textSecondary)
                    badge.background = roundedBg(if (result.ok) greenBg else nestedCardDark, 10)
                    SflixHealth.record(result.copy(page = SflixHealth.last.page))
                    return@withPermit
                }
                val reply = withContext(Dispatchers.IO) {
                    withTimeoutOrNull(8_000L) {
                        try {
                            val response = app.get(targetUrl, timeout = 7)
                            val html = response.headers["Content-Type"].orEmpty().contains("text/html", true)
                            SflixReply(response.code, if (html) response.text.take(20000) else "",
                                response.headers["cf-mitigated"], response.headers["Retry-After"])
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
                if (!isShowing) return@withPermit
                val code = reply?.code ?: -1
                val issue = reply?.problem(targetUrl)
                if (issue?.challenge == true) {
                    val host = runCatching { URI(targetUrl).host }.getOrNull()
                    badge.text = "Cloudflare · Verify  ↗"
                    badge.setTextColor(Color.parseColor("#FFD992"))
                    if (host != null) {
                        badge.isFocusable = true
                        badge.minimumHeight = dp(48)
                        badge.setOnClickListener { openSite("https://$host/") }
                    }
                    return@withPermit
                }
                val elapsed = SystemClock.elapsedRealtime() - start
                val reachable = code in 200..399
                badge.text = when {
                    reachable -> "Reachable · ${elapsed}ms"
                    code == 401 || code == 403 -> "Restricted · HTTP $code"
                    code == 429 -> "Rate limited · ${issue?.detail.orEmpty()}"
                    code < 0 -> "No response · Retry"
                    else -> "HTTP $code · Retry"
                }
                badge.setTextColor(if (reachable) greenText else textSecondary)
                badge.background = roundedBg(if (reachable) greenBg else nestedCardDark, 10)
            }
        }
    }

    // ---------------------------------------------------------------------
    // Screen 3: Link Filters
    // ---------------------------------------------------------------------
    private fun showLinkFiltersScreen() {
        renderScreen("Link Filters", showBack = true) {
            addSectionTitle("Quality & Size")
            addSwitchCard(
                "Hide CAM and screener copies",
                "Filters out CAM, TS, TC, HDTS, SCR, Workprint",
                settings.hideCam
            ) { settings = settings.copy(hideCam = it) }

            val resOptions = listOf("Any", "360p", "480p", "720p", "1080p", "2160p")
            addPickerCard("Lowest resolution", settings.minResolution, resOptions) {
                settings = settings.copy(minResolution = it)
                showLinkFiltersScreen()
            }
            addPickerCard("Highest resolution", settings.maxResolution, resOptions) {
                settings = settings.copy(maxResolution = it)
                showLinkFiltersScreen()
            }

            val sizeLabels = listOf("No limit", "Up to 2 GB", "Up to 4 GB", "Up to 8 GB", "Up to 15 GB", "Up to 30 GB")
            val sizeValues = listOf(0, 2, 4, 8, 15, 30)
            val curSizeLabel = sizeLabels.getOrElse(sizeValues.indexOf(settings.maxFileSizeGb)) { "No limit" }
            addPickerCard("Largest file size", curSizeLabel, sizeLabels) { selected ->
                val idx = sizeLabels.indexOf(selected).coerceAtLeast(0)
                settings = settings.copy(maxFileSizeGb = sizeValues[idx])
                showLinkFiltersScreen()
            }

            addSectionTitle("Language & Source Limits")
            val langs = listOf("None", "Hindi", "English", "Tamil", "Telugu", "Malayalam", "Kannada", "Korean", "Japanese", "Multi")
            addPickerCard("Preferred language", settings.preferredLanguage, langs) {
                settings = settings.copy(preferredLanguage = it)
                showLinkFiltersScreen()
            }
            addSwitchCard(
                "Hide other languages",
                "Only keep streams matching preferred language or Multi/Dual",
                settings.hideOtherLanguages
            ) { settings = settings.copy(hideOtherLanguages = it) }

            val limitLabels = listOf("All links", "First 2", "First 3", "First 5", "First 10")
            val limitValues = listOf(0, 2, 3, 5, 10)
            val curLimitLabel = limitLabels.getOrElse(limitValues.indexOf(settings.linksPerSource)) { "All links" }
            addPickerCard("Links per source", curLimitLabel, limitLabels) { selected ->
                val idx = limitLabels.indexOf(selected).coerceAtLeast(0)
                settings = settings.copy(linksPerSource = limitValues[idx])
                showLinkFiltersScreen()
            }

            addSectionTitle("Device Compatibility")
            addSwitchCard("Hide Dolby Vision", "Avoid purple/green tint on unsupported displays", settings.hideDolbyVision) {
                settings = settings.copy(hideDolbyVision = it)
            }
            addSwitchCard("Hide AV1", "Older devices may stutter on AV1 streams", settings.hideAv1) {
                settings = settings.copy(hideAv1 = it)
            }
            addSwitchCard("Hide 10bit and 12bit", "Includes Hi10P encodes", settings.hide10Bit) {
                settings = settings.copy(hide10Bit = it)
            }

            addView(TextView(hostContext).apply {
                text = "Reset filters"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary)
                gravity = Gravity.CENTER
                background = roundedBg(accentPurple, 14)
                setPadding(dp(16), dp(13), dp(16), dp(13))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
                setOnClickListener {
                    settings = settings.copy(
                        hideCam = false,
                        minResolution = "Any",
                        maxResolution = "Any",
                        maxFileSizeGb = 0,
                        preferredLanguage = "None",
                        hideOtherLanguages = false,
                        linksPerSource = 0,
                        hideDolbyVision = false,
                        hideAv1 = false,
                        hide10Bit = false,
                        detectUnknownHlsQuality = true
                    )
                    Toast.makeText(hostContext, "Filters reset", Toast.LENGTH_SHORT).show()
                    showLinkFiltersScreen()
                }
            })
        }
    }

    // ---------------------------------------------------------------------
    // Screen 4: Link Appearance (Live 3-Link Preview)
    // ---------------------------------------------------------------------
    private fun showLinkAppearanceScreen() {
        renderScreen("Link Appearance", showBack = true) {
            val sample1 = TextView(hostContext).apply { textSize = 13f; setTextColor(textPrimary); setPadding(0, dp(4), 0, dp(4)) }
            val sample2 = TextView(hostContext).apply { textSize = 13f; setTextColor(textPrimary); setPadding(0, dp(4), 0, dp(4)) }
            val sample3 = TextView(hostContext).apply { textSize = 13f; setTextColor(textPrimary); setPadding(0, dp(4), 0, dp(4)) }

            fun refreshPreview() {
                sample1.text = "• " + FlixtendedSettingsStore.formatLinkName("Flixtended", "HI", "1080p", "HEVC 2.1GB", settings)
                sample2.text = "• " + FlixtendedSettingsStore.formatLinkName("Hampi", "MULTI", "1080p", "HLS", settings)
                sample3.text = "• " + FlixtendedSettingsStore.formatLinkName("RK", "EN", "720p", "MP4", settings)
            }
            refreshPreview()

            addSectionTitle("Live Preview")
            addView(createCard(bgColor = nestedCardDark) {
                addView(sample1)
                addView(sample2)
                addView(sample3)
            })

            addSectionTitle("Preset")
            val presets = listOf(
                "Original" to "Balanced default Flixtended labels",
                "Detailed" to "Shows codec, container & file size tags",
                "Phone" to "Shortened clean single-line layout",
                "TV" to "High-contrast uppercase for Android TV"
            )
            presets.forEach { (preset, desc) ->
                val selected = settings.appearancePreset == preset
                addView(createCard(
                    horizontal = true,
                    bgColor = if (selected) accentSoftBg else cardDark,
                    strokeColor = if (selected) accentPurple else null
                ) {
                    setOnClickListener {
                        settings = settings.copy(appearancePreset = preset)
                        showLinkAppearanceScreen()
                    }
                    val col = LinearLayout(hostContext).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(hostContext).apply {
                        text = preset; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(textPrimary)
                    })
                    col.addView(TextView(hostContext).apply {
                        text = desc; textSize = 12f; setTextColor(textSecondary)
                    })
                    addView(col)
                    addView(TextView(hostContext).apply {
                        text = if (selected) "●" else "○"
                        textSize = 18f
                        setTextColor(if (selected) accentPurple else textSecondary)
                    })
                })
            }

            addSectionTitle("Format Style")
            val formats = listOf("Classic", "Emoji", "Clean", "Brackets", "Compact", "Custom")
            formats.forEach { fmt ->
                val selected = settings.appearanceFormat == fmt
                addView(createCard(
                    horizontal = true,
                    bgColor = if (selected) accentSoftBg else cardDark,
                    strokeColor = if (selected) accentPurple else null
                ) {
                    setOnClickListener {
                        settings = settings.copy(appearanceFormat = fmt)
                        showLinkAppearanceScreen()
                    }
                    val previewSettings = settings.copy(appearanceFormat = fmt)
                    val col = LinearLayout(hostContext).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(hostContext).apply {
                        text = fmt; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(textPrimary)
                    })
                    col.addView(TextView(hostContext).apply {
                        text = FlixtendedSettingsStore.formatLinkName("Flixtended", "HI", "1080p", "HLS", previewSettings)
                        textSize = 12f
                        setTextColor(textSecondary)
                    })
                    addView(col)
                    addView(TextView(hostContext).apply {
                        text = if (selected) "●" else "○"
                        textSize = 18f
                        setTextColor(if (selected) accentPurple else textSecondary)
                    })
                })
            }

            if (settings.appearanceFormat == "Custom") {
                addView(createCard {
                    addView(TextView(hostContext).apply {
                        text = "Custom Template (Variables: {source}, {lang}, {quality}, {extra})"
                        textSize = 12f
                        setTextColor(textSecondary)
                        setPadding(0, 0, 0, dp(6))
                    })
                    val edit = EditText(hostContext).apply {
                        setText(settings.customFormatTemplate)
                        setTextColor(textPrimary)
                        setHintTextColor(textSecondary)
                        background = roundedBg(nestedCardDark, 10)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                    }
                    edit.addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                            settings = settings.copy(customFormatTemplate = s?.toString().orEmpty())
                            refreshPreview()
                        }
                        override fun afterTextChanged(s: Editable?) {}
                    })
                    addView(edit)
                    addView(createPillButton("Apply Template", accentPurple, textPrimary) {
                        settings = settings.copy(customFormatTemplate = edit.text.toString().trim())
                        refreshPreview()
                        Toast.makeText(hostContext, "Custom format applied", Toast.LENGTH_SHORT).show()
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(8) }
                    })
                })
            }
        }
    }

    // ---------------------------------------------------------------------
    // Screen 5: Posters, Metadata & Tools
    // ---------------------------------------------------------------------
    private fun showTmdbAccess() {
        val current = TmdbAccess.current()
        val panel = LinearLayout(hostContext).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgDark)
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        fun label(value: String, size: Float = 14f) = TextView(hostContext).apply {
            text = value
            textSize = size
            setTextColor(textPrimary)
            setPadding(0, dp(8), 0, dp(6))
            panel.addView(this)
        }
        label("TMDB access", 21f)
        label("The read token is used first. The API key works on its own or after a rejected token. Leave a field blank to keep its saved value.")
        fun field(title: String, saved: Boolean): EditText {
            label(title)
            return EditText(hostContext).apply {
                setSingleLine(true)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                isSaveEnabled = false
                hint = if (saved) "Saved on this device" else "Optional"
                setHintTextColor(textSecondary)
                setTextColor(textPrimary)
                background = roundedBg(nestedCardDark, 10)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                panel.addView(this)
            }
        }
        val token = field("API read access token", current.token.isNotEmpty())
        val key = field("API key", current.key.isNotEmpty())
        val status = label("Saved separately from settings backups.")
        val dialog = AlertDialog.Builder(hostContext)
            .setView(ScrollView(hostContext).apply { addView(panel) })
            .setNegativeButton("Close", null).create()
        fun save(value: TmdbAccess.Credentials) {
            if (!TmdbAccess.save(value)) {
                status.text = "Could not save on this device."
                return
            }
            dialog.dismiss()
            showContentMetaScreen()
        }
        panel.addView(createPillButton("Save on this device", accentPurple, bgDark) {
            val value = TmdbAccess.Credentials(
                key.text.toString().trim().ifEmpty { current.key },
                token.text.toString().trim().removePrefix("Bearer ").trim().ifEmpty { current.token }
            )
            if (!value.configured || !value.valid()) status.text = "Check the API key and read token format."
            else save(value)
        })
        var test: Job? = null
        if (current.configured) {
            panel.addView(createPillButton("Test saved access", nestedCardDark, textPrimary) {
                if (test?.isActive != true) {
                    status.text = "Checking TMDB…"
                    test = uiScope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            withTimeoutOrNull(12000L) {
                                try {
                                    val reply = provider.tmdbGet("https://api.themoviedb.org/3/configuration")
                                    reply.code == 200 && JSONObject(reply.text).has("images")
                                } catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) { false }
                            } == true
                        }
                        status.text = if (ok) "Connected to TMDB" else "Check your credentials and network."
                    }
                }
            })
            panel.addView(createPillButton("Remove saved access", redBg, redText) {
                AlertDialog.Builder(hostContext).setMessage("Remove the saved TMDB key and token on this device?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ -> save(TmdbAccess.Credentials()) }.show()
            })
        }
        dialog.setOnDismissListener { test?.cancel() }
        dialog.show()
    }

    private fun showContentMetaScreen() {
        renderScreen("Posters & Metadata", showBack = true) {
            addSectionTitle("Display & TMDB")
            val auth = TmdbAccess.current()
            val summary = when {
                auth.key.isNotEmpty() && auth.token.isNotEmpty() -> "Read token and API key saved"
                auth.token.isNotEmpty() -> "Read token saved"
                auth.key.isNotEmpty() -> "API key saved"
                else -> "Add a read token or an API key"
            }
            addNavCard("T", "TMDB access", summary) { showTmdbAccess() }
            addSwitchCard(
                "Hide Live TV sections on Home",
                "Hides Live TV · Indian and Live TV · International rows",
                settings.hideLiveTvSections
            ) { settings = settings.copy(hideLiveTvSections = it) }

            addSwitchCard(
                "Enriched TMDB metadata",
                "Fetch logos, cast, trailers & high-res backdrops",
                settings.enableTmdbEnrichment
            ) { settings = settings.copy(enableTmdbEnrichment = it) }

            addPickerCard(
                "TMDB Poster Quality",
                settings.posterQuality,
                listOf("w342", "w500", "w780", "original")
            ) {
                settings = settings.copy(posterQuality = it)
                showContentMetaScreen()
            }

            addSectionTitle("Endpoints & Auth")
            addView(createCard {
                addView(TextView(hostContext).apply {
                    text = "Scraper API Base URL"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textPrimary)
                })
                addView(TextView(hostContext).apply {
                    text = "Default: ${FlixtendedSettingsStore.DEFAULT_SCRAPER_URL}"
                    textSize = 12f
                    setTextColor(textSecondary)
                    setPadding(0, dp(2), 0, dp(8))
                })
                val input = EditText(hostContext).apply {
                    setText(settings.customScraperUrl)
                    setTextColor(textPrimary)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                    setSingleLine(true)
                    background = roundedBg(nestedCardDark, 10)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                addView(input)
                commitEdits = {
                    val url = FlixtendedSettingsStore.normalizeScraperUrl(input.text.toString())
                    if (url == null) {
                        input.error = "Enter an HTTP(S) base URL without query or fragment"
                        input.requestFocus()
                        false
                    } else {
                        settings = settings.copy(customScraperUrl = url)
                        true
                    }
                }
                addView(createPillButton("Use URL", accentPurple, textPrimary) {
                    if (commitEdits?.invoke() == true) {
                        Toast.makeText(hostContext, "URL ready. Save changes to apply.", Toast.LENGTH_SHORT).show()
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                })
            })

        }
    }

    // ---------------------------------------------------------------------
    // Screen 6: Home Sections
    // ---------------------------------------------------------------------
    private fun showHomeSectionsScreen() {
        renderScreen("Home Sections", showBack = true) {
            val bar = LinearLayout(hostContext).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            bar.addView(createPillButton("Enable All", nestedCardDark, textPrimary) {
                settings.homeSections.forEach { it.enabled = true }
                showHomeSectionsScreen()
            })
            bar.addView(View(hostContext).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
            bar.addView(createPillButton("Reset to Default", accentPurple, textPrimary) {
                settings = settings.copy(homeSections = FlixtendedRegistry.defaultHomeSections())
                Toast.makeText(hostContext, "Home sections reset", Toast.LENGTH_SHORT).show()
                showHomeSectionsScreen()
            })
            addView(HorizontalScrollView(hostContext).apply {
                isHorizontalScrollBarEnabled = false
                addView(bar)
            })

            settings.homeSections.forEachIndexed { idx, section ->
                addView(createCard(horizontal = true) {
                    addView(CheckBox(hostContext).apply {
                        isChecked = section.enabled
                        buttonTintList = ColorStateList.valueOf(accentPurple)
                        setOnCheckedChangeListener { _, checked -> section.enabled = checked }
                    })
                    addView(TextView(hostContext).apply {
                        text = section.title
                        textSize = 14f
                        setTextColor(textPrimary)
                        setPadding(dp(6), 0, dp(6), 0)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    addView(TextView(hostContext).apply {
                        text = "▲"
                        contentDescription = "Move ${section.title} up"
                        isEnabled = idx > 0
                        textSize = 15f
                        setTextColor(if (idx > 0) accentPurple else Color.parseColor("#3F3F52"))
                        setPadding(dp(10), dp(6), dp(10), dp(6))
                        setOnClickListener {
                            if (idx > 0) {
                                val moved = settings.homeSections.removeAt(idx)
                                settings.homeSections.add(idx - 1, moved)
                                showHomeSectionsScreen()
                            }
                        }
                    })
                    addView(TextView(hostContext).apply {
                        text = "▼"
                        contentDescription = "Move ${section.title} down"
                        isEnabled = idx < settings.homeSections.lastIndex
                        textSize = 15f
                        setTextColor(if (idx < settings.homeSections.lastIndex) accentPurple else Color.parseColor("#3F3F52"))
                        setPadding(dp(10), dp(6), dp(10), dp(6))
                        setOnClickListener {
                            if (idx < settings.homeSections.lastIndex) {
                                val moved = settings.homeSections.removeAt(idx)
                                settings.homeSections.add(idx + 1, moved)
                                showHomeSectionsScreen()
                            }
                        }
                    })
                })
            }
        }
    }

    // ---------------------------------------------------------------------
    // Screen 7: Backup & Restore (JSON Copy / Paste)
    // ---------------------------------------------------------------------
    private fun showBackupRestoreScreen() {
        renderScreen("Backup & Restore", showBack = true) {
            addView(createCard {
                addView(TextView(hostContext).apply {
                    text = "Export Settings JSON"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textPrimary)
                })
                addView(TextView(hostContext).apply {
                    text = "Copies your provider toggles, filters, appearance, speed & home rows to clipboard."
                    textSize = 12f
                    setTextColor(textSecondary)
                    setPadding(0, dp(4), 0, dp(10))
                })
                addView(createPillButton("📋 Copy Backup JSON", accentPurple, textPrimary) {
                    val json = FlixtendedSettingsStore.toJson(settings)
                    val cm = hostContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("FlixtendedBackup", json))
                    Toast.makeText(hostContext, "Backup JSON copied to clipboard", Toast.LENGTH_SHORT).show()
                })
            })

            addView(createCard {
                addView(TextView(hostContext).apply {
                    text = "Restore from JSON"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textPrimary)
                })
                addView(TextView(hostContext).apply {
                    text = "Paste a previously exported JSON backup below."
                    textSize = 12f
                    setTextColor(textSecondary)
                    setPadding(0, dp(4), 0, dp(8))
                })
                val input = EditText(hostContext).apply {
                    hint = "{ \"disabledProviders\": [...], ... }"
                    setHintTextColor(textSecondary)
                    setTextColor(textPrimary)
                    minLines = 5
                    gravity = Gravity.TOP or Gravity.START
                    background = roundedBg(nestedCardDark, 12)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                addView(input)

                addView(createPillButton("Restore JSON", greenBg, greenText) {
                    val raw = input.text.toString().trim()
                    val parsed = FlixtendedSettingsStore.fromJson(raw)
                    if (parsed != null) {
                        settings = parsed
                        Toast.makeText(hostContext, "Backup loaded. Save changes to apply.", Toast.LENGTH_SHORT).show()
                        showMainScreen()
                    } else {
                        Toast.makeText(hostContext, "Invalid JSON format", Toast.LENGTH_LONG).show()
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(10) }
                })
            })
        }
    }

    // ---------------------------------------------------------------------
    // Screen 8: Speed & Smart Loading
    // ---------------------------------------------------------------------
    private fun showSpeedScreen() {
        renderScreen("Speed", showBack = true) {
            addSwitchCard(
                "Pause failing providers",
                "Pause after 5 empty results; retry after 5 minutes",
                settings.pauseFailingProviders
            ) { settings = settings.copy(pauseFailingProviders = it) }

            addSliderCard(
                "Providers at once",
                "How many servers run in parallel during loadLinks",
                settings.providersAtOnce,
                1,
                25,
                " parallel"
            ) { settings = settings.copy(providersAtOnce = it) }

            addSliderCard(
                "Per provider timeout",
                "Max wait time for a normal provider before cancelling",
                settings.perProviderTimeoutSec,
                5,
                45,
                "s"
            ) { settings = settings.copy(perProviderTimeoutSec = it) }

            addSliderCard(
                "Struggling providers timeout",
                "Shorter timeout for servers that recently failed 2+ times",
                settings.strugglingTimeoutSec,
                3,
                20,
                "s"
            ) { settings = settings.copy(strugglingTimeoutSec = it) }
        }
    }

    // ---------------------------------------------------------------------
    // Screen 9: Provider Insights
    // ---------------------------------------------------------------------
    private fun showInsightsScreen() {
        renderScreen("Provider Insights", showBack = true) {
            val tabs = listOf("Best", "Most links", "Fastest", "Problems")
            val hScroll = HorizontalScrollView(hostContext).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }
            val tabRow = LinearLayout(hostContext).apply { orientation = LinearLayout.HORIZONTAL }
            tabs.forEach { tab ->
                val active = tab == currentInsightTab
                tabRow.addView(createPillButton(
                    tab,
                    if (active) accentPurple else nestedCardDark,
                    if (active) textPrimary else textSecondary
                ) {
                    currentInsightTab = tab
                    showInsightsScreen()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = dp(8) }
                })
            }
            hScroll.addView(tabRow)
            addView(hScroll)

            val statsMap = FlixtendedSettingsStore.loadStats(hostContext)
            val rows = FlixtendedRegistry.allProviders.map { prov ->
                prov to (statsMap[prov.id] ?: FlixtendedProviderStat(prov.id))
            }

            val sorted = when (currentInsightTab) {
                "Most links" -> rows.sortedByDescending { it.second.totalLinks }
                "Fastest" -> rows.sortedBy { if (it.second.avgTimeMs > 0) it.second.avgTimeMs else Long.MAX_VALUE }
                "Problems" -> rows.sortedByDescending { it.second.consecutiveFailures }
                else -> rows.sortedByDescending { it.second.successRate * 10 + it.second.totalLinks }
            }

            val hasAnyData = rows.any { it.second.runs > 0 }
            if (!hasAnyData) {
                addView(createCard {
                    addView(TextView(hostContext).apply {
                        text = "No stats recorded yet"
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(textPrimary)
                    })
                    addView(TextView(hostContext).apply {
                        text = "Play a few movies or episodes in Flixtended and provider speed, link counts, and failure rates will appear here."
                        textSize = 12f
                        setTextColor(textSecondary)
                        setPadding(0, dp(4), 0, 0)
                    })
                })
            } else {
                sorted.forEachIndexed { idx, (prov, stat) ->
                    addView(createCard(horizontal = true) {
                        val col = LinearLayout(hostContext).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        col.addView(TextView(hostContext).apply {
                            text = "#${idx + 1}  ${prov.displayName}"
                            textSize = 14f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(textPrimary)
                        })
                        col.addView(TextView(hostContext).apply {
                            text = "${stat.totalLinks} links · ${stat.avgTimeMs}ms avg · ${stat.runs} runs"
                            textSize = 12f
                            setTextColor(textSecondary)
                        })
                        addView(col)

                        val badgeText = if (stat.consecutiveFailures >= 3) {
                            "${stat.consecutiveFailures} fails"
                        } else {
                            "${stat.successRate}% ok"
                        }
                        val isBad = stat.consecutiveFailures >= 3
                        addView(TextView(hostContext).apply {
                            text = badgeText
                            textSize = 12f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(if (isBad) redText else greenText)
                            background = roundedBg(if (isBad) redBg else greenBg, 10)
                            setPadding(dp(10), dp(4), dp(10), dp(4))
                        })
                    })
                }

                addView(createPillButton("Clear Stats", redBg, redText) {
                    FlixtendedSettingsStore.clearStats(hostContext)
                    Toast.makeText(hostContext, "Provider insights cleared", Toast.LENGTH_SHORT).show()
                    showInsightsScreen()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                })
            }
        }
    }

    // ---------------------------------------------------------------------
    // Screen 10: Recent Link Searches
    // ---------------------------------------------------------------------
    private fun showRecentSearchesScreen() {
        renderScreen("Recent Link Searches", showBack = true) {
            val recent = FlixtendedSettingsStore.loadRecentSearches(hostContext)
            if (recent.isEmpty()) {
                addView(createCard {
                    addView(TextView(hostContext).apply {
                        text = "No recent searches yet"
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(textPrimary)
                    })
                    addView(TextView(hostContext).apply {
                        text = "Your last 20 played titles, time-to-first-link, and working sources will be tracked here."
                        textSize = 12f
                        setTextColor(textSecondary)
                        setPadding(0, dp(4), 0, 0)
                    })
                })
            } else {
                recent.forEach { item ->
                    addView(createCard {
                        val topRow = LinearLayout(hostContext).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        topRow.addView(TextView(hostContext).apply {
                            text = item.title
                            textSize = 14f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(textPrimary)
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        })
                        topRow.addView(TextView(hostContext).apply {
                            val sec = String.format(Locale.US, "%.1fs", item.firstLinkMs / 1000.0)
                            text = "$sec · ${item.totalLinks} links"
                            textSize = 12f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(greenText)
                            background = roundedBg(greenBg, 10)
                            setPadding(dp(8), dp(3), dp(8), dp(3))
                        })
                        addView(topRow)

                        addView(TextView(hostContext).apply {
                            val srcStr = item.sources.take(5).joinToString(", ").ifBlank { "None" }
                            text = "${item.mediaType.uppercase(Locale.ROOT)} · Sources: $srcStr"
                            textSize = 12f
                            setTextColor(textSecondary)
                            setPadding(0, dp(5), 0, 0)
                        })
                    })
                }

                addView(createPillButton("Clear History", redBg, redText) {
                    FlixtendedSettingsStore.clearRecentSearches(hostContext)
                    Toast.makeText(hostContext, "Search history cleared", Toast.LENGTH_SHORT).show()
                    showRecentSearchesScreen()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                })
            }
        }
    }

    // ---------------------------------------------------------------------
    // Reusable Programmatic UI Components
    // ---------------------------------------------------------------------
    private fun LinearLayout.addSectionTitle(text: String) {
        addView(TextView(hostContext).apply {
            this.text = text
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#A5B4FC"))
            setPadding(dp(4), dp(14), 0, dp(6))
        })
    }

    private fun createCard(
        horizontal: Boolean = false,
        bgColor: Int = cardDark,
        strokeColor: Int? = null,
        block: LinearLayout.() -> Unit
    ): LinearLayout {
        return LinearLayout(hostContext).apply {
            orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (horizontal) Gravity.CENTER_VERTICAL else Gravity.START
            background = roundedBg(bgColor, 20, strokeColor ?: Color.parseColor("#30384C"))
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            block()
            if (isClickable) background = interactiveBackground(bgColor, 20)
        }
    }

    private fun createPillButton(label: String, bgColor: Int, txtColor: Int, onClick: () -> Unit): TextView {
        return TextView(hostContext).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (bgColor == accentPurple) bgDark else txtColor)
            background = interactiveBackground(bgColor, 16)
            gravity = Gravity.CENTER
            minHeight = dp(48)
            isFocusable = true
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { onClick() }
        }
    }

    private fun LinearLayout.addNavCard(icon: String, title: String, subtitle: String, onClick: () -> Unit) {
        addView(createCard(horizontal = true) {
            setOnClickListener { onClick() }
            addView(TextView(hostContext).apply {
                text = icon
                textSize = 18f
                gravity = Gravity.CENTER
                background = roundedBg(nestedCardDark, 12)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = dp(12) }
            })
            val col = LinearLayout(hostContext).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(hostContext).apply {
                text = title; textSize = 15f; setTypeface(null, Typeface.BOLD); setTextColor(textPrimary)
            })
            col.addView(TextView(hostContext).apply {
                text = subtitle; textSize = 12f; setTextColor(textSecondary)
            })
            addView(col)
            addView(TextView(hostContext).apply {
                text = "›"
                textSize = 22f
                setTextColor(textSecondary)
                setPadding(dp(8), 0, dp(2), 0)
            })
        })
    }

    private fun LinearLayout.addSwitchCard(
        title: String,
        subtitle: String,
        initial: Boolean,
        onChange: (Boolean) -> Unit
    ) {
        addView(createCard(horizontal = true) {
            val col = LinearLayout(hostContext).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(0, 0, dp(10), 0)
            }
            col.addView(TextView(hostContext).apply {
                text = title; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(textPrimary)
            })
            col.addView(TextView(hostContext).apply {
                text = subtitle; textSize = 12f; setTextColor(textSecondary)
            })
            addView(col)
            val toggle = Switch(hostContext).apply {
                isChecked = initial
                contentDescription = title
                thumbTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(accentPurple, textSecondary)
                )
                setOnCheckedChangeListener { _, checked -> onChange(checked) }
            }
            addView(toggle)
            setOnClickListener { toggle.isChecked = !toggle.isChecked }
        })
    }

    private fun LinearLayout.addPickerCard(
        title: String,
        currentValue: String,
        options: List<String>,
        onSelect: (String) -> Unit
    ) {
        addView(createCard(horizontal = true) {
            setOnClickListener {
                AlertDialog.Builder(this@FlixtendedSettingsDialog.context)
                    .setTitle(title)
                    .setSingleChoiceItems(options.toTypedArray(), options.indexOf(currentValue)) { dialog, which ->
                        dialog.dismiss()
                        onSelect(options[which])
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            val col = LinearLayout(hostContext).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(hostContext).apply {
                text = title; textSize = 14f; setTypeface(null, Typeface.BOLD); setTextColor(textPrimary)
            })
            col.addView(TextView(hostContext).apply {
                text = currentValue; textSize = 12f; setTextColor(Color.parseColor("#A5B4FC"))
            })
            addView(col)
            addView(TextView(hostContext).apply { text = "›"; textSize = 20f; setTextColor(textSecondary) })
        })
    }

    private fun LinearLayout.addSliderCard(
        title: String,
        subtitle: String,
        current: Int,
        min: Int,
        max: Int,
        unit: String,
        onChange: (Int) -> Unit
    ) {
        addView(createCard {
            val header = LinearLayout(hostContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(TextView(hostContext).apply {
                text = title
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val valuePill = TextView(hostContext).apply {
                text = "$current$unit"
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#C4B5FD"))
                background = roundedBg(accentSoftBg, 10)
                setPadding(dp(10), dp(3), dp(10), dp(3))
            }
            header.addView(valuePill)
            addView(header)

            addView(TextView(hostContext).apply {
                text = subtitle
                textSize = 12f
                setTextColor(textSecondary)
                setPadding(0, dp(2), 0, dp(8))
            })

            addView(SeekBar(hostContext).apply {
                this.max = max - min
                progress = (current - min).coerceIn(0, max - min)
                progressTintList = ColorStateList.valueOf(accentPurple)
                thumbTintList = ColorStateList.valueOf(accentPurple)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                        val value = p + min
                        valuePill.text = "$value$unit"
                        onChange(value)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            })
        })
    }
}



internal class SflixPanel(private val ctx: Context, private val provider: FlixtendedProvider) {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ink = Color.parseColor("#0E111A")
    private val card = Color.parseColor("#232B3D")
    private val muted = Color.parseColor("#C0C7D3")
    private val mint = Color.parseColor("#B4AAFF")
    private val amber = Color.parseColor("#FFD090")
    private val white = Color.WHITE
    private var closed = false
    private fun dp(size: Int) = (ctx.resources.displayMetrics.density * size + .5f).toInt()
    private fun shape(fill: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(14).toFloat()
    }
    private fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(5))
    }
    private fun column() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private fun action(value: String, primary: Boolean = false, run: () -> Unit) =
        label(value, 15f, if (primary) ink else white, true).apply {
            gravity = Gravity.CENTER
            minimumHeight = dp(50)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), shape(if (primary) amber else Color.parseColor("#49556C")))
                addState(intArrayOf(android.R.attr.state_focused), shape(if (primary) white else Color.parseColor("#465671")))
                addState(intArrayOf(), shape(if (primary) mint else card))
            }
            isFocusable = true
            setOnClickListener { run() }
        }

    fun show(onClose: () -> Unit = {}) {
        val last = SflixHealth.last
        val page = siteUrl(last.page)?.takeIf { it.startsWith("${SFLIX_HOME}detail/") }?.substringBefore('?') ?: SFLIX_HOME
        val content = column().apply {
            setBackgroundColor(ink)
            setPadding(dp(22), dp(22), dp(22), dp(16))
        }
        content.addView(label("SFLIX   /   CONNECTION", 12f, mint, true))
        content.addView(label("Cloudflare & access", 24f, white, true))
        content.addView(label("sflix.film", 14f, muted))
        val summary = column().apply {
            background = shape(card)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) }
        }
        val stamp = label("", 11f, muted, true)
        val heading = label("", 19f, white, true)
        val detail = label("", 14f, white)
        summary.addView(stamp)
        summary.addView(heading)
        summary.addView(detail)
        fun display(status: SflixStatus) {
            val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(status.time))
            stamp.text = "LAST RESULT   ·   $time"
            heading.text = status.title
            heading.setTextColor(if (status.ok) mint else amber)
            detail.text = status.detail
        }
        display(last)
        content.addView(summary)
        val probe = label(if (page == SFLIX_HOME) "Checks the catalogue without starting a video."
            else "Checks the last title page without starting a video.", 13f, muted)
        lateinit var check: TextView
        fun checkNow() {
            if (closed || !check.isEnabled) return
            check.isEnabled = false
            check.text = "Checking…"
            probe.text = "Contacting sflix.film"
            scope.launch {
                val result = withTimeoutOrNull(12_000L) { provider.checkSite(page) }
                    ?: SflixStatus("Check timed out", "Check your connection and try again.")
                main.post {
                    if (!closed) {
                        SflixHealth.record(result.copy(page = page))
                        display(result)
                        probe.text = if (result.ok) "Return to your title and retry playback." else "Check the site and try again."
                        check.isEnabled = true
                        check.text = "Check again"
                    }
                }
            }
        }
        check = action("Check connection", !last.challenge) { checkNow() }
        content.addView(check)
        content.addView(probe)
        content.addView(action("Open verification window", last.challenge) {
            openVerification(page) { checkNow() }
        })
        content.addView(action(if (page.contains("/detail/")) "Open title in browser" else "Open Sflix in browser") {
            openBrowser(page)
        })
        content.addView(label("Complete any check yourself, then return and retry the title. Browser sessions can differ. No cookies are copied by this panel.", 13f, muted).apply {
            setPadding(0, dp(14), 0, dp(4))
        })
        val scroll = ScrollView(ctx).apply { addView(content) }
        AlertDialog.Builder(ctx).setView(scroll).setPositiveButton("Done", null)
            .setOnDismissListener { closed = true; scope.cancel(); onClose() }.show()
    }

    private fun openBrowser(page: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(ctx, "No browser available. Open sflix.film manually.", Toast.LENGTH_LONG).show()
        }
    }

    @Suppress("SetJavaScriptEnabled", "DEPRECATION")
    private fun openVerification(page: String, onReturn: () -> Unit) {
        var browser: WebView? = null
        try {
            val web = WebView(ctx)
            browser = web
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                javaScriptCanOpenWindowsAutomatically = false
            }
            web.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = siteUrl(url) == null
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.isForMainFrame && siteUrl(request.url.toString()) == null
            }
            val dialog = AlertDialog.Builder(ctx)
                .setTitle("Verify on sflix.film")
                .setView(web)
                .setPositiveButton("Done and check") { _, _ -> onReturn() }
                .setNeutralButton("Browser") { _, _ -> openBrowser(page) }
                .setNegativeButton("Cancel", null)
                .setOnDismissListener {
                    web.stopLoading()
                    (web.parent as? ViewGroup)?.removeView(web)
                    web.destroy()
                }.show()
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            web.loadUrl(page)
        } catch (_: LinkageError) {
            runCatching { browser?.destroy() }
            openBrowser(page)
        } catch (_: Exception) {
            runCatching { browser?.destroy() }
            openBrowser(page)
        }
    }
}


