package com.hungrysturdy

import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
    var lastTimeMs: Long = 0L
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
        FlixtendedProviderInfo("anivortex", "AniVortex", "Signed API · Anime, Movies & Multi-Audio", "https://api.anivortex.in"),
        FlixtendedProviderInfo("castle", "Hampi (Castle)", "Multi-audio Hindi/EN/Regional 1080p", "https://api.fstcy.com/v0.1/system/getSecurityKey/1?channel=IndiaA&clientType=1&lang=en-US"),
        FlixtendedProviderInfo("netmirror", "Nalanda (NetMirror)", "TMDB Direct · Multi-audio + Captions", "https://net27.cc/api/embed-tmdb/857598"),
        FlixtendedProviderInfo("mxplayer", "MX Player", "Indian Movies & Shows HLS", "https://www.mxplayer.in"),
        FlixtendedProviderInfo("dramacool", "Madurai (Dramacool)", "K-Drama & Asian Drama Streams", "https://asianc.id"),
        FlixtendedProviderInfo("vixsrc", "VixSrc", "Direct TMDB 1080p HLS", "https://vixsrc.to"),
        FlixtendedProviderInfo("rkmovies", "RK (MovieBox)", "Multi-dubbed & Hindi prioritized streams", "https://h5-api.aoneroom.com"),
        FlixtendedProviderInfo("sflix_api", "Flixtended (Sflix API)", "DASH/HLS/MP4 + External Captions", "https://sflix.film"),
        FlixtendedProviderInfo("sflix_direct", "Sflix Direct", "Direct iframe & HTML stream fallback", "https://sflix.film"),
        FlixtendedProviderInfo("prmovies", "PR (Prmovies)", "Hindi/Bollywood & Web Series embeds", "https://prmovies.com.cv"),
        FlixtendedProviderInfo("india4movies", "India4Movies", "HubCloud, GDFlix & Direct mirrors", "https://india4movies.com"),
        FlixtendedProviderInfo("olamovies", "Olamovies", "High-bitrate & Cloud mirrors", "https://olamovies.mov"),
        FlixtendedProviderInfo("kmmovies", "KMMovies", "KMCloud, SkyDrop & Pixeldrain links", "https://kmmovies.icu"),
        FlixtendedProviderInfo("skymovieshd", "SkymoviesHD", "MultiCloud, DLInstant & HowBlogs", "https://skymovieshd.mov"),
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

    private fun getPrefs(context: Context? = null) =
        (context ?: CloudStreamApp.context)?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context? = null): FlixtendedSettings {
        val raw = getPrefs(context)?.getString(KEY_SETTINGS_JSON, null) ?: return FlixtendedSettings()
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
                maxFileSizeGb = obj.optInt("maxFileSizeGb", 0),
                preferredLanguage = obj.optString("preferredLanguage", "None"),
                hideOtherLanguages = obj.optBoolean("hideOtherLanguages", false),
                linksPerSource = obj.optInt("linksPerSource", 0),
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
                customScraperUrl = obj.optString("customScraperUrl", DEFAULT_SCRAPER_URL).ifBlank { DEFAULT_SCRAPER_URL },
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
                    lastTimeMs = s.optLong("lastTimeMs", 0L)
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
            })
        }
        getPrefs(context)?.edit()?.putString(KEY_STATS_JSON, obj.toString())?.apply()
    }

    fun recordProviderRun(providerId: String, linksFound: Int, elapsedMs: Long, context: Context? = null) {
        val stats = loadStats(context)
        val cur = stats.getOrPut(providerId) { FlixtendedProviderStat(providerId) }
        cur.runs += 1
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
            if (stat != null && stat.consecutiveFailures >= 5) return false
        }
        return true
    }

    fun getProviderTimeoutMs(providerId: String, settings: FlixtendedSettings = load()): Long {
        val stat = loadStats()[providerId]
        val isStruggling = stat != null && stat.consecutiveFailures >= 2
        val sec = if (isStruggling) settings.strugglingTimeoutSec else settings.perProviderTimeoutSec
        return sec.coerceAtLeast(3) * 1000L
    }

    fun isHomeSectionEnabled(sectionTitle: String, settings: FlixtendedSettings = load()): Boolean {
        if (settings.hideLiveTvSections && sectionTitle.startsWith("Live TV", ignoreCase = true)) {
            return false
        }
        return settings.homeSections.firstOrNull { it.title.equals(sectionTitle, ignoreCase = true) }?.enabled ?: true
    }

    fun getScraperBaseUrl(settings: FlixtendedSettings = load()): String =
        settings.customScraperUrl.trim().takeIf { it.isNotBlank() } ?: DEFAULT_SCRAPER_URL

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
        val combined = "$streamName $url"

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
        val cleanLang = langTag.trim().ifBlank { "MULTI" }
        val cleanQ = qualityLabel.trim().ifBlank { "720p" }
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
            "Compact" -> "$sourceName · $cleanLang · $cleanQ"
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
    private val hostContext: Context
) : Dialog(hostContext, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {

    private lateinit var settings: FlixtendedSettings
    private lateinit var rootContainer: FrameLayout
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var currentInsightTab = "Best"
    private var isSubScreen = false

    // Dark Material-3 Palette
    private val bgDark = Color.parseColor("#101016")
    private val cardDark = Color.parseColor("#1B1B25")
    private val nestedCardDark = Color.parseColor("#232332")
    private val accentPurple = Color.parseColor("#7C6CF6")
    private val accentSoftBg = Color.parseColor("#252342")
    private val textPrimary = Color.WHITE
    private val textSecondary = Color.parseColor("#9CA3AF")
    private val greenText = Color.parseColor("#4ADE80")
    private val greenBg = Color.parseColor("#143322")
    private val redText = Color.parseColor("#F87171")
    private val redBg = Color.parseColor("#3B1619")
    private val orangeBg = Color.parseColor("#D97706")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        settings = FlixtendedSettingsStore.load(hostContext)

        rootContainer = FrameLayout(hostContext).apply {
            setBackgroundColor(bgDark)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        setContentView(rootContainer)
        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setOnDismissListener { uiScope.cancel() }
        showMainScreen()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isSubScreen) {
            showMainScreen()
        } else {
            super.onBackPressed()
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
        isSubScreen = showBack
        val ctx = hostContext
        val wrapper = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgDark)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }

        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(14))
        }

        if (showBack) {
            topBar.addView(TextView(ctx).apply {
                text = "‹"
                textSize = 26f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary)
                setPadding(dp(4), 0, dp(14), 0)
                setOnClickListener { onBack() }
            })
        }

        topBar.addView(TextView(ctx).apply {
            text = title
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        topBar.addView(TextView(ctx).apply {
            text = "✓ Save"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            background = roundedBg(accentPurple, 24)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener {
                FlixtendedSettingsStore.save(settings, ctx)
                Toast.makeText(ctx, "Flixtended settings saved", Toast.LENGTH_SHORT).show()
                dismiss()
            }
        })

        wrapper.addView(topBar)

        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(24))
            builder()
        }
        scroll.addView(content)
        wrapper.addView(scroll)

        rootContainer.removeAllViews()
        rootContainer.addView(wrapper)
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
                    textSize = 11f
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

            // Section: Links
            addSectionTitle("Links")
            addNavCard("⚡", "Provider Toggles", "$enabled of $total link servers active · Live test") {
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
            addNavCard("🖼️", "Posters & Metadata", "TMDB ${settings.posterQuality} · Scraper URL · AniVortex") {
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
        }
    }

    // ---------------------------------------------------------------------
    // Screen 2: Provider Toggles + Live Ping Tester
    // ---------------------------------------------------------------------
    private fun showProvidersScreen() {
        renderScreen("Provider Toggles", showBack = true) {
            val statusViews = mutableMapOf<String, TextView>()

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
            actionBar.addView(createPillButton("TEST ALL", accentPurple, textPrimary) {
                FlixtendedRegistry.allProviders.forEach { prov ->
                    statusViews[prov.id]?.let { badge -> runProviderTest(prov, badge) }
                }
            })
            addView(actionBar)

            FlixtendedRegistry.allProviders.forEach { provider ->
                addView(createCard(horizontal = true) {
                    val cb = CheckBox(hostContext).apply {
                        isChecked = !settings.disabledProviders.contains(provider.id)
                        buttonTintList = ColorStateList.valueOf(accentPurple)
                        setOnCheckedChangeListener { _, checked ->
                            if (checked) settings.disabledProviders.remove(provider.id)
                            else settings.disabledProviders.add(provider.id)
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
                        textSize = 11f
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

                    val testBtn = TextView(hostContext).apply {
                        text = "TEST"
                        textSize = 11f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(greenText)
                        background = roundedBg(nestedCardDark, 12, Color.parseColor("#2E3A35"))
                        setPadding(dp(12), dp(6), dp(12), dp(6))
                        setOnClickListener { runProviderTest(provider, statusBadge) }
                    }

                    addView(cb)
                    addView(infoCol)
                    addView(testBtn)
                })
            }
        }
    }

    private fun runProviderTest(provider: FlixtendedProviderInfo, badge: TextView) {
        badge.visibility = View.VISIBLE
        badge.text = "TESTING..."
        badge.setTextColor(Color.WHITE)
        badge.background = roundedBg(orangeBg, 10)

        val targetUrl = if (provider.id == "scraper") {
            val base = settings.customScraperUrl.trim().trimEnd('/')
            if (base.endsWith("/api/v2")) "$base/providers" else "$base/api/v2/providers"
        } else {
            provider.testUrl
        }

        uiScope.launch {
            val start = System.currentTimeMillis()
            val code = withContext(Dispatchers.IO) {
                withTimeoutOrNull(8_000L) {
                    runCatching { app.get(targetUrl, timeout = 7).code }.getOrDefault(-1)
                } ?: -1
            }
            val elapsed = System.currentTimeMillis() - start
            if (!isShowing) return@launch

            if (code in 200..399 || code == 403 || code == 401) {
                badge.text = "• ONLINE (${elapsed}ms)"
                badge.setTextColor(greenText)
                badge.background = roundedBg(greenBg, 10)
            } else {
                badge.text = "• OFFLINE"
                badge.setTextColor(redText)
                badge.background = roundedBg(redBg, 10)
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
            addSwitchCard("Detect unknown HLS quality", "Inspect quality tags on m3u8 playlists", settings.detectUnknownHlsQuality) {
                settings = settings.copy(detectUnknownHlsQuality = it)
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
    private fun showContentMetaScreen() {
        renderScreen("Posters & Metadata", showBack = true) {
            addSectionTitle("Display & TMDB")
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
                    textSize = 11f
                    setTextColor(textSecondary)
                    setPadding(0, dp(2), 0, dp(8))
                })
                val input = EditText(hostContext).apply {
                    setText(settings.customScraperUrl)
                    setTextColor(textPrimary)
                    inputType = InputType.TYPE_TEXT_VARIATION_URI
                    background = roundedBg(nestedCardDark, 10)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }
                addView(input)
                addView(createPillButton("Update URL", accentPurple, textPrimary) {
                    val url = input.text.toString().trim().ifBlank { FlixtendedSettingsStore.DEFAULT_SCRAPER_URL }
                    settings = settings.copy(customScraperUrl = url)
                    Toast.makeText(hostContext, "Scraper URL updated", Toast.LENGTH_SHORT).show()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                })
            })

            addView(createCard(horizontal = true) {
                val col = LinearLayout(hostContext).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(hostContext).apply {
                    text = "Reset AniVortex Session"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textPrimary)
                })
                col.addView(TextView(hostContext).apply {
                    text = "Clears cached install ID & forces fresh registration on next play"
                    textSize = 12f
                    setTextColor(textSecondary)
                })
                addView(col)
                addView(createPillButton("RESET", redBg, redText) {
                    FlixtendedSettingsStore.resetAniVortexCredentials(hostContext)
                    Toast.makeText(hostContext, "AniVortex credentials cleared", Toast.LENGTH_SHORT).show()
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
            addView(bar)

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
                        FlixtendedSettingsStore.save(settings, hostContext)
                        Toast.makeText(hostContext, "Settings restored successfully", Toast.LENGTH_SHORT).show()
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
                "Auto-skip providers after 5 consecutive errors or timeouts",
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
                            textSize = 11f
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
                            textSize = 11f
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
                            textSize = 11f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(greenText)
                            background = roundedBg(greenBg, 10)
                            setPadding(dp(8), dp(3), dp(8), dp(3))
                        })
                        addView(topRow)

                        addView(TextView(hostContext).apply {
                            val srcStr = item.sources.take(5).joinToString(", ").ifBlank { "None" }
                            text = "${item.mediaType.uppercase(Locale.ROOT)} · Sources: $srcStr"
                            textSize = 11f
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
            background = roundedBg(bgColor, 16, strokeColor)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            block()
        }
    }

    private fun createPillButton(label: String, bgColor: Int, txtColor: Int, onClick: () -> Unit): TextView {
        return TextView(hostContext).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(txtColor)
            background = roundedBg(bgColor, 18)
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
                text = subtitle; textSize = 11f; setTextColor(textSecondary)
            })
            addView(col)
            addView(Switch(hostContext).apply {
                isChecked = initial
                setOnCheckedChangeListener { _, checked -> onChange(checked) }
            })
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
                AlertDialog.Builder(hostContext)
                    .setTitle(title)
                    .setItems(options.toTypedArray()) { _, which -> onSelect(options[which]) }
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
                textSize = 11f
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

